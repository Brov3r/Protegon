package com.brov3r.protegon.modules;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure visibility and known-set policy for world map symbol privacy.
 *
 * <p>The policy mirrors the client-side rules used by
 * {@code WorldMapBaseSymbol.isVisible}: system and private symbols are always visible,
 * while a shared symbol is visible to its author, to everyone, to members of the author's
 * faction or safehouse, or to players listed on the symbol. The module decides which of
 * those vanilla rules are enabled.</p>
 *
 * <p>The policy also remembers which symbol identifiers were actually sent to each
 * connection. Updates use that knowledge so a client is never told to modify a symbol it
 * never received and is told to remove a symbol that has become invisible.</p>
 *
 * <p>No game classes are referenced here, so every rule and the known-set bookkeeping can
 * be tested without a running server.</p>
 */
public final class WorldMapPrivacyPolicy {
    private final boolean allowPrivileged;
    private final boolean includeAuthor;
    private final boolean includeEveryone;
    private final boolean includeFaction;
    private final boolean includeSafehouse;
    private final boolean includePlayers;
    private final Map<Object, Set<Integer>> known = new HashMap<>();

    /**
     * Creates a policy from the module configuration.
     *
     * @param allowPrivileged whether privileged viewers may see every shared symbol
     * @param includeAuthor   whether the author always sees the symbol
     * @param includeEveryone whether symbols shared with everyone are visible
     * @param includeFaction  whether symbols shared with the author's faction are visible
     * @param includeSafehouse whether symbols shared with the author's safehouse are visible
     * @param includePlayers  whether symbols shared with explicitly listed players are visible
     */
    public WorldMapPrivacyPolicy(
            boolean allowPrivileged,
            boolean includeAuthor,
            boolean includeEveryone,
            boolean includeFaction,
            boolean includeSafehouse,
            boolean includePlayers
    ) {
        this.allowPrivileged = allowPrivileged;
        this.includeAuthor = includeAuthor;
        this.includeEveryone = includeEveryone;
        this.includeFaction = includeFaction;
        this.includeSafehouse = includeSafehouse;
        this.includePlayers = includePlayers;
    }

    /**
     * Checks whether a viewer may receive one world map symbol.
     *
     * <p>Symbols that are not shared are system or private annotations and are not filtered.
     * A shared symbol is evaluated against the enabled vanilla sharing rules. Missing
     * viewer data fails closed, so a shared symbol is never sent when the recipient cannot
     * be identified.</p>
     *
     * @param symbol symbol data to evaluate, or {@code null}
     * @param viewer receiving client data, or {@code null}
     * @return {@code true} when the symbol may be serialized for the viewer
     */
    public boolean isVisible(SymbolView symbol, Viewer viewer) {
        if (symbol == null) {
            return false;
        }
        if (!symbol.shared()) {
            return true;
        }
        if (viewer == null) {
            return false;
        }

        String username = viewer.username();
        if (username == null || username.isBlank()) {
            return false;
        }

        if (includeAuthor && username.equals(symbol.author())) {
            return true;
        }
        if (allowPrivileged && viewer.privileged()) {
            return true;
        }
        if (symbol.everyone()) {
            return includeEveryone;
        }
        if (includeFaction && symbol.faction()
                && sameNonNull(viewer.faction(), symbol.authorFaction())) {
            return true;
        }
        if (includeSafehouse && symbol.safehouse()
                && sameNonNull(viewer.safehouse(), symbol.authorSafehouse())) {
            return true;
        }
        return includePlayers && symbol.players().contains(username);
    }

    /**
     * Decides how an update should be delivered to one connection.
     *
     * <p>An add is sent to a visible recipient and recorded as known. A remove is sent only
     * to a recipient that knows the symbol. A modify is forwarded only when the symbol is
     * both known and visible; a symbol that became invisible is removed instead. A
     * set-private notification is sent only to a recipient that knows the symbol. An
     * unknown update is ignored without changing the known set.</p>
     *
     * @param action  update opcode, or {@code null}
     * @param known   whether the recipient already knows the symbol
     * @param visible whether the recipient may currently see the symbol
     * @return delivery decision and the resulting known flag
     */
    public UpdateDecision decideUpdate(UpdateAction action, boolean known, boolean visible) {
        if (action == null) {
            return new UpdateDecision(false, false, known);
        }

        return switch (action) {
            case ADD -> visible
                    ? new UpdateDecision(true, false, true)
                    : new UpdateDecision(false, false, false);
            case REMOVE -> known
                    ? new UpdateDecision(true, false, false)
                    : new UpdateDecision(false, false, false);
            case MODIFY -> {
                if (known && visible) {
                    yield new UpdateDecision(true, false, true);
                }
                if (known) {
                    yield new UpdateDecision(false, true, false);
                }
                yield new UpdateDecision(false, false, false);
            }
            case SET_PRIVATE -> known
                    ? new UpdateDecision(true, false, false)
                    : new UpdateDecision(false, false, false);
        };
    }

    /**
     * Records that a symbol was successfully sent to a connection.
     *
     * @param connection receiving connection
     * @param symbolId   sent symbol identifier
     */
    public synchronized void markKnown(Object connection, int symbolId) {
        if (connection == null) {
            return;
        }
        known.computeIfAbsent(connection, ignored -> new HashSet<>()).add(symbolId);
    }

