package com.brov3r.protegon.utils;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.wordlists.ChatWordFilterSettings;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Reads {@link ChatWordFilterSettings} from the plugin configuration.
 *
 * <p>The existing {@code whiteListWords}, {@code blackListWords}, and
 * {@code patternListWords} keys are reused. {@code extraWordListUrls} replaces the
 * legacy {@code banWordsRawListUrl} key, which is still read when the new key is absent.
 * Optional word list source keys fall back to defaults when missing.</p>
 */
public final class ChatWordFilterConfig {
    private static final String MODULE_NAME = "chatFilter";
    private static final String DEFAULT_REPOSITORY = "Brov3r/Protegon";
    private static final String DEFAULT_BRANCH = "main";
    private static final int DEFAULT_TIMEOUT_MILLIS = 5000;

    private ChatWordFilterConfig() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Loads filter settings from the current plugin configuration.
     *
     * @return filter settings
     */
    public static ChatWordFilterSettings load() {
        return fromConfig(Main.getConfig());
    }

    /**
     * Loads filter settings from the supplied Configurate node.
     *
     * @param config plugin configuration root
     * @return filter settings
     * @throws NullPointerException if {@code config} is {@code null}
     */
    public static ChatWordFilterSettings fromConfig(CommentedConfigurationNode config) {
        Objects.requireNonNull(config, "config");
        CommentedConfigurationNode chatFilter = config.node(MODULE_NAME);

        return ChatWordFilterSettings.builder()
                .whiteListWords(splitCommaList(chatFilter.node("whiteListWords").getString()))
                .blackListWords(splitCommaList(chatFilter.node("blackListWords").getString()))
                .patternListWords(readStringList(chatFilter, "patternListWords"))
                .explicitWordListUrls(readStringList(
                        chatFilter, "extraWordListUrls", "banWordsRawListUrl"))
                .gitHubRepository(readString(chatFilter, "wordListsRepository", DEFAULT_REPOSITORY))
                .gitHubBranch(readString(chatFilter, "wordListsBranch", DEFAULT_BRANCH))
                .requestTimeoutMillis(readInt(chatFilter, "wordListsRequestTimeoutMs", DEFAULT_TIMEOUT_MILLIS))
                .build();
    }

    private static String readString(CommentedConfigurationNode node, String key, String defaultValue) {
        return node.node(key).getString(defaultValue);
    }

    private static int readInt(CommentedConfigurationNode node, String key, int defaultValue) {
        int value = node.node(key).getInt(defaultValue);
        return value > 0 ? value : defaultValue;
    }

    private static List<String> readStringList(CommentedConfigurationNode node, String key) {
        return readStringList(node, key, null);
    }

    private static List<String> readStringList(
            CommentedConfigurationNode node,
            String key,
            String legacyKey
    ) {
        return ConfigUtils.getStringList(node, key, legacyKey);
    }

    private static List<String> splitCommaList(String value) {
        if (value == null || value.isBlank()) return Collections.emptyList();

        List<String> result = new ArrayList<>();
        for (String part : value.split(",")) {
            String entry = part.trim();
            if (!entry.isEmpty()) result.add(entry);
        }
        return result;
    }
}
