package com.brov3r.protegon.modules;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zombie.characters.IsoPlayer;
import zombie.core.raknet.UdpConnection;
import zombie.inventory.InventoryItem;
import zombie.inventory.ItemContainer;
import zombie.iso.IsoUtils;
import zombie.network.fields.ContainerID;
import zombie.vehicles.BaseVehicle;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Enforces a server-side distance limit for item containers controlled by the world.
 *
 * <p>The client supplies container identifiers for transactions, stat updates, and loot
 * requests. Vanilla validates the vehicle distance in item transactions but not the
 * distance to world objects, floor piles, or containers installed in vehicles. The
 * policy measures every guarded container from the player's current server position, so
 * a packet cannot move or change items from a container on the other side of the map.
 * Player inventories and bags carried by a player are never checked.</p>
 */
public class InventoryGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(InventoryGuardModule.class);
    private static final String CONFIG_SECTION = "inventoryGuard";
    private static final double DEFAULT_CONTAINER_DISTANCE = 3.0d;
    private static final double DEFAULT_VEHICLE_DISTANCE = 7.0d;
    private static final String TRANSACTION_ENTRY_CLASS =
            "zombie.core.Transaction$TransactionEntry";
    private static final Field SOURCE_ID_FIELD = transactionField("sourceId");
    private static final Field DESTINATION_ID_FIELD = transactionField("destinationId");

    private static volatile InventoryGuardModule active;

    /**
     * Creates the world container distance policy descriptor.
     */
    public InventoryGuardModule() {
        super(CONFIG_SECTION, "Inventory Guard",
                "Distance limit for world and vehicle item containers");
    }

    /**
     * Makes this policy reachable from the container packet mixins.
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
     * Checks whether a container-addressed packet from a named player is too far away.
     *
     * <p>The packet player is only trusted when it is one of the connection's player
     * slots. A missing or foreign player is rejected for world containers, so a forged
     * player identifier cannot bypass the distance check. Player inventories and bags
     * carried by a player remain exempt. The distance is measured from every connection
     * slot, and the access is allowed when at least one slot is within the limit, which
     * supports split-screen.</p>
     *
     * @param containerId   container addressed by the packet
     * @param packetPlayer  player parsed from the packet, possibly {@code null}
     * @param connection    connection that sent the packet
     * @return {@code true} when the packet must be cancelled
     */
    public static boolean shouldCancelContainer(
            ContainerID containerId,
            IsoPlayer packetPlayer,
            UdpConnection connection
    ) {
        InventoryGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        if (containerId == null) {
            LOGGER.warn("Inventory distance check received no container; rejecting the packet");
            return true;
        }

        ContainerID.ContainerType type = containerId.getContainerType();
        if (isPlayerOwnedContainerType(type)) {
            return false;
        }

        List<IsoPlayer> slots = connectionPlayers(connection);
        if (slots.isEmpty()) {
            LOGGER.warn("Inventory distance check has no player slot for {} from '{}'; rejecting the packet",
                    type, connectionName(connection));
            return true;
        }

        if (!containsPlayerIdentity(slots, packetPlayer)) {
            LOGGER.warn("Inventory distance check rejected {} from '{}': packet player does not belong to the connection",
                    type, connectionName(connection));
            return true;
        }

        if (ModuleUtils.isExempt(module.getConfigName(), packetPlayer)) {
            return false;
        }

        return module.checkContainer(containerId, slots, packetPlayer, connection);
    }

    /**
     * Checks a container-addressed packet that does not carry a player field.
     *
     * <p>All player slots of the connection are considered. The access is allowed when
     * at least one slot is within the limit. When the connection has no player slot, a
     * world container is rejected instead of being treated as valid.</p>
     *
     * @param containerId container addressed by the packet
     * @param connection  connection that sent the packet
     * @return {@code true} when the packet must be cancelled
     */
    public static boolean shouldCancelContainer(ContainerID containerId, UdpConnection connection) {
        InventoryGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        if (containerId == null) {
            LOGGER.warn("Inventory distance check received no container; rejecting the packet");
            return true;
        }

        ContainerID.ContainerType type = containerId.getContainerType();
        if (isPlayerOwnedContainerType(type)) {
            return false;
        }

        List<IsoPlayer> slots = connectionPlayers(connection);
        if (slots.isEmpty()) {
            LOGGER.warn("Inventory distance check has no player slot for {} from '{}'; rejecting the packet",
                    type, connectionName(connection));
            return true;
        }

        if (isAnyExempt(module.getConfigName(), slots)) {
            return false;
        }

        return module.checkContainer(containerId, slots, null, connection);
    }

    /**
     * Checks all containers referenced by an item transaction.
     *
     * <p>Both the source and destination identifiers are inspected, so moving an item
     * from or to a distant container is rejected. Every entry is checked, and the
     * punishment is applied once per transaction even when several containers violate
     * the limit. When the packet player is missing or foreign, a transaction that
     * addresses any world container is rejected; a transaction limited to player
     * inventories remains allowed because those containers are outside this policy.</p>
     *
     * @param entries    transaction entries parsed from the packet
     * @param packetPlayer player parsed from the transaction, possibly {@code null}
     * @param connection connection that sent the transaction
     * @return {@code true} when the transaction must be cancelled
     */
    public static boolean shouldCancelTransaction(
            List<?> entries,
            IsoPlayer packetPlayer,
            UdpConnection connection
    ) {
        InventoryGuardModule module = active;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        if (entries == null || entries.isEmpty()) {
            return false;
        }

        if (!hasTransactionContainerAccess(SOURCE_ID_FIELD, DESTINATION_ID_FIELD)) {
            LOGGER.warn("Transaction container fields are unavailable; rejecting the transaction");
            return true;
        }

        List<IsoPlayer> slots = connectionPlayers(connection);
        if (slots.isEmpty() || !containsPlayerIdentity(slots, packetPlayer)) {
            boolean worldContainer = module.containsWorldContainer(entries);
            if (worldContainer) {
                LOGGER.warn("Transaction distance check rejected a transaction from '{}': player does not belong to the connection",
                        connectionName(connection));
            }
            return worldContainer;
        }

        if (ModuleUtils.isExempt(module.getConfigName(), packetPlayer)) {
            return false;
        }

        return module.checkTransaction(entries, slots, packetPlayer, connection);
    }

    /**
     * Resolves one online player owned by the connection.
     *
     * <p>Some packets do not carry a player field. This helper returns the first
     * non-null split-screen slot and is kept for callers that need a single player
     * identity; distance checks must use {@link #shouldCancelContainer(ContainerID,
     * UdpConnection)} so every slot is considered.</p>
     *
     * @param connection connection whose slots are inspected
     * @return a player slot, or {@code null} when none is available
     */
    public static IsoPlayer resolvePlayer(UdpConnection connection) {
        if (connection == null) {
            return null;
        }

        for (IsoPlayer candidate : connection.players) {
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Checks whether a container is owned by a player rather than by the world.
     *
     * @param type container type parsed from the packet
     * @return {@code true} for player inventories and bags carried by a player
     */
    static boolean isPlayerOwnedContainerType(ContainerID.ContainerType type) {
        return type == ContainerID.ContainerType.PlayerInventory
                || type == ContainerID.ContainerType.InventoryContainer;
    }

    /**
     * Checks whether a container type is outside the distance scope of this policy.
     *
     * @param type container type parsed from the packet
     * @return {@code true} for undefined and player-owned containers
     */
    static boolean isIgnoredContainerType(ContainerID.ContainerType type) {
        return type == null
                || type == ContainerID.ContainerType.Undefined
                || isPlayerOwnedContainerType(type);
    }

    /**
     * Reports whether a packet player is one of the connection's player slots.
     *
     * @param slots        non-null player slots owned by the connection
     * @param packetPlayer player parsed from the packet, possibly {@code null}
     * @return {@code true} only when the packet player is the same instance as a slot
     */
    static boolean containsPlayerIdentity(List<?> slots, Object packetPlayer) {
        if (slots == null || packetPlayer == null) {
            return false;
        }

        for (Object slot : slots) {
            if (slot == packetPlayer) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether both reflective transaction entry fields resolved.
     *
     * <p>Callers must fail closed when this method returns {@code false}; the policy
     * cannot inspect the source and destination containers without the fields.</p>
     *
     * @param sourceField      field holding the source container identifier
     * @param destinationField field holding the destination container identifier
     * @return {@code true} when both fields are available
     */
    static boolean hasTransactionContainerAccess(Field sourceField, Field destinationField) {
        return sourceField != null && destinationField != null;
    }

    /**
     * Returns the configured distance limit for a container type.
     *
     * @param type              container type parsed from the packet
     * @param containerDistance limit for ordinary world containers
     * @param vehicleDistance   limit for vehicle and in-vehicle containers
     * @return distance limit in tiles
     */
    static double distanceLimit(
            ContainerID.ContainerType type,
            double containerDistance,
            double vehicleDistance
    ) {
        return type == ContainerID.ContainerType.Vehicle
                || type == ContainerID.ContainerType.ObjectInVehicle
                ? vehicleDistance
                : containerDistance;
    }

    /**
     * Checks whether a container position exceeds the configured limit.
     *
     * <p>The check is fail-open for ignored types, non-finite coordinates, and invalid
     * limits. This keeps malformed or unresolved packets with the vanilla validator.</p>
     *
     * @param type              container type parsed from the packet
     * @param containerX        container square X
     * @param containerY        container square Y
     * @param containerZ        container square Z
     * @param playerX           player server X
     * @param playerY           player server Y
     * @param playerZ           player server Z
     * @param containerDistance limit for ordinary world containers
     * @param vehicleDistance   limit for vehicle and in-vehicle containers
     * @return {@code true} when the container is beyond its limit
     */
    static boolean isBeyondDistance(
            ContainerID.ContainerType type,
            float containerX,
            float containerY,
            float containerZ,
            float playerX,
            float playerY,
            float playerZ,
            double containerDistance,
            double vehicleDistance
    ) {
        if (isIgnoredContainerType(type)) {
            return false;
        }

        double limit = distanceLimit(type, containerDistance, vehicleDistance);
        if (!Double.isFinite(limit) || limit < 0.0d) {
            return false;
        }

        if (!Float.isFinite(containerX) || !Float.isFinite(containerY) || !Float.isFinite(containerZ)
                || !Float.isFinite(playerX) || !Float.isFinite(playerY) || !Float.isFinite(playerZ)) {
            return false;
        }

        return IsoUtils.DistanceTo(playerX, playerY, playerZ, containerX, containerY, containerZ) > limit;
    }

    /**
     * Checks whether any square of a floor container exceeds the configured limit.
     *
     * <p>A floor container may aggregate items from several squares carried in the
     * packet. Every advertised square is checked so a nearby primary coordinate cannot
     * hide a distant floor pile.</p>
     *
     * @param type              container type parsed from the packet
     * @param containerX        container square X
     * @param containerY        container square Y
     * @param containerZ        container square Z
     * @param floorXY           additional floor squares as x/y pairs, or {@code null}
     * @param playerX           player server X
     * @param playerY           player server Y
     * @param playerZ           player server Z
     * @param containerDistance limit for ordinary world containers
     * @param vehicleDistance   limit for vehicle and in-vehicle containers
     * @return {@code true} when any container square is beyond its limit
     */
    static boolean isBeyondDistance(
            ContainerID.ContainerType type,
            float containerX,
            float containerY,
            float containerZ,
            int[] floorXY,
            float playerX,
            float playerY,
            float playerZ,
            double containerDistance,
            double vehicleDistance
    ) {
        if (isBeyondDistance(
                type,
                containerX,
                containerY,
                containerZ,
                playerX,
                playerY,
                playerZ,
                containerDistance,
                vehicleDistance)) {
            return true;
        }

        if (type != ContainerID.ContainerType.Floor || floorXY == null) {
            return false;
        }

        for (int index = 0; index + 1 < floorXY.length; index += 2) {
            if (isBeyondDistance(
                    type,
                    floorXY[index],
                    floorXY[index + 1],
                    containerZ,
                    playerX,
                    playerY,
                    playerZ,
                    containerDistance,
                    vehicleDistance)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether a container is beyond the limit for every supplied player position.
     *
     * <p>At least one nearby position allows the access, which covers split-screen
     * connections. An empty or unusable position list rejects a world container because
     * there is no player the distance could be validated against.</p>
     *
     * @param type              container type parsed from the packet
     * @param containerX        container square X
     * @param containerY        container square Y
     * @param containerZ        container square Z
     * @param floorXY           additional floor squares as x/y pairs, or {@code null}
     * @param positions         player positions as x/y/z triplets
     * @param containerDistance limit for ordinary world containers
     * @param vehicleDistance   limit for vehicle and in-vehicle containers
     * @return {@code true} when the container is beyond the limit from every position
     */
    static boolean isBeyondAllPositions(
            ContainerID.ContainerType type,
            float containerX,
            float containerY,
            float containerZ,
            int[] floorXY,
            float[][] positions,
            double containerDistance,
            double vehicleDistance
    ) {
        if (isIgnoredContainerType(type)) {
            return false;
        }

        if (positions == null || positions.length == 0) {
            return true;
        }

        for (float[] position : positions) {
            if (position == null || position.length < 3) {
                continue;
            }

            if (!isBeyondDistance(
                    type,
                    containerX,
                    containerY,
                    containerZ,
                    floorXY,
                    position[0],
                    position[1],
                    position[2],
                    containerDistance,
                    vehicleDistance)) {
                return false;
            }
        }

        return true;
    }

    private boolean checkTransaction(
            List<?> entries,
            List<IsoPlayer> slots,
            IsoPlayer actor,
            UdpConnection connection
    ) {
        double containerDistance = maxContainerDistance();
        double vehicleDistance = maxVehicleDistance();

        ContainerID violating = null;
        for (Object entry : entries) {
            ContainerID source;
            ContainerID destination;
            try {
                source = readContainerId(entry, SOURCE_ID_FIELD);
                destination = readContainerId(entry, DESTINATION_ID_FIELD);
            } catch (RuntimeException exception) {
                LOGGER.warn("Cannot read a transaction container; rejecting the transaction", exception);
                return true;
            }

            if (isBeyondAllSlots(source, slots, containerDistance, vehicleDistance)) {
                violating = source;
                break;
            }

            if (isBeyondAllSlots(destination, slots, containerDistance, vehicleDistance)) {
                violating = destination;
                break;
            }
        }

        return violating != null && punish(violating, actor, connection, containerDistance, vehicleDistance);
    }

    private boolean containsWorldContainer(List<?> entries) {
        for (Object entry : entries) {
            ContainerID source;
            ContainerID destination;
            try {
                source = readContainerId(entry, SOURCE_ID_FIELD);
                destination = readContainerId(entry, DESTINATION_ID_FIELD);
            } catch (RuntimeException exception) {
                LOGGER.warn("Cannot read a transaction container; rejecting the transaction", exception);
                return true;
            }

            if (isWorldContainer(source) || isWorldContainer(destination)) {
                return true;
            }
        }

        return false;
    }

    private boolean checkContainer(
            ContainerID containerId,
            List<IsoPlayer> slots,
            IsoPlayer actor,
            UdpConnection connection
    ) {
        double containerDistance = maxContainerDistance();
        double vehicleDistance = maxVehicleDistance();
        if (!isBeyondAllSlots(containerId, slots, containerDistance, vehicleDistance)) {
            return false;
        }

        return punish(containerId, actor, connection, containerDistance, vehicleDistance);
    }

    private static boolean isWorldContainer(ContainerID containerId) {
        return containerId != null && !isIgnoredContainerType(containerId.getContainerType());
    }

    private static boolean isBeyondAllSlots(
            ContainerID containerId,
            List<IsoPlayer> slots,
            double containerDistance,
            double vehicleDistance
    ) {
        if (containerId == null) {
            LOGGER.warn("Transaction container is missing; rejecting the transaction");
            return true;
        }

        ContainerID.ContainerType type = containerId.getContainerType();
        if (isIgnoredContainerType(type)) {
            return false;
        }

        float containerX = containerId.x;
        float containerY = containerId.y;
        float containerZ = containerId.z;
        int[] floorXY = containerId.floorXY;
        if (type == ContainerID.ContainerType.Vehicle
                || type == ContainerID.ContainerType.ObjectInVehicle) {
            BaseVehicle vehicle = resolveVehicle(containerId);
            if (vehicle != null) {
                containerX = vehicle.getX();
                containerY = vehicle.getY();
                containerZ = vehicle.getZ();
                floorXY = null;
            }
        }

        float[][] positions = new float[slots.size()][];
        for (int index = 0; index < slots.size(); index++) {
            IsoPlayer player = slots.get(index);
            positions[index] = new float[]{player.getX(), player.getY(), player.getZ()};
        }

        return isBeyondAllPositions(
                type,
                containerX,
                containerY,
                containerZ,
                floorXY,
                positions,
                containerDistance,
                vehicleDistance
        );
    }

    private static List<IsoPlayer> connectionPlayers(UdpConnection connection) {
        if (connection == null || connection.players == null) {
            return List.of();
        }

        List<IsoPlayer> players = new ArrayList<>(connection.players.length);
        for (IsoPlayer player : connection.players) {
            if (player != null) {
                players.add(player);
            }
        }
        return players;
    }

    private static boolean isAnyExempt(String configName, List<IsoPlayer> slots) {
        for (IsoPlayer player : slots) {
            if (ModuleUtils.isExempt(configName, player)) {
                return true;
            }
        }
        return false;
    }

    private static String connectionName(UdpConnection connection) {
        return connection == null ? "unknown" : connection.getUserName();
    }

    private static BaseVehicle resolveVehicle(ContainerID containerId) {
        if (containerId.getContainerType() == ContainerID.ContainerType.Vehicle) {
            return containerId.getVehicle();
        }

        ItemContainer container = containerId.getContainer();
        if (container == null) {
            return null;
        }

        InventoryItem containingItem = container.getContainingItem();
        if (containingItem == null) {
            return null;
        }

        ItemContainer outermost = containingItem.getOutermostContainer();
        if (outermost == null || !(outermost.getParent() instanceof BaseVehicle vehicle)) {
            return null;
        }

        return vehicle;
    }

    private boolean punish(
            ContainerID containerId,
            IsoPlayer actor,
            UdpConnection connection,
            double containerDistance,
            double vehicleDistance
    ) {
        double limit = distanceLimit(containerId.getContainerType(), containerDistance, vehicleDistance);
        LOGGER.debug("Player '{}' accessed {} at ({}, {}, {}) beyond {} tile(s)",
                actor == null ? connectionName(connection) : actor.getUsername(),
                containerId.getContainerType(), containerId.x, containerId.y,
                containerId.z, limit);

        int punishment = actor == null
                ? ModuleUtils.punishPlayer(getConfigName(), connection)
                : ModuleUtils.punishPlayer(getConfigName(), connection, actor);
        return punishment >= PunishType.KICK.ordinal();
    }

    private static ContainerID readContainerId(Object entry, Field field) {
        if (entry == null) {
            throw new IllegalStateException("Transaction entry is missing");
        }

        if (field == null) {
            throw new IllegalStateException("Transaction entry container field is unavailable");
        }

        Object value;
        try {
            value = field.get(entry);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new IllegalStateException("Cannot read a transaction container", exception);
        }

        if (value instanceof ContainerID containerId) {
            return containerId;
        }
        throw new IllegalStateException("Transaction entry field does not contain a container");
    }

    private static Field transactionField(String name) {
        try {
            Field field = Class.forName(TRANSACTION_ENTRY_CLASS).getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            LOGGER.warn("Cannot resolve transaction entry field '{}'; transaction distance checks will fail closed",
                    name, exception);
            return null;
        }
    }

    private double maxContainerDistance() {
        return Main.getConfig().node(CONFIG_SECTION, "maxContainerDistance")
                .getDouble(DEFAULT_CONTAINER_DISTANCE);
    }

    private double maxVehicleDistance() {
        return Main.getConfig().node(CONFIG_SECTION, "maxVehicleDistance")
                .getDouble(DEFAULT_VEHICLE_DISTANCE);
    }
}
