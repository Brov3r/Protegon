package com.brov3r.protegon.utils;

import com.avrix.api.permissions.PermissionsManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;

import java.util.Locale;

/**
 * Avrix API permission nodes used by Protegon exemptions.
 *
 * <p>The global node bypasses every policy. A module node bypasses only that policy and
 * is checked in addition to the existing username and role exemptions. Nothing is
 * granted by default: a node has an effect only when an administrator grants it through
 * {@code plugins/avrix-api/permissions.yml} or the Avrix API.</p>
 */
public final class PermissionUtils {
    /**
     * Permission that bypasses every Protegon policy.
     */
    public static final String GLOBAL_BYPASS_PERMISSION = "protegon.bypass";

    private static final Logger LOGGER = LoggerFactory.getLogger(PermissionUtils.class);
    private static final String MODULE_PERMISSION_PREFIX = "protegon.";
    private static final String MODULE_PERMISSION_SUFFIX = ".bypass";

    /**
     * Prevents instantiation of the static utility class.
     *
     * @throws UnsupportedOperationException always
     */
    private PermissionUtils() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Returns the permission that bypasses a single policy.
     *
     * @param moduleName configuration section of the policy
     * @return module permission node, or the global node when the module name is blank
     */
    public static String moduleBypassPermission(String moduleName) {
        if (moduleName == null || moduleName.isBlank()) {
            return GLOBAL_BYPASS_PERMISSION;
        }

        return MODULE_PERMISSION_PREFIX
                + moduleName.strip().toLowerCase(Locale.ROOT)
                + MODULE_PERMISSION_SUFFIX;
    }

    /**
     * Checks whether a player has the global Protegon bypass permission.
     *
     * @param player player to check
     * @return {@code true} when the permission is explicitly granted
     */
    public static boolean hasGlobalBypass(IsoPlayer player) {
        return hasPermission(player, GLOBAL_BYPASS_PERMISSION);
    }

    /**
     * Checks whether a connection's account has the global Protegon bypass permission.
     *
     * <p>This overload is used before a player slot exists, for example during the
     * initial character creation packet.</p>
     *
     * @param connection connection whose account is checked
     * @return {@code true} when the permission is explicitly granted
     */
    public static boolean hasGlobalBypass(UdpConnection connection) {
        return hasPermission(connection, GLOBAL_BYPASS_PERMISSION);
    }

    /**
     * Checks whether a player has the bypass permission of one policy.
     *
     * @param player     player to check
     * @param moduleName configuration section of the policy
     * @return {@code true} when the module permission is explicitly granted
     */
    public static boolean hasModuleBypass(IsoPlayer player, String moduleName) {
        return hasPermission(player, moduleBypassPermission(moduleName));
    }

    /**
     * Checks whether a connection's account has the bypass permission of one policy.
     *
     * @param connection connection whose account is checked
     * @param moduleName configuration section of the policy
     * @return {@code true} when the module permission is explicitly granted
     */
    public static boolean hasModuleBypass(UdpConnection connection, String moduleName) {
        return hasPermission(connection, moduleBypassPermission(moduleName));
    }

    private static boolean hasPermission(IsoPlayer player, String permissionNode) {
        if (player == null || permissionNode == null || permissionNode.isBlank()) {
            return false;
        }

        try {
            return PermissionsManager.hasPermission(player, permissionNode);
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to evaluate permission '{}' for '{}': {}",
                    permissionNode, player.getUsername(), exception.getMessage());
            return false;
        }
    }

    private static boolean hasPermission(UdpConnection connection, String permissionNode) {
        if (connection == null || permissionNode == null || permissionNode.isBlank()) {
            return false;
        }

        try {
            return PermissionsManager.hasPermission(connection, permissionNode);
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to evaluate permission '{}' for '{}': {}",
                    permissionNode, connection.getUserName(), exception.getMessage());
            return false;
        }
    }
}
