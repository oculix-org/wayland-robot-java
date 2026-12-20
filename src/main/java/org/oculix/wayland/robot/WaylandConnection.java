package org.oculix.wayland.robot;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.newsclub.net.unix.AFUNIXSocket;
import org.newsclub.net.unix.AFUNIXSocketAddress;

/**
 * A Wayland client written in Java, speaking the wire protocol directly on the
 * compositor's Unix socket, without {@code libwayland-client}.
 *
 * <p>The wire format is small: every message is an object id, a 16-bit size and
 * a 16-bit opcode, then 32-bit aligned arguments; file descriptors travel beside
 * the bytes, as socket ancillary data, which junixsocket handles. Writing it in
 * Java keeps native code out of the call path, so that a mistake becomes a
 * {@link WaylandRobotException} instead of a crash of the JVM.
 *
 * <p>Not thread-safe: one connection belongs to one thread.
 */
final class WaylandConnection implements AutoCloseable {

    /** The {@code wl_display} singleton. */
    static final int DISPLAY_ID = 1;

    // wl_display requests and events
    private static final int DISPLAY_SYNC = 0;
    private static final int DISPLAY_GET_REGISTRY = 1;
    private static final int DISPLAY_EVENT_ERROR = 0;
    private static final int DISPLAY_EVENT_DELETE_ID = 1;
    // wl_registry
    private static final int REGISTRY_BIND = 0;
    private static final int REGISTRY_EVENT_GLOBAL = 0;
    private static final int REGISTRY_EVENT_GLOBAL_REMOVE = 1;
    // wl_callback
    private static final int CALLBACK_EVENT_DONE = 0;

    private static final ByteOrder ORDER = ByteOrder.nativeOrder();

    /** Object ids from this value up are allocated by the compositor, not by the client. */
    private static final int SERVER_ID_START = 0xFF000000;

    /**
     * How long a read waits for the compositor. Every wait of this client is for an
     * answer the compositor gives at once; a compositor that stays silent this long
     * is not going to answer, and an exception is better than a caller blocked for ever.
     */
    private static final int READ_TIMEOUT_MS = 30_000;

    /** The size asked of junixsocket for the buffer that receives file descriptors. */
    private static final int ANCILLARY_BUFFER_BYTES = 1024;

    /** A global the compositor announces: a protocol it offers, by name and version. */
    static final class Global {
        final int name;
        final String iface;
        final int version;

        Global(int name, String iface, int version) {
            this.name = name;
            this.iface = iface;
            this.version = version;
        }
    }

    private final AFUNIXSocket socket;
    private final InputStream in;
    private final OutputStream out;
    /** The first global announced for each interface. */
    private final Map<String, Global> globals = new LinkedHashMap<>();
    /**
     * Every global, in announcement order. An interface can be announced several
     * times: {@code wl_output} is, once per screen.
     */
    private final List<Global> announced = new ArrayList<>();
    private final Map<Integer, Consumer<Message>> handlers = new HashMap<>();
    private final int registry;
    /** Ids the compositor has released with {@code wl_display.delete_id}, to be used again first. */
    private final ArrayDeque<Integer> freeIds = new ArrayDeque<>();
    /** File descriptors the compositor sent beside its events, in arrival order. */
    private final ArrayDeque<FileDescriptor> receivedFds = new ArrayDeque<>();
    private int nextId = 2;

    /**
     * Connects to the compositor of this session and reads the protocols it offers.
     *
     * @return the connection
     * @throws WaylandRobotException if there is no Wayland session or the
     *     compositor cannot be reached
     */
    static WaylandConnection open() {
        Path path = socketPath();
        try {
            AFUNIXSocket s = AFUNIXSocket.newInstance();
            s.connect(AFUNIXSocketAddress.of(path.toFile()));
            s.setSoTimeout(READ_TIMEOUT_MS);
            // Without this buffer the descriptors the compositor sends are dropped.
            s.setAncillaryReceiveBufferSize(ANCILLARY_BUFFER_BYTES);
            return new WaylandConnection(s, s.getInputStream(), s.getOutputStream());
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot connect to the Wayland compositor at " + path, e);
        }
    }

    /**
     * Where the compositor listens: {@code $WAYLAND_DISPLAY}, absolute or relative
     * to {@code $XDG_RUNTIME_DIR}; {@code wayland-0} when it is not set.
     *
     * @return the socket path
     * @throws WaylandRobotException if the runtime directory is unknown
     */
    static Path socketPath() {
        String display = System.getenv("WAYLAND_DISPLAY");
        if (display == null || display.isEmpty()) {
            display = "wayland-0";
        }
        if (display.startsWith("/")) {
            return Paths.get(display);
        }
        String runtime = System.getenv("XDG_RUNTIME_DIR");
        if (runtime == null || runtime.isEmpty()) {
            throw new WaylandRobotException("XDG_RUNTIME_DIR is not set: no Wayland session to connect to");
        }
        return Paths.get(runtime, display);
    }

