package com.brov3r.protegon.modules;

import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.Capability;
import zombie.characters.Role;
import zombie.core.raknet.UdpConnection;

/**
 * Restricts ticket packets to the sending account unless the role can manage tickets.
 *
 * <p>Vanilla trusts the {@code author} field of add and view ticket packets. Without a
 * policy, any player can create a ticket in someone else's name, reply to an arbitrary
 * ticket or read all stored tickets. This module accepts the packet only when its author
 * is the connection account or the role has {@link Capability#AnswerTickets} or
 * {@link Capability#CanSeeMessageForAdmin}. Replying to an existing ticket requires
 * {@link Capability#AnswerTickets} even for roles that can read admin messages.</p>
 */
public class TicketGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(TicketGuardModule.class);
    private static final String CONFIG_SECTION = "ticketGuard";

    private static volatile TicketGuardModule active;

    /**
     * Creates the ticket author policy descriptor.
     */
    public TicketGuardModule() {
        super(CONFIG_SECTION, "Ticket Guard",
                "Author binding for ticket creation and viewing");
    }

    /**
     * Makes this policy reachable from the ticket packet mixins.
     */
    @Override
    public void onEnable() {
        active = this;
    }

    /**
     * Makes this policy unreachable when it is disabled or shut down.
     */
    @Override
    public void onDisable() {
        if (active == this) {
            active = null;
        }
    }

    /**
     * Checks whether a new add-ticket packet must be cancelled.
     *
     * @param author     author supplied by the client
     * @param connection connection that sent the packet
     * @return {@code true} when the packet must be cancelled
     */
    public static boolean shouldCancelAddTicket(String author, UdpConnection connection) {
        return shouldCancelAddTicket(author, -1, connection);
    }

    /**
     * Checks whether an add-ticket packet must be cancelled.
     *
     * <p>A new ticket ({@code ticketId == -1}) follows the author binding. Replying to an
     * existing ticket ({@code ticketId >= 0}) additionally requires
     * {@link Capability#AnswerTickets}; {@link Capability#CanSeeMessageForAdmin} alone
     * does not allow a reply. Rejected packets are punished according to the configured
     * punishment type.</p>
     *
     * @param author     author supplied by the client
     * @param ticketId   ticket identifier, or {@code -1} for a new ticket
     * @param connection connection that sent the packet
     * @return {@code true} when the packet must be cancelled
     */
    public static boolean shouldCancelAddTicket(String author, int ticketId, UdpConnection connection) {
        TicketGuardModule module = active;
        if (module == null || !module.isEnabled() || connection == null) {
            return false;
        }

        if (ModuleUtils.isExempt(CONFIG_SECTION, connection)) {
            return false;
        }

        if (isAddTicketAllowed(author, ticketId, connection.getUserName(),
                hasStaffCapability(connection), hasAnswerTicketsCapability(connection))) {
            return false;
        }

        LOGGER.warn("Ticket packet from '{}' claimed author '{}' for ticket {}",
                connection.getUserName(), author == null ? "<all>" : author, ticketId);
        int punishment = ModuleUtils.punishPlayer(CONFIG_SECTION, connection);
        return punishment >= PunishType.KICK.ordinal();
    }

    /**
     * Checks whether a view-tickets packet must be cancelled.
     *
     * <p>An empty author makes vanilla return every stored ticket, so only a staff role
     * may use it. A non-empty author must belong to the sending account.</p>
     *
     * @param author     author filter supplied by the client, or {@code null}
     * @param connection connection that sent the packet
     * @return {@code true} when the packet must be cancelled
     */
    public static boolean shouldCancelViewTickets(String author, UdpConnection connection) {
        return shouldCancel(author, connection);
    }

    /**
     * Checks whether the supplied author is acceptable for the connection.
     *
     * <p>Staff roles bypass the author binding. For everyone else the author must match
     * the connection account; a missing or blank author is always rejected.</p>
     *
     * @param author     author supplied by the client, or {@code null}
     * @param username   account name of the sending connection
     * @param hasStaff   whether the connection role can manage tickets
     * @return {@code true} when the author is allowed
     */
    static boolean isAuthorAllowed(String author, String username, boolean hasStaff) {
        if (hasStaff) {
            return true;
        }

        if (author == null || author.isBlank() || username == null || username.isBlank()) {
            return false;
        }

        return author.trim().equalsIgnoreCase(username.trim());
    }

    /**
     * Checks whether an add-ticket packet is acceptable for its sender.
     *
     * <p>The author must always match the sender unless the role can manage tickets.
     * Replying to an existing ticket additionally requires the ability to answer
     * tickets; the admin-message capability is not enough for a reply.</p>
     *
     * @param author          author supplied by the client, or {@code null}
     * @param ticketId        ticket identifier, or {@code -1} for a new ticket
     * @param username        account name of the sending connection
     * @param hasStaff        whether the role can manage tickets
     * @param canAnswerTickets whether the role can answer tickets
     * @return {@code true} when the packet is allowed
     */
    static boolean isAddTicketAllowed(
            String author,
            int ticketId,
            String username,
            boolean hasStaff,
            boolean canAnswerTickets
    ) {
        if (!isAuthorAllowed(author, username, hasStaff)) {
            return false;
        }

        return ticketId < 0 || canAnswerTickets;
    }

    /**
     * Checks whether a connection role can manage tickets.
     *
     * @param connection connection whose role is inspected
     * @return {@code true} when the role can answer tickets or read admin messages
     */
    static boolean hasStaffCapability(UdpConnection connection) {
        return hasAnswerTicketsCapability(connection) || hasAdminMessagesCapability(connection);
    }

    private static boolean hasAnswerTicketsCapability(UdpConnection connection) {
        if (connection == null) {
            return false;
        }

        Role role = connection.getRole();
        return role != null && role.hasCapability(Capability.AnswerTickets);
    }

    private static boolean hasAdminMessagesCapability(UdpConnection connection) {
        if (connection == null) {
            return false;
        }

        Role role = connection.getRole();
        return role != null && role.hasCapability(Capability.CanSeeMessageForAdmin);
    }

    private static boolean shouldCancel(String author, UdpConnection connection) {
        TicketGuardModule module = active;
        if (module == null || !module.isEnabled() || connection == null) {
            return false;
        }

        if (ModuleUtils.isExempt(CONFIG_SECTION, connection)) {
            return false;
        }

        if (isAuthorAllowed(author, connection.getUserName(), hasStaffCapability(connection))) {
            return false;
        }

        LOGGER.warn("Ticket packet from '{}' claimed author '{}'",
                connection.getUserName(), author == null ? "<all>" : author);
        int punishment = ModuleUtils.punishPlayer(CONFIG_SECTION, connection);
        return punishment >= PunishType.KICK.ordinal();
    }
}
