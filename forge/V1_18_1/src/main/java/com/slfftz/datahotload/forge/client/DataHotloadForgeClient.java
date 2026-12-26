package com.slfftz.datahotload.forge.client;

import com.slfftz.datahotload.core.client.ClientEntryPoint;
import com.slfftz.datahotload.core.common.api.ErrorAnalyzer;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.forge.DataHotloadForge;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

public final class DataHotloadForgeClient {

    private static ClientEntryPoint clientEntryPoint;

    public static void init() {
        FMLJavaModLoadingContext.get().getModEventBus().addListener(DataHotloadForgeClient::onClientSetup);
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        clientEntryPoint = new ClientEntryPoint(null, ErrorAnalyzer.NOOP);
        DataHotloadForge.LOGGER.info("Forge client entry point initialized");
    }

    public static void onPayloadReceived(DataHotloadPayload payload) {
        ClientEntryPoint entry = clientEntryPoint;
        if (entry != null) {
            entry.onPayloadReceived(payload);
        }
    }

    public static ClientEntryPoint getClientEntryPoint() {
        return clientEntryPoint;
    }
}
