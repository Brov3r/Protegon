package com.brov3r.protegon.modules;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Tracks which network connection already started a one-time policy check.
 *
 * <p>Connections and player identity are compared by reference. A player object may be
 * replaced on the same connection, for example after a respawn, so the registry stores the
 * originating player instance. Callers can then verify that an asynchronous result still
 * belongs to the same character instead of only to the same username.</p>
 *
 * <p>All methods are synchronized and the backing map is an {@link IdentityHashMap}, so a
 * reused or equal-but-distinct connection object cannot inherit another connection's
 * state.</p>
 */
final class ConnectionCheckRegistry {
    private final Map<Object, Object> origins = new IdentityHashMap<>();

    /**
     * Registers the connection and the player instance that started the check.
     *
     * @param connection connection that owns the check
     * @param player     player instance that started the check
     * @return {@code true} when this call registered the connection, {@code false} when it
     *         was already registered or an argument is {@code null}
     */
    synchronized boolean tryBegin(Object connection, Object player) {
        if (connection == null || player == null) {
            return false;
        }
        return origins.putIfAbsent(connection, player) == null;
    }

    /**
     * Checks whether the player is still the origin registered for the connection.
     *
     * @param connection connection that owns the check
     * @param player     player instance to verify
     * @return {@code true} when the exact same player instance is registered
     */
    synchronized boolean isOrigin(Object connection, Object player) {
        return player != null && origins.get(connection) == player;
    }

    /**
     * Checks whether the connection already started a check.
     *
     * @param connection connection to inspect
     * @return {@code true} when the connection is registered
     */
    synchronized boolean contains(Object connection) {
        return origins.containsKey(connection);
    }

    /**
     * Forgets the connection when it is actually closed.
     *
     * @param connection disconnected connection
     */
    synchronized void forget(Object connection) {
        origins.remove(connection);
    }

    /**
     * Removes every registration.
     */
    synchronized void clear() {
        origins.clear();
    }

    /**
     * Returns the number of registered connections.
     *
     * @return tracked connection count
     */
    synchronized int size() {
        return origins.size();
    }
}
