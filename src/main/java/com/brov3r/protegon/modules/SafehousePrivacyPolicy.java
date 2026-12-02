package com.brov3r.protegon.modules;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure visibility and known-set policy for safehouse privacy.
 *
 * <p>The policy decides whether one client may learn about a safehouse and remembers
 * which safehouses were actually sent to each connection. It references no game classes,
 * so the visibility rules and the resync bookkeeping can be tested without a running
 * server.</p>
 *
 * <p>Owned and member safehouses can be kept visible regardless of distance. Other
 * safehouses are visible only when the viewer is close enough to the safehouse rectangle,
 * optionally on a matching floor, or when the viewer is privileged. Distance is measured
 * to the nearest edge of the rectangle rather than to its centre.</p>
 */
public final class SafehousePrivacyPolicy {
    private final double maxDistance;
    private final boolean allowPrivileged;
    private final boolean includeOwned;
    private final boolean includeMember;
    private final Map<Object, Set<Integer>> known = new HashMap<>();

    /**
     * Creates a policy from the module configuration.
     *
     * @param maxDistance     maximum distance in tiles, or a negative value for zero
     * @param allowPrivileged whether privileged viewers may see every safehouse
     * @param includeOwned    whether owned safehouses are always visible
     * @param includeMember   whether safehouses with the viewer as a member are always visible
     */
    public SafehousePrivacyPolicy(
            double maxDistance,
            boolean allowPrivileged,
            boolean includeOwned,
            boolean includeMember
    ) {
        this.maxDistance = Double.isFinite(maxDistance) ? Math.max(0.0d, maxDistance) : 0.0d;
        this.allowPrivileged = allowPrivileged;
        this.includeOwned = includeOwned;
        this.includeMember = includeMember;
    }

    /**
     * Checks whether a viewer may receive one safehouse.
     *
     * <p>Ownership and membership are checked first so a distant owned safehouse stays
     * visible when the matching include flag is enabled. A privileged viewer bypasses the
     * filter when configured. Every other viewer must be inside the configured radius of
     * the safehouse rectangle and, when the safehouse carries floor bounds, on a matching
     * floor.</p>
     *
     * @param safehouse safehouse data to evaluate, or {@code null}
     * @param viewer    receiving client data, or {@code null}
     * @return {@code true} when the safehouse may be sent to the viewer
     */
    public boolean isVisible(SafehouseView safehouse, Viewer viewer) {
        if (safehouse == null || viewer == null) {
            return false;
        }

        String username = viewer.username();
        if (username != null && !username.isBlank()) {
            if (includeOwned && username.equals(safehouse.owner())) {
                return true;
            }
            if (includeMember && safehouse.members().contains(username)) {
                return true;
            }
        }

        if (allowPrivileged && viewer.privileged()) {
            return true;
        }

        return isNearby(safehouse.bounds(), viewer);
    }

    /**
     * Computes the difference between the safehouses a connection knows and the set it may
     * currently see.
     *
     * <p>This method does not change the known set. Call {@link #markKnown(Object, int)}
     * after a full sync was sent and {@link #forgetKnown(Object, int)} after a release was
     * sent, so a failed send is retried on the next resync.</p>
     *
     * @param connection receiving connection
     * @param allowed    safehouse identifiers the connection may currently see
     * @return identifiers to add and remove, or an empty update for invalid arguments
     */
    public synchronized KnownUpdate computeUpdate(Object connection, Set<Integer> allowed) {
        if (connection == null || allowed == null) {
            return new KnownUpdate(Set.of(), Set.of());
        }

        Set<Integer> previous = known.getOrDefault(connection, Set.of());
        Set<Integer> added = new HashSet<>(allowed);
        added.removeAll(previous);

        Set<Integer> removed = new HashSet<>(previous);
        removed.removeAll(allowed);

        return new KnownUpdate(added, removed);
    }

    /**
     * Records that a full safehouse sync was sent to a connection.
     *
     * @param connection receiving connection
     * @param safehouseId sent safehouse identifier
     */
    public synchronized void markKnown(Object connection, int safehouseId) {
        if (connection == null) {
            return;
        }
        known.computeIfAbsent(connection, ignored -> new HashSet<>()).add(safehouseId);
    }

    /**
     * Forgets one safehouse for a connection after it was released.
     *
     * @param connection receiving connection
     * @param safehouseId released safehouse identifier
     */
    public synchronized void forgetKnown(Object connection, int safehouseId) {
        Set<Integer> safehouses = known.get(connection);
        if (safehouses == null) {
            return;
        }

        safehouses.remove(safehouseId);
        if (safehouses.isEmpty()) {
            known.remove(connection);
        }
    }

