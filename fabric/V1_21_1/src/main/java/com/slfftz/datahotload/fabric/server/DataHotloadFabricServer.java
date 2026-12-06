package com.slfftz.datahotload.fabric.server;

import com.slfftz.datahotload.core.server.ServerEntryPoint;
import com.slfftz.datahotload.fabric.DataHotloadFabric;
import com.slfftz.datahotload.fabric.FabricServerHooks;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Dedicated server-side Fabric mod entry point.
 * <p>
 * All wiring lives in {@link FabricServerHooks}; this initializer only makes sure
 * the hooks are installed on a dedicated server. Installation is idempotent, so
 * having both the main and the dedicated-server entry point run no longer creates
 * two watchers that reload every change twice.
 */
public class DataHotloadFabricServer implements DedicatedServerModInitializer {

    @Override
    public void onInitializeServer() {
        FabricServerHooks.install();
        DataHotloadFabric.LOGGER.info("Fabric dedicated server entry point initialized");
    }

    /**
     * @return the core server entry point (available after {@code SERVER_STARTED})
     */
    public ServerEntryPoint<ServerPlayerEntity> getServerEntryPoint() {
        return FabricServerHooks.getServerEntryPoint();
    }
}
