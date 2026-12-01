package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.event.KeyEvent;

import org.junit.jupiter.api.Test;

class MutterKeysymsTest {

    @Test
    void lettersBecomeLowerCaseSymbols() {
        assertEquals('a', MutterKeysyms.fromAwt(KeyEvent.VK_A));
        assertEquals('z', MutterKeysyms.fromAwt(KeyEvent.VK_Z));
    }

    @Test
    void digitsKeepTheirCode() {
        assertEquals('0', MutterKeysyms.fromAwt(KeyEvent.VK_0));
        assertEquals('9', MutterKeysyms.fromAwt(KeyEvent.VK_9));
    }

    @Test
    void functionKeysFollowTheX11Ranges() {
        assertEquals(0xFFBE, MutterKeysyms.fromAwt(KeyEvent.VK_F1));
        assertEquals(0xFFC9, MutterKeysyms.fromAwt(KeyEvent.VK_F12));
        assertEquals(0xFFCA, MutterKeysyms.fromAwt(KeyEvent.VK_F13));
        assertEquals(0xFFD5, MutterKeysyms.fromAwt(KeyEvent.VK_F24));
    }

    @Test
    void keypadDigitsAreNotTheMainDigits() {
        assertEquals(0xFFB0, MutterKeysyms.fromAwt(KeyEvent.VK_NUMPAD0));
        assertEquals(0xFFB9, MutterKeysyms.fromAwt(KeyEvent.VK_NUMPAD9));
    }

    @Test
    void editingAndModifierKeysUseTheirKeysyms() {
        assertEquals(0xFF0D, MutterKeysyms.fromAwt(KeyEvent.VK_ENTER));
        assertEquals(0xFFFF, MutterKeysyms.fromAwt(KeyEvent.VK_DELETE));
        assertEquals(0xFFE1, MutterKeysyms.fromAwt(KeyEvent.VK_SHIFT));
        assertEquals(0xFFEB, MutterKeysyms.fromAwt(KeyEvent.VK_WINDOWS));
    }

    @Test
    void anUnmappedCodeIsReported() {
        assertEquals(MutterKeysyms.UNKNOWN, MutterKeysyms.fromAwt(KeyEvent.VK_UNDEFINED));
    }
}
