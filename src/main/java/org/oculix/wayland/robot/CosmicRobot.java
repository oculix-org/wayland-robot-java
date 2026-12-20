package org.oculix.wayland.robot;

import java.awt.Graphics;
import java.awt.Point;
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
 * shipped. One instance works with every output of the session.
 *
 * <p>One unit for everything: the pixels of an output's current mode. A capture
 * has that size, and {@link #mouseMove} takes a position in it, so that a point
 * found in a capture is the point to click, whatever the display scale.
 *
 * <p>With several outputs, positions are those of the whole desktop: each output
 * sits where the compositor places it, see {@link #screens()}. A capture is
 * taken from the output that holds most of the area asked for. COSMIC spreads
 * the position a virtual mouse reports over the output that holds the pointer,
 * and over no other: to reach another output, the robot first walks the pointer
 * there with a second virtual mouse, one that reports movements, then places it.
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

    // wl_seat
    private static final int SEAT_GET_POINTER = 0;
    private static final int SEAT_EVENT_CAPABILITIES = 0;
    private static final int SEAT_CAPABILITY_POINTER = 0x1;
    private static final int OUTPUT_EVENT_MODE = 1;
    private static final int MODE_CURRENT = 0x1;
    // zxdg_output_manager_v1 / zxdg_output_v1
    private static final String XDG_OUTPUT_MANAGER = "zxdg_output_manager_v1";
    private static final int XDG_MANAGER_GET_XDG_OUTPUT = 1;
    private static final int XDG_OUTPUT_LOGICAL_POSITION = 0;
    private static final int XDG_OUTPUT_LOGICAL_SIZE = 1;

    /** How long the pointer is given to reach another output. */
    private static final int WALK_TIMEOUT_MS = 3000;
    /** Time for the compositor to apply one movement before the pointer is read again. */
    private static final int WALK_STEP_MS = 10;

    /** One screen of the session. */
    private static final class Output {
        /** The {@code wl_output} this client bound. */
        final int id;
        /** The current mode as the compositor last announced it: width, height. */
        final int[] mode = new int[2];
        /** The mode when the robot was created, in pixels: the size of a capture, the range of {@link #pointer}. */
        int width;
        int height;
        /**
         * Position and size in the compositor's logical coordinates, the unit it
         * places outputs and windows in: x, y, width, height; a size of 0 until
         * known. Kept up to date by the compositor: the size changes when the user
         * changes the display scale.
         */
        final int[] logical = new int[4];
        /** The virtual mouse whose range is this output's mode; outputs of the same mode share one. */
        UinputPointer pointer;

        Output(int id) {
            this.id = id;
        }
    }

    /** Where the pointer is. */
    private static final class Spot {
        final Output output;
        /** The position on the desktop, in the unit of {@link #mouseMove}. */
        final Point at;

        Spot(Output output, Point at) {
            this.output = output;
            this.at = at;
        }
    }

    private final WaylandConnection wayland;
    private final VirtualKeyboard keyboard;
    private final WaylandCapture capture;
    private final CosmicToplevels windows;
    /** The outputs, in the order the compositor announced them. */
    private final List<Output> outputs = new ArrayList<>();
    /** The virtual mice that report positions: one per distinct mode among the outputs. */
    private final List<UinputPointer> pointers = new ArrayList<>();
    /** Buttons and wheel go through this one: every mouse of the seat drives its one pointer. */
    private final UinputPointer pointer;
    /** The virtual mouse that reports movements, created the first time the pointer has to change output. */
    private UinputPointer walker;
    private final WaylandClipboard clipboard = new WaylandClipboard();
    private final int seat;
    /** The seat's capabilities, as the compositor last announced them. */
    private final int[] seatCapabilities = new int[1];
    /** The seat's {@code wl_pointer}, asked for on the first {@link #pointer()}; 0 until then. */
    private int seatPointer;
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
            seat = wayland.bind("wl_seat", 1);
            wayland.on(seat, m -> {
                if (m.opcode == SEAT_EVENT_CAPABILITIES) {
                    seatCapabilities[0] = m.uint();
                }
            });
            // wl_output is announced once per screen: each one is bound.
            for (WaylandConnection.Global global : wayland.globals("wl_output")) {
                Output o = new Output(wayland.bind(global, 2));
                wayland.on(o.id, m -> {
                    if (m.opcode == OUTPUT_EVENT_MODE) {
                        int flags = m.uint();
                        int w = m.uint();
                        int h = m.uint();
                        if ((flags & MODE_CURRENT) != 0) {
                            o.mode[0] = w;
                            o.mode[1] = h;
                        }
                    }
                });
                outputs.add(o);
            }
            wayland.roundtrip();
            for (Output o : outputs) {
                if (o.mode[0] <= 0 || o.mode[1] <= 0) {
                    throw new WaylandRobotException("The compositor reported no current mode for one of its "
                            + outputs.size() + " outputs");
                }
                o.width = o.mode[0];
                o.height = o.mode[1];
            }
            if (wayland.globals().containsKey(XDG_OUTPUT_MANAGER)) {
                int manager = wayland.bind(XDG_OUTPUT_MANAGER, 1);
                for (Output o : outputs) {
                    int xdgOutput = wayland.newId();
                    wayland.on(xdgOutput, m -> {
                        if (m.opcode == XDG_OUTPUT_LOGICAL_POSITION) {
                            o.logical[0] = m.uint();
                            o.logical[1] = m.uint();
                        } else if (m.opcode == XDG_OUTPUT_LOGICAL_SIZE) {
                            o.logical[2] = m.uint();
                            o.logical[3] = m.uint();
                        }
                    });
                    wayland.send(manager, XDG_MANAGER_GET_XDG_OUTPUT,
                            new WaylandConnection.Args().uint(xdgOutput).uint(o.id));
                }
                wayland.roundtrip();
            } else if (outputs.size() > 1) {
                throw new WaylandRobotException("The compositor lacks " + XDG_OUTPUT_MANAGER
                        + ", which says where each of its " + outputs.size() + " outputs sits");
            }
            kb = new VirtualKeyboard(wayland, seat);
            capture = new WaylandCapture(wayland);
            windows = new CosmicToplevels(wayland, seat);
            // A pointer's range is the mode itself, the size of a capture. The kernel
            // device reports a position in that range and the compositor spreads the
            // range over the output, so the display scale never enters the arithmetic.
            // Dividing by wl_output's scale was wrong twice: it put the pointer in
            // another unit than the captures, and that scale is a rounded-up integer,
            // 2 for a display at 125 %. Outputs of different modes need each their own
            // range, hence one device per distinct mode.
            for (Output o : outputs) {
                for (Output earlier : outputs) {
                    if (earlier.pointer != null && earlier.width == o.width && earlier.height == o.height) {
                        o.pointer = earlier.pointer;
                        break;
                    }
                }
                if (o.pointer == null) {
                    o.pointer = new UinputPointer(o.width, o.height);
                    pointers.add(o.pointer);
                }
            }
        } catch (RuntimeException e) {
            for (UinputPointer created : pointers) {
                created.close();
            }
            wayland.close();
            throw e;
        }
        keyboard = kb;
        pointer = outputs.get(0).pointer;
    }

    /**
     * {@inheritDoc}
     *
     * <p>The position is one of the whole desktop. A point outside every output
     * goes to the nearest edge of the nearest one. When the pointer is on another
     * output than the point, it is first walked onto the right one.
     *
     * @throws WaylandRobotException with several outputs, if the compositor does
     *     not say where the pointer is, or the pointer does not reach the output
     */
    @Override
    public synchronized void mouseMove(int x, int y) {
        ensureOpen();
        Output target = outputNear(x, y);
        Rectangle on = bounds(target);
        if (outputs.size() > 1) {
            walkOnto(target);
        }
        target.pointer.mouseMove(x - on.x, y - on.y);
    }

    /**
     * Brings the pointer onto an output, if it is on another one.
     *
     * <p>COSMIC spreads the position a virtual mouse reports over the output that
     * holds the pointer: a position alone never leaves that output. A movement
     * does: the compositor adds it to the pointer's position and takes the output
     * the result falls in, or keeps the pointer against the edge when it falls in
     * none. How far a movement carries is not ours to choose, the compositor
     * applies the user's pointer acceleration to it. So the pointer is walked
     * there: each step is aimed from where the compositor says the pointer is,
     * and steps get shorter once one of them has taken it further away.
     *
     * @param target the output to reach
     * @throws WaylandRobotException if the compositor does not say where the
     *     pointer is, or the pointer does not arrive in time
     */
    private void walkOnto(Output target) {
        Spot spot = locate(target);
        if (spot != null && spot.output == target) {
            return;
        }
        if (walker == null) {
            walker = UinputPointer.relative();
        }
        Rectangle goal = bounds(target);
        double[] spread = spread();
        int stride = Math.max(1, Math.min(goal.width, goal.height) / 4);
        long closest = Long.MAX_VALUE;
        long deadline = System.nanoTime() + WALK_TIMEOUT_MS * 1_000_000L;
        while (true) {
            if (spot != null) {
                if (spot.output == target) {
                    return;
                }
                int dx = goal.x + goal.width / 2 - spot.at.x;
                int dy = goal.y + goal.height / 2 - spot.at.y;
                long away = Math.max(Math.abs(dx), Math.abs(dy));
                if (away > closest) {
                    stride = Math.max(1, stride / 2);
                }
                closest = Math.min(closest, away);
                double shorten = away > stride ? stride / (double) away : 1;
                // A movement is in the compositor's logical units, a desktop distance in pixels.
                int stepX = (int) Math.round(dx * shorten / spread[0]);
                int stepY = (int) Math.round(dy * shorten / spread[1]);
                if (stepX == 0 && stepY == 0) {
                    if (Math.abs(dx) >= Math.abs(dy)) {
                        stepX = Integer.signum(dx);
                    } else {
                        stepY = Integer.signum(dy);
                    }
                }
                walker.moveBy(stepX, stepY);
            }
            if (System.nanoTime() > deadline) {
                throw new WaylandRobotException(spot == null
                        ? "The compositor did not say where the pointer is: no output reports it"
                        : "The pointer did not reach the output at " + goal + " within "
                                + WALK_TIMEOUT_MS / 1000 + " s; it is at " + spot.at);
            }
            delay(WALK_STEP_MS);
            spot = locate(target);
        }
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
     * <p>The area is one of the whole desktop. Copies the whole output that holds
     * most of it, then returns the part asked for: an area that spreads over two
     * outputs is clipped to that one. Whether the cursor appears depends on the
     * compositor: it is in the image when the cursor is drawn into the frame, as
     * on a machine without a hardware cursor.
     */
    @Override
    public synchronized BufferedImage createScreenCapture(Rectangle area) {
        ensureOpen();
        Output holder = null;
        Rectangle on = null;
        long most = 0;
        for (Output o : outputs) {
            Rectangle bounds = bounds(o);
            Rectangle shared = area.intersection(bounds);
            long size = shared.isEmpty() ? 0 : (long) shared.width * shared.height;
            if (size > most) {
                most = size;
                holder = o;
                on = bounds;
            }
        }
        if (holder == null) {
            throw new WaylandRobotException("Capture area " + area + " is outside the screens " + screens());
        }
        BufferedImage full = capture.screen(holder.id);
        Rectangle whole = new Rectangle(0, 0, full.getWidth(), full.getHeight());
        Rectangle clipped = new Rectangle(area.x - on.x, area.y - on.y, area.width, area.height).intersection(whole);
        if (clipped.isEmpty()) {
            throw new WaylandRobotException("Capture area " + area + " is outside the "
                    + full.getWidth() + "x" + full.getHeight() + " frame of the screen at " + on);
        }
        if (clipped.equals(whole)) {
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
     * pointer, the pixels of the desktop: the area of a window can be captured or
     * clicked as it is. The compositor gives them in its logical coordinates, which
     * differ at a display scale other than 100 %, and from the corner of an output
     * the window is on; they are converted here, with the scale and the position
     * of that output. A window the compositor has not placed yet has empty bounds.
     *
     * @return the windows, with title, application id, state and position
     */
    @Override
    public synchronized List<DesktopWaylandWindow> windows() {
        ensureOpen();
        List<DesktopWaylandWindow> listed = windows.windows();
        List<DesktopWaylandWindow> inPixels = new ArrayList<>(listed.size());
        for (DesktopWaylandWindow w : listed) {
            Rectangle b = w.bounds();
            Rectangle converted = b.isEmpty() ? b : toDesktop(b, windows.outputOf(w.id()));
            inPixels.add(converted.equals(b) ? w : new DesktopWaylandWindow(w.id(), w.title(), w.wmClass(),
                    w.pid(), w.focused(), w.minimized(), w.maximized(), converted));
        }
        return inPixels;
    }

    /**
     * Turns a rectangle the compositor gives in its logical coordinates, from the
     * corner of one output, into the pixels of the desktop as this robot counts
     * them.
     *
     * @param onOutput a rectangle in logical coordinates, relative to an output
     * @param output the {@code wl_output} it is relative to; one this robot does
     *     not know is taken as the first output
     * @return the same area, in the unit of captures and of the pointer
     */
    private Rectangle toDesktop(Rectangle onOutput, int output) {
        Output holder = outputs.get(0);
        for (Output o : outputs) {
            if (o.id == output) {
                holder = o;
            }
        }
        double[] ratio = ratio(holder);
        Rectangle on = bounds(holder);
        int left = on.x + (int) Math.round(onOutput.x * ratio[0]);
        int top = on.y + (int) Math.round(onOutput.y * ratio[1]);
        int right = on.x + (int) Math.round((onOutput.x + onOutput.width) * ratio[0]);
        int bottom = on.y + (int) Math.round((onOutput.y + onOutput.height) * ratio[1]);
        return new Rectangle(left, top, right - left, bottom - top);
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
     * {@inheritDoc}
     *
     * <p>Asked of the compositor through the cursor session of the image copy
     * protocol, on each output until one reports the pointer. The answer is a
     * position on the whole desktop, in the pixels of a capture, the unit of
     * {@link #mouseMove}.
     *
     * @throws WaylandRobotException if the seat has no pointer, or no output
     *     reports it
     */
    @Override
    public synchronized Point pointer() {
        ensureOpen();
        Spot spot = locate(outputs.get(0));
        if (spot == null) {
            throw new WaylandRobotException("The compositor did not say where the pointer is: no output reports it");
        }
        return spot.at;
    }

    /**
     * Finds the output that holds the pointer.
     *
     * @param first the output to ask first: the likeliest one
     * @return where the pointer is, or {@code null} when no output reports it
     * @throws WaylandRobotException if the seat has no pointer
     */
    private Spot locate(Output first) {
        if (seatPointer == 0) {
            // The capabilities as they are now: the virtual mouse was created after the seat was bound.
            wayland.roundtrip();
            if ((seatCapabilities[0] & SEAT_CAPABILITY_POINTER) == 0) {
                throw new WaylandRobotException("The seat has no pointer to read the position of");
            }
            seatPointer = wayland.newId();
            wayland.send(seat, SEAT_GET_POINTER, new WaylandConnection.Args().uint(seatPointer));
        }
        Output holder = first;
        Point onOutput = capture.pointerPosition(seatPointer, first.id);
        for (Output o : outputs) {
            if (onOutput != null) {
                break;
            }
            if (o != first) {
                holder = o;
                onOutput = capture.pointerPosition(seatPointer, o.id);
            }
        }
        if (onOutput == null) {
            return null;
        }
        Rectangle on = bounds(holder);
        return new Spot(holder, new Point(on.x + onOutput.x, on.y + onOutput.y));
    }

    /**
     * {@inheritDoc}
     *
     * @throws WaylandRobotException if the compositor does not offer
     *     {@code ext_data_control_manager_v1}, or the owner of the clipboard does
     *     not hand its text over
     */
    @Override
    public synchronized String clipboard() {
        ensureOpen();
        return clipboard.text();
    }

    /**
     * {@inheritDoc}
     *
     * @throws WaylandRobotException if the compositor does not offer
     *     {@code ext_data_control_manager_v1} or refuses the text
     */
    @Override
    public synchronized void setClipboard(String text) {
        ensureOpen();
        clipboard.setText(text);
    }

    /**
     * The whole desktop: the rectangle that holds every output, in the unit of
     * captures and of {@link #mouseMove}. With one output, this is its size, the
     * size of a whole capture and the range {@link #mouseMove} covers.
     *
     * @return position and size
     */
    public synchronized Rectangle getBounds() {
        Rectangle all = null;
        for (Output o : outputs) {
            all = all == null ? bounds(o) : all.union(bounds(o));
        }
        return all;
    }

    /**
     * {@inheritDoc}
     *
     * <p>The outputs come in the order the compositor announced them, which is not
     * an order of position: COSMIC has no primary output. The size of each is the
     * one of its mode, in pixels.
     */
    @Override
    public synchronized List<Rectangle> screens() {
        List<Rectangle> screens = new ArrayList<>(outputs.size());
        for (Output o : outputs) {
            screens.add(bounds(o));
        }
        return screens;
    }

    /**
     * How many pixels of an output's mode one logical unit covers, across and
     * down: 1 at a display scale of 100 %, and while the logical size is unknown.
     */
    private static double[] ratio(Output o) {
        return new double[] {
            o.logical[2] > 0 ? o.width / (double) o.logical[2] : 1,
            o.logical[3] > 0 ? o.height / (double) o.logical[3] : 1};
    }

    /** The largest {@link #ratio} among the outputs, across and down. */
    private double[] spread() {
        double[] most = {0, 0};
        for (Output o : outputs) {
            double[] ratio = ratio(o);
            most[0] = Math.max(most[0], ratio[0]);
            most[1] = Math.max(most[1], ratio[1]);
        }
        return most;
    }

    /**
     * Where an output sits on the desktop, and its size in pixels.
     *
     * <p>The compositor places outputs in logical coordinates. At 100 % those are
     * pixels and the position is taken as it is. At another scale an output is
     * larger in pixels than in logical units: positions are multiplied by the
     * largest ratio among the outputs, so that outputs side by side stay side by
     * side when they share a scale, and never overlap when they do not.
     */
    private Rectangle bounds(Output o) {
        double[] spread = spread();
        return new Rectangle((int) Math.round(o.logical[0] * spread[0]),
                (int) Math.round(o.logical[1] * spread[1]), o.width, o.height);
    }

    /** The output that holds a point of the desktop, or the nearest one. */
    private Output outputNear(int x, int y) {
        Output nearest = null;
        long least = Long.MAX_VALUE;
        for (Output o : outputs) {
            Rectangle b = bounds(o);
            long dx = Math.max(Math.max(b.x - x, x - (b.x + b.width - 1)), 0);
            long dy = Math.max(Math.max(b.y - y, y - (b.y + b.height - 1)), 0);
            long distance = dx * dx + dy * dy;
            if (distance < least) {
                least = distance;
                nearest = o;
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
        try {
            keyboard.destroy();
        } catch (WaylandRobotException e) {
            // the connection is going away anyway
        }
        for (UinputPointer mouse : pointers) {
            mouse.close();
        }
        if (walker != null) {
            walker.close();
        }
        clipboard.close();
        wayland.close();
    }

    private void ensureOpen() {
        if (closed) {
            throw new WaylandRobotException("CosmicRobot is closed");
        }
    }
}
