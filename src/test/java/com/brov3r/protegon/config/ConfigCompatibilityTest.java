package com.brov3r.protegon.config;

import com.brov3r.protegon.utils.ChatWordFilterConfig;
import com.brov3r.protegon.utils.ConfigUtils;
import com.brov3r.protegon.utils.PermissionUtils;
import com.brov3r.protegon.wordlists.ChatWordFilterSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies configuration compatibility, renamed keys, and stable module permission names.
 */
class ConfigCompatibilityTest {
    private static final Set<String> EXPECTED_SECTIONS = Set.of(
            "general",
            "discordAlert",
            "vpn",
            "thunder",
            "changeStats",
            "itemGuard",
            "inventoryGuard",
            "ticketGuard",
            "chatGuard",
            "factionGuard",
            "characterGuard",
            "clientCommandGuard",
            "combatGuard",
            "packetRateGuard",
            "joinPrivacyGuard",
            "safehousePrivacy",
            "worldMapPrivacy",
            "chatFilter"
    );

    @TempDir
    Path tempDirectory;

    @Test
    void shippedConfigUsesOnlyCurrentKeys() throws Exception {
        CommentedConfigurationNode root = loadShippedConfig();

        assertThat(root.childrenMap().keySet())
                .as("config.yml sections")
                .containsExactlyInAnyOrderElementsOf(EXPECTED_SECTIONS);

        CommentedConfigurationNode general = root.node("general");
        assertThat(general.node("ignoredPacketTypes").getList(String.class, List.of()))
                .as("general.ignoredPacketTypes defaults")
                .contains("PlayerUpdateReliable");
        assertThat(general.node("ignorePacketType").virtual())
                .as("legacy general.ignorePacketType")
                .isTrue();
        assertThat(ConfigUtils.getBoolean(general, "banIpOnBan", "isBanIpEnable", true))
                .as("general.banIpOnBan default")
                .isFalse();
        assertThat(ConfigUtils.getBoolean(general, "banSteamIdOnBan", "isBanSteamIdEnable", true))
                .as("general.banSteamIdOnBan default")
                .isFalse();
        assertThat(ConfigUtils.getStringList(general, "bypassUsernames", "whiteListUsername"))
                .as("general.bypassUsernames default")
                .contains("admin");
        assertThat(ConfigUtils.getStringList(general, "bypassRoles", "whiteListGroup"))
                .as("general.bypassRoles default")
                .contains("moderator");

        assertThat(ConfigUtils.getString(root.node("vpn"), "apiKey", "API", ""))
                .as("vpn.apiKey default")
                .isEqualTo("...");
        assertThat(root.node("vpn", "API").virtual())
                .as("legacy vpn.API")
                .isTrue();

        CommentedConfigurationNode combatGuard = root.node("combatGuard");
        assertThat(combatGuard.node("requireEquippedWeapon").getBoolean(false))
                .as("combatGuard.requireEquippedWeapon default")
                .isTrue();
        assertThat(combatGuard.node("requirePositiveCondition").getBoolean(false))
                .as("combatGuard.requirePositiveCondition default")
                .isTrue();
        assertThat(combatGuard.node("maxHitsPerPacket").getInt(0))
                .as("combatGuard.maxHitsPerPacket default")
                .isEqualTo(16);
        assertThat(combatGuard.node("maxZombieDamageMultiplier").getDouble(0.0d))
                .as("combatGuard.maxZombieDamageMultiplier default")
                .isEqualTo(3.0d);
        assertThat(combatGuard.node("maxZombieDamageFlat").getDouble(0.0d))
                .as("combatGuard.maxZombieDamageFlat default")
                .isEqualTo(10.0d);
        assertThat(combatGuard.node("blockAimAtFloorWithoutProne").getBoolean(false))
                .as("combatGuard.blockAimAtFloorWithoutProne default")
                .isTrue();
        assertThat(combatGuard.node("maxVehicleRangeTolerance").getDouble(0.0d))
                .as("combatGuard.maxVehicleRangeTolerance default")
                .isEqualTo(2.0d);

        CommentedConfigurationNode packetRateGuard = root.node("packetRateGuard");
        assertThat(packetRateGuard.node("globalPerSecond").getInt(0))
                .as("packetRateGuard.globalPerSecond default")
                .isEqualTo(400);
        assertThat(packetRateGuard.node("globalBurst").getInt(0))
                .as("packetRateGuard.globalBurst default")
                .isEqualTo(800);
        assertThat(packetRateGuard.node("blockOnExceed").getBoolean(false))
                .as("packetRateGuard.blockOnExceed default")
                .isTrue();
        assertThat(packetRateGuard.node("violationsBeforePunish").getInt(0))
                .as("packetRateGuard.violationsBeforePunish default")
                .isEqualTo(5);
        assertThat(packetRateGuard.node("violationWindowSeconds").getInt(0))
                .as("packetRateGuard.violationWindowSeconds default")
                .isEqualTo(10);
        assertThat(packetRateGuard.node("overrides", "ChatMessageFromPlayer").getInt(0))
                .as("packetRateGuard.overrides.ChatMessageFromPlayer default")
                .isEqualTo(8);

        CommentedConfigurationNode joinPrivacyGuard = root.node("joinPrivacyGuard");
        assertThat(joinPrivacyGuard.node("isEnable").getBoolean(false))
                .as("joinPrivacyGuard.isEnable default")
                .isTrue();
        assertThat(joinPrivacyGuard.node("filterConnectedPlayers").getBoolean(false))
                .as("joinPrivacyGuard.filterConnectedPlayers default")
                .isTrue();
        assertThat(joinPrivacyGuard.node("filterVehicleOracle").getBoolean(false))
                .as("joinPrivacyGuard.filterVehicleOracle default")
                .isTrue();
        assertThat(joinPrivacyGuard.node("allowPrivileged").getBoolean(false))
                .as("joinPrivacyGuard.allowPrivileged default")
                .isTrue();

        CommentedConfigurationNode safehousePrivacy = root.node("safehousePrivacy");
        assertThat(safehousePrivacy.node("isEnable").getBoolean(false))
                .as("safehousePrivacy.isEnable default")
                .isTrue();
        assertThat(safehousePrivacy.node("maxDistance").getDouble(0.0d))
                .as("safehousePrivacy.maxDistance default")
                .isEqualTo(64.0d);
        assertThat(safehousePrivacy.node("allowPrivileged").getBoolean(false))
                .as("safehousePrivacy.allowPrivileged default")
                .isTrue();
        assertThat(safehousePrivacy.node("includeOwned").getBoolean(false))
                .as("safehousePrivacy.includeOwned default")
                .isTrue();
        assertThat(safehousePrivacy.node("includeMember").getBoolean(false))
                .as("safehousePrivacy.includeMember default")
                .isTrue();

        CommentedConfigurationNode worldMapPrivacy = root.node("worldMapPrivacy");
        assertThat(worldMapPrivacy.node("isEnable").getBoolean(false))
                .as("worldMapPrivacy.isEnable default")
                .isTrue();
        assertThat(worldMapPrivacy.node("allowPrivileged").getBoolean(false))
                .as("worldMapPrivacy.allowPrivileged default")
                .isTrue();
        assertThat(worldMapPrivacy.node("includeAuthor").getBoolean(false))
                .as("worldMapPrivacy.includeAuthor default")
                .isTrue();
        assertThat(worldMapPrivacy.node("includeEveryone").getBoolean(false))
                .as("worldMapPrivacy.includeEveryone default")
                .isTrue();
        assertThat(worldMapPrivacy.node("includeFaction").getBoolean(false))
                .as("worldMapPrivacy.includeFaction default")
                .isTrue();
        assertThat(worldMapPrivacy.node("includeSafehouse").getBoolean(false))
                .as("worldMapPrivacy.includeSafehouse default")
                .isTrue();
        assertThat(worldMapPrivacy.node("includePlayers").getBoolean(false))
                .as("worldMapPrivacy.includePlayers default")
                .isTrue();

        ChatWordFilterSettings settings = ChatWordFilterConfig.fromConfig(root);
        assertThat(settings.getExplicitWordListUrls())
                .as("chatFilter.extraWordListUrls default")
                .isNotEmpty();
        assertThat(root.node("chatFilter", "banWordsRawListUrl").virtual())
                .as("legacy chatFilter.banWordsRawListUrl")
                .isTrue();
    }

