package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SetupTest {

    private static String[] run(String... args) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int code = Setup.run(args, new PrintStream(bytes, true, StandardCharsets.UTF_8));
        return new String[] {String.valueOf(code), bytes.toString(StandardCharsets.UTF_8)};
    }

    @Test
    void noCommandPrintsTheUsageAndChangesNothing() {
        String[] result = run();
        assertEquals(String.valueOf(Setup.EXIT_UNAVAILABLE), result[0]);
        assertTrue(result[1].startsWith("Usage: Setup install | check"), result[1]);
    }

    @Test
    void unknownCommandPrintsTheUsage() {
        String[] result = run("remove");
        assertEquals(String.valueOf(Setup.EXIT_UNAVAILABLE), result[0]);
        assertTrue(result[1].contains("install  install the GNOME Shell extension"), result[1]);
    }

    @Test
    void twoArgumentsPrintTheUsage() {
        String[] result = run("install", "check");
        assertEquals(String.valueOf(Setup.EXIT_UNAVAILABLE), result[0]);
        assertTrue(result[1].startsWith("Usage:"), result[1]);
    }

    @Test
    void cosmicIsRecognisedInTheDesktopList() {
        assertTrue(Setup.isCosmic("COSMIC"));
        assertTrue(Setup.isCosmic("pop:COSMIC"));
        assertTrue(!Setup.isCosmic("ubuntu:GNOME"));
        assertTrue(!Setup.isCosmic(null));
    }

    @Test
    void theUinputCommandsUseADedicatedGroupNotInput() {
        String all = String.join(" ; ", Setup.UINPUT_COMMANDS);
        assertTrue(all.contains("GROUP=\"uinput\""), all);
        assertTrue(!all.contains("GROUP=\"input\""), all);
        assertTrue(!all.contains("-aG input "), all);
    }

    @Test
    void theKdeInstallCommandFitsThePackageManagerAndTheArchitecture() {
        Path dir = Path.of("packages");
        String apt = Setup.kdeInstallCommand(dir, "amd64", true, false);
        assertTrue(apt.startsWith("sudo apt install '") && apt.endsWith(KdeRobot.DEB + "'"), apt);
        String dnf = Setup.kdeInstallCommand(dir, "x86_64", false, true);
        assertTrue(dnf.startsWith("sudo dnf install '") && dnf.endsWith(KdeRobot.RPM + "'"), dnf);
        assertNull(Setup.kdeInstallCommand(dir, "amd64", false, false));
        assertNull(Setup.kdeInstallCommand(dir, "aarch64", true, true));
    }

    @Test
    void aJarWithoutTheKwinInputReleaseSaysWhereToGetIt(@TempDir Path dir) {
        // The release is added to the jar when the library is published, not in a local build.
        assumeFalse(KdeRobot.hasHelperPackages());
        WaylandRobotException e = assertThrows(WaylandRobotException.class,
                () -> KdeRobot.extractHelperPackages(dir));
        assertTrue(e.getMessage().contains(KdeRobot.HELPER_RELEASE_URL), e.getMessage());
    }
}
