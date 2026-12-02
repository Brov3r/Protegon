package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.WorldMapPrivacyModule;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.RequestDataPacket;

/**
 * Establishes the recipient context for the initial world map snapshot.
 *
 * <p>{@code RequestDataPacket.processServer} answers a world map request by calling
 * {@code WorldMapServer.sendRequestData}. The wrapper sets the thread-local recipient
 * around that processing, so the snapshot writer can filter symbols per connection. The
 * context is always cleared in a {@code finally} block.</p>
 */
@Mixin(RequestDataPacket.class)
public final class WorldMapRequestDataPrivacyMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private WorldMapRequestDataPrivacyMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Marks the requesting connection while the request is processed.
     *
     * @param packetType native packet type
     * @param connection requesting connection
     * @param original   original vanilla method
     */
    @WrapMethod(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V"
    )
    private void protegon$setSnapshotRecipient(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            Operation<Void> original
    ) {
        WorldMapPrivacyModule.beginSnapshot(connection);
        try {
            original.call(packetType, connection);
        } finally {
            WorldMapPrivacyModule.endSnapshot();
        }
    }
}
