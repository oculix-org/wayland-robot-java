package org.oculix.wayland.robot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the portal's restore token between runs, so that the consent dialog is
 * shown once and not on every session.
 *
 * <p>The portal hands out a token when the user accepts a session that asked to
 * persist. Presenting it on the next {@code SelectDevices} restores the session
 * without a dialog. A token works once: each session returns a new one, which
 * replaces the previous file. A token that the portal no longer accepts is
 * ignored by it, and the user is asked again.
 *
 * <p>The file is {@code $XDG_STATE_HOME/wayland-robot-java/portal-restore-token},
 * or {@code ~/.local/state/...} when the variable is not set, readable by its
 * owner only. The system property {@code wayland.robot.portal.tokenFile} names
 * another file.
 */
final class PortalToken {

    private static final Logger LOG = LoggerFactory.getLogger(PortalToken.class);

    /** System property naming the token file. */
    static final String FILE_PROPERTY = "wayland.robot.portal.tokenFile";

    private PortalToken() {
        // utility
    }

    /**
     * Tells where the token is kept.
     *
     * @return the token file, which may not exist
     */
    static Path file() {
        String override = System.getProperty(FILE_PROPERTY);
        if (override != null && !override.isEmpty()) {
            return Paths.get(override);
        }
        String state = System.getenv("XDG_STATE_HOME");
        Path base = state != null && !state.isEmpty()
                ? Paths.get(state)
                : Paths.get(System.getProperty("user.home"), ".local", "state");
        return base.resolve("wayland-robot-java").resolve("portal-restore-token");
    }

    /**
     * Reads the stored token.
     *
     * @return the token, or {@code null} when none is stored or it cannot be read
     */
    static String load() {
        Path file = file();
        try {
            if (!Files.isRegularFile(file)) {
                return null;
            }
            String token = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
            return token.isEmpty() ? null : token;
        } catch (IOException e) {
            LOG.debug("Cannot read the portal token {}", file, e);
            return null;
        }
    }

    /**
     * Stores the token of the session that just started, replacing the previous
     * one. A used token is worthless, so a session that returned none removes
     * the file.
     *
     * @param token the new token, or {@code null} when the portal returned none
     */
    static void save(String token) {
        Path file = file();
        try {
            if (token == null || token.trim().isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            if (Files.notExists(file)) {
                // Born private: written first and restricted after, the token would be
                // readable by other users of the machine for a moment.
                try {
                    Files.createFile(file,
                            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } catch (UnsupportedOperationException e) {
                    // not a POSIX file system: the write below creates it
                }
            }
            Files.write(file, token.trim().getBytes(StandardCharsets.UTF_8));
            try {
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException e) {
                LOG.debug("{} is not on a POSIX file system; its permissions are left as they are", file);
            }
        } catch (IOException e) {
            LOG.warn("Cannot store the portal token in {}; the consent dialog will be shown again", file, e);
        }
    }
}
