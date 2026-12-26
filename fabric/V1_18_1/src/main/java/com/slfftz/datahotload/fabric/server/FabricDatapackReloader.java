package com.slfftz.datahotload.fabric.server;

import com.slfftz.datahotload.core.server.DatapackReloader;
import net.minecraft.server.MinecraftServer;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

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
                    current.getDataPackManager().scanPacks();
                    Collection<String> enabled = current.getDataPackManager().getEnabledNames();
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