    @Test
    void oldConfigKeepsWorkingWithoutNewKeys() throws Exception {
        CommentedConfigurationNode root = CommentedConfigurationNode.root();
        root.node("general", "ignorePacketType").setList(String.class, List.of("OldPacket"));
        root.node("general", "whiteListUsername").setList(String.class, List.of("old-admin"));
        root.node("general", "whiteListGroup").setList(String.class, List.of("old-role"));
        root.node("general", "isBanIpEnable").set(true);
        root.node("general", "isBanSteamIdEnable").set(true);
        root.node("vpn", "API").set("legacy-key");
        root.node("chatFilter", "banWordsRawListUrl")
                .setList(String.class, List.of("https://example.invalid/old.txt"));

        CommentedConfigurationNode general = root.node("general");
        assertThat(ConfigUtils.getStringList(general, "ignoredPacketTypes", "ignorePacketType"))
                .as("legacy general.ignorePacketType")
                .containsExactly("OldPacket");
        assertThat(ConfigUtils.getStringList(general, "bypassUsernames", "whiteListUsername"))
                .as("legacy general.whiteListUsername")
                .containsExactly("old-admin");
        assertThat(ConfigUtils.getStringList(general, "bypassRoles", "whiteListGroup"))
                .as("legacy general.whiteListGroup")
                .containsExactly("old-role");
        assertThat(ConfigUtils.getBoolean(general, "banIpOnBan", "isBanIpEnable", false))
                .as("legacy general.isBanIpEnable")
                .isTrue();
        assertThat(ConfigUtils.getBoolean(general, "banSteamIdOnBan", "isBanSteamIdEnable", false))
                .as("legacy general.isBanSteamIdEnable")
                .isTrue();
        assertThat(ConfigUtils.getString(root.node("vpn"), "apiKey", "API", ""))
                .as("legacy vpn.API")
                .isEqualTo("legacy-key");
        assertThat(ChatWordFilterConfig.fromConfig(root).getExplicitWordListUrls())
                .as("legacy chatFilter.banWordsRawListUrl")
                .containsExactly("https://example.invalid/old.txt");
    }

