package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.FactionGuardModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.faction.FactionCreatePacket;

/**
 * Guards the server-side faction creation against account spoofing.
 *
 * <p>The hook runs at the head of {@code FactionCreatePacket#processServer} with the
 * username parsed from the client packet. A username that does not belong to the
 * sending connection is rejected unless the sender has {@code FactionCheat}.</p>
 */
@Mixin(FactionCreatePacket.class)
public final class FactionCreateGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(FactionCreateGuardMixin.class);

    @Shadow
    private String username;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private FactionCreateGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels faction creation when the username does not belong to the connection.
     *
     * @param packetType native packet type
     * @param connection connection that sent the packet
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void protegon$guardFactionCreate(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = FactionGuardModule.shouldCancel(username, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Faction creation policy failed for '{}'; allowing the packet",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