    /**
     * Checks whether a connection already received a full safehouse sync.
     *
     * @param connection receiving connection
     * @param safehouseId safehouse identifier
     * @return {@code true} when the safehouse is part of the connection's known set
     */
    public synchronized boolean isKnown(Object connection, int safehouseId) {
        Set<Integer> safehouses = known.get(connection);
        return safehouses != null && safehouses.contains(safehouseId);
    }

    /**
     * Forgets every safehouse announced to one connection.
     *
     * @param connection disconnecting connection
     */
    public synchronized void forgetConnection(Object connection) {
        known.remove(connection);
    }

    /**
     * Returns the number of safehouses currently known to one connection.
     *
     * @param connection connection to inspect
     * @return known safehouse count, or zero when the connection is unknown
     */
    public synchronized int knownCount(Object connection) {
        Set<Integer> safehouses = known.get(connection);
        return safehouses == null ? 0 : safehouses.size();
    }

    private boolean isNearby(SafehouseBounds bounds, Viewer viewer) {
        if (bounds == null
                || !Double.isFinite(viewer.x())
                || !Double.isFinite(viewer.y())) {
            return false;
        }

        if (bounds.hasFloors()) {
            double floor = viewer.z();
            if (!Double.isFinite(floor) || floor < bounds.minZ() || floor > bounds.maxZ()) {
                return false;
            }
        }

        double dx = Math.max(Math.max(bounds.minX() - viewer.x(), 0.0d), viewer.x() - bounds.maxX());
        double dy = Math.max(Math.max(bounds.minY() - viewer.y(), 0.0d), viewer.y() - bounds.maxY());
        return Math.hypot(dx, dy) <= maxDistance;
    }

    /**
     * Immutable safehouse rectangle and optional floor bounds.
     *
     * @param minX minimum tile X
     * @param minY minimum tile Y
     * @param maxX maximum tile X
     * @param maxY maximum tile Y
     * @param minZ minimum floor, or {@code null} when the safehouse has no floor data
     * @param maxZ maximum floor, or {@code null} when the safehouse has no floor data
     */
    public record SafehouseBounds(
            double minX,
            double minY,
            double maxX,
            double maxY,
            Double minZ,
            Double maxZ
    ) {
        /**
         * Checks whether both floor bounds are present.
         *
         * @return {@code true} when floor filtering applies
         */
        public boolean hasFloors() {
            return minZ != null && maxZ != null;
        }
    }

    /**
     * Immutable safehouse data needed by the visibility policy.
     *
     * @param owner   owner username, or {@code null}
     * @param members member usernames
     * @param bounds  safehouse rectangle
     */
    public record SafehouseView(String owner, Set<String> members, SafehouseBounds bounds) {
        /**
         * Creates a view and defensively copies the member set.
         *
         * @param owner   owner username, or {@code null}
         * @param members member usernames, or {@code null}
         * @param bounds  safehouse rectangle
         */
        public SafehouseView {
            members = members == null ? Set.of() : Set.copyOf(members);
        }
    }

    /**
     * Immutable data describing the receiving client.
     *
     * @param username   account username, or an empty string when unknown
     * @param x          player tile X, or {@code NaN} when unknown
     * @param y          player tile Y, or {@code NaN} when unknown
     * @param z          player floor, or {@code NaN} when unknown
     * @param privileged whether the client has a privileged role
     */
    public record Viewer(String username, double x, double y, double z, boolean privileged) {
        /**
         * Normalizes a missing username to an empty string.
         *
         * @param username   account username, or {@code null}
         * @param x          player tile X
         * @param y          player tile Y
         * @param z          player floor
         * @param privileged whether the client has a privileged role
         */
        public Viewer {
            username = username == null ? "" : username;
        }
    }

    /**
     * Immutable difference between the known and currently allowed safehouse sets.
     *
     * @param added   identifiers that must be sent as a full sync
     * @param removed identifiers that must be released
     */
    public record KnownUpdate(Set<Integer> added, Set<Integer> removed) {
        /**
         * Creates an update and defensively copies both sets.
         *
         * @param added   identifiers to add
         * @param removed identifiers to remove
         */
        public KnownUpdate {
            added = added == null ? Set.of() : Set.copyOf(added);
            removed = removed == null ? Set.of() : Set.copyOf(removed);
        }

        /**
         * Checks whether the update changes the known set.
         *
         * @return {@code true} when at least one identifier must be sent or released
         */
        public boolean isEmpty() {
            return added.isEmpty() && removed.isEmpty();
        }
    }

}
