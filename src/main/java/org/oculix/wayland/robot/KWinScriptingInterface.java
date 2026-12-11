package org.oculix.wayland.robot;

import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;

/**
 * DBus binding for KWin's script loader, on {@code org.kde.KWin} at
 * {@code /Scripting}: the two methods this library calls.
 */
@DBusInterfaceName("org.kde.kwin.Scripting")
public interface KWinScriptingInterface extends DBusInterface {

    /**
     * Loads a script from a file, under a name. The script does not run yet.
     *
     * @param filePath the JavaScript file
     * @param pluginName the name the script is known by, unique among loaded scripts
     * @return the script's number, which names its object {@code /Scripting/Script<number>};
     *     negative when KWin did not load it
     */
    int loadScript(String filePath, String pluginName);

    /**
     * Unloads a script.
     *
     * @param pluginName the name given to {@link #loadScript}
     * @return {@code false} if no script has that name
     */
    boolean unloadScript(String pluginName);
}
