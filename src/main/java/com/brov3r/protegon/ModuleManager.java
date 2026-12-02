package com.brov3r.protegon;

import com.avrix.api.events.EventManager;
import com.brov3r.protegon.handlers.OnAddIncomingHandler;
import com.brov3r.protegon.modules.ChangeStatsModule;
import com.brov3r.protegon.modules.CharacterGuardModule;
import com.brov3r.protegon.modules.ChatModule;
import com.brov3r.protegon.modules.ChatProvenanceGuardModule;
import com.brov3r.protegon.modules.ClientCommandGuardModule;
import com.brov3r.protegon.modules.CombatGuardModule;
import com.brov3r.protegon.modules.FactionGuardModule;
import com.brov3r.protegon.modules.InventoryGuardModule;
import com.brov3r.protegon.modules.ItemGuardModule;
import com.brov3r.protegon.modules.JoinPrivacyGuardModule;
import com.brov3r.protegon.modules.Module;
import com.brov3r.protegon.modules.PacketRateGuardModule;
import com.brov3r.protegon.modules.SafehousePrivacyModule;
import com.brov3r.protegon.modules.ThunderModule;
import com.brov3r.protegon.modules.WorldMapPrivacyModule;
import com.brov3r.protegon.modules.TicketGuardModule;
import com.brov3r.protegon.modules.VpnModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Registers the Protegon policies enabled in the plugin configuration.
 *
 * <p>The registry contains every enabled policy and is also the source for the startup
 * log. Only modules that actually contain Avrix event handlers are registered with
 * {@link EventManager}; stateless or mixin-backed policies are activated through
 * {@link Module#onEnable()} instead.</p>
 */
public final class ModuleManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(ModuleManager.class);
    private static final Object LISTENER_OWNER = new Object();
    private static final List<Module> MODULES = new ArrayList<>();

    /**
     * Prevents instantiation of the static registry.
     *
     * @throws UnsupportedOperationException always
     */
    private ModuleManager() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Returns the registered modules as an unmodifiable live view.
     *
     * @return unmodifiable view; it reflects later load and shutdown calls
     */
    public static List<Module> getModules() {
        return Collections.unmodifiableList(MODULES);
    }

    /**
     * Registers all policies enabled in the current configuration.
     *
     * <p>Calling this method again first unregisters the previous modules, listeners,
     * and chat filter. An empty set of enabled policies is a valid configuration.</p>
     */
    public static void loadModules() {
        shutdown();

        VpnModule vpn = registerModule(new VpnModule());
        if (vpn != null) {
            EventManager.register(LISTENER_OWNER, vpn);
        }

        registerModule(new ChatModule());
        registerModule(new ChatProvenanceGuardModule());
        registerModule(new ChangeStatsModule());
        registerModule(new ThunderModule());
        registerModule(new ItemGuardModule());
        registerModule(new InventoryGuardModule());
        registerModule(new TicketGuardModule());
        registerModule(new FactionGuardModule());
        registerModule(new CharacterGuardModule());
        registerModule(new ClientCommandGuardModule());
        registerModule(new CombatGuardModule());
        registerModule(new PacketRateGuardModule());
        registerModule(new JoinPrivacyGuardModule());

        SafehousePrivacyModule safehousePrivacy = registerModule(new SafehousePrivacyModule());
        if (safehousePrivacy != null) {
            EventManager.register(LISTENER_OWNER, safehousePrivacy);
        }

        WorldMapPrivacyModule worldMapPrivacy = registerModule(new WorldMapPrivacyModule());
        if (worldMapPrivacy != null) {
            EventManager.register(LISTENER_OWNER, worldMapPrivacy);
        }

        if (isEnabled("general", "isLogPacket")) {
            EventManager.register(LISTENER_OWNER, new OnAddIncomingHandler());
            LOGGER.info("Packet logging enabled");
        }

        if (!MODULES.isEmpty()) {
            LOGGER.info("Protegon modules loaded: {}",
                    String.join(", ", MODULES.stream().map(Module::getName).toList()));
        }
    }

    /**
     * Unregisters all listeners, deactivates every module, and clears the registry.
     */
    public static void shutdown() {
        EventManager.unregisterAll(LISTENER_OWNER);

        for (Module module : MODULES) {
            try {
                module.onDisable();
            } catch (RuntimeException exception) {
                LOGGER.error("Failed to disable module '{}'", module.getName(), exception);
            }
        }

        MODULES.clear();
    }

    private static <T extends Module> T registerModule(T module) {
        if (!module.isEnabled()) {
            LOGGER.debug("Module '{}' is disabled", module.getName());
            return null;
        }

        try {
            module.onEnable();
        } catch (RuntimeException exception) {
            LOGGER.error("Failed to enable module '{}'", module.getName(), exception);
            return null;
        }

        MODULES.add(module);
        return module;
    }

    private static boolean isEnabled(String section, String key) {
        return Main.getConfig().node(section, key).getBoolean(false);
    }
}
