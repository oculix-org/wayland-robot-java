package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.event.KeyEvent;

import org.junit.jupiter.api.Test;

/** Key codes checked against include/uapi/linux/input-event-codes.h. */
class EvdevCodesTest {

    @Test
    void lettersAndDigitsFollowTheKeyboardRows() {
        assertEquals(30, EvdevCodes.keyFromAwt(KeyEvent.VK_A));      // KEY_A
        assertEquals(16, EvdevCodes.keyFromAwt(KeyEvent.VK_Q));      // KEY_Q
        assertEquals(2, EvdevCodes.keyFromAwt(KeyEvent.VK_1));       // KEY_1
        assertEquals(11, EvdevCodes.keyFromAwt(KeyEvent.VK_0));      // KEY_0
    }

    @Test
    void functionKeysAreNotContiguous() {
        assertEquals(59, EvdevCodes.keyFromAwt(KeyEvent.VK_F1));
        assertEquals(68, EvdevCodes.keyFromAwt(KeyEvent.VK_F10));
        assertEquals(87, EvdevCodes.keyFromAwt(KeyEvent.VK_F11));    // not 69: that is KEY_NUMLOCK
        assertEquals(88, EvdevCodes.keyFromAwt(KeyEvent.VK_F12));
        assertEquals(183, EvdevCodes.keyFromAwt(KeyEvent.VK_F13));
        assertEquals(194, EvdevCodes.keyFromAwt(KeyEvent.VK_F24));
    }

    @Test
    void modifiersAndNavigationAreKnown() {
        assertEquals(56, EvdevCodes.keyFromAwt(KeyEvent.VK_ALT));        // KEY_LEFTALT
        assertEquals(100, EvdevCodes.keyFromAwt(KeyEvent.VK_ALT_GRAPH)); // KEY_RIGHTALT
        assertEquals(125, EvdevCodes.keyFromAwt(KeyEvent.VK_WINDOWS));   // KEY_LEFTMETA
        assertEquals(111, EvdevCodes.keyFromAwt(KeyEvent.VK_DELETE));
        assertEquals(102, EvdevCodes.keyFromAwt(KeyEvent.VK_HOME));
        assertEquals(107, EvdevCodes.keyFromAwt(KeyEvent.VK_END));
        assertEquals(104, EvdevCodes.keyFromAwt(KeyEvent.VK_PAGE_UP));
        assertEquals(109, EvdevCodes.keyFromAwt(KeyEvent.VK_PAGE_DOWN));
    }

    @Test
    void theNumericPadFollowsItsOwnOrder() {
        assertEquals(82, EvdevCodes.keyFromAwt(KeyEvent.VK_NUMPAD0));
        assertEquals(79, EvdevCodes.keyFromAwt(KeyEvent.VK_NUMPAD1));
        assertEquals(71, EvdevCodes.keyFromAwt(KeyEvent.VK_NUMPAD7));
        assertEquals(73, EvdevCodes.keyFromAwt(KeyEvent.VK_NUMPAD9));
        assertEquals(98, EvdevCodes.keyFromAwt(KeyEvent.VK_DIVIDE));     // KEY_KPSLASH
    }

    @Test
    void aCharacterWithoutAKeyOfItsOwnHasNoCode() {
        assertEquals(-1, EvdevCodes.keyFromAwt(KeyEvent.VK_AT));
    }
}
