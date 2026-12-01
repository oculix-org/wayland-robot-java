package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

/** The bytes handed to the kernel, checked against linux/uinput.h and linux/input.h. */
class UinputPointerTest {

    private static ByteBuffer read(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());
    }

    @Test
    void ioctlNumbersMatchTheKernelHeaders() {
        // _IOW('U', nr, size) = 1 << 30 | size << 16 | 'U' << 8 | nr
        assertEquals((1L << 30) | (92L << 16) | (0x55 << 8) | 3, UinputPointer.UI_DEV_SETUP);
        assertEquals((1L << 30) | (28L << 16) | (0x55 << 8) | 4, UinputPointer.UI_ABS_SETUP);
        assertEquals((1L << 30) | (4L << 16) | (0x55 << 8) | 100, UinputPointer.UI_SET_EVBIT);
        assertEquals(0x5501L, UinputPointer.UI_DEV_CREATE);
    }

    @Test
    void setupIsNinetyTwoBytesWithIdNameAndNoEffects() {
        byte[] bytes = UinputPointer.setupBytes("wayland-robot-java pointer", 1);
        assertEquals(UinputPointer.SETUP_SIZE, bytes.length);
        ByteBuffer b = read(bytes);
        assertEquals(UinputPointer.BUS_VIRTUAL, b.getShort(0));
        assertEquals(1, b.getShort(4));
        assertEquals('w', bytes[8]);
        assertEquals(0, bytes[8 + "wayland-robot-java pointer".length()]);
        assertEquals(0, b.getInt(88));
    }

    @Test
    void aLongNameKeepsItsTerminatingZero() {
        byte[] bytes = UinputPointer.setupBytes("x".repeat(200), 1);
        assertEquals(0, bytes[8 + 79]);
        assertEquals('x', bytes[8 + 78]);
    }

    @Test
    void absSetupPutsTheRangeAfterTheCodeAndItsPadding() {
        ByteBuffer b = read(UinputPointer.absSetupBytes(UinputPointer.ABS_Y, 799));
        assertEquals(UinputPointer.ABS_SETUP_SIZE, b.capacity());
        assertEquals(UinputPointer.ABS_Y, b.getShort(0));
        assertEquals(0, b.getInt(8));     // minimum
        assertEquals(799, b.getInt(12));  // maximum
    }

    @Test
    void eventIsTwentyFourBytesOnASixtyFourBitSystem() {
        ByteBuffer b = read(UinputPointer.eventBytes(8, UinputPointer.EV_ABS, UinputPointer.ABS_X, 533));
        assertEquals(24, b.capacity());
        assertEquals(0L, b.getLong(0));
        assertEquals(UinputPointer.EV_ABS, b.getShort(16));
        assertEquals(UinputPointer.ABS_X, b.getShort(18));
        assertEquals(533, b.getInt(20));
    }

    @Test
    void aDesktopMustHaveASize() {
        assertThrows(IllegalArgumentException.class, () -> new UinputPointer(0, 800));
    }
}
