package com.slfftz.datahotload.bukkit;

import com.slfftz.datahotload.core.server.DatapackReloader;
import com.slfftz.datahotload.core.server.ReloadResult;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Bukkit/Paper implementation of {@link DatapackReloader}.
 * <p>
 * Neither Bukkit nor Paper exposes an API to reload datapacks:
 * {@code Bukkit#reloadData()} only re-reads the whitelist/ops/bans and
 * {@code io.papermc.paper.datapack.DatapackManager} is read-only, so the same
 * path as the vanilla {@code /reload} command is used through NMS reflection:
 * <ol>
 *   <li>{@code MinecraftServer#getPackRepository()} - the pack repository</li>
 *   <li>{@code PackRepository#reload()} - rescan {@code world/datapacks}</li>
 *   <li>{@code PackRepository#getSelectedIds()} - selection after the rescan,
 *       which is what makes a newly dropped datapack take effect</li>
 *   <li>{@code MinecraftServer#reloadResources(Collection)} - the actual reload</li>
 * </ol>
 * The reflected names are Mojang official ones, which is what Paper 1.20.5+ and
 * NeoForge use at runtime; on a server that still runs Spigot mappings the lookup
 * fails and a descriptive error is returned instead of silently doing nothing.
 * <p>
 * All of this must run on the main server thread. {@link #reload()} therefore runs
 * inline when it is already on that thread - blocking on a task that itself needs
 * the main thread would deadlock - and only waits when called from another thread.
 */
public class BukkitDatapackReloader implements DatapackReloader {

    private static final long RELOAD_TIMEOUT_SECONDS = 60;

    private final JavaPlugin plugin;

    /** Name of the datapack that most recently changed. */
    private volatile String lastChangedDatapackName = "unknown";

    /** Result of the most recent synchronous reload, readable from a waiting thread. */
    private volatile ReloadResult lastResult;

    public BukkitDatapackReloader(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public ReloadResult reload() {
        if (Bukkit.isPrimaryThread()) {
            return doReload();
        }
        try {
            reloadAllDatapacks().get(RELOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ReloadResult.failure(lastChangedDatapackName, e, 0);
        } catch (TimeoutException e) {
            return ReloadResult.failure(lastChangedDatapackName, e, RELOAD_TIMEOUT_SECONDS * 1000);
        } catch (Exception e) {
            // The real failure is recorded by doReload() on the main thread.
            plugin.getLogger().fine("[DataHotload] Async reload finished with " + e.getMessage());
        }
        ReloadResult result = lastResult;
        return result != null
                ? result
                : ReloadResult.failure(lastChangedDatapackName,
                        new IllegalStateException("Reload task did not run"), 0);
    }

    @Override
    public CompletableFuture<Void> reloadAllDatapacks() {
        final CompletableFuture<Void> future = new CompletableFuture<>();
        final Runnable task = () -> {
            ReloadResult result = doReload();
            if (result.isSuccess()) {
                future.complete(null);
            } else {
                future.completeExceptionally(new RuntimeException(result.getErrorMessage()));
            }
        };

        if (Bukkit.isPrimaryThread()) {
            task.run();
            return future;
        }
        try {
            Bukkit.getScheduler().runTask(plugin, task);
        } catch (Throwable t) {
            future.completeExceptionally(t);
        }
        return future;
    }

    /**
     * Runs the reload on the calling thread (must be the main server thread).
     */
    private ReloadResult doReload() {
        long start = System.currentTimeMillis();
        String name = lastChangedDatapackName;
        ReloadResult result;
        try {
            reloadViaNms();
            result = ReloadResult.success(name, System.currentTimeMillis() - start);
        } catch (Throwable t) {
            Throwable cause = t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            plugin.getLogger().severe("[DataHotload] Datapack reload failed: " + cause);
            result = ReloadResult.failure(name, cause, System.currentTimeMillis() - start);
        }
        lastResult = result;
        return result;
    }

    private void reloadViaNms() throws Exception {
        Object craftServer = Bukkit.getServer();
        Object minecraftServer = craftServer.getClass().getMethod("getServer").invoke(craftServer);

        Object packRepository = minecraftServer.getClass().getMethod("getPackRepository").invoke(minecraftServer);

        // Rescan world/datapacks first; reload() rebuilds the selection and thereby
        // picks up newly added packs and drops removed ones.
        Method repositoryReload = packRepository.getClass().getMethod("reload");
        repositoryReload.invoke(packRepository);

        Object enabled = packRepository.getClass().getMethod("getSelectedIds").invoke(packRepository);
        if (!(enabled instanceof Collection<?> enabledIds)) {
            throw new IllegalStateException("Unexpected type for PackRepository#getSelectedIds: "
                    + (enabled == null ? "null" : enabled.getClass().getName()));
        }

        Method reloadResources = minecraftServer.getClass().getMethod("reloadResources", Collection.class);
        Object future = reloadResources.invoke(minecraftServer, enabledIds);
        if (future instanceof CompletableFuture<?> completableFuture) {
            completableFuture.join();
        }
    }

    @Override
    public boolean isAvailable() {
        return Bukkit.getServer() != null;
    }

    public void setLastChangedDatapackName(String name) {
        this.lastChangedDatapackName = (name != null && !name.isBlank()) ? name : "unknown";
    }
}
