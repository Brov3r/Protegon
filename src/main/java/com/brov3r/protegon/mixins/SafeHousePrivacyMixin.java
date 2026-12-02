package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.SafehousePrivacyModule;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import zombie.iso.areas.SafeHouse;
import zombie.network.PacketTypes;
import zombie.network.packets.INetworkPacket;

import java.util.ArrayList;

/**
 * Filters the safehouse snapshot and the broadcasts originating from {@code SafeHouse}.
 *
 * <p>{@code getSafehouseList} is filtered only while the metadata recipient context is
 * active, so normal server queries and the world save path keep the complete list.
 * Hit-point updates, kicks, and expiration broadcasts are replaced with per-connection
 * delivery by the module instead of being sent to every client.</p>
 */
@Mixin(SafeHouse.class)
public final class SafeHousePrivacyMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private SafeHousePrivacyMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Replaces the safehouse list with the recipient-visible copy during metadata writes.
     *
     * @param callback injection callback carrying the vanilla list
     */
    @Inject(method = "getSafehouseList()Ljava/util/ArrayList;", at = @At("RETURN"), cancellable = true)
    private static void protegon$filterSafehouseList(
            CallbackInfoReturnable<ArrayList<SafeHouse>> callback
    ) {
        ArrayList<SafeHouse> filtered = SafehousePrivacyModule.filterSnapshot(callback.getReturnValue());
        if (filtered != callback.getReturnValue()) {
            callback.setReturnValue(filtered);
        }
    }

    /**
     * Replaces safehouse broadcasts with per-connection delivery.
     *
     * @param packetType native packet type
     * @param values     vanilla packet arguments
     * @param original   original broadcast operation
     */
    @WrapOperation(
            method = {
                    "hitPoint(I)V",
                    "kickUserFromSafehouse(Lzombie/iso/areas/SafeHouse;Ljava/lang/String;)V",
                    "update()V"
            },
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/network/packets/INetworkPacket;sendToAll("
                            + "Lzombie/network/PacketTypes$PacketType;[Ljava/lang/Object;)V"
            )
    )
    private static void protegon$filterBroadcast(
            PacketTypes.PacketType packetType,
            Object[] values,
            Operation<Void> original
    ) {
        if (!SafehousePrivacyModule.dispatchBroadcast(packetType, values)) {
            original.call(packetType, values);
        }
    }
}
