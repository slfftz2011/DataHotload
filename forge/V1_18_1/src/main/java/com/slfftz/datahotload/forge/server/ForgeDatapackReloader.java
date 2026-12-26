package com.slfftz.datahotload.forge.server;

import com.slfftz.datahotload.core.server.DatapackReloader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

public class ForgeDatapackReloader implements DatapackReloader {

    private final MinecraftServer server;

    public ForgeDatapackReloader(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public CompletableFuture<Void> reloadAllDatapacks() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (server == null) {
            future.completeExceptionally(new IllegalStateException("MinecraftServer is not available"));
            return future;
        }
        try {
            server.execute(() -> {
                try {
                    PackRepository packRepository = server.getPackRepository();
                    packRepository.reload();
                    Collection<String> enabled = packRepository.getSelectedIds();
                    server.reloadResources(enabled).whenComplete((v, t) -> {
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
