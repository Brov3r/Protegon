package com.brov3r.protegon.modules;

import com.brov3r.protegon.enums.PunishType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the pure combat decision rules used by the combat guard mixin.
 */
class CombatGuardValidatorTest {

    @Test
    void primaryHandWeaponIsEquipped() {
        assertThat(CombatGuardValidator.isWeaponEquipped(42, 42, null, 7))
                .as("weapon matching the primary hand")
                .isTrue();
    }

    @Test
    void secondaryHandWeaponIsEquipped() {
        assertThat(CombatGuardValidator.isWeaponEquipped(42, 99, 42, 7))
                .as("weapon matching the secondary hand")
                .isTrue();
    }

    @Test
    void inventoryOnlyWeaponIsNotEquipped() {
        assertThat(CombatGuardValidator.isWeaponEquipped(42, 99, 100, 7))
                .as("weapon present only in the inventory")
                .isFalse();
    }

    @Test
    void bareHandsAreEquippedWithoutHandItems() {
        assertThat(CombatGuardValidator.isWeaponEquipped(7, null, null, 7))
                .as("bare-hands weapon")
                .isTrue();
    }

    @Test
    void missingBareHandsIdDoesNotMatchTheWeapon() {
        assertThat(CombatGuardValidator.isWeaponEquipped(7, null, null, null))
                .as("unresolved bare-hands item")
                .isFalse();
    }

    @Test
    void positiveConditionIsUsable() {
        assertThat(CombatGuardValidator.isConditionPositive(false, 1))
                .as("weapon with condition")
                .isTrue();
    }

    @Test
    void brokenConditionIsRejected() {
        assertThat(CombatGuardValidator.isConditionPositive(false, 0))
                .as("broken weapon")
                .isFalse();
    }

    @Test
    void bareHandsBypassCondition() {
        assertThat(CombatGuardValidator.isConditionPositive(true, 0))
                .as("bare hands")
                .isTrue();
    }

    @Test
    void hitCountInsideLimitIsAllowed() {
        assertThat(CombatGuardValidator.isHitCountAllowed(0, 16))
                .as("empty hit list")
                .isTrue();
        assertThat(CombatGuardValidator.isHitCountAllowed(16, 16))
                .as("hit count exactly at the limit")
                .isTrue();
    }

    @Test
    void hitCountAboveLimitIsRejected() {
        assertThat(CombatGuardValidator.isHitCountAllowed(17, 16))
                .as("hit count above the limit")
                .isFalse();
    }

    @Test
    void negativeHitCountIsRejected() {
        assertThat(CombatGuardValidator.isHitCountAllowed(-1, 16))
                .as("wire-level negative hit count")
                .isFalse();
    }

    @Test
    void negativeLimitDisablesTheHitCountCheck() {
        assertThat(CombatGuardValidator.isHitCountAllowed(500, -1))
                .as("disabled hit count limit")
                .isTrue();
    }

    @Test
    void zombieDamageCapCombinesWeaponDamageAndConfiguration() {
        assertThat(CombatGuardValidator.zombieDamageLimit(10.0d, 3.0d, 10.0d))
                .as("weapon damage cap")
                .isEqualTo(40.0d);
    }

    @Test
    void zombieDamageCapIsLimitedByVanillaMaximum() {
        assertThat(CombatGuardValidator.zombieDamageLimit(100.0d, 3.0d, 10.0d))
                .as("vanilla hit damage cap")
                .isEqualTo(CombatGuardValidator.VANILLA_MAX_HIT_DAMAGE);
    }

    @Test
    void zombieDamageAtAndBelowTheCapIsAllowed() {
        assertThat(CombatGuardValidator.isZombieDamageAllowed(40.0d, 10.0d, 3.0d, 10.0d))
                .as("damage exactly at the cap")
                .isTrue();
        assertThat(CombatGuardValidator.isZombieDamageAllowed(39.9d, 10.0d, 3.0d, 10.0d))
                .as("damage below the cap")
                .isTrue();
    }

