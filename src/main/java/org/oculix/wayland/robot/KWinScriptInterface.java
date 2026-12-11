package org.oculix.wayland.robot;

import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;

/**
 * DBus binding for one script loaded in KWin, on {@code org.kde.KWin} at
 * {@code /Scripting/Script<number>}.
 */
@DBusInterfaceName("org.kde.kwin.Script")
public interface KWinScriptInterface extends DBusInterface {

    /** Runs the script. */
    void run();
}
