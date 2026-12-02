package com.brov3r.protegon.modules;

import com.brov3r.protegon.enums.PunishType;

/**
 * Pure decision rules for the client-command guard.
 *
 * <p>The validator only receives primitive values and snapshots so the rules can be
 * exercised without starting the game. Game-object resolution and configuration reads
 * stay in {@link ClientCommandGuardModule}.</p>
 */
final class ClientCommandGuardValidator {
    static final double MIN_WEIGHT = 30.0d;
    static final double MAX_WEIGHT = 130.0d;
    static final double MAX_TRAILER_SEPARATION = 8.0d;
    static final double MAX_SPONTANEOUS_TRAILER_DISTANCE = 50.0d;
    static final double MAX_TRASH_DISTANCE = 4.0d;
    static final double MAX_STOVE_TIMER = 86400.0d;
    static final double MAX_STOVE_TEMPERATURE = 500.0d;

    /**
     * Reasons a client command is rejected by the guard.
     */
    enum Violation {
        WEIGHT_OUT_OF_RANGE,
        WEIGHT_FOREIGN_TARGET,
        PLAYER_STATE_FOREIGN_TARGET,
        PLAYER_STATE_OUTSIDE_VEHICLE,
        VEHICLE_DAMAGE_OUT_OF_RANGE,
        VEHICLE_HIT_DISTANCE,
        HEADLIGHT_DISTANCE,
        TRAILER_ATTACH_DISTANCE,
        TRAILER_SEPARATION,
        TRAILER_DETACH_DISTANCE,
        SPONTANEOUS_DETACH_DISTANCE,
        KEY_DOOR_DISTANCE,
        NON_VANILLA_COMMAND,
        DEBUG_ONLY_COMMAND,
        REMOTE_ID_OUT_OF_RANGE,
        REMOTE_RANGE_OUT_OF_RANGE,
        STOVE_DISTANCE,
        STOVE_TIMER_OUT_OF_RANGE,
        STOVE_TEMPERATURE_OUT_OF_RANGE,
        TRASH_DELETE_DISABLED,
        TRASH_DISTANCE
    }

    /**
     * Prevents instantiation of the static validator.
     *
     * @throws UnsupportedOperationException always
     */
    private ClientCommandGuardValidator() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Checks whether a client-supplied weight is inside the player-stats UI range.
     *
     * @param weight requested weight
     * @return {@code true} when the weight is finite and between 30 and 130 inclusive
     */
    static boolean isValidWeight(double weight) {
        return Double.isFinite(weight) && weight >= MIN_WEIGHT && weight <= MAX_WEIGHT;
    }

    /**
     * Checks whether a weight change may address its target.
     *
     * @param self              whether the target is the sending player
     * @param canModifyStats    whether the sender may edit other players' stats in the UI
     * @return {@code true} for a self change or when the stats capability is present
     */
    static boolean isWeightTargetAllowed(boolean self, boolean canModifyStats) {
        return self || canModifyStats;
    }

    /**
     * Checks whether a sleep or heavy-item drop command may address its target.
     *
     * @param self       whether the target is the sending player
     * @param inVehicle  whether the sending player is in a vehicle
     * @return {@code true} only for the sender while seated in a vehicle
     */
    static boolean isSelfVehicleStateAllowed(boolean self, boolean inVehicle) {
        return self && inVehicle;
    }

    /**
     * Checks whether one position is farther than a limit from another position.
     *
     * <p>Non-finite coordinates and non-finite or negative limits fail open, leaving the
     * command to vanilla.</p>
     *
     * @param x1    first position X
     * @param y1    first position Y
     * @param z1    first position Z
     * @param x2    second position X
     * @param y2    second position Y
     * @param z2    second position Z
     * @param limit maximum allowed distance in tiles
     * @return {@code true} when the distance exceeds the limit
     */
    static boolean isBeyondDistance(
            float x1,
            float y1,
            float z1,
            float x2,
            float y2,
            float z2,
            double limit
    ) {
        if (!Float.isFinite(x1) || !Float.isFinite(y1) || !Float.isFinite(z1)
                || !Float.isFinite(x2) || !Float.isFinite(y2) || !Float.isFinite(z2)
                || !Double.isFinite(limit) || limit < 0.0d) {
            return false;
        }

        double dx = (double) x1 - x2;
        double dy = (double) y1 - y2;
        double dz = (double) z1 - z2;
        return Math.sqrt(dx * dx + dy * dy + dz * dz) > limit;
    }

