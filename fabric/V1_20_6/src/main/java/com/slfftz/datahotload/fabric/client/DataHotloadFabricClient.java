package com.slfftz.datahotload.fabric.client;

import com.slfftz.datahotload.core.client.ClientEntryPoint;
import com.slfftz.datahotload.core.common.api.ErrorAnalyzer;
import com.slfftz.datahotload.fabric.DataHotloadFabric;
import com.slfftz.datahotload.fabric.network.DataHotloadPayloadS2C;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Client-side Fabric mod entry point.
 * <p>
 * Registers the global payload receiver for S2C packets and delegates received
 * data to the core {@link ClientEntryPoint}.
 * <p>
 * TODO: implement a real {@link com.slfftz.datahotload.core.common.api.GuiRenderer}
 * (HUD toast + error screen). Until then received errors are logged and kept in
 * {@link ClientEntryPoint#getHistory()}.
 */
public class DataHotloadFabricClient implements ClientModInitializer {

    private static ClientEntryPoint clientEntryPoint;

    @Override
    public void onInitializeClient() {
        clientEntryPoint = new ClientEntryPoint(null, ErrorAnalyzer.NOOP);

        ClientPlayNetworking.registerGlobalReceiver(
                DataHotloadPayloadS2C.ID,
                (payload, context) -> {
                    // Hop to the client thread before touching any game state.
                    context.client().execute(() -> clientEntryPoint.onPayloadReceived(payload.payload()));
                }
        );

        DataHotloadFabric.LOGGER.info("Fabric client entry point initialized");
    }

    /**
     * @return the client-side lifecycle manager (useful for GUI hooks)
     */
    public static ClientEntryPoint getClientEntryPoint() {
        return clientEntryPoint;
    }
}
