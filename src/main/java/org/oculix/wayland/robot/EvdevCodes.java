package org.oculix.wayland.robot;

import java.awt.event.KeyEvent;

/**
 * Linux evdev codes, from {@code linux/input-event-codes.h}, shared by the engines
 * that speak in evdev terms: the portal and {@code /dev/uinput}.
 *
 * <p>An evdev key code names a physical key, not a character: the compositor
 * applies the keyboard layout. {@code KEY_A} types "a" on QWERTY and "q" on AZERTY.
 */
final class EvdevCodes {

    /** Mouse buttons. */
    static final int BTN_LEFT = 0x110;
    static final int BTN_RIGHT = 0x111;
    static final int BTN_MIDDLE = 0x112;

    private EvdevCodes() {
        // constants
    }

    /**
     * Minimal AWT {@code VK_*} to evdev key code translation, covering the usual
     * keys. It will grow with the library.
     *
     * @param vk an AWT {@code VK_*} code
     * @return the evdev key code, or -1 if there is none in the table
     */
    static int keyFromAwt(int vk) {
        switch (vk) {
            case KeyEvent.VK_ESCAPE: return 1;
            case KeyEvent.VK_1: return 2;
            case KeyEvent.VK_2: return 3;
            case KeyEvent.VK_3: return 4;
            case KeyEvent.VK_4: return 5;
            case KeyEvent.VK_5: return 6;
            case KeyEvent.VK_6: return 7;
            case KeyEvent.VK_7: return 8;
            case KeyEvent.VK_8: return 9;
            case KeyEvent.VK_9: return 10;
            case KeyEvent.VK_0: return 11;
            case KeyEvent.VK_MINUS: return 12;
            case KeyEvent.VK_EQUALS: return 13;
            case KeyEvent.VK_BACK_SPACE: return 14;
            case KeyEvent.VK_TAB: return 15;
            case KeyEvent.VK_Q: return 16;
            case KeyEvent.VK_W: return 17;
            case KeyEvent.VK_E: return 18;
            case KeyEvent.VK_R: return 19;
            case KeyEvent.VK_T: return 20;
            case KeyEvent.VK_Y: return 21;
            case KeyEvent.VK_U: return 22;
            case KeyEvent.VK_I: return 23;
            case KeyEvent.VK_O: return 24;
            case KeyEvent.VK_P: return 25;
            case KeyEvent.VK_ENTER: return 28;
            case KeyEvent.VK_CONTROL: return 29;
            case KeyEvent.VK_A: return 30;
            case KeyEvent.VK_S: return 31;
            case KeyEvent.VK_D: return 32;
            case KeyEvent.VK_F: return 33;
            case KeyEvent.VK_G: return 34;
            case KeyEvent.VK_H: return 35;
            case KeyEvent.VK_J: return 36;
            case KeyEvent.VK_K: return 37;
            case KeyEvent.VK_L: return 38;
            case KeyEvent.VK_SHIFT: return 42;
            case KeyEvent.VK_Z: return 44;
            case KeyEvent.VK_X: return 45;
            case KeyEvent.VK_C: return 46;
            case KeyEvent.VK_V: return 47;
            case KeyEvent.VK_B: return 48;
            case KeyEvent.VK_N: return 49;
            case KeyEvent.VK_M: return 50;
            case KeyEvent.VK_SPACE: return 57;
            case KeyEvent.VK_LEFT: return 105;
            case KeyEvent.VK_RIGHT: return 106;
            case KeyEvent.VK_UP: return 103;
            case KeyEvent.VK_DOWN: return 108;
            default: return -1;
        }
    }
}
