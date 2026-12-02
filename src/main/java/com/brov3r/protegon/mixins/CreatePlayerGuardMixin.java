package com.brov3r.protegon.mixins;

import com.brov3r.protegon.modules.CharacterGuardModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import zombie.characters.SurvivorDesc;
import zombie.core.raknet.UdpConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.character.CreatePlayerPacket;
import zombie.scripting.objects.CharacterTrait;

import java.util.List;

/**
 * Guards the server-side character creation before vanilla applies the client profile.
 *
 * <p>The hook runs at the head of {@code CreatePlayerPacket#processServer}. The policy
 * inspects the parsed survivor descriptor and trait list for unknown traits, duplicates,
 * multiplayer-disabled traits, server-defined mutual exclusions, and XP boosts outside
 * the vanilla range.</p>
 */
@Mixin(CreatePlayerPacket.class)
public final class CreatePlayerGuardMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger(CreatePlayerGuardMixin.class);

    @Shadow
    private SurvivorDesc survivorDescriptor;

    @Shadow
    @Final
    private List<CharacterTrait> characterTraits;

    /**
     * Prevents instantiation of the mixin class.
     *
     * @throws UnsupportedOperationException always
     */
    private CreatePlayerGuardMixin() {
        throw new UnsupportedOperationException("Mixin classes cannot be instantiated");
    }

    /**
     * Cancels character creation when the client profile violates a hard invariant.
     *
     * @param packetType native packet type
     * @param connection connection that sent the packet
     * @param callback   injection callback provided by the mixin framework
     */
    @Inject(
            method = "processServer(Lzombie/network/PacketTypes$PacketType;"
                    + "Lzombie/core/raknet/UdpConnection;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void protegon$guardCreatePlayer(
            PacketTypes.PacketType packetType,
            UdpConnection connection,
            CallbackInfo callback
    ) {
        boolean cancel;
        try {
            cancel = CharacterGuardModule.shouldCancelCreate(
                    survivorDescriptor,
                    characterTraits,
                    connection
            );
        } catch (RuntimeException exception) {
            LOGGER.warn("Character creation policy failed for '{}'; allowing the creation",
                    connection == null ? "unknown" : connection.getUserName(), exception);
            cancel = false;
        }

        if (cancel) {
            callback.cancel();
        }
    }
}
