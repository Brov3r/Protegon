package com.brov3r.protegon.handlers;

import com.avrix.api.events.SubscribeEvent;
import com.avrix.api.network.NetworkEvents;
import com.avrix.api.network.NetworkSide;
import com.avrix.api.network.PacketReceivedEvent;
import com.brov3r.protegon.Main;
import com.brov3r.protegon.utils.ConfigUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.core.network.ByteBufferReader;
import zombie.core.raknet.UdpConnection;

import java.util.List;

/**
 * Logs incoming server packets when packet logging is enabled.
 *
 * <p>The listener only observes traffic. {@link #shouldBlockIncomingPacket(short,
 * ByteBufferReader, UdpConnection)} is a permissive default for the server mixin and
 * always allows the packet.</p>
 */
public final class OnAddIncomingHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(OnAddIncomingHandler.class);

    /**
     * Logs a packet received by the server unless its type is in the ignore list.
     *
     * @param event packet event published by the Avrix network layer
     */
    @SubscribeEvent(custom = NetworkEvents.PACKET_RECEIVED)
    public void onPacketReceived(PacketReceivedEvent event) {
        if (event.side() != NetworkSide.SERVER) {
            return;
        }

        UdpConnection connection = event.connection();
        if (connection == null) {
            return;
        }

        if (!Main.getConfig().node("general", "isLogPacket").getBoolean(false)) {
            return;
        }

        String packetName = event.type().name();
        if (getIgnoredPacketTypes().contains(packetName)) {
            return;
        }

        LOGGER.info("Received packet '{}' from player '{}'", packetName, connection.getUserName());
    }

    /**
     * Returns the default packet decision for the server mixin.
     *
     * @param opcode     packet opcode
     * @param reader     packet payload reader
     * @param connection connection that sent the packet
     * @return always {@code false}; packet blocking is not handled here
     */
    public static boolean shouldBlockIncomingPacket(
            short opcode,
            ByteBufferReader reader,
            UdpConnection connection
    ) {
        return false;
    }

    private static List<String> getIgnoredPacketTypes() {
        return ConfigUtils.getStringList("general", "ignoredPacketTypes", "ignorePacketType");
    }
}
