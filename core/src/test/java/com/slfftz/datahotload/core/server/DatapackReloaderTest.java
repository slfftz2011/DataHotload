package com.slfftz.datahotload.core.server;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatapackReloaderTest {

    /** Only implements the asynchronous entry point, like every loader adapter does. */
    private static final class AsyncOnlyReloader implements DatapackReloader {
        final AtomicInteger calls = new AtomicInteger();
        final boolean fail;

        AsyncOnlyReloader(boolean fail) {
            this.fail = fail;
        }

        @Override
        public CompletableFuture<Void> reloadAllDatapacks() {
            calls.incrementAndGet();
            CompletableFuture<Void> future = new CompletableFuture<>();
            if (fail) {
                future.completeExceptionally(new IllegalStateException("boom"));
            } else {
                future.complete(null);
            }
            return future;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }
    }

    @Test
    void defaultReloadBridgesToTheAsyncImplementation() {
        AsyncOnlyReloader reloader = new AsyncOnlyReloader(false);

        ReloadResult result = reloader.reload();

        assertTrue(result.isSuccess());
        assertEquals(1, reloader.calls.get());
    }

    @Test
    void defaultReloadPropagatesFailuresWithoutRecursion() {
        AsyncOnlyReloader reloader = new AsyncOnlyReloader(true);

        ReloadResult result = reloader.reload();

        assertFalse(result.isSuccess());
        assertEquals(1, reloader.calls.get());
        assertNotNull(result.getErrorMessage());
        assertEquals("boom", result.getErrorMessage());
        assertFalse(result.getStackTrace().isEmpty());
    }
}
