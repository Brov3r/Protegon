package com.brov3r.protegon.utils;

import com.brov3r.protegon.enums.PunishType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import zombie.network.Userlog;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies moderation notification formatting and delivery correlation without
 * contacting Discord.
 */
class ModerationNotificationTest {

    @BeforeEach
    void resetCorrelationStateBeforeTest() {
        ModerationNotifier.resetForTests();
    }

    @AfterEach
    void resetCorrelationStateAfterTest() {
        ModerationNotifier.resetForTests();
    }

    @Test
    void templatePreservesLegacyPlaceholders() {
        String template = "Player=<PLAYER_NAME>|Admin=<ADMIN_NAME>|Date=<DATE>|Action=<PUNISHMENT>"
                + "|Reason=<REASON>|IP=<IP>|Steam=<STEAM_ID>";
        String text = DiscordWebhook.formatTemplate(
                template,
                "Bob",
                "127.0.0.1",
                76561198000000000L,
                PunishType.KICK,
                "Moderator",
                "line one\nline two"
        );

        assertThat(text)
                .contains("Player=Bob")
                .contains("Admin=Moderator")
                .contains("Action=KICK")
                .contains("Reason=line one line two")
                .contains("IP=127.0.0.1")
                .contains("Steam=76561198000000000")
                .doesNotContain("<PLAYER_NAME>", "<DATE>");

        String missing = DiscordWebhook.formatTemplate(
                template, "Bob", null, 0L, PunishType.BAN, null, null);
        assertThat(missing)
                .contains("Admin=Unknown")
                .contains("Reason=Not specified")
                .contains("Steam=unknown");

        String injected = DiscordWebhook.formatTemplate(
                "Player=<PLAYER_NAME>|Action=<PUNISHMENT>",
                "<PUNISHMENT>", null, 0L, PunishType.BAN, null, null);
        assertThat(injected)
                .as("placeholder-like player text")
                .isEqualTo("Player=<PUNISHMENT>|Action=BAN");

        String defaultText = DiscordWebhook.formatTemplate(
                null, "Bob", "127.0.0.1", 0L, PunishType.KICK, "Moderator", "cheat");
        assertThat(defaultText)
                .contains("**KICK** | Player: **Bob**")
                .contains("**Issued by:** Moderator")
                .contains("**Reason:** cheat")
                .contains("**Time:**")
                .doesNotContain("```");
    }

    @Test
    void payloadEscapesValuesAndDisablesMentions() {
        assertThat(DiscordWebhook.jsonString("quote\" slash\\ newline\n tab\t control\u0001"))
                .isEqualTo("\"quote\\\" slash\\\\ newline\\n tab\\t control\\u0001\"");

        String payload = DiscordWebhook.buildPayload(
                "line one\nline two\n@everyone **hello**", "Bot", "https://example.invalid/a.png");
        assertThat(payload)
                .isEqualTo("{\"content\":\"line one\\nline two\\n@everyone **hello**\","
                        + "\"username\":\"Bot\","
                        + "\"allowed_mentions\":{\"parse\":[]},"
                        + "\"avatar_url\":\"https://example.invalid/a.png\"}")
                .doesNotContain("discord.com/api/webhooks");

        String defaultPayload = DiscordWebhook.buildPayload("text", "", "");
        assertThat(defaultPayload)
                .isEqualTo("{\"content\":\"text\","
                        + "\"username\":\"Protegon\","
                        + "\"allowed_mentions\":{\"parse\":[]}}")
                .doesNotContain("avatar_url");
    }

    @Test
    void offlineBanIsDeliveredOnce() {
        ModerationNotifier.beginUserBan("Alice", "Admin", "cheat");

        assertThat(ModerationNotifier.endUserBan("Alice", true, "Admin banned user Alice"))
                .as("offline username ban notification")
                .isTrue();
        assertThat(ModerationNotifier.onKick("Alice", "You were banned", null, "127.0.0.1", 1L))
                .as("implicit kick of an offline ban")
                .isFalse();
    }