    @Test
    void currentKeyWinsOverLegacyKey() throws Exception {
        CommentedConfigurationNode root = CommentedConfigurationNode.root();
        root.node("general", "whiteListUsername").setList(String.class, List.of("old-admin"));
        root.node("general", "bypassUsernames").setList(String.class, List.of("new-admin"));
        root.node("general", "isBanIpEnable").set(true);
        root.node("general", "banIpOnBan").set(false);
        root.node("vpn", "API").set("legacy-key");
        root.node("vpn", "apiKey").set("new-key");

        CommentedConfigurationNode general = root.node("general");
        assertThat(ConfigUtils.getStringList(general, "bypassUsernames", "whiteListUsername"))
                .as("current general.bypassUsernames")
                .containsExactly("new-admin");
        assertThat(ConfigUtils.getBoolean(general, "banIpOnBan", "isBanIpEnable", true))
                .as("current general.banIpOnBan")
                .isFalse();
        assertThat(ConfigUtils.getString(root.node("vpn"), "apiKey", "API", ""))
                .as("current vpn.apiKey")
                .isEqualTo("new-key");

        root.node("general", "bypassUsernames").setList(String.class, List.of());
        assertThat(ConfigUtils.getStringList(general, "bypassUsernames", "whiteListUsername"))
                .as("explicitly empty current list")
                .isEmpty();
    }

    @Test
    void modulePermissionsUseStableNames() {
        assertThat(PermissionUtils.moduleBypassPermission("vpn"))
                .as("VPN module permission")
                .isEqualTo("protegon.vpn.bypass");
        assertThat(PermissionUtils.moduleBypassPermission("changeStats"))
                .as("changeStats module permission")
                .isEqualTo("protegon.changestats.bypass");
        assertThat(PermissionUtils.moduleBypassPermission(" "))
                .as("blank module permission")
                .isEqualTo(PermissionUtils.GLOBAL_BYPASS_PERMISSION);
    }

    private CommentedConfigurationNode loadShippedConfig() throws Exception {
        Path configFile = tempDirectory.resolve("config.yml");
        try (InputStream input = ConfigCompatibilityTest.class.getClassLoader()
                .getResourceAsStream("config.yml")) {
            assertThat(input)
                    .as("shipped config.yml on the test classpath")
                    .isNotNull();
            Files.copy(input, configFile);
        }

        return YamlConfigurationLoader.builder()
                .path(configFile)
                .build()
                .load();
    }
}
