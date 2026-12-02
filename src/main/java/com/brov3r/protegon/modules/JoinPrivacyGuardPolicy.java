package com.brov3r.protegon.modules;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure state and decisions shared by the join privacy guard and its unit tests.
 *
 * <p>The policy decides whether one connection may learn that a player or a vehicle
 * exists. It also remembers which players and vehicles were actually announced to each
 * connection so later updates stay consistent. No game classes are referenced here, so
 * the policy can be tested without a running server.</p>
 *
 * <p>Vehicle knowledge expires after {@link #VEHICLE_KNOWLEDGE_TTL_MILLIS}; player
 * knowledge is cleared when the connection or the player disconnects. Identical
 * {@code ExtraInfo} states are suppressed for a short burst so the vanilla
 * broadcast-per-connection loop does not send the same packet many times.</p>
 */
public final class JoinPrivacyGuardPolicy {
    /**
     * Vehicle knowledge is discarded after this much inactivity.
     */
    static final long VEHICLE_KNOWLEDGE_TTL_MILLIS = 10 * 60 * 1000L;

    /**
     * Identical {@code ExtraInfo} states are suppressed within this window.
     */
    static final long EXTRA_INFO_DEDUPE_MILLIS = 200L;

    private final boolean filterConnectedPlayers;
    private final boolean filterVehicleOracle;
    private final boolean allowPrivileged;
    private final Map<Object, Set<Object>> knownPlayers = new HashMap<>();
    private final Map<Object, Map<Object, Long>> knownVehicles = new HashMap<>();
    private final Map<Object, Map<Object, ExtraInfoStamp>> extraInfoStamps = new HashMap<>();

    /**
     * Creates a policy from the module configuration.
     *
     * @param filterConnectedPlayers whether distant player profiles are hidden
     * @param filterVehicleOracle    whether the distant vehicle removal oracle is closed
     * @param allowPrivileged        whether privileged connections bypass the player filter
     */
    public JoinPrivacyGuardPolicy(
            boolean filterConnectedPlayers,
            boolean filterVehicleOracle,
            boolean allowPrivileged
    ) {
        this.filterConnectedPlayers = filterConnectedPlayers;
        this.filterVehicleOracle = filterVehicleOracle;
        this.allowPrivileged = allowPrivileged;
    }

    /**
     * Checks whether a connection may receive a player's {@code ConnectedPlayer} packet.
     *
     * @param self       whether the player belongs to the receiving connection
     * @param privileged whether the connection has a privileged role
     * @param relevant   whether the player is inside the connection's relevance area
     * @param canSee     whether the connection may see the player's visibility state
     * @return {@code true} when the packet must be sent
     */
    public boolean shouldSendConnected(boolean self, boolean privileged, boolean relevant, boolean canSee) {
        if (!filterConnectedPlayers || self) {
            return true;
        }
        if (allowPrivileged && privileged) {
            return true;
        }
        return relevant && canSee;
    }

    /**
     * Checks whether a {@code VehicleRemove} answer for the request flag {@code 16384}
     * may be forwarded to the requesting connection.
     *
     * @param connection requesting connection
     * @param vehicleId  requested vehicle identifier
     * @param relevant   whether the vehicle is inside the connection's relevance area
     * @param nowMillis  current time in milliseconds
     * @return {@code true} when vanilla may send the removal packet
     */
    public synchronized boolean shouldForwardVehicleRemove(
            Object connection,
            Object vehicleId,
            boolean relevant,
            long nowMillis
    ) {
        if (!filterVehicleOracle || relevant) {
            return true;
        }
        return isKnownVehicle(connection, vehicleId, nowMillis);
    }

    /**
     * Records that a player profile was sent to a connection.
     *
     * @param connection connection that received the profile
     * @param playerId   announced player identifier
     */
    public synchronized void recordKnownPlayer(Object connection, Object playerId) {
        if (connection == null || playerId == null) {
            return;
        }
        knownPlayers.computeIfAbsent(connection, ignored -> new HashSet<>()).add(playerId);
    }

    /**
     * Checks whether a connection already received a player profile.
     *
     * @param connection connection to check
     * @param playerId   player identifier
     * @return {@code true} when the profile was announced to the connection
     */
    public synchronized boolean isKnownPlayer(Object connection, Object playerId) {
        Set<Object> players = knownPlayers.get(connection);
        return players != null && players.contains(playerId);
    }

    /**
     * Records that a vehicle update was sent to a connection.
     *
     * @param connection connection that received the vehicle data
     * @param vehicleId  announced vehicle identifier
     * @param nowMillis  current time in milliseconds
     */
    public synchronized void recordKnownVehicle(Object connection, Object vehicleId, long nowMillis) {
        if (connection == null || vehicleId == null) {
            return;
        }
        knownVehicles.computeIfAbsent(connection, ignored -> new HashMap<>())
                .put(vehicleId, nowMillis);
    }

    /**
     * Checks whether a connection already received vehicle data for the identifier.
     *
     * <p>Knowledge older than {@link #VEHICLE_KNOWLEDGE_TTL_MILLIS} is discarded so a
     * reused vehicle identifier cannot stay trusted forever.</p>
     *
     * @param connection connection to check
     * @param vehicleId  vehicle identifier
     * @param nowMillis  current time in milliseconds
     * @return {@code true} when fresh vehicle data was announced to the connection
     */
    public synchronized boolean isKnownVehicle(Object connection, Object vehicleId, long nowMillis) {
        Map<Object, Long> vehicles = knownVehicles.get(connection);
        if (vehicles == null) {
            return false;
        }

        Long lastSeen = vehicles.get(vehicleId);
        if (lastSeen == null) {
            return false;
        }

        if (nowMillis - lastSeen > VEHICLE_KNOWLEDGE_TTL_MILLIS) {
            vehicles.remove(vehicleId);
            if (vehicles.isEmpty()) {
                knownVehicles.remove(connection);
            }
            return false;
        }
        return true;
    }

    /**
     * Accepts or suppresses one {@code ExtraInfo} broadcast for a recipient.
     *
     * <p>Connections receive the packet only when it is the first copy of the state or
     * when the state changed. Identical copies inside
     * {@link #EXTRA_INFO_DEDUPE_MILLIS} are suppressed.</p>
     *
     * @param connection connection that would receive the packet
     * @param playerId   announced player identifier
     * @param signature  compact state signature of the packet
     * @param nowMillis  current time in milliseconds
     * @return {@code true} when the packet should be sent to the connection
     */
    public synchronized boolean acceptExtraInfo(
            Object connection,
            Object playerId,
            int signature,
            long nowMillis
    ) {
        if (!filterConnectedPlayers) {
            return true;
        }
        if (connection == null || playerId == null) {
            return false;
        }

        Map<Object, ExtraInfoStamp> stamps = extraInfoStamps
                .computeIfAbsent(connection, ignored -> new HashMap<>());
        ExtraInfoStamp previous = stamps.get(playerId);
        if (previous != null
                && previous.signature == signature
                && nowMillis - previous.acceptedAt <= EXTRA_INFO_DEDUPE_MILLIS) {
            return false;
        }

        stamps.put(playerId, new ExtraInfoStamp(signature, nowMillis));
        return true;
    }

    /**
     * Forgets every player and vehicle announced to one connection.
     *
     * @param connection disconnecting connection
     */
    public synchronized void forgetConnection(Object connection) {
        knownPlayers.remove(connection);
        knownVehicles.remove(connection);
        extraInfoStamps.remove(connection);
    }

    /**
     * Forgets one player on every connection.
     *
     * @param playerId disconnecting player identifier
     */
    public synchronized void forgetPlayer(Object playerId) {
        for (Set<Object> players : knownPlayers.values()) {
            players.remove(playerId);
        }
        knownPlayers.values().removeIf(Set::isEmpty);
        for (Map<Object, ExtraInfoStamp> stamps : extraInfoStamps.values()) {
            stamps.remove(playerId);
        }
        extraInfoStamps.values().removeIf(Map::isEmpty);
    }

    /**
     * Returns the number of connections with known player profiles.
     *
     * @return tracked connection count
     */
    public synchronized int knownPlayerConnections() {
        return knownPlayers.size();
    }

    /**
     * Returns the number of remembered player announcements.
     *
     * @return known player entry count
     */
    public synchronized int knownPlayerCount() {
        int count = 0;
        for (Set<Object> players : knownPlayers.values()) {
            count += players.size();
        }
        return count;
    }

    /**
     * Returns the number of remembered vehicle announcements.
     *
     * @return known vehicle entry count
     */
    public synchronized int knownVehicleCount() {
        int count = 0;
        for (Map<Object, Long> vehicles : knownVehicles.values()) {
            count += vehicles.size();
        }
        return count;
    }

    /**
     * Checks whether the connected-player filter is configured.
     *
     * @return {@code true} when distant profiles are hidden
     */
    public boolean isFilterConnectedPlayers() {
        return filterConnectedPlayers;
    }

    /**
     * Checks whether the vehicle oracle filter is configured.
     *
     * @return {@code true} when unknown far vehicle removals are suppressed
     */
    public boolean isFilterVehicleOracle() {
        return filterVehicleOracle;
    }

    private static final class ExtraInfoStamp {
        private final int signature;
        private final long acceptedAt;

        private ExtraInfoStamp(int signature, long acceptedAt) {
            this.signature = signature;
            this.acceptedAt = acceptedAt;
        }
    }
}
