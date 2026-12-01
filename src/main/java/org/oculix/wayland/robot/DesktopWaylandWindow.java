package org.oculix.wayland.robot;

import java.awt.Rectangle;

/**
 * A window of a Wayland desktop, as its compositor reports it: the same
 * record on GNOME, through the OculiX GNOME Shell extension, and on COSMIC.
 *
 * @param id the window's id on this desktop, for the robot's window methods
 * @param title the window title, possibly empty
 * @param wmClass the window class, possibly empty
 * @param pid the process id, or a negative value if unknown (always on COSMIC)
 * @param focused whether the window had the keyboard focus when it was listed
 * @param minimized whether the window was minimized when it was listed
 * @param maximized whether the window was maximized when it was listed
 * @param bounds the window frame without its shadow, in the desktop's coordinates
 */
public record DesktopWaylandWindow(long id, String title, String wmClass, int pid, boolean focused,
        boolean minimized, boolean maximized, Rectangle bounds) {
}
