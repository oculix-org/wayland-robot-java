package org.oculix.wayland.robot;

import java.awt.Rectangle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Windows on COSMIC, without a consent dialog and without an extension.
 *
 * <p>The standard {@code ext_foreign_toplevel_list_v1} announces each window with
 * its title and application id; {@code zcosmic_toplevel_info_v1} adds, per window,
 * its state and geometry; {@code zcosmic_toplevel_manager_v1} activates, closes,
 * minimizes and maximizes it.
 */
final class CosmicToplevels {

    // ext_foreign_toplevel_list_v1 / ext_foreign_toplevel_handle_v1
    private static final int LIST_EVENT_TOPLEVEL = 0;
    private static final int FOREIGN_CLOSED = 0;
    private static final int FOREIGN_TITLE = 2;
    private static final int FOREIGN_APP_ID = 3;
    // zcosmic_toplevel_info_v1 / zcosmic_toplevel_handle_v1
    private static final int INFO_GET_COSMIC_TOPLEVEL = 1;
    private static final int COSMIC_CLOSED = 0;
    private static final int COSMIC_STATE = 8;
    private static final int COSMIC_GEOMETRY = 9;
    private static final int STATE_MAXIMIZED = 0;
    private static final int STATE_MINIMIZED = 1;
    private static final int STATE_ACTIVATED = 2;
    // zcosmic_toplevel_manager_v1
    private static final int MANAGER_CLOSE = 1;
    private static final int MANAGER_ACTIVATE = 2;
    private static final int MANAGER_SET_MAXIMIZED = 3;
    private static final int MANAGER_UNSET_MAXIMIZED = 4;
    private static final int MANAGER_SET_MINIMIZED = 5;
    private static final int MANAGER_UNSET_MINIMIZED = 6;

    private static final class Toplevel {
        final int foreign;
        final int cosmic;
        String title = "";
        String appId = "";
        boolean maximized;
        boolean minimized;
        boolean activated;
        boolean closed;
        final Rectangle bounds = new Rectangle();

        Toplevel(int foreign, int cosmic) {
            this.foreign = foreign;
            this.cosmic = cosmic;
        }
    }

    private final WaylandConnection wayland;
    private final int seat;
    private final int info;
    private final int manager;
    private final Map<Integer, Toplevel> byCosmic = new LinkedHashMap<>();

    CosmicToplevels(WaylandConnection wayland, int seat) {
        this.wayland = wayland;
        this.seat = seat;
        int list = wayland.bind("ext_foreign_toplevel_list_v1", 1);
        this.info = wayland.bind("zcosmic_toplevel_info_v1", 3);
        this.manager = wayland.bind("zcosmic_toplevel_manager_v1", 4);
        wayland.on(list, m -> {
            if (m.opcode == LIST_EVENT_TOPLEVEL) {
                int foreign = m.uint();
                int cosmic = wayland.newId();
                Toplevel t = new Toplevel(foreign, cosmic);
                byCosmic.put(cosmic, t);
                wayland.on(foreign, ev -> foreignEvent(t, ev));
                wayland.on(cosmic, ev -> cosmicEvent(t, ev));
                wayland.send(info, INFO_GET_COSMIC_TOPLEVEL, new WaylandConnection.Args().uint(cosmic).uint(foreign));
            }
        });
        // The first roundtrip brings the windows, the second their COSMIC details.
        wayland.roundtrip();
        wayland.roundtrip();
    }

    private static void foreignEvent(Toplevel t, WaylandConnection.Message m) {
        switch (m.opcode) {
            case FOREIGN_CLOSED:
                t.closed = true;
                break;
            case FOREIGN_TITLE:
                t.title = nonNull(m.string());
                break;
            case FOREIGN_APP_ID:
                t.appId = nonNull(m.string());
                break;
            default:
                break;
        }
    }

    private static void cosmicEvent(Toplevel t, WaylandConnection.Message m) {
        switch (m.opcode) {
            case COSMIC_CLOSED:
                t.closed = true;
                break;
            case COSMIC_STATE: {
                ByteBuffer states = ByteBuffer.wrap(m.array()).order(ByteOrder.nativeOrder());
                t.maximized = false;
                t.minimized = false;
                t.activated = false;
                while (states.remaining() >= 4) {
                    int s = states.getInt();
                    t.maximized |= s == STATE_MAXIMIZED;
                    t.minimized |= s == STATE_MINIMIZED;
                    t.activated |= s == STATE_ACTIVATED;
                }
                break;
            }
            case COSMIC_GEOMETRY:
                m.uint();   // output
                t.bounds.setBounds(m.uint(), m.uint(), m.uint(), m.uint());
                break;
            default:
                break;
        }
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    /**
     * Lists the open windows, up to date.
     *
     * @return the windows, in the order the compositor announced them
     */
    List<DesktopWaylandWindow> windows() {
        wayland.roundtrip();
        List<DesktopWaylandWindow> list = new ArrayList<>();
        for (Toplevel t : byCosmic.values()) {
            if (!t.closed) {
                list.add(new DesktopWaylandWindow(t.cosmic, t.title, t.appId, -1, t.activated,
                        t.minimized, t.maximized, new Rectangle(t.bounds)));
            }
        }
        return list;
    }

    /**
     * The {@code ext_foreign_toplevel_handle_v1} of a window, for window capture.
     *
     * @param id the window id from {@link #windows()}
     * @return the handle, or 0 if no such window is open
     */
    int foreignHandle(long id) {
        Toplevel t = find(id);
        return t == null ? 0 : t.foreign;
    }

    boolean activate(long id) {
        return request(id, MANAGER_ACTIVATE, true);
    }

    boolean close(long id) {
        return request(id, MANAGER_CLOSE, false);
    }

    boolean minimize(long id) {
        return request(id, MANAGER_SET_MINIMIZED, false);
    }

    boolean maximize(long id) {
        return request(id, MANAGER_SET_MAXIMIZED, false);
    }

    boolean restore(long id) {
        Toplevel t = find(id);
        if (t == null) {
            return false;
        }
        if (t.minimized) {
            request(id, MANAGER_UNSET_MINIMIZED, false);
        }
        if (t.maximized) {
            request(id, MANAGER_UNSET_MAXIMIZED, false);
        }
        return activate(id);
    }

    private boolean request(long id, int opcode, boolean withSeat) {
        Toplevel t = find(id);
        if (t == null) {
            return false;
        }
        WaylandConnection.Args args = new WaylandConnection.Args().uint(t.cosmic);
        if (withSeat) {
            args.uint(seat);
        }
        wayland.send(manager, opcode, args);
        wayland.roundtrip();
        return true;
    }

    private Toplevel find(long id) {
        Toplevel t = byCosmic.get((int) id);
        return t == null || t.closed ? null : t;
    }
}
