package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.InventoryGuardModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;
import zombie.network.fields.ContainerID;
import zombie.network.packets.ItemStatsPacket;

/**
 * Enforces the world container distance limit for item stat updates.
 *
 * <p>The hook runs at the head of {@code ItemStatsPacket#processServer}. The packet
 * framework parses the container identifier before calling the server handler, so the
 * parsed container and its coordinates are available. This packet does not carry a
 * player field, so every player slot of the connection is considered.</p>
 */
@Mixin(ItemStatsPacket.class)
public final class ItemStatsGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(ItemStatsGuardMixin.class);

    @Shadow
    ContainerID containerId;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private ItemStatsGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels a stat update for a container beyond its distance limit.
     *
     * @param packetType native packet type
     * @param connection connection that sent the update
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void protegon$guardItemStatsDistance(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = InventoryGuardModule.shouldCancelContainer(containerId, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Inventory distance policy failed for item stats from '{}'; allowing the packet",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
