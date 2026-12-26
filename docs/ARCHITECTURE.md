# Architecture Design

## Overview

DataHotload uses a **client-server separated, loader-agnostic core** architecture. The `core` module contains all business logic independent of any mod loader, while each loader module provides thin adapter layers that bridge core APIs to loader-specific mechanisms.

## Module Dependency Graph

```
                        ┌─────────────┐
                        │    core     │  (loader-agnostic)
                        │  (Java lib) │
                        └──────┬──────┘
          ┌──────────────┬─────┴────────┬──────────────┐
          ▼              ▼              ▼              ▼
   ┌────────────┐ ┌────────────┐ ┌────────────┐ ┌────────────┐
   │   Fabric   │ │   Forge    │ │  NeoForge  │ │   Bukkit   │
   │  adapters  │ │  adapters  │ │  adapters  │ │  adapters  │
   └────────────┘ └────────────┘ └────────────┘ └────────────┘
    1.18.1–1.21.11  1.18.1–1.21.1  1.21.1,       1.18.1–1.21.11
                                    1.21.8–1.21.11
```

### Version Modules

- The root Gradle project contains `core` and the 1.21.1 Fabric/NeoForge adapters (`fabric/V1_21_1`, `neoforge/V1_21_1`).
- Every other Minecraft version is a standalone Gradle project under `fabric/`, `forge/` or `neoforge/`. It compiles the shared `core` sources directly (`srcDir '../../core/src/main/java'`) so the core classes are packaged into the adapter jar with no remapping step.
- `bukkit/` is a single standalone module for all supported versions (1.18.1–1.21.11), producing one `datahotload-bukkit.jar`. It compiles once against the Paper 1.18.1 API with Java 17 bytecode and handles version-specific server internals through reflection, so no per-version Bukkit modules are needed.
- `.github/build-matrix.json` lists each module with its JDK, optional toolchain JDK (`extraJava`), Gradle version and artifact glob; both CI (`build.yml`) and release (`release.yml`) consume the same matrix.
- Newer Minecraft versions impose newer toolchains: Fabric 1.21.8+ needs Fabric Loom 1.20.2 (Gradle 9.9.4 on JDK 25, compiling to Java 21), and Forge 1.20.1+ needs ForgeGradle 7's mavenizer (Gradle 9.8.2/9.9.4 on JDK 25). Older modules build with JDK 17/21 and Gradle 8.10 or earlier.

## Core Module Design

### Package Structure

```
com.slfftz.datahotload.core
├── common/
│   ├── DataHotloadConstants.java    # MOD_ID, channel names, version
│   ├── network/
│   │   ├── DataHotloadPayload.java  # Serializable error payload
│   │   └── NetworkHandler.java      # Interface for sending payloads
│   └── api/
│       ├── ErrorAnalyzer.java       # [TODO] Error analysis & translation
│       └── GuiRenderer.java         # [TODO] Client GUI rendering
├── client/
│   └── ClientEntryPoint.java        # Client-side lifecycle interface
└── server/
    ├── DatapackWatcher.java         # WatchService-based file monitor
    ├── DatapackReloader.java        # Interface for reload triggering
    └── ServerEntryPoint.java        # Server-side lifecycle interface
```

### Key Components

#### 1. DatapackWatcher
- Uses `java.nio.file.WatchService` to monitor `world/datapacks` directory and every subdirectory
- Detects CREATE, MODIFY, DELETE events on `.zip` files, on datapack folders (including files inside an unpacked pack), and on nested directories
- Ignores editor/OS artifacts (`*.tmp`, `*~`, `*.swp`, dotfiles) and loose files that are not datapacks
- Debounces rapid changes with a single scheduled executor (500ms) so a burst of file operations fires exactly one reload

#### 2. DatapackReloader (Interface)
- Implementations must provide the asynchronous entry point `reloadAllDatapacks()`; the blocking `reload()` is derived from it
- Loader-specific implementations call the vanilla reload API:
  - Fabric/Forge/NeoForge: `MinecraftServer#reloadResources(Collection<String>)`, chained so the future completes when the reload actually finished
  - Bukkit/Paper: no public reload API exists (`Bukkit#reloadData()` only reloads whitelist/ops/bans), so the vanilla path is invoked through reflection: locate the pack repository by type, rescan it, read the enabled ids (`getSelectedIds()` or Paper `DatapackManager#getEnabledPacks()`), then call `reloadResources(Collection)` or `reloadResources(Collection, Cause)`
- Returns a `ReloadResult` containing success status and any errors

Ordering matters: the pack repository is rescanned **before** the enabled ids are read. Reading the ids first and restoring them after the rescan (`setEnabledProfiles(old)`) silently drops a datapack that was just added - the reload then reports success while the new pack is still inactive.

