package org.oculix.wayland.robot;

import java.io.File;
import java.io.PrintStream;
import java.nio.file.Path;

/**
 * Command line of the library: prepares a machine for the window functions and
 * reports what will work, without writing any Java.
 *
 * <pre>
 * java -jar wayland-robot-java-cli.jar install
 * java -jar wayland-robot-java-cli.jar check
 * </pre>
 *
 * <p>The {@code -cli} jar carries the dependencies and is built next to the
 * library jar; with the library jar alone, name this class and put the
 * dependencies on the class path.
 *
 * <p>{@code install} installs the GNOME Shell extension that {@link GnomeWindows}
 * needs, for the current user. On KDE Plasma it copies the kwin-input release out
 * of the jar and prints the command that installs it; on COSMIC it prints the
 * commands that allow the virtual pointer. Those commands need an administrator
 * and are never run from here. {@code check} changes nothing and prints the state
 * of the session.
 *
 * <p>Exit codes: {@link #EXIT_READY} when the window functions can be used now,
 * {@link #EXIT_NEEDS_LOGIN} when the extension is installed and waits for the
 * next login, {@link #EXIT_UNAVAILABLE} for anything that prevents it.
 */
public final class Setup {

    /** The window functions can be used now. */
    public static final int EXIT_READY = 0;

    /** Nothing can be set up here; the message says why. */
    public static final int EXIT_UNAVAILABLE = 1;

    /** The extension is installed; GNOME Shell loads it at the next login. */
    public static final int EXIT_NEEDS_LOGIN = 2;

    private Setup() {
        // command line
    }

    /**
     * Runs one command and exits with its code.
     *
     * @param args {@code install} or {@code check}
     */
    public static void main(String[] args) {
        // A command prints its report and nothing else: without a logging backend
        // on the class path, SLF4J would announce that it found none.
        if (System.getProperty("slf4j.internal.verbosity") == null) {
            System.setProperty("slf4j.internal.verbosity", "ERROR");
        }
        System.exit(run(args, System.out));
    }

    /** The commands an administrator runs once so that users of a group can create a virtual pointer. */
    static final String[] UINPUT_COMMANDS = {
        "sudo groupadd -f uinput",
        "echo 'KERNEL==\"uinput\", GROUP=\"uinput\", MODE=\"0660\", OPTIONS+=\"static_node=uinput\"'"
                + " | sudo tee /etc/udev/rules.d/60-wayland-robot-uinput.rules",
        "echo uinput | sudo tee /etc/modules-load.d/wayland-robot-uinput.conf",
        "sudo modprobe uinput",
        "sudo udevadm control --reload-rules",
        "sudo udevadm trigger --name-match=uinput",
        "sudo usermod -aG uinput \"$USER\"",
    };

    /** The Wayland protocols the COSMIC engine relies on, with what each one is for. */
    static final String[][] COSMIC_PROTOCOLS = {
        {"wl_seat", "Seat"},
        {"wl_output", "Output"},
        {"wl_shm", "Shared memory"},
        {"zwp_virtual_keyboard_manager_v1", "Keyboard"},
        {"ext_image_copy_capture_manager_v1", "Capture"},
        {"ext_output_image_capture_source_manager_v1", "Screen source"},
        {"ext_foreign_toplevel_image_capture_source_manager_v1", "Window source"},
        {"ext_foreign_toplevel_list_v1", "Windows"},
        {"zcosmic_toplevel_info_v1", "Window list"},
        {"zcosmic_toplevel_manager_v1", "Window control"},
    };

    static boolean isCosmic(String desktop) {
        return RobotFactory.isCosmic(desktop);
    }