    @Test
    void onlineBanIsNotDuplicatedByItsKick() {
        ModerationNotifier.beginUserBan("Bob", "Moderator", "cheat");

        assertThat(ModerationNotifier.onKick("Bob", "You were banned", null, "127.0.0.2", 2L))
                .as("online ban notification from its kick")
                .isTrue();
        assertThat(ModerationNotifier.endUserBan("Bob", true, "Moderator banned user Bob"))
                .as("duplicate online ban notification")
                .isFalse();
    }

    @Test
    void cancelledBanContextIsNotReported() {
        ModerationNotifier.beginUserBan("Reset", "Admin", "cheat");
        ModerationNotifier.cancelBanContext();

        assertThat(ModerationNotifier.endUserBan("Reset", true, "Admin banned user Reset"))
                .as("cancelled ban context")
                .isFalse();
    }

    @Test
    void unbanIsNotReported() {
        assertThat(ModerationNotifier.onUserLog("Alice", Userlog.UserlogType.Banned, "reason", "Admin"))
                .as("Banned user log without an explicit ban")
                .isFalse();
        assertThat(ModerationNotifier.endUserBan("Alice", false, "Admin unbanned user Alice"))
                .as("unban notification")
                .isFalse();
    }

    @Test
    void kickRequiresAuditAndActualKick() {
        assertThat(ModerationNotifier.onKick("Carol", "UI_Policy_Kick", null, "127.0.0.3", 3L))
                .as("unrelated server kick")
                .isFalse();
        assertThat(ModerationNotifier.onUserLog("Carol", Userlog.UserlogType.Kicked, "spam", "Admin"))
                .as("kick audit record")
                .isTrue();
        assertThat(ModerationNotifier.onKick("Carol", "UI_Policy_KickReason", "spam", "127.0.0.3", 3L))
                .as("audited kick")
                .isTrue();
        assertThat(ModerationNotifier.onKick("Carol", "UI_Policy_Kick", null, "127.0.0.3", 3L))
                .as("duplicate kick")
                .isFalse();
    }

    @Test
    void steamBanIsNotDuplicatedByItsKick() {
        ModerationNotifier.beginSteamBan("76561198000000000", "Admin", "alt account");

        assertThat(ModerationNotifier.onKick(
                "Eve", "You were banned", null, "127.0.0.4", 76561198000000000L))
                .as("SteamID ban kick")
                .isTrue();
        assertThat(ModerationNotifier.endSteamBan(
                "76561198000000000", true, "Admin banned SteamID 76561198000000000(Eve, )"))
                .as("duplicate SteamID ban")
                .isFalse();
    }

    @Test
    void banKickWithoutContextIsReportedOnce() {
        assertThat(ModerationNotifier.onKick(
                "Mallory", "You were banned", null, "127.0.0.5", 5L))
                .as("ban kick without an explicit context")
                .isTrue();
        assertThat(ModerationNotifier.onKick(
                "Mallory", "UI_Policy_Ban", null, "127.0.0.5", 5L))
                .as("duplicate fallback ban kick")
                .isFalse();
    }

    @Test
    void ipBanIsOnlyReportedForOnlinePlayer() {
        assertThat(ModerationNotifier.onIpBan(
                "127.0.0.6", "Admin", "reason", true, "Admin banned IP 127.0.0.6"))
                .as("IP ban without an online player")
                .isFalse();
        assertThat(ModerationNotifier.onIpBan(
                "127.0.0.6", "Admin", "reason", false, "Admin unbanned IP 127.0.0.6"))
                .as("IP unban")
                .isFalse();
    }

    @Test
    void protegonActorOverrideIsApplied() {
        ModerationNotifier.beginProtegonPunishment();
        try {
            assertThat(ModerationNotifier.resolveActor("Avrix"))
                    .as("Protegon punishment actor")
                    .isEqualTo("Protegon");
        } finally {
            ModerationNotifier.endProtegonPunishment();
        }
        assertThat(ModerationNotifier.resolveActor("Avrix"))
                .as("actor after the override is cleared")
                .isEqualTo("Avrix");
    }
}
