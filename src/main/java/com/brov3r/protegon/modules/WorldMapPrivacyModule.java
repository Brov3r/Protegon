package com.brov3r.protegon.modules;

import com.avrix.api.events.SubscribeEvent;
import com.brov3r.protegon.Main;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.Capability;
import zombie.characters.Faction;
import zombie.characters.IsoPlayer;
import zombie.characters.Role;
import zombie.core.network.ByteBufferWriter;
import zombie.core.raknet.UdpConnection;
import zombie.iso.areas.SafeHouse;
import zombie.network.GameServer;
import zombie.network.IConnection;
import zombie.network.PacketTypes;
import zombie.worldMap.network.WorldMapServer;
import zombie.worldMap.network.WorldMapSymbolNetworkInfo;
import zombie.worldMap.symbols.SymbolSaveData;
import zombie.worldMap.symbols.WorldMapBaseSymbol;
import zombie.worldMap.symbols.WorldMapSymbols;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Prevents foreign private world map symbols from reaching a client.
 *
 * <p>The initial world map snapshot is written by {@code WorldMapServer.sendRequestData}
 * during login. The module installs a recipient context around that write and emits only
 * the symbols visible to the recipient, so hidden symbols are never serialized.</p>
 *
 * <p>Runtime adds, removes, modifications, and private conversions are broadcast by
 * {@code WorldMapServer.sendPacket}. The module replaces that broadcast with per-connection
 * delivery and keeps a known set per connection. A symbol that becomes invisible is
 * removed from clients that received it, and a removal is never sent for a symbol the
 * client never knew.</p>
 *
 * <p>The policy only filters outgoing data and never punishes a player. Missing recipient
 * data fails closed: hidden or unidentifiable recipients receive no shared symbols.</p>
 */
