package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

/** Pixel words as the compositor writes them, turned into 0x00RRGGBB. */
class WaylandCaptureTest {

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
