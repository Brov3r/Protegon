package com.brov3r.protegon.modules;

import com.brov3r.protegon.enums.PunishType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the pure client-command rules without starting the game.
 */
class ClientCommandGuardValidatorTest {

    @Test
    void weightInsidePlayerUiRangeIsAccepted() {
        assertThat(ClientCommandGuardValidator.isValidWeight(30.0d))
                .as("lower bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidWeight(130.0d))
                .as("upper bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidWeight(72.5d))
                .as("inside the range")
                .isTrue();
    }

    @Test
    void weightOutsidePlayerUiRangeIsRejected() {
        assertThat(ClientCommandGuardValidator.isValidWeight(29.9d))
                .as("below the lower bound")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidWeight(130.1d))
                .as("above the upper bound")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidWeight(Double.NaN))
                .as("non-finite weight")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidWeight(Double.POSITIVE_INFINITY))
                .as("infinite weight")
                .isFalse();
    }

    @Test
    void selfWeightChangeIsAllowedWithoutStatsCapability() {
        assertThat(ClientCommandGuardValidator.isWeightTargetAllowed(true, false))
                .as("self target")
                .isTrue();
    }

    @Test
    void foreignWeightChangeRequiresStatsCapability() {
        assertThat(ClientCommandGuardValidator.isWeightTargetAllowed(false, false))
                .as("other target without capability")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isWeightTargetAllowed(false, true))
                .as("other target with capability")
                .isTrue();
    }

    @Test
    void playerStateCommandsRequireSelfAndVehicle() {
        assertThat(ClientCommandGuardValidator.isSelfVehicleStateAllowed(true, true))
                .as("self inside a vehicle")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isSelfVehicleStateAllowed(true, false))
                .as("self outside a vehicle")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isSelfVehicleStateAllowed(false, true))
                .as("other player inside a vehicle")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isSelfVehicleStateAllowed(false, false))
                .as("other player outside a vehicle")
                .isFalse();
    }

    @Test
    void vehicleDistanceAtLimitIsAllowed() {
        assertThat(ClientCommandGuardValidator.isBeyondDistance(
                0.0f, 0.0f, 0.0f,
                45.0f, 0.0f, 0.0f,
                45.0d))
                .as("distance equal to the limit")
                .isFalse();
    }

    @Test
    void vehicleDistanceBeyondLimitIsRejected() {
        assertThat(ClientCommandGuardValidator.isBeyondDistance(
                0.0f, 0.0f, 0.0f,
                45.1f, 0.0f, 0.0f,
                45.0d))
                .as("distance above the limit")
                .isTrue();
    }

    @Test
    void nonFiniteDistanceFailsOpen() {
        assertThat(ClientCommandGuardValidator.isBeyondDistance(
                Float.NaN, 0.0f, 0.0f,
                100.0f, 0.0f, 0.0f,
                45.0d))
                .as("missing vehicle position")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isBeyondDistance(
                0.0f, 0.0f, 0.0f,
                100.0f, 0.0f, 0.0f,
                -1.0d))
                .as("invalid limit")
                .isFalse();
    }

    @Test
    void vehicleDamageBoundsAreEnforced() {
        assertThat(ClientCommandGuardValidator.isValidVehicleDamage(1.0d, 1000.0d))
                .as("small positive amount")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidVehicleDamage(1000.0d, 1000.0d))
                .as("upper bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidVehicleDamage(0.0d, 1000.0d))
                .as("zero amount")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidVehicleDamage(-1.0d, 1000.0d))
                .as("negative amount")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidVehicleDamage(1000.1d, 1000.0d))
                .as("above the maximum")
                .isFalse();
    }

    @Test
    void trailerSeparationUsesEightTiles() {
        assertThat(ClientCommandGuardValidator.isBeyondDistance(
                0.0f, 0.0f, 0.0f,
                8.0f, 0.0f, 0.0f,
                ClientCommandGuardValidator.MAX_TRAILER_SEPARATION))
                .as("distance equal to the separation limit")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isBeyondDistance(
                0.0f, 0.0f, 0.0f,
                8.1f, 0.0f, 0.0f,
                ClientCommandGuardValidator.MAX_TRAILER_SEPARATION))
                .as("distance above the separation limit")
                .isTrue();
    }

    @Test
    void spontaneousDetachAllowsOccupantRegardlessOfDistance() {
        assertThat(ClientCommandGuardValidator.isSpontaneousDetachAllowed(true, false))
                .as("driver or passenger in the towing pair")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isSpontaneousDetachAllowed(false, true))
                .as("sender within the fallback distance")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isSpontaneousDetachAllowed(false, false))
                .as("sender outside the fallback distance")
                .isFalse();
    }

    @Test
    void remoteRangeBoundsAreEnforced() {
        assertThat(ClientCommandGuardValidator.isValidRemoteRange(0.0d, 20.0d))
                .as("lower bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidRemoteRange(20.0d, 20.0d))
                .as("configured upper bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidRemoteRange(-1.0d, 20.0d))
                .as("below zero")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidRemoteRange(20.1d, 20.0d))
                .as("above the configured bound")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidRemoteRange(Double.NaN, 20.0d))
                .as("non-finite range")
                .isFalse();
    }

    @Test
    void remoteIdBoundsAreEnforced() {
        assertThat(ClientCommandGuardValidator.isValidRemoteId(0.0d, 99999.0d))
                .as("lower bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidRemoteId(99999.0d, 99999.0d))
                .as("upper bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidRemoteId(-1.0d, 99999.0d))
                .as("below zero")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidRemoteId(100000.0d, 99999.0d))
                .as("above the maximum")
                .isFalse();
    }

    @Test
    void nonVanillaCommandsFollowConfiguration() {
        assertThat(ClientCommandGuardValidator.isNonVanillaAllowed(false))
                .as("default deny")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isNonVanillaAllowed(true))
                .as("explicit opt-in")
                .isTrue();
    }

    @Test
    void debugCommandsRequireDebugCapabilityOrAdmin() {
        assertThat(ClientCommandGuardValidator.isDebugAllowed(false, false, false, false))
                .as("no debug rights")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isDebugAllowed(true, false, false, false))
                .as("debug context menu")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isDebugAllowed(false, true, false, false))
                .as("mechanics cheat")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isDebugAllowed(false, false, true, false))
                .as("general cheats")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isDebugAllowed(false, false, false, true))
                .as("admin role")
                .isTrue();
    }

    @Test
    void stoveTimerBoundsAreEnforced() {
        assertThat(ClientCommandGuardValidator.isValidStoveTimer(0.0d))
                .as("lower bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidStoveTimer(86400.0d))
                .as("upper bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidStoveTimer(-1.0d))
                .as("below zero")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidStoveTimer(86400.1d))
                .as("above one day")
                .isFalse();
    }

    @Test
    void stoveTemperatureBoundsAreEnforced() {
        assertThat(ClientCommandGuardValidator.isValidStoveTemperature(0.0d))
                .as("lower bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidStoveTemperature(500.0d))
                .as("upper bound")
                .isTrue();
        assertThat(ClientCommandGuardValidator.isValidStoveTemperature(-1.0d))
                .as("below zero")
                .isFalse();
        assertThat(ClientCommandGuardValidator.isValidStoveTemperature(500.1d))
                .as("above the maximum")
                .isFalse();
    }

    @Test
    void punishmentBelowKickDoesNotCancel() {
        assertThat(ClientCommandGuardValidator.shouldCancelForPunishment(
                PunishType.NOTHING.ordinal()))
                .as("do nothing")
                .isFalse();
        assertThat(ClientCommandGuardValidator.shouldCancelForPunishment(
                PunishType.LOGGING.ordinal()))
                .as("log only")
                .isFalse();
        assertThat(ClientCommandGuardValidator.shouldCancelForPunishment(
                PunishType.KICK.ordinal()))
                .as("kick")
                .isTrue();
        assertThat(ClientCommandGuardValidator.shouldCancelForPunishment(
                PunishType.BAN.ordinal()))
                .as("ban")
                .isTrue();
    }
}