    /**
     * Uses an established stream. {@code socket} may be null when no file
     * descriptor is ever sent, as in tests.
     */
    WaylandConnection(AFUNIXSocket socket, InputStream in, OutputStream out) {
        this.socket = socket;
        this.in = in;
        this.out = out;
        this.registry = newId();
        send(DISPLAY_ID, DISPLAY_GET_REGISTRY, new Args().uint(registry));
        roundtrip();
    }

    /**
     * Lists the protocols the compositor offers, in announcement order.
     *
     * @return interface name to global; for an interface announced several times,
     *     the first one
     */
    Map<String, Global> globals() {
        return Collections.unmodifiableMap(globals);
    }

    /**
     * Lists every global of one interface, in announcement order. Most interfaces
     * are announced once; {@code wl_output} is announced once per screen.
     *
     * @param iface the interface name
     * @return the globals; empty when the compositor does not offer the interface
     */
    List<Global> globals(String iface) {
        List<Global> found = new ArrayList<>();
        for (Global g : announced) {
            if (g.iface.equals(iface)) {
                found.add(g);
            }
        }
        return found;
    }

    /**
     * Binds a global, creating the client object that speaks its protocol. For an
     * interface announced several times, this binds the first one.
     *
     * @param iface the interface name, such as {@code wl_seat}
     * @param version the highest version this client understands
     * @return the new object id
     * @throws WaylandRobotException if the compositor does not offer the interface
     */
    int bind(String iface, int version) {
        Global g = globals.get(iface);
        if (g == null) {
            throw new WaylandRobotException("The compositor does not offer " + iface);
        }
        return bind(g, version);
    }

    /**
     * Binds one global among those of its interface.
     *
     * @param global a global from {@link #globals(String)}
     * @param version the highest version this client understands
     * @return the new object id
     */
    int bind(Global global, int version) {
        int id = newId();
        send(registry, REGISTRY_BIND, new Args().uint(global.name).string(global.iface)
                .uint(Math.min(version, global.version)).uint(id));
        return id;
    }

    /**
     * Allocates the id of a new client object: one the compositor has released, if
     * any, otherwise the next unused one.
     *
     * <p>Reusing released ids is what keeps the compositor's table of this client's
     * objects from growing with every capture and every roundtrip: it holds one slot
     * per id ever used, and only frees the content of a slot, never the slot.
     *
     * @return the id
     */
    int newId() {
        Integer released = freeIds.poll();
        return released != null ? released : nextId++;
    }

    /**
     * Routes the events of an object to a handler.
     *
     * @param objectId the object
     * @param handler called for each event, on the thread that reads
     */
    void on(int objectId, Consumer<Message> handler) {
        handlers.put(objectId, handler);
    }

    /**
     * Stops routing the events of an object. Needed for an object the compositor
     * created and this client destroyed: the compositor announces the release of
     * client ids only.
     *
     * @param objectId the object
     */
    void off(int objectId) {
        handlers.remove(objectId);
    }

    /**
     * Sends a request.
     *
     * @param objectId the target object
     * @param opcode the request's index in its interface
     * @param args the encoded arguments
     * @param fds file descriptors the request carries, in argument order
     */
    void send(int objectId, int opcode, Args args, FileDescriptor... fds) {
        byte[] body = args.bytes();
        int size = 8 + body.length;
        ByteBuffer b = ByteBuffer.allocate(size).order(ORDER);
        b.putInt(objectId);
        b.putInt((size << 16) | (opcode & 0xFFFF));
        b.put(body);
        try {
            if (fds.length > 0) {
                if (socket == null) {
                    throw new WaylandRobotException("This connection cannot send file descriptors");
                }
                socket.setOutboundFileDescriptors(fds);
            }
            out.write(b.array());
            out.flush();
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot write to the Wayland compositor", e);
        }
    }

    /**
     * Waits until the compositor has processed every request sent so far,
     * dispatching the events it sends meanwhile.
     *
     * @throws WaylandRobotException on a protocol error or a closed connection
     */
    void roundtrip() {
        int callback = newId();
        boolean[] done = {false};
        on(callback, m -> {
            if (m.opcode == CALLBACK_EVENT_DONE) {
                done[0] = true;
            }
        });
        send(DISPLAY_ID, DISPLAY_SYNC, new Args().uint(callback));
        while (!done[0]) {
            dispatch(read());
        }
        handlers.remove(callback);
    }

    /** Reads one event. */
    Message read() {
        try {
            byte[] header = readFully(8);
            ByteBuffer h = ByteBuffer.wrap(header).order(ORDER);
            int object = h.getInt();
            int word = h.getInt();
            int size = word >>> 16;
            int opcode = word & 0xFFFF;
            if (size < 8) {
                throw new WaylandRobotException("Malformed Wayland message of " + size + " bytes");
            }
            return new Message(object, opcode, ByteBuffer.wrap(readFully(size - 8)).order(ORDER));
        } catch (SocketTimeoutException e) {
            throw new WaylandRobotException("The Wayland compositor did not answer within "
                    + READ_TIMEOUT_MS / 1000 + " s", e);
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot read from the Wayland compositor", e);
        }
    }

