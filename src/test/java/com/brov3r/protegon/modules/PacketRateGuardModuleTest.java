package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies packet exemptions and fail-open entry points of the packet rate guard.
 */
class PacketRateGuardModuleTest {

    @Test
    void loginLoadingAndServicePacketsAreExempt() {
        String[] exempt = {
                "Login",
                "LoginQueueRequest",
                "LoginQueueDone",
                "ConnectCoop",
                "Checksum",
                "GoogleAuth",
                "GoogleAuthKey",
                "PlayerConnect",
                "CreatePlayer",
                "RequestData",
                "PlayerDataRequest",
                "PlayerUpdateReliable",
                "PlayerUpdateUnreliable",
                "Ping",
                "TimeSync"
        };

        for (String packetType : exempt) {
            assertThat(PacketRateGuardModule.isExemptPacketType(packetType))
                    .as("exempt packet type %s", packetType)
                    .isTrue();
        }
    }

    @Test
    void gameplayPacketsAreNotExempt() {
        assertThat(PacketRateGuardModule.isExemptPacketType("ChatMessageFromPlayer")).isFalse();
        assertThat(PacketRateGuardModule.isExemptPacketType("ClientCommand")).isFalse();
        assertThat(PacketRateGuardModule.isExemptPacketType("ItemTransaction")).isFalse();
        assertThat(PacketRateGuardModule.isExemptPacketType(null)).isFalse();
    }

    @Test
    void missingInputsFailOpen() {
        assertThat(PacketRateGuardModule.shouldCancel(null, null))
                .as("no connection or packet type")
                .isFalse();
    }
}
