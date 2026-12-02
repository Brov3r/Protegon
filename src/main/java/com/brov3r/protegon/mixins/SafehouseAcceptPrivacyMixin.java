package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.SafehousePrivacyModule;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.safehouse.SafehouseAcceptPacket;

/**
 * Filters the safehouse sync and acceptance broadcasts triggered by an accepted invite.
 *
 * <p>The acceptance packet contains the safehouse identifier and owner name, so it is sent
 * only to clients that may see the safehouse instead of every connection.</p>
 */
@Mixin(SafehouseAcceptPacket.class)
public final class SafehouseAcceptPrivacyMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private SafehouseAcceptPrivacyMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Replaces the safehouse sync broadcast with per-connection delivery.
     *
     * @param packetType native packet type
     * @param values     vanilla packet arguments
     * @param original   original broadcast operation
     */
    @WrapOperation(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/network/packets/INetworkPacket;sendToAll("
                            + "Lzombie/network/PacketTypes$PacketType;[Ljava/lang/Object;)V"
            )
    )
    private static void protegon$filterSync(
            PacketTypes.PacketType packetType,
            Object[] values,
            Operation<Void> original
    ) {
        if (!SafehousePrivacyModule.dispatchBroadcast(packetType, values)) {
            original.call(packetType, values);
        }
    }

    /**
     * Replaces the acceptance broadcast with per-connection delivery.
     *
     * @param packet     acceptance packet instance
     * @param packetType native packet type
     * @param excluded   excluded connection, normally {@code null}
     * @param original   original broadcast operation
     */
    @WrapOperation(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/network/packets/safehouse/SafehouseAcceptPacket;sendToClients("
                            + "Lzombie/network/PacketTypes$PacketType;"
                            + "Lzombie/core/raknet/UdpConnection;)V"
            )
    )
    private static void protegon$filterAccept(
            SafehouseAcceptPacket packet,
            PacketTypes.PacketType packetType,
            UdpConnection excluded,
            Operation<Void> original
    ) {
        if (!SafehousePrivacyModule.dispatchAcceptPacket(
                packet, packetType, packet.getSafehouse())) {
            original.call(packet, packetType, excluded);
        }
    }
}
