package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.TicketGuardModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.AddTicketPacket;

/**
 * Binds the author of an added ticket to the sending account.
 *
 * <p>The hook runs at the head of {@code AddTicketPacket#processServer}. Vanilla stores
 * the author exactly as parsed from the packet, so without this check a player could
 * create a ticket in another player's name. A packet with a ticket identifier other
 * than {@code -1} inserts a reply into an existing ticket and must also require ticket
 * answering rights.</p>
 */
@Mixin(AddTicketPacket.class)
public final class AddTicketGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(AddTicketGuardMixin.class);

    @Shadow
    String author;

    @Shadow
    int ticketId;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private AddTicketGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels a ticket whose author does not belong to the sending account or whose
     * reply was sent without ticket answering rights.
     *
     * @param packetType native packet type
     * @param connection connection that sent the ticket
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void protegon$guardTicketAuthor(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = TicketGuardModule.shouldCancelAddTicket(author, ticketId, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Ticket author policy failed for '{}'; allowing the packet",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
