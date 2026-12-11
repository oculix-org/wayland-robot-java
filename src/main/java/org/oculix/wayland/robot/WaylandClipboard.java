package org.oculix.wayland.robot;

import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import com.sun.jna.LastErrorException;
import com.sun.jna.Library;
import com.sun.jna.Native;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The clipboard of a Wayland session, read and written through
 * {@code ext_data_control_v1}: the protocol made for programs that have no
 * window. With the core protocol, only the client that has the keyboard focus
 * may read the selection or set it, and a program without a window never has it.
 *
 * <p>Wayland keeps no copy of a selection: the program that set it hands the
 * data over each time another program pastes. Setting a text therefore starts a
 * thread, with a connection of its own, that answers those requests until
 * another program copies something or this object is closed. Reading opens a
 * short connection, asks the current owner for its text, and closes.
 *
 * <p>KWin and COSMIC both announce the protocol.
 */
final class WaylandClipboard implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(WaylandClipboard.class);

    /** The global this class needs from the compositor. */
    static final String MANAGER = "ext_data_control_manager_v1";

    // ext_data_control_manager_v1
    private static final int MANAGER_CREATE_DATA_SOURCE = 0;
    private static final int MANAGER_GET_DATA_DEVICE = 1;
    // ext_data_control_device_v1
    private static final int DEVICE_SET_SELECTION = 0;
    private static final int DEVICE_EVENT_DATA_OFFER = 0;
    private static final int DEVICE_EVENT_SELECTION = 1;
    // ext_data_control_source_v1
    private static final int SOURCE_OFFER = 0;
    private static final int SOURCE_EVENT_SEND = 0;
    private static final int SOURCE_EVENT_CANCELLED = 1;
    // ext_data_control_offer_v1
    private static final int OFFER_RECEIVE = 0;
    private static final int OFFER_EVENT_OFFER = 0;

    /** The names a text goes by, the most precise first. */
    private static final String[] TEXT_TYPES = {"text/plain;charset=utf-8", "UTF8_STRING", "text/plain"};

    /** How long the owner of the clipboard has to hand its text over. */
    private static final long TEXT_TIMEOUT_MS = 5000;

    /** {@code rw-------}: the pipe carries what the user copied. */
    private static final int PIPE_MODE = 0600;

    /** The one call Java has no equivalent for: creating a named pipe. */
    interface LibC extends Library {
        int mkfifo(String path, int mode) throws LastErrorException;
    }

    private static final class C {
        static final LibC LIB = Native.load("c", LibC.class);
    }

    /** The thread that answers for the text this object last set; null when there is none. */
    private Owner owner;

    /**
     * Reads the text of the clipboard.
     *
     * @return the text, or an empty string when the clipboard is empty or holds
     *     something else than text
     * @throws WaylandRobotException if the compositor does not offer the protocol,
     *     or the owner of the clipboard does not hand its text over
     */
    synchronized String text() {
        try (WaylandConnection wayland = WaylandConnection.open()) {
            requireProtocol(wayland);
            Map<Integer, List<String>> offers = new HashMap<>();
            int[] selection = {0};
            int seat = wayland.bind("wl_seat", 1);
            int manager = wayland.bind(MANAGER, 1);
            int device = wayland.newId();
            // The device announces the current selection as soon as it exists: an
            // offer, the types that offer has, then which offer is the selection.
            wayland.on(device, m -> {
                if (m.opcode == DEVICE_EVENT_DATA_OFFER) {
                    int offer = m.uint();
                    List<String> types = new ArrayList<>();
                    offers.put(offer, types);
                    wayland.on(offer, o -> {
                        if (o.opcode == OFFER_EVENT_OFFER) {
                            types.add(o.string());
                        }
                    });
                } else if (m.opcode == DEVICE_EVENT_SELECTION) {
                    selection[0] = m.uint();
                }
            });
            wayland.send(manager, MANAGER_GET_DATA_DEVICE, new WaylandConnection.Args().uint(device).uint(seat));
            wayland.roundtrip();
            List<String> types = offers.get(selection[0]);
            if (selection[0] == 0 || types == null) {
                return "";
            }
            for (String type : TEXT_TYPES) {
                if (types.contains(type)) {
                    return receive(wayland, selection[0], type);
                }
            }
            return "";
        }
    }

    /**
     * Puts a text in the clipboard and keeps answering for it.
     *
     * @param text the new text; null is taken as empty
     * @throws WaylandRobotException if the compositor does not offer the protocol
     *     or refuses the selection
     */
    synchronized void setText(String text) {
        Owner next = new Owner((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
        next.start();
        next.awaitSelection();
        // The compositor has told the previous owner that it is replaced and it
        // ends by itself; closing its connection costs nothing and leaves no doubt.
        if (owner != null) {
            owner.end();
        }
        owner = next;
    }

    /** Stops answering for the text last set: the clipboard loses it, unless a clipboard manager kept a copy. */
    @Override
    public synchronized void close() {
        if (owner != null) {
            owner.end();
            owner = null;
        }
    }

    private static void requireProtocol(WaylandConnection wayland) {
        if (!wayland.globals().containsKey(MANAGER)) {
            throw new WaylandRobotException("The compositor does not offer " + MANAGER
                    + ": the clipboard cannot be reached without a window");
        }
    }

    /**
     * Asks the owner of an offer for its data and reads it to its end.
     *
     * <p>The data comes through a pipe whose writing end travels to the owner. A
     * named pipe, because Java gives the descriptor of a file it opened and of
     * nothing else.
     */
    private static String receive(WaylandConnection wayland, int offer, String type) {
        Path pipe = VirtualKeyboard.runtimeDir().resolve("wayland-robot-clipboard-" + System.nanoTime() + ".pipe");
        try {
            C.LIB.mkfifo(pipe.toString(), PIPE_MODE);
        } catch (LastErrorException e) {
            throw new WaylandRobotException("Cannot create the pipe " + pipe + " to receive the clipboard", e);
        }
        // Opened for reading and writing first: opening one end alone waits for the other.
        try (RandomAccessFile bothEnds = new RandomAccessFile(pipe.toFile(), "rw");
                FileChannel in = FileChannel.open(pipe, StandardOpenOption.READ)) {
            try (FileOutputStream out = new FileOutputStream(pipe.toFile())) {
                wayland.send(offer, OFFER_RECEIVE, new WaylandConnection.Args().string(type), out.getFD());
                wayland.roundtrip();
            }
            // Our last writing end: the data ends when the owner closes its own.
            bothEnds.close();
            return new String(drain(in), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot receive the clipboard text", e);
        } finally {
            VirtualKeyboard.deleteQuietly(pipe);
        }
    }

    /**
     * Reads a pipe to its end, on a thread of its own: an owner that never closes
     * its end must not block the caller. Closing the channel ends a blocked read.
     */
    private static byte[] drain(FileChannel in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        IOException[] failure = {null};
        Thread reader = new Thread(() -> {
            ByteBuffer chunk = ByteBuffer.allocate(8192);
            try {
                while (in.read(chunk) >= 0) {
                    bytes.write(chunk.array(), 0, chunk.position());
                    chunk.clear();
                }
            } catch (IOException e) {
                failure[0] = e;
            }
        }, "wayland-clipboard-read");
        reader.setDaemon(true);
        reader.start();
        try {
            reader.join(TEXT_TIMEOUT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            in.close();
            throw new WaylandRobotException("Interrupted while receiving the clipboard text", e);
        }
        if (reader.isAlive()) {
            in.close();
            throw new WaylandRobotException("The owner of the clipboard did not hand its text over within "
                    + TEXT_TIMEOUT_MS / 1000 + " s");
        }
        if (failure[0] != null) {
            throw failure[0];
        }
        return bytes.toByteArray();
    }

    /**
     * Owns the selection for one text: sets it, then hands the text to each
     * program that pastes, until the compositor says another program took the
     * selection or {@link #end()} closes the connection.
     *
     * <p>The connection belongs to this thread alone, as {@link WaylandConnection}
     * requires; the only call from outside is the one that closes it.
     */
    private static final class Owner extends Thread {

        private final byte[] text;
        private final CountDownLatch selectionSet = new CountDownLatch(1);
        private volatile WaylandConnection wayland;
        private volatile RuntimeException failure;
        private volatile boolean ended;

        Owner(byte[] text) {
            super("wayland-clipboard-owner");
            setDaemon(true);
            this.text = text;
        }

        @Override
        public void run() {
            try (WaylandConnection connection = WaylandConnection.open()) {
                wayland = connection;
                requireProtocol(connection);
                boolean[] replaced = {false};
                int seat = connection.bind("wl_seat", 1);
                int manager = connection.bind(MANAGER, 1);
                int device = connection.newId();
                connection.send(manager, MANAGER_GET_DATA_DEVICE,
                        new WaylandConnection.Args().uint(device).uint(seat));
                int source = connection.newId();
                connection.send(manager, MANAGER_CREATE_DATA_SOURCE, new WaylandConnection.Args().uint(source));
                connection.on(source, m -> {
                    if (m.opcode == SOURCE_EVENT_SEND) {
                        // Whatever type is asked for: every type offered is the same UTF-8 text.
                        handOver(connection.takeFd());
                    } else if (m.opcode == SOURCE_EVENT_CANCELLED) {
                        replaced[0] = true;
                    }
                });
                for (String type : TEXT_TYPES) {
                    connection.send(source, SOURCE_OFFER, new WaylandConnection.Args().string(type));
                }
                connection.send(device, DEVICE_SET_SELECTION, new WaylandConnection.Args().uint(source));
                connection.roundtrip();
                selectionSet.countDown();
                connection.waitWithoutLimit();
                while (!replaced[0]) {
                    connection.dispatch(connection.read());
                }
            } catch (RuntimeException e) {
                if (selectionSet.getCount() > 0) {
                    failure = e;
                } else if (!ended) {
                    LOG.debug("The clipboard owner stopped answering", e);
                }
            } finally {
                selectionSet.countDown();
            }
        }

        /** Waits until the compositor has taken the selection, or says why it did not. */
        void awaitSelection() {
            try {
                selectionSet.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                end();
                throw new WaylandRobotException("Interrupted while setting the clipboard", e);
            }
            if (failure != null) {
                throw failure;
            }
        }

        /** Closes the connection, which ends the read this thread waits in. */
        void end() {
            ended = true;
            WaylandConnection connection = wayland;
            if (connection != null) {
                connection.close();
            }
        }

        /**
         * Writes the text to a program that pastes, on a thread of its own: a
         * program that asks and never reads must not keep the next one waiting.
         */
        private void handOver(FileDescriptor target) {
            Thread writer = new Thread(() -> {
                try (FileOutputStream out = new FileOutputStream(target)) {
                    out.write(text);
                } catch (IOException e) {
                    LOG.debug("A program asked for the clipboard text and did not take it", e);
                }
            }, "wayland-clipboard-send");
            writer.setDaemon(true);
            writer.start();
        }
    }
}
