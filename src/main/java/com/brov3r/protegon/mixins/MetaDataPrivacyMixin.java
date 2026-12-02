package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.SafehousePrivacyModule;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import zombie.network.IConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.INetworkPacket;
import zombie.network.packets.connection.ConnectPacket;

/**
 * Establishes the recipient context for the initial safehouse snapshot.
 *
 * <p>{@code ConnectPacket.parse} sends {@code MetaData} to the connecting client after the
 * world state was prepared. The wrapper sets the thread-local recipient only around that
 * exact send, so the filtered {@code SafeHouse.getSafehouseList()} view cannot affect
 * unrelated safehouse queries. The context is always cleared in a {@code finally} block.</p>
 */
@Mixin(ConnectPacket.class)
public final class MetaDataPrivacyMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private MetaDataPrivacyMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Marks the metadata recipient while the initial snapshot is written.
     *
     * @param connection receiving connection
     * @param packetType native packet type
     * @param values     vanilla packet arguments
     * @param original   original send operation
     */
    @WrapOperation(
            method = "parse(Lzombie/core/network/ByteBufferReader;"
                    + "Lzombie/network/IConnection;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/network/packets/INetworkPacket;send("
                            + "Lzombie/network/IConnection;"
                            + "Lzombie/network/PacketTypes$PacketType;[Ljava/lang/Object;)V"
            )
    )
    private static void protegon$setMetadataRecipient(
            IConnection connection,
            PacketTypes.PacketType packetType,
            Object[] values,
            Operation<Void> original
    ) {
        if (packetType != PacketTypes.PacketType.MetaData) {
            original.call(connection, packetType, values);
            return;
        }

        SafehousePrivacyModule.beginMetadata(connection);
        try {
            original.call(connection, packetType, values);
        } finally {
            SafehousePrivacyModule.endMetadata();
        }
    }
}
