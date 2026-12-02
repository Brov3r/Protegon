package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.JoinPrivacyGuardModule;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import zombie.core.raknet.UdpConnection;
import zombie.network.IConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.INetworkPacket;
import zombie.vehicles.BaseVehicle;
import zombie.vehicles.VehicleManager;

/**
 * Records which vehicles were actually announced to each server connection.
 *
 * <p>{@code VehicleManager#sendVehicles} is the server path that sends
 * {@code VehicleFullUpdate} or {@code VehicleUpdate} for relevant vehicles. Recording
 * after the wrapped send gives the join privacy guard an exact per-connection known set
 * without relying on mutating {@code ServerVehicleState} flags.</p>
 */
@Mixin(VehicleManager.class)
public final class VehicleTrackingMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private VehicleTrackingMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Records a full or regular vehicle update after it was sent.
     *
     * @param connection receiving connection
     * @param packetType native packet type
     * @param values     vanilla packet arguments
     * @param original   original send operation
     */
    @WrapOperation(
            method = "sendVehicles(Lzombie/core/raknet/UdpConnection;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/network/packets/INetworkPacket;send("
                            + "Lzombie/network/IConnection;"
                            + "Lzombie/network/PacketTypes$PacketType;[Ljava/lang/Object;)V"
            )
    )
    private static void protegon$trackVehicleSend(
            IConnection connection,
            PacketTypes.PacketType packetType,
            Object[] values,
            Operation<Void> original
    ) {
        original.call(connection, packetType, values);

        if ((packetType != PacketTypes.PacketType.VehicleFullUpdate
                && packetType != PacketTypes.PacketType.VehicleUpdate)
                || !(connection instanceof UdpConnection udpConnection)
                || values == null
                || values.length == 0
                || !(values[0] instanceof BaseVehicle vehicle)) {
            return;
        }

        try {
            JoinPrivacyGuardModule.recordVehicleSent(udpConnection, vehicle);
        } catch (RuntimeException ignored) {
            // Knowledge tracking must never break the vanilla vehicle update.
        }
    }
}
