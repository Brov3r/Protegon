package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the pure item transaction decision used by the guard mixin.
 */
class ItemGuardModuleTest {

    @Test
    void nonEmptyExtraIsForbiddenByDefault() {
        assertThat(ItemGuardModule.isForbiddenExtra("Base.Pistol", false))
                .as("non-empty extra")
                .isTrue();
    }

    @Test
    void missingExtraIsIgnored() {
        assertThat(ItemGuardModule.isForbiddenExtra(null, false))
                .as("null extra")
                .isFalse();
        assertThat(ItemGuardModule.isForbiddenExtra("", false))
                .as("empty extra")
                .isFalse();
    }

    @Test
    void configuredExtraIsAllowedForMods() {
        assertThat(ItemGuardModule.isForbiddenExtra("Base.Pistol", true))
                .as("explicitly allowed extra")
                .isFalse();
    }
}
