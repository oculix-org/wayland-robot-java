package org.oculix.wayland.robot;

import java.util.List;
import java.util.Map;

import org.freedesktop.dbus.Struct;
import org.freedesktop.dbus.annotations.Position;
import org.freedesktop.dbus.types.Variant;

/**
 * One connected monitor, in {@code org.gnome.Mutter.DisplayConfig.GetCurrentState},
 * signature {@code ((ssss)a(siiddada{sv})a{sv})}.
 */
public final class MutterMonitorStruct extends Struct {

    /** What names the monitor. */
    @Position(0)
    public final MutterMonitorSpecStruct spec;

    /** The modes it offers. */
    @Position(1)
    public final List<MutterMonitorModeStruct> modes;

    /** Optional properties, such as {@code display-name} (s). */
    @Position(2)
    public final Map<String, Variant<?>> properties;

    /**
     * Builds a monitor from its DBus values.
     *
     * @param spec what names the monitor
     * @param modes the modes it offers
     * @param properties optional properties
     */
    public MutterMonitorStruct(MutterMonitorSpecStruct spec, List<MutterMonitorModeStruct> modes,
            Map<String, Variant<?>> properties) {
        this.spec = spec;
        this.modes = modes;
        this.properties = properties;
    }
}
