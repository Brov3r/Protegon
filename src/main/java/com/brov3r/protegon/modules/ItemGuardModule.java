package com.brov3r.protegon.modules;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;

/**
 * Blocks item transactions that carry a client-supplied {@code extra} option.
 *
 * <p>Vanilla never sends {@code extra} on the server path. A non-empty value makes
 * {@code Transaction#update} replace the source item with a newly created item of that
 * type, so a client could turn one item into any other item in the same container. The
 * policy is triggered only for non-empty values; ordinary transactions are untouched.
 * Servers running mods that intentionally use this field can set
 * {@code itemGuard.allowExtra} or grant {@code protegon.itemguard.bypass}.</p>
 */
public class ItemGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(ItemGuardModule.class);
    private static final String CONFIG_SECTION = "itemGuard";

    private static volatile ItemGuardModule active;

    /**
     * Creates the item transaction policy descriptor.
     */
    public ItemGuardModule() {
        super(CONFIG_SECTION, "Item Guard",
                "Blocking item transactions that carry a forged extra option");
    }

    /**
     * Makes this policy reachable from the item transaction mixin.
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
     * Checks whether the pending item transaction must be cancelled.
     *
     * <p>A punishment of {@link PunishType#NOTHING} or {@link PunishType#LOGGING} leaves
     * the action intact; a kick or ban cancels it.</p>
     *
     * @param extra      client-supplied transaction option, or {@code null}
     * @param player     player that owns the affected inventory
     * @param connection connection that sent the transaction
     * @return {@code true} when vanilla must not process the transaction
     */
    public static boolean shouldCancel(String extra, IsoPlayer player, UdpConnection connection) {
        ItemGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        return module.shouldCancelForPlayer(extra, player, connection);
    }

    /**
     * Checks whether a non-empty extra option must be rejected under the current settings.
     *
     * @param extra      transaction option, or {@code null}
     * @param allowExtra whether the server explicitly allows mods to use the option
     * @return {@code true} when the option is non-empty and not allowed
     */
    static boolean isForbiddenExtra(String extra, boolean allowExtra) {
        return !allowExtra && extra != null && !extra.isEmpty();
    }

    private boolean shouldCancelForPlayer(String extra, IsoPlayer player, UdpConnection connection) {
        if (player == null || connection == null) {
            return false;
        }

        if (!isForbiddenExtra(extra, isExtraAllowed())) {
            return false;
        }

        if (ModuleUtils.isExempt(getConfigName(), player)) {
            return false;
        }

        LOGGER.debug("Item transaction with extra '{}' from '{}'", extra, player.getUsername());
        int punishment = ModuleUtils.punishPlayer(getConfigName(), connection, player);
        return punishment >= PunishType.KICK.ordinal();
    }

    private boolean isExtraAllowed() {
        return Main.getConfig().node(CONFIG_SECTION, "allowExtra").getBoolean(false);
    }
}
