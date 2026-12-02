package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.ChatModule;
import com.brov3r.protegon.modules.ChatProvenanceGuardModule;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import zombie.chat.ChatMessage;
import zombie.core.network.ByteBufferReader;
import zombie.core.raknet.UdpConnection;
import zombie.network.chat.ChatServer;

/**
 * Filters one outgoing player chat message before the server broadcasts it.
 *
 * <p>The wrapped call is the {@code ChatServer.sendMessage(ChatMessage)} invocation inside
 * {@code ChatServer.processMessageFromPlayerPacket}. At that point vanilla has already
 * verified chat membership and that the author belongs to the sending connection, and it
 * has already applied its own {@code WordsFilter}. Skipping this call prevents both the
 * chat broadcast and the general-chat Discord relay, which happens inside the same
 * dispatch path. The same call site also rejects a client-forged Discord provenance flag
 * through a separate policy. Messages arriving from Discord use a different call site and
 * are deliberately left untouched.</p>
 */
@Mixin(ChatServer.class)
public final class ChatServerMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatServerMixin.class);

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private ChatServerMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Wraps the outgoing player-message broadcast with the chat policy.
     *
     * @param chatServer chat server instance that owns the message
     * @param message    accepted player message
     * @param original   original broadcast operation
     * @param reader     original packet reader supplied to the enclosing method
     * @param connection connection that sent the player message
     */
    @WrapOperation(
            method = "processMessageFromPlayerPacket(Lzombie/core/network/ByteBufferReader;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lzombie/network/chat/ChatServer;sendMessage(Lzombie/chat/ChatMessage;)V"
            )
    )
    private void protegon$filterPlayerMessage(
            ChatServer chatServer,
            ChatMessage message,
            Operation<Void> original,
            ByteBufferReader reader,
            UdpConnection connection
    ) {
        boolean block;
        try {
            block = ChatProvenanceGuardModule.shouldBlockMessage(connection, message);
        } catch (RuntimeException exception) {
            LOGGER.warn("Chat provenance policy failed; allowing the message from '{}'",
                    message.getAuthor(), exception);
            block = false;
        }

        if (!block) {
            try {
                block = ChatModule.shouldBlockMessage(connection, message);
            } catch (RuntimeException exception) {
                LOGGER.warn("Chat filter policy failed; allowing the message from '{}'",
                        message.getAuthor(), exception);
                block = false;
            }
        }

        if (!block) {
            original.call(chatServer, message);
        }
    }
}
