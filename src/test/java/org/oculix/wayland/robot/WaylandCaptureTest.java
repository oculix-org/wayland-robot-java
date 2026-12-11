package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.Point;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

/**
 * Pixel words as the compositor writes them, turned into 0x00RRGGBB; and the
 * pointer position, against a compositor played from bytes.
 */
class WaylandCaptureTest {

    private static final ByteOrder ORDER = ByteOrder.nativeOrder();

    // Object ids, in the order the client allocates them: the registry is 2 and
    // the first sync callback 3; WaylandCapture then binds wl_shm (4), the copy
    // manager (5) and the output sources (6); pointerPosition creates a source
    // (7), a cursor session (8) and syncs (9).
    private static final int COPY_MANAGER = 5;
    private static final int OUTPUT_SOURCES = 6;
    private static final int SOURCE = 7;
    private static final int CURSOR = 8;
    private static final int SYNC = 9;
    /** Ids this test makes up for objects WaylandCapture is given. */
    private static final int OUTPUT = 40;
    private static final int POINTER = 41;

    /** A message as it travels: object, size and opcode, arguments. */
    private static byte[] message(int object, int opcode, WaylandConnection.Args args) {
        byte[] body = args.bytes();
        ByteBuffer b = ByteBuffer.allocate(8 + body.length).order(ORDER);
        b.putInt(object);
        b.putInt(((8 + body.length) << 16) | opcode);
        b.put(body);
        return b.array();
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    /** A compositor that announces what WaylandCapture binds, then sends the given events. */
    private static WaylandCapture captureAgainst(ByteArrayOutputStream sent, byte[]... events) {
        byte[] announced = concat(
                message(2, 0, new WaylandConnection.Args().uint(10).string("wl_shm").uint(1)),
                message(2, 0, new WaylandConnection.Args().uint(11).string("ext_image_copy_capture_manager_v1").uint(1)),
                message(2, 0, new WaylandConnection.Args().uint(12)
                        .string("ext_output_image_capture_source_manager_v1").uint(1)),
                message(3, 0, new WaylandConnection.Args().uint(0)));
        WaylandConnection wayland = new WaylandConnection(null,
                new ByteArrayInputStream(concat(announced, concat(events))), sent);
        WaylandCapture capture = new WaylandCapture(wayland, OUTPUT);
        sent.reset();
        return capture;
    }

    @Test
    void thePointerPositionIsTheLastOneTheCursorSessionGave() {
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        WaylandCapture capture = captureAgainst(sent,
                message(CURSOR, 0, new WaylandConnection.Args()),                      // enter
                message(CURSOR, 2, new WaylandConnection.Args().uint(123).uint(529)),  // position
                message(CURSOR, 3, new WaylandConnection.Args().uint(4).uint(4)),      // hotspot
                message(CURSOR, 2, new WaylandConnection.Args().uint(640).uint(400)),  // position
                message(SYNC, 0, new WaylandConnection.Args().uint(0)));

        assertEquals(new Point(640, 400), capture.pointerPosition(POINTER));

        // A source for the output, a cursor session on it for the pointer, one
        // roundtrip, then both destroyed.
        assertArrayEquals(concat(
                message(OUTPUT_SOURCES, 0, new WaylandConnection.Args().uint(SOURCE).uint(OUTPUT)),
                message(COPY_MANAGER, 1, new WaylandConnection.Args().uint(CURSOR).uint(SOURCE).uint(POINTER)),
                message(WaylandConnection.DISPLAY_ID, 0, new WaylandConnection.Args().uint(SYNC)),
                message(CURSOR, 0, new WaylandConnection.Args()),
                message(SOURCE, 0, new WaylandConnection.Args())), sent.toByteArray());
    }

    @Test
    void aPointerTheCompositorGivesNoPositionForIsAnError() {
        WaylandCapture capture = captureAgainst(new ByteArrayOutputStream(),
                message(SYNC, 0, new WaylandConnection.Args().uint(0)));
        assertThrows(WaylandRobotException.class, () -> capture.pointerPosition(POINTER));
    }

    @Test
    void aPointerThatLeftTheOutputIsAnError() {
        WaylandCapture capture = captureAgainst(new ByteArrayOutputStream(),
                message(CURSOR, 2, new WaylandConnection.Args().uint(10).uint(10)),    // position
                message(CURSOR, 1, new WaylandConnection.Args()),                      // leave
                message(SYNC, 0, new WaylandConnection.Args().uint(0)));
        assertThrows(WaylandRobotException.class, () -> capture.pointerPosition(POINTER));
    }

    @Test
    void xrgbKeepsItsOrderAndDropsTheTopByte() {
        int[] px = {0xFF112233, 0x00445566};
        WaylandCapture.toRgb(px, false);
        assertArrayEquals(new int[] {0x112233, 0x445566}, px);
    }

    @Test
    void xbgrSwapsRedAndBlue() {
        int[] px = {0xFF332211};   // XBGR8888: 0xXXBBGGRR, red 0x11, green 0x22, blue 0x33
        WaylandCapture.toRgb(px, true);
        assertArrayEquals(new int[] {0x112233}, px);
    }
}