public class WorldMapPrivacyModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(WorldMapPrivacyModule.class);
    private static final String CONFIG_SECTION = "worldMapPrivacy";
    private static final String ADMIN_ROLE = "admin";
    private static final String OBSERVER_ROLE = "observer";
    private static final int SAVE_WORLD_VERSION = 251;
    private static final int SAVE_SYMBOLS_VERSION = 2;
    private static final int REMOVAL_PACKET_SIZE = 8;
    private static final ThreadLocal<SnapshotContext> SNAPSHOT_CONTEXT = new ThreadLocal<>();
    private static final ThreadLocal<UpdateContext> UPDATE_CONTEXT = new ThreadLocal<>();

    private static volatile WorldMapPrivacyModule active;
    private WorldMapPrivacyPolicy policy;

    /**
     * Creates the world map privacy policy descriptor.
     */
    public WorldMapPrivacyModule() {
        super(CONFIG_SECTION, "World Map Privacy",
                "Hides foreign private world map symbols from clients");
    }

    /**
     * Builds the policy from the current configuration and makes it reachable from mixins.
     */
    @Override
    public void onEnable() {
        policy = new WorldMapPrivacyPolicy(
                Main.getConfig().node(CONFIG_SECTION, "allowPrivileged").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "includeAuthor").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "includeEveryone").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "includeFaction").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "includeSafehouse").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "includePlayers").getBoolean(true)
        );
        active = this;
    }

    /**
     * Makes the policy unreachable and clears any leftover request context.
     */
    @Override
    public void onDisable() {
        if (active == this) {
            active = null;
        }
        policy = null;
        SNAPSHOT_CONTEXT.remove();
        UPDATE_CONTEXT.remove();
    }

    /**
     * Forgets per-connection symbol knowledge when the network session is closed for good.
     *
     * <p>A character disconnect or respawn keeps the connection and must not clear the
     * known set. Only a socket-level disconnect does.</p>
     *
     * @param connection disconnected connection
     * @param reason     disconnect reason
     */
    @SubscribeEvent(custom = "OnClientDisconnect")
    public void onClientDisconnect(UdpConnection connection, String reason) {
        WorldMapPrivacyPolicy current = policy;
        if (current != null && connection != null) {
            current.forgetConnection(connection);
        }
    }

    /**
     * Marks the beginning of a world map snapshot write for one recipient.
     *
     * <p>The context is thread-local and must be cleared by {@link #endSnapshot()} in a
     * {@code finally} block. A null recipient is recorded on purpose so the snapshot
     * writer can fail closed instead of falling back to the unfiltered list.</p>
     *
     * @param connection recipient of the snapshot, or {@code null} when unknown
     */
    public static void beginSnapshot(IConnection connection) {
        WorldMapPrivacyModule module = active;
        if (module != null && module.isEnabled()) {
            SNAPSHOT_CONTEXT.set(new SnapshotContext(connection));
        }
    }

    /**
     * Clears the snapshot recipient context.
     *
     * <p>Safe to call when no context was set. The context is always removed so a failed
     * snapshot cannot affect a later request.</p>
     */
    public static void endSnapshot() {
        SNAPSHOT_CONTEXT.remove();
    }

    /**
     * Writes the recipient-visible part of a world map snapshot.
     *
     * <p>The font table is written for all symbols because it contains font and layer names
     * only. The symbol count and the symbol list contain only symbols the recipient may see.
     * When the module is active but the recipient is unknown, or when the policy is
     * missing, an empty but well-formed snapshot is written.</p>
     *
     * @param output  target snapshot buffer
     * @param symbols complete server symbol collection
     * @return {@code true} when the module wrote the snapshot and vanilla must be skipped
     * @throws IOException when the vanilla symbol serializer fails
     */
    public static boolean filterSnapshot(ByteBuffer output, WorldMapSymbols symbols) throws IOException {
        WorldMapPrivacyModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        SnapshotContext context = SNAPSHOT_CONTEXT.get();
        if (context == null || output == null) {
            return false;
        }

        WorldMapPrivacyPolicy current = module.policy;
        if (current == null || symbols == null) {
            output.put((byte) 0);
            output.putInt(0);
            return true;
        }

        IConnection recipient = context.recipient();
        List<SnapshotSymbol> visible = new ArrayList<>();
        Set<Integer> visibleIds = new HashSet<>();

        if (recipient != null) {
            for (int index = 0; index < symbols.getSymbolCount(); index++) {
                WorldMapBaseSymbol symbol = symbols.getSymbolByIndex(index);
                if (symbol == null || symbol.getNetworkInfo() == null) {
                    continue;
                }

                try {
                    if (canSee(current, recipient, symbol)) {
                        WorldMapSymbolNetworkInfo networkInfo = symbol.getNetworkInfo();
                        visible.add(new SnapshotSymbol(symbol, networkInfo));
                        visibleIds.add(networkInfo.getID());
                    }
                } catch (RuntimeException exception) {
                    LOGGER.warn("World map snapshot filter skipped symbol {} for '{}'",
                            safeSymbolId(symbol), safeUserName(recipient), exception);
                }
            }
        }

        SymbolSaveData saveData = new SymbolSaveData(SAVE_WORLD_VERSION, SAVE_SYMBOLS_VERSION);
        saveData.save(output, symbols);
        output.putInt(visible.size());
        for (SnapshotSymbol entry : visible) {
            entry.networkInfo().save(output);
            output.put((byte) entry.symbol().getType().ordinal());
            entry.symbol().save(output, saveData);
        }

        if (recipient != null) {
            current.replaceKnown(recipient, visibleIds);
        }
        return true;
    }

    /**
     * Marks the beginning of one per-symbol update.
     *
     * <p>The context is thread-local and must be cleared by {@link #endUpdate()} in a
     * {@code finally} block.</p>
     *
     * @param action update opcode
     * @param symbol updated symbol, or {@code null} for a removal
     * @param symbolId symbol identifier used when no symbol instance is available
     */
    public static void beginUpdate(
            WorldMapPrivacyPolicy.UpdateAction action,
            WorldMapBaseSymbol symbol,
            int symbolId
    ) {
        WorldMapPrivacyModule module = active;
        if (module != null && module.isEnabled()) {
            UPDATE_CONTEXT.set(new UpdateContext(action, symbol, symbolId));
        }
    }

    /**
     * Clears the per-symbol update context.
     *
     * <p>Safe to call when no context was set. The context is always removed so a failed
     * update cannot affect a later broadcast.</p>
     */
    public static void endUpdate() {
        UPDATE_CONTEXT.remove();
    }

    /**
     * Replaces a vanilla world map symbol broadcast with per-connection delivery.
     *
     * <p>The prepared packet buffer is copied before vanilla is cancelled. Each connection
     * receives the original packet only when the policy allows it. A known but now
     * invisible symbol is replaced with a removal packet. Single-player and client packet
     * paths are left to vanilla.</p>
     *
     * @param packet prepared world map packet buffer
     * @return {@code true} when vanilla broadcast must be cancelled
     */
    public static boolean filterUpdate(ByteBuffer packet) {
        if (!GameServer.server) {
            return false;
        }

        WorldMapPrivacyModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        UpdateContext context = UPDATE_CONTEXT.get();
        if (context == null || packet == null) {
            return true;
        }

        WorldMapPrivacyPolicy current = module.policy;
        if (current == null) {
            return true;
        }

        try {
            module.dispatchUpdate(current, context, packet);
        } catch (RuntimeException exception) {
            LOGGER.warn("World map update filter failed for opcode {} and symbol {}; suppressing the broadcast",
                    context.action(), context.id(), exception);
        }
        return true;
    }

    private void dispatchUpdate(
            WorldMapPrivacyPolicy current,
            UpdateContext context,
            ByteBuffer packet
    ) {
        int symbolId = resolveSymbolId(context);
        if (symbolId <= 0) {
            LOGGER.warn("World map update filter skipped an update without a valid symbol identifier");
            return;
        }

        byte[] payload = copyPacket(packet);
        byte[] removal = null;

        for (UdpConnection connection : connections()) {
            if (connection == null || !connection.isFullyConnected()) {
                continue;
            }

            try {
                boolean known = current.isKnown(connection, symbolId);
                boolean visible = context.symbol() != null
                        && canSee(current, connection, context.symbol());
                WorldMapPrivacyPolicy.UpdateDecision decision =
                        current.decideUpdate(context.action(), known, visible);

                if (decision.sendPacket()) {
                    sendPayload(connection, payload);
                } else if (decision.sendRemoval()) {
                    if (removal == null) {
                        removal = buildRemovalPacket(symbolId);
                    }
                    sendPayload(connection, removal);
                }

                if (decision.known()) {
                    current.markKnown(connection, symbolId);
                } else {
                    current.forgetKnown(connection, symbolId);
                }
            } catch (RuntimeException exception) {
                LOGGER.warn("World map update delivery failed for '{}'",
                        safeUserName(connection), exception);
            }
        }
    }

    private static boolean canSee(
            WorldMapPrivacyPolicy policy,
            IConnection connection,
            WorldMapBaseSymbol symbol
    ) {
        if (policy == null || connection == null || symbol == null || !symbol.isShared()) {
            return false;
        }

        String username = safeUserName(connection);
        if (username.isBlank()) {
            return false;
        }

        if (isExempt(connection)) {
            return true;
        }

        WorldMapPrivacyPolicy.SymbolView view = toSymbolView(symbol);
        if (view == null) {
            return false;
        }

        return policy.isVisible(view, toViewer(connection, username));
    }

    private static WorldMapPrivacyPolicy.SymbolView toSymbolView(WorldMapBaseSymbol symbol) {
        WorldMapSymbolNetworkInfo networkInfo = symbol.getNetworkInfo();
        if (networkInfo == null) {
            return null;
        }

        String author = networkInfo.getAuthor();
        Set<String> players = new HashSet<>();
        for (int index = 0; index < networkInfo.getPlayerCount(); index++) {
            String player = networkInfo.getPlayerByIndex(index);
            if (player != null && !player.isBlank()) {
                players.add(player);
            }
        }

        return new WorldMapPrivacyPolicy.SymbolView(
                true,
                author,
                networkInfo.isVisibleToEveryone(),
                networkInfo.isVisibleToFaction(),
                networkInfo.isVisibleToSafehouse(),
                players,
                authorFaction(author),
                authorSafehouse(author)
        );
    }

    private static WorldMapPrivacyPolicy.Viewer toViewer(IConnection connection, String username) {
        return new WorldMapPrivacyPolicy.Viewer(
                username,
                isPrivileged(connection),
                playerFaction(username),
                playerSafehouse(username)
        );
    }

    private static boolean isExempt(IConnection connection) {
        try {
            if (connection instanceof UdpConnection udpConnection) {
                return ModuleUtils.isExempt(CONFIG_SECTION, udpConnection);
            }

            String username = safeUserName(connection);
            IsoPlayer player = username.isBlank() ? null : GameServer.getPlayerByUserName(username);
            return player != null && ModuleUtils.isExempt(CONFIG_SECTION, player);
        } catch (RuntimeException exception) {
            LOGGER.warn("World map exemption check failed for '{}'; continuing without bypass",
                    safeUserName(connection), exception);
            return false;
        }
    }

    private static boolean isPrivileged(IConnection connection) {
        try {
            Role role = connection.getRole();
            if (role == null) {
                return false;
            }
            if (role.hasCapability(Capability.SeeWorldMap)) {
                return true;
            }

            String name = role.getName();
            return name != null
                    && (ADMIN_ROLE.equalsIgnoreCase(name.trim())
                    || OBSERVER_ROLE.equalsIgnoreCase(name.trim()));
        } catch (RuntimeException exception) {
            LOGGER.warn("World map privilege check failed for '{}'; treating as unprivileged",
                    safeUserName(connection), exception);
            return false;
        }
    }

    private static Object authorFaction(String author) {
        if (author == null || author.isBlank()) {
            return null;
        }
        try {
            return Faction.getPlayerFaction(author);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static Object authorSafehouse(String author) {
        if (author == null || author.isBlank()) {
            return null;
        }
        try {
            return SafeHouse.hasSafehouse(author);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static Object playerFaction(String username) {
        try {
            return Faction.getPlayerFaction(username);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static Object playerSafehouse(String username) {
        try {
            return SafeHouse.hasSafehouse(username);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static int resolveSymbolId(UpdateContext context) {
        WorldMapBaseSymbol symbol = context.symbol();
        if (symbol != null && symbol.getNetworkInfo() != null) {
            return symbol.getNetworkInfo().getID();
        }
        return context.id();
    }

    private static byte[] buildRemovalPacket(int symbolId) {
        ByteBuffer buffer = ByteBuffer.allocate(REMOVAL_PACKET_SIZE);
        ByteBufferWriter writer = new ByteBufferWriter(buffer);
        PacketTypes.PacketType.WorldMap.doPacket(writer);
        writer.putByte(WorldMapServer.PACKET_RemoveSymbol);
        writer.putInt(symbolId);
        return copyPacket(buffer);
    }

    private static byte[] copyPacket(ByteBuffer packet) {
        ByteBuffer copy = packet.duplicate();
        copy.flip();
        byte[] payload = new byte[copy.remaining()];
        copy.get(payload);
        return payload;
    }

    private static void sendPayload(UdpConnection connection, byte[] payload) {
        ByteBufferWriter writer = connection.startPacket();
        writer.put(payload);
        connection.endPacketImmediate();
    }

    private static List<UdpConnection> connections() {
        if (GameServer.udpEngine == null) {
            return List.of();
        }
        return GameServer.udpEngine.connections;
    }

    private static String safeUserName(IConnection connection) {
        if (connection == null) {
            return "";
        }

        try {
            String username = connection.getUserName();
            return username == null ? "" : username;
        } catch (RuntimeException exception) {
            return "";
        }
    }

    private static int safeSymbolId(WorldMapBaseSymbol symbol) {
        if (symbol == null || symbol.getNetworkInfo() == null) {
            return -1;
        }
        return symbol.getNetworkInfo().getID();
    }

    private record SnapshotContext(IConnection recipient) {
    }

    private record SnapshotSymbol(WorldMapBaseSymbol symbol, WorldMapSymbolNetworkInfo networkInfo) {
    }

    private record UpdateContext(
            WorldMapPrivacyPolicy.UpdateAction action,
            WorldMapBaseSymbol symbol,
            int id
    ) {
    }
}
