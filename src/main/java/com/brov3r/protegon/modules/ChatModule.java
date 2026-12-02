package com.brov3r.protegon.modules;

import com.avrix.api.utils.ChatMessageUtils;
import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ChatWordFilterConfig;
import com.brov3r.protegon.utils.ModuleUtils;
import zombie.characters.IsoPlayer;
import zombie.chat.ChatMessage;
import zombie.core.raknet.UdpConnection;

import java.util.Optional;

/**
 * Filters outgoing player chat messages with the configurable word lists.
 *
 * <p>The filter is available immediately with its local dictionary and is refreshed in
 * the background. The chat mixin calls {@link #shouldBlockMessage(UdpConnection,
 * ChatMessage)} for a player message before the server broadcasts it or relays it to
 * Discord. Messages arriving from Discord are not part of this policy.</p>
 */
public class ChatModule extends Module {
    private static final String CONFIG_SECTION = "chatFilter";
    private static final String SPACE_SYMBOL = "\u200B";

    private static volatile ChatWordFilter wordFilter;

    /**
     * Creates the chat filter module descriptor.
     */
    public ChatModule() {
        super(CONFIG_SECTION, "Chat Filter", "Filter for prohibited words and other things");
    }

    /**
     * Initializes the word filter when the module is enabled.
     */
    @Override
    public void onEnable() {
        initFilters();
    }

    /**
     * Releases the word filter when the module is disabled or the plugin shuts down.
     */
    @Override
    public void onDisable() {
        shutdown();
    }

    /**
     * Creates the word filter and starts its background refresh.
     *
     * <p>This method is called by {@code ModuleManager} after the plugin configuration is
     * loaded. Calling it again replaces the previous filter and closes its worker.</p>
     */
    public static synchronized void initFilters() {
        ChatWordFilter filter = new ChatWordFilter(ChatWordFilterConfig.load());
        filter.start();

        ChatWordFilter previous = wordFilter;
        wordFilter = filter;

        if (previous != null) {
            previous.close();
        }
    }

    /**
     * Releases the active word filter.
     */
    public static synchronized void shutdown() {
        ChatWordFilter previous = wordFilter;
        wordFilter = null;

        if (previous != null) {
            previous.close();
        }
    }

    /**
     * Checks an outgoing player message against the active word filter.
     *
     * <p>The message arrives after the chat server has verified chat membership and that
     * the author belongs to the sending connection. The player is resolved only inside
     * that connection, so splitscreen slots cannot be confused. The mixin invokes this
     * method only for the player packet path; Discord-originated messages are outside its
     * scope.</p>
     *
     * @param connection connection that sent the message
     * @param message    player chat message about to be broadcast
     * @return {@code true} when the message must not be broadcast
     */
    public static boolean shouldBlockMessage(UdpConnection connection, ChatMessage message) {
        ChatWordFilter filter = wordFilter;
        if (filter == null || connection == null || message == null) {
            return false;
        }

        String text = message.getText();
        if (text == null || text.isBlank()) {
            return false;
        }

        if (!Main.getConfig().node(CONFIG_SECTION, "isEnable").getBoolean(false)) {
            return false;
        }

        String author = message.getAuthor();
        if (author == null || author.isBlank()) {
            return false;
        }

        IsoPlayer player = findPlayer(connection, author);
        if (player == null || ModuleUtils.isExempt(CONFIG_SECTION, player)) {
            return false;
        }

        Optional<String> forbiddenWord = filter.findForbiddenWord(text);
        if (forbiddenWord.isEmpty()) {
            return false;
        }

        int punishment = ModuleUtils.punishPlayer(CONFIG_SECTION, connection, player);
        if (punishment == PunishType.NOTHING.ordinal()) {
            return false;
        }

        ChatMessageUtils.sendMessage(connection, buildBlockingMessage(forbiddenWord.get()));
        return true;
    }

    private static IsoPlayer findPlayer(UdpConnection connection, String author) {
        for (IsoPlayer candidate : connection.players) {
            if (candidate != null && author.equalsIgnoreCase(candidate.getUsername())) {
                return candidate;
            }
        }
        return null;
    }

    private static String buildBlockingMessage(String word) {
        String template = Main.getConfig()
                .node(CONFIG_SECTION, "blockingChatMessage")
                .getString("<RGB:1,1,1> [ <SPACE> <RGB:0.8,0.4,0.2> ! <SPACE> <RGB:1,1,1> ] "
                        + "Your message has been blocked! Word: <SPACE> <RGB:0.8,0.4,0.2> <WORD>");

        return formatBlockingMessage(template, word);
    }

    /**
     * Substitutes the block notice placeholders without letting the matched word inject
     * rich-text commands.
     *
     * <p>The client chat panel parses {@code <...>} commands before it restores
     * {@code &lt;} and {@code &gt;} to literal brackets, so the word is escaped that way
     * first. {@code <SPACE>} is restored to the zero-width space used by the legacy Avrix
     * chat helper; unlike {@code U+0020}, the client's {@link String#trim()} does not
     * remove it.</p>
     *
     * @param template configured block notice template
     * @param word     matched forbidden word, may be {@code null}
     * @return formatted notice safe for the chat rich-text renderer
     */
    static String formatBlockingMessage(String template, String word) {
        String safeWord = word == null ? "" : word
                .replace("<", "&lt;")
                .replace(">", "&gt;");

        return template.replace("<WORD>", safeWord)
                .replace("<SPACE>", SPACE_SYMBOL);
    }
}
