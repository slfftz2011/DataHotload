package com.slfftz.datahotload.core.server;

import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.core.common.network.NetworkHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerEntryPointTest {

    @TempDir
    Path worldDir;

    private static final class RecordingNetworkHandler implements NetworkHandler<String> {
        final List<DataHotloadPayload> sent = new ArrayList<>();
        int registrations;

        @Override
        public void sendToPlayer(String player, DataHotloadPayload payload) {
            sent.add(payload);
        }

        @Override
        public void sendToAllPlayers(DataHotloadPayload payload) {
            sent.add(payload);
        }

        @Override
        public void register() {
            registrations++;
        }
    }

    private static final class FakeReloader implements DatapackReloader {
        final AtomicInteger calls = new AtomicInteger();
        final boolean fail;
        final boolean available;

        FakeReloader(boolean fail, boolean available) {
            this.fail = fail;
            this.available = available;
        }

        @Override
        public CompletableFuture<Void> reloadAllDatapacks() {
            calls.incrementAndGet();
            CompletableFuture<Void> future = new CompletableFuture<>();
            if (fail) {
                future.completeExceptionally(new IllegalStateException("pack exploded"));
            } else {
                future.complete(null);
            }
            return future;
        }

        @Override
        public ReloadResult reload() {
            calls.incrementAndGet();
            return fail
                    ? ReloadResult.failure("pack.zip", new IllegalStateException("pack exploded"), 1)
                    : ReloadResult.success("pack.zip", 1);
        }

        @Override
        public boolean isAvailable() {
            return available;
        }
    }

    @Test
    void successfulManualReloadDoesNotBroadcastErrors() {
        RecordingNetworkHandler network = new RecordingNetworkHandler();
        ServerEntryPoint<String> entryPoint = new ServerEntryPoint<>(worldDir, new FakeReloader(false, true), network);

        ReloadResult result = entryPoint.triggerReload();

        assertTrue(result.isSuccess());
        assertTrue(network.sent.isEmpty());
        assertTrue(entryPoint.getErrorHistory().isEmpty());
    }

    @Test
    void failedManualReloadIsBroadcastAndStored() {
        RecordingNetworkHandler network = new RecordingNetworkHandler();
        ServerEntryPoint<String> entryPoint = new ServerEntryPoint<>(worldDir, new FakeReloader(true, true), network);

        ReloadResult result = entryPoint.triggerReload();

        assertFalse(result.isSuccess());
        assertEquals(1, network.sent.size());
        assertEquals(1, entryPoint.getErrorHistory().size());
        assertEquals(DataHotloadPayload.Severity.ERROR, network.sent.get(0).getSeverity());
        assertEquals("pack exploded", network.sent.get(0).getErrorMessage());
    }

    @Test
    void errorHistoryIsBounded() {
        RecordingNetworkHandler network = new RecordingNetworkHandler();
        ServerEntryPoint<String> entryPoint = new ServerEntryPoint<>(worldDir, new FakeReloader(true, true), network);

        for (int i = 0; i < ServerEntryPoint.MAX_ERROR_HISTORY + 20; i++) {
            entryPoint.triggerReload();
        }

        assertEquals(ServerEntryPoint.MAX_ERROR_HISTORY, entryPoint.getErrorHistory().size());
    }

    @Test
    void startRegistersNetworkHandlerAndWatcherResolvesDatapacksDir() throws Exception {
        RecordingNetworkHandler network = new RecordingNetworkHandler();
        ServerEntryPoint<String> entryPoint = new ServerEntryPoint<>(worldDir, new FakeReloader(false, true), network);

        entryPoint.start();
        try {
            assertEquals(1, network.registrations);
            assertTrue(entryPoint.getWatcher().isRunning());
            assertTrue(java.nio.file.Files.isDirectory(worldDir.resolve("datapacks")));
        } finally {
            entryPoint.stop();
        }
        assertFalse(entryPoint.getWatcher().isRunning());
    }

    @Test
    void watcherChangeTriggersReloadAndBroadcastsFailure() throws Exception {
        RecordingNetworkHandler network = new RecordingNetworkHandler();
        FakeReloader reloader = new FakeReloader(true, true);
        ServerEntryPoint<String> entryPoint = new ServerEntryPoint<>(worldDir, reloader, network);
        entryPoint.start();
        try {
            java.nio.file.Files.writeString(worldDir.resolve("datapacks").resolve("broken.zip"), "data");

            long deadline = System.currentTimeMillis() + 5000;
            while (network.sent.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }

            assertEquals(1, reloader.calls.get());
            assertEquals(1, network.sent.size());
        } finally {
            entryPoint.stop();
        }
    }
}
