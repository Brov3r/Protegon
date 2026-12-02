package com.brov3r.protegon.modules;

import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;

/**
 * Guards the {@code event.thunder} client command.
 *
 * <p>Project Zomboid handles this command without checking a role capability, unlike its
 * fire and vehicle cheat commands. The command is decoded by {@code GameServer} before
 * the Lua dispatch, so this policy receives the exact sending player even on a
 * splitscreen connection. A punishment of {@link PunishType#NOTHING} or
 * {@link PunishType#LOGGING} leaves the dispatch intact; a kick or ban cancels it.</p>
 */
public class ThunderModule extends Module {
    private static final String CONFIG_SECTION = "thunder";

    private static volatile ThunderModule active;

    /**
     * Creates the thunder policy descriptor.
     */
    public ThunderModule() {
        super(CONFIG_SECTION, "Thunder", "Blocking cheat commands with a thunder");
    }

    /**
     * Makes this policy reachable from the client-command mixin.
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
     * Checks whether a decoded client command must be prevented from reaching Lua.
     *
     * @param module     decoded command module
     * @param command    decoded command name
     * @param player     decoded sending player
     * @param connection connection that owns the sending player
     * @return {@code true} when the Lua dispatch must be skipped
     */
    public static boolean shouldCancel(
            String module,
            String command,
            IsoPlayer player,
            UdpConnection connection
    ) {
        ThunderModule thunder = active;
        if (thunder == null || !thunder.isEnabled()) {
            return false;
        }

        return thunder.shouldCancelForPlayer(module, command, player, connection);
    }

    private boolean shouldCancelForPlayer(
            String module,
            String command,
            IsoPlayer player,
            UdpConnection connection
    ) {
        if (player == null || connection == null
                || !"event".equals(module) || !"thunder".equals(command)) {
            return false;
        }

        if (ModuleUtils.isExempt(getConfigName(), player)) {
            return false;
        }

        int punishment = ModuleUtils.punishPlayer(getConfigName(), connection, player);
        return punishment >= PunishType.KICK.ordinal();
    }
}
