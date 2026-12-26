package com.slfftz.datahotload.forge;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.server.ServerEntryPoint;
import com.slfftz.datahotload.forge.client.DataHotloadForgeClient;
import com.slfftz.datahotload.forge.network.ForgeNetworkHandler;
import com.slfftz.datahotload.forge.server.ForgeDatapackReloader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

@Mod(DataHotloadConstants.MOD_ID)
public class DataHotloadForge {

    public static final Logger LOGGER = LoggerFactory.getLogger(DataHotloadConstants.MOD_NAME);

    private ServerEntryPoint<net.minecraft.server.level.ServerPlayer> serverEntryPoint;

    public DataHotloadForge() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener(this::onCommonSetup);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarting);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            DataHotloadForgeClient.init();
        }
        LOGGER.info("[DataHotload] Forge mod constructed (version {})", DataHotloadConstants.VERSION);
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        ForgeNetworkHandler.init();
        LOGGER.info("[DataHotload] Registered optional Forge channel on {}", DataHotloadConstants.CHANNEL_ID);
    }

    private void onServerStarting(ServerStartingEvent event) {
        stopEntryPoint();
        MinecraftServer server = event.getServer();
        Path worldDir = server.getWorldPath(LevelResource.ROOT);
        ForgeNetworkHandler handler = new ForgeNetworkHandler();
        ForgeDatapackReloader reloader = new ForgeDatapackReloader(server);
        serverEntryPoint = new ServerEntryPoint<>(worldDir, reloader, handler);
        serverEntryPoint.start();
        LOGGER.info("[DataHotload] Forge server entry point started for world: {}", worldDir);
    }

    private void onServerStopped(ServerStoppedEvent event) {
        stopEntryPoint();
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

    public ServerEntryPoint<net.minecraft.server.level.ServerPlayer> getServerEntryPoint() {
        return serverEntryPoint;
    }
}
