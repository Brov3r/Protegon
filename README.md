<div align="center">
    <h1>Protegon</h1>
</div>

<p align="center">
    <img alt="PZ Version" src="https://img.shields.io/badge/Project_Zomboid-42.22+-blue">
    <img alt="Java Version" src="https://img.shields.io/badge/Java-25-orange">
    <img alt="Environment" src="https://img.shields.io/badge/Environment-server-green">
    <img alt="Avrix Loader" src="https://img.shields.io/badge/Avrix_Loader-2.6+-red">
    <img alt="Avrix API" src="https://img.shields.io/badge/Avrix_API-1.2+-purple">
    <img alt="GitHub License" src="https://img.shields.io/github/license/Brov3r/Protegon">
</p>

**Protegon** is a server-side anti-cheat plugin for Project Zomboid dedicated servers, built as an Avrix plugin.

## 🚀 Quick Start

1. Install the [Avrix Loader](https://github.com/Brov3r/Avrix/releases) `2.6+` into the dedicated server root.
2. Download [Avrix API](https://github.com/Brov3r/Avrix-API/releases) `1.2+` and
   [Protegon](https://github.com/Brov3r/Protegon/releases) `2.0.0`, then place both JARs into `plugins/`.
3. Start the server through the loader, shut it down, and edit `plugins/protegon/config.yml`.
4. Start the server again.

```powershell
Set-Location "C:\Program Files (x86)\Steam\steamapps\common\Project Zomboid Dedicated Server"
java -jar .\Avrix-Loader-2.6.jar
```

## 🛡️ Modules

| Module | What it checks |
|:---|:---|
| VPN | Looks up new connections through iphub.info and applies the configured punishment. |
| Thunder | Rejects the `event.thunder` client command. |
| Change Stats | Blocks changes to another player's stats without edit permission. |
| Chat Filter | Matches messages against the whitelist, blacklist, regex patterns, and word lists. |
| Item Guard | Blocks item transactions that carry a client-supplied `extra` option. |
| Faction Guard | Blocks faction creation in the name of an account that did not send the request. |
| Character Guard | Rejects unknown, duplicate, disabled, or conflicting traits and out-of-range XP/perk values. |
| Inventory Guard | Blocks container actions beyond the configured distance from the player. |
| Ticket Guard | Binds ticket creation and viewing to the sending account; staff capabilities are kept. |
| Chat Provenance | Blocks player messages that claim to come from Discord. |
| Client Command Guard | Validates client-command arguments and distances before Lua handlers run. |
| Combat Guard | Checks combat fields vanilla `HitWeapon` does not validate, such as equipped weapon, condition, hit count, and damage. |
| Packet Rate Guard | Applies a token-bucket packet limit with optional drops and repeated-violation punishment. |
| Join Privacy | Hides distant player profiles and suppresses the vehicle-request oracle. |
| Safehouse Privacy | Hides foreign safehouse coordinates, owners, and members beyond the configured distance. |
| WorldMap Privacy | Hides foreign private map symbols from each recipient. |

Player profiles, vehicle requests, safehouse data, and private map markers are filtered per receiving connection; faction data stays vanilla so tags work as usual.

## 🔑 Permissions

Checks can be bypassed with Avrix permissions: `protegon.bypass` for every module, or `protegon.<module>.bypass` (for example `protegon.vpn.bypass`) for one module. Nothing is granted by default.

Username and role bypass lists are configured in `general.bypassUsernames` and `general.bypassRoles` in `config.yml`.

## 📚 Wordlists

Every `wordlists/*.txt` file is discovered automatically through the GitHub Contents API. When GitHub is slow or unavailable, the `chatFilter.blackListWords` dictionary in `config.yml` is used offline.

## 🔨 Build

```powershell
.\gradlew.bat shadowJar
```

The result is `build\Protegon-2.0.0.jar`. Avrix Loader, Avrix API, and Project Zomboid are declared `compileOnly`; place their JARs in `libs/` or set `-PavrixLoaderJar`, `-PavrixApiJar`, and `-PpzGameJar`.

> [!WARNING]
> False positives are possible, and Protegon cannot guarantee 100% protection.

## ⚖️ License

This project is licensed under the [MIT License](./LICENSE). Bundled word list attribution is in [wordlists/ATTRIBUTION.md](./wordlists/ATTRIBUTION.md).
