package com.brov3r.protegon.modules;

import com.brov3r.protegon.modules.WorldMapPrivacyPolicy.UpdateAction;
import com.brov3r.protegon.modules.WorldMapPrivacyPolicy.UpdateDecision;
import com.brov3r.protegon.modules.WorldMapPrivacyPolicy.SymbolView;
import com.brov3r.protegon.modules.WorldMapPrivacyPolicy.Viewer;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies world map symbol visibility and known-set decisions without a game.
 */
class WorldMapPrivacyPolicyTest {
    private static final Object FACTION_A = new Object();
    private static final Object FACTION_B = new Object();
    private static final Object SAFEHOUSE_A = new Object();
    private static final Object SAFEHOUSE_B = new Object();

    @Test
    void authorSeesOwnSharedSymbol() {
        WorldMapPrivacyPolicy policy = policy(true, true, false, false, false, false);

        assertThat(policy.isVisible(shared("alice", false, false, false, Set.of(), null, null),
                viewer("alice"))).isTrue();
        assertThat(policy.isVisible(shared("alice", false, false, false, Set.of(), null, null),
                viewer("bob"))).isFalse();
    }

    @Test
    void authorVisibilityCanBeDisabled() {
        WorldMapPrivacyPolicy policy = policy(false, false, false, false, false, false);

        assertThat(policy.isVisible(shared("alice", false, false, false, Set.of(), null, null),
                viewer("alice"))).isFalse();
    }

