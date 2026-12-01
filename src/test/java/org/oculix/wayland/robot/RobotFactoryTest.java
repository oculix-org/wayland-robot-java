package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RobotFactoryTest {

    @Test
    void gnomeWaylandIsRecognisedInAColonSeparatedList() {
        assertTrue(RobotFactory.isGnomeWayland("wayland", "GNOME"));
        assertTrue(RobotFactory.isGnomeWayland("wayland", "ubuntu:GNOME"));
    }

    @Test
    void otherSessionsAreNotGnomeWayland() {
        assertFalse(RobotFactory.isGnomeWayland("x11", "ubuntu:GNOME"));
        assertFalse(RobotFactory.isGnomeWayland("wayland", "KDE"));
        assertFalse(RobotFactory.isGnomeWayland("wayland", null));
    }

    @Test
    void isSupportedReturnsFalseOnNonLinuxOs() {
        String savedOsName = System.getProperty("os.name");
        System.setProperty("os.name", "Windows 11");
        try {
            assertFalse(RobotFactory.isSupported(),
                    "isSupported() must return false on non-Linux OS");
        } finally {
            if (savedOsName != null) {
                System.setProperty("os.name", savedOsName);
            }
        }
    }
}
