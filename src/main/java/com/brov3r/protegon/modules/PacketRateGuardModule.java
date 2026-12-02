package com.brov3r.protegon.modules;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.configurate.ConfigurationNode;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Enforces a server-side token-bucket limit on incoming packets.
 *
 * <p>Vanilla tracks a per-type packet rate but only logs the result. This policy applies a
 * global bucket per connection plus optional per-type buckets. Excess packets are dropped
 * when configured, violations are counted in a sliding window, and repeated violations can
 * escalate to the configured kick or ban. Login, loading, checksum, and time-sync packets
 * are never blocked.</p>
 */
public class PacketRateGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(PacketRateGuardModule.class);
    private static final String CONFIG_SECTION = "packetRateGuard";
    private static final int DEFAULT_GLOBAL_PER_SECOND = 400;
    private static final int DEFAULT_GLOBAL_BURST = 800;
    private static final int DEFAULT_VIOLATIONS_BEFORE_PUNISH = 5;
    private static final int DEFAULT_VIOLATION_WINDOW_SECONDS = 10;
    private static final long LOG_THROTTLE_MILLIS = 1000L;

    private static final Set<String> EXEMPT_PACKET_TYPES = Set.of(
            "Login",
            "LoginQueueRequest",
            "LoginQueueDone",
            "ConnectCoop",
            "Checksum",
            "GoogleAuth",
            "GoogleAuthKey",
            "GoogleAuthRequest",
            "PlayerConnect",
            "CreatePlayer",
            "RequestData",
            "PlayerDataRequest",
            "PlayerUpdateReliable",
            "PlayerUpdateUnreliable",
            "LoadPlayerProfile",
            "ConnectedPlayer",
            "ConnectedCoop",
            "Ping",
            "TimeSync"
    );

    private static volatile PacketRateGuardModule active;
    private PacketRateGuardPolicy<UdpConnection> policy;

    /**
     * Creates the packet rate policy descriptor.
     */
    public PacketRateGuardModule() {
        super(CONFIG_SECTION, "Packet Rate Guard",
                "Server-side per-connection and per-type packet rate limiting");
    }

    /**
     * Builds the limiter from the current configuration and makes it reachable from the mixin.
     */
    @Override
    public void onEnable() {
        policy = createPolicy();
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
        policy = null;
    }

    /**
     * Checks whether the pending packet must be cancelled by the packet rate guard.
     *
     * <p>Missing inputs, a disabled module, and any unexpected runtime failure fail open so
     * vanilla keeps processing the packet. This method runs at the head of
     * {@code PacketTypes.PacketType#onServerPacket}.</p>
     *
     * @param connection connection that sent the packet
     * @param packetType native packet type
     * @return {@code true} when the packet must not be processed
     */
    public static boolean shouldCancel(
            UdpConnection connection,
            PacketTypes.PacketType packetType
    ) {
        if (connection == null || packetType == null) {
            return false;
        }

        PacketRateGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        try {
            return module.evaluate(connection, packetType);
        } catch (RuntimeException exception) {
            LOGGER.warn("Packet rate guard failed for '{}'; allowing the packet",
                    safeUserName(connection), exception);
            return false;
        }
    }

    /**
     * Checks whether a packet type is exempt from rate limiting.
     *
     * @param packetTypeName exact {@link PacketTypes.PacketType} enum name
     * @return {@code true} for login, loading, checksum, ping, and time-sync packets
     */
    public static boolean isExemptPacketType(String packetTypeName) {
        return packetTypeName != null && EXEMPT_PACKET_TYPES.contains(packetTypeName);
    }

    private boolean evaluate(UdpConnection connection, PacketTypes.PacketType packetType) {
        PacketRateGuardPolicy<UdpConnection> current = policy;
        if (current == null) {
            return false;
        }

        String typeName = packetType.name();
        if (isExemptPacketType(typeName)) {
            return false;
        }

        long now = System.currentTimeMillis();
        boolean exempt = ModuleUtils.isExempt(getConfigName(), connection);
        PacketRateGuardPolicy.Outcome outcome = current.evaluate(
                connection, typeName, now, exempt);
        if (!outcome.isViolation()) {
            return false;
        }

        int punishType = configuredPunishType();
        boolean punish = outcome.isPunish() && punishType >= PunishType.KICK.ordinal();
        logViolation(current, connection, typeName, outcome, now, punishType, punish);
        if (punish) {
            punishPlayer(connection, typeName);
        }

        return outcome.isDrop();
    }

    private static void logViolation(
            PacketRateGuardPolicy<UdpConnection> policy,
            UdpConnection connection,
            String typeName,
            PacketRateGuardPolicy.Outcome outcome,
            long now,
            int punishType,
            boolean punish
    ) {
        if (!policy.shouldLog(connection, now, LOG_THROTTLE_MILLIS)) {
            return;
        }

        String username = safeUserName(connection);
        if (punish) {
            LOGGER.warn("Packet rate limit exceeded by '{}' on {}; applying {}",
                    username, typeName, PunishType.values()[punishType]);
        } else {
            LOGGER.debug("Packet rate limit exceeded by '{}' on {} ({})",
                    username, typeName, outcome);
        }
    }

    private void punishPlayer(UdpConnection connection, String typeName) {
        IsoPlayer player = primaryPlayer(connection);
        if (player == null) {
            LOGGER.debug("Packet rate limit exceeded by '{}' on {}, but no player is available yet",
                    safeUserName(connection), typeName);
            return;
        }

        int applied = ModuleUtils.punishPlayer(getConfigName(), connection, player);
        if (applied == PunishType.NOTHING.ordinal()) {
            LOGGER.debug("Packet rate punishment was not applied to '{}'", player.getUsername());
        }
    }

    private static PacketRateGuardPolicy<UdpConnection> createPolicy() {
        ConfigurationNode section = Main.getConfig().node(CONFIG_SECTION);
        int globalPerSecond = section.node("globalPerSecond").getInt(DEFAULT_GLOBAL_PER_SECOND);
        int globalBurst = section.node("globalBurst").getInt(DEFAULT_GLOBAL_BURST);
        boolean blockOnExceed = section.node("blockOnExceed").getBoolean(true);
        int violationsBeforePunish = section.node("violationsBeforePunish")
                .getInt(DEFAULT_VIOLATIONS_BEFORE_PUNISH);
        int violationWindowSeconds = section.node("violationWindowSeconds")
                .getInt(DEFAULT_VIOLATION_WINDOW_SECONDS);

        Map<String, Integer> overrides = new HashMap<>();
        ConfigurationNode overridesNode = section.node("overrides");
        for (Map.Entry<Object, ? extends ConfigurationNode> entry
                : overridesNode.childrenMap().entrySet()) {
            String name = String.valueOf(entry.getKey());
            int perSecond = entry.getValue().getInt(0);
            if (perSecond > 0) {
                overrides.put(name, perSecond);
            }
        }

        return new PacketRateGuardPolicy<>(
                globalPerSecond,
                globalBurst,
                blockOnExceed,
                violationsBeforePunish,
                violationWindowSeconds,
                overrides
        );
    }

    private static IsoPlayer primaryPlayer(UdpConnection connection) {
        String primaryName = connection.getUserName();
        if (primaryName == null || primaryName.isBlank() || connection.players == null) {
            return null;
        }

        for (IsoPlayer player : connection.players) {
            if (player != null && primaryName.equals(player.getUsername())) {
                return player;
            }
        }
        return null;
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

    private int configuredPunishType() {
        int configured = Main.getConfig()
                .node(getConfigName(), "punishType")
                .getInt(PunishType.NOTHING.ordinal());
        return Math.max(
                PunishType.NOTHING.ordinal(),
                Math.min(PunishType.BAN.ordinal(), configured)
        );
    }
}
