package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies trait and XP boost invariants used by the character guard.
 */
class CharacterTraitValidatorTest {

    @Test
    void validProfileHasNoViolation() {
        List<CharacterTraitValidator.TraitSnapshot> traits = List.of(
                trait("base:strong"),
                trait("base:fastlearner")
        );

        assertThat(CharacterTraitValidator.findViolation(traits, Map.of("fitness", 0, "strength", 10)))
                .isEmpty();
    }

    @Test
    void unknownTraitIsRejected() {
        List<CharacterTraitValidator.TraitSnapshot> traits = List.of(
                CharacterTraitValidator.TraitSnapshot.unknown()
        );

        assertThat(CharacterTraitValidator.findViolation(traits, Map.of()))
                .contains(CharacterTraitValidator.Violation.UNKNOWN_TRAIT);
    }

    @Test
    void duplicateTraitIsRejected() {
        List<CharacterTraitValidator.TraitSnapshot> traits = List.of(
                trait("base:strong"),
                trait("BASE:STRONG")
        );

        assertThat(CharacterTraitValidator.findViolation(traits, Map.of()))
                .contains(CharacterTraitValidator.Violation.DUPLICATE_TRAIT);
    }

    @Test
    void multiplayerDisabledTraitIsRejected() {
        List<CharacterTraitValidator.TraitSnapshot> traits = List.of(
                new CharacterTraitValidator.TraitSnapshot("base:strong", true, Set.of())
        );

        assertThat(CharacterTraitValidator.findViolation(traits, Map.of()))
                .contains(CharacterTraitValidator.Violation.DISABLED_IN_MULTIPLAYER);
    }

    @Test
    void mutuallyExclusiveTraitsAreRejected() {
        List<CharacterTraitValidator.TraitSnapshot> traits = List.of(
                new CharacterTraitValidator.TraitSnapshot(
                        "base:strong", false, Set.of("base:weak")),
                new CharacterTraitValidator.TraitSnapshot(
                        "base:weak", false, Set.of("base:strong"))
        );

        assertThat(CharacterTraitValidator.findViolation(traits, Map.of()))
                .contains(CharacterTraitValidator.Violation.MUTUALLY_EXCLUSIVE);
    }

    @Test
    void oneSidedServerExclusionIsEnough() {
        List<CharacterTraitValidator.TraitSnapshot> traits = List.of(
                new CharacterTraitValidator.TraitSnapshot(
                        "base:athletic", false, Set.of("base:unfit")),
                trait("base:unfit")
        );

        assertThat(CharacterTraitValidator.findViolation(traits, Map.of()))
                .contains(CharacterTraitValidator.Violation.MUTUALLY_EXCLUSIVE);
    }

    @Test
    void xpBoostBoundsAreAccepted() {
        assertThat(CharacterTraitValidator.findViolation(List.of(), Map.of("fitness", 0)))
                .as("lower bound")
                .isEmpty();
        assertThat(CharacterTraitValidator.findViolation(List.of(), Map.of("fitness", 10)))
                .as("upper bound")
                .isEmpty();
    }

    @Test
    void xpBoostOutsideRangeIsRejected() {
        assertThat(CharacterTraitValidator.findViolation(List.of(), Map.of("fitness", -1)))
                .as("below zero")
                .contains(CharacterTraitValidator.Violation.INVALID_XP_BOOST);
        assertThat(CharacterTraitValidator.findViolation(List.of(), Map.of("fitness", 11)))
                .as("above ten")
                .contains(CharacterTraitValidator.Violation.INVALID_XP_BOOST);
    }

    private static CharacterTraitValidator.TraitSnapshot trait(String id) {
        return new CharacterTraitValidator.TraitSnapshot(id, false, Set.of());
    }
}
