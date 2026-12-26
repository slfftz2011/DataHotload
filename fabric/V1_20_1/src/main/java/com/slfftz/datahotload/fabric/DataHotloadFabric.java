package com.slfftz.datahotload.fabric;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.fabric.network.FabricNetworkHandler;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DataHotloadFabric implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger(DataHotloadConstants.MOD_NAME);

    @Override
    public void onInitialize() {
        FabricNetworkHandler.registerChannel();
        FabricServerHooks.install();
        LOGGER.info("Fabric main entry point initialized (version {})", DataHotloadConstants.VERSION);
    }
}
