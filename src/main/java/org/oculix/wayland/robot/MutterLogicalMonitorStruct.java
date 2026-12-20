package org.oculix.wayland.robot;

import java.util.List;
import java.util.Map;

import org.freedesktop.dbus.Struct;
import org.freedesktop.dbus.annotations.Position;
import org.freedesktop.dbus.types.UInt32;
import org.freedesktop.dbus.types.Variant;

/**
 * One screen of the desktop as mutter lays it out, in
 * {@code org.gnome.Mutter.DisplayConfig.GetCurrentState}, signature
 * {@code (iiduba(ssss)a{sv})}. Monitors that mirror each other share one.
 */
public final class MutterLogicalMonitorStruct extends Struct {

    /** The left edge, in the coordinates of mutter's desktop. */
    @Position(0)
    public final Integer x;

    /** The top edge, in the coordinates of mutter's desktop. */
    @Position(1)
    public final Integer y;

    /** The display scale: 1 at 100 %. */
    @Position(2)
    public final Double scale;

    /** The rotation: 0 for none. */
    @Position(3)
    public final UInt32 transform;

    /** Whether this is the primary screen. */
    @Position(4)
    public final Boolean primary;

    /** The monitors that show this screen: one, or several that mirror each other. */
    @Position(5)
    public final List<MutterMonitorSpecStruct> monitors;

    /** Optional properties. */
    @Position(6)
    public final Map<String, Variant<?>> properties;

    /**
     * Builds a screen from its DBus values.
     *
     * @param x the left edge
     * @param y the top edge
     * @param scale the display scale
     * @param transform the rotation
     * @param primary whether this is the primary screen
     * @param monitors the monitors that show this screen
     * @param properties optional properties
     */
    public MutterLogicalMonitorStruct(Integer x, Integer y, Double scale, UInt32 transform, Boolean primary,
            List<MutterMonitorSpecStruct> monitors, Map<String, Variant<?>> properties) {
        this.x = x;
        this.y = y;
        this.scale = scale;
        this.transform = transform;
        this.primary = primary;
        this.monitors = monitors;
        this.properties = properties;
    }
}
