package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.WorldMapPrivacyModule;
import com.brov3r.protegon.modules.WorldMapPrivacyPolicy;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.worldMap.network.WorldMapServer;
import zombie.worldMap.symbols.WorldMapBaseSymbol;
import zombie.worldMap.symbols.WorldMapSymbols;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Filters world map snapshots and symbol broadcasts before they reach a client.
 *
 * <p>The snapshot is rewritten in place at the head of {@code sendRequestData}, so hidden
 * symbols are never serialized. Runtime broadcasts are prepared by vanilla first; the
 * private {@code sendPacket} call is replaced with per-connection delivery, and the
 * original packet is sent only to recipients that may see the symbol. A known symbol that
 * became invisible is replaced with a removal packet.</p>
 */
@Mixin(WorldMapServer.class)
public final class WorldMapPrivacyMixin {
    @Shadow
    @Final
    private WorldMapSymbols symbols;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private WorldMapPrivacyMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Replaces the login snapshot with the recipient-visible symbol list.
     *
     * @param output   snapshot buffer being written
     * @param callback injection callback provided by the mixin framework
     * @throws IOException when the vanilla symbol serializer fails
     */
    @Inject(method = "sendRequestData(Ljava/nio/ByteBuffer;)V", at = @At("HEAD"), cancellable = true)
    private void protegon$filterSnapshot(ByteBuffer output, CallbackInfo callback) throws IOException {
        if (WorldMapPrivacyModule.filterSnapshot(output, symbols)) {
            callback.cancel();
        }
    }

    /**
     * Replaces a symbol broadcast with per-connection delivery.
     *
     * @param packet   prepared packet buffer
     * @param callback injection callback provided by the mixin framework
     */
    @Inject(method = "sendPacket(Ljava/nio/ByteBuffer;)V", at = @At("HEAD"), cancellable = true)
    private void protegon$filterUpdate(ByteBuffer packet, CallbackInfo callback) {
        if (WorldMapPrivacyModule.filterUpdate(packet)) {
            callback.cancel();
        }
    }

    /**
     * Marks an added symbol while vanilla prepares and broadcasts it.
     *
     * @param symbol   added symbol
     * @param original original vanilla method
     * @throws IOException when the vanilla serializer fails
     */
    @WrapMethod(method = "addSymbolOnClient(Lzombie/worldMap/symbols/WorldMapBaseSymbol;)V")
    private void protegon$wrapAdd(WorldMapBaseSymbol symbol, Operation<Void> original) throws IOException {
        WorldMapPrivacyModule.beginUpdate(WorldMapPrivacyPolicy.UpdateAction.ADD, symbol, 0);
        try {
            original.call(symbol);
        } finally {
            WorldMapPrivacyModule.endUpdate();
        }
    }

    /**
     * Marks a removed symbol while vanilla prepares and broadcasts it.
     *
     * @param symbolId removed symbol identifier
     * @param original original vanilla method
     */
    @WrapMethod(method = "removeSymbolOnClient(I)V")
    private void protegon$wrapRemove(int symbolId, Operation<Void> original) {
        WorldMapPrivacyModule.beginUpdate(WorldMapPrivacyPolicy.UpdateAction.REMOVE, null, symbolId);
        try {
            original.call(symbolId);
        } finally {
            WorldMapPrivacyModule.endUpdate();
        }
    }

    /**
     * Marks a modified symbol while vanilla prepares and broadcasts it.
     *
     * @param symbol   modified symbol
     * @param original original vanilla method
     * @throws IOException when the vanilla serializer fails
     */
    @WrapMethod(method = "modifySymbolOnClient(Lzombie/worldMap/symbols/WorldMapBaseSymbol;)V")
    private void protegon$wrapModify(WorldMapBaseSymbol symbol, Operation<Void> original) throws IOException {
        WorldMapPrivacyModule.beginUpdate(WorldMapPrivacyPolicy.UpdateAction.MODIFY, symbol, 0);
        try {
            original.call(symbol);
        } finally {
            WorldMapPrivacyModule.endUpdate();
        }
    }

    /**
     * Marks a symbol that is being converted to private while vanilla prepares it.
     *
     * @param symbol   symbol becoming private
     * @param original original vanilla method
     * @throws IOException when the vanilla serializer fails
     */
    @WrapMethod(method = "setPrivateSymbolOnClient(Lzombie/worldMap/symbols/WorldMapBaseSymbol;)V")
    private void protegon$wrapSetPrivate(
            WorldMapBaseSymbol symbol,
            Operation<Void> original
    ) throws IOException {
        WorldMapPrivacyModule.beginUpdate(WorldMapPrivacyPolicy.UpdateAction.SET_PRIVATE, symbol, 0);
        try {
            original.call(symbol);
        } finally {
            WorldMapPrivacyModule.endUpdate();
        }
    }
}
