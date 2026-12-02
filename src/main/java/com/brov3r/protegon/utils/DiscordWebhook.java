package com.brov3r.protegon.utils;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Sends Discord webhook notifications for moderation actions.
 *
 * <p>Notifications are sent asynchronously so a slow or unavailable Discord endpoint
 * never blocks the game thread. The webhook URL is read from {@code discordAlert} and is
 * never included in the message or in log output.</p>
 */
public final class DiscordWebhook {
    private static final Logger LOGGER = LoggerFactory.getLogger(DiscordWebhook.class);
    private static final String DEFAULT_TEMPLATE = """
            **<PUNISHMENT>** | Player: **<PLAYER_NAME>**
            **Issued by:** <ADMIN_NAME>
            **Reason:** <REASON>
            **Time:** <DATE>""";
    private static final String DEFAULT_BOT_NAME = "Protegon";
    private static final String UNKNOWN_VALUE = "unknown";
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy - HH:mm:ss");
    private static final int DEFAULT_TIMEOUT_MS = 5000;
    private static final AtomicBoolean CONFIGURATION_WARNING_LOGGED = new AtomicBoolean();
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(DEFAULT_TIMEOUT_MS))
            .build();

    /**
     * Prevents instantiation of the static utility class.
     *
     * @throws UnsupportedOperationException always
     */
    private DiscordWebhook() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Sends a notification for a kick or ban applied by Protegon.
     *
     * <p>This compatibility entry point is kept for existing callers. New moderation
     * paths use {@link #sendModerationAction(String, String, long, PunishType, String,
     * String)} so the real executor can be reported.</p>
     *
     * @param username   punished player name
     * @param ip         player IP address
     * @param steamId    player SteamID64, or {@code 0} when unavailable
     * @param punishType applied punishment ordinal
     * @param reason     punishment reason
     */
    public static void sendPunishment(String username, String ip, long steamId, int punishType, String reason) {
        PunishType[] values = PunishType.values();
        PunishType action = punishType >= 0 && punishType < values.length
                ? values[punishType]
                : PunishType.NOTHING;
        sendModerationAction(username, ip, steamId, action, "Protegon", reason);
    }

    /**
     * Sends a notification for one completed moderation action.
     *
     * <p>Only kicks and bans are sent. The request is dispatched asynchronously; transport
     * failures are logged and never affect the moderation result. An explicitly disabled
     * or unconfigured webhook produces no request.</p>
     *
     * @param username player name, or another human-readable target when no player exists
     * @param ip       player IP address, or {@code null} when unavailable
     * @param steamId  player SteamID64, or {@code 0} when unavailable
     * @param action   moderation action to report
     * @param actor    executor or source of the action, or {@code null} when unknown
     * @param reason   action reason, or {@code null} when not supplied
     */
    static void sendModerationAction(
            String username,
            String ip,
            long steamId,
            PunishType action,
            String actor,
            String reason
    ) {
        if (action != PunishType.KICK && action != PunishType.BAN) {
            return;
        }
        if (!isEnabled()) {
            return;
        }

        URI uri = parseWebhookUri(readString("webHookURL", ""));
        if (uri == null) {
            return;
        }

        String template = readString("messageTemplate", DEFAULT_TEMPLATE);
        String text = formatTemplate(template, username, ip, steamId, action, actor, reason);
        String botUsername = readString("botUsername", DEFAULT_BOT_NAME);
        String avatarUrl = readString("botAvatarURL", "");
        String payload = buildPayload(text, botUsername, avatarUrl);

        int timeoutMs = Math.max(1000, Main.getConfig()
                .node("discordAlert", "requestTimeoutMs")
                .getInt(DEFAULT_TIMEOUT_MS));

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

        try {
            CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((response, error) -> logDeliveryResult(username, response, error));
        } catch (RuntimeException exception) {
            LOGGER.warn("Discord alert for player '{}' could not be scheduled ({})",
                    username, exception.getClass().getSimpleName());
        }
    }

    private static void logDeliveryResult(
            String username,
            HttpResponse<String> response,
            Throwable error
    ) {
        if (error != null) {
            LOGGER.warn("Discord alert for player '{}' failed ({})",
                    username, error.getClass().getSimpleName());
            return;
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            LOGGER.warn("Discord alert for player '{}' rejected with HTTP {}", username, response.statusCode());
        }
    }

    static boolean isEnabled() {
        return Main.getConfig().node("discordAlert", "isEnable").getBoolean(false);
    }

    private static String readString(String key, String fallback) {
        String value = Main.getConfig().node("discordAlert", key).getString(fallback);
        return value == null ? fallback : value;
    }

    private static URI parseWebhookUri(String webhookUrl) {
        if (webhookUrl == null || webhookUrl.isBlank() || "...".equals(webhookUrl.strip())) {
            warnConfigurationOnce("Discord alerts are enabled, but discordAlert.webHookURL is not configured");
            return null;
        }

        try {
            URI uri = URI.create(webhookUrl.strip());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                warnConfigurationOnce("Discord webhook URL must be an absolute HTTPS URL");
                return null;
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            warnConfigurationOnce("Invalid Discord webhook URL configured in discordAlert.webHookURL");
            return null;
        }
    }

    private static void warnConfigurationOnce(String message) {
        if (CONFIGURATION_WARNING_LOGGED.compareAndSet(false, true)) {
            LOGGER.warn(message);
        }
    }

    static String formatTemplate(
            String template,
            String username,
            String ip,
            long steamId,
            PunishType action,
            String actor,
            String reason
    ) {
        String safeTemplate = template == null ? DEFAULT_TEMPLATE : template;
        String safeReason = safe(reason);

        String[] tokens = {
                "<PLAYER_NAME>",
                "<ADMIN_NAME>",
                "<DATE>",
                "<PUNISHMENT>",
                "<REASON>",
                "<IP>",
                "<STEAM_ID>"
        };
        String[] values = {
                safe(username),
                actorName(actor),
                DATE_FORMAT.format(ZonedDateTime.now()),
                action.name(),
                safeReason.isEmpty() ? "Not specified" : safeReason,
                safe(ip),
                steamId == 0L ? UNKNOWN_VALUE : Long.toUnsignedString(steamId)
        };

        return applyPlaceholders(safeTemplate, tokens, values).trim();
    }

    private static String applyPlaceholders(String template, String[] tokens, String[] values) {
        StringBuilder result = new StringBuilder(template.length() + 64);
        int index = 0;

        while (index < template.length()) {
            int nextIndex = -1;
            int nextToken = -1;
            for (int tokenIndex = 0; tokenIndex < tokens.length; tokenIndex++) {
                int found = template.indexOf(tokens[tokenIndex], index);
                if (found >= 0 && (nextIndex < 0 || found < nextIndex)) {
                    nextIndex = found;
                    nextToken = tokenIndex;
                }
            }

            if (nextIndex < 0) {
                result.append(template, index, template.length());
                break;
            }

            result.append(template, index, nextIndex);
            result.append(values[nextToken]);
            index = nextIndex + tokens[nextToken].length();
        }

        return result.toString();
    }

    static String buildPayload(String content, String username, String avatarUrl) {
        String safeContent = content == null ? "" : content;
        String safeUsername = safe(username);
        String safeAvatar = safe(avatarUrl);

        StringBuilder json = new StringBuilder(160 + safeContent.length());
        json.append('{')
                .append("\"content\":").append(jsonString(safeContent))
                .append(",\"username\":").append(jsonString(safeUsername.isBlank() ? DEFAULT_BOT_NAME : safeUsername))
                .append(",\"allowed_mentions\":{\"parse\":[]}");

        if (!safeAvatar.isBlank()) {
            json.append(",\"avatar_url\":").append(jsonString(safeAvatar));
        }

        return json.append('}').toString();
    }

    static String jsonString(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 2);
        escaped.append('"');
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (character < 0x20) {
                        escaped.append("\\u%04x".formatted((int) character));
                    } else {
                        escaped.append(character);
                    }
                }
            }
        }
        return escaped.append('"').toString();
    }

    private static String actorName(String actor) {
        String value = safe(actor);
        return value.isEmpty() ? "Unknown" : value;
    }

    private static String safe(String value) {
        if (value == null) {
            return "";
        }
        return value.strip().replace('\r', ' ').replace('\n', ' ');
    }
}
