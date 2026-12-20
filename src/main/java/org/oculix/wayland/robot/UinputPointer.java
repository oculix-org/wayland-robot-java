package org.oculix.wayland.robot;

import java.awt.event.InputEvent;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import com.sun.jna.LastErrorException;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;

/**
 * A virtual pointer created through the Linux kernel's {@code /dev/uinput}. The
 * compositor sees it as a real mouse: no consent dialog, and nothing to ask of a
 * protocol. It is the pointer half of the COSMIC engine, whose compositor offers
 * no virtual pointer protocol; the keyboard goes through Wayland's virtual
 * keyboard protocol instead.
 *
 * <p>The pointer reports absolute coordinates, the way a virtualisation tablet
 * does, mapped onto a {@code width} x {@code height} desktop: {@link #mouseMove}
 * lands on the requested pixel. With several monitors, how the compositor spreads
 * that range over them is its own decision: COSMIC spreads it over the monitor
 * that holds the pointer, and over no other.
 *
 * <p>A second form, kept inside this library, is a plain mouse that reports
 * movements: the only thing that takes COSMIC's pointer from one monitor to
 * another. {@link CosmicRobot} uses both.
 *
 * <p>It needs write access to {@code /dev/uinput}, which a default system gives
 * to root only. {@code Setup install} prints the commands an administrator can
 * run once; this class never asks for more rights than it has.
 *
 * <p>Linux on a 64-bit processor.
 */
public final class UinputPointer implements AutoCloseable {

    /** The kernel's virtual input device. */
    public static final String DEVICE = "/dev/uinput";

    // fcntl.h
    private static final int O_WRONLY = 0x1;
    private static final int O_NONBLOCK = 0x800;

    // linux/uinput.h, encoded with _IO / _IOW on the 'U' base (0x55).
    static final long UI_DEV_CREATE = 0x5501L;
    static final long UI_DEV_DESTROY = 0x5502L;
    static final long UI_DEV_SETUP = 0x405C5503L;   // _IOW('U', 3, struct uinput_setup), 92 bytes
    static final long UI_ABS_SETUP = 0x401C5504L;   // _IOW('U', 4, struct uinput_abs_setup), 28 bytes
    static final long UI_SET_EVBIT = 0x40045564L;   // _IOW('U', 100, int)
    static final long UI_SET_KEYBIT = 0x40045565L;  // _IOW('U', 101, int)
    static final long UI_SET_RELBIT = 0x40045566L;  // _IOW('U', 102, int)
    static final long UI_SET_ABSBIT = 0x40045567L;  // _IOW('U', 103, int)

    // linux/input-event-codes.h
    static final int EV_SYN = 0;
    static final int EV_KEY = 1;
    static final int EV_REL = 2;
    static final int EV_ABS = 3;
    static final int SYN_REPORT = 0;
    static final int REL_X = 0;
    static final int REL_Y = 1;
    static final int REL_WHEEL = 8;
    static final int ABS_X = 0;
    static final int ABS_Y = 1;
    static final int BUS_VIRTUAL = 0x06;

    static final int SETUP_SIZE = 92;
    static final int ABS_SETUP_SIZE = 28;
    private static final int NAME_SIZE = 80;

    /** Time for the compositor to pick up a new device before it is used. */
    private static final int SETTLE_MS = 300;

    /** The C library, loaded on first use only. */
    interface LibC extends Library {
        int open(String path, int flags) throws LastErrorException;

        int ioctl(int fd, NativeLong request, int value) throws LastErrorException;

        int ioctl(int fd, NativeLong request, Pointer arg) throws LastErrorException;

        NativeLong write(int fd, Pointer buffer, NativeLong count) throws LastErrorException;

        int close(int fd) throws LastErrorException;
    }

    private static final class C {
        static final LibC LIB = Native.load("c", LibC.class);
    }

    private final int width;
    private final int height;
    /** {@code true} for the mouse that reports movements, {@code false} for the one that reports positions. */
    private final boolean relative;
    private final int pointer;
    /**
     * The bytes of one event, written again for each: a pointer sends three events per
     * move, and native memory allocated per event would only be given back when the
     * garbage collector gets to it.
     */
    private final Memory event;
    private volatile boolean closed;

