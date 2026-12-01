package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.KeyEvent;

import org.junit.jupiter.api.Test;

class XkbKeymapTest {

    @Test
    void letterAComesFirstWithItsCapital() {
        XkbKeymap.Key a = XkbKeymap.forAwt(KeyEvent.VK_A);
        assertEquals(9, a.keycode);
        assertTrue(XkbKeymap.text().contains("key <K9> {[ a, A ]};"), XkbKeymap.text());
        assertTrue(XkbKeymap.text().contains("<K9> = 9;"));
    }

    @Test
    void modifiersDriveTheirRealModifier() {
        XkbKeymap.Key shift = XkbKeymap.forAwt(KeyEvent.VK_SHIFT);
        assertEquals(XkbKeymap.SHIFT, shift.modifier);
        assertTrue(XkbKeymap.text().contains("modifier_map Shift { <K" + shift.keycode + "> };"));
        assertEquals(XkbKeymap.CONTROL, XkbKeymap.forAwt(KeyEvent.VK_CONTROL).modifier);
        assertEquals(0, XkbKeymap.forAwt(KeyEvent.VK_ENTER).modifier);
    }

    @Test
    void namedKeysUseXkbKeysymNames() {
        String text = XkbKeymap.text();
        assertTrue(text.contains("{[ Return ]}"));
        assertTrue(text.contains("{[ EuroSign ]}"));
        assertNotNull(XkbKeymap.forAwt(KeyEvent.VK_F12));
    }

    @Test
    void anUnknownKeyHasNoEntry() {
        assertNull(XkbKeymap.forAwt(KeyEvent.VK_KANA));
    }

    @Test
    void theKeymapIsOneBalancedBlock() {
        String text = XkbKeymap.text();
        assertTrue(text.startsWith("xkb_keymap {"));
        assertEquals(text.chars().filter(c -> c == '{').count(), text.chars().filter(c -> c == '}').count());
        assertTrue(text.contains("include \"complete\""));
    }
}
