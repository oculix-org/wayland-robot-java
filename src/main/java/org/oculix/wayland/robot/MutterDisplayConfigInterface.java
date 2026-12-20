package org.oculix.wayland.robot;

import java.util.List;
import java.util.Map;

import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;
import org.freedesktop.dbus.types.UInt32;
import org.freedesktop.dbus.types.Variant;

/**
 * DBus binding for {@code org.gnome.Mutter.DisplayConfig}, on the bus name of the
 * same name at {@code /org/gnome/Mutter/DisplayConfig}: where mutter says which
 * monitors make the desktop.
 */
@DBusInterfaceName("org.gnome.Mutter.DisplayConfig")
public interface MutterDisplayConfigInterface extends DBusInterface {

    /**
     * Reads the monitors and how they are laid out.
     *
     * @return the configuration serial, the connected monitors, the screens of the
     *     desktop with their position, scale and connectors, and the properties of
     *     the configuration
     */
    MutterDisplayStateTuple<UInt32, List<MutterMonitorStruct>, List<MutterLogicalMonitorStruct>,
            Map<String, Variant<?>>> GetCurrentState();
}
