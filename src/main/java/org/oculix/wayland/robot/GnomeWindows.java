package org.oculix.wayland.robot;

import java.awt.Point;
import java.awt.Rectangle;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.freedesktop.dbus.connections.impl.DBusConnection;
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder;
import org.freedesktop.dbus.exceptions.DBusException;
import org.freedesktop.dbus.exceptions.DBusExecutionException;
import org.freedesktop.dbus.types.UInt64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lists and activates windows on GNOME Wayland through a small GNOME Shell extension.
 *
 * <p>Wayland hides other clients' windows from an application, and GNOME refuses
 * to raise a window for a client without an activation token. Code running inside
 * GNOME Shell has neither limit, so this class ships an extension that exposes
 * those operations over DBus.
 *
 * <p>{@link #install()} works for the current user without root, offline. GNOME
 * Shell cannot load new code into a running Wayland session, so a first install or
 * an upgrade takes effect at the next login. Needs GNOME 45 or later.
 */
public final class GnomeWindows implements Closeable {

    private static final Logger LOG = LoggerFactory.getLogger(GnomeWindows.class);

    static final String UUID = "oculix-window-control@oculix.org";

    /** Must match {@code VERSION} in {@code extension.js}. */
    static final int EXTENSION_VERSION = 2;

    private static final String SHELL_BUS = "org.gnome.Shell";
    private static final String OBJECT_PATH = "/org/oculix/WindowControl";
    private static final String EXTENSION_RESOURCE = "gnome-extension/extension.js";
    private static final int MINIMUM_GNOME = 45;
    private static final long COMMAND_TIMEOUT_SECONDS = 15;
    private static final Pattern QUOTED = Pattern.compile("'([^']*)'");
    private static final Pattern FIRST_NUMBER = Pattern.compile("(\\d+)");

    private final DBusConnection conn;
    private final GnomeWindowControlInterface control;

    /**
     * Connects to the session bus. It does not need the extension to be loaded yet.
     *
     * @throws WaylandRobotException if the session bus is unavailable
     */
    public GnomeWindows() {
        try {
            conn = DBusConnectionBuilder.forSessionBus().withShared(false).build();
            control = conn.getRemoteObject(SHELL_BUS, OBJECT_PATH, GnomeWindowControlInterface.class);
        } catch (DBusException e) {
            throw new WaylandRobotException("Cannot connect to the session bus", e);
        }
    }

    /**
     * Tells whether the expected version of the extension is running.
     *
     * @return {@code true} if the window operations can be used now
     */
    public boolean isReady() {
        try {
            return control.Version().intValue() == EXTENSION_VERSION;
        } catch (DBusExecutionException e) {
            LOG.debug("The extension does not answer", e);
            return false;
        }
    }

    /**
     * Tells whether an administrator or the user turned off GNOME extensions.
     *
     * @return {@code true} if user extensions are disabled
     */
    public boolean areExtensionsDisabled() {
        return "true".equals(run("gsettings", "get", "org.gnome.shell", "disable-user-extensions").trim());
    }

    /**
     * Installs the extension for the current user and enables it.
     *
     * @return {@code true} if it runs right away, {@code false} if the user must
     *     log out and back in first
     * @throws WaylandRobotException if GNOME is older than 45 or the install fails
     */
    public boolean install() {
        int major = gnomeMajor(run("gnome-shell", "--version"));
        if (major < MINIMUM_GNOME) {
            throw new WaylandRobotException("The window extension needs GNOME " + MINIMUM_GNOME
                    + " or later, found " + major);
        }
        Path zip = null;
        try {
            zip = Files.createTempFile("oculix-window-control", ".zip");
            writeExtensionZip(zip, major);
            run("gnome-extensions", "install", "--force", zip.toString());
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot build the extension package", e);
        } finally {
            deleteQuietly(zip);
        }
        String current = run("gsettings", "get", "org.gnome.shell", "enabled-extensions");
        List<String> enabled = parseStrv(current);
        if (!enabled.contains(UUID)) {
            enabled.add(UUID);
            run("gsettings", "set", "org.gnome.shell", "enabled-extensions", formatStrv(enabled));
        }
        return isReady();
    }

    /**
     * Lists the normal windows of the session.
     *
     * @return the windows, in stacking order
     * @throws WaylandRobotException if the extension does not answer
     */
    public List<DesktopWaylandWindow> windows() {
        try {
            return control.List().stream()
                    .map(GnomeWindows::toWindow)
                    .collect(Collectors.toList());
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot list the windows", e);
        }
    }

    /**
     * Returns the window that has the keyboard focus.
     *
     * @return Mutter's window id, or 0 if no window has the focus
     * @throws WaylandRobotException if the extension does not answer
     */
    public long focusedId() {
        try {
            return control.FocusedId().longValue();
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot read the focused window", e);
        }
    }

    /**
     * Reads where the pointer is, whoever moved it.
     *
     * @return its position in mutter's logical coordinates, those of {@link #windows()}
     * @throws WaylandRobotException if the extension does not answer
     */
    public Point pointer() {
        try {
            GnomePointerStruct position = control.Pointer();
            return new Point(position.x, position.y);
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot read the pointer position", e);
        }
    }

    /**
     * Brings a window to the front and gives it the focus.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     * @throws WaylandRobotException if the extension does not answer
     */
    public boolean activate(long id) {
        try {
            return control.Activate(new UInt64(id));
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot activate window " + id, e);
        }
    }

    /**
     * Asks a window to close, as its close button would. The application may
     * refuse, for instance to save a document.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     * @throws WaylandRobotException if the extension does not answer
     */
    public boolean closeWindow(long id) {
        try {
            return control.Close(new UInt64(id));
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot close window " + id, e);
        }
    }

    /**
     * Minimizes a window.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     * @throws WaylandRobotException if the extension does not answer
     */
    public boolean minimize(long id) {
        try {
            return control.Minimize(new UInt64(id));
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot minimize window " + id, e);
        }
    }

    /**
     * Maximizes a window and gives it the focus.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     * @throws WaylandRobotException if the extension does not answer
     */
    public boolean maximize(long id) {
        try {
            return control.Maximize(new UInt64(id));
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot maximize window " + id, e);
        }
    }

    /**
     * Returns a minimized window to its previous state, or a maximized one to its
     * normal size, and gives it the focus.
     *
     * @param id Mutter's window id
     * @return {@code false} if no such window exists
     * @throws WaylandRobotException if the extension does not answer
     */
    public boolean restore(long id) {
        try {
            return control.Restore(new UInt64(id));
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot restore window " + id, e);
        }
    }

    /**
     * Reads the clipboard.
     *
     * @return its text, or an empty string
     * @throws WaylandRobotException if the extension does not answer
     */
    public String clipboard() {
        try {
            return control.GetClipboard();
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot read the clipboard", e);
        }
    }

    /**
     * Replaces the clipboard's content.
     *
     * @param text the new text
     * @throws WaylandRobotException if the extension does not answer
     */
    public void setClipboard(String text) {
        try {
            control.SetClipboard(text);
        } catch (DBusExecutionException e) {
            throw new WaylandRobotException("Cannot write the clipboard", e);
        }
    }

    @Override
    public void close() {
        try {
            conn.disconnect();
        } catch (Exception e) {
            LOG.warn("DBus disconnect raised", e);
        }
    }

    // --- internals -----------------------------------------------------

    private static DesktopWaylandWindow toWindow(GnomeWindowStruct w) {
        return new DesktopWaylandWindow(w.id.longValue(), w.title, w.wmClass, w.pid, w.focused,
                w.minimized, w.maximized, new Rectangle(w.x, w.y, w.width, w.height));
    }

    static int gnomeMajor(String versionOutput) {
        Matcher matcher = FIRST_NUMBER.matcher(versionOutput);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    /** Reads a gsettings string array, printed as {@code @as []} or {@code ['a', 'b']}. */
    static List<String> parseStrv(String value) {
        List<String> items = new ArrayList<>();
        Matcher matcher = QUOTED.matcher(value);
        while (matcher.find()) {
            items.add(matcher.group(1));
        }
        return items;
    }

    static String formatStrv(List<String> items) {
        return items.stream().map(item -> "'" + item + "'").collect(Collectors.joining(", ", "[", "]"));
    }

    static String metadataJson(int gnomeMajor) {
        return "{\n"
                + "  \"uuid\": \"" + UUID + "\",\n"
                + "  \"name\": \"OculiX Window Control\",\n"
                + "  \"description\": \"Lists windows and activates one by id over D-Bus.\",\n"
                + "  \"shell-version\": [\"" + gnomeMajor + "\"]\n"
                + "}\n";
    }

    private static void writeExtensionZip(Path zip, int gnomeMajor) throws IOException {
        try (InputStream script = GnomeWindows.class.getResourceAsStream(EXTENSION_RESOURCE);
                ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            if (script == null) {
                throw new IOException("Missing resource " + EXTENSION_RESOURCE);
            }
            out.putNextEntry(new ZipEntry("metadata.json"));
            out.write(metadataJson(gnomeMajor).getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("extension.js"));
            script.transferTo(out);
            out.closeEntry();
        }
    }

    private static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException e) {
                LOG.debug("Cannot delete {}", path, e);
            }
        }
    }

    private static String run(String... command) {
        Path captured = null;
        try {
            // The output goes to a file: reading it from a pipe waits for the command
            // to end, so a command that hangs would never reach the timeout below.
            captured = Files.createTempFile("oculix-command", ".out");
            Process process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(captured.toFile()).start();
            process.getOutputStream().close();
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new WaylandRobotException(command[0] + " did not finish in time");
            }
            String output = new String(Files.readAllBytes(captured), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) {
                throw new WaylandRobotException(String.join(" ", command) + " failed: " + output.trim());
            }
            return output;
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot run " + command[0], e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WaylandRobotException("Interrupted while running " + command[0], e);
        } finally {
            deleteQuietly(captured);
        }
    }
}
