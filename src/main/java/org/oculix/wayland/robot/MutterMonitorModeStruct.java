package org.oculix.wayland.robot;

import java.util.List;
import java.util.Map;

import org.freedesktop.dbus.Struct;
import org.freedesktop.dbus.annotations.Position;
import org.freedesktop.dbus.types.Variant;

/**
 * One mode a monitor offers, in {@code org.gnome.Mutter.DisplayConfig.GetCurrentState},
 * signature {@code (siiddada{sv})}.
 */
public final class MutterMonitorModeStruct extends Struct {

    /** The mode's id. */
    @Position(0)
    public final String id;

    /** The width, in physical pixels. */
    @Position(1)
    public final Integer width;

    /** The height, in physical pixels. */
    @Position(2)
    public final Integer height;

    /** The refresh rate. */
    @Position(3)
    public final Double refreshRate;

    /** The scale mutter would choose for this mode. */
    @Position(4)
    public final Double preferredScale;

    /** The scales this mode supports. */
    @Position(5)
    public final List<Double> supportedScales;

    /** Optional properties: {@code is-current} (b) marks the mode in use. */
    @Position(6)
    public final Map<String, Variant<?>> properties;

    /**
     * Builds a mode from its DBus values.
     *
     * @param id the mode's id
     * @param width the width, in physical pixels
     * @param height the height, in physical pixels
     * @param refreshRate the refresh rate
     * @param preferredScale the scale mutter would choose
     * @param supportedScales the scales this mode supports
     * @param properties optional properties
     */
    public MutterMonitorModeStruct(String id, Integer width, Integer height, Double refreshRate,
            Double preferredScale, List<Double> supportedScales, Map<String, Variant<?>> properties) {
        this.id = id;
        this.width = width;
        this.height = height;
        this.refreshRate = refreshRate;
        this.preferredScale = preferredScale;
        this.supportedScales = supportedScales;
        this.properties = properties;
    }
}
