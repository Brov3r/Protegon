package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;
import zombie.network.fields.ContainerID;

import java.lang.reflect.Field;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the pure container distance decision used by the inventory guard mixins.
 */
class InventoryGuardModuleTest {

    @Test
    void ordinaryContainerInsideLimitIsAllowed() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.ObjectContainer,
                2.0f, 0.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("object container two tiles away")
                .isFalse();
    }

    @Test
    void ordinaryContainerOutsideLimitIsRejected() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.Floor,
                4.0f, 0.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("floor pile four tiles away")
                .isTrue();
    }

    @Test
    void vehicleContainerInsideItsOwnLimitIsAllowed() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.Vehicle,
                6.0f, 0.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("vehicle six tiles away")
                .isFalse();
    }

    @Test
    void vehicleContainerOutsideItsOwnLimitIsRejected() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.ObjectInVehicle,
                8.0f, 0.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("container installed in a vehicle eight tiles away")
                .isTrue();
    }

    @Test
    void distanceEqualToLimitIsAllowed() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.WorldObject,
                3.0f, 0.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("world object exactly at the limit")
                .isFalse();
    }

    @Test
    void floorContainerChecksEveryAdvertisedSquare() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.Floor,
                0.0f, 0.0f, 0.0f,
                new int[]{2, 0},
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("floor container with nearby extra squares")
                .isFalse();

        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.Floor,
                0.0f, 0.0f, 0.0f,
                new int[]{50, 50},
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("nearby primary coordinate hiding a distant floor square")
                .isTrue();
    }

    @Test
    void nullTypeFailsOpen() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                null,
                100.0f, 100.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("unresolved container type")
                .isFalse();
    }

    @Test
    void playerOwnedContainersAreIgnored() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.PlayerInventory,
                100.0f, 100.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("player inventory")
                .isFalse();
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.InventoryContainer,
                100.0f, 100.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("bag carried by a player")
                .isFalse();
    }

    @Test
    void nonFiniteCoordinatesFailOpen() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.ObjectContainer,
                Float.NaN, 0.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                3.0d, 7.0d))
                .as("missing container position")
                .isFalse();
    }

    @Test
    void invalidLimitFailsOpen() {
        assertThat(InventoryGuardModule.isBeyondDistance(
                ContainerID.ContainerType.ObjectContainer,
                100.0f, 100.0f, 0.0f,
                0.0f, 0.0f, 0.0f,
                -1.0d, 7.0d))
                .as("negative configured limit")
                .isFalse();
    }

    @Test
    void vehicleThresholdAppliesToVehicleContainersOnly() {
        assertThat(InventoryGuardModule.distanceLimit(
                ContainerID.ContainerType.Vehicle, 3.0d, 7.0d))
                .as("vehicle limit")
                .isEqualTo(7.0d);
        assertThat(InventoryGuardModule.distanceLimit(
                ContainerID.ContainerType.ObjectContainer, 3.0d, 7.0d))
                .as("world container limit")
                .isEqualTo(3.0d);
    }

    @Test
    void packetPlayerMustBeAnOwnedConnectionSlot() {
        List<String> slots = List.of("slot");

        assertThat(InventoryGuardModule.containsPlayerIdentity(slots, "slot"))
                .as("owned packet player")
                .isTrue();
        assertThat(InventoryGuardModule.containsPlayerIdentity(slots, "intruder"))
                .as("foreign packet player")
                .isFalse();
        assertThat(InventoryGuardModule.containsPlayerIdentity(slots, null))
                .as("invalid player id leaves the packet player null")
                .isFalse();
        assertThat(InventoryGuardModule.containsPlayerIdentity(
                List.of(), (Object) Short.valueOf((short) -1)))
                .as("connection without player slots")
                .isFalse();
    }

    @Test
    void missingConnectionSlotsRejectWorldContainersOnly() {
        float[][] noPositions = new float[0][];

        assertThat(InventoryGuardModule.isBeyondAllPositions(
                ContainerID.ContainerType.ObjectContainer,
                2.0f, 0.0f, 0.0f,
                null,
                noPositions,
                3.0d, 7.0d))
                .as("world container without a player to measure from")
                .isTrue();
        assertThat(InventoryGuardModule.isBeyondAllPositions(
                ContainerID.ContainerType.PlayerInventory,
                2.0f, 0.0f, 0.0f,
                null,
                noPositions,
                3.0d, 7.0d))
                .as("player inventory without a connection slot")
                .isFalse();
        assertThat(InventoryGuardModule.isBeyondAllPositions(
                ContainerID.ContainerType.InventoryContainer,
                2.0f, 0.0f, 0.0f,
                null,
                noPositions,
                3.0d, 7.0d))
                .as("bag carried by a player without a connection slot")
                .isFalse();
    }

    @Test
    void splitScreenAllowsWhenAnySlotIsNear() {
        float[][] positions = {
                {100.0f, 100.0f, 0.0f},
                {2.0f, 0.0f, 0.0f}
        };

        assertThat(InventoryGuardModule.isBeyondAllPositions(
                ContainerID.ContainerType.ObjectContainer,
                0.0f, 0.0f, 0.0f,
                null,
                positions,
                3.0d, 7.0d))
                .as("one split-screen slot is close to the container")
                .isFalse();
    }

    @Test
    void splitScreenRejectsWhenEverySlotIsFar() {
        float[][] positions = {
                {100.0f, 100.0f, 0.0f},
                {200.0f, 200.0f, 0.0f}
        };

        assertThat(InventoryGuardModule.isBeyondAllPositions(
                ContainerID.ContainerType.ObjectContainer,
                0.0f, 0.0f, 0.0f,
                null,
                positions,
                3.0d, 7.0d))
                .as("every split-screen slot is far from the container")
                .isTrue();
    }

    @Test
    void unresolvedContainerStillUsesPacketCoordinates() {
        float[][] atOrigin = {{0.0f, 0.0f, 0.0f}};

        assertThat(InventoryGuardModule.isBeyondAllPositions(
                ContainerID.ContainerType.ObjectContainer,
                2.0f, 0.0f, 0.0f,
                null,
                atOrigin,
                3.0d, 7.0d))
                .as("unresolved container with nearby coordinates")
                .isFalse();
        assertThat(InventoryGuardModule.isBeyondAllPositions(
                ContainerID.ContainerType.ObjectContainer,
                50.0f, 50.0f, 0.0f,
                null,
                atOrigin,
                3.0d, 7.0d))
                .as("unresolved container with distant coordinates")
                .isTrue();
    }

    @Test
    void floorContainerUsesEverySquareForEverySlot() {
        float[][] positions = {
                {0.0f, 0.0f, 0.0f},
                {100.0f, 100.0f, 0.0f}
        };

        assertThat(InventoryGuardModule.isBeyondAllPositions(
                ContainerID.ContainerType.Floor,
                0.0f, 0.0f, 0.0f,
                new int[]{50, 50},
                positions,
                3.0d, 7.0d))
                .as("distant floor square is checked even with another nearby slot")
                .isTrue();
    }

    @Test
    void transactionContainerAccessFailsClosedWithoutBothFields() throws Exception {
        Field existing = InventoryGuardModule.class.getDeclaredField("CONFIG_SECTION");

        assertThat(InventoryGuardModule.hasTransactionContainerAccess(null, null))
                .as("both transaction fields missing")
                .isFalse();
        assertThat(InventoryGuardModule.hasTransactionContainerAccess(existing, null))
                .as("destination transaction field missing")
                .isFalse();
        assertThat(InventoryGuardModule.hasTransactionContainerAccess(null, existing))
                .as("source transaction field missing")
                .isFalse();
        assertThat(InventoryGuardModule.hasTransactionContainerAccess(existing, existing))
                .as("both transaction fields available")
                .isTrue();
    }
}
