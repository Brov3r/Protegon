package com.brov3r.protegon.enums;

/**
 * Punishment modes applied to players by Protegon policies.
 */
public enum PunishType {
    /**
     * No punishment is applied.
     */
    NOTHING,

    /**
     * The violation is logged without punishing the player.
     */
    LOGGING,

    /**
     * The player is kicked from the server.
     */
    KICK,

    /**
     * The player is banned from the server.
     */
    BAN
}