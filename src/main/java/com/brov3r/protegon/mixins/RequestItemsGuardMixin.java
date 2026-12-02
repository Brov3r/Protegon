package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.InventoryGuardModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;
import zombie.network.fields.ContainerID;
import zombie.network.fields.character.ConnectionPlayer;
import zombie.network.packets.RequestItemsForContainerPacket;

/**
 * Enforces the world container distance limit before loot generation is triggered.
 *
 * <p>The hook runs at the head of {@code RequestItemsForContainerPacket#processServer}.
 * Vanilla otherwise marks any parsed container as explored and fills it with loot, so a
 * distant request can generate loot anywhere on the map. The request author and
 * container are already parsed when this handler runs. The author is only trusted when
 * it belongs to the sending connection; a missing or foreign author is rejected for
 * world containers instead of allowing a distant loot request.</p>
 */
@Mixin(RequestItemsForContainerPacket.class)
public final class RequestItemsGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(RequestItemsGuardMixin.class);

    @Shadow
    @Final
    private ConnectionPlayer player;

    @Shadow
    ContainerID containerId;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private RequestItemsGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels a loot request for a container beyond its distance limit.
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
    private void protegon$guardContainerLootRequest(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = InventoryGuardModule.shouldCancelContainer(
                    containerId, player.getPlayer(), connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Inventory distance policy failed for loot request from '{}'; allowing the packet",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