    @Test
    void everyoneSymbolIsVisibleToEveryIdentifiedViewer() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);

        assertThat(policy.isVisible(shared("alice", true, false, false, Set.of(), null, null),
                viewer("bob"))).isTrue();
    }

    @Test
    void everyoneCategoryCanBeDisabledEvenWhenOtherFlagsAreAlsoSet() {
        WorldMapPrivacyPolicy policy = policy(false, false, false, true, true, true);
        SymbolView symbol = shared("alice", true, true, true, Set.of("bob"), FACTION_A, SAFEHOUSE_A);

        assertThat(policy.isVisible(symbol, new Viewer("bob", false, FACTION_A, SAFEHOUSE_A)))
                .isFalse();
    }

    @Test
    void factionSymbolIsVisibleOnlyToMembersOfTheAuthorFaction() {
        WorldMapPrivacyPolicy policy = policy(false, false, false, true, false, false);
        SymbolView symbol = shared("alice", false, true, false, Set.of(), FACTION_A, null);

        assertThat(policy.isVisible(symbol, new Viewer("bob", false, FACTION_A, null))).isTrue();
        assertThat(policy.isVisible(symbol, new Viewer("bob", false, FACTION_B, null))).isFalse();
        assertThat(policy.isVisible(symbol, new Viewer("bob", false, null, null))).isFalse();
    }

    @Test
    void safehouseSymbolIsVisibleOnlyToMembersOfTheAuthorSafehouse() {
        WorldMapPrivacyPolicy policy = policy(false, false, false, false, true, false);
        SymbolView symbol = shared("alice", false, false, true, Set.of(), null, SAFEHOUSE_A);

        assertThat(policy.isVisible(symbol, new Viewer("bob", false, null, SAFEHOUSE_A))).isTrue();
        assertThat(policy.isVisible(symbol, new Viewer("bob", false, null, SAFEHOUSE_B))).isFalse();
        assertThat(policy.isVisible(symbol, new Viewer("bob", false, null, null))).isFalse();
    }

    @Test
    void explicitPlayerListGrantsVisibility() {
        WorldMapPrivacyPolicy policy = policy(false, false, false, false, false, true);
        SymbolView symbol = shared("alice", false, false, false, Set.of("bob"), null, null);

        assertThat(policy.isVisible(symbol, viewer("bob"))).isTrue();
        assertThat(policy.isVisible(symbol, viewer("carol"))).isFalse();
    }

    @Test
    void sharedRulesCanBeDisabled() {
        WorldMapPrivacyPolicy policy = policy(false, false, false, false, false, false);
        SymbolView symbol = shared("alice", true, true, true, Set.of("bob"), FACTION_A, SAFEHOUSE_A);

        assertThat(policy.isVisible(symbol, new Viewer("bob", false, FACTION_A, SAFEHOUSE_A)))
                .isFalse();
    }

    @Test
    void systemAndPrivateSymbolsAreNotFiltered() {
        WorldMapPrivacyPolicy policy = policy(false, false, false, false, false, false);
        SymbolView local = new SymbolView(false, "", false, false, false, Set.of(), null, null);

        assertThat(policy.isVisible(local, viewer("alice"))).isTrue();
        assertThat(policy.isVisible(local, null)).isTrue();
    }

    @Test
    void privilegedViewerSeesEverySharedSymbolWhenAllowed() {
        WorldMapPrivacyPolicy allowed = policy(true, false, false, false, false, false);
        WorldMapPrivacyPolicy denied = policy(false, false, false, false, false, false);
        SymbolView symbol = shared("alice", false, false, false, Set.of(), null, null);
        Viewer privileged = new Viewer("staff", true, null, null);

        assertThat(allowed.isVisible(symbol, privileged)).isTrue();
        assertThat(denied.isVisible(symbol, privileged)).isFalse();
    }

    @Test
    void missingOrBlankViewerFailsClosedForSharedSymbols() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);
        SymbolView symbol = shared("alice", true, true, true, Set.of("bob"), FACTION_A, SAFEHOUSE_A);

        assertThat(policy.isVisible(symbol, null)).isFalse();
        assertThat(policy.isVisible(symbol, new Viewer("", false, FACTION_A, SAFEHOUSE_A)))
                .isFalse();
        assertThat(policy.isVisible(symbol, new Viewer("   ", true, FACTION_A, SAFEHOUSE_A)))
                .isFalse();
    }

    @Test
    void knownSetTracksAndReplacesSymbols() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);
        Object connection = new Object();

        policy.markKnown(connection, 1);
        policy.markKnown(connection, 2);
        assertThat(policy.isKnown(connection, 1)).isTrue();
        assertThat(policy.isKnown(connection, 2)).isTrue();
        assertThat(policy.knownCount(connection)).isEqualTo(2);

        policy.forgetKnown(connection, 1);
        assertThat(policy.isKnown(connection, 1)).isFalse();
        assertThat(policy.knownCount(connection)).isEqualTo(1);

        policy.replaceKnown(connection, Set.of(3, 4));
        assertThat(policy.isKnown(connection, 2)).isFalse();
        assertThat(policy.isKnown(connection, 3)).isTrue();
        assertThat(policy.isKnown(connection, 4)).isTrue();

        policy.forgetConnection(connection);
        assertThat(policy.knownCount(connection)).isZero();
    }

    @Test
    void addIsSentOnlyWhenVisibleAndBecomesKnown() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);

        UpdateDecision visible = policy.decideUpdate(UpdateAction.ADD, false, true);
        assertThat(visible.sendPacket()).isTrue();
        assertThat(visible.sendRemoval()).isFalse();
        assertThat(visible.known()).isTrue();

        UpdateDecision hidden = policy.decideUpdate(UpdateAction.ADD, false, false);
        assertThat(hidden.sendPacket()).isFalse();
        assertThat(hidden.sendRemoval()).isFalse();
        assertThat(hidden.known()).isFalse();
    }

    @Test
    void removeIsSentOnlyToClientsThatKnowTheSymbol() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);

        UpdateDecision known = policy.decideUpdate(UpdateAction.REMOVE, true, false);
        assertThat(known.sendPacket()).isTrue();
        assertThat(known.sendRemoval()).isFalse();
        assertThat(known.known()).isFalse();

        UpdateDecision unknown = policy.decideUpdate(UpdateAction.REMOVE, false, false);
        assertThat(unknown.sendPacket()).isFalse();
        assertThat(unknown.sendRemoval()).isFalse();
    }

    @Test
    void modifyForwardsKnownVisibleAndRemovesKnownInvisible() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);

        UpdateDecision visible = policy.decideUpdate(UpdateAction.MODIFY, true, true);
        assertThat(visible.sendPacket()).isTrue();
        assertThat(visible.sendRemoval()).isFalse();
        assertThat(visible.known()).isTrue();

        UpdateDecision invisible = policy.decideUpdate(UpdateAction.MODIFY, true, false);
        assertThat(invisible.sendPacket()).isFalse();
        assertThat(invisible.sendRemoval()).isTrue();
        assertThat(invisible.known()).isFalse();
    }

    @Test
    void modifyIsSkippedForUnknownSymbol() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);

        UpdateDecision visibleButUnknown = policy.decideUpdate(UpdateAction.MODIFY, false, true);
        assertThat(visibleButUnknown.sendPacket()).isFalse();
        assertThat(visibleButUnknown.sendRemoval()).isFalse();
        assertThat(visibleButUnknown.known()).isFalse();
    }

    @Test
    void setPrivateIsSentOnlyToClientsThatKnowTheSymbol() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);

        UpdateDecision known = policy.decideUpdate(UpdateAction.SET_PRIVATE, true, true);
        assertThat(known.sendPacket()).isTrue();
        assertThat(known.known()).isFalse();

        UpdateDecision unknown = policy.decideUpdate(UpdateAction.SET_PRIVATE, false, true);
        assertThat(unknown.sendPacket()).isFalse();
        assertThat(unknown.known()).isFalse();
    }

    @Test
    void unknownUpdateKeepsKnownState() {
        WorldMapPrivacyPolicy policy = policy(true, true, true, true, true, true);

        UpdateDecision decision = policy.decideUpdate(null, true, true);
        assertThat(decision.sendPacket()).isFalse();
        assertThat(decision.sendRemoval()).isFalse();
        assertThat(decision.known()).isTrue();
    }

    private static WorldMapPrivacyPolicy policy(
            boolean allowPrivileged,
            boolean includeAuthor,
            boolean includeEveryone,
            boolean includeFaction,
            boolean includeSafehouse,
            boolean includePlayers
    ) {
        return new WorldMapPrivacyPolicy(
                allowPrivileged,
                includeAuthor,
                includeEveryone,
                includeFaction,
                includeSafehouse,
                includePlayers
        );
    }

    private static Viewer viewer(String username) {
        return new Viewer(username, false, null, null);
    }

    private static SymbolView shared(
            String author,
            boolean everyone,
            boolean faction,
            boolean safehouse,
            Set<String> players,
            Object authorFaction,
            Object authorSafehouse
    ) {
        return new SymbolView(
                true,
                author,
                everyone,
                faction,
                safehouse,
                players,
                authorFaction,
                authorSafehouse
        );
    }
}
