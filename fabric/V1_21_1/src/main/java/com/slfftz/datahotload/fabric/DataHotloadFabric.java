package com.slfftz.datahotload.fabric;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.fabric.network.DataHotloadPayloadS2C;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main Fabric mod entry point (runs on both client and server).
 * <p>
 * Registers the S2C payload type codec and installs the (idempotent) server
 * lifecycle hooks. On a dedicated server this class and
 * {@code DataHotloadFabricServer} both run, so the hook installation must be
 * guarded - otherwise two watchers would reload every change twice.
 */
public class DataHotloadFabric implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger(DataHotloadConstants.MOD_NAME);

    @Override
    public void onInitialize() {
        // Register the S2C payload type so the client can decode incoming packets.
        // Must happen on both physical sides before any payload is sent.
        try {
            PayloadTypeRegistry.playS2C().register(DataHotloadPayloadS2C.ID, DataHotloadPayloadS2C.CODEC);
            LOGGER.info("Registered S2C payload codec for {}", DataHotloadConstants.CHANNEL_ID);
        } catch (IllegalArgumentException e) {
            // Already registered (e.g. a second initializer pass) - not fatal.
            LOGGER.warn("S2C payload codec already registered: {}", e.getMessage());
        }

        // Covers the integrated (singleplayer/LAN) server; the dedicated server
        // initializer calls the same guarded method.
        FabricServerHooks.install();

        LOGGER.info("Fabric main entry point initialized (version {})", DataHotloadConstants.VERSION);
    }
}