    private byte[] readFully(int n) throws IOException {
        byte[] buf = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(buf, off, n - off);
            if (r < 0) {
                throw new EOFException("The Wayland compositor closed the connection");
            }
            off += r;
            if (socket != null) {
                Collections.addAll(receivedFds, socket.getReceivedFileDescriptors());
            }
        }
        return buf;
    }

    /**
     * Takes the file descriptor an event carries. Descriptors travel beside the
     * bytes and are handed out in the order they arrived, which is the order of
     * the events that carry them: the handler of such an event calls this once.
     *
     * <p>The caller owns the descriptor and closes it, through a stream.
     *
     * @return the descriptor
     * @throws WaylandRobotException if no descriptor has arrived
     */
    FileDescriptor takeFd() {
        FileDescriptor fd = receivedFds.poll();
        if (fd == null) {
            throw new WaylandRobotException("The compositor announced a file descriptor and sent none");
        }
        return fd;
    }

    /**
     * Lets a read wait without limit. For a thread whose work is to wait for
     * events that may never come, once the exchanges that are answered at once
     * are over. Closing the connection from another thread ends such a read.
     *
     * @throws WaylandRobotException if the socket refuses
     */
    void waitWithoutLimit() {
        if (socket != null) {
            try {
                socket.setSoTimeout(0);
            } catch (IOException e) {
                throw new WaylandRobotException("Cannot change the read timeout of the Wayland socket", e);
            }
        }
    }

    /** Hands an event to its object's handler; display and registry events are handled here. */
    void dispatch(Message m) {
        if (m.object == DISPLAY_ID) {
            if (m.opcode == DISPLAY_EVENT_ERROR) {
                int object = m.uint();
                int code = m.uint();
                String message = m.string();
                throw new WaylandRobotException("Wayland protocol error on object " + object
                        + ", code " + code + ": " + message);
            }
            if (m.opcode == DISPLAY_EVENT_DELETE_ID) {
                int id = m.uint();
                handlers.remove(id);
                if (Integer.compareUnsigned(id, SERVER_ID_START) < 0 && id != registry) {
                    freeIds.add(id);
                }
            }
            return;
        }
        if (m.object == registry) {
            if (m.opcode == REGISTRY_EVENT_GLOBAL) {
                int name = m.uint();
                String iface = m.string();
                int version = m.uint();
                Global global = new Global(name, iface, version);
                announced.add(global);
                globals.putIfAbsent(iface, global);
            } else if (m.opcode == REGISTRY_EVENT_GLOBAL_REMOVE) {
                int name = m.uint();
                announced.removeIf(g -> g.name == name);
                globals.values().removeIf(g -> g.name == name);
                // Another global of the same interface may remain: it becomes the first.
                for (Global g : announced) {
                    globals.putIfAbsent(g.iface, g);
                }
            }
            return;
        }
        Consumer<Message> handler = handlers.get(m.object);
        if (handler != null) {
            handler.accept(m);
        }
    }

    @Override
    public void close() {
        try {
            if (socket != null) {
                socket.close();
            } else {
                in.close();
                out.close();
            }
        } catch (IOException e) {
            // nothing left to release
        }
    }

    /** Encodes request arguments, 32-bit aligned. */
    static final class Args {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        Args uint(int v) {
            ByteBuffer b = ByteBuffer.allocate(4).order(ORDER).putInt(v);
            bytes.write(b.array(), 0, 4);
            return this;
        }

        /** A string: its length with the terminating zero, the bytes, the zero, padding to 4. */
        Args string(String s) {
            if (s == null) {
                return uint(0);
            }
            byte[] text = s.getBytes(StandardCharsets.UTF_8);
            uint(text.length + 1);
            bytes.write(text, 0, text.length);
            bytes.write(0);
            pad(text.length + 1);
            return this;
        }

        /** An array: its length, the bytes, padding to 4. */
        Args array(byte[] data) {
            uint(data.length);
            bytes.write(data, 0, data.length);
            pad(data.length);
            return this;
        }

        private void pad(int length) {
            for (int i = length; i % 4 != 0; i++) {
                bytes.write(0);
            }
        }

        byte[] bytes() {
            return bytes.toByteArray();
        }
    }

    /** A received event, read argument by argument in declaration order. */
    static final class Message {
        final int object;
        final int opcode;
        private final ByteBuffer body;

        Message(int object, int opcode, ByteBuffer body) {
            this.object = object;
            this.opcode = opcode;
            this.body = body;
        }

        int uint() {
            return body.getInt();
        }

        String string() {
            int length = body.getInt();
            if (length == 0) {
                return null;
            }
            byte[] text = new byte[length - 1];
            body.get(text);
            body.position(body.position() + 1 + (4 - length % 4) % 4);
            return new String(text, StandardCharsets.UTF_8);
        }

        byte[] array() {
            int length = body.getInt();
            byte[] data = new byte[length];
            body.get(data);
            body.position(body.position() + (4 - length % 4) % 4);
            return data;
        }
    }
}
