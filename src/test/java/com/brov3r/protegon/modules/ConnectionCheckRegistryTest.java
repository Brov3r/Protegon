package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a one-time policy check is tied to one connection and one character
 * instance, and is released only when the connection is closed.
 */
class ConnectionCheckRegistryTest {

    @Test
    void repeatedRegistrationOnTheSameConnectionIsRejected() {
        ConnectionCheckRegistry registry = new ConnectionCheckRegistry();
        Object connection = new Object();
        Object firstLife = new Object();

        assertThat(registry.tryBegin(connection, firstLife))
                .as("the first connection starts the check")
                .isTrue();
        assertThat(registry.tryBegin(connection, new Object()))
                .as("a respawn on the same connection must not start another check")
                .isFalse();
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    void aNewConnectionStartsItsOwnCheck() {
        ConnectionCheckRegistry registry = new ConnectionCheckRegistry();
        Object player = new Object();

        assertThat(registry.tryBegin(new Object(), player)).isTrue();
        assertThat(registry.tryBegin(new Object(), player))
                .as("another socket is a new session")
                .isTrue();
        assertThat(registry.size()).isEqualTo(2);
    }

    @Test
    void equalButDistinctConnectionsAreTrackedByIdentity() {
        ConnectionCheckRegistry registry = new ConnectionCheckRegistry();
        Object first = new EqualConnection();
        Object second = new EqualConnection();

        assertThat(first).isEqualTo(second);
        assertThat(registry.tryBegin(first, new Object())).isTrue();
        assertThat(registry.tryBegin(second, new Object()))
                .as("identity, not equals, decides the session")
                .isTrue();
        assertThat(registry.size()).isEqualTo(2);
    }

    @Test
    void anInflightResultBelongsToTheOriginalCharacterInstance() {
        ConnectionCheckRegistry registry = new ConnectionCheckRegistry();
        Object connection = new Object();
        Object previousLife = new Object();
        Object newLife = new Object();

        registry.tryBegin(connection, previousLife);

        assertThat(registry.isOrigin(connection, previousLife))
                .as("the result still belongs to the character that started the check")
                .isTrue();
        assertThat(registry.isOrigin(connection, newLife))
                .as("a result from the previous life must not blame the new character")
                .isFalse();
    }

    @Test
    void aSocketDisconnectReleasesTheConnection() {
        ConnectionCheckRegistry registry = new ConnectionCheckRegistry();
        Object connection = new Object();
        registry.tryBegin(connection, new Object());

        registry.forget(connection);

        assertThat(registry.contains(connection)).isFalse();
        assertThat(registry.size()).isZero();
        assertThat(registry.tryBegin(connection, new Object()))
                .as("a later real connection on the same object may start a new check")
                .isTrue();
    }

    @Test
    void nullArgumentsAreRejected() {
        ConnectionCheckRegistry registry = new ConnectionCheckRegistry();

        assertThat(registry.tryBegin(null, new Object())).isFalse();
        assertThat(registry.tryBegin(new Object(), null)).isFalse();
        assertThat(registry.size()).isZero();
    }

    private static final class EqualConnection {
        @Override
        public boolean equals(Object other) {
            return other instanceof EqualConnection;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }
}
