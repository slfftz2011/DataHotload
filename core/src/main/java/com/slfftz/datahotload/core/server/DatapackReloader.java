package com.slfftz.datahotload.core.server;

import java.util.concurrent.CompletableFuture;

/**
 * Loader-agnostic interface for triggering a datapack reload.
 * <p>
 * Implementations must provide the asynchronous entry point
 * {@link #reloadAllDatapacks()}; {@link #reload()} is a blocking convenience
 * wrapper derived from it.
 * <p>
 * The blocking call must never be performed on the thread that the reload itself
 * is scheduled on (the server main thread) or it deadlocks. Implementations that
 * schedule work on the server thread should therefore also override
 * {@link #reload()} and run inline when already on that thread.
 */
public interface DatapackReloader {

    /**
     * Asynchronous API: trigger a reload and return a future that completes when the
     * reload has actually finished (not merely been submitted).
     */
    CompletableFuture<Void> reloadAllDatapacks();

    /**
     * Blocking API returning a {@link ReloadResult}.
     * <p>
     * Implementations that are safe to call from the server thread should override
     * this to avoid blocking on a future that can only be completed by that thread.
     */
    default ReloadResult reload() {
        long start = System.currentTimeMillis();
        try {
            reloadAllDatapacks().join();
            return ReloadResult.success(null, System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            // join() wraps failures in CompletionException
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            return ReloadResult.failure(null, cause, System.currentTimeMillis() - start);
        }
    }

    /**
     * Whether the reloader is currently able to run on this server instance.
     */
    boolean isAvailable();
}
