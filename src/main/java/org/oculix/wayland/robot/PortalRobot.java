package org.oculix.wayland.robot;

import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.Struct;
import org.freedesktop.dbus.connections.impl.DBusConnection;
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder;
import org.freedesktop.dbus.interfaces.Properties;
import org.freedesktop.dbus.types.UInt32;
import org.freedesktop.dbus.types.Variant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link WaylandRobot} implementation backed by {@code xdg-desktop-portal}'s
 * {@code RemoteDesktop} interface, over DBus.
 *
 * <p>On construction this class:
 * <ol>
 *   <li>opens the user session DBus,
 *   <li>obtains a proxy on {@code /org/freedesktop/portal/desktop},
 *   <li>negotiates a {@code RemoteDesktop} session — which triggers the
 *       portal consent dialog on first use.
 * </ol>
 *
 * <p>Input methods translate AWT-style codes (the bitmasks of
 * {@link InputEvent} and the {@link java.awt.event.KeyEvent} {@code VK_*} integers) into
 * the evdev codes the portal expects ({@link EvdevCodes}). An evdev code names
 * a key, not a character: the desktop's layout decides what it types.
 *
 * <p>This class is thread-safe for individual method calls; concurrent use
 * across threads is supported by the underlying DBus connection, but the
 * portal session itself is single-owner.
 */
public final class PortalRobot implements WaylandRobot {

    private static final Logger LOG = LoggerFactory.getLogger(PortalRobot.class);

    private static final String PORTAL_SERVICE = "org.freedesktop.portal.Desktop";
    private static final String PORTAL_PATH = "/org/freedesktop/portal/desktop";

    /** {@code RemoteDesktop} {@code DeviceType} bitmask values, per the portal spec. */
    private static final int DEVICE_KEYBOARD = 1;
    private static final int DEVICE_POINTER = 2;
    private static final int DEVICE_TOUCHSCREEN = 4;

    /** {@code ScreenCast} {@code SourceType} value for a whole monitor, per the portal spec. */
    private static final int SOURCE_MONITOR = 1;

    /** {@code persist_mode} value: the permission stays until the user revokes it. */
    private static final int PERSIST_UNTIL_REVOKED = 2;

    /** {@code false} asks for consent on every session and stores no token. */
    private static final String PERSIST_PROPERTY = "wayland.robot.portal.persist";

    private static final String REMOTE_DESKTOP_IFACE = "org.freedesktop.portal.RemoteDesktop";

    /** Default consent dialog timeout — generous; the user may take their time. */
    private static final long CONSENT_TIMEOUT_SECONDS = 120;

    /** How long the first capture waits for the stream's first frame. */
    private static final long FIRST_FRAME_TIMEOUT_MS = 5000;

    private final DBusConnection conn;
    private final RemoteDesktopInterface portal;
    private final ScreenCastInterface screenCast;
    private final DBusPath session;

    /**
     * The screen-cast stream that absolute pointer motion is relative to, read
     * from the {@code Start} response; null when the portal returned no stream.
     */
    private UInt32 streamNode;
    private int streamX;
    private int streamY;

    /** Opened on the first {@link #createScreenCapture}, closed with the robot. */
    private PipeWireCapture capture;

    private volatile boolean closed;

    /**
     * Open a portal session synchronously. The constructor blocks until the
     * user dismisses the consent dialog (success or cancel) or the timeout
     * elapses.
     *
     * @throws WaylandRobotException if DBus is unavailable, the portal is not
     *     present, or the user denies consent.
     */
    public PortalRobot() {
        DBusConnection connection = null;
        try {
            // A connection of its own, like the other engines: dbus-java shares one
            // connection per bus by default, and a shared one only really closes, and
            // releases the PipeWire file descriptor received on it, when its last user leaves.
            connection = DBusConnectionBuilder.forSessionBus().withShared(false).build();
            this.conn = connection;
            this.portal = conn.getRemoteObject(PORTAL_SERVICE, PORTAL_PATH, RemoteDesktopInterface.class);
            this.screenCast = conn.getRemoteObject(PORTAL_SERVICE, PORTAL_PATH, ScreenCastInterface.class);
            this.session = negotiateSession();
        } catch (Exception e) {
            if (connection != null) {
                try {
                    connection.disconnect();
                } catch (Exception ignored) {
                    // nothing left to release
                }
            }
            throw new WaylandRobotException("Failed to initialize portal session", e);
        }
    }

