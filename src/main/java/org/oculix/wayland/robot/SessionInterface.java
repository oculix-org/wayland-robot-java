package org.oculix.wayland.robot;

import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;

/**
 * DBus client binding for {@code org.freedesktop.portal.Session}, the object a
 * portal returns for a {@code RemoteDesktop} or {@code ScreenCast} session.
 *
 * <p>Spec: <a href="https://flatpak.github.io/xdg-desktop-portal/docs/doc-org.freedesktop.portal.Session.html">
 * portal.Session</a>.
 */
@DBusInterfaceName("org.freedesktop.portal.Session")
public interface SessionInterface extends DBusInterface {

    /** Ends the session: the portal stops its streams and releases its devices. */
    void Close();
}
