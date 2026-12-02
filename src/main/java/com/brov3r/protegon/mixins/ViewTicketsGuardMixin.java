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
import zombie.network.packets.ViewTicketsPacket;

/**
 * Restricts the ticket author filter to the sending account or a staff role.
 *
 * <p>The hook runs at the head of {@code ViewTicketsPacket#processServer}. An empty
 * author asks vanilla for every stored ticket, while a non-empty author reads another
 * player's tickets, so both cases require either the matching account or ticket staff
 * capabilities.</p>
 */
@Mixin(ViewTicketsPacket.class)
public final class ViewTicketsGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(ViewTicketsGuardMixin.class);

    @Shadow
    String author;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private ViewTicketsGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels a ticket view for a foreign author or the unrestricted staff view.
     *
     * @param packetType native packet type
     * @param connection connection that sent the request
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void protegon$guardTicketViewAuthor(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = TicketGuardModule.shouldCancelViewTickets(author, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Ticket view policy failed for '{}'; allowing the packet",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
