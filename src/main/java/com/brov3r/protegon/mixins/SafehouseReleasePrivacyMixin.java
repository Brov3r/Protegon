package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.SafehousePrivacyModule;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.safehouse.SafehouseReleasePacket;

/**
 * Limits a client-requested safehouse release to connections that received the safehouse.
 */
@Mixin(SafehouseReleasePacket.class)
public final class SafehouseReleasePrivacyMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private SafehouseReleasePrivacyMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Replaces the vanilla release broadcast with delivery to the known set.
     *
     * @param packet     release packet instance
     * @param packetType native packet type
     * @param excluded   excluded connection, normally {@code null}
     * @param original   original broadcast operation
     */
    @WrapOperation(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/network/packets/safehouse/SafehouseReleasePacket;sendToClients("
                            + "Lzombie/network/PacketTypes$PacketType;"
                            + "Lzombie/core/raknet/UdpConnection;)V"
            )
    )
    private static void protegon$filterRelease(
            SafehouseReleasePacket packet,
            PacketTypes.PacketType packetType,
            UdpConnection excluded,
            Operation<Void> original
    ) {
        if (!SafehousePrivacyModule.dispatchReleasePacket(
                packet, packetType, packet.getSafehouse())) {
            original.call(packet, packetType, excluded);
        }
    }
}
