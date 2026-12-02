package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the pure Discord provenance decision used by the chat mixin.
 */
class ChatProvenanceGuardModuleTest {

    @Test
    void clientDiscordFlagIsForbidden() {
        assertThat(ChatProvenanceGuardModule.isForbiddenProvenance(true))
                .as("client message marked as coming from Discord")
                .isTrue();
    }

    @Test
    void ordinaryClientMessageIsAllowed() {
        assertThat(ChatProvenanceGuardModule.isForbiddenProvenance(false))
                .as("ordinary player message")
                .isFalse();
    }
}
