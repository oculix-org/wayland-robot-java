package org.oculix.wayland.robot;

import java.awt.Point;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Screen and window capture through the standard Wayland image copy protocol
 * ({@code ext_image_copy_capture_manager_v1}): the compositor copies a frame into
 * shared memory this client provides. No consent dialog for a program outside a
 * sandbox, and neither GStreamer nor PipeWire.
 */
final class WaylandCapture {

    // ext_image_copy_capture_manager_v1
    private static final int MANAGER_CREATE_SESSION = 0;
    private static final int MANAGER_CREATE_POINTER_CURSOR_SESSION = 1;
    // ext_image_copy_capture_cursor_session_v1
    private static final int CURSOR_DESTROY = 0;
    private static final int CURSOR_LEAVE = 1;
    private static final int CURSOR_POSITION = 2;
    // ext_*_image_capture_source_manager_v1
    private static final int SOURCE_MANAGER_CREATE_SOURCE = 0;
    private static final int SOURCE_DESTROY = 0;
    // ext_image_copy_capture_session_v1
    private static final int SESSION_CREATE_FRAME = 0;
    private static final int SESSION_DESTROY = 1;
    private static final int SESSION_BUFFER_SIZE = 0;
    private static final int SESSION_SHM_FORMAT = 1;
    private static final int SESSION_DONE = 4;
    private static final int SESSION_STOPPED = 5;
    // ext_image_copy_capture_frame_v1
    private static final int FRAME_DESTROY = 0;
    private static final int FRAME_ATTACH_BUFFER = 1;
    private static final int FRAME_DAMAGE_BUFFER = 2;
    private static final int FRAME_CAPTURE = 3;
    private static final int FRAME_READY = 3;
    private static final int FRAME_FAILED = 4;
    // wl_shm, wl_shm_pool, wl_buffer
    private static final int SHM_CREATE_POOL = 0;
    private static final int POOL_CREATE_BUFFER = 0;
    private static final int POOL_DESTROY = 1;
    private static final int BUFFER_DESTROY = 0;
    private static final int FORMAT_ARGB8888 = 0;
    private static final int FORMAT_XRGB8888 = 1;
    // DRM fourcc codes, red and blue swapped: little-endian words 0xXXBBGGRR (COSMIC offers these).
    private static final int FORMAT_XBGR8888 = 0x34324258;   // "XB24"
    private static final int FORMAT_ABGR8888 = 0x34324241;   // "AB24"

    private final WaylandConnection wayland;
    private final int output;
    private final int shm;
    private final int copyManager;
    private final int outputSources;
    private final int windowSources;

    WaylandCapture(WaylandConnection wayland, int output) {
        this.wayland = wayland;
        this.output = output;
        this.shm = wayland.bind("wl_shm", 1);
        this.copyManager = wayland.bind("ext_image_copy_capture_manager_v1", 1);
        this.outputSources = wayland.bind("ext_output_image_capture_source_manager_v1", 1);
        this.windowSources = wayland.globals().containsKey("ext_foreign_toplevel_image_capture_source_manager_v1")
                ? wayland.bind("ext_foreign_toplevel_image_capture_source_manager_v1", 1)
                : 0;
    }

    /**
     * Captures the whole output.
     *
     * @return the screen, in output pixels
     */
    BufferedImage screen() {
        int source = wayland.newId();
        wayland.send(outputSources, SOURCE_MANAGER_CREATE_SOURCE,
                new WaylandConnection.Args().uint(source).uint(output));
        return capture(source);
    }

    /**
     * Captures one window, as the compositor draws it.
     *
     * @param foreignToplevel the window's {@code ext_foreign_toplevel_handle_v1}
     * @return the window's content
     * @throws WaylandRobotException if the compositor offers no window source
     */
    BufferedImage window(int foreignToplevel) {
        if (windowSources == 0) {
            throw new WaylandRobotException("The compositor does not offer window capture");
        }
        int source = wayland.newId();
        wayland.send(windowSources, SOURCE_MANAGER_CREATE_SOURCE,
                new WaylandConnection.Args().uint(source).uint(foreignToplevel));
        return capture(source);
    }

    /**
     * Reads where the pointer is on the output, whoever moved it.
     *
     * <p>The protocol has a cursor session, made to draw the cursor over a
     * capture: it reports the position of the cursor's hotspot, in the pixels of
     * the capture, as soon as it is created and at each move. The session is
     * opened for one answer and destroyed: left open, it would receive an event
     * for every move of the mouse, which nobody reads between two calls.
     *
     * @param pointer a {@code wl_pointer} of the seat
     * @return the position, in output pixels
     * @throws WaylandRobotException if the compositor gives no position: the
     *     pointer is on another output
     */
    Point pointerPosition(int pointer) {
        int source = wayland.newId();
        wayland.send(outputSources, SOURCE_MANAGER_CREATE_SOURCE,
                new WaylandConnection.Args().uint(source).uint(output));
        int cursor = wayland.newId();
        int[] position = new int[2];
        boolean[] known = {false};
        wayland.on(cursor, m -> {
            if (m.opcode == CURSOR_POSITION) {
                position[0] = m.uint();
                position[1] = m.uint();
                known[0] = true;
            } else if (m.opcode == CURSOR_LEAVE) {
                known[0] = false;
            }
        });
        wayland.send(copyManager, MANAGER_CREATE_POINTER_CURSOR_SESSION,
                new WaylandConnection.Args().uint(cursor).uint(source).uint(pointer));
        wayland.roundtrip();
        wayland.send(cursor, CURSOR_DESTROY, new WaylandConnection.Args());
        wayland.send(source, SOURCE_DESTROY, new WaylandConnection.Args());
        if (!known[0]) {
            throw new WaylandRobotException("The compositor did not say where the pointer is:"
                    + " it is not on the output this robot works with");
        }
        return new Point(position[0], position[1]);
    }

