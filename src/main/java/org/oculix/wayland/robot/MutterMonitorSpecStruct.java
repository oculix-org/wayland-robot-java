package org.oculix.wayland.robot;

import org.freedesktop.dbus.Struct;
import org.freedesktop.dbus.annotations.Position;

/**
 * What names a monitor in {@code org.gnome.Mutter.DisplayConfig.GetCurrentState},
 * signature {@code (ssss)}.
 */
public final class MutterMonitorSpecStruct extends Struct {

    /** The connector the monitor is plugged in, such as {@code DP-1}: the name {@code RecordMonitor} takes. */
    @Position(0)
    public final String connector;

    /** The vendor name. */
    @Position(1)
    public final String vendor;

    /** The product name. */
    @Position(2)
    public final String product;

    /** The product serial. */
    @Position(3)
    public final String serial;

    /**
     * Builds a name from its DBus values.
     *
     * @param connector the connector
     * @param vendor the vendor name
     * @param product the product name
     * @param serial the product serial
     */
    public MutterMonitorSpecStruct(String connector, String vendor, String product, String serial) {
        this.connector = connector;
        this.vendor = vendor;
        this.product = product;
        this.serial = serial;
    }
}
