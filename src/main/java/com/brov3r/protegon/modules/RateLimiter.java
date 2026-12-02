package com.brov3r.protegon.modules;

import java.time.Clock;
import java.util.Objects;

/**
 * Thread-safe token bucket that admits actions at a bounded average rate.
 *
 * <p>The bucket starts full and holds at most its burst capacity. It refills at
 * {@code permitsPerSecond} up to that capacity. Callers may pass an explicit timestamp to
 * {@link #tryAcquire(long)} or let {@link #tryAcquire()} read the injected {@link Clock},
 * which keeps the limiter deterministic in tests.</p>
 */
public final class RateLimiter {
    private final double permitsPerSecond;
    private final double burstCapacity;
    private final Clock clock;
    private double tokens;
    private long lastRefillNanos;

    /**
     * Creates a limiter whose bucket starts full.
     *
     * @param permitsPerSecond average number of admitted actions per second
     * @param burstCapacity      maximum number of tokens held by the bucket
     * @param clock              clock used by {@link #tryAcquire()}
     * @throws IllegalArgumentException when the rate or burst is not a positive finite value
     * @throws NullPointerException     when {@code clock} is {@code null}
     */
    public RateLimiter(double permitsPerSecond, double burstCapacity, Clock clock) {
        if (!Double.isFinite(permitsPerSecond) || permitsPerSecond <= 0.0d) {
            throw new IllegalArgumentException("permitsPerSecond must be a positive finite value");
        }
        if (!Double.isFinite(burstCapacity) || burstCapacity < 1.0d) {
            throw new IllegalArgumentException("burstCapacity must be at least 1");
        }

        this.permitsPerSecond = permitsPerSecond;
        this.burstCapacity = burstCapacity;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.tokens = burstCapacity;
        this.lastRefillNanos = 0L;
    }

    /**
     * Attempts to take one token using the current clock time.
     *
     * @return {@code true} when a token was available and consumed
     */
    public synchronized boolean tryAcquire() {
        return tryAcquire(clock.millis());
    }

    /**
     * Attempts to take one token at the given time.
     *
     * <p>Timestamps that move backwards never remove tokens; the bucket simply stays at
     * its current level until time advances again.</p>
     *
     * @param nowMillis current time in milliseconds
     * @return {@code true} when a token was available and consumed
     */
    public synchronized boolean tryAcquire(long nowMillis) {
        refill(nowMillis);
        if (tokens < 1.0d) {
            return false;
        }

        tokens -= 1.0d;
        return true;
    }

    private void refill(long nowMillis) {
        long nowNanos = nowMillis * 1_000_000L;
        if (nowNanos <= lastRefillNanos) {
            return;
        }

        double elapsedSeconds = (nowNanos - lastRefillNanos) / 1_000_000_000.0d;
        tokens = Math.min(burstCapacity, tokens + elapsedSeconds * permitsPerSecond);
        lastRefillNanos = nowNanos;
    }
}