    @Override
    public void mouseMove(int x, int y) {
        ensureOpen();
        if (streamNode == null) {
            throw new WaylandRobotException("mouseMove needs a screen-cast stream, and the portal returned none");
        }
        try {
            // Absolute motion is relative to the stream's top-left corner, while
            // callers pass desktop coordinates.
            portal.NotifyPointerMotionAbsolute(session, Map.of(), streamNode, x - streamX, y - streamY);
        } catch (Exception e) {
            throw new WaylandRobotException("NotifyPointerMotionAbsolute failed", e);
        }
    }

    @Override
    public void mousePress(int buttons) {
        sendMouseButtons(buttons, true);
    }

    @Override
    public void mouseRelease(int buttons) {
        sendMouseButtons(buttons, false);
    }

    @Override
    public void mouseWheel(int wheelAmt) {
        ensureOpen();
        try {
            portal.NotifyPointerAxisDiscrete(session, Map.of(), new UInt32(0), wheelAmt);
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
     * <p>Reads the screen-cast stream granted with the session: the first call
     * opens the PipeWire remote and starts a GStreamer pipeline, later calls copy
     * the latest frame. Coordinates are desktop coordinates; the stream position
     * is subtracted, and at a display scale other than 100 % stream pixels and
     * desktop coordinates differ.
     *
     * @throws WaylandRobotException if the portal granted no stream, GStreamer or
     *     its PipeWire plugin is missing, or no frame arrives
     */
    @Override
    public synchronized BufferedImage createScreenCapture(Rectangle area) {
        ensureOpen();
        if (streamNode == null) {
            throw new WaylandRobotException("createScreenCapture needs a screen-cast stream, and the portal returned none");
        }
        if (capture == null) {
            int fd;
            try {
                fd = screenCast.OpenPipeWireRemote(session, Map.of()).getIntFileDescriptor();
            } catch (Exception e) {
                throw new WaylandRobotException("OpenPipeWireRemote failed", e);
            }
            capture = new PipeWireCapture(fd, streamNode.longValue());
        }
        Rectangle inStream = new Rectangle(area.x - streamX, area.y - streamY, area.width, area.height);
        return capture.capture(inStream, FIRST_FRAME_TIMEOUT_MS);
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
        if (closed) return;
        closed = true;
        if (capture != null) {
            capture.close();
        }
        closeSession(session);
        try {
            conn.disconnect();
        } catch (Exception e) {
            LOG.warn("DBus disconnect raised; the session may already be torn down", e);
        }
    }

    // --- internals -----------------------------------------------------

    /**
     * Ends a portal session: a desktop left with an open session keeps its screen
     * share alive, and the next session can then wait for a Start that never completes.
     */
    private void closeSession(DBusPath sessionPath) {
        try {
            conn.getRemoteObject(PORTAL_SERVICE, sessionPath.getPath(), SessionInterface.class).Close();
        } catch (Exception e) {
            LOG.debug("Closing the portal session raised; it may already be gone", e);
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new WaylandRobotException("PortalRobot is closed");
        }
    }

    private void sendMouseButtons(int buttons, boolean press) {
        ensureOpen();
        UInt32 state = new UInt32(press ? 1 : 0);
        try {
            if ((buttons & InputEvent.BUTTON1_DOWN_MASK) != 0) {
                portal.NotifyPointerButton(session, Map.of(), EvdevCodes.BTN_LEFT, state);
            }
            if ((buttons & InputEvent.BUTTON2_DOWN_MASK) != 0) {
                portal.NotifyPointerButton(session, Map.of(), EvdevCodes.BTN_MIDDLE, state);
            }
            if ((buttons & InputEvent.BUTTON3_DOWN_MASK) != 0) {
                portal.NotifyPointerButton(session, Map.of(), EvdevCodes.BTN_RIGHT, state);
            }
        } catch (Exception e) {
            throw new WaylandRobotException("NotifyPointerButton failed", e);
        }
    }

    private void sendKey(int awtKeyCode, boolean press) {
        ensureOpen();
        int evdev = EvdevCodes.keyFromAwt(awtKeyCode);
        if (evdev < 0) {
            throw new WaylandRobotException("Unsupported key code: " + awtKeyCode);
        }
        try {
            portal.NotifyKeyboardKeycode(session, Map.of(), evdev, new UInt32(press ? 1 : 0));
        } catch (Exception e) {
            throw new WaylandRobotException("NotifyKeyboardKeycode failed", e);
        }
    }

    private DBusPath negotiateSession() throws Exception {
        // 1. CreateSession — handle + session token must be unique per call.
        Map<String, Variant<?>> createOpts = new HashMap<>();
        String sessionToken = "wayrobot_" + UUID.randomUUID().toString().replace("-", "");
        createOpts.put("session_handle_token", new Variant<>(sessionToken));
        String createToken = newToken();
        createOpts.put("handle_token", new Variant<>(createToken));
        Map<String, Variant<?>> createResult =
                request("CreateSession", createToken, () -> portal.CreateSession(createOpts));
        Variant<?> sessionHandleVariant = createResult.get("session_handle");
        if (sessionHandleVariant == null) {
            throw new WaylandRobotException("CreateSession returned no session_handle");
        }
        DBusPath sessionPath = new DBusPath((String) sessionHandleVariant.getValue());
        try {
            selectAndStart(sessionPath);
        } catch (Exception e) {
            // The session exists from here on: a refusal or a timeout must not leave it open.
            closeSession(sessionPath);
            throw e;
        }
        return sessionPath;
    }

    /** Steps 2 to 4 of the negotiation, on a session that exists. */
    private void selectAndStart(DBusPath sessionPath) throws Exception {
        // 2. SelectDevices — keyboard + pointer.
        Map<String, Variant<?>> selectOpts = new HashMap<>();
        selectOpts.put("types", new Variant<>(new UInt32(DEVICE_KEYBOARD | DEVICE_POINTER)));
        // Ask for a session that survives this run, and present the token of the
        // previous one: an accepted token restores the session without a dialog,
        // a refused one is ignored by the portal and the user is asked as usual.
        // For a session with a screen cast, persistence is set here only.
        boolean persist = persistenceSupported();
        if (persist) {
            selectOpts.put("persist_mode", new Variant<>(new UInt32(PERSIST_UNTIL_REVOKED)));
            String stored = PortalToken.load();
            if (stored != null) {
                selectOpts.put("restore_token", new Variant<>(stored));
            }
        }
        String selectToken = newToken();
        selectOpts.put("handle_token", new Variant<>(selectToken));
        request("SelectDevices", selectToken, () -> portal.SelectDevices(sessionPath, selectOpts));

        // 3. SelectSources — one monitor, on the same session. Absolute pointer
        //    motion is only accepted relative to a screen-cast stream, so without
        //    this step NotifyPointerMotionAbsolute fails with "Invalid position".
        Map<String, Variant<?>> sourceOpts = new HashMap<>();
        sourceOpts.put("types", new Variant<>(new UInt32(SOURCE_MONITOR)));
        sourceOpts.put("multiple", new Variant<>(Boolean.FALSE));
        String sourceToken = newToken();
        sourceOpts.put("handle_token", new Variant<>(sourceToken));
        request("SelectSources", sourceToken, () -> screenCast.SelectSources(sessionPath, sourceOpts));

        // 4. Start — this is the call that triggers the user consent dialog.
        //    Its result lists the granted streams.
        Map<String, Variant<?>> startOpts = new HashMap<>();
        String startToken = newToken();
        startOpts.put("handle_token", new Variant<>(startToken));
        Map<String, Variant<?>> startResult =
                request("Start", startToken, () -> portal.Start(sessionPath, "", startOpts));
        readStream(startResult);
        if (persist) {
            // A token works once: keep the new one, or forget the used one.
            Variant<?> token = startResult == null ? null : startResult.get("restore_token");
            PortalToken.save(token == null ? null : String.valueOf(token.getValue()));
        }
    }

    /**
     * Reads the first stream of a {@code Start} response: {@code streams} is
     * {@code a(ua{sv})}, a PipeWire node id and properties such as
     * {@code position} {@code (ii)}. A response without streams leaves
     * {@link #streamNode} null, and {@link #mouseMove} then says so.
     */
    private void readStream(Map<String, Variant<?>> startResult) {
        Variant<?> streams = startResult == null ? null : startResult.get("streams");
        if (streams == null || !(streams.getValue() instanceof List) || ((List<?>) streams.getValue()).isEmpty()) {
            LOG.warn("Start returned no screen-cast stream; absolute pointer motion is unavailable");
            return;
        }
        Object[] stream = fields(((List<?>) streams.getValue()).get(0));
        if (stream.length < 1 || !(stream[0] instanceof Number)) {
            throw new WaylandRobotException("Unexpected stream entry in the Start response: " + java.util.Arrays.toString(stream));
        }
        streamNode = new UInt32(((Number) stream[0]).longValue());
        if (stream.length > 1 && stream[1] instanceof Map) {
            Object position = ((Map<?, ?>) stream[1]).get("position");
            if (position instanceof Variant) {
                Object[] xy = fields(((Variant<?>) position).getValue());
                if (xy.length == 2 && xy[0] instanceof Number && xy[1] instanceof Number) {
                    streamX = ((Number) xy[0]).intValue();
                    streamY = ((Number) xy[1]).intValue();
                }
            }
        }
        LOG.debug("Screen-cast stream {} at {},{}", streamNode, streamX, streamY);
    }

    /** The members of a DBus struct, whether dbus-java returns it as a {@link Struct}, an array or a list. */
    static Object[] fields(Object value) {
        if (value instanceof Struct) {
            return ((Struct) value).getParameters();
        }
        if (value instanceof Object[]) {
            return (Object[]) value;
        }
        if (value instanceof List) {
            return ((List<?>) value).toArray();
        }
        return new Object[] {value};
    }

    /**
     * Tells whether the portal can keep a session between runs: version 2 of
     * its {@code RemoteDesktop} interface, unless {@code wayland.robot.portal.persist}
     * is {@code false}.
     */
    private boolean persistenceSupported() {
        if ("false".equalsIgnoreCase(System.getProperty(PERSIST_PROPERTY))) {
            return false;
        }
        try {
            Object version = conn.getRemoteObject(PORTAL_SERVICE, PORTAL_PATH, Properties.class)
                    .Get(REMOTE_DESKTOP_IFACE, "version");
            return version instanceof Number && ((Number) version).intValue() >= 2;
        } catch (Exception e) {
            LOG.debug("Cannot read the RemoteDesktop portal version; asking without persistence", e);
            return false;
        }
    }

    /** A portal method that returns the path of its request object. */
    @FunctionalInterface
    private interface PortalCall {
        DBusPath call() throws Exception;
    }

    private static String newToken() {
        return "wr_" + UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * Sends one portal request and waits for its {@code Response} signal.
     *
     * <p>The portal answers on a request object whose path is known before the
     * call: {@code /org/freedesktop/portal/desktop/request/SENDER/TOKEN}, where
     * SENDER is this connection's unique name without its colon and with dots as
     * underscores, and TOKEN the {@code handle_token} of the call. The handler is
     * therefore registered first and the call sent second. A request that needs
     * no dialog, such as {@code CreateSession}, is answered at once: subscribing
     * after the call misses that answer and waits for the whole timeout.
     *
     * @param step the portal method, for error messages
     * @param token the {@code handle_token} put in the call's options
     * @param call the portal call
     * @return the results of the response
     * @throws WaylandRobotException if the portal does not answer in time, or the
     *     request is refused or cancelled
     */
    private Map<String, Variant<?>> request(String step, String token, PortalCall call) throws Exception {
        String sender = conn.getUniqueName().substring(1).replace('.', '_');
        String expected = PORTAL_PATH + "/request/" + sender + "/" + token;
        // A portal older than 0.9 picks the path itself: the returned one is accepted too.
        AtomicReference<String> returned = new AtomicReference<>(expected);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<RequestInterface.Response> ref = new AtomicReference<>();

        var handler = (org.freedesktop.dbus.interfaces.DBusSigHandler<RequestInterface.Response>) sig -> {
            String path = sig.getPath();
            if (path.equals(expected) || path.equals(returned.get())) {
                ref.set(sig);
                latch.countDown();
            }
        };
        conn.addSigHandler(RequestInterface.Response.class, handler);
        try {
            DBusPath requestPath = call.call();
            if (requestPath != null) {
                returned.set(requestPath.getPath());
            }
            if (!latch.await(CONSENT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new WaylandRobotException(step + ": the portal did not answer within "
                        + CONSENT_TIMEOUT_SECONDS + " s");
            }
        } finally {
            conn.removeSigHandler(RequestInterface.Response.class, handler);
        }

        RequestInterface.Response resp = ref.get();
        int code = (int) resp.getResponse().longValue();
        if (code != 0) {
            throw new WaylandRobotException(step + " was refused or cancelled (portal response " + code + ")");
        }
        return resp.getResults();
    }
}