#### 3. DataHotloadPayload
- Contains: error message, stack trace, datapack name, timestamp, severity
- Serialized as a simple byte buffer (length-prefixed strings) for cross-loader compatibility
- Channel ID: `slfftz:datahotload`

#### 4. NetworkHandler (Interface)
- `sendToPlayer(player, payload)` - send to specific player
- `sendToAllPlayers(payload)` - broadcast to all connected players
- Loader-specific implementations handle the actual network transport

## Loader Adapter Pattern

Each loader module implements three adapter layers:

1. **Main Class** - Loader entry point (ModInitializer / @Mod / JavaPlugin)
2. **Network Adapter** - Implements `NetworkHandler` using loader's networking API
3. **Reload Adapter** - Implements `DatapackReloader` using loader's server API

### Fabric Implementation
- `DataHotloadFabric` implements `ModInitializer` (common: payload registration + hook install)
- `DataHotloadFabricClient` implements `ClientModInitializer`
- `DataHotloadFabricServer` implements `DedicatedServerModInitializer`
- Server wiring lives in `FabricServerHooks.install()`, guarded so the main and the dedicated-server entry point do not both start a watcher (on a dedicated server both entry points run)
- Networking:
  - 1.18.1 / 1.19.4 / 1.20.1: `ServerPlayNetworking.registerGlobalReceiver(Identifier, PlayChannelHandler)` with `PacketByteBuf` and `ServerPlayNetworking.canSend`; the client announces the channel through `minecraft:register`
  - 1.20.6 / 1.21.1 / 1.21.8 / 1.21.10 / 1.21.11: `CustomPayload` + `PayloadTypeRegistry.playS2C().register(...)` and a `StreamCodec`/`PacketCodec`; the receiver is registered through `ServerPlayNetworking` / `ClientPlayNetworking`
- Reload: `MinecraftServer#reloadResources(Collection<String>)`; the world directory is resolved through `WorldLocator.resolveWorldDir(...)` because `MinecraftServer#getRunDirectory()` returns a `Path` on 1.18.1–1.21.1 and a `File` on 1.20.6+

### Forge Implementation
- `DataHotloadForge` with `@Mod` annotation; `DataHotloadForgeClient` handles the physical client
- Networking:
  - 1.18.1 / 1.19.4 / 1.20.1: `SimpleChannel` created with `NetworkRegistry.newSimpleChannel(..., acceptMissingOr(protocol), acceptMissingOr(protocol))` so a peer without the mod is accepted
  - 1.20.6 / 1.21.1: `ChannelBuilder.named(...).networkProtocolVersion(1).optional().payloadChannel().play().clientbound().addMain(Type, StreamCodec, handler).build()`; the handler runs `context.enqueueWork(...)` to reach the client thread
- Reload: `MinecraftServer#reloadResources(Collection<String>)` through `server.getPackRepository().reload()` + `getSelectedIds()` (the 1.20.6+ Forge line has no `getDataPackManager()`)
- Build: ForgeGradle 7 for 1.20.1+ (mavenizer needs JDK 25; 1.20.1 renames the reobfuscated jar with JDK 17 toolchain), ForgeGradle 5/6 for 1.18.1–1.19.4; `mods.toml` / `neoforge.mods.toml` carry per-version loader and Minecraft ranges

### NeoForge Implementation
- `DataHotloadNeoForge` with `@Mod` annotation
- Client side handled by `NeoForgeClient` (created only when `FMLEnvironment.dist == Dist.CLIENT`)
- Networking: `RegisterPayloadHandlersEvent` + `CustomPacketPayload`, registered through an **optional** registrar (see below)
- Reload: `MinecraftServer#reloadResources(Collection<String>)`
- 1.21.1 lives in the root project; 1.21.8 / 1.21.10 / 1.21.11 are standalone modules built with ModDevGradle 2.0.146

### Bukkit Implementation
- `DataHotloadBukkit` extends `JavaPlugin`
- Networking: Plugin Messaging Channel (`slfftz:datahotload`) via `Messenger`
- Reload: `PackRepository` rescan + `MinecraftServer#reloadResources(...)` through reflection, locating the repository by type and the reload method by signature so it works with both Mojang-mapped (Paper 1.20.5+) and Spigot-mapped (Paper 1.18.1–1.20.1) server builds; enabled pack ids come from `PackRepository#getSelectedIds()` or Paper's `DatapackManager#getEnabledPacks()`
- Paper 1.18.1–1.20.1 expose only `reloadResources(Collection, ServerResourcesReloadedEvent.Cause)`, so the reloader resolves the cause enum (`PLUGIN`) reflectively
- One module (`bukkit/`) and one jar (`datahotload-bukkit.jar`) cover every supported version (1.18.1–1.21.11): compiled once against the Paper 1.18.1 API with Java 17 bytecode and `api-version: '1.18'`; all version-specific differences are resolved reflectively at runtime
- The reload runs inline when the caller is already on the main thread; blocking on a task that needs that thread would deadlock `/datahotload reload`
- Note: Bukkit clients need the corresponding mod installed to receive payloads

