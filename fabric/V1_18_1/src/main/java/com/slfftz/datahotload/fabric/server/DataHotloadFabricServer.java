package com.slfftz.datahotload.fabric.server;

import com.slfftz.datahotload.fabric.DataHotloadFabric;
import com.slfftz.datahotload.fabric.FabricServerHooks;
import net.fabricmc.api.DedicatedServerModInitializer;

public class DataHotloadFabricServer implements DedicatedServerModInitializer {

    @Override
    public void onInitializeServer() {
        FabricServerHooks.install();
        DataHotloadFabric.LOGGER.info("Fabric dedicated server entry point initialized");
    }
}
