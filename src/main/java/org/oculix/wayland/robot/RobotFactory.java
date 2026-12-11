package org.oculix.wayland.robot;

import java.util.Locale;

/**
 * Entry point for the library — creates a {@link WaylandRobot} appropriate to
 * the current session.
 *
 * <p>Picks {@link MutterRobot} on GNOME, {@link KdeRobot} on KDE Plasma and
 * {@link CosmicRobot} on COSMIC, none of which shows a consent dialog, and
 * {@link PortalRobot} on any other desktop session, on KDE Plasma when the
 * kwin-input helper is not installed, or on COSMIC when {@code /dev/uinput} is
 * not writable.
 *
 * <p>The system property {@code wayland.robot.engine} forces an engine:
 * {@code mutter}, {@code kde}, {@code cosmic} or {@code portal}.
 */
public final class RobotFactory {

    /** System property naming the engine to use instead of the detected one. */
    public static final String ENGINE_PROPERTY = "wayland.robot.engine";

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(RobotFactory.class);

    private RobotFactory() {
        // utility
    }

    /**
     * Create a robot for the current desktop session.
     *
     * @return the robot
     * @throws WaylandRobotException if the environment does not look like a
     *     desktop session, or the chosen backend fails to initialise.
     */
    public static WaylandRobot create() {
        // Locale.ROOT: under a Turkish locale "COSMIC" would lower-case to "cosmıc", with a dotless i.
        String forced = System.getProperty(ENGINE_PROPERTY, "").trim().toLowerCase(Locale.ROOT);
        switch (forced) {
            case "mutter":
                return new MutterRobot();
            case "cosmic":
                return new CosmicRobot();
            case "kde":
                return new KdeRobot();
            case "portal":
                return new PortalRobot();
            case "":
                break;
            default:
                throw new WaylandRobotException("Unknown " + ENGINE_PROPERTY + ": " + forced
                        + " (expected mutter, cosmic, kde or portal)");
        }
        String sessionType = System.getenv("XDG_SESSION_TYPE");
        if (sessionType == null || sessionType.isEmpty()) {
            throw new WaylandRobotException("XDG_SESSION_TYPE is not set — "
                    + "this library is intended for use inside a Wayland or X11 session.");
        }
        String desktop = System.getenv("XDG_CURRENT_DESKTOP");
        if (isGnomeWayland(sessionType, desktop)) {
            return new MutterRobot();
        }
        if (isKdeWayland(sessionType, desktop) && KdeRobot.isAvailable()) {
            try {
                return new KdeRobot();
            } catch (WaylandRobotException e) {
                LOG.warn("KDE engine unavailable, falling back to the portal: {}", e.getMessage());
            }
        }
        if (isCosmic(desktop) && UinputPointer.isAvailable()) {
            try {
                return new CosmicRobot();
            } catch (WaylandRobotException e) {
                LOG.warn("COSMIC engine unavailable, falling back to the portal: {}", e.getMessage());
            }
        }
        return new PortalRobot();
    }

    /**
     * Tells whether a session is COSMIC.
     *
     * @param currentDesktop the value of {@code XDG_CURRENT_DESKTOP}; may be null
     * @return {@code true} if COSMIC is listed
     */
    public static boolean isCosmic(String currentDesktop) {
        if (currentDesktop == null) {
            return false;
        }
        for (String desktop : currentDesktop.split(":")) {
            if ("COSMIC".equalsIgnoreCase(desktop)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether a session is KDE Plasma on Wayland.
     *
     * @param sessionType the value of {@code XDG_SESSION_TYPE}
     * @param currentDesktop the value of {@code XDG_CURRENT_DESKTOP}; may be null
     * @return {@code true} if the session type is wayland and KDE is listed
     */
    public static boolean isKdeWayland(String sessionType, String currentDesktop) {
        if (!"wayland".equalsIgnoreCase(sessionType) || currentDesktop == null) {
            return false;
        }
        for (String desktop : currentDesktop.split(":")) {
            if ("KDE".equalsIgnoreCase(desktop)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether a session is GNOME on Wayland.
     *
     * @param sessionType the value of {@code XDG_SESSION_TYPE}
     * @param currentDesktop the value of {@code XDG_CURRENT_DESKTOP}, a
     *     colon-separated list such as {@code ubuntu:GNOME}; may be null
     * @return {@code true} if the session type is wayland and GNOME is listed
     */
    public static boolean isGnomeWayland(String sessionType, String currentDesktop) {
        if (!"wayland".equalsIgnoreCase(sessionType) || currentDesktop == null) {
            return false;
        }
        for (String desktop : currentDesktop.split(":")) {
            if ("GNOME".equalsIgnoreCase(desktop)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return {@code true} if the runtime environment looks suitable for the
     *     portal backend (i.e. a Linux desktop session is active).
     */
    public static boolean isSupported() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux")) {
            return false;
        }
        String sessionType = System.getenv("XDG_SESSION_TYPE");
        return sessionType != null && !sessionType.isEmpty();
    }
}
