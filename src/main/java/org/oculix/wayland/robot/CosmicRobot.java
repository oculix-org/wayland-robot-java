package org.oculix.wayland.robot;

import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link WaylandRobot} for COSMIC, with no consent dialog: the counterpart of
 * {@link MutterRobot} on GNOME.
 *
 * <ul>
 *   <li>pointer: {@link UinputPointer}, a virtual mouse through {@code /dev/uinput},
 *       since COSMIC offers no virtual pointer protocol;</li>
 *   <li>keyboard: the Wayland virtual keyboard protocol, with this library's layout;</li>
 *   <li>capture: the standard Wayland image copy protocol, for the screen or one window;</li>
 *   <li>windows: {@code ext_foreign_toplevel_list_v1} and COSMIC's toplevel protocols.</li>
 * </ul>
 *
 * <p>COSMIC offers these protocols to programs that are not sandboxed. The robot
 * talks to the compositor over its Wayland socket, in Java: no native library is
 * shipped. One instance works with the first output.
 *
 * <p>One unit for everything: the pixels of the output's current mode. A capture
 * has that size, and {@link #mouseMove} takes a position in it, so that a point
 * found in a capture is the point to click, whatever the display scale.
 */
public final class CosmicRobot implements WaylandRobot {

    /** The protocols this robot needs from the compositor. */
    static final String[] REQUIRED = {
        "wl_seat", "wl_output", "wl_shm",
        "zwp_virtual_keyboard_manager_v1",
        "ext_image_copy_capture_manager_v1",
        "ext_output_image_capture_source_manager_v1",
        "ext_foreign_toplevel_list_v1",
        "zcosmic_toplevel_info_v1",
        "zcosmic_toplevel_manager_v1",
    };

    private static final int OUTPUT_EVENT_MODE = 1;
    private static final int MODE_CURRENT = 0x1;
    // zxdg_output_manager_v1 / zxdg_output_v1
    private static final String XDG_OUTPUT_MANAGER = "zxdg_output_manager_v1";
    private static final int XDG_MANAGER_GET_XDG_OUTPUT = 1;
    private static final int XDG_OUTPUT_LOGICAL_SIZE = 1;

    private final WaylandConnection wayland;
    private final VirtualKeyboard keyboard;
    private final WaylandCapture capture;
    private final CosmicToplevels windows;
    private final UinputPointer pointer;
    private final int width;
    private final int height;
    /**
     * The output's size in the compositor's logical coordinates, the unit it places
     * windows in; 0 until known. Kept up to date by the compositor: it changes when
     * the user changes the display scale.
     */
    private final int[] logical = new int[2];
    private boolean closed;

    /**
     * Connects to the compositor and creates the virtual devices.
     *
     * @throws WaylandRobotException if the compositor lacks a protocol, or
     *     {@code /dev/uinput} is not writable
     */
    public CosmicRobot() {
        wayland = WaylandConnection.open();
        VirtualKeyboard kb = null;
        UinputPointer ptr = null;
        try {
            List<String> missing = new ArrayList<>();
            for (String p : REQUIRED) {
                if (!wayland.globals().containsKey(p)) {
                    missing.add(p);
                }
            }
            if (!missing.isEmpty()) {
                throw new WaylandRobotException("The compositor lacks " + String.join(", ", missing));
            }
            int seat = wayland.bind("wl_seat", 1);
            int output = wayland.bind("wl_output", 2);
            int[] mode = new int[2];   // width, height
            wayland.on(output, m -> {
                if (m.opcode == OUTPUT_EVENT_MODE) {
                    int flags = m.uint();
                    int w = m.uint();
                    int h = m.uint();
                    if ((flags & MODE_CURRENT) != 0) {
                        mode[0] = w;
                        mode[1] = h;
                    }
                }
            });
            wayland.roundtrip();
            if (mode[0] <= 0 || mode[1] <= 0) {
                throw new WaylandRobotException("The compositor reported no current mode for its output");
            }
            if (wayland.globals().containsKey(XDG_OUTPUT_MANAGER)) {
                int manager = wayland.bind(XDG_OUTPUT_MANAGER, 1);
                int xdgOutput = wayland.newId();
                wayland.on(xdgOutput, m -> {
                    if (m.opcode == XDG_OUTPUT_LOGICAL_SIZE) {
                        logical[0] = m.uint();
                        logical[1] = m.uint();
                    }
                });
                wayland.send(manager, XDG_MANAGER_GET_XDG_OUTPUT,
                        new WaylandConnection.Args().uint(xdgOutput).uint(output));
                wayland.roundtrip();
            }
            // The pointer's range is the mode itself, the size of a capture. The kernel
            // device reports a position in that range and the compositor spreads the
            // range over the output, so the display scale never enters the arithmetic.
            // Dividing by wl_output's scale was wrong twice: it put the pointer in
            // another unit than the captures, and that scale is a rounded-up integer,
            // 2 for a display at 125 %.
            width = mode[0];
            height = mode[1];
            kb = new VirtualKeyboard(wayland, seat);
            capture = new WaylandCapture(wayland, output);
            windows = new CosmicToplevels(wayland, seat);
            ptr = new UinputPointer(width, height);
        } catch (RuntimeException e) {
            if (ptr != null) {
                ptr.close();
            }
            wayland.close();
            throw e;
        }
        keyboard = kb;
        pointer = ptr;
    }

    @Override
    public synchronized void mouseMove(int x, int y) {
        ensureOpen();
        pointer.mouseMove(x, y);
    }

    @Override
    public synchronized void mousePress(int buttons) {
        ensureOpen();
        pointer.mousePress(buttons);
    }

    @Override
    public synchronized void mouseRelease(int buttons) {
        ensureOpen();
        pointer.mouseRelease(buttons);
    }

    @Override
    public synchronized void mouseWheel(int wheelAmt) {
        ensureOpen();
        pointer.mouseWheel(wheelAmt);
    }

    @Override
    public synchronized void keyPress(int keycode) {
        ensureOpen();
        keyboard.key(keycode, true);
    }

    @Override
    public synchronized void keyRelease(int keycode) {
        ensureOpen();
        keyboard.key(keycode, false);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Copies the whole output, then returns the part asked for. Whether the
     * cursor appears depends on the compositor: it is in the image when the
     * cursor is drawn into the frame, as on a machine without a hardware cursor.
     */
    @Override
    public synchronized BufferedImage createScreenCapture(Rectangle area) {
        ensureOpen();
        BufferedImage full = capture.screen();
        Rectangle clipped = area.intersection(new Rectangle(0, 0, full.getWidth(), full.getHeight()));
        if (clipped.isEmpty()) {
            throw new WaylandRobotException("Capture area " + area + " is outside the "
                    + full.getWidth() + "x" + full.getHeight() + " screen");
        }
        if (clipped.equals(new Rectangle(0, 0, full.getWidth(), full.getHeight()))) {
            return full;
        }
        BufferedImage part = new BufferedImage(clipped.width, clipped.height, BufferedImage.TYPE_INT_RGB);
        Graphics g = part.getGraphics();
        try {
            g.drawImage(full.getSubimage(clipped.x, clipped.y, clipped.width, clipped.height), 0, 0, null);
        } finally {
            g.dispose();
        }
        return part;
    }

    /**
     * Captures one window as the compositor draws it, even when another window
     * covers it.
     *
     * @param id a window id from {@link #windows()}
     * @return the window's content
     * @throws WaylandRobotException if no such window is open
     */
    @Override
    public synchronized BufferedImage captureWindow(long id) {
        ensureOpen();
        int handle = windows.foreignHandle(id);
        if (handle == 0) {
            throw new WaylandRobotException("No open window with id " + id);
        }
        return capture.window(handle);
    }

    /**
     * Lists the open windows. Their bounds are in the unit of captures and of the
     * pointer, the pixels of the output: the area of a window can be captured or
     * clicked as it is. The compositor gives them in its logical coordinates, which
     * differ at a display scale other than 100 %; they are converted here. A window
     * the compositor has not placed yet has empty bounds.
     *
     * @return the windows, with title, application id, state and position
     */
    @Override
    public synchronized List<DesktopWaylandWindow> windows() {
        ensureOpen();
        List<DesktopWaylandWindow> listed = windows.windows();
        double sx = logical[0] > 0 ? width / (double) logical[0] : 1;
        double sy = logical[1] > 0 ? height / (double) logical[1] : 1;
        if (sx == 1 && sy == 1) {
            return listed;
        }
        List<DesktopWaylandWindow> inPixels = new ArrayList<>(listed.size());
        for (DesktopWaylandWindow w : listed) {
            Rectangle b = w.bounds();
            int left = (int) Math.round(b.x * sx);
            int top = (int) Math.round(b.y * sy);
            int right = (int) Math.round((b.x + b.width) * sx);
            int bottom = (int) Math.round((b.y + b.height) * sy);
            inPixels.add(new DesktopWaylandWindow(w.id(), w.title(), w.wmClass(), w.pid(), w.focused(),
                    w.minimized(), w.maximized(), new Rectangle(left, top, right - left, bottom - top)));
        }
        return inPixels;
    }

    /**
     * Brings a window to the front and gives it the focus.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open
     */
    @Override
    public synchronized boolean activate(long id) {
        ensureOpen();
        return windows.activate(id);
    }

    /**
     * Asks a window to close, as its close button would.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open
     */
    @Override
    public synchronized boolean closeWindow(long id) {
        ensureOpen();
        return windows.close(id);
    }

    /**
     * Minimizes a window.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open
     */
    @Override
    public synchronized boolean minimize(long id) {
        ensureOpen();
        return windows.minimize(id);
    }

    /**
     * Maximizes a window.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open
     */
    @Override
    public synchronized boolean maximize(long id) {
        ensureOpen();
        return windows.maximize(id);
    }

    /**
     * Returns a window to its normal state and gives it the focus.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open
     */
    @Override
    public synchronized boolean restore(long id) {
        ensureOpen();
        return windows.restore(id);
    }

    /**
     * The size of the screen, in the pixels of the output's mode: the size of a
     * whole capture and the range {@link #mouseMove} covers.
     *
     * @return width and height
     */
    public Rectangle getBounds() {
        return new Rectangle(0, 0, width, height);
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
        try {
            keyboard.destroy();
        } catch (WaylandRobotException e) {
            // the connection is going away anyway
        }
        pointer.close();
        wayland.close();
    }

    private void ensureOpen() {
        if (closed) {
            throw new WaylandRobotException("CosmicRobot is closed");
        }
    }
}
