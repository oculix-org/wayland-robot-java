package org.oculix.wayland.robot;

import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.exceptions.DBusException;
import org.freedesktop.dbus.interfaces.DBusInterface;
import org.freedesktop.dbus.messages.DBusSignal;
import org.freedesktop.dbus.types.UInt32;

/** DBus binding for {@code org.gnome.Mutter.ScreenCast.Stream}. */
@DBusInterfaceName("org.gnome.Mutter.ScreenCast.Stream")
public interface MutterScreenCastStreamInterface extends DBusInterface {

    /** Emitted on the stream's path once its PipeWire node exists, after {@code Start}. */
    class PipeWireStreamAdded extends DBusSignal {
        private final UInt32 nodeId;

        /**
         * Builds the signal from its DBus message.
         *
         * @param objectPath the path of the stream
         * @param nodeId the PipeWire node id of the stream
         * @throws DBusException if the signal cannot be built
         */
        public PipeWireStreamAdded(String objectPath, UInt32 nodeId) throws DBusException {
            super(objectPath, nodeId);
            this.nodeId = nodeId;
        }

        /**
         * Returns the node of the stream.
         *
         * @return the PipeWire node id
         */
        public UInt32 getNodeId() {
            return nodeId;
        }
    }
}
