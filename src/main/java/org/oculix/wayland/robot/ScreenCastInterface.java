package org.oculix.wayland.robot;

import java.util.Map;

import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.FileDescriptor;
import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;
import org.freedesktop.dbus.types.Variant;

/**
 * DBus binding for {@code org.freedesktop.portal.ScreenCast}, limited to what a
 * RemoteDesktop session needs to send absolute pointer motion and to read the
 * screen.
 *
 * <p>The portal only accepts {@code NotifyPointerMotionAbsolute} relative to a
 * screen-cast stream. Selecting a monitor source on the same session, before
 * {@code RemoteDesktop.Start}, makes {@code Start} return that stream: its PipeWire
 * node id and its position and size in the compositor's logical coordinates.
 */
@DBusInterfaceName("org.freedesktop.portal.ScreenCast")
public interface ScreenCastInterface extends DBusInterface {

    /**
     * Selects the sources to cast on an existing RemoteDesktop session.
     *
     * @param session the session handle returned by {@code RemoteDesktop.CreateSession}
     * @param options {@code types} (u, 1 = monitor), {@code multiple} (b) and
     *     {@code handle_token} (s)
     * @return the path of the portal request whose {@code Response} signal carries the result
     */
    DBusPath SelectSources(DBusPath session, Map<String, Variant<?>> options);

    /**
     * Opens a PipeWire connection on which the session's streams can be read.
     * Valid once {@code Start} has returned.
     *
     * @param session the session handle, here the RemoteDesktop session
     * @param options no options are defined yet; pass an empty map
     * @return a file descriptor of a PipeWire remote, to give to a PipeWire
     *     client such as GStreamer's {@code pipewiresrc}
     */
    FileDescriptor OpenPipeWireRemote(DBusPath session, Map<String, Variant<?>> options);
}
