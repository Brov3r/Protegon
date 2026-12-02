package com.brov3r.protegon.modules;

import com.brov3r.protegon.modules.SafehousePrivacyPolicy.KnownUpdate;
import com.brov3r.protegon.modules.SafehousePrivacyPolicy.SafehouseBounds;
import com.brov3r.protegon.modules.SafehousePrivacyPolicy.SafehouseView;
import com.brov3r.protegon.modules.SafehousePrivacyPolicy.Viewer;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies safehouse visibility decisions and known-set bookkeeping without a game.
 */
class SafehousePrivacyPolicyTest {

    @Test
    void ownerSeesOwnedSafehouseAtAnyDistance() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);

        assertThat(policy.isVisible(
                view("alice", Set.of(), 0, 0, 10, 10),
                new Viewer("alice", 1000.0d, 1000.0d, 0.0d, false)
        )).isTrue();
    }

    @Test
    void memberSeesSafehouseAtAnyDistance() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);

        assertThat(policy.isVisible(
                view("alice", Set.of("bob"), 0, 0, 10, 10),
                new Viewer("bob", 1000.0d, 1000.0d, 0.0d, false)
        )).isTrue();
    }

    @Test
    void foreignSafehouseInsideRadiusIsVisible() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);

        assertThat(policy.isVisible(
                view("alice", Set.of(), 0, 0, 10, 10),
                new Viewer("bob", 20.0d, 5.0d, 0.0d, false)
        )).isTrue();
    }

    @Test
    void foreignSafehouseOutsideRadiusIsHidden() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);

        assertThat(policy.isVisible(
                view("alice", Set.of(), 0, 0, 10, 10),
                new Viewer("bob", 30.0d, 30.0d, 0.0d, false)
        )).isFalse();
    }

    @Test
    void radiusIsMeasuredToNearestRectangleEdge() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);
        SafehouseView safehouse = view("alice", Set.of(), 0, 0, 10, 10);

        assertThat(policy.isVisible(
                safehouse,
                new Viewer("bob", 20.0d, 5.0d, 0.0d, false)
        )).as("exact radius boundary").isTrue();
        assertThat(policy.isVisible(
                safehouse,
                new Viewer("bob", 20.001d, 5.0d, 0.0d, false)
        )).as("just outside the radius").isFalse();
        assertThat(policy.isVisible(
                safehouse,
                new Viewer("bob", 5.0d, 5.0d, 0.0d, false)
        )).as("viewer inside the rectangle").isTrue();
    }

    @Test
    void privilegedViewerSeesEverySafehouseWhenAllowed() {
        SafehousePrivacyPolicy allowed = policy(10.0d, true, true, true);
        SafehousePrivacyPolicy denied = policy(10.0d, false, true, true);
        SafehouseView safehouse = view("alice", Set.of(), 0, 0, 10, 10);
        Viewer privileged = new Viewer("staff", 1000.0d, 1000.0d, 0.0d, true);

        assertThat(allowed.isVisible(safehouse, privileged)).isTrue();
        assertThat(denied.isVisible(safehouse, privileged)).isFalse();
    }

    @Test
    void ownedAndMemberAutomaticVisibilityCanBeDisabled() {
        SafehousePrivacyPolicy policy = policy(10.0d, false, false, false);
        Viewer viewer = new Viewer("alice", 1000.0d, 1000.0d, 0.0d, false);

        assertThat(policy.isVisible(view("alice", Set.of(), 0, 0, 10, 10), viewer))
                .as("owned visibility disabled").isFalse();
        assertThat(policy.isVisible(view("bob", Set.of("alice"), 0, 0, 10, 10), viewer))
                .as("member visibility disabled").isFalse();
    }

    @Test
    void floorBoundsRestrictNearbyVisibility() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);
        SafehouseView safehouse = new SafehouseView(
                "alice",
                Set.of(),
                new SafehouseBounds(0, 0, 10, 10, 0.0d, 1.0d)
        );

        assertThat(policy.isVisible(
                safehouse,
                new Viewer("bob", 5.0d, 5.0d, 1.0d, false)
        )).isTrue();
        assertThat(policy.isVisible(
                safehouse,
                new Viewer("bob", 5.0d, 5.0d, 2.0d, false)
        )).isFalse();
    }

    @Test
    void missingViewerPositionCannotSeeForeignSafehouse() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);

        assertThat(policy.isVisible(
                view("alice", Set.of(), 0, 0, 10, 10),
                new Viewer("bob", Double.NaN, Double.NaN, Double.NaN, false)
        )).isFalse();
    }

    @Test
    void knownSetAddsNewAndReleasesMissingSafehouses() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);
        Object connection = new Object();

        KnownUpdate first = policy.computeUpdate(connection, Set.of(1, 2));
        assertThat(first.added()).containsExactlyInAnyOrder(1, 2);
        assertThat(first.removed()).isEmpty();

        policy.markKnown(connection, 1);
        policy.markKnown(connection, 2);
        assertThat(policy.knownCount(connection)).isEqualTo(2);

        assertThat(policy.computeUpdate(connection, Set.of(1, 2)).isEmpty()).isTrue();

        KnownUpdate change = policy.computeUpdate(connection, Set.of(2, 3));
        assertThat(change.added()).containsExactly(3);
        assertThat(change.removed()).containsExactly(1);

        policy.forgetKnown(connection, 1);
        assertThat(policy.computeUpdate(connection, Set.of(2, 3)).added()).containsExactly(3);

        policy.forgetConnection(connection);
        assertThat(policy.knownCount(connection)).isZero();
        assertThat(policy.computeUpdate(connection, Set.of(3)).added()).containsExactly(3);
    }

    @Test
    void knownSetTracksPerConnection() {
        SafehousePrivacyPolicy policy = policy(10.0d, true, true, true);
        Object first = new Object();
        Object second = new Object();

        policy.markKnown(first, 1);
        policy.markKnown(second, 2);

        assertThat(policy.isKnown(first, 1)).isTrue();
        assertThat(policy.isKnown(first, 2)).isFalse();
        assertThat(policy.isKnown(second, 2)).isTrue();

        policy.forgetKnown(second, 2);
        assertThat(policy.isKnown(second, 2)).isFalse();
    }

    private static SafehousePrivacyPolicy policy(
            double maxDistance,
            boolean allowPrivileged,
            boolean includeOwned,
            boolean includeMember
    ) {
        return new SafehousePrivacyPolicy(maxDistance, allowPrivileged, includeOwned, includeMember);
    }

    private static SafehouseView view(
            String owner,
            Set<String> members,
            double minX,
            double minY,
            double maxX,
            double maxY
    ) {
        return new SafehouseView(
                owner,
                members,
                new SafehouseBounds(minX, minY, maxX, maxY, null, null)
        );
    }
}