    /**
     * Forgets one symbol for a connection after it was removed from the client.
     *
     * @param connection receiving connection
     * @param symbolId   removed symbol identifier
     */
    public synchronized void forgetKnown(Object connection, int symbolId) {
        Set<Integer> symbols = known.get(connection);
        if (symbols == null) {
            return;
        }

        symbols.remove(symbolId);
        if (symbols.isEmpty()) {
            known.remove(connection);
        }
    }

    /**
     * Replaces the known set with the symbols contained in a fresh snapshot.
     *
     * <p>This is used after the login snapshot, where the client symbol set is rebuilt
     * from scratch. Stale identifiers from an earlier session cannot be forwarded.</p>
     *
     * @param connection receiving connection
     * @param symbolIds  identifiers actually written to the snapshot
     */
    public synchronized void replaceKnown(Object connection, Set<Integer> symbolIds) {
        if (connection == null) {
            return;
        }
        if (symbolIds == null || symbolIds.isEmpty()) {
            known.remove(connection);
            return;
        }
        known.put(connection, new HashSet<>(symbolIds));
    }

    /**
     * Checks whether a connection already received one symbol.
     *
     * @param connection receiving connection
     * @param symbolId   symbol identifier
     * @return {@code true} when the symbol is part of the connection's known set
     */
    public synchronized boolean isKnown(Object connection, int symbolId) {
        Set<Integer> symbols = known.get(connection);
        return symbols != null && symbols.contains(symbolId);
    }

    /**
     * Forgets every symbol announced to one connection.
     *
     * @param connection disconnecting connection
     */
    public synchronized void forgetConnection(Object connection) {
        known.remove(connection);
    }

    /**
     * Returns the number of symbols currently known to one connection.
     *
     * @param connection connection to inspect
     * @return known symbol count, or zero when the connection is unknown
     */
    public synchronized int knownCount(Object connection) {
        Set<Integer> symbols = known.get(connection);
        return symbols == null ? 0 : symbols.size();
    }

    private static boolean sameNonNull(Object left, Object right) {
        return left != null && right != null && left.equals(right);
    }

    /**
     * World map update opcodes that can be filtered.
     */
    public enum UpdateAction {
        /**
         * A shared symbol was added on the server.
         */
        ADD,
        /**
         * A shared symbol was removed on the server.
         */
        REMOVE,
        /**
         * A shared symbol or its sharing settings were modified.
         */
        MODIFY,
        /**
         * A shared symbol was turned into a private local symbol.
         */
        SET_PRIVATE
    }

    /**
     * Delivery decision for one update and one connection.
     *
     * @param sendPacket  whether the prepared update packet must be sent
     * @param sendRemoval whether a removal packet must be synthesized and sent
     * @param known       whether the symbol must be recorded as known afterwards
     */
    public record UpdateDecision(boolean sendPacket, boolean sendRemoval, boolean known) {
    }

    /**
     * Immutable shared-symbol data needed by the visibility policy.
     *
     * @param shared         whether the symbol carries server sharing data
     * @param author         author username, or an empty string when unknown
     * @param everyone       whether the symbol is shared with everyone
     * @param faction        whether the symbol is shared with the author's faction
     * @param safehouse      whether the symbol is shared with the author's safehouse
     * @param players        explicitly listed player usernames
     * @param authorFaction  author faction identity, or {@code null}
     * @param authorSafehouse author safehouse identity, or {@code null}
     */
    public record SymbolView(
            boolean shared,
            String author,
            boolean everyone,
            boolean faction,
            boolean safehouse,
            Set<String> players,
            Object authorFaction,
            Object authorSafehouse
    ) {
        /**
         * Creates a view and defensively copies mutable inputs.
         *
         * @param shared         whether the symbol is shared
         * @param author         author username, or {@code null}
         * @param everyone       whether the symbol is shared with everyone
         * @param faction        whether the symbol is shared with the author's faction
         * @param safehouse      whether the symbol is shared with the author's safehouse
         * @param players        explicitly listed player usernames, or {@code null}
         * @param authorFaction  author faction identity, or {@code null}
         * @param authorSafehouse author safehouse identity, or {@code null}
         */
        public SymbolView {
            author = author == null ? "" : author;
            players = players == null ? Set.of() : Set.copyOf(players);
        }
    }

    /**
     * Immutable data describing the receiving client.
     *
     * @param username   account username, or an empty string when unknown
     * @param privileged whether the client has a privileged role
     * @param faction    the client's faction identity, or {@code null}
     * @param safehouse  the client's safehouse identity, or {@code null}
     */
    public record Viewer(String username, boolean privileged, Object faction, Object safehouse) {
        /**
         * Normalizes a missing username to an empty string.
         *
         * @param username   account username, or {@code null}
         * @param privileged whether the client has a privileged role
         * @param faction    the client's faction identity, or {@code null}
         * @param safehouse  the client's safehouse identity, or {@code null}
         */
        public Viewer {
            username = username == null ? "" : username;
        }
    }
}
