package com.slfftz.datahotload.bukkit;

import com.slfftz.datahotload.core.server.DatapackReloader;
import com.slfftz.datahotload.core.server.ReloadResult;

import io.papermc.paper.datapack.Datapack;
import io.papermc.paper.datapack.DatapackManager;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class BukkitDatapackReloader implements DatapackReloader {

    private static final long RELOAD_TIMEOUT_SECONDS = 60;

    private final JavaPlugin plugin;

    private volatile String lastChangedDatapackName = "unknown";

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

        Object packRepository = findPackRepository(minecraftServer);
        reloadPackRepository(packRepository);
        Collection<String> enabledIds = getSelectedPackIds(packRepository);

        invokeReloadResources(minecraftServer, enabledIds);
    }

    private Object findPackRepository(Object minecraftServer) throws Exception {
        for (String name : new String[]{"getPackRepository", "getResourcePackRepository"}) {
            try {
                Method method = minecraftServer.getClass().getMethod(name);
                if (method.getParameterCount() == 0) {
                    Object value = method.invoke(minecraftServer);
                    if (value != null) {
                        return value;
                    }
                }
            } catch (NoSuchMethodException ignored) {
            }
        }
        for (Class<?> type = minecraftServer.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getParameterCount() == 0 && isPackRepositoryType(method.getReturnType())) {
                    method.setAccessible(true);
                    Object value = method.invoke(minecraftServer);
                    if (value != null) {
                        return value;
                    }
                }
            }
            for (Field field : type.getDeclaredFields()) {
                if (isPackRepositoryType(field.getType())) {
                    field.setAccessible(true);
                    Object value = field.get(minecraftServer);
                    if (value != null) {
                        return value;
                    }
                }
            }
        }
        throw new IllegalStateException("Could not locate PackRepository on " + minecraftServer.getClass().getName());
    }

    private static boolean isPackRepositoryType(Class<?> type) {
        if (type == null) {
            return false;
        }
        String name = type.getSimpleName();
        return name.equals("PackRepository") || name.equals("ResourcePackRepository");
    }

    private void reloadPackRepository(Object repository) throws Exception {
        try {
            Method reload = repository.getClass().getMethod("reload");
            if (reload.getParameterCount() == 0) {
                reload.invoke(repository);
                return;
            }
        } catch (NoSuchMethodException ignored) {
        }
        for (Class<?> type = repository.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getParameterCount() != 0 || method.getReturnType() != void.class) {
                    continue;
                }
                String name = method.getName();
                if (name.equals("close") || name.equals("wait") || name.equals("notify")
                        || name.equals("notifyAll") || name.equals("finalize")) {
                    continue;
                }
                method.setAccessible(true);
                method.invoke(repository);
                return;
            }
        }
        throw new IllegalStateException("Could not locate reload method on " + repository.getClass().getName());
    }

    private Collection<String> getSelectedPackIds(Object repository) throws Exception {
        for (Class<?> type = repository.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Method selected = type.getMethod("getSelectedIds");
                if (Collection.class.isAssignableFrom(selected.getReturnType())) {
                    Object value = selected.invoke(repository);
                    if (value instanceof Collection<?> collection) {
                        return toStringCollection(collection);
                    }
                }
            } catch (NoSuchMethodException ignored) {
            }
        }
        try {
            DatapackManager manager = Bukkit.getServer().getDatapackManager();
            List<String> ids = new ArrayList<>();
            for (Datapack pack : manager.getEnabledPacks()) {
                ids.add(pack.getName());
            }
            if (!ids.isEmpty()) {
                return ids;
            }
        } catch (Throwable ignored) {
        }
        throw new IllegalStateException("Could not determine enabled datapacks for " + repository.getClass().getName());
    }

    private static Collection<String> toStringCollection(Collection<?> collection) {
        List<String> result = new ArrayList<>(collection.size());
        for (Object item : collection) {
            result.add(String.valueOf(item));
        }
        return result;
    }

    private void invokeReloadResources(Object minecraftServer, Collection<String> enabledIds) throws Exception {
        Method oneArg = null;
        Method twoArg = null;
        for (Class<?> type = minecraftServer.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (!method.getName().equals("reloadResources")) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                if (params.length >= 1 && Collection.class.isAssignableFrom(params[0])) {
                    if (params.length == 1) {
                        oneArg = method;
                    } else if (params.length == 2) {
                        twoArg = method;
                    }
                }
            }
        }
        if (oneArg == null && twoArg == null) {
            for (Class<?> type = minecraftServer.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Method method : type.getDeclaredMethods()) {
                    Class<?>[] params = method.getParameterTypes();
                    if (params.length == 1 && Collection.class.isAssignableFrom(params[0])
                            && CompletableFuture.class.isAssignableFrom(method.getReturnType())) {
                        oneArg = method;
                        break;
                    }
                }
                if (oneArg != null) {
                    break;
                }
            }
        }

        Object future;
        if (oneArg != null) {
            oneArg.setAccessible(true);
            future = oneArg.invoke(minecraftServer, enabledIds);
        } else if (twoArg != null) {
            twoArg.setAccessible(true);
            Object cause = resolveCause(twoArg.getParameterTypes()[1]);
            future = twoArg.invoke(minecraftServer, enabledIds, cause);
        } else {
            throw new IllegalStateException("Could not locate reloadResources on " + minecraftServer.getClass().getName());
        }

        if (future instanceof CompletableFuture<?> completableFuture) {
            completableFuture.join();
        }
    }

    private static Object resolveCause(Class<?> causeType) {
        if (causeType.isEnum()) {
            Object[] constants = causeType.getEnumConstants();
            if (constants != null && constants.length > 0) {
                for (Object constant : constants) {
                    if (constant instanceof Enum<?> value && value.name().equals("PLUGIN")) {
                        return constant;
                    }
                }
                return constants[0];
            }
        }
        return null;
    }

    @Override
    public boolean isAvailable() {
        return Bukkit.getServer() != null;
    }

    public void setLastChangedDatapackName(String name) {
        this.lastChangedDatapackName = (name != null && !name.isBlank()) ? name : "unknown";
    }
}
