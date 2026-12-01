package org.oculix.wayland.robot;

import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The keyboard layout the virtual keyboard hands to the compositor, as XKB text.
 *
 * <p>Every supported AWT key gets its own key code, bound to the symbol it names,
 * so that {@code VK_A} types "a" whatever layout the desktop uses: the compositor
 * reads this layout for the virtual keyboard, not the desktop's.
 */
final class XkbKeymap {

    /** One key of the layout. */
    static final class Key {
        final int vk;
        final int keycode;
        final String symbols;
        /** The real modifier this key drives, as a mask; 0 for an ordinary key. */
        final int modifier;

        Key(int vk, int keycode, String symbols, int modifier) {
            this.vk = vk;
            this.keycode = keycode;
            this.symbols = symbols;
            this.modifier = modifier;
        }
    }

    // Real modifier masks, fixed by XKB.
    static final int SHIFT = 1;
    static final int CONTROL = 4;
    static final int MOD1 = 8;     // Alt
    static final int MOD4 = 64;    // Super
    static final int MOD5 = 128;   // AltGr (ISO_Level3_Shift)

    private static final int FIRST_KEYCODE = 9;

    private static final List<Key> KEYS;
    private static final Map<Integer, Key> BY_VK = new HashMap<>();

    static {
        List<Object[]> table = new ArrayList<>();
        for (int vk = KeyEvent.VK_A; vk <= KeyEvent.VK_Z; vk++) {
            char c = (char) ('a' + (vk - KeyEvent.VK_A));
            table.add(new Object[] {vk, c + ", " + Character.toUpperCase(c), 0});
        }
        for (int vk = KeyEvent.VK_0; vk <= KeyEvent.VK_9; vk++) {
            table.add(new Object[] {vk, String.valueOf((char) vk), 0});
        }
        for (int i = 0; i < 12; i++) {
            table.add(new Object[] {KeyEvent.VK_F1 + i, "F" + (i + 1), 0});
        }
        for (int i = 0; i < 10; i++) {
            table.add(new Object[] {KeyEvent.VK_NUMPAD0 + i, "KP_" + i, 0});
        }
        Object[][] named = {
            {KeyEvent.VK_ENTER, "Return"}, {KeyEvent.VK_BACK_SPACE, "BackSpace"}, {KeyEvent.VK_TAB, "Tab"},
            {KeyEvent.VK_ESCAPE, "Escape"}, {KeyEvent.VK_SPACE, "space"}, {KeyEvent.VK_DELETE, "Delete"},
            {KeyEvent.VK_INSERT, "Insert"}, {KeyEvent.VK_HOME, "Home"}, {KeyEvent.VK_END, "End"},
            {KeyEvent.VK_PAGE_UP, "Prior"}, {KeyEvent.VK_PAGE_DOWN, "Next"}, {KeyEvent.VK_LEFT, "Left"},
            {KeyEvent.VK_UP, "Up"}, {KeyEvent.VK_RIGHT, "Right"}, {KeyEvent.VK_DOWN, "Down"},
            {KeyEvent.VK_CAPS_LOCK, "Caps_Lock"}, {KeyEvent.VK_NUM_LOCK, "Num_Lock"},
            {KeyEvent.VK_SCROLL_LOCK, "Scroll_Lock"}, {KeyEvent.VK_PAUSE, "Pause"},
            {KeyEvent.VK_PRINTSCREEN, "Print"}, {KeyEvent.VK_CONTEXT_MENU, "Menu"},
            {KeyEvent.VK_COMMA, "comma"}, {KeyEvent.VK_MINUS, "minus"}, {KeyEvent.VK_PERIOD, "period"},
            {KeyEvent.VK_SLASH, "slash"}, {KeyEvent.VK_SEMICOLON, "semicolon"}, {KeyEvent.VK_EQUALS, "equal"},
            {KeyEvent.VK_OPEN_BRACKET, "bracketleft"}, {KeyEvent.VK_BACK_SLASH, "backslash"},
            {KeyEvent.VK_CLOSE_BRACKET, "bracketright"}, {KeyEvent.VK_BACK_QUOTE, "grave"},
            {KeyEvent.VK_QUOTE, "apostrophe"}, {KeyEvent.VK_AMPERSAND, "ampersand"},
            {KeyEvent.VK_ASTERISK, "asterisk"}, {KeyEvent.VK_QUOTEDBL, "quotedbl"}, {KeyEvent.VK_LESS, "less"},
            {KeyEvent.VK_GREATER, "greater"}, {KeyEvent.VK_BRACELEFT, "braceleft"},
            {KeyEvent.VK_BRACERIGHT, "braceright"}, {KeyEvent.VK_AT, "at"}, {KeyEvent.VK_COLON, "colon"},
            {KeyEvent.VK_CIRCUMFLEX, "asciicircum"}, {KeyEvent.VK_DOLLAR, "dollar"},
            {KeyEvent.VK_EXCLAMATION_MARK, "exclam"}, {KeyEvent.VK_NUMBER_SIGN, "numbersign"},
            {KeyEvent.VK_LEFT_PARENTHESIS, "parenleft"}, {KeyEvent.VK_RIGHT_PARENTHESIS, "parenright"},
            {KeyEvent.VK_PLUS, "plus"}, {KeyEvent.VK_UNDERSCORE, "underscore"}, {KeyEvent.VK_EURO_SIGN, "EuroSign"},
            {KeyEvent.VK_MULTIPLY, "KP_Multiply"}, {KeyEvent.VK_ADD, "KP_Add"},
            {KeyEvent.VK_SUBTRACT, "KP_Subtract"}, {KeyEvent.VK_DECIMAL, "KP_Decimal"},
            {KeyEvent.VK_DIVIDE, "KP_Divide"},
        };
        for (Object[] n : named) {
            table.add(new Object[] {n[0], n[1], 0});
        }
        table.add(new Object[] {KeyEvent.VK_SHIFT, "Shift_L", SHIFT});
        table.add(new Object[] {KeyEvent.VK_CONTROL, "Control_L", CONTROL});
        table.add(new Object[] {KeyEvent.VK_ALT, "Alt_L", MOD1});
        table.add(new Object[] {KeyEvent.VK_WINDOWS, "Super_L", MOD4});
        table.add(new Object[] {KeyEvent.VK_META, "Super_L", MOD4});
        table.add(new Object[] {KeyEvent.VK_ALT_GRAPH, "ISO_Level3_Shift", MOD5});

        List<Key> keys = new ArrayList<>();
        int keycode = FIRST_KEYCODE;
        for (Object[] row : table) {
            Key k = new Key((Integer) row[0], keycode++, (String) row[1], (Integer) row[2]);
            keys.add(k);
            BY_VK.putIfAbsent(k.vk, k);
        }
        KEYS = Collections.unmodifiableList(keys);
    }