## Cross-Loader Interoperability

The channel and its framing are the only contract between loaders:

- Channel id: `slfftz:datahotload` on every loader.
- Body: `DataHotloadPayload#encode()` (protocol version 1), prefixed with a VarInt byte length.
  Fabric, Forge, NeoForge and Bukkit all write exactly this frame, so any server can talk to any
  client mod and vice versa.

### Connection negotiation

| Side | Behaviour |
| --- | --- |
| Fabric client | No handshake. Announces its channels through `minecraft:register`, so a Fabric server's `ServerPlayNetworking#canSend` and Bukkit's listening-channel list both report the channel as supported. |
| Forge client (1.18.1–1.20.1) | `SimpleChannel` registered with `NetworkRegistry.acceptMissingOr(protocol)` on both version predicates, so a server that does not run the mod is accepted instead of failing the channel version check. |
| Forge client (1.20.6–1.21.1) | Uses `ChannelBuilder...optional()`; like NeoForge, the configuration-phase negotiation allows a non-Forge server and the client still joins. |
| NeoForge client | Runs the payload negotiation during the configuration phase. Connecting to a server that is not NeoForge negotiates against an empty channel list; if any registered payload is **not** optional, the client aborts with `neoforge.network.negotiation.failure.vanilla.server.not_supported` (the "server does not use NeoForge" disconnect). The same check runs on the server for non-NeoForge clients (`...vanilla.client.not_supported`). Registering the payload with `PayloadRegistrar#optional()` makes both directions succeed, and the client then announces its optional play channels via `minecraft:register`, which also lets a NeoForge server send to a Fabric client (ad-hoc channels) and lets a Fabric/Bukkit server see a NeoForge client as a listener. |
| NeoForge / Forge 1.20.6+ server | Sends through the loader's payload registry, which rejects any payload whose channel was neither negotiated nor announced as ad-hoc. A client without the channel therefore has to be skipped: `NeoForgeNetworkHandler` and `ForgeNetworkHandler` treat `UnsupportedOperationException` as "client cannot receive" instead of a failure. |
| Forge 1.18.1–1.20.1 server | `SimpleChannel#send` to a player without the channel is guarded per player and logged at debug level, so one incompatible client never aborts the broadcast to the others. |
| Bukkit server | Plain plugin messages; vanilla clients wrap unknown payload ids in `DiscardedPayload` and ignore them, modded clients decode them. |

### Client-only behaviour

Server-side wiring (watcher, reloader, broadcast) is installed only when a server instance
actually starts in the current JVM (`SERVER_STARTED` on Fabric, `ServerStartingEvent` on Forge
and NeoForge, `onEnable` on Bukkit). Joining someone else's server therefore leaves the mod in
client-only mode: only the payload receiver and `ClientEntryPoint` are active, and nothing is
sent to a server that does not run DataHotload.

### Constraints for client-to-server payloads (future error reporting)

- NeoForge blocks serverbound payloads on channels that were not negotiated:
  `NetworkRegistry#checkPacket` throws `UnsupportedOperationException` from
  `ClientCommonPacketListenerImpl#send`. A client must therefore check the negotiated setup
  (or catch the exception) before reporting anything, and the payload must be registered as
  optional.
- Fabric clients use `ClientPlayNetworking#canSend`.
- Bukkit servers need `registerIncomingPluginChannel` plus a `Messenger` listener; they only
  receive messages from clients that listen on the channel.
- Because the other side may not have the mod at all, any report has to be best effort: no
  retry loops, no disconnects, no error screens when the channel is absent.

## Data Flow

```
File Change → DatapackWatcher → ServerEntryPoint → DatapackReloader
                                                        │
                                                        ▼
                                                 ReloadResult (error?)
                                                        │
                                           ┌────────────┴────────────┐
                                           ▼                         ▼
                                      Success                  Error captured
                                           │                         │
                                      (log only)          NetworkHandler.sendToAll
                                                               │
                                                               ▼
                                                      DataHotloadPayload
                                                               │
                    ┌──────────────────────┬────────────────────┬──────────────────┐
                    ▼                      ▼                    ▼                  ▼
             Fabric Client         Forge Client        NeoForge Client    Bukkit Client
          (GUI TODO: render)    (GUI TODO: render)  (GUI TODO: render)  (mod required)
```

## Future Extension Points

### Error Analysis & Translation (`api/ErrorAnalyzer`)
- Parse stack traces to identify root cause
- Translate technical errors to user-friendly messages
- Support i18n

### Client GUI (`api/GuiRenderer`)
- In-game HUD notification
- Detailed error screen with stack trace viewer
- Copy-to-clipboard functionality
