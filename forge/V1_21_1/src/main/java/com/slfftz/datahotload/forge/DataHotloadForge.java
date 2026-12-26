package com.slfftz.datahotload.forge;

import com.mojang.logging.LogUtils;
import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.server.ServerEntryPoint;
import com.slfftz.datahotload.forge.client.ForgeClient;
import com.slfftz.datahotload.forge.network.ForgeNetworkHandler;
import com.slfftz.datahotload.forge.network.ForgePayload;
import com.slfftz.datahotload.forge.server.ForgeDatapackReloader;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.ChannelBuilder;
import org.slf4j.Logger;

import java.nio.file.Path;

@Mod(DataHotloadConstants.MOD_ID)
public class DataHotloadForge {

    private static final Logger LOGGER = LogUtils.getLogger();

    private MinecraftServer minecraftServer;
    private ServerEntryPoint<ServerPlayer> serverEntryPoint;

    public DataHotloadForge(IEventBus modEventBus) {
        registerPayloads();
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarting);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            ForgeClient.getInstance();
            LOGGER.info("[DataHotload] Forge client initialized");
        }

        LOGGER.info("[DataHotload] Forge mod constructed (version {})", DataHotloadConstants.VERSION);
    }

    private void registerPayloads() {
        ChannelBuilder.named(ResourceLocation.fromNamespaceAndPath(
                        DataHotloadConstants.CHANNEL_NAMESPACE, DataHotloadConstants.CHANNEL_PATH))
                .networkProtocolVersion(DataHotloadConstants.PROTOCOL_VERSION)
                .optional()
                .payloadChannel()
                .play()
                .clientbound()
                .addMain(ForgePayload.TYPE, ForgePayload.STREAM_CODEC, this::handleClientPayload)
                .build();
        LOGGER.info("[DataHotload] Registered optional Forge S2C payload on {}", DataHotloadConstants.CHANNEL_ID);
    }

    private void handleClientPayload(ForgePayload payload, CustomPayloadEvent.Context context) {
        context.enqueueWork(() -> ForgeClient.getInstance().onPayloadReceived(payload));
    }

    private void onServerStarting(ServerStartingEvent event) {
        stopEntryPoint();

        this.minecraftServer = event.getServer();
        Path worldDir = minecraftServer.getWorldPath(LevelResource.ROOT);

        ForgeDatapackReloader reloader = new ForgeDatapackReloader(minecraftServer);
        ForgeNetworkHandler networkHandler = new ForgeNetworkHandler(minecraftServer);

        serverEntryPoint = new ServerEntryPoint<>(worldDir, reloader, networkHandler);
        serverEntryPoint.start();

        LOGGER.info("[DataHotload] Forge server entry point started for world: {}", worldDir);
    }

    private void onServerStopped(ServerStoppedEvent event) {
        stopEntryPoint();
        minecraftServer = null;
        LOGGER.info("[DataHotload] Forge server entry point stopped");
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

    public ServerEntryPoint<ServerPlayer> getServerEntryPoint() {
        return serverEntryPoint;
    }

    public MinecraftServer getMinecraftServer() {
        return minecraftServer;
    }
}
