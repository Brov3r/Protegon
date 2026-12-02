package com.brov3r.protegon.modules;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.IsoPlayer;
import zombie.characters.SurvivorDesc;
import zombie.characters.skills.PerkFactory;
import zombie.characters.traits.CharacterTraitDefinition;
import zombie.core.network.ByteBufferReader;
import zombie.core.raknet.UdpConnection;
import zombie.network.GameServer;
import zombie.scripting.objects.CharacterTrait;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Guards client-supplied character traits, XP boosts, and perk synchronisation.
 *
 * <p>Vanilla applies a client's trait list and XP boost map without validation and
 * copies unsynchronised perk levels into remote player fields. The policy blocks only
 * hard invariants: unknown traits, duplicates, multiplayer-disabled traits, server-side
 * mutual exclusions, XP boosts outside {@code 0..10}, and synced perk levels outside
 * {@code 0..10}. Point budgets and statically high but valid levels are not inspected.</p>
 */
public class CharacterGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(CharacterGuardModule.class);
    private static final String CONFIG_SECTION = "characterGuard";
    private static final int SYNC_PERKS_PAYLOAD_BYTES =
            Byte.BYTES + 3 * Integer.BYTES;

    private static volatile CharacterGuardModule active;

    /**
     * Creates the character profile policy descriptor.
     */
    public CharacterGuardModule() {
        super(CONFIG_SECTION, "Character Guard",
                "Blocking forged character traits, XP boosts, and perk sync values");
    }

    /**
     * Makes this policy reachable from the character mixins.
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
     * Checks whether the pending character creation must be cancelled.
     *
     * <p>The descriptor supplies the client XP boost map and the trait list supplies the
     * selected traits, including a {@code null} entry when the client sent an unknown
     * trait id. A punishment of {@link PunishType#NOTHING} or
     * {@link PunishType#LOGGING} leaves the creation intact; a kick or ban cancels it.
     * When the connection has no player slot yet, the configured punishment still decides
     * whether the invalid profile is blocked, but no player can be punished.</p>
     *
     * @param descriptor client-supplied survivor descriptor, or {@code null}
     * @param traits     client-supplied traits, or {@code null}
     * @param connection connection that sent the creation packet
     * @return {@code true} when vanilla must not create the character
     */
    public static boolean shouldCancelCreate(
            SurvivorDesc descriptor,
            List<CharacterTrait> traits,
            UdpConnection connection
    ) {
        CharacterGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        return module.shouldCancelCreateForConnection(descriptor, traits, connection);
    }

    /**
     * Checks whether the pending perk synchronisation must be cancelled.
     *
     * <p>The three levels are read from a duplicate of the packet payload, so vanilla
     * still sees the original reader position. A punishment of
     * {@link PunishType#NOTHING} or {@link PunishType#LOGGING} leaves the synchronisation
     * intact; a kick or ban cancels it.</p>
     *
     * @param reader     packet payload at the beginning of the sync packet
     * @param connection connection that sent the packet
     * @return {@code true} when vanilla must not apply the synchronised levels
     */
    public static boolean shouldCancelSyncPerks(
            ByteBufferReader reader,
            UdpConnection connection
    ) {
        CharacterGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        return module.shouldCancelSyncPerksForConnection(reader, connection);
    }

    /**
     * Checks whether a perk boost level is inside the vanilla contract.
     *
     * @param level perk boost or remote perk level
     * @return {@code true} when the level is between 0 and 10 inclusive
     */
    static boolean isValidPerkLevel(int level) {
        return CharacterTraitValidator.isValidPerkLevel(level);
    }

    private boolean shouldCancelCreateForConnection(
            SurvivorDesc descriptor,
            List<CharacterTrait> traits,
            UdpConnection connection
    ) {
        if (connection == null) {
            return false;
        }

        Optional<CharacterTraitValidator.Violation> violation =
                CharacterTraitValidator.findViolation(snapshotTraits(traits), xpBoosts(descriptor));
        if (violation.isEmpty()) {
            return false;
        }

        IsoPlayer player = primaryPlayer(connection);
        boolean exempt = player == null
                ? ModuleUtils.isExempt(getConfigName(), connection)
                : ModuleUtils.isExempt(getConfigName(), player);
        if (exempt) {
            return false;
        }

        int punishment;
        if (player == null) {
            punishment = configuredPunishType();
            LOGGER.warn("Character policy violation {} for '{}' without an active player slot; "
                            + "configured punishment is {}",
                    violation.get(), connection.getUserName(), punishment);
        } else {
            punishment = ModuleUtils.punishPlayer(getConfigName(), connection, player);
        }

        return punishment >= PunishType.KICK.ordinal();
    }

    private boolean shouldCancelSyncPerksForConnection(
            ByteBufferReader reader,
            UdpConnection connection
    ) {
        if (reader == null || connection == null || reader.remaining() < SYNC_PERKS_PAYLOAD_BYTES) {
            return false;
        }

        ByteBuffer payload = reader.bb.duplicate().order(reader.bb.order());
        int playerIndex = payload.get();
        int sneakLevel = payload.getInt();
        int strengthLevel = payload.getInt();
        int fitnessLevel = payload.getInt();

        if (isValidPerkLevel(sneakLevel)
                && isValidPerkLevel(strengthLevel)
                && isValidPerkLevel(fitnessLevel)) {
            return false;
        }

        IsoPlayer player = GameServer.getPlayerFromConnection(connection, playerIndex);
        if (player == null) {
            return false;
        }

        if (ModuleUtils.isExempt(getConfigName(), player)) {
            return false;
        }

        LOGGER.debug("Invalid perk sync from '{}': sneak={}, strength={}, fitness={}",
                player.getUsername(), sneakLevel, strengthLevel, fitnessLevel);
        int punishment = ModuleUtils.punishPlayer(getConfigName(), connection, player);
        return punishment >= PunishType.KICK.ordinal();
    }

    private static List<CharacterTraitValidator.TraitSnapshot> snapshotTraits(
            List<CharacterTrait> traits
    ) {
        if (traits == null) {
            return List.of();
        }

        List<CharacterTraitValidator.TraitSnapshot> snapshots = new ArrayList<>(traits.size());
        for (CharacterTrait trait : traits) {
            if (trait == null) {
                snapshots.add(CharacterTraitValidator.TraitSnapshot.unknown());
                continue;
            }

            CharacterTraitDefinition definition =
                    CharacterTraitDefinition.getCharacterTraitDefinition(trait);
            Set<String> mutuallyExclusiveIds = new HashSet<>();
            if (definition != null) {
                for (CharacterTrait exclusive : definition.getMutuallyExclusiveTraits()) {
                    if (exclusive != null) {
                        mutuallyExclusiveIds.add(exclusive.toString());
                    }
                }
            }

            snapshots.add(new CharacterTraitValidator.TraitSnapshot(
                    trait.toString(),
                    definition != null && definition.isDisabledInMultiplayer(),
                    mutuallyExclusiveIds
            ));
        }
        return snapshots;
    }

    private static Map<String, Integer> xpBoosts(SurvivorDesc descriptor) {
        if (descriptor == null || descriptor.getXPBoostMap() == null) {
            return Map.of();
        }

        Map<String, Integer> boosts = new HashMap<>();
        for (Map.Entry<PerkFactory.Perk, Integer> entry
                : descriptor.getXPBoostMap().entrySet()) {
            PerkFactory.Perk perk = entry.getKey();
            boosts.put(perk == null ? "unknown" : String.valueOf(perk.getId()), entry.getValue());
        }
        return boosts;
    }

    private int configuredPunishType() {
        int configured = Main.getConfig()
                .node(getConfigName(), "punishType")
                .getInt(PunishType.NOTHING.ordinal());
        return Math.max(
                PunishType.NOTHING.ordinal(),
                Math.min(PunishType.BAN.ordinal(), configured)
        );
    }

    private static IsoPlayer primaryPlayer(UdpConnection connection) {
        String primaryName = connection.getUserName();
        if (primaryName == null || primaryName.isBlank()) {
            return null;
        }

        for (IsoPlayer player : connection.players) {
            if (player != null && primaryName.equals(player.getUsername())) {
                return player;
            }
        }
        return null;
    }
}
