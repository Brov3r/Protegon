package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.InventoryGuardModule;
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

import java.util.List;

/**
 * Enforces the world container distance limit for item transactions.
 *
 * <p>The hook runs at the head of {@code Transaction#update()}, after the transaction
 * has been accepted and before vanilla applies the item move. When the policy rejects
 * the transaction, {@code update()} is forced to return {@code false};
 * {@code TransactionManager} then marks it rejected and vanilla never applies the item
 * move. The hook is limited to {@link GameServer#server} so the client-side predictive
 * transaction is unaffected.</p>
 *
 * <p>This is deliberately separate from {@code ItemTransactionGuardMixin}, which owns
 * the unrelated {@code extra} option check. Two independent head injections on
 * {@code update()} are allowed; either one may reject the transaction.</p>
 */
@Mixin(Transaction.class)
public final class ItemTransactionDistanceMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(ItemTransactionDistanceMixin.class);

    @Shadow
    @Final
    protected List<?> entries;

    @Shadow
    @Final
    protected ConnectionPlayer player;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private ItemTransactionDistanceMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Rejects a transaction that addresses a container beyond its distance limit.
     *
     * <p>Containers are checked by their packet coordinates and type, so a container
     * that is still unresolved is not treated as allowed when its square is far away.
     * A missing or foreign player is rejected for world transactions. Cancelling the
     * update with {@code false} makes {@code TransactionManager} treat the transaction
     * as rejected, so vanilla never applies the item move.</p>
     *
     * @param callback injection callback provided by the mixin framework
     */
    @Inject(method = "update()Z", at = @At("HEAD"), cancellable = true)
    private void protegon$guardTransactionDistance(CallbackInfoReturnable<Boolean> callback) {
        if (!GameServer.server) {
            return;
        }

        IsoPlayer isoPlayer = null;
        boolean cancel;
        try {
            isoPlayer = player == null ? null : player.getPlayer();
            UdpConnection connection = isoPlayer == null ? null : GameServer.getConnectionFromPlayer(isoPlayer);
            cancel = InventoryGuardModule.shouldCancelTransaction(entries, isoPlayer, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Inventory distance policy failed for '{}'; allowing the transaction",
                    isoPlayer == null ? "unknown" : isoPlayer.getUsername(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.setReturnValue(false);
        }
    }
}
