package com.brov3r.protegon.modules;

import com.avrix.api.events.DefaultEvents;
import com.avrix.api.events.SubscribeEvent;
import com.brov3r.protegon.Main;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.Capability;
import zombie.characters.IsoPlayer;
import zombie.characters.Role;
import zombie.core.raknet.UdpConnection;
import zombie.iso.areas.SafeHouse;
import zombie.network.GameServer;
import zombie.network.IConnection;
import zombie.network.PacketTypes;
import zombie.network.packets.INetworkPacket;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Hides foreign safehouse coordinates, owners, and members from server clients.
 *
 * <p>The initial safehouse snapshot is written by {@code MetaDataPacket} during login.
 * The module installs a recipient context around that send and filters
 * {@code SafeHouse.getSafehouseList()} while the snapshot is being written, so foreign
 * safehouses are never serialized at all. Runtime {@code SafehouseSync} broadcasts are
 * replaced with per-connection sends, and periodic resync keeps the client's known set in
 * line with ownership, membership, radius, and role changes.</p>
 *
 * <p>Owned and member safehouses stay visible when configured. Other safehouses are
 * visible inside the configured radius or to privileged roles. The module only filters
 * outgoing data; it never punishes a player.</p>
 */
public class SafehousePrivacyModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(SafehousePrivacyModule.class);
    private static final String CONFIG_SECTION = "safehousePrivacy";
    private static final String ADMIN_ROLE = "admin";
    private static final String OBSERVER_ROLE = "observer";
    private static final int RESYNC_INTERVAL_TICKS = 20;
    private static final double DEFAULT_MAX_DISTANCE = 64.0d;
    private static final ThreadLocal<IConnection> METADATA_RECIPIENT = new ThreadLocal<>();

    private static volatile SafehousePrivacyModule active;
    private SafehousePrivacyPolicy policy;
    private int resyncTicker;

    /**
     * Creates the safehouse privacy policy descriptor.
     */
    public SafehousePrivacyModule() {
        super(CONFIG_SECTION, "Safehouse Privacy",
                "Hides foreign safehouse coordinates, owners, and members");
    }

    /**
     * Builds the policy from the current configuration and makes it reachable from mixins.
     */
    @Override
    public void onEnable() {
        policy = new SafehousePrivacyPolicy(
                Main.getConfig().node(CONFIG_SECTION, "maxDistance").getDouble(DEFAULT_MAX_DISTANCE),
                Main.getConfig().node(CONFIG_SECTION, "allowPrivileged").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "includeOwned").getBoolean(true),
                Main.getConfig().node(CONFIG_SECTION, "includeMember").getBoolean(true)
        );
        resyncTicker = 0;
        active = this;
    }

    /**
     * Makes the policy unreachable and clears leftover metadata context.
     */
    @Override
    public void onDisable() {
        if (active == this) {
            active = null;
        }
        policy = null;
        METADATA_RECIPIENT.remove();
    }

    /**
     * Resyncs known safehouses for every connected client at a bounded interval.
     */
    @SubscribeEvent(DefaultEvents.ON_TICK)
    public void onTick() {
        if (!isEnabled() || policy == null) {
            return;
        }

        if (++resyncTicker < RESYNC_INTERVAL_TICKS) {
            return;
        }
        resyncTicker = 0;

        resync();
    }

    /**
     * Forgets per-connection safehouse knowledge when a player disconnects.
     *
     * @param player     disconnecting player
     * @param connection disconnecting connection
     */
    @SubscribeEvent(custom = "OnPlayerDisconnect")
    public void onPlayerDisconnect(IsoPlayer player, IConnection connection) {
        SafehousePrivacyPolicy current = policy;
        if (current != null && connection != null) {
            current.forgetConnection(connection);
        }
    }

    /**
     * Marks the beginning of the initial metadata write for one recipient.
     *
     * <p>While this context is active, {@code SafeHouse.getSafehouseList()} returns only
     * the safehouses that the recipient may see. The context is thread-local and must be
     * cleared by {@link #endMetadata()} in a {@code finally} block.</p>
     *
     * @param connection recipient of the metadata packet
     */
    public static void beginMetadata(IConnection connection) {
        if (active != null && connection != null) {
            METADATA_RECIPIENT.set(connection);
        }
    }

    /**
     * Clears the metadata recipient context.
     *
     * <p>Safe to call when no context was set. The context is always removed so a failed
     * metadata write cannot affect later {@code getSafehouseList()} calls.</p>
     */
    public static void endMetadata() {
        METADATA_RECIPIENT.remove();
    }

    /**
     * Filters the safehouse list used by the initial login snapshot.
     *
     * <p>Without a metadata recipient the original list is returned unchanged. During a
     * metadata write the original list is never returned, even when recipient data is
     * missing or an unexpected error occurs, because returning it would leak foreign
     * safehouses. The allowed list is recorded as known so the periodic resync does not
     * send the same snapshot twice.</p>
     *
     * @param original vanilla safehouse list
     * @return filtered copy during metadata writes, or the original list otherwise
     */
    public static ArrayList<SafeHouse> filterSnapshot(ArrayList<SafeHouse> original) {
        if (original == null) {
            return new ArrayList<>();
        }

        SafehousePrivacyModule module = active;
        if (module == null || !module.isEnabled()) {
            return original;
        }

        IConnection recipient = METADATA_RECIPIENT.get();
        if (recipient == null) {
            return original;
        }

        SafehousePrivacyPolicy current = module.policy;
        if (current == null) {
            return new ArrayList<>();
        }

        try {
            ViewerContext context = buildViewerContext(recipient);
            ArrayList<SafeHouse> filtered = new ArrayList<>();
            for (SafeHouse safehouse : original) {
                if (safehouse != null && canSee(current, context, toView(safehouse))) {
                    filtered.add(safehouse);
                }
            }

            for (SafeHouse safehouse : filtered) {
                current.markKnown(recipient, safehouse.getOnlineID());
            }
            return filtered;
        } catch (RuntimeException exception) {
            LOGGER.warn("Safehouse snapshot filter failed for '{}'; suppressing the snapshot",
                    safeUserName(recipient), exception);
            return new ArrayList<>();
        }
    }

    /**
     * Replaces a {@code SafehouseSync} or {@code SafehouseRelease} broadcast with
     * per-connection delivery.
     *
     * @param packetType broadcast packet type
     * @param values     vanilla packet arguments
     * @return {@code true} when the module handled the broadcast and the vanilla call must
     *         be skipped
     */
    public static boolean dispatchBroadcast(PacketTypes.PacketType packetType, Object[] values) {
        if (packetType != PacketTypes.PacketType.SafehouseSync
                && packetType != PacketTypes.PacketType.SafehouseRelease) {
            return false;
        }

        SafehousePrivacyModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }
        if (module.policy == null) {
            return true;
        }

        if (values == null || values.length == 0 || !(values[0] instanceof SafeHouse safehouse)) {
            return false;
        }

        try {
            if (packetType == PacketTypes.PacketType.SafehouseSync) {
                module.broadcastSync(safehouse);
            } else {
                module.broadcastRelease(safehouse);
            }
        } catch (RuntimeException exception) {
            LOGGER.warn("Safehouse broadcast filter failed for safehouse {}; suppressing the broadcast",
                    safehouse.getOnlineID(), exception);
        }
        return true;
    }

    /**
     * Replaces a release broadcast with per-connection delivery to clients that actually
     * received the safehouse.
     *
     * @param packet    release packet instance
     * @param packetType broadcast packet type
     * @param safehouse released safehouse
     * @return {@code true} when the module handled the broadcast and the vanilla call must
     *         be skipped
     */
    public static boolean dispatchReleasePacket(
            INetworkPacket packet,
            PacketTypes.PacketType packetType,
            SafeHouse safehouse
    ) {
        if (packetType != PacketTypes.PacketType.SafehouseRelease
                || packet == null
                || safehouse == null) {
            return false;
        }

        SafehousePrivacyModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }
        if (module.policy == null) {
            return true;
        }

        try {
            module.sendReleasePacket(packet, safehouse);
        } catch (RuntimeException exception) {
            LOGGER.warn("Safehouse release packet filter failed for safehouse {}; suppressing the broadcast",
                    safehouse.getOnlineID(), exception);
        }
        return true;
    }

    /**
     * Replaces an invitation-acceptance broadcast with per-connection delivery to clients
     * that may see the safehouse.
     *
     * @param packet    acceptance packet instance
     * @param packetType broadcast packet type
     * @param safehouse safehouse named by the packet
     * @return {@code true} when the module handled the broadcast and the vanilla call must
     *         be skipped
     */
    public static boolean dispatchAcceptPacket(
            INetworkPacket packet,
            PacketTypes.PacketType packetType,
            SafeHouse safehouse
    ) {
        if (packetType != PacketTypes.PacketType.SafehouseAccept
                || packet == null
                || safehouse == null) {
            return false;
        }

        SafehousePrivacyModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }
        if (module.policy == null) {
            return true;
        }

        try {
            module.sendAcceptPacket(packet, safehouse);
        } catch (RuntimeException exception) {
            LOGGER.warn("Safehouse accept packet filter failed for safehouse {}; suppressing the broadcast",
                    safehouse.getOnlineID(), exception);
        }
        return true;
    }

    private void resync() {
        if (GameServer.udpEngine == null) {
            return;
        }

        SafehousePrivacyPolicy current = policy;
        if (current == null) {
            return;
        }

        List<SafehouseEntry> entries = snapshotEntries();
        for (UdpConnection connection : GameServer.udpEngine.connections) {
            if (connection == null) {
                continue;
            }

            try {
                if (!connection.isFullyConnected()) {
                    current.forgetConnection(connection);
                    continue;
                }

                ViewerContext context = buildViewerContext(connection);
                Set<Integer> allowed = new HashSet<>();
                for (SafehouseEntry entry : entries) {
                    if (canSee(current, context, entry.view())) {
                        allowed.add(entry.id());
                    }
                }

                SafehousePrivacyPolicy.KnownUpdate update = current.computeUpdate(connection, allowed);
                if (update.isEmpty()) {
                    continue;
                }

                for (Integer safehouseId : update.added()) {
                    SafeHouse safehouse = SafeHouse.getSafeHouse(safehouseId);
                    if (safehouse == null) {
                        continue;
                    }
                    INetworkPacket.send(connection, PacketTypes.PacketType.SafehouseSync, safehouse);
                    current.markKnown(connection, safehouseId);
                }

                for (Integer safehouseId : update.removed()) {
                    SafeHouse safehouse = SafeHouse.getSafeHouse(safehouseId);
                    if (safehouse != null) {
                        INetworkPacket.send(connection, PacketTypes.PacketType.SafehouseRelease, safehouse);
                    }
                    current.forgetKnown(connection, safehouseId);
                }
            } catch (RuntimeException exception) {
                LOGGER.warn("Safehouse resync failed for '{}'", safeUserName(connection), exception);
            }
        }
    }

    private void broadcastSync(SafeHouse safehouse) {
        SafehousePrivacyPolicy current = policy;
        if (current == null) {
            return;
        }

        SafehousePrivacyPolicy.SafehouseView view = toView(safehouse);
        int safehouseId = safehouse.getOnlineID();
        for (UdpConnection connection : connections()) {
            if (connection == null || !connection.isFullyConnected()) {
                continue;
            }

            try {
                if (!canSee(current, buildViewerContext(connection), view)) {
                    continue;
                }
                INetworkPacket.send(connection, PacketTypes.PacketType.SafehouseSync, safehouse);
                current.markKnown(connection, safehouseId);
            } catch (RuntimeException exception) {
                LOGGER.warn("Safehouse sync failed for '{}'", safeUserName(connection), exception);
            }
        }
    }

    private void broadcastRelease(SafeHouse safehouse) {
        SafehousePrivacyPolicy current = policy;
        if (current == null) {
            return;
        }

        int safehouseId = safehouse.getOnlineID();
        for (UdpConnection connection : connections()) {
            if (connection == null || !connection.isFullyConnected()
                    || !current.isKnown(connection, safehouseId)) {
                continue;
            }

            try {
                INetworkPacket.send(connection, PacketTypes.PacketType.SafehouseRelease, safehouse);
                current.forgetKnown(connection, safehouseId);
            } catch (RuntimeException exception) {
                LOGGER.warn("Safehouse release failed for '{}'", safeUserName(connection), exception);
            }
        }
    }

    private void sendReleasePacket(INetworkPacket packet, SafeHouse safehouse) {
        SafehousePrivacyPolicy current = policy;
        if (current == null) {
            return;
        }

        int safehouseId = safehouse.getOnlineID();
        for (UdpConnection connection : connections()) {
            if (connection == null || !connection.isFullyConnected()
                    || !current.isKnown(connection, safehouseId)) {
                continue;
            }

            try {
                packet.sendToClient(PacketTypes.PacketType.SafehouseRelease, connection);
                current.forgetKnown(connection, safehouseId);
            } catch (RuntimeException exception) {
                LOGGER.warn("Safehouse release packet failed for '{}'", safeUserName(connection), exception);
            }
        }
    }

    private void sendAcceptPacket(INetworkPacket packet, SafeHouse safehouse) {
        SafehousePrivacyPolicy current = policy;
        if (current == null) {
            return;
        }

        SafehousePrivacyPolicy.SafehouseView view = toView(safehouse);
        for (UdpConnection connection : connections()) {
            if (connection == null || !connection.isFullyConnected()) {
                continue;
            }

            try {
                if (canSee(current, buildViewerContext(connection), view)) {
                    packet.sendToClient(PacketTypes.PacketType.SafehouseAccept, connection);
                }
            } catch (RuntimeException exception) {
                LOGGER.warn("Safehouse accept packet failed for '{}'", safeUserName(connection), exception);
            }
        }
    }

    private static List<SafehouseEntry> snapshotEntries() {
        List<SafehouseEntry> entries = new ArrayList<>();
        for (SafeHouse safehouse : SafeHouse.getSafehouseList()) {
            if (safehouse != null) {
                entries.add(new SafehouseEntry(safehouse.getOnlineID(), toView(safehouse)));
            }
        }
        return entries;
    }

    private static SafehousePrivacyPolicy.SafehouseView toView(SafeHouse safehouse) {
        return new SafehousePrivacyPolicy.SafehouseView(
                safehouse.getOwner(),
                new HashSet<>(safehouse.getPlayers()),
                new SafehousePrivacyPolicy.SafehouseBounds(
                        safehouse.getX(),
                        safehouse.getY(),
                        safehouse.getX2(),
                        safehouse.getY2(),
                        null,
                        null
                )
        );
    }

    private static ViewerContext buildViewerContext(IConnection connection) {
        if (connection == null) {
            return new ViewerContext(
                    new SafehousePrivacyPolicy.Viewer("", Double.NaN, Double.NaN, Double.NaN, false),
                    false
            );
        }

        String username = safeUserName(connection);
        IsoPlayer player = findPlayer(connection, username);

        boolean exempt = false;
        try {
            if (connection instanceof UdpConnection udpConnection) {
                exempt = ModuleUtils.isExempt(CONFIG_SECTION, udpConnection);
            } else if (player != null) {
                exempt = ModuleUtils.isExempt(CONFIG_SECTION, player);
            }
        } catch (RuntimeException exception) {
            LOGGER.warn("Safehouse exemption check failed for '{}'; continuing without bypass",
                    safeUserName(connection), exception);
        }
        if (exempt) {
            return new ViewerContext(null, true);
        }

        if ((username == null || username.isBlank()) && player != null) {
            username = player.getUsername();
        }

        boolean privileged = isPrivileged(connection);
        if (username == null || username.isBlank()) {
            return new ViewerContext(
                    new SafehousePrivacyPolicy.Viewer("", Double.NaN, Double.NaN, Double.NaN, privileged),
                    false
            );
        }

        double x = Double.NaN;
        double y = Double.NaN;
        double z = Double.NaN;
        if (player != null) {
            x = player.getX();
            y = player.getY();
            z = player.getZ();
        }

        return new ViewerContext(
                new SafehousePrivacyPolicy.Viewer(username, x, y, z, privileged),
                false
        );
    }

    private static IsoPlayer findPlayer(IConnection connection, String username) {
        if (username != null && !username.isBlank()) {
            IsoPlayer player = GameServer.getPlayerByUserName(username);
            if (player != null) {
                return player;
            }
        }

        if (connection instanceof UdpConnection udpConnection && udpConnection.players != null) {
            for (IsoPlayer player : udpConnection.players) {
                if (player != null) {
                    return player;
                }
            }
        }
        return null;
    }

    private static boolean canSee(
            SafehousePrivacyPolicy policy,
            ViewerContext context,
            SafehousePrivacyPolicy.SafehouseView view
    ) {
        if (context == null) {
            return false;
        }
        if (context.fullAccess()) {
            return true;
        }
        return policy != null && policy.isVisible(view, context.viewer());
    }

    private static boolean isPrivileged(IConnection connection) {
        Role role = connection.getRole();
        if (role == null) {
            return false;
        }
        if (role.hasCapability(Capability.CanSetupSafehouses)) {
            return true;
        }

        String name = role.getName();
        return name != null
                && (ADMIN_ROLE.equalsIgnoreCase(name.trim())
                || OBSERVER_ROLE.equalsIgnoreCase(name.trim()));
    }

    private static String safeUserName(IConnection connection) {
        if (connection == null) {
            return "unknown";
        }

        try {
            String username = connection.getUserName();
            return username == null || username.isBlank() ? "unknown" : username;
        } catch (RuntimeException exception) {
            return "unknown";
        }
    }

    private static List<UdpConnection> connections() {
        if (GameServer.udpEngine == null) {
            return List.of();
        }
        return GameServer.udpEngine.connections;
    }

    private record SafehouseEntry(int id, SafehousePrivacyPolicy.SafehouseView view) {
    }

    private record ViewerContext(SafehousePrivacyPolicy.Viewer viewer, boolean fullAccess) {
    }
}
