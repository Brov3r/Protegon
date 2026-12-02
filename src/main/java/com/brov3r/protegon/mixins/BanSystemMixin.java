package com.brov3r.protegon.mixins;

import com.brov3r.protegon.utils.ModerationNotifier;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import zombie.core.raknet.UdpConnection;
import zombie.network.BanSystem;

import java.sql.SQLException;

/**
 * Tracks username and SteamID bans through the vanilla {@link BanSystem} pipeline.
 *
 * <p>The context is started before vanilla kicks the target, so the implicit ban kick is
 * reported as a ban instead of a second kick event. Offline username bans are reported
 * when the ban method returns successfully. The wrapper always clears its context, even
 * when the vanilla method throws.</p>
 */
@Mixin(BanSystem.class)
public final class BanSystemMixin {

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private BanSystemMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Wraps a username-ban operation so its notification context is always cleared.
     *
     * @param username        target username
     * @param adminConnection executor connection, or {@code null} for console/API actions
     * @param reason          ban reason, or {@code null}
     * @param ban             {@code true} for a ban, {@code false} for an unban
     * @param original        original vanilla method
     * @return the unmodified vanilla result
     * @throws SQLException when the vanilla pipeline fails
     */
    @WrapMethod(
            method = "BanUser(Ljava/lang/String;Lzombie/core/raknet/UdpConnection;"
                    + "Ljava/lang/String;Z)Ljava/lang/String;"
    )
    private static String protegon$wrapUserBan(
            String username,
            UdpConnection adminConnection,
            String reason,
            boolean ban,
            Operation<String> original
    ) throws SQLException {
        if (!ban || !ModerationNotifier.isEnabled()) {
            return original.call(username, adminConnection, reason, ban);
        }

        ModerationNotifier.beginUserBan(username, actorName(adminConnection), reason);
        try {
            String result = original.call(username, adminConnection, reason, ban);
            ModerationNotifier.endUserBan(username, true, result);
            return result;
        } finally {
            ModerationNotifier.cancelBanContext();
        }
    }

    /**
     * Wraps a SteamID-ban operation so its notification context is always cleared.
     *
     * @param steamId         target SteamID64
     * @param adminConnection executor connection, or {@code null} for console/API actions
     * @param reason          ban reason, or {@code null}
     * @param ban             {@code true} for a ban, {@code false} for an unban
     * @param original        original vanilla method
     * @return the unmodified vanilla result
     * @throws SQLException when the vanilla pipeline fails
     */
    @WrapMethod(
            method = "BanUserBySteamID(Ljava/lang/String;Lzombie/core/raknet/UdpConnection;"
                    + "Ljava/lang/String;Z)Ljava/lang/String;"
    )
    private static String protegon$wrapSteamBan(
            String steamId,
            UdpConnection adminConnection,
            String reason,
            boolean ban,
            Operation<String> original
    ) throws SQLException {
        if (!ban || !ModerationNotifier.isEnabled()) {
            return original.call(steamId, adminConnection, reason, ban);
        }

        ModerationNotifier.beginSteamBan(steamId, actorName(adminConnection), reason);
        try {
            String result = original.call(steamId, adminConnection, reason, ban);
            ModerationNotifier.endSteamBan(steamId, true, result);
            return result;
        } finally {
            ModerationNotifier.cancelBanContext();
        }
    }

    /**
     * Reports an IP ban after the vanilla pipeline confirms it.
     *
     * @param ip              banned IP address
     * @param adminConnection executor connection, or {@code null} for console/API actions
     * @param reason          ban reason, or {@code null}
     * @param ban             {@code true} for a ban, {@code false} for an unban
     * @param callback        injection callback containing the vanilla result
     */
    @Inject(
            method = "BanIP(Ljava/lang/String;Lzombie/core/raknet/UdpConnection;"
                    + "Ljava/lang/String;Z)Ljava/lang/String;",
            at = @At("RETURN")
    )
    private static void protegon$onIpBan(
            String ip,
            UdpConnection adminConnection,
            String reason,
            boolean ban,
            CallbackInfoReturnable<String> callback
    ) {
        if (!ModerationNotifier.isEnabled()) {
            return;
        }
        ModerationNotifier.onIpBan(ip, actorName(adminConnection), reason, ban, callback.getReturnValue());
    }

    @Unique
    private static String actorName(UdpConnection connection) {
        try {
            if (connection == null) {
                return "System";
            }
            String username = connection.getUserName();
            return username == null || username.isBlank() ? "System" : username;
        } catch (RuntimeException exception) {
            return "System";
        }
    }
}
