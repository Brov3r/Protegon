package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the perk level boundaries used by the character guard.
 */
class CharacterGuardModuleTest {

    @Test
    void perkLevelBoundsAreAccepted() {
        assertThat(CharacterGuardModule.isValidPerkLevel(0))
                .as("lower bound")
                .isTrue();
        assertThat(CharacterGuardModule.isValidPerkLevel(10))
                .as("upper bound")
                .isTrue();
    }

    @Test
    void perkLevelOutsideRangeIsRejected() {
        assertThat(CharacterGuardModule.isValidPerkLevel(-1))
                .as("below zero")
                .isFalse();
        assertThat(CharacterGuardModule.isValidPerkLevel(11))
                .as("above ten")
                .isFalse();
    }
}
