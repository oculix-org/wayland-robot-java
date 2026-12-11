package org.oculix.wayland.robot;

import org.freedesktop.dbus.Struct;
import org.freedesktop.dbus.annotations.Position;

/** The answer of {@code org.oculix.WindowControl.Pointer}, signature {@code (ii)}. */
public final class GnomePointerStruct extends Struct {

    /** The pointer's X, in the coordinates of the window list. */
    @Position(0)
    public final Integer x;

    /** The pointer's Y, in the coordinates of the window list. */
    @Position(1)
    public final Integer y;

    /**
     * Builds a position from its DBus values.
     *
     * @param x the pointer's X
     * @param y the pointer's Y
     */
    public GnomePointerStruct(Integer x, Integer y) {
        this.x = x;
        this.y = y;
    }
}
