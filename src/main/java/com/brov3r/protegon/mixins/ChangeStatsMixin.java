package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.ChangeStatsModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.core.network.ByteBufferReader;
import zombie.core.raknet.UdpConnection;
import zombie.network.GameServer;

/**
 * Guards the server-side player-stat update.
 *
 * <p>The hook runs at the head of {@code GameServer#receiveChangePlayerStats}, which
 * vanilla calls on the game thread after packet authorization. The policy reads a
 * duplicate of the payload, so vanilla parsing is unaffected. A kick or ban cancels the
 * whole update before any field is applied.</p>
 */
@Mixin(GameServer.class)
public final class ChangeStatsMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChangeStatsMixin.class);

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private ChangeStatsMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels a foreign statistics update when the policy applies a kick or ban.
     *
     * @param reader     authorized packet payload
     * @param connection connection that sent the packet
     * @param packetType native packet type
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "receiveChangePlayerStats(Lzombie/core/network/ByteBufferReader;"
                    + "Lzombie/core/raknet/UdpConnection;S)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void protegon$guardChangeStats(
            ByteBufferReader reader,
            UdpConnection connection,
            short packetType,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = ChangeStatsModule.shouldCancel(reader, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Change-stats policy failed for '{}'; allowing the update",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
