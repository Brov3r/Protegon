package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.CombatGuardModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;
import zombie.inventory.types.HandWeapon;
import zombie.network.PacketTypes;
import zombie.network.fields.character.ConnectionPlayer;
import zombie.network.fields.hit.Weapon;
import zombie.network.packets.hit.PlayerHitPacket;

import java.util.List;

/**
 * Enforces the combat policy at the head of {@code PlayerHitPacket#processServer}.
 *
 * <p>The packet framework resolves the attacker, the attacking weapon, and all
 * per-target entries before the server handler runs. The hook therefore sees the same
 * objects vanilla is about to process and can cancel the complete hit packet before any
 * damage, fall, or vehicle reaction is applied.</p>
 *
 * <p>The shadowed fields are declared directly in {@link PlayerHitPacket}. Per-target
 * fields are read by the module through the packet hierarchy because the individual
 * target packets inherit them from {@code PlayerHit} and declare no server handler of
 * their own.</p>
 */
@Mixin(PlayerHitPacket.class)
public final class CombatGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(CombatGuardMixin.class);

    @Shadow
    @Final
    private ConnectionPlayer player;

    @Shadow
    @Final
    private Weapon weapon;

    @Shadow
    @Final
    private List<?> packets;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private CombatGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels a hit packet that violates the combat policy.
     *
     * @param packetType native packet type
     * @param connection connection that sent the hit packet
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void protegon$guardCombat(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            IsoPlayer wielder = player == null ? null : player.getPlayer();
            HandWeapon handWeapon = weapon == null ? null : weapon.getWeapon();
            cancel = CombatGuardModule.shouldCancel(wielder, handWeapon, packets, connection);
        } catch (RuntimeException exception) {
            LOGGER.warn("Combat guard failed for '{}'; allowing the hit packet",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
