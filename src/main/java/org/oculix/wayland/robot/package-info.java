/**
 * A drop-in {@code java.awt.Robot} replacement for Wayland sessions.
 *
 * <p>Mouse, keyboard, screen capture and windows on Wayland, where
 * {@code java.awt.Robot} silently fails because of
 * <a href="https://bugs.openjdk.org/browse/JDK-8280983">JDK-8280983</a>. One
 * engine per desktop, none of which shows a consent dialog: mutter's own
 * services on GNOME ({@link org.oculix.wayland.robot.MutterRobot}), the
 * kwin-input helper on KDE Plasma ({@link org.oculix.wayland.robot.KdeRobot}),
 * Wayland protocols and {@code /dev/uinput} on COSMIC
 * ({@link org.oculix.wayland.robot.CosmicRobot}). Anywhere else, and as a
 * fallback, {@code xdg-desktop-portal}'s {@code RemoteDesktop}
 * ({@link org.oculix.wayland.robot.PortalRobot}), which asks the user once.
 *
 * <p>Entry point: {@link org.oculix.wayland.robot.RobotFactory}.
 */
package org.oculix.wayland.robot;
