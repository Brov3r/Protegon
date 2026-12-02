package com.brov3r.protegon.modules;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.Capability;
import zombie.characters.IsoPlayer;
import zombie.characters.Role;
import zombie.core.raknet.UdpConnection;
import zombie.core.raknet.UdpEngine;
import zombie.network.GameServer;
import zombie.network.IConnection;
import zombie.vehicles.BaseVehicle;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Hides distant player profiles and closes the vehicle request oracle for new connections.
 *
 * <p>Vanilla announces every online player to every connection and answers a
 * {@code VehicleRequest} for an unknown far vehicle with {@code VehicleRemove}. This
 * module keeps that information local until the client actually becomes relevant to the
 * player or vehicle. It only filters outgoing packets; no punishment is applied.</p>
 *
 * <p>The module is mixin-backed and has no Avrix event handlers. Filters fail open on
 * unexpected runtime errors so a policy failure never breaks vanilla traffic.</p>
 */
public class JoinPrivacyGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(JoinPrivacyGuardModule.class);
    private static final String CONFIG_SECTION = "joinPrivacyGuard";
    private static final String ADMIN_ROLE = "admin";
    private static final String OBSERVER_ROLE = "observer";

    private static volatile JoinPrivacyGuardModule active;
    private JoinPrivacyGuardPolicy policy;

    /**
     * Creates the join privacy policy descriptor.
     */
    public JoinPrivacyGuardModule() {
        super(CONFIG_SECTION, "Join Privacy Guard",
                "Hides distant player profiles and the vehicle request oracle from new connections");
    }

    /**
     * Builds the policy from the current configuration and makes it reachable from mixins.
     */
    @Override
    public void onEnable() {
        policy = new JoinPrivacyGuardPolicy(
                Main.getConfig().node(CONFIG_SECTION, "filterConnectedPlayers").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "filterVehicleOracle").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "allowPrivileged").getBoolean(true)
        );
        active = this;
    }

    /**
     * Makes the policy unreachable when it is disabled or shut down.
     */
    @Override
    public void onDisable() {
        if (active == this) {
            active = null;
        }
        policy = null;
    }

    /**
     * Checks whether a connection may receive a player's {@code ConnectedPlayer} packet.
     *
     * <p>The player's own connection always receives the packet. Privileged connections
     * bypass the filter when configured. Every other connection must be relevant to the
     * player and allowed to see its visibility state.</p>
     *
     * @param player     announced player
     * @param connection receiving connection
     * @return {@code true} when vanilla may send the packet
     */
    public static boolean shouldSendConnected(IsoPlayer player, IConnection connection) {
        JoinPrivacyGuardModule module = active;
        if (module == null || player == null || !module.isEnabled()) {
            return true;
        }

        JoinPrivacyGuardPolicy current = module.policy;
        if (current == null || !(connection instanceof UdpConnection udpConnection)) {
            return true;
        }
        if (!current.isFilterConnectedPlayers()) {
            return true;
        }

        try {
            if (ModuleUtils.isExempt(CONFIG_SECTION, udpConnection)) {
                return true;
            }

            boolean self = udpConnection.hasPlayer(player);
            boolean privileged = isPrivileged(udpConnection);
            boolean relevant = udpConnection.isRelevantTo(player.getX(), player.getY());
            boolean canSee = player.checkCanSeeClient(udpConnection);
            return current.shouldSendConnected(self, privileged, relevant, canSee);
        } catch (RuntimeException exception) {
            LOGGER.warn("Join privacy player filter failed for '{}'; sending the profile",
                    safeUserName(udpConnection), exception);
            return true;
        }
    }

    /**
     * Remembers that a player profile was actually sent to a connection.
     *
     * @param player     announced player
     * @param connection receiving connection
     */
    public static void recordConnected(IsoPlayer player, IConnection connection) {
        JoinPrivacyGuardModule module = active;
        if (module == null || player == null || !(connection instanceof UdpConnection udpConnection)) {
            return;
        }

        JoinPrivacyGuardPolicy current = module.policy;
        if (current == null || !current.isFilterConnectedPlayers()) {
            return;
        }

        current.recordKnownPlayer(udpConnection, player.getOnlineID());
    }

    /**
     * Returns the {@code ExtraInfo} recipients when the module filters them.
     *
     * <p>Only connections that already received the player's profile and the player's own
     * connection are eligible. Identical states are deduplicated, which also removes the
     * vanilla broadcast-per-connection duplication during login.</p>
     *
     * @param player     announced player
     * @param connection connection named by the vanilla call, or {@code null}
     * @param forced     vanilla forced flag
     * @return recipients, or {@code null} when vanilla must broadcast unchanged
     */
    public static List<UdpConnection> extraInfoRecipients(
            IsoPlayer player,
            UdpConnection connection,
            boolean forced
    ) {
        JoinPrivacyGuardModule module = active;
        if (module == null || player == null || !module.isEnabled()) {
            return null;
        }

        JoinPrivacyGuardPolicy current = module.policy;
        if (current == null || !current.isFilterConnectedPlayers()) {
            return null;
        }

        try {
            UdpEngine engine = GameServer.udpEngine;
            if (engine == null) {
                return null;
            }

            List<UdpConnection> recipients = new ArrayList<>();
            long now = System.currentTimeMillis();
            short playerId = player.getOnlineID();
            int signature = extraInfoSignature(player, forced);
            for (UdpConnection target : engine.connections) {
                if (target == null || !target.isFullyConnected()) {
                    continue;
                }
                if (!target.hasPlayer(player) && !current.isKnownPlayer(target, playerId)) {
                    continue;
                }
                if (current.acceptExtraInfo(target, playerId, signature, now)) {
                    recipients.add(target);
                }
            }
            return recipients;
        } catch (RuntimeException exception) {
            LOGGER.warn("Join privacy extra info filter failed for '{}'; using the vanilla broadcast",
                    safeUserName(connection), exception);
            return null;
        }
    }

    /**
     * Checks whether a far {@code VehicleRemove} answer may be forwarded.
     *
     * <p>A removal answer is allowed when the vehicle is relevant, or when the connection
     * already received a full or regular update for that vehicle. Otherwise the answer is
     * suppressed because it would reveal that the far vehicle exists.</p>
     *
     * @param connection requesting connection
     * @param vehicle    requested vehicle
     * @return {@code true} when vanilla may send the removal packet
     */
    public static boolean shouldForwardVehicleRemove(UdpConnection connection, BaseVehicle vehicle) {
        JoinPrivacyGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return true;
        }

        JoinPrivacyGuardPolicy current = module.policy;
        if (current == null || connection == null || vehicle == null) {
            return false;
        }
        if (!current.isFilterVehicleOracle()) {
            return true;
        }

        try {
            if (ModuleUtils.isExempt(CONFIG_SECTION, connection)) {
                return true;
            }

            boolean relevant = connection.isRelevantTo(vehicle.getX(), vehicle.getY());
            return current.shouldForwardVehicleRemove(
                    connection, vehicle.getId(), relevant, System.currentTimeMillis());
        } catch (RuntimeException exception) {
            LOGGER.warn("Join privacy vehicle oracle filter failed for '{}'; allowing the answer",
                    safeUserName(connection), exception);
            return true;
        }
    }

    /**
     * Remembers that vehicle data was actually sent to a connection.
     *
     * @param connection receiving connection
     * @param vehicle    announced vehicle
     */
    public static void recordVehicleSent(UdpConnection connection, BaseVehicle vehicle) {
        JoinPrivacyGuardModule module = active;
        if (module == null || connection == null || vehicle == null || !module.isEnabled()) {
            return;
        }

        JoinPrivacyGuardPolicy current = module.policy;
        if (current == null || !current.isFilterVehicleOracle()) {
            return;
        }

        current.recordKnownVehicle(connection, vehicle.getId(), System.currentTimeMillis());
    }

    /**
     * Forgets one character after it leaves the world.
     *
     * <p>Only the player's own knowledge is removed from every connection. The rest of the
     * connection state survives because a respawn reuses the same network session.</p>
     *
     * @param player disconnecting player, or {@code null}
     */
    public static void onPlayerDisconnect(IsoPlayer player) {
        JoinPrivacyGuardModule module = active;
        if (module == null || player == null) {
            return;
        }

        JoinPrivacyGuardPolicy current = module.policy;
        if (current == null) {
            return;
        }

        current.forgetPlayer(player.getOnlineID());
    }

    /**
     * Forgets all connection state when the network session is closed for good.
     *
     * @param connection disconnected connection, or {@code null}
     */
    public static void onConnectionDisconnect(UdpConnection connection) {
        JoinPrivacyGuardModule module = active;
        if (module == null || connection == null) {
            return;
        }

        JoinPrivacyGuardPolicy current = module.policy;
        if (current == null) {
            return;
        }

        current.forgetConnection(connection);
    }

    private static boolean isPrivileged(UdpConnection connection) {
        Role role = connection.getRole();
        if (role == null) {
            return false;
        }
        if (role.hasCapability(Capability.SeesInvisiblePlayers)
                || role.hasCapability(Capability.SeeWorldMap)) {
            return true;
        }

        String name = role.getName();
        return name != null
                && (ADMIN_ROLE.equalsIgnoreCase(name.trim())
                || OBSERVER_ROLE.equalsIgnoreCase(name.trim()));
    }

    private static int extraInfoSignature(IsoPlayer player, boolean forced) {
        Role role = player.getRole();
        String roleName = role == null ? "" : role.getName();
        int capabilities = role == null || role.getCapabilities() == null
                ? 0
                : role.getCapabilities().hashCode();
        return Objects.hash(
                player.getOnlineID(),
                forced,
                roleName,
                capabilities,
                player.isShowAdminTag(),
                player.isZombiesDontAttack(),
                player.isGodMod(),
                player.isInvisible(),
                player.isUnlimitedEndurance(),
                player.isUnlimitedAmmo(),
                player.isKnowAllRecipes(),
                player.isUnlimitedCarry(),
                player.isBuildCheat(),
                player.isFarmingCheat(),
                player.isFishingCheat(),
                player.isHealthCheat(),
                player.isMechanicsCheat(),
                player.isMovablesCheat(),
                player.isFastMoveCheat(),
                player.isTimedActionInstantCheat(),
                player.isNoClip(),
                player.canSeeAll(),
                player.canHearAll(),
                player.isCanUseBrushTool(),
                player.canUseLootZed(),
                player.canUseLootLog(),
                player.isAnimalCheat(),
                player.isAnimalExtraValuesCheat(),
                player.isAlwaysDayCheat(),
                player.canUseDebugContextMenu()
        );
    }

    private static String safeUserName(UdpConnection connection) {
        if (connection == null) {
            return "unknown";
        }

        try {
            String username = connection.getUserName();
            return username == null || username.isBlank() ? "unknown" : username;
        } catch (RuntimeException exception) {
            return "unknown";
        }
    }
}
