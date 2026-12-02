package com.brov3r.protegon;

import com.avrix.api.config.Config;
import com.avrix.api.config.ConfigManager;
import com.avrix.plugins.Plugin;
import com.avrix.plugins.PluginData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.configurate.CommentedConfigurationNode;

/**
 * Protegon plugin entrypoint.
 *
 * <p>Loads the plugin configuration on initialization and delegates module registration
 * and shutdown to {@link ModuleManager}. The configuration is exposed as a
 * {@link CommentedConfigurationNode} so modules can read values with defaults.</p>
 */
public final class Main implements Plugin {
    private static final Logger LOGGER = LoggerFactory.getLogger(Main.class);

    private static Main instance;
    private static PluginData pluginData;
    private static Config<CommentedConfigurationNode> config;

    /**
     * Loads the plugin configuration and registers the enabled modules.
     *
     * @param data plugin metadata and data directory supplied by the loader
     */
    @Override
    public void onInitialize(PluginData data) {
        instance = this;
        pluginData = data;
        config = ConfigManager.loadDefaultConfig(data);

        ModuleManager.loadModules();
    }

    /**
     * Shuts down the modules and releases the plugin configuration.
     *
     * <p>The configuration is cleared before modules are shut down so late asynchronous
     * results cannot act on stale settings.</p>
     */
    @Override
    public void onShutdown() {
        PluginData data = pluginData;
        config = null;

        ModuleManager.shutdown();
        instance = null;
        pluginData = null;

        if (data != null) {
            ConfigManager.unload(data);
        }

        LOGGER.info("Protegon stopped");
    }

    /**
     * Returns the active plugin instance.
     *
     * @return plugin instance, or {@code null} before initialization
     */
    public static Main getInstance() {
        return instance;
    }

    /**
     * Returns the active plugin configuration tree.
     *
     * <p>When the configuration has not been loaded, an empty root node is returned so
     * callers can still use the same path-based accessors.</p>
     *
     * @return root configuration node, or an empty root node before initialization
     */
    public static CommentedConfigurationNode getConfig() {
        return config == null ? CommentedConfigurationNode.root() : config.node();
    }
}
