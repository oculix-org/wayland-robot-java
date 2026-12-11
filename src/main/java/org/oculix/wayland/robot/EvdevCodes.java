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
     * AWT {@code VK_*} to evdev key code translation: letters, digits, function
     * keys, navigation, modifiers, the numeric pad and the punctuation keys of a
     * US keyboard. A {@code VK_*} that names a character no key carries on its
     * own, such as {@code VK_AT}, has no evdev code: which key types it depends
     * on the layout.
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
            // Values below: include/uapi/linux/input-event-codes.h, read line by line.
            case KeyEvent.VK_OPEN_BRACKET: return 26;    // KEY_LEFTBRACE
            case KeyEvent.VK_CLOSE_BRACKET: return 27;   // KEY_RIGHTBRACE
            case KeyEvent.VK_SEMICOLON: return 39;       // KEY_SEMICOLON
            case KeyEvent.VK_QUOTE: return 40;           // KEY_APOSTROPHE
            case KeyEvent.VK_BACK_QUOTE: return 41;      // KEY_GRAVE
            case KeyEvent.VK_BACK_SLASH: return 43;      // KEY_BACKSLASH
            case KeyEvent.VK_COMMA: return 51;           // KEY_COMMA
            case KeyEvent.VK_PERIOD: return 52;          // KEY_DOT
            case KeyEvent.VK_SLASH: return 53;           // KEY_SLASH
            case KeyEvent.VK_MULTIPLY: return 55;        // KEY_KPASTERISK
            case KeyEvent.VK_ALT: return 56;             // KEY_LEFTALT
            case KeyEvent.VK_CAPS_LOCK: return 58;       // KEY_CAPSLOCK
            case KeyEvent.VK_F1: return 59;
            case KeyEvent.VK_F2: return 60;
            case KeyEvent.VK_F3: return 61;
            case KeyEvent.VK_F4: return 62;
            case KeyEvent.VK_F5: return 63;
            case KeyEvent.VK_F6: return 64;
            case KeyEvent.VK_F7: return 65;
            case KeyEvent.VK_F8: return 66;
            case KeyEvent.VK_F9: return 67;
            case KeyEvent.VK_F10: return 68;
            case KeyEvent.VK_NUM_LOCK: return 69;        // KEY_NUMLOCK
            case KeyEvent.VK_SCROLL_LOCK: return 70;     // KEY_SCROLLLOCK
            case KeyEvent.VK_NUMPAD7: return 71;
            case KeyEvent.VK_NUMPAD8: return 72;
            case KeyEvent.VK_NUMPAD9: return 73;
            case KeyEvent.VK_SUBTRACT: return 74;        // KEY_KPMINUS
            case KeyEvent.VK_NUMPAD4: return 75;
            case KeyEvent.VK_NUMPAD5: return 76;
            case KeyEvent.VK_NUMPAD6: return 77;
            case KeyEvent.VK_ADD: return 78;             // KEY_KPPLUS
            case KeyEvent.VK_NUMPAD1: return 79;
            case KeyEvent.VK_NUMPAD2: return 80;
            case KeyEvent.VK_NUMPAD3: return 81;
            case KeyEvent.VK_NUMPAD0: return 82;
            case KeyEvent.VK_DECIMAL: return 83;         // KEY_KPDOT
            case KeyEvent.VK_F11: return 87;
            case KeyEvent.VK_F12: return 88;
            case KeyEvent.VK_DIVIDE: return 98;          // KEY_KPSLASH
            case KeyEvent.VK_PRINTSCREEN: return 99;     // KEY_SYSRQ
            case KeyEvent.VK_ALT_GRAPH: return 100;      // KEY_RIGHTALT
            case KeyEvent.VK_HOME: return 102;
            case KeyEvent.VK_PAGE_UP: return 104;
            case KeyEvent.VK_END: return 107;
            case KeyEvent.VK_PAGE_DOWN: return 109;
            case KeyEvent.VK_INSERT: return 110;
            case KeyEvent.VK_DELETE: return 111;
            case KeyEvent.VK_PAUSE: return 119;
            case KeyEvent.VK_WINDOWS: return 125;        // KEY_LEFTMETA
            case KeyEvent.VK_META: return 125;           // KEY_LEFTMETA
            case KeyEvent.VK_CONTEXT_MENU: return 127;   // KEY_COMPOSE
            case KeyEvent.VK_F13: return 183;
            case KeyEvent.VK_F14: return 184;
            case KeyEvent.VK_F15: return 185;
            case KeyEvent.VK_F16: return 186;
            case KeyEvent.VK_F17: return 187;
            case KeyEvent.VK_F18: return 188;
            case KeyEvent.VK_F19: return 189;
            case KeyEvent.VK_F20: return 190;
            case KeyEvent.VK_F21: return 191;
            case KeyEvent.VK_F22: return 192;
            case KeyEvent.VK_F23: return 193;
            case KeyEvent.VK_F24: return 194;
            default: return -1;
        }
    }
}
