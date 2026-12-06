package com.slfftz.datahotload.core.server;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.core.common.network.NetworkHandler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletionException;

/**
 * Server-side lifecycle manager that ties together the datapack watcher,
 * reloader, and network handler.
 * <p>
 * Loader-specific server initializers create an instance and call {@link #start()};
 * the entry point then handles reload triggering and error broadcasting.
 * <p>
 * The reload completion callback runs on the loader's server thread, while
 * {@link #getErrorHistory()} may be read from a command thread, so the error
 * history is guarded and bounded.
 *
 * @param <P> the loader-specific player type
 */
public class ServerEntryPoint<P> {

    private static final Logger LOGGER = LoggerFactory.getLogger(ServerEntryPoint.class);

    /** Upper bound for the in-memory error history. */
    public static final int MAX_ERROR_HISTORY = 50;

    private final DatapackWatcher watcher;
    private final DatapackReloader reloader;
    private final NetworkHandler<P> networkHandler;

    private final Object historyLock = new Object();
    private final Deque<DataHotloadPayload> errorHistory = new ArrayDeque<>();

    public ServerEntryPoint(Path worldDir, DatapackReloader reloader, NetworkHandler<P> networkHandler) {
        this.reloader = reloader;
        this.networkHandler = networkHandler;
        this.watcher = new DatapackWatcher(worldDir.resolve(DataHotloadConstants.DATAPACKS_DIR),
                this::onDatapackChanged);
    }

    /**
     * Start the server-side components (watcher + network registration).
     */
    public void start() {
        try {
            networkHandler.register();
            watcher.start();
            LOGGER.info("[DataHotload] Server entry point started");
        } catch (Exception e) {
            LOGGER.error("[DataHotload] Failed to start server entry point", e);
        }
    }

    /**
     * Stop the server-side components.
     */
    public void stop() {
        watcher.close();
        LOGGER.info("[DataHotload] Server entry point stopped");
    }

    /**
     * Called by the watcher when a datapack change is detected (after debounce).
     */
    private void onDatapackChanged(String datapackName) {
        if (!reloader.isAvailable()) {
            LOGGER.warn("[DataHotload] Datapack change detected in {} but the reloader is not available", datapackName);
            return;
        }
        LOGGER.info("[DataHotload] Datapack change detected: {}, triggering reload...", datapackName);

        long start = System.currentTimeMillis();
        try {
            reloader.reloadAllDatapacks().whenComplete((v, t) -> {
                long duration = System.currentTimeMillis() - start;
                if (t == null) {
                    LOGGER.info("[DataHotload] Reload succeeded in {} ms", duration);
                    return;
                }
                Throwable cause = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
                LOGGER.error("[DataHotload] Reload failed after " + duration + " ms", cause);
                broadcastError(ReloadResult.failure(datapackName, cause, duration));
            });
        } catch (Exception e) {
            LOGGER.error("[DataHotload] Failed to start reload", e);
            broadcastError(ReloadResult.failure(datapackName, e, System.currentTimeMillis() - start));
        }
    }

    /**
     * Manually trigger a reload (e.g. via command) and broadcast failures to clients.
     */
    public ReloadResult triggerReload() {
        ReloadResult result = reloader.reload();
        if (!result.isSuccess()) {
            broadcastError(result);
        }
        return result;
    }

    private void broadcastError(ReloadResult result) {
        DataHotloadPayload payload = new DataHotloadPayload(
                DataHotloadPayload.Severity.ERROR,
                result.getDatapackName() != null ? result.getDatapackName() : watcher.getLastChangedName(),
                result.getErrorMessage() != null ? result.getErrorMessage() : "Unknown reload error",
                result.getStackTrace() != null ? result.getStackTrace() : new ArrayList<>()
        );

        synchronized (historyLock) {
            errorHistory.addLast(payload);
            while (errorHistory.size() > MAX_ERROR_HISTORY) {
                errorHistory.removeFirst();
            }
        }

        try {
            networkHandler.sendToAllPlayers(payload);
        } catch (Exception e) {
            LOGGER.warn("[DataHotload] Failed to broadcast error payload: {}", e.getMessage());
        }
    }

    public List<DataHotloadPayload> getErrorHistory() {
        synchronized (historyLock) {
            return new ArrayList<>(errorHistory);
        }
    }

    public DatapackWatcher getWatcher() {
        return watcher;
    }

    public DatapackReloader getReloader() {
        return reloader;
    }
}
