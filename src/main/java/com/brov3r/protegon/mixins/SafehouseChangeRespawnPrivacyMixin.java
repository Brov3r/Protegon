package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.SafehousePrivacyModule;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import zombie.network.PacketTypes;
import zombie.network.packets.INetworkPacket;
import zombie.network.packets.safehouse.SafehouseChangeRespawnPacket;

/**
 * Filters the safehouse sync broadcast triggered by a respawn-point change.
 */
@Mixin(SafehouseChangeRespawnPacket.class)
public final class SafehouseChangeRespawnPrivacyMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private SafehouseChangeRespawnPrivacyMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Replaces the vanilla broadcast with per-connection delivery.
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
}
