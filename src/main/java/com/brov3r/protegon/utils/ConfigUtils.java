package com.brov3r.protegon.utils;

import com.brov3r.protegon.Main;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.serialize.SerializationException;

import java.util.List;

/**
 * Configuration accessors with support for renamed keys.
 *
 * <p>Each accessor accepts the current key and an optional legacy key. The current key
 * wins whenever it is explicitly present in the file, even when its value is empty.
 * The legacy key is used only when the current key is absent, so existing user
 * configurations keep working after a rename.</p>
 */
public final class ConfigUtils {
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfigUtils.class);

    /**
     * Prevents instantiation of the static utility class.
     *
     * @throws UnsupportedOperationException always
     */
    private ConfigUtils() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Reads a boolean from the active plugin configuration.
     *
     * @param section      configuration section
     * @param key          current key
     * @param legacyKey    legacy key used when {@code key} is absent, or {@code null}
     * @param defaultValue value returned when both keys are absent
     * @return configured value, or {@code defaultValue}
     */
    public static boolean getBoolean(String section, String key, String legacyKey, boolean defaultValue) {
        return getBoolean(Main.getConfig().node(section), key, legacyKey, defaultValue);
    }

    /**
     * Reads a string from the active plugin configuration.
     *
     * @param section      configuration section
     * @param key          current key
     * @param legacyKey    legacy key used when {@code key} is absent, or {@code null}
     * @param defaultValue value returned when both keys are absent
     * @return configured value, or {@code defaultValue}
     */
    public static String getString(String section, String key, String legacyKey, String defaultValue) {
        return getString(Main.getConfig().node(section), key, legacyKey, defaultValue);
    }

    /**
     * Reads a string list from the active plugin configuration.
     *
     * @param section   configuration section
     * @param key       current key
     * @param legacyKey legacy key used when {@code key} is absent, or {@code null}
     * @return configured entries, or an empty list when neither key is usable
     */
    public static List<String> getStringList(String section, String key, String legacyKey) {
        return getStringList(Main.getConfig().node(section), key, legacyKey);
    }

    /**
     * Reads a boolean from a configuration section.
     *
     * @param section      configuration section
     * @param key          current key
     * @param legacyKey    legacy key used when {@code key} is absent, or {@code null}
     * @param defaultValue value returned when both keys are absent
     * @return configured value, or {@code defaultValue}
     */
    public static boolean getBoolean(
            ConfigurationNode section,
            String key,
            String legacyKey,
            boolean defaultValue
    ) {
        return select(section, key, legacyKey).getBoolean(defaultValue);
    }

    /**
     * Reads a string from a configuration section.
     *
     * @param section      configuration section
     * @param key          current key
     * @param legacyKey    legacy key used when {@code key} is absent, or {@code null}
     * @param defaultValue value returned when both keys are absent
     * @return configured value, or {@code defaultValue}
     */
    public static String getString(
            ConfigurationNode section,
            String key,
            String legacyKey,
            String defaultValue
    ) {
        return select(section, key, legacyKey).getString(defaultValue);
    }

    /**
     * Reads a string list from a configuration section.
     *
     * @param section   configuration section
     * @param key       current key
     * @param legacyKey legacy key used when {@code key} is absent, or {@code null}
     * @return configured entries, or an empty list when neither key is usable
     */
    public static List<String> getStringList(
            ConfigurationNode section,
            String key,
            String legacyKey
    ) {
        ConfigurationNode selected = select(section, key, legacyKey);
        try {
            return selected.getList(String.class, List.of());
        } catch (SerializationException exception) {
            LOGGER.warn("Invalid string list at '{}': {}", selected.path(), exception.getMessage());
            return List.of();
        }
    }

    private static ConfigurationNode select(ConfigurationNode section, String key, String legacyKey) {
        ConfigurationNode current = section.node(key);
        if (!current.virtual()) {
            return current;
        }
        return legacyKey == null || legacyKey.isBlank() ? current : section.node(legacyKey);
    }
}