    /**
     * Tells whether this process can create a virtual pointer.
     *
     * @return {@code true} on Linux when {@code /dev/uinput} is writable
     */
    public static boolean isAvailable() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux")
                && Files.isWritable(Paths.get(DEVICE));
    }

    /**
     * Creates a virtual pointer covering a {@code width} x {@code height} desktop.
     *
     * @param width the desktop width in pixels, as the compositor sees it
     * @param height the desktop height in pixels
     * @throws WaylandRobotException if {@code /dev/uinput} cannot be opened or
     *     the kernel refuses the device
     */
    public UinputPointer(int width, int height) {
        this(width, height, false);
    }

    /**
     * Creates a virtual mouse that reports movements, as a mouse on a desk does,
     * and no position: the device of the kernel's own uinput example, a left
     * button and the two relative axes.
     *
     * <p>How far the pointer goes for one movement is the compositor's decision:
     * it applies the user's pointer speed and acceleration to it.
     *
     * @return the mouse; {@link #moveBy} is its one use
     * @throws WaylandRobotException if {@code /dev/uinput} cannot be opened or
     *     the kernel refuses the device
     */
    static UinputPointer relative() {
        return new UinputPointer(0, 0, true);
    }

    private UinputPointer(int width, int height, boolean relative) {
        if (!relative && (width < 1 || height < 1)) {
            throw new IllegalArgumentException("Desktop size must be positive: " + width + "x" + height);
        }
        this.width = width;
        this.height = height;
        this.relative = relative;
        this.event = new Memory(2L * Native.LONG_SIZE + 8);
        int ptr = -1;
        try {
            if (relative) {
                ptr = open("mouse");
                enable(ptr, UI_SET_EVBIT, EV_SYN);
                enable(ptr, UI_SET_EVBIT, EV_KEY);
                enable(ptr, UI_SET_EVBIT, EV_REL);
                enable(ptr, UI_SET_KEYBIT, EvdevCodes.BTN_LEFT);
                enable(ptr, UI_SET_RELBIT, REL_X);
                enable(ptr, UI_SET_RELBIT, REL_Y);
                ioctl(ptr, UI_DEV_SETUP, setup("wayland-robot-java mouse", 0x0002), "UI_DEV_SETUP mouse");
                ioctl(ptr, UI_DEV_CREATE, 0, "UI_DEV_CREATE mouse");
            } else {
                ptr = open("pointer");
                enable(ptr, UI_SET_EVBIT, EV_SYN);
                enable(ptr, UI_SET_EVBIT, EV_KEY);
                enable(ptr, UI_SET_EVBIT, EV_REL);
                enable(ptr, UI_SET_EVBIT, EV_ABS);
                enable(ptr, UI_SET_KEYBIT, EvdevCodes.BTN_LEFT);
                enable(ptr, UI_SET_KEYBIT, EvdevCodes.BTN_RIGHT);
                enable(ptr, UI_SET_KEYBIT, EvdevCodes.BTN_MIDDLE);
                enable(ptr, UI_SET_RELBIT, REL_WHEEL);
                enable(ptr, UI_SET_ABSBIT, ABS_X);
                enable(ptr, UI_SET_ABSBIT, ABS_Y);
                ioctl(ptr, UI_ABS_SETUP, absSetup(ABS_X, width - 1), "UI_ABS_SETUP x");
                ioctl(ptr, UI_ABS_SETUP, absSetup(ABS_Y, height - 1), "UI_ABS_SETUP y");
                ioctl(ptr, UI_DEV_SETUP, setup("wayland-robot-java pointer", 0x0001), "UI_DEV_SETUP pointer");
                ioctl(ptr, UI_DEV_CREATE, 0, "UI_DEV_CREATE pointer");
            }
        } catch (RuntimeException e) {
            release(ptr);
            throw e;
        }
        this.pointer = ptr;
        // The compositor discovers new devices asynchronously; events sent before
        // it has opened them are lost.
        delay(SETTLE_MS);
    }

    /**
     * Moves the pointer to a desktop pixel; coordinates outside the desktop are
     * clamped to its edge.
     *
     * @param x the column, from 0
     * @param y the row, from 0
     * @throws IllegalStateException on the mouse that reports movements
     */
    public synchronized void mouseMove(int x, int y) {
        ensureOpen();
        if (relative) {
            throw new IllegalStateException("This mouse reports movements, not positions");
        }
        emit(EV_ABS, ABS_X, clamp(x, width));
        emit(EV_ABS, ABS_Y, clamp(y, height));
        emit(EV_SYN, SYN_REPORT, 0);
    }

    /**
     * Moves the pointer by a distance, from where it is. The compositor applies
     * the user's pointer speed and acceleration: the pointer may travel more or
     * less than asked.
     *
     * @param dx the movement to the right, in the units of a mouse; negative to the left
     * @param dy the movement down; negative up
     * @throws IllegalStateException on the mouse that reports positions
     */
    synchronized void moveBy(int dx, int dy) {
        ensureOpen();
        if (!relative) {
            throw new IllegalStateException("This mouse reports positions, not movements");
        }
        if (dx != 0) {
            emit(EV_REL, REL_X, dx);
        }
        if (dy != 0) {
            emit(EV_REL, REL_Y, dy);
        }
        emit(EV_SYN, SYN_REPORT, 0);
    }

    /**
     * Presses mouse buttons.
     *
     * @param buttons {@code InputEvent.BUTTON1_DOWN_MASK} and the like
     */
    public void mousePress(int buttons) {
        sendButtons(buttons, 1);
    }

    /**
     * Releases mouse buttons.
     *
     * @param buttons {@code InputEvent.BUTTON1_DOWN_MASK} and the like
     */
    public void mouseRelease(int buttons) {
        sendButtons(buttons, 0);
    }

    /**
     * Turns the wheel.
     *
     * @param wheelAmt notches, positive towards the user (down), as in AWT
     */
    public synchronized void mouseWheel(int wheelAmt) {
        ensureOpen();
        // REL_WHEEL counts up as positive; AWT counts down as positive.
        emit(EV_REL, REL_WHEEL, -wheelAmt);
        emit(EV_SYN, SYN_REPORT, 0);
    }

    private static void delay(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    /** Removes the virtual pointer. Idempotent. */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        release(pointer);
    }

    // --- binary layouts, kept free of native calls so that they can be tested anywhere

    /** {@code struct uinput_setup}: {@code input_id} (4 x u16), {@code name[80]}, {@code u32 ff_effects_max}. */
    static byte[] setupBytes(String name, int product) {
        ByteBuffer b = ByteBuffer.allocate(SETUP_SIZE).order(ByteOrder.nativeOrder());
        b.putShort((short) BUS_VIRTUAL);
        b.putShort((short) 0x1209);
        b.putShort((short) product);
        b.putShort((short) 1);
        byte[] text = name.getBytes(StandardCharsets.US_ASCII);
        b.put(text, 0, Math.min(text.length, NAME_SIZE - 1));
        b.position(8 + NAME_SIZE);
        b.putInt(0);
        return b.array();
    }

    /** {@code struct uinput_abs_setup}: {@code u16 code}, padding, then {@code input_absinfo} (6 x s32). */
    static byte[] absSetupBytes(int code, int maximum) {
        ByteBuffer b = ByteBuffer.allocate(ABS_SETUP_SIZE).order(ByteOrder.nativeOrder());
        b.putShort((short) code);
        b.putShort((short) 0);
        b.putInt(0);        // value
        b.putInt(0);        // minimum
        b.putInt(maximum);  // maximum
        b.putInt(0);        // fuzz
        b.putInt(0);        // flat
        b.putInt(0);        // resolution
        return b.array();
    }

    /** {@code struct input_event}: {@code struct timeval} (two longs), {@code u16 type}, {@code u16 code}, {@code s32 value}. */
    static byte[] eventBytes(int longSize, int type, int code, int value) {
        ByteBuffer b = ByteBuffer.allocate(2 * longSize + 8).order(ByteOrder.nativeOrder());
        b.position(2 * longSize);   // zero time: the kernel stamps the event
        b.putShort((short) type);
        b.putShort((short) code);
        b.putInt(value);
        return b.array();
    }

    // --- internals ---------------------------------------------------------

    private static int open(String what) {
        try {
            return C.LIB.open(DEVICE, O_WRONLY | O_NONBLOCK);
        } catch (LastErrorException e) {
            throw new WaylandRobotException("Cannot open " + DEVICE + " for the virtual " + what
                    + " (errno " + e.getErrorCode() + "); run Setup install to see how to allow it", e);
        }
    }

    private static void enable(int fd, long request, int bit) {
        try {
            C.LIB.ioctl(fd, new NativeLong(request), bit);
        } catch (LastErrorException e) {
            throw new WaylandRobotException("uinput refused bit " + bit + " (errno " + e.getErrorCode() + ")", e);
        }
    }

    private static void ioctl(int fd, long request, int value, String step) {
        try {
            C.LIB.ioctl(fd, new NativeLong(request), value);
        } catch (LastErrorException e) {
            throw new WaylandRobotException(step + " failed (errno " + e.getErrorCode() + ")", e);
        }
    }

    private static void ioctl(int fd, long request, Memory arg, String step) {
        try {
            C.LIB.ioctl(fd, new NativeLong(request), arg);
        } catch (LastErrorException e) {
            throw new WaylandRobotException(step + " failed (errno " + e.getErrorCode() + ")", e);
        }
    }

    private static Memory setup(String name, int product) {
        return toMemory(setupBytes(name, product));
    }

    private static Memory absSetup(int code, int maximum) {
        return toMemory(absSetupBytes(code, maximum));
    }

    private static Memory toMemory(byte[] bytes) {
        Memory m = new Memory(bytes.length);
        m.write(0, bytes, 0, bytes.length);
        return m;
    }

    /** Writes one event. Called with this object's lock held: the events of one action stay together. */
    private void emit(int type, int code, int value) {
        byte[] bytes = eventBytes(Native.LONG_SIZE, type, code, value);
        event.write(0, bytes, 0, bytes.length);
        try {
            long written = C.LIB.write(pointer, event, new NativeLong(bytes.length)).longValue();
            if (written != bytes.length) {
                throw new WaylandRobotException("Short write to " + DEVICE + ": " + written + " of " + bytes.length);
            }
        } catch (LastErrorException e) {
            throw new WaylandRobotException("Write to " + DEVICE + " failed (errno " + e.getErrorCode() + ")", e);
        }
    }

    private static void release(int fd) {
        if (fd < 0) {
            return;
        }
        try {
            C.LIB.ioctl(fd, new NativeLong(UI_DEV_DESTROY), 0);
        } catch (LastErrorException e) {
            // never created, or already gone
        }
        try {
            C.LIB.close(fd);
        } catch (LastErrorException e) {
            // nothing left to do
        }
    }

    private static int clamp(int v, int size) {
        return Math.max(0, Math.min(size - 1, v));
    }

    private void ensureOpen() {
        if (closed) {
            throw new WaylandRobotException("UinputPointer is closed");
        }
    }

    private synchronized void sendButtons(int buttons, int state) {
        ensureOpen();
        boolean any = false;
        if ((buttons & InputEvent.BUTTON1_DOWN_MASK) != 0) {
            emit(EV_KEY, EvdevCodes.BTN_LEFT, state);
            any = true;
        }
        if ((buttons & InputEvent.BUTTON2_DOWN_MASK) != 0) {
            emit(EV_KEY, EvdevCodes.BTN_MIDDLE, state);
            any = true;
        }
        if ((buttons & InputEvent.BUTTON3_DOWN_MASK) != 0) {
            emit(EV_KEY, EvdevCodes.BTN_RIGHT, state);
            any = true;
        }
        if (any) {
            emit(EV_SYN, SYN_REPORT, 0);
        }
    }

}