    /**
     * Checks whether a window-damage amount is inside the vanilla contract.
     *
     * @param amount    damage amount carried by the command
     * @param maxDamage configured maximum amount
     * @return {@code true} when the amount is positive and does not exceed the maximum
     */
    static boolean isValidVehicleDamage(double amount, double maxDamage) {
        if (!Double.isFinite(maxDamage) || maxDamage < 0.0d) {
            return true;
        }

        return Double.isFinite(amount) && amount > 0.0d && amount <= maxDamage;
    }

    /**
     * Checks whether a spontaneous trailer detach may proceed.
     *
     * @param inVehiclePair whether the sender occupies the towing pair
     * @param withinDistance whether the sender is within the fallback distance
     * @return {@code true} for an occupant or a sender within the fallback distance
     */
    static boolean isSpontaneousDetachAllowed(boolean inVehiclePair, boolean withinDistance) {
        return inVehiclePair || withinDistance;
    }

    /**
     * Checks whether a remote-control identifier is inside the vanilla contract.
     *
     * @param id     remote-control identifier
     * @param maxId  configured maximum identifier
     * @return {@code true} when the identifier is finite and between zero and the maximum
     */
    static boolean isValidRemoteId(double id, double maxId) {
        return Double.isFinite(id) && Double.isFinite(maxId)
                && id >= 0.0d && id <= maxId;
    }

    /**
     * Checks whether a remote-control range is inside the vanilla contract.
     *
     * @param range    requested remote range
     * @param maxRange configured maximum range
     * @return {@code true} when the range is finite and between zero and the maximum
     */
    static boolean isValidRemoteRange(double range, double maxRange) {
        return Double.isFinite(range) && Double.isFinite(maxRange)
                && range >= 0.0d && range <= maxRange;
    }

    /**
     * Checks whether a stove timer is inside the vanilla contract.
     *
     * @param timer timer value in seconds
     * @return {@code true} when the timer is finite and between zero and one day
     */
    static boolean isValidStoveTimer(double timer) {
        return Double.isFinite(timer) && timer >= 0.0d && timer <= MAX_STOVE_TIMER;
    }

    /**
     * Checks whether a stove target temperature is inside the vanilla contract.
     *
     * @param temperature target temperature
     * @return {@code true} when the temperature is finite and between zero and 500
     */
    static boolean isValidStoveTemperature(double temperature) {
        return Double.isFinite(temperature)
                && temperature >= 0.0d
                && temperature <= MAX_STOVE_TEMPERATURE;
    }

    /**
     * Checks whether commands without a vanilla client caller are allowed.
     *
     * @param allowNonVanillaCommands configured opt-in flag
     * @return the configured flag
     */
    static boolean isNonVanillaAllowed(boolean allowNonVanillaCommands) {
        return allowNonVanillaCommands;
    }

    /**
     * Checks whether the sender may execute a debug-only vehicle command.
     *
     * @param useDebugContextMenu whether the role has the debug context-menu capability
     * @param useMechanicsCheat   whether the role has the mechanics cheat capability
     * @param generalCheats       whether the role has the general-cheats capability
     * @param admin               whether the role is the admin role
     * @return {@code true} when any debug or admin right is present
     */
    static boolean isDebugAllowed(
            boolean useDebugContextMenu,
            boolean useMechanicsCheat,
            boolean generalCheats,
            boolean admin
    ) {
        return useDebugContextMenu || useMechanicsCheat || generalCheats || admin;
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
