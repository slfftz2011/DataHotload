package com.slfftz.datahotload.fabric;

import com.slfftz.datahotload.core.server.ServerEntryPoint;
import com.slfftz.datahotload.core.server.WorldLocator;
import com.slfftz.datahotload.fabric.network.FabricNetworkHandler;
import com.slfftz.datahotload.fabric.server.FabricDatapackReloader;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.network.ServerPlayerEntity;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Installs the server-side lifecycle wiring exactly once per JVM.
 * <p>
 * Both {@code DataHotloadFabric} (main entry point) and
 * {@code DataHotloadFabricServer} (dedicated server entry point) call
 * {@link #install()}; the guard makes the second call a no-op so a dedicated
 * server does not end up with two {@link ServerEntryPoint}s watching the same
 * directory and reloading the datapacks twice per change.
 */
public final class FabricServerHooks {

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final Object LOCK = new Object();

    private static ServerEntryPoint<ServerPlayerEntity> serverEntryPoint;
    private static FabricNetworkHandler networkHandler;
    private static FabricDatapackReloader reloader;

    private FabricServerHooks() {}

    public static void install() {
        if (!INSTALLED.compareAndSet(false, true)) {
            return;
        }

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            synchronized (LOCK) {
                // An integrated server can be started more than once per JVM.
                if (serverEntryPoint != null) {
                    serverEntryPoint.stop();
                    serverEntryPoint = null;
                }

                networkHandler = new FabricNetworkHandler();
                networkHandler.setServer(server);

                Path worldDir = WorldLocator.resolveWorldDir(server.getRunDirectory().toPath());

                reloader = new FabricDatapackReloader(server);
                serverEntryPoint = new ServerEntryPoint<>(worldDir, reloader, networkHandler);
                serverEntryPoint.start();

                DataHotloadFabric.LOGGER.info("Fabric server entry point started, watching: {}",
                        worldDir.resolve("datapacks"));
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            synchronized (LOCK) {
                if (serverEntryPoint == null) {
                    return;
                }
                try {
                    serverEntryPoint.stop();
                } catch (RuntimeException e) {
                    DataHotloadFabric.LOGGER.warn("Error stopping server entry point: {}", e.getMessage());
                } finally {
                    serverEntryPoint = null;
                }
                DataHotloadFabric.LOGGER.info("Fabric server entry point stopped");
            }
        });
    }

    /**
     * @return the active entry point, or {@code null} before {@code SERVER_STARTED}
     */
    public static ServerEntryPoint<ServerPlayerEntity> getServerEntryPoint() {
        synchronized (LOCK) {
            return serverEntryPoint;
        }
    }

    public static FabricDatapackReloader getReloader() {
        synchronized (LOCK) {
            return reloader;
        }
    }
}
