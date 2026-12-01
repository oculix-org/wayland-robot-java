package org.oculix.wayland.robot;

import java.awt.event.KeyEvent;

/**
 * Translates AWT {@code VK_*} codes into X11 keysyms, the unit mutter takes.
 *
 * <p>A keysym names a symbol and leaves the layout to the compositor, so that
 * {@code VK_A} types an "a" on QWERTY and AZERTY alike, as {@code java.awt.Robot}
 * does on X11.
 */
final class MutterKeysyms {

    /** Returned by {@link #fromAwt(int)} for a code without a keysym. */
    static final int UNKNOWN = -1;

    private MutterKeysyms() {
        // utility
    }

    /**
     * Translates one key code.
     *
     * @param vk an AWT {@code VK_*} code
     * @return the keysym, or {@link #UNKNOWN}
     */
    static int fromAwt(int vk) {
        if (vk >= KeyEvent.VK_A && vk <= KeyEvent.VK_Z) {
            return 'a' + (vk - KeyEvent.VK_A);
        }
        if (vk >= KeyEvent.VK_0 && vk <= KeyEvent.VK_9) {
            return vk;
        }
        if (vk >= KeyEvent.VK_F1 && vk <= KeyEvent.VK_F12) {
            return 0xFFBE + (vk - KeyEvent.VK_F1);
        }
        if (vk >= KeyEvent.VK_F13 && vk <= KeyEvent.VK_F24) {
            return 0xFFCA + (vk - KeyEvent.VK_F13);
        }
        if (vk >= KeyEvent.VK_NUMPAD0 && vk <= KeyEvent.VK_NUMPAD9) {
            return 0xFFB0 + (vk - KeyEvent.VK_NUMPAD0);
        }
        switch (vk) {
            case KeyEvent.VK_ENTER: return 0xFF0D;
            case KeyEvent.VK_BACK_SPACE: return 0xFF08;
            case KeyEvent.VK_TAB: return 0xFF09;
            case KeyEvent.VK_CANCEL: return 0xFF69;
            case KeyEvent.VK_CLEAR: return 0xFF0B;
            case KeyEvent.VK_PAUSE: return 0xFF13;
            case KeyEvent.VK_ESCAPE: return 0xFF1B;
            case KeyEvent.VK_PAGE_UP: return 0xFF55;
            case KeyEvent.VK_PAGE_DOWN: return 0xFF56;
            case KeyEvent.VK_END: return 0xFF57;
            case KeyEvent.VK_HOME: return 0xFF50;
            case KeyEvent.VK_LEFT: return 0xFF51;
            case KeyEvent.VK_UP: return 0xFF52;
            case KeyEvent.VK_RIGHT: return 0xFF53;
            case KeyEvent.VK_DOWN: return 0xFF54;
            case KeyEvent.VK_INSERT: return 0xFF63;
            case KeyEvent.VK_DELETE: return 0xFFFF;
            case KeyEvent.VK_PRINTSCREEN: return 0xFF61;
            case KeyEvent.VK_CONTEXT_MENU: return 0xFF67;
            case KeyEvent.VK_SHIFT: return 0xFFE1;
            case KeyEvent.VK_CONTROL: return 0xFFE3;
            case KeyEvent.VK_CAPS_LOCK: return 0xFFE5;
            case KeyEvent.VK_META: return 0xFFE7;
            case KeyEvent.VK_ALT: return 0xFFE9;
            case KeyEvent.VK_WINDOWS: return 0xFFEB;
            case KeyEvent.VK_ALT_GRAPH: return 0xFE03;
            case KeyEvent.VK_NUM_LOCK: return 0xFF7F;
            case KeyEvent.VK_SCROLL_LOCK: return 0xFF14;
            case KeyEvent.VK_MULTIPLY: return 0xFFAA;
            case KeyEvent.VK_ADD: return 0xFFAB;
            case KeyEvent.VK_SEPARATOR: return 0xFFAC;
            case KeyEvent.VK_SUBTRACT: return 0xFFAD;
            case KeyEvent.VK_DECIMAL: return 0xFFAE;
            case KeyEvent.VK_DIVIDE: return 0xFFAF;
            case KeyEvent.VK_SPACE: return ' ';
            case KeyEvent.VK_COMMA: return ',';
            case KeyEvent.VK_MINUS: return '-';
            case KeyEvent.VK_PERIOD: return '.';
            case KeyEvent.VK_SLASH: return '/';
            case KeyEvent.VK_SEMICOLON: return ';';
            case KeyEvent.VK_EQUALS: return '=';
            case KeyEvent.VK_OPEN_BRACKET: return '[';
            case KeyEvent.VK_BACK_SLASH: return '\\';
            case KeyEvent.VK_CLOSE_BRACKET: return ']';
            case KeyEvent.VK_BACK_QUOTE: return '`';
            case KeyEvent.VK_QUOTE: return '\'';
            case KeyEvent.VK_AMPERSAND: return '&';
            case KeyEvent.VK_ASTERISK: return '*';
            case KeyEvent.VK_QUOTEDBL: return '"';
            case KeyEvent.VK_LESS: return '<';
            case KeyEvent.VK_GREATER: return '>';
            case KeyEvent.VK_BRACELEFT: return '{';
            case KeyEvent.VK_BRACERIGHT: return '}';
            case KeyEvent.VK_AT: return '@';
            case KeyEvent.VK_COLON: return ':';
            case KeyEvent.VK_CIRCUMFLEX: return '^';
            case KeyEvent.VK_DOLLAR: return '$';
            case KeyEvent.VK_EXCLAMATION_MARK: return '!';
            case KeyEvent.VK_NUMBER_SIGN: return '#';
            case KeyEvent.VK_LEFT_PARENTHESIS: return '(';
            case KeyEvent.VK_RIGHT_PARENTHESIS: return ')';
            case KeyEvent.VK_PLUS: return '+';
            case KeyEvent.VK_UNDERSCORE: return '_';
            case KeyEvent.VK_EURO_SIGN: return 0x20AC;
            default: return UNKNOWN;
        }
    }
}
