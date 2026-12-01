package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PortalTokenTest {

    @TempDir
    Path dir;

    private Path file;

    @BeforeEach
    void pointAtATemporaryFile() {
        file = dir.resolve("state").resolve("portal-restore-token");
        System.setProperty(PortalToken.FILE_PROPERTY, file.toString());
    }

    @AfterEach
    void forgetTheFile() {
        System.clearProperty(PortalToken.FILE_PROPERTY);
    }

    @Test
    void nothingStoredReadsAsNull() {
        assertNull(PortalToken.load());
    }

    @Test
    void aStoredTokenIsReadBackAndItsFolderCreated() {
        PortalToken.save("abc-123");
        assertTrue(Files.isRegularFile(file));
        assertEquals("abc-123", PortalToken.load());
    }

    @Test
    void theNewTokenReplacesTheUsedOne() {
        PortalToken.save("first");
        PortalToken.save("second");
        assertEquals("second", PortalToken.load());
    }

    @Test
    void aSessionWithoutTokenRemovesTheUsedOne() {
        PortalToken.save("first");
        PortalToken.save(null);
        assertFalse(Files.exists(file));
        assertNull(PortalToken.load());
    }

    @Test
    void anEmptyFileReadsAsNull() throws Exception {
        Files.createDirectories(file.getParent());
        Files.write(file, "  \n".getBytes(StandardCharsets.UTF_8));
        assertNull(PortalToken.load());
    }

    @Test
    void theFilePropertyDecidesWhereTheTokenGoes() {
        assertEquals(file, PortalToken.file());
    }
}