    @Test
    void zombieDamageAboveTheCapIsRejected() {
        assertThat(CombatGuardValidator.isZombieDamageAllowed(40.1d, 10.0d, 3.0d, 10.0d))
                .as("damage above the cap")
                .isFalse();
    }

    @Test
    void zombieDamageAboveVanillaMaximumIsRejected() {
        assertThat(CombatGuardValidator.isZombieDamageAllowed(
                201.0d, 100.0d, 3.0d, 10.0d))
                .as("damage above the vanilla maximum")
                .isFalse();
    }

    @Test
    void negativeOrNonFiniteZombieDamageIsRejected() {
        assertThat(CombatGuardValidator.isZombieDamageAllowed(-1.0d, 10.0d, 3.0d, 10.0d))
                .as("negative damage")
                .isFalse();
        assertThat(CombatGuardValidator.isZombieDamageAllowed(
                Double.NaN, 10.0d, 3.0d, 10.0d))
                .as("non-finite damage")
                .isFalse();
    }

    @Test
    void invalidZombieDamageConfigurationFailsOpenToVanillaMaximum() {
        assertThat(CombatGuardValidator.zombieDamageLimit(10.0d, Double.NaN, 10.0d))
                .as("invalid multiplier")
                .isEqualTo(CombatGuardValidator.VANILLA_MAX_HIT_DAMAGE);
        assertThat(CombatGuardValidator.zombieDamageLimit(10.0d, 3.0d, -1.0d))
                .as("negative flat allowance")
                .isEqualTo(CombatGuardValidator.VANILLA_MAX_HIT_DAMAGE);
    }

    @Test
    void aimAtFloorNeedsAProneTarget() {
        assertThat(CombatGuardValidator.isAimAtFloorAllowed(true, true))
                .as("aim-at-floor against a prone target")
                .isTrue();
        assertThat(CombatGuardValidator.isAimAtFloorAllowed(true, false))
                .as("aim-at-floor against a standing target")
                .isFalse();
    }

    @Test
    void ordinaryAttackDoesNotNeedAProneTarget() {
        assertThat(CombatGuardValidator.isAimAtFloorAllowed(false, false))
                .as("ordinary attack against a standing target")
                .isTrue();
    }

    @Test
    void vehicleInsideWeaponRangeAndToleranceIsAllowed() {
        assertThat(CombatGuardValidator.isVehicleRangeAllowed(4.0d, 2.0d, 2.0d))
                .as("vehicle exactly at range plus tolerance")
                .isTrue();
        assertThat(CombatGuardValidator.isVehicleRangeAllowed(3.9d, 2.0d, 2.0d))
                .as("vehicle inside range plus tolerance")
                .isTrue();
    }

    @Test
    void vehicleBeyondWeaponRangeAndToleranceIsRejected() {
        assertThat(CombatGuardValidator.isVehicleRangeAllowed(4.1d, 2.0d, 2.0d))
                .as("vehicle beyond range plus tolerance")
                .isFalse();
    }

    @Test
    void vehicleRangeInvalidValuesFailOpen() {
        assertThat(CombatGuardValidator.isVehicleRangeAllowed(
                Double.NaN, 2.0d, 2.0d))
                .as("missing distance")
                .isTrue();
        assertThat(CombatGuardValidator.isVehicleRangeAllowed(10.0d, 2.0d, -1.0d))
                .as("negative tolerance")
                .isTrue();
    }

    @Test
    void onlyKickAndBanCancelTheHit() {
        assertThat(CombatGuardValidator.shouldCancelForPunishment(PunishType.NOTHING.ordinal()))
                .as("no punishment")
                .isFalse();
        assertThat(CombatGuardValidator.shouldCancelForPunishment(PunishType.LOGGING.ordinal()))
                .as("logging punishment")
                .isFalse();
        assertThat(CombatGuardValidator.shouldCancelForPunishment(PunishType.KICK.ordinal()))
                .as("kick punishment")
                .isTrue();
        assertThat(CombatGuardValidator.shouldCancelForPunishment(PunishType.BAN.ordinal()))
                .as("ban punishment")
                .isTrue();
    }
}
