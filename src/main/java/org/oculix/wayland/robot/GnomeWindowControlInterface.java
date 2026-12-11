package org.oculix.wayland.robot;

import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;
import org.freedesktop.dbus.types.UInt32;
import org.freedesktop.dbus.types.UInt64;

/**
 * DBus binding for the interface exported inside GNOME Shell by the OculiX
 * extension, on {@code org.gnome.Shell} at {@code /org/oculix/WindowControl}.
 */
@DBusInterfaceName("org.oculix.WindowControl")
public interface GnomeWindowControlInterface extends DBusInterface {

    /**
     * Returns the version of the loaded extension.
     *
     * @return the extension's version number
     */
    UInt32 Version();

    /**
     * Lists the normal windows, in stacking order.
     *
     * @return one entry per window
     */
    java.util.List<GnomeWindowStruct> List();

    /**
     * Brings a window to the front and gives it the focus.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     */
    boolean Activate(UInt64 id);

    /**
     * Returns the window that has the keyboard focus.
     *
     * @return Mutter's window id, or 0 if no window has the focus
     */
    UInt64 FocusedId();

    /**
     * Reads where the pointer is, whoever moved it.
     *
     * @return its position, in the coordinates of the window list
     */
    GnomePointerStruct Pointer();

    /**
     * Asks a window to close, as its close button would.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     */
    boolean Close(UInt64 id);

    /**
     * Minimizes a window.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     */
    boolean Minimize(UInt64 id);

    /**
     * Maximizes a window and gives it the focus.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     */
    boolean Maximize(UInt64 id);

    /**
     * Returns a minimized window to its previous state, or a maximized one to its
     * normal size, and gives it the focus.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     */
    boolean Restore(UInt64 id);

    /**
     * Reads the clipboard.
     *
     * @return its text, or an empty string
     */
    String GetClipboard();

    /**
     * Replaces the clipboard's content.
     *
     * @param text the new text
     */
    void SetClipboard(String text);
}
