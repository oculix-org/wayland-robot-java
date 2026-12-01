package org.oculix.wayland.robot;

import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;
import org.freedesktop.dbus.types.UInt32;

/**
 * DBus binding for {@code org.gnome.Mutter.RemoteDesktop.Session}. Mutter only
 * accepts these calls from the DBus connection that created the session.
 */
@DBusInterfaceName("org.gnome.Mutter.RemoteDesktop.Session")
public interface MutterRemoteDesktopSessionInterface extends DBusInterface {

    /** Starts the session and the screen-cast session linked to it. */
    void Start();

    /** Stops the session and the screen-cast session linked to it. */
    void Stop();

    /**
     * Presses or releases a key.
     *
     * @param keysym the X11 keysym
     * @param pressed {@code true} to press, {@code false} to release
     */
    void NotifyKeyboardKeysym(UInt32 keysym, boolean pressed);

    /**
     * Presses or releases a mouse button.
     *
     * @param button the evdev button code
     * @param pressed {@code true} to press, {@code false} to release
     */
    void NotifyPointerButton(int button, boolean pressed);

    /**
     * Moves the pointer inside a screen-cast stream.
     *
     * @param stream the path of the stream
     * @param x the horizontal position inside the stream
     * @param y the vertical position inside the stream
     */
    void NotifyPointerMotionAbsolute(String stream, double x, double y);

    /**
     * Scrolls by whole wheel notches.
     *
     * @param axis {@code 0} for vertical, {@code 1} for horizontal
     * @param steps the number of notches
     */
    void NotifyPointerAxisDiscrete(UInt32 axis, int steps);
}
