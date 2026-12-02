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
import zombie.network.packets.vehicle.VehicleRequestPacket;
import zombie.vehicles.BaseVehicle;

/**
 * Closes the {@code VehicleRequest} oracle for vehicles the connection never received.
 *
 * <p>Vanilla answers a request with flag {@code 16384} for a far vehicle with a
 * {@code VehicleRemove} packet, whether or not the client ever knew that vehicle. The
 * wrapped send is the only removal answer produced by {@code processServer}; other
 * request flags and passenger updates are left untouched.</p>
 */
@Mixin(VehicleRequestPacket.class)
public final class VehicleRequestPrivacyMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private VehicleRequestPrivacyMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Suppresses a removal answer for a far vehicle that was never announced.
     *
     * @param connection receiving connection
     * @param packetType native packet type
     * @param values     vanilla packet arguments
     * @param original   original send operation
     */
    @WrapOperation(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/network/packets/INetworkPacket;send("
                            + "Lzombie/network/IConnection;"
                            + "Lzombie/network/PacketTypes$PacketType;[Ljava/lang/Object;)V"
            )
    )
    private static void protegon$filterVehicleRemove(
            IConnection connection,
            PacketTypes.PacketType packetType,
            Object[] values,
            Operation<Void> original
    ) {
        if (packetType != PacketTypes.PacketType.VehicleRemove
                || values == null
                || values.length == 0
                || !(connection instanceof UdpConnection udpConnection)
                || !(values[0] instanceof BaseVehicle vehicle)
                || JoinPrivacyGuardModule.shouldForwardVehicleRemove(udpConnection, vehicle)) {
            original.call(connection, packetType, values);
        }
    }
}
