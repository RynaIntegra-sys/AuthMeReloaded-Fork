# AuthMeReloaded-Fork

> **Fork disclaimer:** AuthMeReloaded-Fork is an independent fork of the official [AuthMeReloaded](https://github.com/AuthMe/AuthMeReloaded) project. It is not the official upstream repository. This fork may contain changes, features, and releases that differ from the official project. The original project and its contributors retain their respective credits and rights.

**Authentication and account protection for Bukkit-compatible Minecraft servers.**

<img src="wallpaper.png" alt="AuthMe logo" />

## Overview

AuthMe prevents unauthenticated players from interacting with a server until they have logged in or registered. It is designed primarily for offline-mode servers and can also provide additional account protection in supported proxy configurations.

Features include:

- Login and registration protection, session login, and configurable authentication restrictions.
- Username-spoofing protection and country allow/deny lists.
- AntiBot protections and two-factor authentication.
- Email recovery and configurable email confirmation.
- MySQL, MariaDB, PostgreSQL, and SQLite database support.
- Password hashing with SHA-256, Argon2, BCrypt, PBKDF2, and compatibility with several external hash formats.
- Graphical login and registration dialogs, including pre-join dialogs on supported Paper/Folia versions.
- Optional inventory protection and premium-account bypass integrations that require PacketEvents in supported configurations.
- Account importers for Auth+, LibreLogin, LimboAuth, nLogin, OpeNLogin, and tiAuth, plus database migration tools.
- Integrations with supported plugins such as Citizens2 and CombatTag.

For configuration, commands, permissions, password algorithms, and premium bypass, see the [documentation index below](#documentation).

## Minecraft and proxy compatibility

Use the artifact built for the server or proxy platform. Do not install a 26.x artifact on an older server, or an older artifact on a 26.x server.

| Artifact | Target platform / versions | Java runtime |
|---|---|---:|
| Spigot Legacy | Spigot 1.16.x–1.19.x | 17+ |
| Spigot 1.21 | Spigot 1.20.x–1.21.x | 21+ |
| Paper / Folia 1.21 | Paper / Folia 1.21.x | 21+ |
| Spigot 26 | Spigot 26.1.2–26.4.1 | 25+ |
| Paper 26 | Paper 26.1.2–26.4.1; also used on compatible Purpur 26.x servers | 25+ |
| Folia 26 | Folia 26.1.2–26.4.1 | 25+ |
| BungeeCord | BungeeCord / compatible Waterfall deployments | 21+ |
| Velocity 3 | Velocity 3.x | 21+ |
| Velocity 4 | Velocity 4.x for Minecraft 26.x | 25+ |

The 26.x server artifacts are separate from the 1.x artifacts and use the 26.1.2 API baseline. Compatibility with a target patch release should be confirmed against the corresponding server implementation; a shared API baseline does not by itself mean every patch release has been independently tested.

For Minecraft 26.x proxy connections, the proxy must also support the client protocol. The premium-bypass documentation lists the relevant BungeeCord and Velocity requirements.

## Installation

1. Download the artifact matching your server platform and Minecraft version.
2. Place the JAR in the server's `plugins/` directory.
3. Start the server once to generate the configuration.
4. Stop the server, review `plugins/AuthMe/config.yml`, and configure authentication and database settings.
5. Start the server and verify the plugin loaded successfully.

For proxy networks, install the matching proxy plugin where required and configure secure forwarding. Do not expose offline-mode backend servers directly to players when relying on proxy authentication.

## Optional integrations

[PacketEvents](https://github.com/retrooper/packetevents) 2.x is required for features that depend on packet interception, including inventory protection and direct-connection premium verification. The exact requirement depends on the feature and network topology; consult the [premium bypass guide](docs/premium.md) before enabling it.

## Documentation

- [Configuration reference](docs/config.md)
- [Commands](docs/commands.md)
- [Permission nodes](docs/permission_nodes.md)
- [Password hash algorithms](docs/hash_algorithms.md)
- [Translations](docs/translations.md)
- [Account importers and database converters](docs/converters.md)
- [Premium bypass and proxy setup](docs/premium.md)
- [Build and development commands](docs/build.md)

## Building from source

Requirements vary by module:

- **JDK 17 or newer** builds the Java 17 base modules.
- **JDK 21 or newer** also activates the Java 21 modules.
- **JDK 25 or newer** additionally activates the Minecraft 26.x and Velocity 4 modules.
- The included Maven Wrapper pins **Maven 3.9.12**; a separate Maven installation is not required.

Clone the repository and run:

```bash
git clone https://github.com/RynaIntegra-sys/AuthMeReloaded-Fork.git
cd AuthMeReloaded-Fork
./mvnw clean package
```

The wrapper downloads the pinned Maven distribution on its first run. Maven automatically activates the module profiles supported by the JDK running Maven. Run `./scripts/test-unit.sh` for the unit/component suite and `./scripts/test-integration.sh` for the integration layer. See [docs/build.md](docs/build.md) and [docs/testing/TESTING.md](docs/testing/TESTING.md) for build, coverage, and database integration details.

## Support and project links

- **Fork-specific bug reports and feature requests:** [GitHub Issues](https://github.com/RynaIntegra-sys/AuthMeReloaded-Fork/issues)
- **Upstream project:** [AuthMe/AuthMeReloaded](https://github.com/AuthMe/AuthMeReloaded)
- **Community:** [AuthMe Discord](https://discord.gg/Vn9eCyE)
- **BukkitDev:** [AuthMe Reloaded](https://dev.bukkit.org/projects/authme-reloaded)
- **SpigotMC:** [AuthMeReloaded](https://www.spigotmc.org/resources/authmereloaded.6269/)

## Credits and license

AuthMeReloaded-Fork is based on the official AuthMeReloaded project. The original project and its contributors retain their respective credits. See [LICENSE](LICENSE) for the license terms.

This product uses data from the GeoLite API created by [MaxMind](https://www.maxmind.com).
