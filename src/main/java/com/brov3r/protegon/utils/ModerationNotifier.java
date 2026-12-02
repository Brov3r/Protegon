package com.brov3r.protegon.utils;

import com.avrix.api.utils.PlayerLookupUtils;
import com.brov3r.protegon.enums.PunishType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;
import zombie.network.GameServer;
import zombie.network.Userlog;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Correlates vanilla moderation audit records with the kick packet that follows them.
 *
 * <p>Project Zomboid writes a {@code Kicked} user log before sending the kick packet and
 * writes a {@code Banned} user log for both bans and unbans. This class therefore never
 * treats a disconnect as a kick and never treats every {@code Banned} record as a ban:
 * kicks require both an audit record and an actual {@code GameServer#kick} call, while
 * bans are reported from the explicit {@code BanSystem} ban methods.</p>
 *
 * <p>A single ban operation may also kick the target. The ban context suppresses that
 * implicit kick so the action is delivered exactly once.</p>
 */
public final class ModerationNotifier {
    private static final Logger LOGGER = LoggerFactory.getLogger(ModerationNotifier.class);
    private static final long CORRELATION_WINDOW_MS = 5_000L;
    private static final Map<String, KickIntent> PENDING_KICKS = new ConcurrentHashMap<>();
    private static final Map<String, Long> RECENT_BANS = new ConcurrentHashMap<>();
    private static final ThreadLocal<BanContext> BAN_CONTEXT = new ThreadLocal<>();
    private static final ThreadLocal<String> ACTOR_OVERRIDE = new ThreadLocal<>();

    /**
     * Prevents instantiation of the static utility class.
     *
     * @throws UnsupportedOperationException always
     */
    private ModerationNotifier() {
        throw new UnsupportedOperationException("Static utility class cannot be instantiated");
    }

    /**
     * Checks whether moderation notifications are enabled.
     *
     * @return {@code true} when Discord notifications are enabled
     */
    public static boolean isEnabled() {
        try {
            return DiscordWebhook.isEnabled();
        } catch (RuntimeException exception) {
            LOGGER.debug("Could not read the Discord notification setting ({})",
                    exception.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Starts a username-ban operation that may kick the target before returning.
     *
     * @param username target username
     * @param actor    executor reported by the vanilla ban pipeline, or {@code null}
     * @param reason   ban reason, or {@code null} when not supplied
     */
    public static void beginUserBan(String username, String actor, String reason) {
        try {
            if (isBlank(username)) {
                BAN_CONTEXT.remove();
                return;
            }
            BAN_CONTEXT.set(new BanContext(
                    false,
                    username.strip(),
                    null,
                    resolveActor(actor),
                    reason
            ));
        } catch (RuntimeException exception) {
            BAN_CONTEXT.remove();
            logNotificationFailure(exception);
        }
    }

    /**
     * Finishes a username-ban operation.
     *
     * @param username target username
     * @param ban      {@code true} when the operation was a ban, {@code false} for an unban
     * @param result   message returned by the vanilla ban pipeline
     * @return {@code true} when an offline ban notification was dispatched
     */
    public static boolean endUserBan(String username, boolean ban, String result) {
        try {
            BanContext context = BAN_CONTEXT.get();
            if (context == null || context.steamTarget || !sameText(context.username, username)) {
                return false;
            }

            BAN_CONTEXT.remove();
            if (!ban || context.delivered || !isSuccessfulUserBan(result)) {
                return false;
            }
            return recordBan(username, null, 0L, context.actor, context.reason, System.currentTimeMillis());
        } catch (RuntimeException exception) {
            BAN_CONTEXT.remove();
            logNotificationFailure(exception);
            return false;
        }
    }

    /**
     * Starts a SteamID-ban operation that may kick linked accounts before returning.
     *
     * @param steamId target SteamID64
     * @param actor   executor reported by the vanilla ban pipeline, or {@code null}
     * @param reason  ban reason, or {@code null} when not supplied
     */
    public static void beginSteamBan(String steamId, String actor, String reason) {
        try {
            if (isBlank(steamId)) {
                BAN_CONTEXT.remove();
                return;
            }
            BAN_CONTEXT.set(new BanContext(
                    true,
                    null,
                    steamId.strip(),
                    resolveActor(actor),
                    reason
            ));
        } catch (RuntimeException exception) {
            BAN_CONTEXT.remove();
            logNotificationFailure(exception);
        }
    }

    /**
     * Finishes a SteamID-ban operation.
     *
     * @param steamId target SteamID64
     * @param ban     {@code true} when the operation was a ban, {@code false} for an unban
     * @param result  message returned by the vanilla ban pipeline
     * @return {@code true} when a ban notification for an online linked player was dispatched
     */
    public static boolean endSteamBan(String steamId, boolean ban, String result) {
        try {
            BanContext context = BAN_CONTEXT.get();
            if (context == null || !context.steamTarget || !sameText(context.steamId, steamId)) {
                return false;
            }

            BAN_CONTEXT.remove();
            if (!ban || context.delivered || !isSuccessfulSteamBan(result)) {
                return false;
            }

            IsoPlayer player = PlayerLookupUtils.getPlayerBySteamId(steamId).orElse(null);
            if (player == null || isBlank(player.getUsername())) {
                return false;
            }

            UdpConnection connection = PlayerLookupUtils.getConnection(player).orElse(null);
            return recordBan(
                    player.getUsername(),
                    connection == null ? null : connection.getIP(),
                    connection == null ? 0L : connection.getSteamId(),
                    context.actor,
                    context.reason,
                    System.currentTimeMillis()
            );
        } catch (RuntimeException exception) {
            BAN_CONTEXT.remove();
            logNotificationFailure(exception);
            return false;
        }
    }

    /**
     * Clears any ban context owned by the current thread.
     *
     * <p>This is safe to call after a successful operation as well as from a
     * {@code finally} block when the vanilla method throws.</p>
     */
    public static void cancelBanContext() {
        BAN_CONTEXT.remove();
    }

    /**
     * Reports an IP ban when the banned address belongs to an online player.
     *
     * <p>Vanilla {@code BanSystem#BanIP} does not kick the player, so the notification is
     * emitted after the pipeline confirms success. If no online player owns the address,
     * no player-level event is produced.</p>
     *
     * @param ip       banned IP address
     * @param actor    executor reported by the vanilla ban pipeline, or {@code null}
     * @param reason   ban reason, or {@code null} when not supplied
     * @param ban      {@code true} for a ban, {@code false} for an unban
     * @param result   message returned by the vanilla ban pipeline
     * @return {@code true} when a notification for an online player was dispatched
     */
    public static boolean onIpBan(String ip, String actor, String reason, boolean ban, String result) {
        try {
            if (!ban || isBlank(ip) || !isSuccessfulIpBan(result)) {
                return false;
            }

            UdpConnection connection = GameServer.getConnectionByIp(ip.strip());
            if (connection == null || isBlank(connection.getUserName())) {
                return false;
            }

            return recordBan(
                    connection.getUserName(),
                    connection.getIP(),
                    connection.getSteamId(),
                    actor,
                    reason,
                    System.currentTimeMillis()
            );
        } catch (RuntimeException exception) {
            logNotificationFailure(exception);
            return false;
        }
    }

    /**
     * Records a vanilla moderation user log and arms a kick intent when appropriate.
     *
     * <p>Only {@code Kicked} records are used. They are confirmed later by an actual
     * kick call, so failed kicks and mere disconnects are not reported.</p>
     *
     * @param username target username
     * @param type     user log type
     * @param reason   logged reason
     * @param issuedBy executor or source recorded by vanilla
     * @return {@code true} when a kick intent was armed
     */
    public static boolean onUserLog(
            String username,
            Userlog.UserlogType type,
            String reason,
            String issuedBy
    ) {
        try {
            if (type != Userlog.UserlogType.Kicked || isBlank(username)) {
                return false;
            }

            long now = System.currentTimeMillis();
            prunePendingKicks(now);
            PENDING_KICKS.put(key(username), new KickIntent(reason, issuedBy, now));
            return true;
        } catch (RuntimeException exception) {
            logNotificationFailure(exception);
            return false;
        }
    }

    /**
     * Records an actual kick packet.
     *
     * <p>A kick is reported only when a matching moderation audit record is pending, or
     * when the kick is the implicit disconnect of a ban performed by {@code BanSystem}.
     * Unrelated server kicks, timeouts and disconnects are ignored.</p>
     *
     * @param username    target username
     * @param description vanilla kick description
     * @param reason      kick reason, or {@code null}
     * @param ip          target IP address, or {@code null}
     * @param steamId     target SteamID64, or {@code 0}
     * @return {@code true} when an event was dispatched
     */
    public static boolean onKick(
            String username,
            String description,
            String reason,
            String ip,
            long steamId
    ) {
        try {
            if (isBlank(username)) {
                return false;
            }

            long now = System.currentTimeMillis();
            String key = key(username);
            if (isRecentlyBanned(key, now)) {
                PENDING_KICKS.remove(key);
                return false;
            }

            BanContext context = BAN_CONTEXT.get();
            if (context != null
                    && (context.steamTarget || sameText(context.username, username))
                    && isBanKick(description)) {
                context.delivered = true;
                return recordBan(username, ip, steamId, context.actor, context.reason, now);
            }

            if (isBanKick(description)) {
                PENDING_KICKS.remove(key);
                return recordBan(username, ip, steamId, null, reason, now);
            }

            KickIntent intent = PENDING_KICKS.remove(key);
            if (intent == null || isExpired(intent.timestamp, now)) {
                return false;
            }

            if (isUnrelatedKick(description, reason)) {
                return false;
            }

            DiscordWebhook.sendModerationAction(
                    username,
                    ip,
                    steamId,
                    PunishType.KICK,
                    resolveActor(intent.issuedBy),
                    intent.reason
            );
            return true;
        } catch (RuntimeException exception) {
            logNotificationFailure(exception);
            return false;
        }
    }

    /**
     * Marks the current thread as applying a Protegon punishment.
     *
     * <p>The mark attributes the next audit record to Protegon instead of the generic
     * API executor written by the vanilla and Avrix ban pipelines.</p>
     */
    static void beginProtegonPunishment() {
        ACTOR_OVERRIDE.set("Protegon");
    }

    /**
     * Clears the Protegon punishment mark from the current thread.
     */
    static void endProtegonPunishment() {
        ACTOR_OVERRIDE.remove();
    }

    static String resolveActor(String issuedBy) {
        String override = ACTOR_OVERRIDE.get();
        if (override != null && !override.isBlank()) {
            return override;
        }
        return isBlank(issuedBy) ? "Unknown" : issuedBy.strip();
    }

    static void resetForTests() {
        PENDING_KICKS.clear();
        RECENT_BANS.clear();
        BAN_CONTEXT.remove();
        ACTOR_OVERRIDE.remove();
    }

    private static boolean recordBan(
            String username,
            String ip,
            long steamId,
            String actor,
            String reason,
            long now
    ) {
        String key = key(username);
        if (key.isEmpty() || isRecentlyBanned(key, now)) {
            return false;
        }

        markRecentBan(key, now);
        Target target = resolveTarget(username, ip, steamId);
        DiscordWebhook.sendModerationAction(
                username,
                target.ip,
                target.steamId,
                PunishType.BAN,
                resolveActor(actor),
                reason
        );
        return true;
    }

    private static Target resolveTarget(String username, String ip, long steamId) {
        String resolvedIp = ip == null ? "" : ip.strip();
        long resolvedSteamId = steamId;

        if ((resolvedIp.isEmpty() || resolvedSteamId == 0L) && !isBlank(username)) {
            IsoPlayer player = PlayerLookupUtils.getPlayerByUsername(username).orElse(null);
            UdpConnection connection = player == null
                    ? null
                    : PlayerLookupUtils.getConnection(player).orElse(null);
            if (connection != null) {
                if (resolvedIp.isEmpty() && connection.getIP() != null) {
                    resolvedIp = connection.getIP().strip();
                }
                if (resolvedSteamId == 0L) {
                    resolvedSteamId = connection.getSteamId();
                }
            }
        }

        return new Target(resolvedIp, resolvedSteamId);
    }

    private static boolean isRecentlyBanned(String key, long now) {
        Long markedAt = RECENT_BANS.get(key);
        if (markedAt == null) {
            return false;
        }
        if (!isExpired(markedAt, now)) {
            return true;
        }
        RECENT_BANS.remove(key, markedAt);
        return false;
    }

    private static void markRecentBan(String key, long now) {
        RECENT_BANS.entrySet().removeIf(entry -> isExpired(entry.getValue(), now));
        RECENT_BANS.put(key, now);
    }

    private static void prunePendingKicks(long now) {
        PENDING_KICKS.entrySet().removeIf(entry -> isExpired(entry.getValue().timestamp, now));
    }

    private static boolean isExpired(long timestamp, long now) {
        return now - timestamp > CORRELATION_WINDOW_MS;
    }

    private static boolean isAttemptedBan(String result, String marker) {
        if (result == null || result.isBlank()) {
            return false;
        }
        return result.toLowerCase(Locale.ROOT).contains(marker);
    }

    private static boolean isSuccessfulUserBan(String result) {
        return isAttemptedBan(result, " banned user ");
    }

    private static boolean isSuccessfulSteamBan(String result) {
        return isAttemptedBan(result, " banned steamid ");
    }

    private static boolean isSuccessfulIpBan(String result) {
        return isAttemptedBan(result, " banned ip ");
    }

    /**
     * Checks whether a kick cannot belong to the pending moderation intent.
     *
     * <p>Admin kicks always use {@code UI_Policy_Kick} without a reason or
     * {@code UI_Policy_KickReason}. The ping limiter reuses {@code UI_Policy_Kick} with its
     * fixed {@code UI_OnConnectFailed_Ping} reason, so that exact pair is not a moderation
     * action. Other internal kicks reuse the policy descriptions with fixed reasons and
     * cannot be separated reliably, so they are deliberately not guessed.</p>
     *
     * @param description vanilla kick description
     * @param reason      kick reason, or {@code null}
     * @return {@code true} when the kick is a known non-moderation kick
     */
    private static boolean isUnrelatedKick(String description, String reason) {
        if (!"UI_Policy_Kick".equals(description)
                && !"UI_Policy_KickReason".equals(description)) {
            return true;
        }
        return "UI_Policy_Kick".equals(description)
                && "UI_OnConnectFailed_Ping".equals(reason);
    }

    private static boolean isBanKick(String description) {
        if (description == null) {
            return false;
        }
        String value = description.strip();
        return "You were banned".equals(value) || "UI_Policy_Ban".equals(value);
    }

    private static boolean sameText(String first, String second) {
        return first != null && second != null
                && first.strip().equalsIgnoreCase(second.strip());
    }

    private static String key(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static void logNotificationFailure(RuntimeException exception) {
        LOGGER.debug("Moderation notification was not created ({})",
                exception.getClass().getSimpleName());
    }

    private record KickIntent(String reason, String issuedBy, long timestamp) {
    }

    private record Target(String ip, long steamId) {
    }

    private static final class BanContext {
        private final boolean steamTarget;
        private final String username;
        private final String steamId;
        private final String actor;
        private final String reason;
        private boolean delivered;

        private BanContext(
                boolean steamTarget,
                String username,
                String steamId,
                String actor,
                String reason
        ) {
            this.steamTarget = steamTarget;
            this.username = username;
            this.steamId = steamId;
            this.actor = actor;
            this.reason = reason;
        }
    }
}
