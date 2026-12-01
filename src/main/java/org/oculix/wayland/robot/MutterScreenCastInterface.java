package org.oculix.wayland.robot;

import java.util.Map;

import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;
import org.freedesktop.dbus.types.Variant;

/** DBus binding for {@code org.gnome.Mutter.ScreenCast}. */
@DBusInterfaceName("org.gnome.Mutter.ScreenCast")
public interface MutterScreenCastInterface extends DBusInterface {

    /**
     * Creates a screen-cast session.
     *
     * @param properties {@code remote-desktop-session-id} (s) links it to a
     *     remote-desktop session
     * @return the path of the new session
     */
    DBusPath CreateSession(Map<String, Variant<?>> properties);
}
