package com.slfftz.datahotload.core.client;

import com.slfftz.datahotload.core.common.api.ErrorAnalyzer;
import com.slfftz.datahotload.core.common.api.GuiRenderer;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientEntryPointTest {

    private static DataHotloadPayload payload(String message) {
        return new DataHotloadPayload(DataHotloadPayload.Severity.ERROR, "pack.zip", message, List.of());
    }

    @Test
    void runsAnalyzerAndForwardsToRenderer() {
        List<DataHotloadPayload> rendered = new ArrayList<>();
        GuiRenderer<Void> renderer = new GuiRenderer<>() {
            @Override
            public void showNotification(DataHotloadPayload payload) { }

            @Override
            public void openErrorScreen(DataHotloadPayload payload) { }

            @Override
            public void onPayloadReceived(DataHotloadPayload payload) {
                rendered.add(payload);
            }
        };
        ErrorAnalyzer analyzer = p -> new ErrorAnalyzer.AnalysisResult(
                "translated: " + p.getErrorMessage(), "root", "fix", "zh_cn");

        ClientEntryPoint entryPoint = new ClientEntryPoint(renderer, analyzer);
        entryPoint.onPayloadReceived(payload("bad recipe"));

        assertEquals(1, rendered.size());
        assertEquals("translated: bad recipe", entryPoint.getErrorAnalyzer().analyze(payload("bad recipe")).translatedMessage());
        assertEquals(1, entryPoint.getHistory().size());
    }

    @Test
    void historyIsBounded() {
        ClientEntryPoint entryPoint = new ClientEntryPoint(null, null);

        for (int i = 0; i < ClientEntryPoint.MAX_HISTORY + 10; i++) {
            entryPoint.onPayloadReceived(payload("error " + i));
        }

        assertEquals(ClientEntryPoint.MAX_HISTORY, entryPoint.getHistory().size());
    }

    @Test
    void nullPayloadIsIgnored() {
        ClientEntryPoint entryPoint = new ClientEntryPoint(null, ErrorAnalyzer.NOOP);

        entryPoint.onPayloadReceived(null);

        assertTrue(entryPoint.getHistory().isEmpty());
    }

    @Test
    void rendererFailureDoesNotBreakTheReceiver() {
        GuiRenderer<Void> broken = new GuiRenderer<>() {
            @Override
            public void showNotification(DataHotloadPayload payload) { }

            @Override
            public void openErrorScreen(DataHotloadPayload payload) { }

            @Override
            public void onPayloadReceived(DataHotloadPayload payload) {
                throw new IllegalStateException("renderer exploded");
            }
        };
        ClientEntryPoint entryPoint = new ClientEntryPoint(broken, null);

        entryPoint.onPayloadReceived(payload("bad recipe"));

        assertEquals(1, entryPoint.getHistory().size());
    }
}
