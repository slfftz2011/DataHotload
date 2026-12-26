package com.slfftz.datahotload.forge.client;

import com.mojang.logging.LogUtils;
import com.slfftz.datahotload.core.client.ClientEntryPoint;
import com.slfftz.datahotload.core.common.api.ErrorAnalyzer;
import com.slfftz.datahotload.core.common.api.GuiRenderer;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.forge.network.ForgePayload;
import org.slf4j.Logger;

public class ForgeClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static ForgeClient INSTANCE;

    private final ClientEntryPoint clientEntryPoint;

    private ForgeClient() {
        GuiRenderer<?> guiRenderer = new GuiRenderer<Object>() {
            @Override
            public void showNotification(DataHotloadPayload payload) {
                LOGGER.info("[DataHotload-Client] Notification: {}", payload.getErrorMessage());
            }

            @Override
            public void openErrorScreen(DataHotloadPayload payload) {
                LOGGER.info("[DataHotload-Client] Error screen (TODO): {}", payload.getErrorMessage());
            }

            @Override
            public void onPayloadReceived(DataHotloadPayload payload) {
                showNotification(payload);
            }
        };
        this.clientEntryPoint = new ClientEntryPoint(guiRenderer, ErrorAnalyzer.NOOP);
    }

    public static synchronized ForgeClient getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new ForgeClient();
        }
        return INSTANCE;
    }

    public void onPayloadReceived(ForgePayload wrapped) {
        clientEntryPoint.onPayloadReceived(wrapped.inner());
    }

    public ClientEntryPoint getClientEntryPoint() {
        return clientEntryPoint;
    }
}
