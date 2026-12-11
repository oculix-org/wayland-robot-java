package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

class GnomeWindowsTest {

    @Test
    void readsAnEmptyGsettingsArray() {
        assertEquals(List.of(), GnomeWindows.parseStrv("@as []\n"));
    }

    @Test
    void readsAGsettingsArray() {
        assertEquals(List.of("a@b.org", "c@d.org"), GnomeWindows.parseStrv("['a@b.org', 'c@d.org']\n"));
    }

    @Test
    void writesAGsettingsArray() {
        assertEquals("['a@b.org', 'c@d.org']", GnomeWindows.formatStrv(List.of("a@b.org", "c@d.org")));
    }

    @Test
    void readsTheGnomeMajorVersion() {
        assertEquals(50, GnomeWindows.gnomeMajor("GNOME Shell 50.1\n"));
        assertEquals(0, GnomeWindows.gnomeMajor("not a version"));
    }

    @Test
    void metadataDeclaresTheRunningGnomeMajor() {
        String metadata = GnomeWindows.metadataJson(50);
        assertTrue(metadata.contains("\"uuid\": \"" + GnomeWindows.UUID + "\""));
        assertTrue(metadata.contains("\"shell-version\": [\"50\"]"));
    }

    @Test
    void shippedExtensionMatchesTheExpectedVersion() throws IOException {
        try (InputStream script = GnomeWindows.class.getResourceAsStream("gnome-extension/extension.js")) {
            assertNotNull(script, "extension.js must be packaged next to GnomeWindows");
            String source = new String(script.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(source.contains("const VERSION = " + GnomeWindows.EXTENSION_VERSION + ";"));
        }
    }

    @Test
    void shippedExtensionDeclaresEveryMethodOfTheBinding() throws IOException {
        try (InputStream script = GnomeWindows.class.getResourceAsStream("gnome-extension/extension.js")) {
            assertNotNull(script, "extension.js must be packaged next to GnomeWindows");
            String source = new String(script.readAllBytes(), StandardCharsets.UTF_8);
            for (Method method : GnomeWindowControlInterface.class.getDeclaredMethods()) {
                if (!method.isSynthetic()) {
                    assertTrue(source.contains("<method name=\"" + method.getName() + "\">"),
                            "extension.js does not declare " + method.getName());
                }
            }
        }
    }
}
