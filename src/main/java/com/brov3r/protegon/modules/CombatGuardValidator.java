package com.brov3r.protegon.modules;

import com.brov3r.protegon.enums.PunishType;

/**
 * Pure decision rules for the combat guard.
 *
 * <p>The validator only receives primitive snapshots so the rules can be exercised
 * without starting the game. Packet decoding, game-object resolution, and configuration
 * reads stay in {@link CombatGuardModule}.</p>
 */
final class CombatGuardValidator {
    static final double VANILLA_MAX_HIT_DAMAGE = 200.0d;

    /**
     * Prevents instantiation of the static validator.
     *
     * @throws UnsupportedOperationException always
     */
    private CombatGuardValidator() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Checks whether the attacking weapon is held by the player.
     *
     * <p>Bare hands are always accepted. A weapon is equipped when its item id matches
     * the primary or secondary hand item; an item that only exists in the inventory is
     * not accepted.</p>
     *
     * @param weaponId        item id of the attacking weapon
     * @param primaryHandId   primary hand item id, or {@code null}
     * @param secondaryHandId secondary hand item id, or {@code null}
     * @param bareHandsId     item id of the player's bare-hands weapon, or {@code null}
     * @return {@code true} for bare hands or a weapon held in either hand
     */
    static boolean isWeaponEquipped(
            int weaponId,
            Integer primaryHandId,
            Integer secondaryHandId,
            Integer bareHandsId
    ) {
        return (bareHandsId != null && weaponId == bareHandsId)
                || (primaryHandId != null && weaponId == primaryHandId)
                || (secondaryHandId != null && weaponId == secondaryHandId);
    }

    /**
     * Checks whether the attacking weapon can still be used.
     *
     * <p>Bare hands bypass the condition rule because they have no durability.</p>
     *
     * @param bareHands whether the weapon is the player's bare-hands weapon
     * @param condition weapon condition supplied by the server inventory
     * @return {@code true} for bare hands or a weapon with positive condition
     */
    static boolean isConditionPositive(boolean bareHands, int condition) {
        return bareHands || condition > 0;
    }

    /**
     * Checks whether one hit packet carries an acceptable number of hit entries.
     *
     * <p>A negative configured maximum disables the limit and fails open. A negative
     * packet hit count is always rejected because the wire format cannot produce it.</p>
     *
     * @param hitCount number of hit entries parsed for one target packet
     * @param maxHits  configured maximum, or a negative value to disable the limit
     * @return {@code true} when the count is non-negative and within the limit
     */
    static boolean isHitCountAllowed(int hitCount, int maxHits) {
        if (maxHits < 0) {
            return true;
        }

        return hitCount >= 0 && hitCount <= maxHits;
    }

    /**
     * Returns the maximum zombie hit damage accepted for a weapon.
     *
     * <p>The limit is {@code min(200, maxDamage * multiplier + flat)}. Invalid
     * configuration values fail open to the vanilla maximum instead of blocking every
     * hit.</p>
     *
     * @param maxDamage  weapon maximum damage
     * @param multiplier configured damage multiplier
     * @param flat       configured flat damage allowance
     * @return maximum accepted hit damage, never above the vanilla maximum
     */
    static double zombieDamageLimit(double maxDamage, double multiplier, double flat) {
        if (!Double.isFinite(multiplier) || multiplier < 0.0d
                || !Double.isFinite(flat) || flat < 0.0d
                || !Double.isFinite(maxDamage) || maxDamage < 0.0d) {
            return VANILLA_MAX_HIT_DAMAGE;
        }

        double limit = maxDamage * multiplier + flat;
        if (!Double.isFinite(limit)) {
            return VANILLA_MAX_HIT_DAMAGE;
        }

        return Math.min(VANILLA_MAX_HIT_DAMAGE, limit);
    }

    /**
     * Checks whether a client-supplied zombie hit damage is plausible for the weapon.
     *
     * @param hitDamage  damage carried by one hit entry
     * @param maxDamage  weapon maximum damage
     * @param multiplier configured damage multiplier
     * @param flat       configured flat damage allowance
     * @return {@code true} when the damage is finite, non-negative, and within the cap
     */
    static boolean isZombieDamageAllowed(
            double hitDamage,
            double maxDamage,
            double multiplier,
            double flat
    ) {
        if (!Double.isFinite(hitDamage) || hitDamage < 0.0d) {
            return false;
        }

        return hitDamage <= zombieDamageLimit(maxDamage, multiplier, flat);
    }

    /**
     * Checks whether an aim-at-floor attack may target the given player.
     *
     * @param aimAtFloor   whether the attacker's packet sets the aim-at-floor flag
     * @param targetProne  whether the target is currently prone
     * @return {@code true} when the attack is not aim-at-floor or the target is prone
     */
    static boolean isAimAtFloorAllowed(boolean aimAtFloor, boolean targetProne) {
        return !aimAtFloor || targetProne;
    }

    /**
     * Checks whether a melee hit on a vehicle is close enough to the attacker.
     *
     * <p>Non-finite positions, ranges, or tolerances fail open and leave the decision to
     * vanilla. A negative range or tolerance also fails open.</p>
     *
     * @param distance distance from the attacker to the vehicle in tiles
     * @param maxRange weapon maximum range for the attacker
     * @param tolerance configured extra tolerance in tiles
     * @return {@code true} when the distance does not exceed the allowed range
     */
    static boolean isVehicleRangeAllowed(double distance, double maxRange, double tolerance) {
        if (!Double.isFinite(distance) || !Double.isFinite(maxRange) || !Double.isFinite(tolerance)
                || maxRange < 0.0d || tolerance < 0.0d) {
            return true;
        }

        return distance <= maxRange + tolerance;
    }

    /**
     * Checks whether a violation reaches the configured cancellation level.
     *
     * @param punishment applied or configured {@link PunishType} ordinal
     * @return {@code true} when the ordinal is a kick or ban
     */
    static boolean shouldCancelForPunishment(int punishment) {
        return punishment >= PunishType.KICK.ordinal();
    }
}
