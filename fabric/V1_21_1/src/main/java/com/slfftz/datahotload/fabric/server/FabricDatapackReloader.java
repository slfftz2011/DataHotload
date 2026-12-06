package com.slfftz.datahotload.fabric.server;

import com.slfftz.datahotload.core.server.DatapackReloader;
import net.minecraft.server.MinecraftServer;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

/**
 * Fabric implementation of {@link DatapackReloader}.
 * <p>
 * The reload is submitted to the server thread, the pack repository is rescanned
 * first so newly added datapack folders become visible, and the previously
 * enabled pack selection is restored afterwards. The returned future completes
 * only when {@code reloadResources} has actually finished, so failures are
 * reported to clients instead of being swallowed.
 */
public class FabricDatapackReloader implements DatapackReloader {

    private final MinecraftServer server;

    public FabricDatapackReloader(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public CompletableFuture<Void> reloadAllDatapacks() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        MinecraftServer current = this.server;
        if (current == null) {
            future.completeExceptionally(new IllegalStateException("MinecraftServer is not available"));
            return future;
        }
        try {
            current.execute(() -> {
                try {
                    // Rescan first: scanPacks() re-reads the datapacks directory and rebuilds the
                    // selection, which is what makes newly dropped datapacks appear (and removed
                    // ones disappear). Reading the ids afterwards keeps that fresh selection -
                    // restoring a previously captured list would drop the new pack again.
                    current.getDataPackManager().scanPacks();
                    Collection<String> enabled = current.getDataPackManager().getEnabledIds();

                    current.reloadResources(enabled).whenComplete((v, t) -> {
                        if (t != null) {
                            future.completeExceptionally(t);
                        } else {
                            future.complete(null);
                        }
                    });
                } catch (Throwable t) {
                    future.completeExceptionally(t);
                }
            });
        } catch (Throwable t) {
            future.completeExceptionally(t);
        }
        return future;
    }

    @Override
    public boolean isAvailable() {
        return server != null && server.isRunning();
    }
}
