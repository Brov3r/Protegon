package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.ClientCommandGuardModule;
import com.brov3r.protegon.modules.ThunderModule;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import se.krka.kahlua.vm.KahluaTable;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;
import zombie.network.GameServer;

/**
 * Guards the decoded client-command dispatch on the server game thread.
 *
 * <p>The wrapped call is the final {@code LuaEventManager.triggerEvent("OnClientCommand",
 * module, command, player, args)} in {@code GameServer#receiveClientCommand}. Vanilla has
 * already resolved the sender slot into {@code player}, so splitscreen players stay
 * distinct. The thunder policy runs first, then the general client-command policy;
 * either policy may drop the dispatch. Other client commands are passed through
 * unchanged.</p>
 */
@Mixin(GameServer.class)
public final class ClientCommandMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(ClientCommandMixin.class);

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private ClientCommandMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Drops the dispatch when either client-command policy applies a kick or ban.
     *
     * @param eventName    Lua event name
     * @param moduleArg    decoded client-command module
     * @param commandArg   decoded client-command name
     * @param playerArg    decoded sending player
     * @param argsArg      decoded command arguments
     * @param original     original Lua dispatch operation
     */
    @WrapOperation(
            method = "receiveClientCommand(Lzombie/core/network/ByteBufferReader;"
                    + "Lzombie/core/raknet/UdpConnection;S)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/Lua/LuaEventManager;triggerEvent(Ljava/lang/String;"
                            + "Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
            )
    )
    private static void protegon$guardClientCommand(
            String eventName,
            Object moduleArg,
            Object commandArg,
            Object playerArg,
            Object argsArg,
            Operation<Void> original
    ) {
        if (!"OnClientCommand".equals(eventName)
                || !(moduleArg instanceof String module)
                || !(commandArg instanceof String command)
                || !(playerArg instanceof IsoPlayer player)) {
            original.call(eventName, moduleArg, commandArg, playerArg, argsArg);
            return;
        }

        UdpConnection connection = GameServer.getConnectionFromPlayer(player);
        KahluaTable args = argsArg instanceof KahluaTable table ? table : null;

        boolean thunderCancel = false;
        try {
            thunderCancel = ThunderModule.shouldCancel(module, command, player, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Thunder policy failed for '{}'; allowing the command",
                    connection == null ? "unknown" : connection.getUserName(), exception);
        }

        boolean guardCancel = false;
        try {
            guardCancel = ClientCommandGuardModule.shouldCancel(
                    module, command, player, connection, args);
        } catch (RuntimeException exception) {
            LOGGER.warn("Client-command policy failed for '{}'; allowing the command",
                    connection == null ? "unknown" : connection.getUserName(), exception);
        }

        if (thunderCancel || guardCancel) {
            return;
        }

        original.call(eventName, moduleArg, commandArg, playerArg, argsArg);
    }
}
