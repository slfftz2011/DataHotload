# DataHotload

A Minecraft multi-loader mod/plugin that automatically detects datapack changes and reloads them, with error reporting to clients.

## Features

- 🔄 **Automatic Datapack Reload**: Watches the `world/datapacks` directory for changes and triggers a vanilla-style reload
- 📡 **Error Reporting**: Sends detailed error information to connected clients via custom network payloads
- 🖥️ **Client-Server Separation**: Clean architecture with distinct common/client/server modules
- 🔌 **Multi-Loader Support**: Fabric, NeoForge, and Bukkit/Paper (Forge placeholder for future)

## Supported Loaders (Current)

| Loader   | Version | Status     |
|----------|---------|------------|
| Fabric   | 1.21.1  | ✅ Implemented |
| NeoForge | 1.21.1  | ✅ Implemented |
| Bukkit/Paper | 1.21 | ✅ Implemented |
| Forge    | 1.21.1  | 📋 Placeholder |

## Project Structure

```
DataHotload/
├── core/                    # Loader-agnostic core business logic
│   └── src/main/java/com/slfftz/datahotload/core/
│       ├── common/          # Shared code (both client & server)
│       │   ├── network/     # Network payload definitions
│       │   └── api/         # Extension interfaces (error analysis, GUI)
│       ├── client/          # Client-side interfaces
│       └── server/          # Server-side logic (datapack watcher, reloader)
├── fabric/V1_21_1/          # Fabric 1.21.1 implementation
├── neoforge/V1_21_1/        # NeoForge 1.21.1 implementation
├── bukkit/V1_21_1/          # Bukkit/Paper 1.21 implementation
├── forge/V1_21_1/           # Forge placeholder (future)
└── .github/workflows/       # CI/CD workflows
```

## Architecture

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for detailed design.

## Building

Requires JDK 21. Each loader module can be built independently; the `core` classes are
embedded into every loader artifact (nested jar for Fabric, jar content for NeoForge and
Bukkit), so no external shading plugin is required.

```bash
# Build all
./gradlew build

# Build specific loader
./gradlew :fabric:V1_21_1:build
./gradlew :neoforge:V1_21_1:build
./gradlew :bukkit:V1_21_1:build

# Run the core unit tests only
./gradlew :core:test
```

The version is defined once in `gradle.properties` (`mod_version`) and expanded into
`fabric.mod.json`, `plugin.yml` and `neoforge.mods.toml` during `processResources`.

## Reload Behaviour

- The watcher reacts to `.zip` files, datapack folders and files inside an unpacked pack.
  Editor artefacts (`*.tmp`, `*~`, `*.swp`, dotfiles) are ignored.
- A burst of file operations is debounced into a single reload.
- The pack repository is rescanned **before** the enabled pack list is read, so a datapack
  that was just dropped into `world/datapacks` is actually active after the reload.
- Bukkit has no datapack reload API, so the plugin mirrors the vanilla `/reload` path through
  NMS reflection; this relies on Mojang official mappings (Paper 1.20.5+).

## Network Channel

All loaders use the channel `slfftz:datahotload` with the same framing (VarInt length +
`DataHotloadPayload` v1 body), so a server and a client of different loaders interoperate.

- The mod can be installed on a client only: it joins vanilla, Bukkit/Paper, Fabric, NeoForge
  and Forge servers, and stays in client-only mode unless it is the host of the world.
- On NeoForge the payload is registered as optional, which is what allows a NeoForge client to
  join a non-NeoForge server and a non-NeoForge client to join a NeoForge server.
- Players without the mod simply do not receive error payloads.

## License

MIT
