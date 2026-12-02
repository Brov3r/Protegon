package com.brov3r.protegon.utils;

import com.avrix.api.utils.ChatMessageUtils;
import com.avrix.api.utils.ModerationActionUtils;
import com.avrix.api.utils.PlayerLookupUtils;
import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;

/**
 * Shared helpers for applying policy punishments and checking exemptions.
 */
public final class ModuleUtils {
    private static final Logger LOGGER = LoggerFactory.getLogger(ModuleUtils.class);

    /**
     * Prevents instantiation of the static utility class.
     *
     * @throws UnsupportedOperationException always
     */
    private ModuleUtils() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Applies the configured punishment for a policy using the connection's account.
     *
     * <p>This overload is intended for checks that have no reliable player slot, such as
     * client-command or packet policies. It resolves the account name reported by the
     * connection and refuses to act unless that account is still online on the same
     * connection. It never picks an arbitrary splitscreen character.</p>
     *
     * @param moduleName configuration section of the triggered policy
     * @param connection connection that triggered the policy
     * @return applied {@link PunishType} ordinal, or {@link PunishType#NOTHING} when no
     *         punishment was applied
     */
    public static int punishPlayer(String moduleName, UdpConnection connection) {
        if (connection == null || !connection.isFullyConnected()) {
            return PunishType.NOTHING.ordinal();
        }

        String accountName = connection.getUserName();
        if (accountName == null || accountName.isBlank()) {
            LOGGER.debug("Skipping '{}' punishment: connection has no account name", moduleName);
            return PunishType.NOTHING.ordinal();
        }

        IsoPlayer accountPlayer = PlayerLookupUtils.getPlayerByUsername(accountName).orElse(null);
        if (accountPlayer == null) {
            LOGGER.debug("Skipping '{}' punishment: account '{}' is not online", moduleName, accountName);
            return PunishType.NOTHING.ordinal();
        }

        return punishPlayer(moduleName, connection, accountPlayer);
    }

    /**
     * Applies the configured punishment to a known player slot.
     *
     * <p>The player must belong to the supplied connection and must still be the current
     * online instance for its username. This prevents stale or splitscreen players from
     * being blamed for another slot's action.</p>
     *
     * @param moduleName configuration section of the triggered policy
     * @param connection connection that triggered the policy
     * @param player     specific player slot responsible for the action
     * @return applied {@link PunishType} ordinal, or {@link PunishType#NOTHING} when no
     *         punishment was applied
     */
    public static int punishPlayer(String moduleName, UdpConnection connection, IsoPlayer player) {
        if (connection == null || player == null || !connection.isFullyConnected()) {
            return PunishType.NOTHING.ordinal();
        }

        if (!connection.hasPlayer(player)) {
            LOGGER.debug("Skipping '{}' punishment: player is not owned by the connection", moduleName);
            return PunishType.NOTHING.ordinal();
        }

        String username = player.getUsername();
        if (username == null || username.isBlank()) {
            return PunishType.NOTHING.ordinal();
        }

        IsoPlayer currentPlayer = PlayerLookupUtils.getPlayerByUsername(username).orElse(null);
        UdpConnection currentConnection = currentPlayer == null
                ? null
                : PlayerLookupUtils.getConnection(currentPlayer).orElse(null);

        if (currentPlayer != player || currentConnection != connection) {
            LOGGER.debug("Skipping '{}' punishment for '{}': session is no longer current",
                    moduleName, username);
            return PunishType.NOTHING.ordinal();
        }

        return applyPunishment(moduleName, connection, player);
    }

    /**
     * Checks whether a player is exempt from one anti-cheat policy.
     *
     * <p>The global {@code protegon.bypass} permission exempts the player from every
     * policy. The module permission {@code protegon.<module>.bypass} exempts the player
     * from that policy only. Both are evaluated through the Avrix API and are inactive
     * until explicitly granted. The configured {@code general.bypassUsernames} and
     * {@code general.bypassRoles} lists are also honoured, with the legacy
     * {@code whiteListUsername} and {@code whiteListGroup} keys used as fallbacks.
     * Username and role comparisons ignore case and surrounding whitespace.</p>
     *
     * @param moduleName configuration section of the policy, or {@code null} for a global check
     * @param player     player to check
     * @return {@code true} when the player must not be checked or punished by the policy
     */
    public static boolean isExempt(String moduleName, IsoPlayer player) {
        if (player == null) {
            return false;
        }

        if (PermissionUtils.hasGlobalBypass(player)) {
            LOGGER.debug("Player '{}' is exempt through {}", player.getUsername(),
                    PermissionUtils.GLOBAL_BYPASS_PERMISSION);
            return true;
        }

        if (moduleName != null && !moduleName.isBlank()
                && PermissionUtils.hasModuleBypass(player, moduleName)) {
            LOGGER.debug("Player '{}' is exempt from '{}' through {}", player.getUsername(),
                    moduleName, PermissionUtils.moduleBypassPermission(moduleName));
            return true;
        }

        String role = player.getRole() == null ? "none" : player.getRole().getName();
        return isListedExempt(player.getUsername(), role);
    }

    /**
     * Checks whether a connection is exempt from one anti-cheat policy.
     *
     * <p>This overload mirrors {@link #isExempt(String, IsoPlayer)} for checks that run
     * before a player slot exists, such as the initial character creation packet. It
     * evaluates the same permissions and bypass lists against the connection account.</p>
     *
     * @param moduleName configuration section of the policy, or {@code null} for a global check
     * @param connection connection whose account is checked
     * @return {@code true} when the account must not be checked or punished by the policy
     */
    public static boolean isExempt(String moduleName, UdpConnection connection) {
        if (connection == null) {
            return false;
        }

        if (PermissionUtils.hasGlobalBypass(connection)) {
            LOGGER.debug("Connection '{}' is exempt through {}", connection.getUserName(),
                    PermissionUtils.GLOBAL_BYPASS_PERMISSION);
            return true;
        }

        if (moduleName != null && !moduleName.isBlank()
                && PermissionUtils.hasModuleBypass(connection, moduleName)) {
            LOGGER.debug("Connection '{}' is exempt from '{}' through {}", connection.getUserName(),
                    moduleName, PermissionUtils.moduleBypassPermission(moduleName));
            return true;
        }

        String role = connection.getRole() == null ? "none" : connection.getRole().getName();
        return isListedExempt(connection.getUserName(), role);
    }

    private static boolean isListedExempt(String username, String role) {
        for (String allowedUsername : ConfigUtils.getStringList(
                "general", "bypassUsernames", "whiteListUsername")) {
            if (allowedUsername != null && allowedUsername.trim().equalsIgnoreCase(username)) {
                return true;
            }
        }

        for (String allowedGroup : ConfigUtils.getStringList(
                "general", "bypassRoles", "whiteListGroup")) {
            if (allowedGroup != null && allowedGroup.trim().equalsIgnoreCase(role)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether a player is globally exempt from anti-cheat policies.
     *
     * <p>This check honours the username and role lists and the global
     * {@code protegon.bypass} permission, but ignores module-specific permissions. Use
     * {@link #isExempt(String, IsoPlayer)} with the policy section to include them.</p>
     *
     * @param player player to check
     * @return {@code true} when the player is exempt from every policy
     */
    public static boolean isPlayerHasRights(IsoPlayer player) {
        return isExempt(null, player);
    }

    private static int applyPunishment(String moduleName, UdpConnection connection, IsoPlayer player) {
        if (!Main.getConfig().node(moduleName, "isEnable").getBoolean(false)) {
            return PunishType.NOTHING.ordinal();
        }

        if (isExempt(moduleName, player)) {
            LOGGER.debug("Skipping punishment for exempt player '{}'", player.getUsername());
            return PunishType.NOTHING.ordinal();
        }

        int punishType = normalizePunishType(Main.getConfig()
                .node(moduleName, "punishType")
                .getInt(PunishType.NOTHING.ordinal()));
        String reason = Main.getConfig()
                .node(moduleName, "punishText")
                .getString("Anti-cheat violation: " + moduleName);

        if (punishType == PunishType.NOTHING.ordinal()) {
            return PunishType.NOTHING.ordinal();
        }

        String username = player.getUsername();
        String ip = connection.getIP();
        long steamId = connection.getSteamId();

        LOGGER.warn("Anti-cheat violation by player '{}' (IP: {}, SteamID: {}): {}",
                username, ip, steamId == 0L ? "unknown" : Long.toUnsignedString(steamId), reason);

        if (punishType == PunishType.LOGGING.ordinal()) {
            return PunishType.LOGGING.ordinal();
        }

        boolean notificationEnabled = ModerationNotifier.isEnabled();
        if (notificationEnabled) {
            ModerationNotifier.beginProtegonPunishment();
        }

        boolean applied;
        try {
            applied = punishType == PunishType.KICK.ordinal()
                    ? ModerationActionUtils.kickPlayer(player, reason)
                    : applyBan(username, ip, steamId, reason);
        } finally {
            if (notificationEnabled) {
                ModerationNotifier.endProtegonPunishment();
            }
        }

        if (!applied) {
            LOGGER.warn("Could not apply punishment {} to '{}'", PunishType.values()[punishType], username);
            return PunishType.NOTHING.ordinal();
        }

        ChatMessageUtils.sendAdminMessage("[Protegon] %s: %s (%s)"
                .formatted(punishType == PunishType.KICK.ordinal() ? "Kicked" : "Banned", username, reason));

        return punishType;
    }

    private static boolean applyBan(
            String username,
            String ip,
            long steamId,
            String reason
    ) {
        ModerationActionUtils.ModerationResult result = ModerationActionUtils.banPlayer(username, reason);
        if (!result.success()) {
            LOGGER.warn("Failed to ban '{}': {}", username, result.message());
            return false;
        }

        if (ConfigUtils.getBoolean("general", "banIpOnBan", "isBanIpEnable", false)
                && ip != null && !ip.isBlank()) {
            ModerationActionUtils.banIp(ip, reason);
        }

        if (ConfigUtils.getBoolean("general", "banSteamIdOnBan", "isBanSteamIdEnable", false)
                && steamId != 0L) {
            ModerationActionUtils.banSteamId(Long.toUnsignedString(steamId), reason);
        }

        return true;
    }

    private static int normalizePunishType(int value) {
        return value >= PunishType.NOTHING.ordinal() && value <= PunishType.BAN.ordinal()
                ? value
                : PunishType.NOTHING.ordinal();
    }
}
