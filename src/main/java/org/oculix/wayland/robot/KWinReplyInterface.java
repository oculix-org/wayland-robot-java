package org.oculix.wayland.robot;

import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;

/**
 * The DBus interface this library exports for the KWin scripts it runs: a
 * script has no return value, so it calls back with its answer.
 */
@DBusInterfaceName("org.oculix.wayland.robot.KWinReply")
public interface KWinReplyInterface extends DBusInterface {

    /**
     * Receives the answer of a script.
     *
     * @param script the name the script was loaded under, which tells the answers apart
     * @param value the answer
     */
    void Reply(String script, String value);
}
