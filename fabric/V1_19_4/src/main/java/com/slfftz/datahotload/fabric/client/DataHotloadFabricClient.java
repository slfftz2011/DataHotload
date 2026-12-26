package com.slfftz.datahotload.fabric.client;

import com.slfftz.datahotload.core.client.ClientEntryPoint;
import com.slfftz.datahotload.core.common.api.ErrorAnalyzer;
import com.slfftz.datahotload.fabric.DataHotloadFabric;
import com.slfftz.datahotload.fabric.network.FabricNetworkHandler;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public class DataHotloadFabricClient implements ClientModInitializer {

    private static ClientEntryPoint clientEntryPoint;

    @Override
    public void onInitializeClient() {
        clientEntryPoint = new ClientEntryPoint(null, ErrorAnalyzer.NOOP);
        ClientPlayNetworking.registerGlobalReceiver(FabricNetworkHandler.CHANNEL,
                (client, handler, buf, responseSender) -> {
                    com.slfftz.datahotload.core.common.network.DataHotloadPayload payload;
                    try {
                        payload = FabricNetworkHandler.readPayload(buf);
                    } catch (RuntimeException e) {
                        DataHotloadFabric.LOGGER.warn("Malformed DataHotload payload: {}", e.getMessage());
                        return;
                    }
                    final com.slfftz.datahotload.core.common.network.DataHotloadPayload received = payload;
                    client.execute(() -> clientEntryPoint.onPayloadReceived(received));
                });
        DataHotloadFabric.LOGGER.info("Fabric client entry point initialized");
    }

    public static ClientEntryPoint getClientEntryPoint() {
        return clientEntryPoint;
    }
}
