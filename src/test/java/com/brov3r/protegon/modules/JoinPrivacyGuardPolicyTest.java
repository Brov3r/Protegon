package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the pure join privacy policy: visibility, the vehicle oracle, and cleanup.
 */
class JoinPrivacyGuardPolicyTest {

    @Test
    void alwaysSendsThePlayersOwnPacket() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);

        assertThat(policy.shouldSendConnected(true, false, false, false))
                .as("own profile is always announced")
                .isTrue();
        assertThat(policy.shouldSendConnected(true, false, false, true))
                .as("own profile stays announced even without relevance")
                .isTrue();
    }

    @Test
    void privilegedConnectionsBypassThePlayerFilterWhenAllowed() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);

        assertThat(policy.shouldSendConnected(false, true, false, false))
                .as("privileged connection receives a distant invisible player")
                .isTrue();
    }

    @Test
    void privilegedConnectionsAreFilteredWhenPrivilegeBypassIsDisabled() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, false);

        assertThat(policy.shouldSendConnected(false, true, false, false))
                .as("privilege does not bypass a disabled allowPrivileged option")
                .isFalse();
        assertThat(policy.shouldSendConnected(false, true, true, true))
                .as("a privileged connection still receives relevant visible players")
                .isTrue();
    }

    @Test
    void relevantVisiblePlayersAreSent() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);

        assertThat(policy.shouldSendConnected(false, false, true, true))
                .as("relevant and visible player")
                .isTrue();
    }

    @Test
    void distantOrInvisiblePlayersAreSuppressed() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);

        assertThat(policy.shouldSendConnected(false, false, false, true))
                .as("visible but distant player")
                .isFalse();
        assertThat(policy.shouldSendConnected(false, false, true, false))
                .as("relevant but invisible player")
                .isFalse();
        assertThat(policy.shouldSendConnected(false, false, false, false))
                .as("distant invisible player")
                .isFalse();
    }

    @Test
    void connectedFilterCanBeDisabled() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(false, true, false);

        assertThat(policy.shouldSendConnected(false, false, false, false))
                .as("disabled player filter keeps vanilla behaviour")
                .isTrue();
    }

    @Test
    void unknownDistantVehicleRemovalIsSuppressed() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);

        assertThat(policy.shouldForwardVehicleRemove("connection", (short) 7, false, 0L))
                .as("an unknown far vehicle must not answer the probe")
                .isFalse();
    }

    @Test
    void knownDistantVehicleRemovalIsForwarded() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);
        policy.recordKnownVehicle("connection", (short) 7, 0L);

        assertThat(policy.shouldForwardVehicleRemove("connection", (short) 7, false, 1_000L))
                .as("a vehicle announced earlier may be removed")
                .isTrue();
    }

    @Test
    void relevantVehicleRemovalIsForwardedEvenWithoutKnowledge() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);

        assertThat(policy.shouldForwardVehicleRemove("connection", (short) 7, true, 0L))
                .as("relevance bypasses the known-set check")
                .isTrue();
    }

    @Test
    void vehicleOracleFilterCanBeDisabled() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, false, true);

        assertThat(policy.shouldForwardVehicleRemove("connection", (short) 7, false, 0L))
                .as("disabled vehicle filter keeps vanilla answers")
                .isTrue();
    }

    @Test
    void vehicleKnowledgeIsPerConnectionAndExpires() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);
        policy.recordKnownVehicle("first", (short) 7, 0L);

        assertThat(policy.isKnownVehicle("first", (short) 7, 1_000L))
                .as("the sending connection knows the vehicle")
                .isTrue();
        assertThat(policy.isKnownVehicle("second", (short) 7, 1_000L))
                .as("another connection does not share vehicle knowledge")
                .isFalse();
        assertThat(policy.isKnownVehicle("first", (short) 8, 1_000L))
                .as("another id is not covered")
                .isFalse();
        assertThat(policy.isKnownVehicle("first", (short) 7,
                JoinPrivacyGuardPolicy.VEHICLE_KNOWLEDGE_TTL_MILLIS + 1))
                .as("stale knowledge is discarded")
                .isFalse();
    }

    @Test
    void disconnectForgetsVehiclesAndPlayers() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);
        policy.recordKnownVehicle("connection", (short) 7, 0L);
        policy.recordKnownPlayer("connection", "player");
        assertThat(policy.acceptExtraInfo("connection", "player", 1, 0L)).isTrue();

        policy.forgetConnection("connection");

        assertThat(policy.isKnownVehicle("connection", (short) 7, 1L)).isFalse();
        assertThat(policy.isKnownPlayer("connection", "player")).isFalse();
        assertThat(policy.knownVehicleCount()).isZero();
        assertThat(policy.knownPlayerCount()).isZero();
    }

    @Test
    void playerDisconnectForgetsTheProfileOnEveryConnection() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);
        policy.recordKnownPlayer("first", "player");
        policy.recordKnownPlayer("second", "player");
        policy.recordKnownPlayer("second", "other");

        policy.forgetPlayer("player");

        assertThat(policy.isKnownPlayer("first", "player")).isFalse();
        assertThat(policy.isKnownPlayer("second", "player")).isFalse();
        assertThat(policy.isKnownPlayer("second", "other"))
                .as("other players stay known")
                .isTrue();
        assertThat(policy.knownPlayerConnections())
                .as("the empty first connection is removed")
                .isEqualTo(1);
    }

    @Test
    void respawnForgetsOnlyTheReplacedCharacter() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);
        short deadId = 3;
        short neighbourId = 4;
        policy.recordKnownPlayer("connection", deadId);
        policy.recordKnownPlayer("connection", neighbourId);
        policy.recordKnownVehicle("connection", (short) 7, 0L);
        assertThat(policy.acceptExtraInfo("connection", deadId, 1, 0L)).isTrue();
        assertThat(policy.acceptExtraInfo("connection", neighbourId, 2, 0L)).isTrue();

        policy.forgetPlayer(deadId);

        assertThat(policy.isKnownPlayer("connection", deadId))
                .as("the replaced character is forgotten")
                .isFalse();
        assertThat(policy.isKnownPlayer("connection", neighbourId))
                .as("another character stays known across the respawn")
                .isTrue();
        assertThat(policy.isKnownVehicle("connection", (short) 7, 1L))
                .as("vehicle knowledge belongs to the connection, not the character")
                .isTrue();
        assertThat(policy.knownPlayerConnections())
                .as("the connection keeps its surviving knowledge")
                .isEqualTo(1);
    }

    @Test
    void socketDisconnectClearsStateThatSurvivedARespawn() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);
        policy.recordKnownPlayer("connection", (short) 3);
        policy.recordKnownPlayer("connection", (short) 4);
        policy.recordKnownVehicle("connection", (short) 7, 0L);
        policy.forgetPlayer((short) 3);

        policy.forgetConnection("connection");

        assertThat(policy.knownPlayerCount()).isZero();
        assertThat(policy.knownVehicleCount()).isZero();
        assertThat(policy.knownPlayerConnections()).isZero();
    }

    @Test
    void identicalExtraInfoBurstsAreDeduplicated() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);

        assertThat(policy.acceptExtraInfo("connection", "player", 11, 0L))
                .as("first copy")
                .isTrue();
        assertThat(policy.acceptExtraInfo("connection", "player", 11, 50L))
                .as("duplicate inside the burst window")
                .isFalse();
        assertThat(policy.acceptExtraInfo("connection", "player", 12, 60L))
                .as("changed state is sent")
                .isTrue();
        assertThat(policy.acceptExtraInfo("connection", "player", 12,
                JoinPrivacyGuardPolicy.EXTRA_INFO_DEDUPE_MILLIS + 100L))
                .as("the same state is refreshed after the window")
                .isTrue();
    }

    @Test
    void extraInfoDeduplicationIsIndependentPerConnection() {
        JoinPrivacyGuardPolicy policy = new JoinPrivacyGuardPolicy(true, true, true);

        assertThat(policy.acceptExtraInfo("first", "player", 11, 0L)).isTrue();
        assertThat(policy.acceptExtraInfo("second", "player", 11, 0L))
                .as("another connection still needs its first copy")
                .isTrue();
    }
}
