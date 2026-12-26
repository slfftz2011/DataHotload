package com.slfftz.datahotload.neoforge;

import com.mojang.logging.LogUtils;
import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.server.ServerEntryPoint;
import com.slfftz.datahotload.neoforge.client.NeoForgeClient;
import com.slfftz.datahotload.neoforge.network.NeoForgeNetworkHandler;
import com.slfftz.datahotload.neoforge.network.NeoForgePayload;
import com.slfftz.datahotload.neoforge.server.NeoForgeDatapackReloader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import org.slf4j.Logger;

import java.nio.file.Path;

/**
 * NeoForge mod main class. Registers the S2C payload with the NeoForge
 * networking system on the mod event bus, and wires the core
 * {@link ServerEntryPoint} on the game event bus.
 */
@Mod("datahotload")
public class DataHotloadNeoForge {

    private static final Logger LOGGER = LogUtils.getLogger();

    private MinecraftServer minecraftServer;
    private ServerEntryPoint<ServerPlayer> serverEntryPoint;
    private NeoForgeNetworkHandler networkHandler;
    private NeoForgeDatapackReloader reloader;

    public DataHotloadNeoForge(IEventBus modEventBus) {
        // Register the S2C payload type + codec + client handler on the mod event bus
        modEventBus.addListener(this::registerPayloads);

        // Register lifecycle listeners on the NeoForge game event bus
        NeoForge.EVENT_BUS.addListener(this::onServerStarting);
        NeoForge.EVENT_BUS.addListener(this::onServerStopped);

        // Client-only initialization
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            initializeClient();
        }

        LOGGER.info("[DataHotload] NeoForge mod constructed (version {})", DataHotloadConstants.VERSION);
    }

    private void onServerStarting(ServerStartingEvent event) {
        // An integrated server can be started more than once per JVM.
        stopEntryPoint();

        this.minecraftServer = event.getServer();
        Path worldDir = minecraftServer.getWorldPath(LevelResource.ROOT);

        this.reloader = new NeoForgeDatapackReloader(minecraftServer);
        this.networkHandler = new NeoForgeNetworkHandler(minecraftServer);

        serverEntryPoint = new ServerEntryPoint<>(worldDir, reloader, networkHandler);
        serverEntryPoint.start();

        LOGGER.info("[DataHotload] NeoForge server entry point started for world: {}", worldDir);
    }

    /**
     * Registers the {@link NeoForgePayload} with NeoForge's networking system
     * (equivalent to Fabric's {@code PayloadTypeRegistry.playS2C().register}).
     * The handler is only invoked on the physical client for S2C packets.
     */
    private void registerPayloads(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar(String.valueOf(DataHotloadConstants.PROTOCOL_VERSION))
                .optional();
        registrar.playToClient(
                NeoForgePayload.TYPE,
                NeoForgePayload.STREAM_CODEC,
                this::handleClientPayload
        );
        LOGGER.info("[DataHotload] Registered optional NeoForge S2C payload on {}", DataHotloadConstants.CHANNEL_ID);
    }

    /**
     * Client-side payload handler: forwards the received payload to
     * {@link NeoForgeClient} on the client (render) thread.
     */
    private void handleClientPayload(NeoForgePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> NeoForgeClient.getInstance().onPayloadReceived(payload));
    }

    private void onServerStopped(ServerStoppedEvent event) {
        stopEntryPoint();
        minecraftServer = null;
        LOGGER.info("[DataHotload] NeoForge server entry point stopped");
    }

    private void stopEntryPoint() {
        if (serverEntryPoint != null) {
            try {
                serverEntryPoint.stop();
            } catch (RuntimeException e) {
                LOGGER.warn("[DataHotload] Error while stopping the watcher: {}", e.getMessage());
            } finally {
                serverEntryPoint = null;
            }
        }
    }

    private void initializeClient() {
        NeoForgeClient.getInstance();
        LOGGER.info("[DataHotload] NeoForge client initialized");
    }

    public ServerEntryPoint<ServerPlayer> getServerEntryPoint() {
        return serverEntryPoint;
    }

    public MinecraftServer getMinecraftServer() {
        return minecraftServer;
    }

    public NeoForgeDatapackReloader getReloader() {
        return reloader;
    }
}
