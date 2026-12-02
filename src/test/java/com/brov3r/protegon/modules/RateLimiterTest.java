package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies token bucket bursts, refill, and clock injection without starting the game.
 */
class RateLimiterTest {

    @Test
    void bucketAllowsConfiguredBurstThenRejects() {
        RateLimiter limiter = new RateLimiter(10.0d, 5.0d, Clock.systemUTC());

        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(limiter.tryAcquire(0L))
                    .as("burst attempt %s", attempt + 1)
                    .isTrue();
        }

        assertThat(limiter.tryAcquire(0L))
                .as("attempt beyond the burst")
                .isFalse();
    }

    @Test
    void bucketRefillsAtConfiguredRate() {
        RateLimiter limiter = new RateLimiter(10.0d, 5.0d, Clock.systemUTC());
        for (int attempt = 0; attempt < 5; attempt++) {
            limiter.tryAcquire(0L);
        }

        assertThat(limiter.tryAcquire(100L))
                .as("one token after 100 ms at 10/s")
                .isTrue();
        assertThat(limiter.tryAcquire(100L))
                .as("no second token in the same instant")
                .isFalse();
        assertThat(limiter.tryAcquire(200L))
                .as("next token after another 100 ms")
                .isTrue();
    }

    @Test
    void bucketDoesNotRefillBeyondBurstCapacity() {
        RateLimiter limiter = new RateLimiter(10.0d, 5.0d, Clock.systemUTC());
        for (int attempt = 0; attempt < 5; attempt++) {
            limiter.tryAcquire(0L);
        }

        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(limiter.tryAcquire(10_000L))
                    .as("refilled burst attempt %s", attempt + 1)
                    .isTrue();
        }

        assertThat(limiter.tryAcquire(10_000L))
                .as("capacity is capped at the burst size")
                .isFalse();
    }

    @Test
    void clockInjectionDrivesNoArgumentAcquire() {
        MutableClock clock = new MutableClock(0L);
        RateLimiter limiter = new RateLimiter(2.0d, 1.0d, clock);

        assertThat(limiter.tryAcquire()).as("initial token").isTrue();
        assertThat(limiter.tryAcquire()).as("empty bucket").isFalse();

        clock.advance(499L);
        assertThat(limiter.tryAcquire()).as("not enough time for a token").isFalse();

        clock.advance(1L);
        assertThat(limiter.tryAcquire()).as("token after 500 ms").isTrue();
    }

    private static final class MutableClock extends Clock {
        private long millis;

        private MutableClock(long millis) {
            this.millis = millis;
        }

        private void advance(long deltaMillis) {
            millis += deltaMillis;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }
}
