package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies faction creation ownership checks without starting the game.
 */
class FactionGuardModuleTest {

    @Test
    void ownUsernameIsAllowed() {
        assertThat(FactionGuardModule.isUnauthorizedCreate("Alice", true, false))
                .as("self faction creation")
                .isFalse();
    }

    @Test
    void foreignUsernameIsRejected() {
        assertThat(FactionGuardModule.isUnauthorizedCreate("Bob", false, false))
                .as("faction creation for another account")
                .isTrue();
    }

    @Test
    void factionCheatCapabilityAllowsForeignUsername() {
        assertThat(FactionGuardModule.isUnauthorizedCreate("Bob", false, true))
                .as("role with FactionCheat")
                .isFalse();
    }

    @Test
    void blankUsernameIsIgnored() {
        assertThat(FactionGuardModule.isUnauthorizedCreate(null, false, false))
                .as("null username")
                .isFalse();
        assertThat(FactionGuardModule.isUnauthorizedCreate("  ", false, false))
                .as("blank username")
                .isFalse();
    }
}
