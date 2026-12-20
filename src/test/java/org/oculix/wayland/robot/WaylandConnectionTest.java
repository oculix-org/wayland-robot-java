package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The wire format, against a compositor played from bytes. */
class WaylandConnectionTest {

    private static final ByteOrder ORDER = ByteOrder.nativeOrder();

    /** An event as a compositor writes it. */
    private static byte[] event(int object, int opcode, WaylandConnection.Args args) {
        byte[] body = args.bytes();
        ByteBuffer b = ByteBuffer.allocate(8 + body.length).order(ORDER);
        b.putInt(object);
        b.putInt(((8 + body.length) << 16) | opcode);
        b.put(body);
        return b.array();
    }

    private static byte[] concat(List<byte[]> parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        parts.forEach(p -> out.write(p, 0, p.length));
        return out.toByteArray();
    }

    /** Registry is object 2 and the first sync callback object 3, as the client allocates them. */
    private static byte[] compositorAnnouncing(String... ifaces) {
        List<byte[]> parts = new java.util.ArrayList<>();
        for (int i = 0; i < ifaces.length; i++) {
            parts.add(event(2, 0, new WaylandConnection.Args().uint(10 + i).string(ifaces[i]).uint(i + 1)));
        }
        parts.add(event(3, 0, new WaylandConnection.Args().uint(42)));
        return concat(parts);
    }

    @Test
    void aStringIsLengthWithZeroThenBytesThenPadding() {
        byte[] bytes = new WaylandConnection.Args().string("wl_seat").bytes();
        assertEquals(12, bytes.length);                 // 4 + "wl_seat\0" (8)
        assertEquals(8, ByteBuffer.wrap(bytes).order(ORDER).getInt());
        assertEquals('w', bytes[4]);
        assertEquals(0, bytes[11]);
        assertEquals(12, new WaylandConnection.Args().string("abc").bytes().length + 4);
    }

    @Test
    void anArrayIsPaddedToFourBytes() {
        byte[] bytes = new WaylandConnection.Args().array(new byte[] {1, 2, 3, 4, 5}).bytes();
        assertEquals(12, bytes.length);                 // 4 + 5 + 3 padding
    }

    @Test
    void connectingAsksForTheRegistryThenSyncs() {
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        new WaylandConnection(null, new ByteArrayInputStream(compositorAnnouncing("wl_seat")), sent);
        ByteBuffer b = ByteBuffer.wrap(sent.toByteArray()).order(ORDER);
        // wl_display.get_registry(new_id 2)
        assertEquals(WaylandConnection.DISPLAY_ID, b.getInt());
        assertEquals((12 << 16) | 1, b.getInt());
        assertEquals(2, b.getInt());
        // wl_display.sync(new_id 3)
        assertEquals(WaylandConnection.DISPLAY_ID, b.getInt());
        assertEquals((12 << 16), b.getInt());
        assertEquals(3, b.getInt());
    }

    @Test
    void theAnnouncedProtocolsAreListedWithTheirVersion() {
        WaylandConnection c = new WaylandConnection(null, new ByteArrayInputStream(
                compositorAnnouncing("wl_seat", "ext_image_copy_capture_manager_v1", "zcosmic_toplevel_info_v1")),
                new ByteArrayOutputStream());
        assertArrayEquals(new Object[] {"wl_seat", "ext_image_copy_capture_manager_v1", "zcosmic_toplevel_info_v1"},
                c.globals().keySet().toArray());
        assertEquals(3, c.globals().get("zcosmic_toplevel_info_v1").version);
    }

