# Architecture Design

## Overview

DataHotload uses a **client-server separated, loader-agnostic core** architecture. The `core` module contains all business logic independent of any mod loader, while each loader module provides thin adapter layers that bridge core APIs to loader-specific mechanisms.

## Module Dependency Graph

```
                    ┌─────────────┐
                    │    core     │  (loader-agnostic)
                    │  (Java lib) │
                    └──────┬──────┘
           ┌───────────────┼───────────────┐
           ▼               ▼               ▼
    ┌────────────┐  ┌────────────┐  ┌────────────┐
    │   Fabric   │  │  NeoForge  │  │   Bukkit   │
    │  V1_21_1   │  │  V1_21_1   │  │  V1_21_1   │
    └────────────┘  └────────────┘  └────────────┘
```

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
  - Fabric/NeoForge: `MinecraftServer#reloadResources(Collection<String>)`, chained so the future completes when the reload actually finished
  - Bukkit/Paper: no API exists (`Bukkit#reloadData()` only reloads whitelist/ops/bans), so the vanilla path is invoked through NMS reflection: `getPackRepository()` → `reload()` → `getSelectedIds()` → `reloadResources(Collection)`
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
- Networking: `ServerPlayNetworking` + `PayloadTypeRegistry` (1.20.2+ style)
- Reload: `MinecraftServer#reloadResources(Collection<String>)`

### NeoForge Implementation
- `DataHotloadNeoForge` with `@Mod` annotation
- Client side handled by `NeoForgeClient` (created only when `FMLEnvironment.dist == Dist.CLIENT`)
- Networking: `RegisterPayloadHandlersEvent` + `CustomPacketPayload`, registered through an **optional** registrar (see below)
- Reload: `MinecraftServer#reloadResources(Collection<String>)`

### Bukkit Implementation
- `DataHotloadBukkit` extends `JavaPlugin`
- Networking: Plugin Messaging Channel (`slfftz:datahotload`) via `Messenger`
- Reload: NMS reflection (`getPackRepository()` → `reload()` → `getSelectedIds()` → `reloadResources(Collection)`) - neither Bukkit nor Paper exposes a datapack reload API
- The reload runs inline when the caller is already on the main thread; blocking on a task that needs that thread would deadlock `/datahotload reload`
- Note: Bukkit clients need the corresponding mod installed to receive payloads

## Cross-Loader Interoperability

The channel and its framing are the only contract between loaders:

- Channel id: `slfftz:datahotload` on every loader.
- Body: `DataHotloadPayload#encode()` (protocol version 1), prefixed with a VarInt byte length.
  Fabric, NeoForge and Bukkit all write exactly this frame, so any server can talk to any
  client mod and vice versa.

### Connection negotiation

| Side | Behaviour |
| --- | --- |
| Fabric client | No handshake. Announces its channels through `minecraft:register`, so a Fabric server's `ServerPlayNetworking#canSend` and Bukkit's listening-channel list both report the channel as supported. |
| NeoForge client | Runs the payload negotiation during the configuration phase. Connecting to a server that is not NeoForge negotiates against an empty channel list; if any registered payload is **not** optional, the client aborts with `neoforge.network.negotiation.failure.vanilla.server.not_supported` (the "server does not use NeoForge" disconnect). The same check runs on the server for non-NeoForge clients (`...vanilla.client.not_supported`). Registering the payload with `PayloadRegistrar#optional()` makes both directions succeed, and the client then announces its optional play channels via `minecraft:register`, which also lets a NeoForge server send to a Fabric client (ad-hoc channels) and lets a Fabric/Bukkit server see a NeoForge client as a listener. |
| NeoForge server | Sends through `NetworkRegistry#checkPacket`, which rejects any payload whose channel was neither negotiated nor announced as ad-hoc. A client without the channel therefore has to be skipped: `NeoForgeNetworkHandler` treats `UnsupportedOperationException` as "client cannot receive" instead of a failure. |
| Bukkit server | Plain plugin messages; vanilla clients wrap unknown payload ids in `DiscardedPayload` and ignore them, modded clients decode them. |

### Client-only behaviour

Server-side wiring (watcher, reloader, broadcast) is installed only when a server instance
actually starts in the current JVM (`SERVER_STARTED` on Fabric, `ServerStartingEvent` on
NeoForge, `onEnable` on Bukkit). Joining someone else's server therefore leaves the mod in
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
                    ┌──────────────────────────────────────────┼──────────────────┐
                    ▼                                          ▼                  ▼
             Fabric Client                              NeoForge Client    Bukkit Client
          (GUI TODO: render)                          (GUI TODO: render)  (mod required)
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

### Forge Support
- Directory structure already in place (`forge/V1_21_1/`)
- Will use `@Mod` + `SimpleChannel` / `EventNetty` networking
- Target: Forge 1.21.1 (or latest compatible)
