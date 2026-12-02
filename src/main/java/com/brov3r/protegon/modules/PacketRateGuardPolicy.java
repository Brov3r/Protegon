package com.brov3r.protegon.modules;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure token-bucket policy shared by the packet rate guard and its unit tests.
 *
 * <p>Each key owns one global bucket and one bucket per overridden packet type. A packet
 * must pass both its global bucket and, when configured, its type bucket. Exempt packets
 * bypass the buckets entirely. Violations are counted in a sliding window and escalated
 * according to the configured threshold.</p>
 *
 * @param <K> key type; the packet guard uses a server connection as the key
 */
public final class PacketRateGuardPolicy<K> {
    /**
     * A connection state is discarded after this much inactivity.
     */
    static final long STALE_AFTER_MILLIS = 60_000L;
    private static final long PURGE_INTERVAL_MILLIS = 10_000L;

    /**
     * Result of evaluating one packet.
     */
    public enum Outcome {
        /**
         * The packet is within all configured limits.
         */
        ALLOW,

        /**
         * The packet exceeded a limit and is logged but not dropped.
         */
        LOG_ONLY,

        /**
         * The packet exceeded a limit and must be dropped.
         */
        DROP,

        /**
         * The packet exceeded a limit, the punishment threshold was reached, but the
         * packet must not be dropped.
         */
        PUNISH,

        /**
         * The packet exceeded a limit, the punishment threshold was reached, and the
         * packet must be dropped.
         */
        DROP_AND_PUNISH;

        /**
         * Checks whether the packet must be dropped.
         *
         * @return {@code true} for {@link #DROP} and {@link #DROP_AND_PUNISH}
         */
        public boolean isDrop() {
            return this == DROP || this == DROP_AND_PUNISH;
        }

        /**
         * Checks whether the configured punishment threshold was reached.
         *
         * @return {@code true} for {@link #PUNISH} and {@link #DROP_AND_PUNISH}
         */
        public boolean isPunish() {
            return this == PUNISH || this == DROP_AND_PUNISH;
        }

        /**
         * Checks whether the packet exceeded a limit.
         *
         * @return {@code false} only for {@link #ALLOW}
         */
        public boolean isViolation() {
            return this != ALLOW;
        }
    }

    private final double globalPerSecond;
    private final double globalBurst;
    private final boolean blockOnExceed;
    private final int violationsBeforePunish;
    private final long violationWindowMillis;
    private final Map<String, Integer> overrides;
    private final Map<K, ConnectionState> connections = new HashMap<>();
    private final Clock clock = Clock.systemUTC();
    private long lastPurgeAt;

    /**
     * Creates a policy with sanitized limits.
     *
     * @param globalPerSecond       global packets admitted per second per key
     * @param globalBurst           global bucket burst capacity
     * @param blockOnExceed         whether excess packets must be dropped
     * @param violationsBeforePunish violations needed inside the window before punishing
     * @param violationWindowSeconds sliding violation window in seconds
     * @param overrides             packet type name to per-second limit; non-positive
     *                              entries are ignored
     */
    public PacketRateGuardPolicy(
            double globalPerSecond,
            double globalBurst,
            boolean blockOnExceed,
            int violationsBeforePunish,
            int violationWindowSeconds,
            Map<String, Integer> overrides
    ) {
        this.globalPerSecond = Double.isFinite(globalPerSecond)
                ? Math.max(1.0d, globalPerSecond)
                : 1.0d;
        this.globalBurst = Double.isFinite(globalBurst)
                ? Math.max(1.0d, globalBurst)
                : 1.0d;
        this.blockOnExceed = blockOnExceed;
        this.violationsBeforePunish = Math.max(1, violationsBeforePunish);
        this.violationWindowMillis = Math.max(1, violationWindowSeconds) * 1000L;
        this.overrides = sanitizeOverrides(overrides);
    }