    @Test
    void bindSendsNameInterfaceVersionAndNewId() {
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        WaylandConnection c = new WaylandConnection(null, new ByteArrayInputStream(compositorAnnouncing("wl_seat")), sent);
        sent.reset();
        int id = c.bind("wl_seat", 9);
        assertEquals(4, id);
        ByteBuffer b = ByteBuffer.wrap(sent.toByteArray()).order(ORDER);
        assertEquals(2, b.getInt());                    // the registry
        assertEquals(((8 + 4 + 12 + 4 + 4) << 16), b.getInt());
        assertEquals(10, b.getInt());                   // global name
        assertEquals(8, b.getInt());                    // "wl_seat" + zero
        b.position(b.position() + 8);
        assertEquals(1, b.getInt());                    // version capped to the announced one
        assertEquals(4, b.getInt());
    }

    @Test
    void anInterfaceAnnouncedTwiceKeepsBothGlobalsAndEitherCanBeBound() {
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        WaylandConnection c = new WaylandConnection(null, new ByteArrayInputStream(
                compositorAnnouncing("wl_output", "wl_seat", "wl_output")), sent);
        List<WaylandConnection.Global> screens = c.globals("wl_output");
        assertEquals(2, screens.size());
        assertEquals(10, screens.get(0).name);
        assertEquals(12, screens.get(1).name);
        assertEquals(10, c.globals().get("wl_output").name);   // by name alone: the first one
        assertTrue(c.globals("zwlr_virtual_pointer_manager_v1").isEmpty());

        sent.reset();
        int id = c.bind(screens.get(1), 2);
        assertEquals(4, id);
        ByteBuffer b = ByteBuffer.wrap(sent.toByteArray()).order(ORDER);
        assertEquals(2, b.getInt());                    // the registry
        b.getInt();                                     // size and opcode
        assertEquals(12, b.getInt());                   // the second screen's global name
    }

    @Test
    void bindingAnAbsentProtocolSaysWhichOne() {
        WaylandConnection c = new WaylandConnection(null, new ByteArrayInputStream(compositorAnnouncing("wl_seat")),
                new ByteArrayOutputStream());
        WaylandRobotException e = assertThrows(WaylandRobotException.class, () -> c.bind("zwlr_virtual_pointer_manager_v1", 1));
        assertTrue(e.getMessage().contains("zwlr_virtual_pointer_manager_v1"), e.getMessage());
    }

    @Test
    void aProtocolErrorBecomesAnException() {
        byte[] error = event(WaylandConnection.DISPLAY_ID, 0,
                new WaylandConnection.Args().uint(7).uint(1).string("invalid argument"));
        WaylandRobotException e = assertThrows(WaylandRobotException.class,
                () -> new WaylandConnection(null, new ByteArrayInputStream(error), new ByteArrayOutputStream()));
        assertTrue(e.getMessage().contains("object 7") && e.getMessage().contains("invalid argument"), e.getMessage());
    }

    /** wl_display.delete_id, as the compositor sends it once it has dropped an object. */
    private static byte[] deleteId(int id) {
        return event(WaylandConnection.DISPLAY_ID, 1, new WaylandConnection.Args().uint(id));
    }

    @Test
    void anIdTheCompositorReleasedIsUsedAgainFirst() {
        byte[] stream = concat(List.of(compositorAnnouncing("wl_seat"), deleteId(3)));
        WaylandConnection c = new WaylandConnection(null, new ByteArrayInputStream(stream), new ByteArrayOutputStream());
        c.dispatch(c.read());
        assertEquals(3, c.newId());                     // the sync callback, released
        assertEquals(4, c.newId());                     // then the next unused one
    }

    @Test
    void anIdOfTheCompositorIsNeverTakenByTheClient() {
        byte[] stream = concat(List.of(compositorAnnouncing("wl_seat"), deleteId(0xFF000001)));
        WaylandConnection c = new WaylandConnection(null, new ByteArrayInputStream(stream), new ByteArrayOutputStream());
        c.dispatch(c.read());
        assertEquals(4, c.newId());
    }

    @Test
    void aClosedConnectionBecomesAnException() {
        assertThrows(WaylandRobotException.class,
                () -> new WaylandConnection(null, new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream()));
    }
}
