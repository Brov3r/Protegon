package com.brov3r.protegon.modules;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Validates a client-supplied character profile against server-side hard invariants.
 *
 * <p>The validator works on immutable snapshots instead of game objects so the rules can
 * be tested without starting the game. Traits are matched by their normalized registry
 * id; mutual exclusion is evaluated from the server-side trait definitions supplied by
 * the caller.</p>
 */
final class CharacterTraitValidator {

    /**
     * Prevents instantiation of the static validator.
     *
     * @throws UnsupportedOperationException always
     */
    private CharacterTraitValidator() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Hard invariants that a legitimate character creation must satisfy.
     */
    enum Violation {
        UNKNOWN_TRAIT,
        DUPLICATE_TRAIT,
        DISABLED_IN_MULTIPLAYER,
        MUTUALLY_EXCLUSIVE,
        INVALID_XP_BOOST
    }

    /**
     * Immutable view of one server-side trait definition.
     *
     * @param id                       normalized registry id, or {@code null} for an unknown trait
     * @param disabledInMultiplayer    whether the trait is disabled in multiplayer
     * @param mutuallyExclusiveIds     normalized ids of traits that conflict with this one
     */
    record TraitSnapshot(
            String id,
            boolean disabledInMultiplayer,
            Set<String> mutuallyExclusiveIds
    ) {
        TraitSnapshot {
            id = normalize(id);
            Set<String> normalized = new HashSet<>();
            if (mutuallyExclusiveIds != null) {
                for (String exclusiveId : mutuallyExclusiveIds) {
                    String normalizedId = normalize(exclusiveId);
                    if (normalizedId != null) {
                        normalized.add(normalizedId);
                    }
                }
            }
            mutuallyExclusiveIds = Set.copyOf(normalized);
        }

        /**
         * Creates a snapshot for a trait id that could not be resolved by the server.
         *
         * @return snapshot whose id is {@code null}
         */
        static TraitSnapshot unknown() {
            return new TraitSnapshot(null, false, Set.of());
        }
    }

    /**
     * Finds the first hard invariant violated by the supplied profile.
     *
     * @param traits    trait snapshots; a {@code null} element or {@code null} id means an
     *                  unknown trait
     * @param xpBoosts  XP boost values keyed by perk id; only the values are validated
     * @return the first violation, or an empty optional when the profile is valid
     */
    static Optional<Violation> findViolation(
            List<TraitSnapshot> traits,
            Map<String, Integer> xpBoosts
    ) {
        if (traits != null) {
            Set<String> seen = new HashSet<>();
            List<TraitSnapshot> resolved = new ArrayList<>(traits.size());

            for (TraitSnapshot trait : traits) {
                if (trait == null || trait.id() == null) {
                    return Optional.of(Violation.UNKNOWN_TRAIT);
                }
                if (!seen.add(trait.id())) {
                    return Optional.of(Violation.DUPLICATE_TRAIT);
                }
                if (trait.disabledInMultiplayer()) {
                    return Optional.of(Violation.DISABLED_IN_MULTIPLAYER);
                }
                resolved.add(trait);
            }

            for (int i = 0; i < resolved.size(); i++) {
                for (int j = i + 1; j < resolved.size(); j++) {
                    if (conflicts(resolved.get(i), resolved.get(j))) {
                        return Optional.of(Violation.MUTUALLY_EXCLUSIVE);
                    }
                }
            }
        }

        if (xpBoosts != null) {
            for (Map.Entry<String, Integer> entry : xpBoosts.entrySet()) {
                Integer value = entry.getValue();
                if (value == null || !isValidPerkLevel(value)) {
                    return Optional.of(Violation.INVALID_XP_BOOST);
                }
            }
        }

        return Optional.empty();
    }

    /**
     * Checks whether a perk boost level is inside the vanilla contract.
     *
     * @param level perk boost level
     * @return {@code true} when the level is between 0 and 10 inclusive
     */
    static boolean isValidPerkLevel(int level) {
        return level >= 0 && level <= 10;
    }

    private static boolean conflicts(TraitSnapshot first, TraitSnapshot second) {
        return first.mutuallyExclusiveIds().contains(second.id())
                || second.mutuallyExclusiveIds().contains(first.id());
    }

    private static String normalize(String id) {
        String trimmed = id == null ? null : id.trim();
        return trimmed == null || trimmed.isEmpty()
                ? null
                : trimmed.toLowerCase(Locale.ROOT);
    }
}
