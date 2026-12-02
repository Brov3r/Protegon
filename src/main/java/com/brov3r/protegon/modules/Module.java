package com.brov3r.protegon.modules;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.utils.ModuleUtils;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;

import java.nio.ByteBuffer;

/**
 * Base contract for Protegon policies.
 *
 * <p>Modules expose their configuration section and are registered explicitly by
 * {@code ModuleManager}; packet handling is optional. A module that declares a packet
 * type may also implement {@link #handlePacket(ByteBuffer, IsoPlayer, UdpConnection)}.</p>
 */
public abstract class Module {
    /**
     * Declared packet type, or {@code null} if the module does not process packets.
     */
    private final PacketTypes.PacketType packetType;

    /**
     * Human-readable module name.
     */
    private final String name;

    /**
     * Configuration section name of the module.
     */
    private final String configName;

    /**
     * Short description of the policy.
     */
    private final String description;

    /**
     * Creates a module that does not handle packets.
     *
     * @param configName  configuration section name
     * @param name        human-readable module name
     * @param description short policy description
     */
    protected Module(String configName, String name, String description) {
        this(null, configName, name, description);
    }

    /**
     * Creates a module that handles the given packet type.
     *
     * @param type        packet type handled by the module
     * @param configName  configuration section name
     * @param name        human-readable module name
     * @param description short policy description
     */
    public Module(PacketTypes.PacketType type, String configName, String name, String description) {
        this.description = description;
        this.packetType = type;
        this.name = name;
        this.configName = configName;
    }

    /**
     * Checks whether this policy is enabled in the current configuration.
     *
     * <p>Missing sections are treated as disabled so older configuration files do not
     * activate policies that were added later.</p>
     *
     * @return {@code true} when the module's {@code isEnable} flag is set
     */
    public boolean isEnabled() {
        return Main.getConfig().node(configName, "isEnable").getBoolean(false);
    }

    /**
     * Determines whether a packet from the given player should be ignored.
     *
     * @param player player associated with the packet
     * @return {@code true} when the module is disabled or the player is exempt
     */
    public boolean isIgnorePacket(IsoPlayer player) {
        return !isEnabled() || ModuleUtils.isExempt(configName, player);
    }

    /**
     * Returns the configuration section name of this module.
     *
     * @return configuration section name
     */
    public String getConfigName() {
        return configName;
    }

    /**
     * Returns the packet type declared by this module.
     *
     * @return declared packet type, or {@code null} when no packet handling is declared
     */
    public PacketTypes.PacketType getPacketType() {
        return packetType;
    }

    /**
     * Returns the human-readable module name.
     *
     * @return module name
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the short policy description.
     *
     * @return policy description
     */
    public String getDescription() {
        return description;
    }

    /**
     * Activates this module after {@code ModuleManager} accepted it as enabled.
     *
     * <p>The base implementation does nothing. Modules with runtime state override this
     * method so disabled or shut-down policies are not reachable from mixins.</p>
     */
    public void onEnable() {
        // Stateless modules need no activation.
    }

    /**
     * Deactivates this module before {@code ModuleManager} clears the active registry.
     *
     * <p>The base implementation does nothing. Modules with runtime state override this
     * method to release resources and make static policy entry points inactive.</p>
     */
    public void onDisable() {
        // Stateless modules need no cleanup.
    }

    /**
     * Handles a packet of this module's packet type.
     *
     * <p>The base implementation ignores the packet.</p>
     *
     * @param buffer     packet payload
     * @param player     player associated with the packet
     * @param connection connection that sent the packet
     */
    public void handlePacket(ByteBuffer buffer, IsoPlayer player, UdpConnection connection) {
        // Modules without packet handling intentionally do nothing.
    }
}
