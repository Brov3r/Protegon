package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.CharacterGuardModule;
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
 * Guards the server-side perk synchronisation packet.
 *
 * <p>The hook runs at the head of {@code GameServer#receiveSyncPerks} and reads the
 * three levels from a duplicate of the payload. Vanilla accepts arbitrary integers and
 * copies them into remote player fields; this policy rejects values outside
 * {@code 0..10} when the configured punishment is a kick or ban.</p>
 */
@Mixin(GameServer.class)
public final class SyncPerksGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(SyncPerksGuardMixin.class);

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private SyncPerksGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels the synchronisation when a perk level is outside the vanilla range.
     *
     * @param reader     packet payload
     * @param connection connection that sent the packet
     * @param packetType native packet type
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "receiveSyncPerks(Lzombie/core/network/ByteBufferReader;"
                    + "Lzombie/core/raknet/UdpConnection;S)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void protegon$guardSyncPerks(
            ByteBufferReader reader,
            UdpConnection connection,
            short packetType,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = CharacterGuardModule.shouldCancelSyncPerks(reader, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Perk sync policy failed for '{}'; allowing the synchronisation",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
