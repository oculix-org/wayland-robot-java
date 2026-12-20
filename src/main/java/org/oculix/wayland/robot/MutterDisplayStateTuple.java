package org.oculix.wayland.robot;

import org.freedesktop.dbus.Tuple;
import org.freedesktop.dbus.annotations.Position;

/**
 * The four values {@code org.gnome.Mutter.DisplayConfig.GetCurrentState} returns.
 * A DBus method that returns several values is bound, in dbus-java, to a generic
 * class of this shape: the types are given where the method is declared.
 *
 * @param <A> the type of the configuration serial
 * @param <B> the type of the list of monitors
 * @param <C> the type of the list of logical monitors
 * @param <D> the type of the properties
 */
public final class MutterDisplayStateTuple<A, B, C, D> extends Tuple {

    /** The serial of this configuration. */
    @Position(0)
    public final A serial;

    /** The connected monitors. */
    @Position(1)
    public final B monitors;

    /** The screens of the desktop, as mutter lays them out. */
    @Position(2)
    public final C logicalMonitors;

    /** Properties of the configuration: {@code layout-mode} (u), 1 logical or 2 physical. */
    @Position(3)
    public final D properties;

    /**
     * Builds the answer from its DBus values.
     *
     * @param serial the serial of this configuration
     * @param monitors the connected monitors
     * @param logicalMonitors the screens of the desktop
     * @param properties properties of the configuration
     */
    public MutterDisplayStateTuple(A serial, B monitors, C logicalMonitors, D properties) {
        this.serial = serial;
        this.monitors = monitors;
        this.logicalMonitors = logicalMonitors;
        this.properties = properties;
    }
}
