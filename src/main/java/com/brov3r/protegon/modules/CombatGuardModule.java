package com.brov3r.protegon.modules;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;
import zombie.inventory.InventoryItem;
import zombie.inventory.types.HandWeapon;
import zombie.network.fields.hit.Hit;
import zombie.network.fields.hit.Player;
import zombie.network.packets.hit.PlayerHit;
import zombie.network.packets.hit.PlayerHitPlayerPacket;
import zombie.network.packets.hit.PlayerHitVehiclePacket;
import zombie.network.packets.hit.PlayerHitZombiePacket;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Guards the combat fields that vanilla hit anti-cheats do not validate.
 *
 * <p>Vanilla {@code HitWeapon} already rejects hits beyond the weapon range, missing
 * ammunition, and a coarse attack rate. This policy covers the remaining client-supplied
 * values: the weapon must be held rather than merely present in the inventory, the
 * weapon must not be broken, one target packet cannot carry an unreasonable number of
 * hits, zombie damage must fit the weapon, aim-at-floor attacks require a prone target
 * in PvP, and vehicle hits must be within the weapon range. A punishment of
 * {@link PunishType#NOTHING} or {@link PunishType#LOGGING} leaves the hit intact; a kick
 * or ban cancels the whole hit packet.</p>
 */
public class CombatGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(CombatGuardModule.class);
    private static final String CONFIG_SECTION = "combatGuard";
    private static final int DEFAULT_MAX_HITS_PER_PACKET = 16;
    private static final double DEFAULT_MAX_ZOMBIE_DAMAGE_MULTIPLIER = 3.0d;
    private static final double DEFAULT_MAX_ZOMBIE_DAMAGE_FLAT = 10.0d;
    private static final double DEFAULT_MAX_VEHICLE_RANGE_TOLERANCE = 2.0d;
    private static final int AIM_AT_FLOOR_FLAG = 1;
    private static final String HIT_ENTRY_CLASS =
            "zombie.network.packets.hit.PlayerHitPacket$Packet";

    private static final Method PLAYER_HIT_ACCESSOR = playerHitAccessor();
    private static final Field HITS_FIELD = declaredField(PlayerHit.class, "hits");
    private static final Field HIT_DAMAGE_FIELD = declaredField(Hit.class, "hitDamage");
    private static final Field PLAYER_FLAGS_FIELD = declaredField(Player.class, "playerFlags");

    private static volatile CombatGuardModule active;

    /**
     * Reasons a combat packet is rejected by the guard.
     */
    private enum Violation {
        WEAPON_NOT_EQUIPPED,
        WEAPON_BROKEN,
        HIT_COUNT,
        ZOMBIE_DAMAGE,
        AIM_AT_FLOOR,
        VEHICLE_RANGE
    }

    /**
     * Creates the combat policy descriptor.
     */
    public CombatGuardModule() {
        super(CONFIG_SECTION, "Combat Guard",
                "Validating equipped weapons, hit counts, zombie damage, and vehicle range");
    }

    /**
     * Makes this policy reachable from the hit packet mixin.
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
     * Checks whether the pending hit packet must be cancelled.
     *
     * <p>The mixin calls this at the head of {@code PlayerHitPacket#processServer}, after
     * the packet framework resolved the attacker, the weapon, and the per-target entries.
     * Missing or malformed data fails open so vanilla remains responsible for it.</p>
     *
     * @param player     attacker resolved from the packet, or {@code null}
     * @param weapon     attacking weapon resolved from the packet, or {@code null}
     * @param packets    per-target hit entries, or {@code null}
     * @param connection connection that sent the packet, or {@code null}
     * @return {@code true} when vanilla must not process the hit packet
     */
    public static boolean shouldCancel(
            IsoPlayer player,
            HandWeapon weapon,
            List<?> packets,
            UdpConnection connection
    ) {
        CombatGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        if (player == null || weapon == null || connection == null || packets == null || packets.isEmpty()) {
            return false;
        }

        return module.shouldCancelForPlayer(player, weapon, packets, connection);
    }

    private boolean shouldCancelForPlayer(
            IsoPlayer player,
            HandWeapon weapon,
            List<?> packets,
            UdpConnection connection
    ) {
        if (ModuleUtils.isExempt(getConfigName(), player)) {
            return false;
        }

        Violation violation = findViolation(player, weapon, packets);
        if (violation == null) {
            return false;
        }

        LOGGER.debug("Combat packet from '{}' rejected: {}", player.getUsername(), violation);
        int configuredPunishment = configuredPunishType();
        int appliedPunishment = ModuleUtils.punishPlayer(getConfigName(), connection, player);
        return CombatGuardValidator.shouldCancelForPunishment(configuredPunishment)
                || CombatGuardValidator.shouldCancelForPunishment(appliedPunishment);
    }

    private Violation findViolation(IsoPlayer player, HandWeapon weapon, List<?> packets) {
        boolean bareHands = isBareHands(player, weapon);

        if (isRequireEquippedWeapon()
                && !CombatGuardValidator.isWeaponEquipped(
                        weapon.getID(),
                        handItemId(player.getPrimaryHandItem()),
                        handItemId(player.getSecondaryHandItem()),
                        bareHandsId(player))) {
            return Violation.WEAPON_NOT_EQUIPPED;
        }

        if (isRequirePositiveCondition()
                && !CombatGuardValidator.isConditionPositive(bareHands, weapon.getCondition())) {
            return Violation.WEAPON_BROKEN;
        }

        int maxHits = maxHitsPerPacket();
        double damageMultiplier = maxZombieDamageMultiplier();
        double damageFlat = maxZombieDamageFlat();
        double vehicleTolerance = maxVehicleRangeTolerance();

        for (Object entry : packets) {
            PlayerHit playerHit = resolvePlayerHit(entry);
            if (playerHit == null) {
                continue;
            }

            if (!CombatGuardValidator.isHitCountAllowed(playerHit.getHitCount(), maxHits)) {
                return Violation.HIT_COUNT;
            }

            if (playerHit instanceof PlayerHitZombiePacket) {
                if (!isZombieDamageAllowed(playerHit, weapon, damageMultiplier, damageFlat)) {
                    return Violation.ZOMBIE_DAMAGE;
                }
            } else if (playerHit instanceof PlayerHitPlayerPacket playerHitPacket) {
                if (isBlockAimAtFloorWithoutProne()
                        && !isAimAtFloorAllowed(playerHitPacket)) {
                    return Violation.AIM_AT_FLOOR;
                }
            } else if (playerHit instanceof PlayerHitVehiclePacket) {
                if (!CombatGuardValidator.isVehicleRangeAllowed(
                        playerHit.getDistance(),
                        weapon.getMaxRange(player),
                        vehicleTolerance)) {
                    return Violation.VEHICLE_RANGE;
                }
            }
        }

        return null;
    }

    private boolean isZombieDamageAllowed(
            PlayerHit playerHit,
            HandWeapon weapon,
            double multiplier,
            double flat
    ) {
        if (HITS_FIELD == null || HIT_DAMAGE_FIELD == null) {
            return true;
        }

        List<?> hits = readList(HITS_FIELD, playerHit);
        if (hits == null) {
            return true;
        }

        for (Object hit : hits) {
            Float hitDamage = readFloat(HIT_DAMAGE_FIELD, hit);
            if (hitDamage != null && !CombatGuardValidator.isZombieDamageAllowed(
                    hitDamage, weapon.getMaxDamage(), multiplier, flat)) {
                return false;
            }
        }

        return true;
    }

    private static boolean isAimAtFloorAllowed(PlayerHitPlayerPacket playerHit) {
        Integer flags = readInt(PLAYER_FLAGS_FIELD, playerHit);
        if (flags == null) {
            return true;
        }

        boolean aimAtFloor = (flags & AIM_AT_FLOOR_FLAG) != 0;
        if (!aimAtFloor) {
            return true;
        }

        Player targetField = playerHit.target;
        IsoPlayer target = targetField == null ? null : targetField.getPlayer();
        if (target == null) {
            return true;
        }

        return CombatGuardValidator.isAimAtFloorAllowed(true, target.isProne());
    }

    private static boolean isBareHands(IsoPlayer player, HandWeapon weapon) {
        return player.bareHands != null && weapon.getID() == player.bareHands.getID();
    }

    private static Integer bareHandsId(IsoPlayer player) {
        return player.bareHands == null ? null : player.bareHands.getID();
    }

    private static Integer handItemId(InventoryItem item) {
        return item == null ? null : item.getID();
    }

    private static PlayerHit resolvePlayerHit(Object entry) {
        if (entry == null || PLAYER_HIT_ACCESSOR == null) {
            return null;
        }

        try {
            Object value = PLAYER_HIT_ACCESSOR.invoke(entry);
            return value instanceof PlayerHit playerHit ? playerHit : null;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            LOGGER.debug("Cannot read a per-target hit entry; the combat check fails open", exception);
            return null;
        }
    }

    private static List<?> readList(Field field, Object instance) {
        if (field == null || instance == null) {
            return null;
        }

        try {
            Object value = field.get(instance);
            return value instanceof List<?> list ? list : null;
        } catch (IllegalAccessException | RuntimeException exception) {
            LOGGER.debug("Cannot read combat hit list; the check fails open", exception);
            return null;
        }
    }

    private static Float readFloat(Field field, Object instance) {
        if (field == null || instance == null) {
            return null;
        }

        try {
            Object value = field.get(instance);
            return value instanceof Number number ? number.floatValue() : null;
        } catch (IllegalAccessException | RuntimeException exception) {
            LOGGER.debug("Cannot read combat hit damage; the check fails open", exception);
            return null;
        }
    }

    private static Integer readInt(Field field, Object instance) {
        if (field == null || instance == null) {
            return null;
        }

        try {
            Object value = field.get(instance);
            return value instanceof Number number ? number.intValue() : null;
        } catch (IllegalAccessException | RuntimeException exception) {
            LOGGER.debug("Cannot read combat player flags; the check fails open", exception);
            return null;
        }
    }

    private static Method playerHitAccessor() {
        try {
            Method method = Class.forName(HIT_ENTRY_CLASS).getDeclaredMethod("playerHitPacket");
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            LOGGER.warn("Cannot access hit packet entries; per-target combat checks are disabled",
                    exception);
            return null;
        }
    }

    private static Field declaredField(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            LOGGER.warn("Cannot access '{}' in {}; the corresponding combat check is disabled",
                    name, owner.getSimpleName(), exception);
            return null;
        }
    }

    private boolean isRequireEquippedWeapon() {
        return Main.getConfig().node(CONFIG_SECTION, "requireEquippedWeapon").getBoolean(true);
    }

    private boolean isRequirePositiveCondition() {
        return Main.getConfig().node(CONFIG_SECTION, "requirePositiveCondition").getBoolean(true);
    }

    private int maxHitsPerPacket() {
        return Main.getConfig().node(CONFIG_SECTION, "maxHitsPerPacket")
                .getInt(DEFAULT_MAX_HITS_PER_PACKET);
    }

    private double maxZombieDamageMultiplier() {
        return Main.getConfig().node(CONFIG_SECTION, "maxZombieDamageMultiplier")
                .getDouble(DEFAULT_MAX_ZOMBIE_DAMAGE_MULTIPLIER);
    }

    private double maxZombieDamageFlat() {
        return Main.getConfig().node(CONFIG_SECTION, "maxZombieDamageFlat")
                .getDouble(DEFAULT_MAX_ZOMBIE_DAMAGE_FLAT);
    }

    private boolean isBlockAimAtFloorWithoutProne() {
        return Main.getConfig().node(CONFIG_SECTION, "blockAimAtFloorWithoutProne").getBoolean(true);
    }

    private double maxVehicleRangeTolerance() {
        return Main.getConfig().node(CONFIG_SECTION, "maxVehicleRangeTolerance")
                .getDouble(DEFAULT_MAX_VEHICLE_RANGE_TOLERANCE);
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
