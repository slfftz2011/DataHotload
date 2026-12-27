<p align="center">
  <img src="assets/banner.png" width="640" alt="DataHotload" />
</p>

# DataHotload

A Minecraft multi-loader mod/plugin that automatically detects datapack changes and reloads them, with error reporting to clients.

## Features

- 🔄 **Automatic Datapack Reload**: Watches the `world/datapacks` directory for changes and triggers a vanilla-style reload
- 📡 **Error Reporting**: Sends detailed error information to connected clients via custom network payloads
- 🖥️ **Client-Server Separation**: Clean architecture with distinct common/client/server modules
- 🔌 **Multi-Loader Support**: Fabric, Forge, NeoForge and Bukkit/Paper across multiple Minecraft versions
- 🌐 **Cross-Loader Interop**: Clients of any loader can join servers of any other loader; a client-only install stays passive unless it hosts the world

## Supported Loaders

| Loader | Minecraft Versions | Artifact |
|--------|--------------------|----------|
| Fabric | 1.18.1, 1.19.4, 1.20.1, 1.20.6, 1.21.1, 1.21.8, 1.21.10, 1.21.11 | `datahotload-fabric-<mc>.jar` |
| Forge | 1.18.1, 1.19.4, 1.20.1, 1.20.6, 1.21.1 | `datahotload-forge-<mc>-<version>.jar` |
| NeoForge | 1.21.1, 1.21.8, 1.21.10, 1.21.11 | `datahotload-neoforge-<mc>-<version>.jar` |
| Bukkit/Paper | 1.18.1 – 1.21.11 | `datahotload-bukkit.jar` |

Every release publishes one jar per row; the matching jar is chosen by Minecraft version and loader.
Bukkit/Paper is the exception: a single `datahotload-bukkit.jar` covers all supported versions
(1.18.1 through 1.21.11), since it only uses API available since 1.18.1 and reaches version-specific
server internals through reflection.

## Project Structure

```
DataHotload/
├── core/                    # Loader-agnostic core (shared source, compiled into every adapter)
│   └── src/main/java/com/slfftz/datahotload/core/
│       ├── common/          # Shared code (both client & server)
│       │   ├── network/     # Network payload definitions
│       │   └── api/         # Extension interfaces (error analysis, GUI)
│       ├── client/          # Client-side interfaces
│       └── server/          # Server-side logic (datapack watcher, reloader)
├── fabric/                  # Fabric adapters: V1_18_1, V1_19_4, V1_20_1, V1_20_6, V1_21_1, V1_21_8, V1_21_10, V1_21_11
├── forge/                   # Forge adapters: V1_18_1, V1_19_4, V1_20_1, V1_20_6, V1_21_1
├── neoforge/                # NeoForge adapters: V1_21_1 (root project), V1_21_8, V1_21_10, V1_21_11
├── bukkit/                  # Bukkit/Paper adapter (single module, one jar for 1.18.1–1.21.11)
├── assets/                  # banner.png (1280x640), icon.png (512px), mod-icon.png (256px)
└── .github/                 # CI matrix (build-matrix.json) and workflows
```

Image assets live in `assets/`: `banner.png` (1280×640) is the GitHub social preview and README
header, `icon.png` (512×512 pixel art) is used for the GitHub avatar and the Modrinth project
icon, `mod-icon.png` (256×256, nearest-neighbour downscale) is packed into every mod jar as
`icon.png` and referenced from `fabric.mod.json` (`icon`), `mods.toml` and `neoforge.mods.toml`
(`logoFile`).

The root Gradle project builds `core` and the 1.21.1 Fabric/NeoForge adapters. Every other
version/loader combination is a standalone Gradle project with its own `settings.gradle`,
`gradle.properties` and wrapper; it compiles the shared `core` sources directly into its jar.
The Bukkit/Paper adapter is one standalone module that covers all supported versions with a
single jar. `.github/build-matrix.json` is the single source of truth for CI and release builds.

## Architecture

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for detailed design.

## Building

The root project and the 1.21.x Fabric/NeoForge modules use JDK 21. Older versions compile with
JDK 17 and run on JDK 17/21. Forge 1.20.1+ and Fabric 1.21.8+ use JDK 25 as the Gradle runtime
(for the ForgeGradle 7 toolchain / Fabric Loom 1.20.2) while still compiling to the target
release; CI installs it via the `extraJava` field of each matrix entry.

```bash
# Build all root project modules (core + 1.21.1 Fabric/NeoForge)
./gradlew build

# Run the core unit tests only
./gradlew :core:test

# Build any standalone module from its own directory
cd fabric/V1_20_1 && ./gradlew build
cd forge/V1_21_1 && ./gradlew build
cd neoforge/V1_21_8 && ./gradlew build
cd bukkit && ./gradlew build
```

The version is defined once per module in `gradle.properties` (`mod_version`) and expanded into
`fabric.mod.json`, `mods.toml` / `neoforge.mods.toml` and `plugin.yml` during `processResources`.

## Reload Behaviour

- The watcher reacts to `.zip` files, datapack folders and files inside an unpacked pack.
  Editor artefacts (`*.tmp`, `*~`, `*.swp`, dotfiles) are ignored.
- A burst of file operations is debounced into a single reload.
- The pack repository is rescanned **before** the enabled pack list is read, so a datapack
  that was just dropped into `world/datapacks` is actually active after the reload.
- Bukkit has no datapack reload API, so the plugin mirrors the vanilla `/reload` path through
  Paper's datapack API and NMS reflection. A single `datahotload-bukkit.jar` (compiled against
  the Paper 1.18.1 API, Java 17 bytecode, `api-version: '1.18'`) covers Paper 1.18.1–1.21.11
  across both Spigot-mapped (1.18.1–1.20.1) and Mojang-mapped (1.20.5+) server builds; Spigot
  servers without Paper's datapack API are not supported.

## Network Channel

All loaders use the channel `slfftz:datahotload` with the same framing (VarInt length +
`DataHotloadPayload` v1 body), so a server and a client of different loaders interoperate.

- The mod can be installed on a client only: it joins vanilla, Bukkit/Paper, Fabric, NeoForge
  and Forge servers, and stays in client-only mode unless it is the host of the world.
- On NeoForge the payload is registered as optional, which is what allows a NeoForge client to
  join a non-NeoForge server and a non-NeoForge client to join a NeoForge server.
- On Forge 1.20.6+ the channel is built with `ChannelBuilder...optional()`; on Forge 1.18.1–1.20.1
  the `SimpleChannel` is registered with `NetworkRegistry.acceptMissingOr`, which likewise accepts
  peers without the mod.
- Players without the mod simply do not receive error payloads.

## License

MIT