    private BufferedImage capture(int source) {
        int session = wayland.newId();
        int[] size = new int[2];
        List<Integer> formats = new ArrayList<>();
        boolean[] state = new boolean[2];   // done, stopped
        wayland.on(session, m -> {
            switch (m.opcode) {
                case SESSION_BUFFER_SIZE:
                    size[0] = m.uint();
                    size[1] = m.uint();
                    break;
                case SESSION_SHM_FORMAT:
                    formats.add(m.uint());
                    break;
                case SESSION_DONE:
                    state[0] = true;
                    break;
                case SESSION_STOPPED:
                    state[1] = true;
                    break;
                default:
                    break;
            }
        });
        wayland.send(copyManager, MANAGER_CREATE_SESSION,
                new WaylandConnection.Args().uint(session).uint(source).uint(0));
        while (!state[0] && !state[1]) {
            wayland.dispatch(wayland.read());
        }
        try {
            if (state[1]) {
                throw new WaylandRobotException("The capture source went away before the first frame");
            }
            int format = -1;
            for (int candidate : new int[] {FORMAT_XRGB8888, FORMAT_ARGB8888, FORMAT_XBGR8888, FORMAT_ABGR8888}) {
                if (formats.contains(candidate)) {
                    format = candidate;
                    break;
                }
            }
            if (format == -1) {
                throw new WaylandRobotException("No 32-bit shared-memory format offered: " + formats);
            }
            return copyFrame(session, size[0], size[1], format);
        } finally {
            try {
                wayland.send(session, SESSION_DESTROY, new WaylandConnection.Args());
                wayland.send(source, SOURCE_DESTROY, new WaylandConnection.Args());
            } catch (WaylandRobotException e) {
                // the connection is gone; the failure that led here says why, and must not be replaced
            }
        }
    }

    /**
     * Turns 32-bit words read in little-endian order into {@code 0x00RRGGBB}.
     *
     * @param pixels the words, converted in place
     * @param redBlueSwapped {@code true} for the {@code XBGR8888} family, whose words are {@code 0xXXBBGGRR}
     */
    static void toRgb(int[] pixels, boolean redBlueSwapped) {
        for (int i = 0; i < pixels.length; i++) {
            int v = pixels[i];
            pixels[i] = redBlueSwapped
                    ? ((v & 0xFF) << 16) | (v & 0xFF00) | ((v >> 16) & 0xFF)
                    : v & 0x00FFFFFF;
        }
    }

    private BufferedImage copyFrame(int session, int width, int height, int format) {
        if (width <= 0 || height <= 0) {
            throw new WaylandRobotException("The compositor announced an empty frame: " + width + "x" + height);
        }
        int stride = width * 4;
        int bytes = stride * height;
        Path file = null;
        try {
            file = Files.createTempFile(VirtualKeyboard.runtimeDir(), "wayland-robot-frame", ".shm");
            try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
                raf.setLength(bytes);
                int pool = wayland.newId();
                wayland.send(shm, SHM_CREATE_POOL, new WaylandConnection.Args().uint(pool).uint(bytes), raf.getFD());
                int buffer = wayland.newId();
                wayland.send(pool, POOL_CREATE_BUFFER, new WaylandConnection.Args()
                        .uint(buffer).uint(0).uint(width).uint(height).uint(stride).uint(format));

                int frame = wayland.newId();
                int[] result = {0, 0};   // 1 ready / 2 failed, failure reason
                wayland.on(frame, m -> {
                    if (m.opcode == FRAME_READY) {
                        result[0] = 1;
                    } else if (m.opcode == FRAME_FAILED) {
                        result[0] = 2;
                        result[1] = m.uint();
                    }
                });
                wayland.send(session, SESSION_CREATE_FRAME, new WaylandConnection.Args().uint(frame));
                wayland.send(frame, FRAME_ATTACH_BUFFER, new WaylandConnection.Args().uint(buffer));
                wayland.send(frame, FRAME_DAMAGE_BUFFER, new WaylandConnection.Args()
                        .uint(0).uint(0).uint(width).uint(height));
                wayland.send(frame, FRAME_CAPTURE, new WaylandConnection.Args());
                while (result[0] == 0) {
                    wayland.dispatch(wayland.read());
                }
                wayland.send(frame, FRAME_DESTROY, new WaylandConnection.Args());
                wayland.send(buffer, BUFFER_DESTROY, new WaylandConnection.Args());
                wayland.send(pool, POOL_DESTROY, new WaylandConnection.Args());
                if (result[0] == 2) {
                    throw new WaylandRobotException("The compositor failed the capture (reason " + result[1] + ")");
                }

                // Read, never map: Java releases a mapping only when the garbage collector
                // gets to it, and until then the deleted file keeps its pages in the
                // runtime directory, a memory file system. Captures taken back to back
                // filled it in seconds, and the compositor then failed on the next one
                // ("Bad pool size", a SIGBUS on its side).
                ByteBuffer data = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
                FileChannel channel = raf.getChannel();
                while (data.hasRemaining()) {
                    if (channel.read(data, data.position()) < 0) {
                        throw new WaylandRobotException("The frame file ended before its " + bytes + " bytes");
                    }
                }
                data.flip();
                BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
                data.asIntBuffer().get(pixels);
                toRgb(pixels, format == FORMAT_XBGR8888 || format == FORMAT_ABGR8888);
                return image;
            }
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot share memory with the compositor for a capture", e);
        } finally {
            VirtualKeyboard.deleteQuietly(file);
        }
    }
}
