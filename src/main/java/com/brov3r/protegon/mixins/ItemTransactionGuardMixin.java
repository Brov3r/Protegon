package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.ItemGuardModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import zombie.characters.IsoPlayer;
import zombie.core.Transaction;
import zombie.core.raknet.UdpConnection;
import zombie.network.GameServer;
import zombie.network.fields.character.ConnectionPlayer;

/**
 * Guards server-side item transaction execution before vanilla moves any item.
 *
 * <p>The hook runs at the head of {@code Transaction#update()}, after the transaction
 * has been accepted. When the transaction carries a non-empty {@code extra} option,
 * the policy rejects it by forcing {@code update()} to return {@code false};
 * {@code TransactionManager} then marks the transaction rejected and never applies
 * the inventory change. The hook is limited to {@link GameServer#server} so the
 * client-side predictive transaction is unaffected.</p>
 */
@Mixin(Transaction.class)
public final class ItemTransactionGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(ItemTransactionGuardMixin.class);

    @Shadow
    protected String extra;

    @Shadow
    @Final
    protected ConnectionPlayer player;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private ItemTransactionGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Rejects a transaction carrying an extra option when the policy applies a kick or ban.
     *
     * <p>Cancelling the update with {@code false} makes {@code TransactionManager}
     * treat the transaction as rejected, so vanilla never applies the item move.</p>
     *
     * @param callback injection callback provided by the mixin framework
     */
    @Inject(method = "update()Z", at = @At("HEAD"), cancellable = true)
    private void protegon$guardItemTransaction(CallbackInfoReturnable<Boolean> callback) {
        if (!GameServer.server) {
            return;
        }

        IsoPlayer isoPlayer = null;
        boolean cancel;
        try {
            isoPlayer = player == null ? null : player.getPlayer();
            UdpConnection connection = isoPlayer == null ? null : GameServer.getConnectionFromPlayer(isoPlayer);
            cancel = ItemGuardModule.shouldCancel(extra, isoPlayer, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Item transaction policy failed for '{}'; allowing the transaction",
                    isoPlayer == null ? "unknown" : isoPlayer.getUsername(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.setReturnValue(false);
        }
    }
}