    /**
     * COSMIC: the pointer goes through {@code /dev/uinput}, which a default system
     * opens to root only. The commands are printed, never run: granting the right
     * is the administrator's decision.
     */
    private static int cosmic(String command, PrintStream out) {
        boolean protocolsComplete = true;
        try (WaylandConnection wayland = WaylandConnection.open()) {
            for (String[] p : COSMIC_PROTOCOLS) {
                WaylandConnection.Global g = wayland.globals().get(p[0]);
                protocolsComplete &= g != null;
                out.println(String.format("%-13s: %s %s", p[1], p[0],
                        g == null ? "MISSING" : "v" + g.version));
            }
        } catch (WaylandRobotException e) {
            out.println("Wayland      : " + e.getMessage());
            return EXIT_UNAVAILABLE;
        }
        if (!protocolsComplete) {
            out.println("COSMIC engine: this compositor lacks a protocol the engine needs");
            return EXIT_UNAVAILABLE;
        }
        if (UinputPointer.isAvailable()) {
            out.println("COSMIC engine: ready, " + UinputPointer.DEVICE + " is writable (no consent dialog)");
            return EXIT_READY;
        }
        out.println("COSMIC engine: " + UinputPointer.DEVICE + " is not writable by this user, the pointer cannot be created");
        if (command.equals("check")) {
            out.println("               run this command with 'install' to see how to allow it");
            return EXIT_UNAVAILABLE;
        }
        out.println();
        out.println("This library does not change system settings. An administrator can allow");
        out.println("the virtual pointer once with these commands. They create a dedicated group,");
        out.println("'uinput', that opens " + UinputPointer.DEVICE + " and nothing else: it does not give");
        out.println("access to the keyboards, unlike the 'input' group.");
        out.println();
        for (String line : UINPUT_COMMANDS) {
            out.println("  " + line);
        }
        out.println();
        out.println("Then log out and back in once, so that the new group applies.");
        return EXIT_NEEDS_LOGIN;
    }

    /**
     * The command that installs the kwin-input package fitting a system.
     *
     * @param dir where the packages were copied
     * @param arch the value of {@code os.arch}
     * @param apt whether apt is present
     * @param dnf whether dnf is present
     * @return the command, or null when no package fits (another architecture, or
     *     neither package manager)
     */
    static String kdeInstallCommand(Path dir, String arch, boolean apt, boolean dnf) {
        String name = KdeRobot.helperPackage(arch, apt, dnf);
        if (name == null) {
            return null;
        }
        return "sudo " + (KdeRobot.DEB.equals(name) ? "apt" : "dnf") + " install '" + dir.resolve(name) + "'";
    }

    /**
     * KDE Plasma: input and capture go through kwin-input, a separate program that
     * KWin trusts once its package is installed. Its release is copied out of the
     * jar and the command is printed, never run: installing it is the user's decision.
     */
    private static int kde(String command, PrintStream out) {
        String helper = KdeRobot.findHelper();
        if (helper != null) {
            try (KdeRobot ignored = new KdeRobot()) {
                out.println("KDE engine   : ready, " + helper + " answers (no consent dialog)");
                return EXIT_READY;
            } catch (WaylandRobotException e) {
                out.println("KDE engine   : " + helper + " is installed but does not answer");
                out.println("               " + e.getMessage());
                out.println("               if it was just installed, log out and back in once:");
                out.println("               KWin reads its permissions at login");
                return EXIT_UNAVAILABLE;
            }
        }
        out.println("KDE engine   : kwin-input is not installed, input and capture only reach X11 windows");
        if (command.equals("check")) {
            out.println("               run this command with 'install' to see how to install it");
            return EXIT_UNAVAILABLE;
        }
        out.println();
        out.println("kwin-input is a separate program written by SamuelCGilbert, licensed GPL-3.0-or-later.");
        out.println("Version " + KdeRobot.HELPER_VERSION + " is his 1.0.0 with one change made by this project, so that");
        out.println("shortcuts work on KWin 6.6 and older. This library does not install it: the decision is yours.");
        if (!KdeRobot.hasHelperPackages()) {
            out.println("This jar does not carry its packages. They are published, with the source, at");
            out.println();
            out.println("  " + KdeRobot.HELPER_RELEASE_URL);
            out.println();
            out.println("Install the one for your system, then log out and back in once.");
            return EXIT_UNAVAILABLE;
        }
        Path dir;
        try {
            dir = KdeRobot.extractHelperPackages(KdeRobot.helperPackagesDir());
        } catch (WaylandRobotException e) {
            out.println("KDE engine   : " + e.getMessage());
            return EXIT_UNAVAILABLE;
        }
        out.println("Its packages, source, licence and checksums were copied, unchanged, to");
        out.println();
        out.println("  " + dir);
        out.println();
        String install = kdeInstallCommand(dir, System.getProperty("os.arch"),
                new File("/usr/bin/apt").canExecute(), new File("/usr/bin/dnf").canExecute());
        if (install == null) {
            out.println("No package fits this system (they are for x86-64, with apt or dnf).");
            out.println("Build it from " + KdeRobot.SOURCE + " as its README says.");
        } else {
            out.println("Install it with:");
            out.println();
            out.println("  " + install);
        }
        out.println();
        out.println("Then log out and back in once: KWin reads its permissions at login.");
        return EXIT_NEEDS_LOGIN;
    }

