package com.brov3r.protegon.mixins;

import com.brov3r.protegon.utils.ModerationNotifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.network.GameServer;
import zombie.network.IConnection;

/**
 * Captures actual kick packets sent by the server.
 *
 * <p>Only kicks matched to a moderation audit record, or to an in-progress ban, are
 * reported by {@link ModerationNotifier}. Other server kick calls, timeouts and
 * disconnects are ignored.</p>
 */
@Mixin(GameServer.class)
public final class GameServerMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private GameServerMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Reports a kick after confirming it is a moderation action.
     *
     * @param connection target connection
     * @param description vanilla kick description
     * @param reason      kick reason, or {@code null}
     * @param callback    injection callback provided by the mixin framework
     */
    @Inject(
            method = "kick(Lzombie/network/IConnection;Ljava/lang/String;Ljava/lang/String;)V",
            at = @At("HEAD")
    )
    private static void protegon$captureKick(
            IConnection connection,
            String description,
            String reason,
            CallbackInfo callback
    ) {
        if (connection == null || !ModerationNotifier.isEnabled()) {
            return;
        }
        try {
            ModerationNotifier.onKick(
                    connection.getUserName(),
                    description,
                    reason,
                    connection.getIP(),
                    connection.getSteamId()
            );
        } catch (RuntimeException ignored) {
            // Notification failures must not affect the vanilla kick.
        }
    }
}