    private XkbKeymap() {
        // constants
    }

    /**
     * The key for an AWT code.
     *
     * @param vk an AWT {@code VK_*} code
     * @return the key, or {@code null} when the layout has none
     */
    static Key forAwt(int vk) {
        return BY_VK.get(vk);
    }

    /**
     * The layout as XKB text. Types and compatibility rules come from the
     * compositor's own XKB data ({@code include "complete"}).
     *
     * @return the keymap
     */
    static String text() {
        StringBuilder s = new StringBuilder();
        s.append("xkb_keymap {\n");
        s.append("xkb_keycodes \"wayland-robot-java\" {\n");
        s.append("minimum = 8;\n");
        s.append("maximum = ").append(Math.max(255, FIRST_KEYCODE + KEYS.size())).append(";\n");
        for (Key k : KEYS) {
            s.append("<K").append(k.keycode).append("> = ").append(k.keycode).append(";\n");
        }
        s.append("};\n");
        s.append("xkb_types \"wayland-robot-java\" { include \"complete\" };\n");
        s.append("xkb_compatibility \"wayland-robot-java\" { include \"complete\" };\n");
        s.append("xkb_symbols \"wayland-robot-java\" {\n");
        for (Key k : KEYS) {
            s.append("key <K").append(k.keycode).append("> {[ ").append(k.symbols).append(" ]};\n");
        }
        appendModifierMap(s, "Shift", SHIFT);
        appendModifierMap(s, "Control", CONTROL);
        appendModifierMap(s, "Mod1", MOD1);
        appendModifierMap(s, "Mod4", MOD4);
        appendModifierMap(s, "Mod5", MOD5);
        s.append("};\n");
        s.append("};\n");
        return s.toString();
    }

    private static void appendModifierMap(StringBuilder s, String name, int mask) {
        StringBuilder keys = new StringBuilder();
        for (Key k : KEYS) {
            if (k.modifier == mask) {
                keys.append(keys.length() == 0 ? "" : ", ").append("<K").append(k.keycode).append(">");
            }
        }
        if (keys.length() > 0) {
            s.append("modifier_map ").append(name).append(" { ").append(keys).append(" };\n");
        }
    }
}
