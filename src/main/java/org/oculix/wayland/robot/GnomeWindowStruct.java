package org.oculix.wayland.robot;

import org.freedesktop.dbus.Struct;
import org.freedesktop.dbus.annotations.Position;
import org.freedesktop.dbus.types.UInt64;

/** One entry of {@code org.oculix.WindowControl.List}, signature {@code (tssibbbiiii)}. */
public final class GnomeWindowStruct extends Struct {

    /** Mutter's window id. */
    @Position(0)
    public final UInt64 id;

    /** The window title. */
    @Position(1)
    public final String title;

    /** The window class. */
    @Position(2)
    public final String wmClass;

    /** The process id, or a negative value if unknown. */
    @Position(3)
    public final Integer pid;

    /** Whether the window has the keyboard focus. */
    @Position(4)
    public final Boolean focused;

    /** Whether the window is minimized. */
    @Position(5)
    public final Boolean minimized;

    /** Whether the window is maximized. */
    @Position(6)
    public final Boolean maximized;

    /** The left edge of the window frame. */
    @Position(7)
    public final Integer x;

    /** The top edge of the window frame. */
    @Position(8)
    public final Integer y;

    /** The width of the window frame. */
    @Position(9)
    public final Integer width;

    /** The height of the window frame. */
    @Position(10)
    public final Integer height;

    /**
     * Builds an entry from its DBus values.
     *
     * @param id Mutter's window id
     * @param title the window title
     * @param wmClass the window class
     * @param pid the process id
     * @param focused whether the window has the keyboard focus
     * @param minimized whether the window is minimized
     * @param maximized whether the window is maximized
     * @param x the left edge of the frame
     * @param y the top edge of the frame
     * @param width the width of the frame
     * @param height the height of the frame
     */
    public GnomeWindowStruct(UInt64 id, String title, String wmClass, Integer pid, Boolean focused,
            Boolean minimized, Boolean maximized, Integer x, Integer y, Integer width, Integer height) {
        this.id = id;
        this.title = title;
        this.wmClass = wmClass;
        this.pid = pid;
        this.focused = focused;
        this.minimized = minimized;
        this.maximized = maximized;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }
}
