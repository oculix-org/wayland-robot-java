package org.oculix.wayland.robot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.freedesktop.dbus.connections.impl.DBusConnection;
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder;
import org.freedesktop.dbus.exceptions.DBusException;
import org.freedesktop.dbus.exceptions.DBusExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs short KWin scripts over DBus and reads what they answer.
 *
 * <p>KWin scripting reaches what no Wayland protocol gives an ordinary program:
 * closing, minimizing and maximizing the window of another application. It is
 * the way the kwin-input helper reads the pointer position and lists windows;
 * this class does the same from Java for what the helper has no command for.
 *
 * <p>A script has no return value. Each one gets a {@code reply(value)} function
 * that calls back an object this class exports on its own DBus connection.
 */
final class KWinScripts implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(KWinScripts.class);

    private static final String KWIN_BUS = "org.kde.KWin";
    private static final String SCRIPTING_PATH = "/Scripting";
    private static final String REPLY_PATH = "/org/oculix/wayland/robot/KWinReply";
    private static final String REPLY_IFACE = "org.oculix.wayland.robot.KWinReply";
    private static final long REPLY_TIMEOUT_MS = 5000;

    private final DBusConnection conn;
    private final KWinScriptingInterface scripting;
    /** Answers as they arrive, on a DBus thread: the script's name, then its value. */
    private final BlockingQueue<String[]> replies = new LinkedBlockingQueue<>();
    private long runs;

    /**
     * Connects to the session bus and exports the object scripts answer to.
     *
     * @throws WaylandRobotException if the session bus is unavailable
     */
    KWinScripts() {
        DBusConnection connection = null;
        try {
            connection = DBusConnectionBuilder.forSessionBus().withShared(false).build();
            connection.exportObject(REPLY_PATH, new Receiver());
            scripting = connection.getRemoteObject(KWIN_BUS, SCRIPTING_PATH, KWinScriptingInterface.class);
        } catch (DBusException e) {
            disconnect(connection);
            throw new WaylandRobotException("Cannot reach KWin's script loader on the session bus", e);
        }
        conn = connection;
    }

    /**
     * Runs a script and waits for its answer.
     *
     * @param body JavaScript for KWin, which calls {@code reply(value)} once
     * @return the value, as a string
     * @throws WaylandRobotException if KWin refuses the script, or the script does
     *     not answer: an error in it, for instance
     */
    synchronized String run(String body) {
        String name = "wayland-robot-java-" + ProcessHandle.current().pid() + "-" + (++runs);
        String script = "function reply(value) { callDBus('" + conn.getUniqueName() + "', '" + REPLY_PATH
                + "', '" + REPLY_IFACE + "', 'Reply', '" + name + "', String(value)); }\n" + body + "\n";
        Path file = null;
        boolean loaded = false;
        try {
            file = Files.createTempFile(KdeRobot.runtimeDir(), "wayland-robot-kwin-", ".js");
            Files.write(file, script.getBytes(StandardCharsets.UTF_8));
            replies.clear();
            int number = scripting.loadScript(file.toString(), name);
            if (number < 0) {
                throw new WaylandRobotException("KWin did not load the script " + name);
            }
            loaded = true;
            conn.getRemoteObject(KWIN_BUS, SCRIPTING_PATH + "/Script" + number, KWinScriptInterface.class).run();
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(REPLY_TIMEOUT_MS);
            while (true) {
                String[] reply = replies.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (reply == null) {
                    throw new WaylandRobotException("KWin ran a script that did not answer within "
                            + REPLY_TIMEOUT_MS / 1000 + " s");
                }
                if (name.equals(reply[0])) {
                    return reply[1];
                }
            }
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot write the script for KWin", e);
        } catch (DBusException | DBusExecutionException e) {
            throw new WaylandRobotException("KWin's script loader failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WaylandRobotException("Interrupted while KWin ran a script", e);
        } finally {
            if (loaded) {
                try {
                    scripting.unloadScript(name);
                } catch (DBusExecutionException e) {
                    LOG.debug("KWin did not unload {}", name, e);
                }
            }
            VirtualKeyboard.deleteQuietly(file);
        }
    }

    @Override
    public void close() {
        disconnect(conn);
    }

    private static void disconnect(DBusConnection connection) {
        if (connection != null) {
            try {
                connection.disconnect();
            } catch (Exception e) {
                LOG.warn("DBus disconnect raised", e);
            }
        }
    }

    /** The exported object: what a script's {@code reply} function calls. */
    private final class Receiver implements KWinReplyInterface {

        @Override
        public void Reply(String script, String value) {
            replies.add(new String[] {script, value});
        }

        @Override
        public String getObjectPath() {
            return REPLY_PATH;
        }

        @Override
        public boolean isRemote() {
            return false;
        }
    }
}