    /**
     * Runs one command.
     *
     * @param args {@code install} or {@code check}
     * @param out where the report goes
     * @return one of the {@code EXIT_*} codes
     */
    static int run(String[] args, PrintStream out) {
        String command = args.length == 1 ? args[0] : "";
        if (!command.equals("install") && !command.equals("check")) {
            out.println("Usage: Setup install | check");
            out.println("  install  install the GNOME Shell extension used for the window functions;");
            out.println("           on KDE and COSMIC, print the commands that need an administrator");
            out.println("  check    report what works in this session, without changing anything");
            return EXIT_UNAVAILABLE;
        }

        String sessionType = System.getenv("XDG_SESSION_TYPE");
        String desktop = System.getenv("XDG_CURRENT_DESKTOP");
        boolean gnomeWayland = sessionType != null && RobotFactory.isGnomeWayland(sessionType, desktop);
        out.println("Session type : " + (sessionType == null ? "(XDG_SESSION_TYPE is not set)" : sessionType));
        out.println("Desktop      : " + (desktop == null ? "(XDG_CURRENT_DESKTOP is not set)" : desktop));
        boolean kdeWayland = sessionType != null && RobotFactory.isKdeWayland(sessionType, desktop);
        out.println("Input engine : " + (gnomeWayland
                ? "MutterRobot, no consent dialog"
                : kdeWayland && KdeRobot.isAvailable()
                        ? "KdeRobot, no consent dialog"
                        : isCosmic(desktop) && UinputPointer.isAvailable()
                                ? "CosmicRobot, no consent dialog"
                                : "PortalRobot, with the portal's consent dialog"));
        if (kdeWayland) {
            return kde(command, out);
        }
        if (isCosmic(desktop)) {
            return cosmic(command, out);
        }
        if (!gnomeWayland) {
            out.println("Windows      : not available, the window functions need GNOME on Wayland");
            return EXIT_UNAVAILABLE;
        }

        try (GnomeWindows windows = new GnomeWindows()) {
            if (windows.isReady()) {
                out.println("Windows      : ready, the extension " + GnomeWindows.UUID + " is running");
                return EXIT_READY;
            }
            if (windows.areExtensionsDisabled()) {
                out.println("Windows      : blocked, GNOME user extensions are disabled on this machine");
                out.println("               (gsettings org.gnome.shell disable-user-extensions is true)");
                return EXIT_UNAVAILABLE;
            }
            if (command.equals("check")) {
                out.println("Windows      : the extension " + GnomeWindows.UUID + " is not running");
                out.println("               run this command with 'install' to set it up");
                return EXIT_UNAVAILABLE;
            }
            if (windows.install()) {
                out.println("Windows      : ready, the extension " + GnomeWindows.UUID + " was installed and is running");
                return EXIT_READY;
            }
            out.println("Windows      : the extension " + GnomeWindows.UUID + " is installed");
            out.println("               log out and back in once to activate it");
            return EXIT_NEEDS_LOGIN;
        } catch (WaylandRobotException e) {
            out.println("Windows      : " + e.getMessage());
            return EXIT_UNAVAILABLE;
        }
    }
}
