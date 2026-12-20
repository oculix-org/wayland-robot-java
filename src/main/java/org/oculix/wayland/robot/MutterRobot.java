package org.oculix.wayland.robot;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.connections.impl.DBusConnection;
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder;
import org.freedesktop.dbus.interfaces.DBusSigHandler;
import org.freedesktop.dbus.interfaces.Properties;
import org.freedesktop.dbus.types.UInt32;
import org.freedesktop.dbus.types.Variant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link WaylandRobot} for GNOME, talking directly to mutter over DBus.
 *
 * <p>It uses {@code org.gnome.Mutter.RemoteDesktop} and
 * {@code org.gnome.Mutter.ScreenCast}, so it shows no consent dialog and needs
 * nothing newer than Java 17. These are mutter's private interfaces: GNOME may
 * change them between releases. GNOME Shell displays its screen-sharing indicator
 * while an instance is open.
 *
 * <p>An instance records every monitor, each through its own stream, and positions
 * are those of the whole desktop: a point belongs to one monitor, and mutter is
 * told that monitor and the position inside it. A capture is taken from the
 * monitor that holds most of the area asked for. See {@link #screens()}.
 *
 * <p>Needs GStreamer and its PipeWire plugin for {@link #createScreenCapture}
 * ({@code gstreamer1.0-pipewire} on Debian and Ubuntu).
 */
public final class MutterRobot implements WaylandRobot {

    private static final Logger LOG = LoggerFactory.getLogger(MutterRobot.class);

    private static final String RD_BUS = "org.gnome.Mutter.RemoteDesktop";
    private static final String RD_PATH = "/org/gnome/Mutter/RemoteDesktop";
    private static final String RD_SESSION_IFACE = RD_BUS + ".Session";
    private static final String SC_BUS = "org.gnome.Mutter.ScreenCast";
    private static final String SC_PATH = "/org/gnome/Mutter/ScreenCast";
    private static final String SC_STREAM_IFACE = SC_BUS + ".Stream";
    private static final String DC_BUS = "org.gnome.Mutter.DisplayConfig";
    private static final String DC_PATH = "/org/gnome/Mutter/DisplayConfig";
    /** {@code layout-mode} of DisplayConfig when monitors are laid out in physical pixels, whatever their scale. */
    private static final int LAYOUT_PHYSICAL = 2;

    private static final int BTN_LEFT = 0x110;
    private static final int BTN_RIGHT = 0x111;
    private static final int BTN_MIDDLE = 0x112;
    private static final UInt32 AXIS_VERTICAL = new UInt32(0);

    private static final long STREAM_TIMEOUT_SECONDS = 10;
    private static final long FIRST_FRAME_TIMEOUT_MS = 5000;

    /** One monitor of the session and the screen-cast stream that records it. */
    private static final class Screen {
        /** The connector {@code RecordMonitor} takes; empty for the primary monitor, when mutter did not list them. */
        final String connector;
        /** Pixels of a frame per unit of mutter's layout, as DisplayConfig tells it: the display scale, or 1. */
        final double ratio;
        /** The DBus path of the stream. */
        String stream;
        /** The PipeWire node of the stream; negative until mutter has announced it. */
        long nodeId = -1;
        /**
         * Position and size as mutter announces them for the stream, in the
         * coordinates of its layout, those of the window list; 0 when not reported.
         */
        int x;
        int y;
        int width;
        int height;
        /** Opened on the first capture of this monitor, closed with the robot. */
        PipeWireCapture capture;

        Screen(String connector, double ratio) {
            this.connector = connector;
            this.ratio = ratio;
        }
    }

    private final DBusConnection conn;
    private final MutterRemoteDesktopSessionInterface session;
    /** The monitors, the primary one first. */
    private final List<Screen> screens;

    /** Opened on the first window call, closed with the robot. */
    private GnomeWindows windowService;

    private volatile boolean closed;

    /**
     * Opens a remote-desktop session with a linked recording of every monitor.
     *
     * @throws WaylandRobotException if the session bus or mutter's services are
     *     unavailable, or a stream does not appear in time
     */
    public MutterRobot() {
        DBusConnection connection = null;
        MutterRemoteDesktopSessionInterface rdSession = null;
        try {
            connection = DBusConnectionBuilder.forSessionBus().withShared(false).build();

            DBusPath rdPath = connection
                    .getRemoteObject(RD_BUS, RD_PATH, MutterRemoteDesktopInterface.class)
                    .CreateSession();
            rdSession = connection.getRemoteObject(RD_BUS, rdPath.getPath(),
                    MutterRemoteDesktopSessionInterface.class);
            String sessionId = connection
                    .getRemoteObject(RD_BUS, rdPath.getPath(), Properties.class)
                    .Get(RD_SESSION_IFACE, "SessionId");

            Map<String, Variant<?>> linked = Map.of("remote-desktop-session-id", new Variant<>(sessionId));
            DBusPath scPath = connection
                    .getRemoteObject(SC_BUS, SC_PATH, MutterScreenCastInterface.class)
                    .CreateSession(linked);
            MutterScreenCastSessionInterface cast = connection
                    .getRemoteObject(SC_BUS, scPath.getPath(), MutterScreenCastSessionInterface.class);
            // One stream per monitor: mutter places the pointer inside a stream, and a
            // stream shows one monitor.
            List<Screen> found = listScreens(connection);
            for (Screen screen : found) {
                screen.stream = cast.RecordMonitor(screen.connector, Map.of()).getPath();
            }
            startAndAwaitNodes(connection, rdSession, found);
            for (Screen screen : found) {
                int[] geometry = readGeometry(connection, screen.stream);
                screen.x = geometry[0];
                screen.y = geometry[1];
                screen.width = geometry[2];
                screen.height = geometry[3];
                LOG.debug("Mutter stream {} for monitor '{}' on node {} at {},{} size {}x{}", screen.stream,
                        screen.connector, screen.nodeId, screen.x, screen.y, screen.width, screen.height);
            }

            this.conn = connection;
            this.session = rdSession;
            this.screens = found;
        } catch (Exception e) {
            release(connection, rdSession);
            throw new WaylandRobotException("Failed to open a mutter remote-desktop session", e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>The position is one of the whole desktop: mutter is told the monitor it
     * belongs to, the nearest one for a point outside them all, and the position
     * inside that monitor.
     */
    @Override
    public void mouseMove(int x, int y) {
        ensureOpen();
        Screen screen = screenNear(x, y);
        Rectangle on = bounds(screen);
        try {
            session.NotifyPointerMotionAbsolute(screen.stream, x - on.x, y - on.y);
        } catch (Exception e) {
            throw new WaylandRobotException("NotifyPointerMotionAbsolute failed", e);
        }
    }

    @Override
    public void mousePress(int buttons) {
        sendButtons(buttons, true);
    }

    @Override
    public void mouseRelease(int buttons) {
        sendButtons(buttons, false);
    }

    @Override
    public void mouseWheel(int wheelAmt) {
        ensureOpen();
        try {
            session.NotifyPointerAxisDiscrete(AXIS_VERTICAL, wheelAmt);
        } catch (Exception e) {
            throw new WaylandRobotException("NotifyPointerAxisDiscrete failed", e);
        }
    }

    @Override
    public void keyPress(int keycode) {
        sendKey(keycode, true);
    }

    @Override
    public void keyRelease(int keycode) {
        sendKey(keycode, false);
    }

    /**
     * {@inheritDoc}
     *
     * <p>The area is one of the whole desktop; it is taken from the monitor that
     * holds most of it, and clipped to that monitor. The first capture of a monitor
     * starts a GStreamer pipeline on its stream; later ones copy its latest frame.
     * The cursor is not part of the image.
     *
     * @throws WaylandRobotException if GStreamer or its PipeWire plugin is missing,
     *     the area is outside every monitor, or no frame arrives
     */
    @Override
    public synchronized BufferedImage createScreenCapture(Rectangle area) {
        ensureOpen();
        // With one monitor there is nothing to choose, even when mutter did not report its size.
        Screen holder = screens.size() == 1 ? screens.get(0) : null;
        long most = 0;
        for (Screen screen : screens) {
            Rectangle shared = area.intersection(bounds(screen));
            long size = shared.isEmpty() ? 0 : (long) shared.width * shared.height;
            if (size > most) {
                most = size;
                holder = screen;
            }
        }
        if (holder == null) {
            throw new WaylandRobotException("Capture area " + area + " is outside the screens " + screens());
        }
        Rectangle on = bounds(holder);
        Rectangle inStream = new Rectangle(area.x - on.x, area.y - on.y, area.width, area.height);
        return capture(holder).capture(inStream, FIRST_FRAME_TIMEOUT_MS);
    }

    /** The reader of a monitor's stream, started on first use. */
    private PipeWireCapture capture(Screen screen) {
        if (screen.capture == null) {
            screen.capture = new PipeWireCapture(screen.nodeId);
        }
        return screen.capture;
    }

    /**
     * Returns where the primary monitor sits and how large it is, as mutter
     * announces them for its stream: in its logical coordinates, those of the
     * window list. On a scaled display the frames of the stream are larger than
     * this size, and it is in the pixels of those frames that {@link #mouseMove}
     * and {@link #createScreenCapture} take their positions: mutter itself divides
     * a pointer position by the scale. {@link #screens()} gives every monitor, in
     * the unit of those two methods.
     *
     * @return the stream's position and size; width and height are 0 when mutter
     *     did not report them
     */
    public Rectangle getStreamBounds() {
        Screen primary = screens.get(0);
        return new Rectangle(primary.x, primary.y, primary.width, primary.height);
    }

    /**
     * {@inheritDoc}
     *
     * <p>The primary monitor comes first.
     */
    @Override
    public List<Rectangle> screens() {
        List<Rectangle> all = new ArrayList<>(screens.size());
        for (Screen screen : screens) {
            all.add(bounds(screen));
        }
        return all;
    }

    /** The largest {@link Screen#ratio} among the monitors. */
    private double spread() {
        double most = 0;
        for (Screen screen : screens) {
            most = Math.max(most, screen.ratio);
        }
        return most;
    }

    /**
     * Where a monitor sits on the desktop, and its size in the pixels of its
     * frames.
     *
     * <p>Mutter lays monitors out in its own coordinates. At 100 % those are
     * pixels and the position is taken as it is. At another scale a monitor is
     * larger in pixels than in that layout: positions are multiplied by the
     * largest ratio among the monitors, so that monitors side by side stay side
     * by side when they share a scale, and never overlap when they do not.
     */
    private Rectangle bounds(Screen screen) {
        double spread = spread();
        return new Rectangle((int) Math.round(screen.x * spread), (int) Math.round(screen.y * spread),
                (int) Math.round(screen.width * screen.ratio), (int) Math.round(screen.height * screen.ratio));
    }

    /** The monitor that holds a point of the desktop, or the nearest one. */
    private Screen screenNear(int x, int y) {
        Screen nearest = screens.get(0);
        long least = Long.MAX_VALUE;
        for (Screen screen : screens) {
            Rectangle b = bounds(screen);
            long dx = Math.max(Math.max(b.x - x, x - (b.x + b.width - 1)), 0);
            long dy = Math.max(Math.max(b.y - y, y - (b.y + b.height - 1)), 0);
            long distance = dx * dx + dy * dy;
            if (distance < least) {
                least = distance;
                nearest = screen;
            }
        }
        return nearest;
    }

    @Override
    public void delay(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (Screen screen : screens) {
            if (screen.capture != null) {
                screen.capture.close();
            }
        }
        if (windowService != null) {
            windowService.close();
        }
        release(conn, session);
    }

    // --- windows, through the OculiX GNOME Shell extension (see GnomeWindows) ---

    @Override
    public synchronized List<DesktopWaylandWindow> windows() {
        return gnomeWindows().windows();
    }

    @Override
    public synchronized boolean activate(long id) {
        return gnomeWindows().activate(id);
    }

    @Override
    public synchronized boolean closeWindow(long id) {
        return gnomeWindows().closeWindow(id);
    }

    @Override
    public synchronized boolean minimize(long id) {
        return gnomeWindows().minimize(id);
    }

    @Override
    public synchronized boolean maximize(long id) {
        return gnomeWindows().maximize(id);
    }

    @Override
    public synchronized boolean restore(long id) {
        return gnomeWindows().restore(id);
    }

    /**
     * {@inheritDoc}
     *
     * <p>On GNOME this is the part of the screen the window occupies: bring the
     * window to the front first, or the image shows what covers it.
     */
    @Override
    public synchronized BufferedImage captureWindow(long id) {
        for (DesktopWaylandWindow w : windows()) {
            if (w.id() == id) {
                if (w.minimized()) {
                    throw new WaylandRobotException("Window " + id + " is minimized: restore it before capturing");
                }
                return createScreenCapture(toStreamPixels(w.bounds()));
            }
        }
        throw new WaylandRobotException("No open window with id " + id);
    }

    /**
     * Turns a rectangle of the desktop, as the window list gives it, into the area
     * {@link #createScreenCapture} takes.
     *
     * <p>Mutter places windows in logical coordinates and announces the stream's
     * position and size in them too, while the frames of the stream, and so the
     * captures, are in pixels: on a display at 200 % a frame is twice as wide as
     * the announced size. The ratio of the two is the scale to apply.
     */
    private Rectangle toStreamPixels(Rectangle desktop) {
        // The monitor that holds most of the rectangle, in mutter's own coordinates.
        Screen holder = screens.get(0);
        long most = 0;
        for (Screen screen : screens) {
            Rectangle shared = desktop.intersection(new Rectangle(screen.x, screen.y, screen.width, screen.height));
            long size = shared.isEmpty() ? 0 : (long) shared.width * shared.height;
            if (size > most) {
                most = size;
                holder = screen;
            }
        }
        double[] scale = frameScale(holder);
        Rectangle on = bounds(holder);
        int left = (int) Math.floor((desktop.x - holder.x) * scale[0]);
        int top = (int) Math.floor((desktop.y - holder.y) * scale[1]);
        int right = (int) Math.ceil((desktop.x + desktop.width - holder.x) * scale[0]);
        int bottom = (int) Math.ceil((desktop.y + desktop.height - holder.y) * scale[1]);
        return new Rectangle(on.x + left, on.y + top, right - left, bottom - top);
    }

    /**
     * How many pixels of a frame one logical unit covers on a monitor, across and
     * down: 1 at a display scale of 100 %. Waits for the first frame of the
     * monitor's stream if none has arrived yet.
     */
    private double[] frameScale(Screen screen) {
        java.awt.Dimension frame = capture(screen).frameSize(FIRST_FRAME_TIMEOUT_MS);
        return new double[] {
            screen.width > 0 ? frame.width / (double) screen.width : 1,
            screen.height > 0 ? frame.height / (double) screen.height : 1};
    }

    /**
     * {@inheritDoc}
     *
     * <p>Read through the OculiX GNOME Shell extension. GNOME Shell reports whole
     * logical coordinates, converted here to the pixels {@link #mouseMove} takes:
     * on a scaled display the result can differ by a pixel or two from the
     * position last asked for. The first call may wait for the first frame of the
     * stream, whose size gives the scale.
     *
     * @throws WaylandRobotException if the extension is missing or does not answer
     */
    @Override
    public synchronized Point pointer() {
        Point logical = gnomeWindows().pointer();
        // The monitor the pointer is on, in mutter's own coordinates.
        Screen holder = screens.get(0);
        for (Screen screen : screens) {
            if (new Rectangle(screen.x, screen.y, screen.width, screen.height).contains(logical)) {
                holder = screen;
            }
        }
        double[] scale = frameScale(holder);
        Rectangle on = bounds(holder);
        return new Point(on.x + (int) Math.round((logical.x - holder.x) * scale[0]),
                on.y + (int) Math.round((logical.y - holder.y) * scale[1]));
    }

    /**
     * {@inheritDoc}
     *
     * <p>Read through the OculiX GNOME Shell extension.
     *
     * @throws WaylandRobotException if the extension is missing or does not answer
     */
    @Override
    public synchronized String clipboard() {
        return gnomeWindows().clipboard();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Written through the OculiX GNOME Shell extension: GNOME Shell holds the
     * text itself, which stays available after this robot is closed.
     *
     * @throws WaylandRobotException if the extension is missing or does not answer
     */
    @Override
    public synchronized void setClipboard(String text) {
        gnomeWindows().setClipboard(text);
    }

    private GnomeWindows gnomeWindows() {
        ensureOpen();
        if (windowService == null) {
            GnomeWindows service = new GnomeWindows();
            if (!service.isReady()) {
                service.close();
                throw new WaylandRobotException("The window functions need the OculiX GNOME Shell extension:"
                        + " run Setup install, then log out and back in once");
            }
            windowService = service;
        }
        return windowService;
    }

    // --- internals -----------------------------------------------------

    /**
     * Asks mutter which monitors make the desktop: one screen per logical monitor,
     * the primary first. Monitors that mirror each other show one image, and the
     * first of them stands for all.
     *
     * <p>When mutter does not answer in the expected form, the robot falls back on
     * the primary monitor alone, which an empty connector names: these are mutter's
     * private interfaces, and a robot that works on one screen is worth more than
     * none.
     */
    private static List<Screen> listScreens(DBusConnection connection) {
        List<Screen> found = new ArrayList<>();
        try {
            MutterDisplayStateTuple<UInt32, List<MutterMonitorStruct>, List<MutterLogicalMonitorStruct>,
                    Map<String, Variant<?>>> state = connection
                    .getRemoteObject(DC_BUS, DC_PATH, MutterDisplayConfigInterface.class).GetCurrentState();
            Variant<?> mode = state.properties.get("layout-mode");
            boolean physical = mode != null && mode.getValue() instanceof Number
                    && ((Number) mode.getValue()).intValue() == LAYOUT_PHYSICAL;
            for (MutterLogicalMonitorStruct logical : state.logicalMonitors) {
                if (logical.monitors.isEmpty()) {
                    continue;
                }
                // In the physical layout a monitor is as large in mutter's coordinates as in pixels.
                double ratio = physical || logical.scale <= 0 ? 1 : logical.scale;
                Screen screen = new Screen(logical.monitors.get(0).connector, ratio);
                if (logical.primary) {
                    found.add(0, screen);
                } else {
                    found.add(screen);
                }
            }
        } catch (Exception e) {
            LOG.warn("Mutter did not list its monitors: only the primary one is recorded", e);
            found.clear();
        }
        if (found.isEmpty()) {
            found.add(new Screen("", 1));
        }
        return found;
    }

    /** Subscribes before {@code Start}: the signals can fire as soon as the session starts. */
    private static void startAndAwaitNodes(DBusConnection connection,
            MutterRemoteDesktopSessionInterface rdSession, List<Screen> found) throws Exception {
        CountDownLatch added = new CountDownLatch(found.size());
        DBusSigHandler<MutterScreenCastStreamInterface.PipeWireStreamAdded> handler = signal -> {
            for (Screen screen : found) {
                if (screen.nodeId < 0 && screen.stream.equals(signal.getPath())) {
                    screen.nodeId = signal.getNodeId().longValue();
                    added.countDown();
                }
            }
        };
        connection.addSigHandler(MutterScreenCastStreamInterface.PipeWireStreamAdded.class, handler);
        try {
            rdSession.Start();
            if (!added.await(STREAM_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new WaylandRobotException("No PipeWire stream for " + added.getCount() + " of "
                        + found.size() + " monitor(s) after " + STREAM_TIMEOUT_SECONDS + " s");
            }
        } finally {
            connection.removeSigHandler(MutterScreenCastStreamInterface.PipeWireStreamAdded.class, handler);
        }
    }

    /**
     * Reads the stream's position and size: {x, y, width, height}. A missing
     * position is taken as 0,0 and a missing size as 0x0.
     */
    private static int[] readGeometry(DBusConnection connection, String streamPath) throws Exception {
        Map<String, ?> parameters = connection
                .getRemoteObject(SC_BUS, streamPath, Properties.class)
                .Get(SC_STREAM_IFACE, "Parameters");
        int[] position = readPair(parameters, "position");
        int[] size = readPair(parameters, "size");
        if (position == null || size == null) {
            LOG.warn("Stream {} lacks a usable position or size: {}", streamPath, parameters);
        }
        int[] xy = position == null ? new int[] {0, 0} : position;
        int[] wh = size == null ? new int[] {0, 0} : size;
        return new int[] {xy[0], xy[1], wh[0], wh[1]};
    }

    /** Reads an {@code (ii)} entry; Properties.Get unwraps the dictionary's variants, a direct call would not. */
    private static int[] readPair(Map<String, ?> parameters, String key) {
        Object value = parameters.get(key);
        if (value instanceof Variant) {
            value = ((Variant<?>) value).getValue();
        }
        if (value == null) {
            return null;
        }
        Object[] pair = PortalRobot.fields(value);
        if (pair.length == 2 && pair[0] instanceof Number && pair[1] instanceof Number) {
            return new int[] {((Number) pair[0]).intValue(), ((Number) pair[1]).intValue()};
        }
        return null;
    }

    private static void release(DBusConnection connection, MutterRemoteDesktopSessionInterface rdSession) {
        if (rdSession != null) {
            try {
                rdSession.Stop();
            } catch (Exception e) {
                LOG.debug("Stop raised; the session may never have started", e);
            }
        }
        if (connection != null) {
            try {
                connection.disconnect();
            } catch (Exception e) {
                LOG.warn("DBus disconnect raised; the session may already be torn down", e);
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new WaylandRobotException("MutterRobot is closed");
        }
    }

    private void sendButtons(int buttons, boolean pressed) {
        ensureOpen();
        try {
            if ((buttons & InputEvent.BUTTON1_DOWN_MASK) != 0) {
                session.NotifyPointerButton(BTN_LEFT, pressed);
            }
            if ((buttons & InputEvent.BUTTON2_DOWN_MASK) != 0) {
                session.NotifyPointerButton(BTN_MIDDLE, pressed);
            }
            if ((buttons & InputEvent.BUTTON3_DOWN_MASK) != 0) {
                session.NotifyPointerButton(BTN_RIGHT, pressed);
            }
        } catch (Exception e) {
            throw new WaylandRobotException("NotifyPointerButton failed", e);
        }
    }

    private void sendKey(int awtKeyCode, boolean pressed) {
        ensureOpen();
        int keysym = MutterKeysyms.fromAwt(awtKeyCode);
        if (keysym == MutterKeysyms.UNKNOWN) {
            throw new WaylandRobotException("Unsupported key code: " + awtKeyCode);
        }
        try {
            session.NotifyKeyboardKeysym(new UInt32(keysym), pressed);
        } catch (Exception e) {
            throw new WaylandRobotException("NotifyKeyboardKeysym failed", e);
        }
    }
}
