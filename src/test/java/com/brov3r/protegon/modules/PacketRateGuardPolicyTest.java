package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the pure packet rate policy: limits, escalation, exemptions, and cleanup.
 */
class PacketRateGuardPolicyTest {

    @Test
    void globalBucketAllowsBurstAndDropsExcess() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                2.0d, 3.0d, true, 5, 10, Map.of());

        assertThat(policy.evaluate("connection", "ChatMessageFromPlayer", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "ChatMessageFromPlayer", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "ChatMessageFromPlayer", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "ChatMessageFromPlayer", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);
    }

    @Test
    void globalAndPerTypeBucketsAreCheckedIndependently() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                100.0d, 100.0d, true, 5, 10, Map.of("Chat", 2, "Item", 3));

        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("third chat packet exceeds the per-type bucket")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);

        assertThat(policy.evaluate("connection", "Item", 0L, false))
                .as("another type has its own bucket")
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Item", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Item", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Item", 0L, false))
                .as("fourth item packet exceeds the per-type bucket")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);
    }

    @Test
    void uncoveredTypeUsesOnlyTheGlobalBucket() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                1.0d, 2.0d, true, 5, 10, Map.of("Chat", 1));

        assertThat(policy.evaluate("connection", "Other", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Other", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Other", 0L, false))
                .as("global burst is exhausted")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);
    }

    @Test
    void violationsEscalateAfterTheConfiguredThreshold() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                1.0d, 1.0d, true, 3, 10, Map.of());

        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("initial token")
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("violation 1")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("violation 2")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("violation 3 reaches the threshold")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP_AND_PUNISH);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("violations restart after punishment")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);
    }

    @Test
    void violationsCanEscalateWithoutDroppingPackets() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                1.0d, 1.0d, false, 2, 10, Map.of());

        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("violation 1 without a drop")
                .isEqualTo(PacketRateGuardPolicy.Outcome.LOG_ONLY);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("violation 2 without a drop")
                .isEqualTo(PacketRateGuardPolicy.Outcome.PUNISH);
    }

    @Test
    void violationsOutsideTheWindowAreForgotten() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                1.0d, 1.0d, true, 2, 1, Map.of());

        policy.evaluate("connection", "Chat", 0L, false);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("violation 1 at the start")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);

        assertThat(policy.evaluate("connection", "Chat", 2_000L, false))
                .as("refilled bucket admits a packet")
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Chat", 2_000L, false))
                .as("the old violation expired, so this is violation 1")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);
        assertThat(policy.evaluate("connection", "Chat", 2_000L, false))
                .as("violation 2 inside the new window")
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP_AND_PUNISH);
    }

    @Test
    void exemptKeysBypassLimitsWithoutConsumingTokens() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                1.0d, 1.0d, true, 5, 10, Map.of());

        for (int attempt = 0; attempt < 10; attempt++) {
            assertThat(policy.evaluate("connection", "Chat", 0L, true))
                    .as("exempt attempt %s", attempt + 1)
                    .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        }
        assertThat(policy.trackedKeys())
                .as("exempt traffic creates no state")
                .isZero();

        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .as("the full bucket is still available")
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", "Chat", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.DROP);
    }

    @Test
    void missingInputsFailOpen() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                1.0d, 1.0d, true, 1, 10, Map.of());

        assertThat(policy.evaluate(null, "Chat", 0L, false)).isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", null, 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.evaluate("connection", " ", 0L, false))
                .isEqualTo(PacketRateGuardPolicy.Outcome.ALLOW);
        assertThat(policy.trackedKeys()).isZero();
    }

    @Test
    void staleConnectionStateIsPurged() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                100.0d, 10.0d, true, 5, 10, Map.of());

        policy.evaluate("old-connection", "Chat", 0L, false);
        assertThat(policy.trackedKeys()).isEqualTo(1);

        policy.evaluate("new-connection", "Chat", 61_000L, false);

        assertThat(policy.trackedKeys())
                .as("idle connection older than 60 seconds is removed")
                .isEqualTo(1);
    }

    @Test
    void loggingIsRateLimitedPerKey() {
        PacketRateGuardPolicy<String> policy = new PacketRateGuardPolicy<>(
                1.0d, 1.0d, true, 5, 10, Map.of());

        policy.evaluate("connection", "Chat", 0L, false);

        assertThat(policy.shouldLog("connection", 0L, 1_000L)).isTrue();
        assertThat(policy.shouldLog("connection", 500L, 1_000L)).isFalse();
        assertThat(policy.shouldLog("connection", 1_000L, 1_000L)).isTrue();
    }
}