    /**
     * Evaluates one packet for a key and time.
     *
     * <p>Null or blank inputs and exempt packets fail open. The global bucket is consumed
     * for every non-exempt packet; a configured type bucket is consumed as well.</p>
     *
     * @param key        connection-like key
     * @param packetType packet type name
     * @param nowMillis  current time in milliseconds
     * @param exempt     whether the key must bypass the limits
     * @return the outcome describing drop and punishment decisions
     */
    public synchronized Outcome evaluate(K key, String packetType, long nowMillis, boolean exempt) {
        if (exempt || key == null || packetType == null || packetType.isBlank()) {
            return Outcome.ALLOW;
        }

        purgeIfDue(nowMillis);
        ConnectionState state = connections.computeIfAbsent(
                key, ignored -> new ConnectionState(nowMillis));
        state.lastSeen = nowMillis;

        boolean exceeded = !state.global.tryAcquire(nowMillis);
        RateLimiter typeLimiter = state.typeLimiter(packetType);
        if (typeLimiter != null && !typeLimiter.tryAcquire(nowMillis)) {
            exceeded = true;
        }

        if (!exceeded) {
            return Outcome.ALLOW;
        }

        state.addViolation(nowMillis, violationWindowMillis);
        boolean punish = state.violationCount() >= violationsBeforePunish;
        if (punish) {
            state.clearViolations();
        }

        if (punish) {
            return blockOnExceed ? Outcome.DROP_AND_PUNISH : Outcome.PUNISH;
        }
        return blockOnExceed ? Outcome.DROP : Outcome.LOG_ONLY;
    }

    /**
     * Rate-limits logging for one key.
     *
     * @param key           connection-like key
     * @param nowMillis     current time in milliseconds
     * @param intervalMillis minimum interval between accepted log calls
     * @return {@code true} when the caller may log at this time
     */
    public synchronized boolean shouldLog(K key, long nowMillis, long intervalMillis) {
        ConnectionState state = connections.get(key);
        if (state == null) {
            return true;
        }

        if (state.lastLogAt != Long.MIN_VALUE
                && nowMillis - state.lastLogAt < intervalMillis) {
            return false;
        }

        state.lastLogAt = nowMillis;
        return true;
    }

    /**
     * Returns the number of currently tracked keys.
     *
     * @return tracked key count
     */
    public synchronized int trackedKeys() {
        return connections.size();
    }

    private void purgeIfDue(long nowMillis) {
        if (lastPurgeAt != 0L && nowMillis - lastPurgeAt < PURGE_INTERVAL_MILLIS) {
            return;
        }

        lastPurgeAt = nowMillis;
        connections.entrySet().removeIf(
                entry -> nowMillis - entry.getValue().lastSeen > STALE_AFTER_MILLIS);
    }

    private static Map<String, Integer> sanitizeOverrides(Map<String, Integer> overrides) {
        Map<String, Integer> sanitized = new HashMap<>();
        if (overrides == null) {
            return Map.of();
        }

        for (Map.Entry<String, Integer> entry : overrides.entrySet()) {
            Integer value = entry.getValue();
            if (entry.getKey() != null && !entry.getKey().isBlank()
                    && value != null && value > 0) {
                sanitized.put(entry.getKey(), value);
            }
        }
        return Map.copyOf(sanitized);
    }

    private final class ConnectionState {
        private final RateLimiter global;
        private final Map<String, RateLimiter> typeLimiters = new HashMap<>();
        private final List<Long> violations = new ArrayList<>();
        private long lastSeen;
        private long lastLogAt = Long.MIN_VALUE;

        private ConnectionState(long nowMillis) {
            this.lastSeen = nowMillis;
            this.global = new RateLimiter(globalPerSecond, globalBurst, clock);
        }

        private RateLimiter typeLimiter(String packetType) {
            Integer perSecond = overrides.get(packetType);
            if (perSecond == null) {
                return null;
            }

            return typeLimiters.computeIfAbsent(
                    packetType, ignored -> new RateLimiter(perSecond, perSecond, clock));
        }

        private void addViolation(long nowMillis, long windowMillis) {
            long cutoff = nowMillis - windowMillis;
            violations.removeIf(timestamp -> timestamp < cutoff);
            violations.add(nowMillis);
        }

        private int violationCount() {
            return violations.size();
        }

        private void clearViolations() {
            violations.clear();
        }
    }
}
