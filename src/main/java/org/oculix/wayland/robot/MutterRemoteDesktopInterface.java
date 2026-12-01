package org.oculix.wayland.robot;

import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;

/**
 * DBus binding for {@code org.gnome.Mutter.RemoteDesktop}, the compositor's own
 * remote-desktop service. Unlike the portal, it shows no consent dialog.
 */
@DBusInterfaceName("org.gnome.Mutter.RemoteDesktop")
public interface MutterRemoteDesktopInterface extends DBusInterface {

    /**
     * Creates a remote-desktop session owned by the calling DBus connection.
     *
     * @return the path of the new session
     */
    DBusPath CreateSession();
}
