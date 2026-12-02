package com.brov3r.protegon.mixins;

import com.brov3r.protegon.utils.ModerationNotifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.network.ServerWorldDatabase;
import zombie.network.Userlog;

/**
 * Captures moderation audit records before vanilla persists them.
 *
 * <p>The captured {@code Kicked} record is only an intent. It is confirmed by the actual
 * {@code GameServer#kick} call in {@link GameServerMixin}, which prevents failed kicks and
 * ordinary disconnects from being reported.</p>
 */
@Mixin(ServerWorldDatabase.class)
public final class ServerWorldDatabaseMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private ServerWorldDatabaseMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Records a moderation audit entry so a later kick can be matched to it.
     *
     * @param username target username
     * @param type     user log type
     * @param reason   logged reason
     * @param issuedBy executor or source recorded by vanilla
     * @param amount   log amount, unused by the notifier
     * @param callback injection callback provided by the mixin framework
     */
    @Inject(
            method = "addUserlog(Ljava/lang/String;Lzombie/network/Userlog$UserlogType;"
                    + "Ljava/lang/String;Ljava/lang/String;I)V",
            at = @At("HEAD")
    )
    private void protegon$captureModerationLog(
            String username,
            Userlog.UserlogType type,
            String reason,
            String issuedBy,
            int amount,
            CallbackInfo callback
    ) {
        if (!ModerationNotifier.isEnabled()) {
            return;
        }
        ModerationNotifier.onUserLog(username, type, reason, issuedBy);
    }
}
