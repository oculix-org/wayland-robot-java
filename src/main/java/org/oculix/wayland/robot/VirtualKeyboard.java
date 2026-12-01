package org.oculix.wayland.robot;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A keyboard through the Wayland virtual keyboard protocol
 * ({@code zwp_virtual_keyboard_manager_v1}): no consent dialog, and the layout
 * is this library's own ({@link XkbKeymap}), so keys type the same symbols on any
 * desktop layout.
 */
final class VirtualKeyboard {

    private static final String MANAGER = "zwp_virtual_keyboard_manager_v1";
    private static final int MANAGER_CREATE = 0;
    private static final int KEYMAP = 0;
    private static final int KEY = 1;
    private static final int MODIFIERS = 2;
    private static final int DESTROY = 3;
    private static final int FORMAT_XKB_V1 = 1;

    private final WaylandConnection wayland;
    private final int keyboard;
    private int depressed;

    /**
     * Creates the virtual keyboard on a seat and hands it the layout.
     *
     * @param wayland the connection
     * @param seat the bound {@code wl_seat}
     * @throws WaylandRobotException if the compositor refuses the keyboard or its layout
     */
    VirtualKeyboard(WaylandConnection wayland, int seat) {
        this.wayland = wayland;
        int manager = wayland.bind(MANAGER, 1);
        keyboard = wayland.newId();
        wayland.send(manager, MANAGER_CREATE, new WaylandConnection.Args().uint(seat).uint(keyboard));

        byte[] text = XkbKeymap.text().getBytes(StandardCharsets.US_ASCII);
        byte[] keymap = new byte[text.length + 1];   // the compositor maps it as a C string
        System.arraycopy(text, 0, keymap, 0, text.length);
        Path file = null;
        try {
            file = Files.createTempFile(runtimeDir(), "wayland-robot-keymap", ".xkb");
            Files.write(file, keymap);
            try (FileInputStream in = new FileInputStream(file.toFile())) {
                wayland.send(keyboard, KEYMAP,
                        new WaylandConnection.Args().uint(FORMAT_XKB_V1).uint(keymap.length), in.getFD());
                wayland.roundtrip();
            }
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot hand the keyboard layout to the compositor", e);
        } finally {
            deleteQuietly(file);
        }
    }

    /**
     * Presses or releases a key.
     *
     * @param vk an AWT {@code VK_*} code
     * @param pressed {@code true} to press
     * @throws WaylandRobotException if the layout has no such key
     */
    void key(int vk, boolean pressed) {
        XkbKeymap.Key k = XkbKeymap.forAwt(vk);
        if (k == null) {
            throw new WaylandRobotException("Unsupported key code: " + vk);
        }
        wayland.send(keyboard, KEY, new WaylandConnection.Args()
                .uint((int) System.currentTimeMillis()).uint(k.keycode - 8).uint(pressed ? 1 : 0));
        if (k.modifier != 0) {
            depressed = pressed ? depressed | k.modifier : depressed & ~k.modifier;
            wayland.send(keyboard, MODIFIERS, new WaylandConnection.Args()
                    .uint(depressed).uint(0).uint(0).uint(0));
        }
        wayland.roundtrip();
    }

    /** Removes the virtual keyboard. */
    void destroy() {
        wayland.send(keyboard, DESTROY, new WaylandConnection.Args());
    }

    /** Where shared files go: the session's runtime directory, a memory file system. */
    static Path runtimeDir() {
        String dir = System.getenv("XDG_RUNTIME_DIR");
        if (dir == null || dir.isEmpty()) {
            throw new WaylandRobotException("XDG_RUNTIME_DIR is not set");
        }
        return Path.of(dir);
    }

    static void deleteQuietly(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                // a leftover in the runtime directory goes away with the session
            }
        }
    }
}
