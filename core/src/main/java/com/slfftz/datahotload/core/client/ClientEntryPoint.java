package com.slfftz.datahotload.core.client;

import com.slfftz.datahotload.core.common.api.ErrorAnalyzer;
import com.slfftz.datahotload.core.common.api.GuiRenderer;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Client-side lifecycle manager.
 * <p>
 * Handles received payloads, runs the {@link ErrorAnalyzer} and hands the result
 * to the (currently logging-only) {@link GuiRenderer}. Loader-specific client
 * initializers create an instance and call
 * {@link #onPayloadReceived(DataHotloadPayload)} when a packet arrives.
 */
public class ClientEntryPoint {

    private static final Logger LOGGER = LoggerFactory.getLogger(ClientEntryPoint.class);

    /** Upper bound for the client-side history used by future GUI screens. */
    public static final int MAX_HISTORY = 50;

    private final GuiRenderer<?> guiRenderer;
    private final ErrorAnalyzer errorAnalyzer;

    private final Object historyLock = new Object();
    private final Deque<DataHotloadPayload> history = new ArrayDeque<>();

    public ClientEntryPoint(GuiRenderer<?> guiRenderer, ErrorAnalyzer errorAnalyzer) {
        this.guiRenderer = guiRenderer;
        this.errorAnalyzer = errorAnalyzer != null ? errorAnalyzer : ErrorAnalyzer.NOOP;
    }

    /**
     * Called when a DataHotload payload is received from the server.
     */
    public void onPayloadReceived(DataHotloadPayload payload) {
        if (payload == null) {
            LOGGER.warn("[DataHotload] Received null payload, ignoring");
            return;
        }

        ErrorAnalyzer.AnalysisResult analysis = null;
        try {
            analysis = errorAnalyzer.analyze(payload);
        } catch (RuntimeException e) {
            LOGGER.warn("[DataHotload] Error analyzer failed: {}", e.getMessage());
        }

        synchronized (historyLock) {
            history.addLast(payload);
            while (history.size() > MAX_HISTORY) {
                history.removeFirst();
            }
        }

        LOGGER.info("[DataHotload] Received datapack error from server: datapack={}, severity={}, message={}",
                payload.getDatapackName(), payload.getSeverity(), payload.getErrorMessage());
        if (analysis != null && analysis.translatedMessage() != null
                && !analysis.translatedMessage().equals(payload.getErrorMessage())) {
            LOGGER.info("[DataHotload] Analysis: {}", analysis.translatedMessage());
        }

        if (guiRenderer != null) {
            try {
                guiRenderer.onPayloadReceived(payload);
            } catch (RuntimeException e) {
                LOGGER.warn("[DataHotload] GUI renderer failed: {}", e.getMessage());
            }
        }
    }

    /**
     * @return the received payloads, oldest first
     */
    public List<DataHotloadPayload> getHistory() {
        synchronized (historyLock) {
            return new ArrayList<>(history);
        }
    }

    public GuiRenderer<?> getGuiRenderer() {
        return guiRenderer;
    }

    public ErrorAnalyzer getErrorAnalyzer() {
        return errorAnalyzer;
    }
}
