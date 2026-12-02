package com.brov3r.protegon.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the pure ticket author binding used by the ticket guard mixins.
 */
class TicketGuardModuleTest {

    @Test
    void ownAuthorIsAllowed() {
        assertThat(TicketGuardModule.isAuthorAllowed("Alice", "Alice", false))
                .as("ticket author matching the account")
                .isTrue();
    }

    @Test
    void foreignAuthorIsRejected() {
        assertThat(TicketGuardModule.isAuthorAllowed("Bob", "Alice", false))
                .as("ticket author belonging to another account")
                .isFalse();
    }

    @Test
    void missingAuthorIsRejected() {
        assertThat(TicketGuardModule.isAuthorAllowed(null, "Alice", false))
                .as("null ticket author")
                .isFalse();
        assertThat(TicketGuardModule.isAuthorAllowed(" ", "Alice", false))
                .as("blank ticket author")
                .isFalse();
    }

    @Test
    void staffCanUseAnyAuthor() {
        assertThat(TicketGuardModule.isAuthorAllowed("Bob", "Alice", true))
                .as("staff viewing another player's tickets")
                .isTrue();
        assertThat(TicketGuardModule.isAuthorAllowed(null, "Alice", true))
                .as("staff reading all tickets")
                .isTrue();
    }

    @Test
    void authorComparisonIgnoresCaseAndSurroundingWhitespace() {
        assertThat(TicketGuardModule.isAuthorAllowed(" alice ", "Alice", false))
                .as("case-insensitive ticket author")
                .isTrue();
    }

    @Test
    void ownNewTicketIsAllowed() {
        assertThat(TicketGuardModule.isAddTicketAllowed("Alice", -1, "Alice", false, false))
                .as("new ticket created in the sender's own name")
                .isTrue();
    }

    @Test
    void ownReplyWithoutAnswerTicketsIsDenied() {
        assertThat(TicketGuardModule.isAddTicketAllowed("Alice", 0, "Alice", false, false))
                .as("reply to an existing ticket without ticket answering rights")
                .isFalse();
    }

    @Test
    void staffReplyIsAllowed() {
        assertThat(TicketGuardModule.isAddTicketAllowed("Bob", 0, "Alice", true, true))
                .as("staff replying to another player's ticket")
                .isTrue();
    }

    @Test
    void staffWithoutAnswerTicketsCannotReply() {
        assertThat(TicketGuardModule.isAddTicketAllowed("Bob", 0, "Alice", true, false))
                .as("admin-message capability alone is not enough for a reply")
                .isFalse();
    }

    @Test
    void foreignAuthorIsDenied() {
        assertThat(TicketGuardModule.isAddTicketAllowed("Bob", -1, "Alice", false, false))
                .as("new ticket claimed in another player's name")
                .isFalse();
        assertThat(TicketGuardModule.isAddTicketAllowed("Bob", 0, "Alice", false, true))
                .as("reply claimed in another player's name")
                .isFalse();
    }

    @Test
    void ticketIdDistinguishesNewTicketFromReply() {
        assertThat(TicketGuardModule.isAddTicketAllowed("Alice", -1, "Alice", false, false))
                .as("ticketId -1 creates a new ticket")
                .isTrue();
        assertThat(TicketGuardModule.isAddTicketAllowed("Alice", 0, "Alice", false, false))
                .as("ticketId 0 replies to an existing ticket")
                .isFalse();
    }
}
