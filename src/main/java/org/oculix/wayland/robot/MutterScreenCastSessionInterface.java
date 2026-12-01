package org.oculix.wayland.robot;

import java.util.Map;

import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;
import org.freedesktop.dbus.types.Variant;

/** DBus binding for {@code org.gnome.Mutter.ScreenCast.Session}. */
@DBusInterfaceName("org.gnome.Mutter.ScreenCast.Session")
public interface MutterScreenCastSessionInterface extends DBusInterface {

    /**
     * Records a monitor.
     *
     * @param connector the monitor's connector, or an empty string for the primary monitor
     * @param properties stream options; an empty map leaves the cursor out of the frames
     * @return the path of the new stream
     */
    DBusPath RecordMonitor(String connector, Map<String, Variant<?>> properties);
}
