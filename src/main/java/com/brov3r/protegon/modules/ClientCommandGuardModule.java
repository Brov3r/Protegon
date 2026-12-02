package com.brov3r.protegon.modules;

import com.brov3r.protegon.Main;
import com.brov3r.protegon.enums.PunishType;
import com.brov3r.protegon.utils.ModuleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import se.krka.kahlua.vm.KahluaTable;
import zombie.characters.Capability;
import zombie.characters.IsoPlayer;
import zombie.characters.Role;
import zombie.core.raknet.UdpConnection;
import zombie.network.GameServer;
import zombie.network.ServerOptions;
import zombie.vehicles.BaseVehicle;
import zombie.vehicles.VehicleManager;

import java.util.Optional;

/**
 * Validates client-command arguments against the vanilla client contract.
 *
 * <p>Project Zomboid decodes {@code OnClientCommand} packets before the Lua handlers run.
 * Several handlers trust client-supplied target ids, vehicle ids, distances, and value
 * ranges. This policy rejects the confirmed abuses while leaving unknown commands and
 * missing or malformed fields to vanilla. A kick or ban configuration blocks the Lua
 * dispatch; logging-only configurations keep it intact.</p>
 */
public class ClientCommandGuardModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(ClientCommandGuardModule.class);
    private static final String CONFIG_SECTION = "clientCommandGuard";
    private static final double DEFAULT_MAX_VEHICLE_HIT_DISTANCE = 45.0d;
    private static final double DEFAULT_MAX_HEADLIGHT_DISTANCE = 5.0d;
    private static final double DEFAULT_MAX_TRAILER_ATTACH_DISTANCE = 12.0d;
    private static final double DEFAULT_MAX_TRAILER_DETACH_DISTANCE = 6.0d;
    private static final double DEFAULT_MAX_KEY_DOOR_DISTANCE = 6.0d;
    private static final double DEFAULT_MAX_STOVE_DISTANCE = 4.0d;
    private static final int DEFAULT_MAX_REMOTE_RANGE = 20;
    private static final int DEFAULT_MAX_REMOTE_ID = 99999;
    private static final int DEFAULT_MAX_VEHICLE_DAMAGE = 1000;
    private static final String ADMIN_ROLE = "admin";

    private static volatile ClientCommandGuardModule active;

    /**
     * Creates the client-command policy descriptor.
     */
    public ClientCommandGuardModule() {
        super(CONFIG_SECTION, "Client Command Guard",
                "Blocking forged client-command targets, distances, and values");
    }

    /**
     * Makes this policy reachable from the client-command mixin.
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
     * Checks whether a decoded client command must be prevented from reaching Lua.
     *
     * <p>Missing players, connections, arguments, and fields fail open. A command is
     * cancelled when the configured punishment is a kick or ban, even if the moderation
     * call itself could not be completed.</p>
     *
     * @param module     decoded command module
     * @param command    decoded command name
     * @param player     decoded sending player
     * @param connection connection that owns the sending player
     * @param args       decoded command arguments, or {@code null}
     * @return {@code true} when the Lua dispatch must be skipped
     */
    public static boolean shouldCancel(
            String module,
            String command,
            IsoPlayer player,
            UdpConnection connection,
            KahluaTable args
    ) {
        ClientCommandGuardModule guard = active;
        if (guard == null || !guard.isEnabled() || player == null || connection == null) {
            return false;
        }

        return guard.shouldCancelForPlayer(module, command, player, connection, args);
    }

    private boolean shouldCancelForPlayer(
            String module,
            String command,
            IsoPlayer player,
            UdpConnection connection,
            KahluaTable args
    ) {
        if (ModuleUtils.isExempt(getConfigName(), player)) {
            return false;
        }

        Optional<ClientCommandGuardValidator.Violation> violation =
                findViolation(module, command, player, connection, args);
        if (violation.isEmpty()) {
            return false;
        }

        LOGGER.debug("Client command '{}.{}' from '{}' rejected: {}",
                module, command, player.getUsername(), violation.get());
        int configuredPunishment = configuredPunishType();
        int appliedPunishment = ModuleUtils.punishPlayer(getConfigName(), connection, player);
        return ClientCommandGuardValidator.shouldCancelForPunishment(configuredPunishment)
                || ClientCommandGuardValidator.shouldCancelForPunishment(appliedPunishment);
    }

    private Optional<ClientCommandGuardValidator.Violation> findViolation(
            String module,
            String command,
            IsoPlayer player,
            UdpConnection connection,
            KahluaTable args
    ) {
        return switch (module) {
            case "player" -> checkPlayerCommand(command, player, connection, args);
            case "vehicle" -> checkVehicleCommand(command, player, connection, args);
            case "object" -> checkObjectCommand(command, player, args);
            case "stove" -> checkStoveCommand(command, player, args);
            case "fireplace", "bbq" -> checkFuelCommand(command, connection);
            case "camping" -> checkCampingCommand(command);
            default -> Optional.empty();
        };
    }

    private Optional<ClientCommandGuardValidator.Violation> checkPlayerCommand(
            String command,
            IsoPlayer player,
            UdpConnection connection,
            KahluaTable args
    ) {
        return switch (command) {
            case "setWeight" -> checkWeight(player, connection, args);
            case "onVehicleSleep" -> {
                Double id = numberArg(args, "id");
                if (id == null || booleanArg(args, "isAsleep") == null) {
                    yield Optional.empty();
                }
                yield checkSelfVehicleState(id, player);
            }
            case "onDropHeavyItem" -> {
                Double id = numberArg(args, "id");
                if (id == null) {
                    yield Optional.empty();
                }
                yield checkSelfVehicleState(id, player);
            }
            default -> Optional.empty();
        };
    }

    private static Optional<ClientCommandGuardValidator.Violation> checkWeight(
            IsoPlayer player,
            UdpConnection connection,
            KahluaTable args
    ) {
        Double weight = numberArg(args, "weight");
        Double id = numberArg(args, "id");
        if (weight == null || id == null) {
            return Optional.empty();
        }

        if (!ClientCommandGuardValidator.isValidWeight(weight)) {
            return Optional.of(ClientCommandGuardValidator.Violation.WEIGHT_OUT_OF_RANGE);
        }

        IsoPlayer target = resolvePlayer(id);
        if (target == null) {
            return Optional.empty();
        }

        boolean canModifyStats = hasCapability(
                connection, Capability.CanModifyPlayerStatsInThePlayerStatsUI);
        if (!ClientCommandGuardValidator.isWeightTargetAllowed(target == player, canModifyStats)) {
            return Optional.of(ClientCommandGuardValidator.Violation.WEIGHT_FOREIGN_TARGET);
        }

        return Optional.empty();
    }

    private static Optional<ClientCommandGuardValidator.Violation> checkSelfVehicleState(
            double id,
            IsoPlayer player
    ) {
        IsoPlayer target = resolvePlayer(id);
        if (target == null) {
            return Optional.empty();
        }

        boolean self = target == player;
        boolean inVehicle = player.getVehicle() != null;
        if (!ClientCommandGuardValidator.isSelfVehicleStateAllowed(self, inVehicle)) {
            return Optional.of(self
                    ? ClientCommandGuardValidator.Violation.PLAYER_STATE_OUTSIDE_VEHICLE
                    : ClientCommandGuardValidator.Violation.PLAYER_STATE_FOREIGN_TARGET);
        }

        return Optional.empty();
    }

    private Optional<ClientCommandGuardValidator.Violation> checkVehicleCommand(
            String command,
            IsoPlayer player,
            UdpConnection connection,
            KahluaTable args
    ) {
        return switch (command) {
            case "damageWindow" -> checkDamageWindow(player, args);
            case "configHeadlight" -> checkConfigHeadlight(player, args);
            case "attachTrailer" -> checkAttachTrailer(player, args);
            case "detachTrailer" -> checkVehicleDistance(
                    player,
                    args,
                    "vehicle",
                    maxTrailerDetachDistance(),
                    ClientCommandGuardValidator.Violation.TRAILER_DETACH_DISTANCE
            );
            case "detachTrailerSpontaneous" -> checkSpontaneousDetach(player, args);
            case "removeKeyFromDoor" -> checkVehicleDistance(
                    player,
                    args,
                    "vehicle",
                    maxKeyDoorDistance(),
                    ClientCommandGuardValidator.Violation.KEY_DOOR_DISTANCE
            );
            case "putKeyOnDoor" -> nonVanillaViolation();
            case "setHSV", "setSkinIndex", "setBloodIntensity" -> debugViolation(connection);
            default -> Optional.empty();
        };
    }

    private Optional<ClientCommandGuardValidator.Violation> checkDamageWindow(
            IsoPlayer player,
            KahluaTable args
    ) {
        Double vehicleId = numberArg(args, "vehicle");
        Double amount = numberArg(args, "amount");
        if (vehicleId == null || amount == null || stringArg(args, "part") == null) {
            return Optional.empty();
        }

        BaseVehicle vehicle = resolveVehicle(vehicleId);
        if (vehicle == null) {
            return Optional.empty();
        }

        if (!ClientCommandGuardValidator.isValidVehicleDamage(amount, maxVehicleDamage())) {
            return Optional.of(ClientCommandGuardValidator.Violation.VEHICLE_DAMAGE_OUT_OF_RANGE);
        }

        if (isBeyond(player, vehicle, maxVehicleHitDistance())) {
            return Optional.of(ClientCommandGuardValidator.Violation.VEHICLE_HIT_DISTANCE);
        }

        return Optional.empty();
    }

    private Optional<ClientCommandGuardValidator.Violation> checkConfigHeadlight(
            IsoPlayer player,
            KahluaTable args
    ) {
        Double vehicleId = numberArg(args, "vehicle");
        if (vehicleId == null) {
            return Optional.empty();
        }

        BaseVehicle vehicle = resolveVehicle(vehicleId);
        if (vehicle == null) {
            return Optional.empty();
        }

        if (isBeyond(player, vehicle, maxHeadlightDistance())) {
            return Optional.of(ClientCommandGuardValidator.Violation.HEADLIGHT_DISTANCE);
        }

        return Optional.empty();
    }

    private Optional<ClientCommandGuardValidator.Violation> checkAttachTrailer(
            IsoPlayer player,
            KahluaTable args
    ) {
        Double vehicleAId = numberArg(args, "vehicleA");
        Double vehicleBId = numberArg(args, "vehicleB");
        if (vehicleAId == null || vehicleBId == null) {
            return Optional.empty();
        }

        BaseVehicle vehicleA = resolveVehicle(vehicleAId);
        BaseVehicle vehicleB = resolveVehicle(vehicleBId);
        if (vehicleA == null || vehicleB == null) {
            return Optional.empty();
        }

        double attachDistance = maxTrailerAttachDistance();
        if (isBeyond(player, vehicleA, attachDistance)
                || isBeyond(player, vehicleB, attachDistance)) {
            return Optional.of(ClientCommandGuardValidator.Violation.TRAILER_ATTACH_DISTANCE);
        }

        if (ClientCommandGuardValidator.isBeyondDistance(
                vehicleA.getX(), vehicleA.getY(), vehicleA.getZ(),
                vehicleB.getX(), vehicleB.getY(), vehicleB.getZ(),
                ClientCommandGuardValidator.MAX_TRAILER_SEPARATION)) {
            return Optional.of(ClientCommandGuardValidator.Violation.TRAILER_SEPARATION);
        }

        return Optional.empty();
    }

    private Optional<ClientCommandGuardValidator.Violation> checkSpontaneousDetach(
            IsoPlayer player,
            KahluaTable args
    ) {
        Double vehicleId = numberArg(args, "vehicle");
        if (vehicleId == null) {
            return Optional.empty();
        }

        BaseVehicle vehicle = resolveVehicle(vehicleId);
        if (vehicle == null) {
            return Optional.empty();
        }

        boolean inVehiclePair = isInVehiclePair(player, vehicle);
        boolean withinDistance = !isBeyond(
                player, vehicle, ClientCommandGuardValidator.MAX_SPONTANEOUS_TRAILER_DISTANCE);
        if (!ClientCommandGuardValidator.isSpontaneousDetachAllowed(inVehiclePair, withinDistance)) {
            return Optional.of(ClientCommandGuardValidator.Violation.SPONTANEOUS_DETACH_DISTANCE);
        }

        return Optional.empty();
    }

    private Optional<ClientCommandGuardValidator.Violation> checkVehicleDistance(
            IsoPlayer player,
            KahluaTable args,
            String key,
            double limit,
            ClientCommandGuardValidator.Violation violation
    ) {
        Double vehicleId = numberArg(args, key);
        if (vehicleId == null) {
            return Optional.empty();
        }

        BaseVehicle vehicle = resolveVehicle(vehicleId);
        if (vehicle == null) {
            return Optional.empty();
        }

        return isBeyond(player, vehicle, limit) ? Optional.of(violation) : Optional.empty();
    }

    private static boolean isInVehiclePair(IsoPlayer player, BaseVehicle vehicle) {
        BaseVehicle playerVehicle = player.getVehicle();
        if (playerVehicle == null) {
            return false;
        }

        if (playerVehicle == vehicle) {
            return true;
        }

        BaseVehicle partner = vehicle.getTowingPartner();
        return partner != null && playerVehicle == partner;
    }

    private Optional<ClientCommandGuardValidator.Violation> checkObjectCommand(
            String command,
            IsoPlayer player,
            KahluaTable args
    ) {
        return switch (command) {
            case "triggerRemote" -> checkTriggerRemote(args);
            case "plumbObject", "setWaterAmount" -> nonVanillaViolation();
            case "emptyTrash" -> checkEmptyTrash(player, args);
            default -> Optional.empty();
        };
    }

    private static Optional<ClientCommandGuardValidator.Violation> checkTriggerRemote(
            KahluaTable args
    ) {
        Double id = numberArg(args, "id");
        Double range = numberArg(args, "range");
        if (id == null || range == null) {
            return Optional.empty();
        }

        if (!ClientCommandGuardValidator.isValidRemoteId(
                id, Main.getConfig().node(CONFIG_SECTION, "maxRemoteId")
                        .getInt(DEFAULT_MAX_REMOTE_ID))) {
            return Optional.of(ClientCommandGuardValidator.Violation.REMOTE_ID_OUT_OF_RANGE);
        }

        if (!ClientCommandGuardValidator.isValidRemoteRange(
                range, Main.getConfig().node(CONFIG_SECTION, "maxRemoteRange")
                        .getInt(DEFAULT_MAX_REMOTE_RANGE))) {
            return Optional.of(ClientCommandGuardValidator.Violation.REMOTE_RANGE_OUT_OF_RANGE);
        }

        return Optional.empty();
    }

    private Optional<ClientCommandGuardValidator.Violation> checkEmptyTrash(
            IsoPlayer player,
            KahluaTable args
    ) {
        if (!isTrashDeleteAllEnabled()) {
            return Optional.of(ClientCommandGuardValidator.Violation.TRASH_DELETE_DISABLED);
        }

        Double x = numberArg(args, "x");
        Double y = numberArg(args, "y");
        Double z = numberArg(args, "z");
        if (x == null || y == null || z == null) {
            return Optional.empty();
        }

        if (ClientCommandGuardValidator.isBeyondDistance(
                player.getX(), player.getY(), player.getZ(),
                x.floatValue(), y.floatValue(), z.floatValue(),
                ClientCommandGuardValidator.MAX_TRASH_DISTANCE)) {
            return Optional.of(ClientCommandGuardValidator.Violation.TRASH_DISTANCE);
        }

        return Optional.empty();
    }

    private Optional<ClientCommandGuardValidator.Violation> checkStoveCommand(
            String command,
            IsoPlayer player,
            KahluaTable args
    ) {
        if (!"setOvenParamsAndToggle".equals(command)) {
            return Optional.empty();
        }

        Double x = numberArg(args, "x");
        Double y = numberArg(args, "y");
        Double z = numberArg(args, "z");
        Double timer = numberArg(args, "timer");
        Double maxTemperature = numberArg(args, "maxTemperature");
        if (x == null || y == null || z == null || timer == null || maxTemperature == null) {
            return Optional.empty();
        }

        if (!ClientCommandGuardValidator.isValidStoveTimer(timer)) {
            return Optional.of(ClientCommandGuardValidator.Violation.STOVE_TIMER_OUT_OF_RANGE);
        }

        if (!ClientCommandGuardValidator.isValidStoveTemperature(maxTemperature)) {
            return Optional.of(ClientCommandGuardValidator.Violation.STOVE_TEMPERATURE_OUT_OF_RANGE);
        }

        if (ClientCommandGuardValidator.isBeyondDistance(
                player.getX(), player.getY(), player.getZ(),
                x.floatValue(), y.floatValue(), z.floatValue(),
                maxStoveDistance())) {
            return Optional.of(ClientCommandGuardValidator.Violation.STOVE_DISTANCE);
        }

        return Optional.empty();
    }

    private static Optional<ClientCommandGuardValidator.Violation> checkFuelCommand(
            String command,
            UdpConnection connection
    ) {
        if (!"setFuel".equals(command)) {
            return Optional.empty();
        }

        return hasDebugRights(connection)
                ? Optional.empty()
                : Optional.of(ClientCommandGuardValidator.Violation.DEBUG_ONLY_COMMAND);
    }

    private Optional<ClientCommandGuardValidator.Violation> checkCampingCommand(String command) {
        if (!"removeTent".equals(command)) {
            return Optional.empty();
        }

        return nonVanillaViolation();
    }

    private Optional<ClientCommandGuardValidator.Violation> nonVanillaViolation() {
        return ClientCommandGuardValidator.isNonVanillaAllowed(allowNonVanillaCommands())
                ? Optional.empty()
                : Optional.of(ClientCommandGuardValidator.Violation.NON_VANILLA_COMMAND);
    }

    private static Optional<ClientCommandGuardValidator.Violation> debugViolation(
            UdpConnection connection
    ) {
        return hasDebugRights(connection)
                ? Optional.empty()
                : Optional.of(ClientCommandGuardValidator.Violation.DEBUG_ONLY_COMMAND);
    }

    private static boolean hasCapability(UdpConnection connection, Capability capability) {
        Role role = connection.getRole();
        return role != null && role.hasCapability(capability);
    }

    private static boolean hasDebugRights(UdpConnection connection) {
        Role role = connection.getRole();
        if (role == null) {
            return false;
        }

        return ClientCommandGuardValidator.isDebugAllowed(
                role.hasCapability(Capability.UseDebugContextMenu),
                role.hasCapability(Capability.UseMechanicsCheat),
                role.hasCapability(Capability.GeneralCheats),
                ADMIN_ROLE.equalsIgnoreCase(role.getName())
        );
    }

    private static boolean isBeyond(IsoPlayer player, BaseVehicle vehicle, double limit) {
        return ClientCommandGuardValidator.isBeyondDistance(
                player.getX(), player.getY(), player.getZ(),
                vehicle.getX(), vehicle.getY(), vehicle.getZ(),
                limit
        );
    }

    private static IsoPlayer resolvePlayer(double id) {
        if (!Double.isFinite(id)) {
            return null;
        }

        return GameServer.IDToPlayerMap.get((short) ((int) id));
    }

    private static BaseVehicle resolveVehicle(double id) {
        if (!Double.isFinite(id) || VehicleManager.instance == null) {
            return null;
        }

        return VehicleManager.instance.getVehicleByID((short) ((int) id));
    }

    private static boolean isTrashDeleteAllEnabled() {
        ServerOptions options = ServerOptions.getInstance();
        return options != null && options.trashDeleteAll.getValue();
    }

    private static Object rawArg(KahluaTable args, String key) {
        if (args == null) {
            return null;
        }

        try {
            return args.rawget(key);
        } catch (RuntimeException exception) {
            LOGGER.debug("Cannot read client-command argument '{}'; continuing without it",
                    key, exception);
            return null;
        }
    }

    private static Double numberArg(KahluaTable args, String key) {
        Object value = rawArg(args, key);
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private static Boolean booleanArg(KahluaTable args, String key) {
        Object value = rawArg(args, key);
        return value instanceof Boolean bool ? bool : null;
    }

    private static String stringArg(KahluaTable args, String key) {
        Object value = rawArg(args, key);
        return value instanceof String string ? string : null;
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

    private boolean allowNonVanillaCommands() {
        return Main.getConfig()
                .node(CONFIG_SECTION, "allowNonVanillaCommands")
                .getBoolean(false);
    }

    private static double maxVehicleHitDistance() {
        return Main.getConfig()
                .node(CONFIG_SECTION, "maxVehicleHitDistance")
                .getDouble(DEFAULT_MAX_VEHICLE_HIT_DISTANCE);
    }

    private static double maxHeadlightDistance() {
        return Main.getConfig()
                .node(CONFIG_SECTION, "maxHeadlightDistance")
                .getDouble(DEFAULT_MAX_HEADLIGHT_DISTANCE);
    }

    private static double maxTrailerAttachDistance() {
        return Main.getConfig()
                .node(CONFIG_SECTION, "maxTrailerAttachDistance")
                .getDouble(DEFAULT_MAX_TRAILER_ATTACH_DISTANCE);
    }

    private static double maxTrailerDetachDistance() {
        return Main.getConfig()
                .node(CONFIG_SECTION, "maxTrailerDetachDistance")
                .getDouble(DEFAULT_MAX_TRAILER_DETACH_DISTANCE);
    }

    private static double maxKeyDoorDistance() {
        return Main.getConfig()
                .node(CONFIG_SECTION, "maxKeyDoorDistance")
                .getDouble(DEFAULT_MAX_KEY_DOOR_DISTANCE);
    }

    private static double maxStoveDistance() {
        return Main.getConfig()
                .node(CONFIG_SECTION, "maxStoveDistance")
                .getDouble(DEFAULT_MAX_STOVE_DISTANCE);
    }

    private static int maxVehicleDamage() {
        return Main.getConfig()
                .node(CONFIG_SECTION, "maxVehicleDamage")
                .getInt(DEFAULT_MAX_VEHICLE_DAMAGE);
    }
}
