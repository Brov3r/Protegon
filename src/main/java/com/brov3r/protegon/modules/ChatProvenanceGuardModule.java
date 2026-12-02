package com.brov3r.protegon.modules;

import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.chat.ChatMessage;
import zombie.core.raknet.UdpConnection;

/**
 * Rejects player chat messages that claim to originate from Discord.
 *
 * <p>The general chat packet carries a client-supplied {@code fromDiscord} flag. That
 * flag changes the message colour and skips the Discord relay, so a client can forge a
 * Discord-looking message. Discord itself injects messages through a separate server
 * path that never parses this flag; only the player packet path is checked here.</p>
 */
public class ChatProvenanceGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatProvenanceGuardModule.class);
    private static final String CONFIG_SECTION = "chatGuard";

    private static volatile ChatProvenanceGuardModule active;

    /**
     * Creates the chat provenance policy descriptor.
     */
    public ChatProvenanceGuardModule() {
        super(CONFIG_SECTION, "Chat Provenance Guard",
                "Prevents clients from claiming Discord message provenance");
    }

    /**
     * Makes this policy reachable from the chat mixin.
     */
    @Override
    public void onEnable() {
        active = this;
    }

    /**
     * Makes this policy unreachable when it is disabled or shut down.
     */
    @Override
    public void onDisable() {
        if (active == this) {
            active = null;
        }
    }

    /**
     * Checks whether a player chat message must be cancelled for forged provenance.
     *
     * @param connection connection that sent the message
     * @param message    parsed player message
     * @return {@code true} when the message must not be broadcast
     */
    public static boolean shouldBlockMessage(UdpConnection connection, ChatMessage message) {
        ChatProvenanceGuardModule module = active;
        if (module == null || !module.isEnabled() || connection == null || message == null) {
            return false;
        }

        if (!isForbiddenProvenance(message.isFromDiscord())) {
            return false;
        }

        if (ModuleUtils.isExempt(CONFIG_SECTION, connection)) {
            return false;
        }

        LOGGER.warn("Player-controlled chat message from '{}' claimed Discord provenance",
                connection.getUserName());
        int punishment = ModuleUtils.punishPlayer(CONFIG_SECTION, connection);
        return punishment >= PunishType.KICK.ordinal();
    }

    /**
     * Checks whether a client-controlled flag requests forbidden provenance.
     *
     * @param fromDiscord value parsed from the player packet
     * @return {@code true} when the message claims Discord origin
     */
    static boolean isForbiddenProvenance(boolean fromDiscord) {
        return fromDiscord;
    }
}
