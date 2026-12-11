package org.oculix.wayland.robot;

import java.awt.Rectangle;

/**
 * A window of a Wayland desktop, as its compositor reports it: the same
 * record on GNOME, through the OculiX GNOME Shell extension, on KDE Plasma and
 * on COSMIC.
 *
 * @param id the window's id on this desktop, for the robot's window methods
 * @param title the window title, possibly empty
 * @param wmClass the window class, possibly empty
 * @param pid the process id, or a negative value if unknown (always on COSMIC)
 * @param focused whether the window had the keyboard focus when it was listed
 * @param minimized whether the window was minimized when it was listed
 * @param maximized whether the window was maximized when it was listed
 * @param bounds the window frame without its shadow. On COSMIC, in the pixels of
 *     captures and of the pointer; empty while the compositor has not placed the
 *     window. On KDE Plasma, in X11 coordinates, the unit of captures and of the
 *     pointer there. On GNOME, in mutter's logical coordinates, which differ from
 *     capture pixels at a display scale other than 100 %: use
 *     {@link WaylandRobot#captureWindow(long)} to capture a window there
 */
public record DesktopWaylandWindow(long id, String title, String wmClass, int pid, boolean focused,
        boolean minimized, boolean maximized, Rectangle bounds) {
}
