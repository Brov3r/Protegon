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
import zombie.network.packets.SyncItemFieldsPacket;

/**
 * Enforces the world container distance limit for synchronised item fields.
 *
 * <p>The hook runs at the head of {@code SyncItemFieldsPacket#processServer}. Both the
 * author and the container are parsed by the packet framework before this handler. The
 * packet author is only trusted when it belongs to the sending connection; a missing or
 * foreign author is rejected for world containers instead of bypassing the check.</p>
 */
@Mixin(SyncItemFieldsPacket.class)
public final class SyncItemFieldsGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(SyncItemFieldsGuardMixin.class);

    @Shadow
    @Final
    private ConnectionPlayer player;

    @Shadow
    @Final
    private ContainerID containerId;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private SyncItemFieldsGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels a field update for a container beyond its distance limit.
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
    private void protegon$guardSyncItemFieldsDistance(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = InventoryGuardModule.shouldCancelContainer(
                    containerId, player.getPlayer(), connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Inventory distance policy failed for item fields from '{}'; allowing the packet",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
