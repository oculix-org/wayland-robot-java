package org.oculix.wayland.robot;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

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
 * <p>An instance records the primary monitor. Coordinates are desktop coordinates;
 * other monitors are not reachable yet.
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

    private static final int BTN_LEFT = 0x110;
    private static final int BTN_RIGHT = 0x111;
    private static final int BTN_MIDDLE = 0x112;
    private static final UInt32 AXIS_VERTICAL = new UInt32(0);

    private static final long STREAM_TIMEOUT_SECONDS = 10;
    private static final long FIRST_FRAME_TIMEOUT_MS = 5000;

    private final DBusConnection conn;
    private final MutterRemoteDesktopSessionInterface session;
    private final String stream;
    private final long nodeId;
    private final int streamX;
    private final int streamY;
    private final int streamWidth;
    private final int streamHeight;

    /** Opened on the first {@link #createScreenCapture}, closed with the robot. */
    private PipeWireCapture capture;

    /** Opened on the first window call, closed with the robot. */
    private GnomeWindows windowService;

    private volatile boolean closed;

    /**
     * Opens a remote-desktop session with a linked recording of the primary monitor.
     *
     * @throws WaylandRobotException if the session bus or mutter's services are
     *     unavailable, or the stream does not appear in time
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
            DBusPath streamPath = connection
                    .getRemoteObject(SC_BUS, scPath.getPath(), MutterScreenCastSessionInterface.class)
                    .RecordMonitor("", Map.of());

            long node = startAndAwaitNode(connection, rdSession, streamPath.getPath());
            int[] geometry = readGeometry(connection, streamPath.getPath());

            this.conn = connection;
            this.session = rdSession;
            this.stream = streamPath.getPath();
            this.nodeId = node;
            this.streamX = geometry[0];
            this.streamY = geometry[1];
            this.streamWidth = geometry[2];
            this.streamHeight = geometry[3];
            LOG.debug("Mutter stream {} on node {} at {},{} size {}x{}",
                    stream, nodeId, streamX, streamY, streamWidth, streamHeight);
        } catch (Exception e) {
            release(connection, rdSession);
            throw new WaylandRobotException("Failed to open a mutter remote-desktop session", e);
        }
    }

    @Override
    public void mouseMove(int x, int y) {
        ensureOpen();
        try {
            session.NotifyPointerMotionAbsolute(stream, x - streamX, y - streamY);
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
     * <p>The first call starts a GStreamer pipeline on the stream; later calls copy
     * its latest frame. The cursor is not part of the image.
     *
     * @throws WaylandRobotException if GStreamer or its PipeWire plugin is missing,
     *     or no frame arrives
     */
    @Override
    public synchronized BufferedImage createScreenCapture(Rectangle area) {
        ensureOpen();
        if (capture == null) {
            capture = new PipeWireCapture(nodeId);
        }
        Rectangle inStream = new Rectangle(area.x - streamX, area.y - streamY, area.width, area.height);
        return capture.capture(inStream, FIRST_FRAME_TIMEOUT_MS);
    }

    /**
     * Returns where the recorded monitor sits and how large it is, as mutter
     * announces them: in its logical coordinates, those of the window list. On a
     * scaled display the frames of the stream are larger than this size, and it is
     * in the pixels of those frames that {@link #mouseMove} and
     * {@link #createScreenCapture} take their positions: mutter itself divides a
     * pointer position by the scale.
     *
     * @return the stream's position and size; width and height are 0 when mutter
     *     did not report them
     */
    public Rectangle getStreamBounds() {
        return new Rectangle(streamX, streamY, streamWidth, streamHeight);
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
        if (capture != null) {
            capture.close();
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
        double[] scale = frameScale();
        int left = (int) Math.floor((desktop.x - streamX) * scale[0]);
        int top = (int) Math.floor((desktop.y - streamY) * scale[1]);
        int right = (int) Math.ceil((desktop.x + desktop.width - streamX) * scale[0]);
        int bottom = (int) Math.ceil((desktop.y + desktop.height - streamY) * scale[1]);
        return new Rectangle(streamX + left, streamY + top, right - left, bottom - top);
    }

    /**
     * How many pixels of a frame one logical unit covers, across and down: 1 at a
     * display scale of 100 %. Waits for the first frame of the stream if none has
     * arrived yet.
     */
    private double[] frameScale() {
        if (capture == null) {
            capture = new PipeWireCapture(nodeId);
        }
        java.awt.Dimension frame = capture.frameSize(FIRST_FRAME_TIMEOUT_MS);
        return new double[] {
            streamWidth > 0 ? frame.width / (double) streamWidth : 1,
            streamHeight > 0 ? frame.height / (double) streamHeight : 1};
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
        double[] scale = frameScale();
        return new Point(streamX + (int) Math.round((logical.x - streamX) * scale[0]),
                streamY + (int) Math.round((logical.y - streamY) * scale[1]));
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

    /** Subscribes before {@code Start}: the signal can fire as soon as the session starts. */
    private static long startAndAwaitNode(DBusConnection connection,
            MutterRemoteDesktopSessionInterface rdSession, String streamPath) throws Exception {
        CountDownLatch added = new CountDownLatch(1);
        AtomicLong node = new AtomicLong();
        DBusSigHandler<MutterScreenCastStreamInterface.PipeWireStreamAdded> handler = signal -> {
            if (streamPath.equals(signal.getPath())) {
                node.set(signal.getNodeId().longValue());
                added.countDown();
            }
        };
        connection.addSigHandler(MutterScreenCastStreamInterface.PipeWireStreamAdded.class, handler);
        try {
            rdSession.Start();
            if (!added.await(STREAM_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new WaylandRobotException("No PipeWire stream after " + STREAM_TIMEOUT_SECONDS + " s");
            }
            return node.get();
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
