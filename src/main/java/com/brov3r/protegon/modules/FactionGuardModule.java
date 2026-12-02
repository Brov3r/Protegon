package com.brov3r.protegon.modules;

import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.Capability;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;

/**
 * Blocks faction creation performed in the name of another online player.
 *
 * <p>Vanilla {@code FactionCreatePacket#processServer} trusts the {@code username}
 * carried in the packet. A client can therefore create a faction owned by any online
 * player. The policy accepts the packet only when the username belongs to the sending
 * connection; roles with {@link Capability#FactionCheat} keep the vanilla ability to
 * create factions for others.</p>
 */
public class FactionGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(FactionGuardModule.class);
    private static final String CONFIG_SECTION = "factionGuard";

    private static volatile FactionGuardModule active;

    /**
     * Creates the faction creation policy descriptor.
     */
    public FactionGuardModule() {
        super(CONFIG_SECTION, "Faction Guard",
                "Blocking faction creation in the name of another player");
    }

    /**
     * Makes this policy reachable from the faction creation mixin.
     */
    @Override
    public void onEnable() {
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
    }

    /**
     * Checks whether the pending faction creation must be cancelled.
     *
     * <p>A punishment of {@link PunishType#NOTHING} or {@link PunishType#LOGGING} leaves
     * the action intact; a kick or ban cancels it.</p>
     *
     * @param username   account name carried by the packet
     * @param connection connection that sent the packet
     * @return {@code true} when vanilla must not process the faction creation
     */
    public static boolean shouldCancel(String username, UdpConnection connection) {
        FactionGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        return module.shouldCancelForConnection(username, connection);
    }

    /**
     * Checks whether a packet tries to create a faction for an unrelated account.
     *
     * @param username            account name carried by the packet
     * @param belongsToConnection whether the connection owns that exact username
     * @param hasFactionCheat     whether the sender's role may manage other players' factions
     * @return {@code true} when the packet is not authorized by the connection
     */
    static boolean isUnauthorizedCreate(
            String username,
            boolean belongsToConnection,
            boolean hasFactionCheat
    ) {
        return username != null
                && !username.isBlank()
                && !belongsToConnection
                && !hasFactionCheat;
    }

    private boolean shouldCancelForConnection(String username, UdpConnection connection) {
        if (connection == null) {
            return false;
        }

        boolean belongsToConnection = connection.hasPlayer(username);
        boolean hasFactionCheat = hasFactionCheat(connection);
        if (!isUnauthorizedCreate(username, belongsToConnection, hasFactionCheat)) {
            return false;
        }

        IsoPlayer player = primaryPlayer(connection);
        if (player == null) {
            LOGGER.debug("Faction policy skipped: connection '{}' has no primary player",
                    connection.getUserName());
            return false;
        }

        if (ModuleUtils.isExempt(getConfigName(), player)) {
            return false;
        }

        LOGGER.debug("Faction creation for '{}' sent by '{}'", username, connection.getUserName());
        int punishment = ModuleUtils.punishPlayer(getConfigName(), connection, player);
        return punishment >= PunishType.KICK.ordinal();
    }

    private static boolean hasFactionCheat(UdpConnection connection) {
        return connection.getRole() != null
                && connection.getRole().hasCapability(Capability.FactionCheat);
    }

    private static IsoPlayer primaryPlayer(UdpConnection connection) {
        String primaryName = connection.getUserName();
        if (primaryName == null || primaryName.isBlank()) {
            return null;
        }

        for (IsoPlayer player : connection.players) {
            if (player != null && primaryName.equals(player.getUsername())) {
                return player;
            }
        }
        return null;
    }
}
