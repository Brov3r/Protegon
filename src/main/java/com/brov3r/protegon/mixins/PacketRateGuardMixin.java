package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.PacketRateGuardModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.core.network.ByteBufferReader;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;

/**
 * Applies the packet rate policy at the head of {@code PacketTypes.PacketType#onServerPacket}.
 *
 * <p>The hook runs before authorization, parsing, and the native packet handler. It
 * therefore sees every incoming server packet and can drop excess traffic before any
 * handler work is performed. Login, loading, checksum, ping, and time-sync packets are
 * exempt inside the module, so they are never cancelled here.</p>
 */
@Mixin(PacketTypes.PacketType.class)
public final class PacketRateGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(PacketRateGuardMixin.class);

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private PacketRateGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels a server packet that exceeds the configured packet rate.
     *
     * @param reader     packet payload reader
     * @param connection connection that sent the packet
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "onServerPacket(Lzombie/core/network/ByteBufferReader;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void protegon$guardPacketRate(
            ByteBufferReader reader,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            PacketTypes.PacketType packetType = (PacketTypes.PacketType) (Object) this;
            cancel = PacketRateGuardModule.shouldCancel(connection, packetType);
        } catch (RuntimeException exception) {
            LOGGER.warn("Packet rate guard failed for '{}'; allowing the packet",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
