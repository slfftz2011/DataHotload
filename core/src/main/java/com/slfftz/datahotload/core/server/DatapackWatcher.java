package com.slfftz.datahotload.core.server;

import com.slfftz.datahotload.core.common.DataHotloadConstants;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Watches a world's {@code datapacks} directory for file changes using
 * {@link java.nio.file.WatchService}.
 * <p>
 * Detects CREATE, MODIFY, and DELETE events on {@code .zip} files and on
 * everything inside unpacked datapack directories. Events are debounced on a
 * single scheduled executor: a burst of file operations (extracting a zip,
 * copying a directory) fires the callback exactly once.
 */
public class DatapackWatcher implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(DatapackWatcher.class);

    private final Path datapacksDir;
    private final Consumer<String> changeCallback;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong lastEventTime = new AtomicLong(0);
    private final Map<WatchKey, Path> keyToDir = new ConcurrentHashMap<>();

    private final Object debounceLock = new Object();
    private volatile String lastChangedName = "unknown";
    private ScheduledFuture<?> pendingReload;
    private ScheduledExecutorService scheduler;

    private WatchService watchService;
    private Thread watchThread;

    /**
     * @param datapacksDir   the path to the world's datapacks directory
     * @param changeCallback called with the changed datapack name when a debounced change occurs
     */
    public DatapackWatcher(Path datapacksDir, Consumer<String> changeCallback) {
        this.datapacksDir = datapacksDir;
        this.changeCallback = changeCallback;
    }

    /**
     * Start watching the directory. Creates the directory if it does not exist.
     */
    public void start() throws IOException {
        if (running.get()) {
            return;
        }
        if (!Files.exists(datapacksDir)) {
            Files.createDirectories(datapacksDir);
        }

        this.watchService = FileSystems.getDefault().newWatchService();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "datahotload-debounce");
            t.setDaemon(true);
            return t;
        });

        // Register the datapacks dir and all existing subdirectories so we observe
        // changes inside unpacked datapacks as well.
        registerAll(datapacksDir);

        running.set(true);
        this.watchThread = new Thread(this::watchLoop, "datahotload-watcher");
        this.watchThread.setDaemon(true);
        this.watchThread.start();

        LOGGER.info("[DataHotload] Watching datapacks directory: {}", datapacksDir);
    }

    private void registerAll(final Path start) throws IOException {
        Files.walkFileTree(start, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                registerDir(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void registerDir(Path dir) throws IOException {
        WatchService service = this.watchService;
        if (service == null) {
            return;
        }
        WatchKey key = dir.register(service,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY,
                StandardWatchEventKinds.ENTRY_DELETE);
        keyToDir.put(key, dir);
    }

    private void watchLoop() {
        while (running.get()) {
            WatchKey key;
            try {
                WatchService service = this.watchService;
                if (service == null) {
                    break;
                }
                key = service.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ClosedWatchServiceException e) {
                break;
            }

            Path dir = keyToDir.get(key);
            if (dir == null) {
                key.reset();
                continue;
            }

            for (WatchEvent<?> event : key.pollEvents()) {
                if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                    LOGGER.warn("[DataHotload] WatchService overflow, some changes in {} may be missed", dir);
                    continue;
                }

                @SuppressWarnings("unchecked")
                WatchEvent<Path> pathEvent = (WatchEvent<Path>) event;
                Path changed = dir.resolve(pathEvent.context());

                String datapackName = resolveDatapackName(changed, event.kind());
                if (datapackName == null) {
                    continue;
                }

                // A newly created directory needs its own watch key so nested edits are visible.
                if (event.kind() == StandardWatchEventKinds.ENTRY_CREATE && Files.isDirectory(changed)) {
                    try {
                        registerAll(changed);
                    } catch (IOException e) {
                        LOGGER.warn("[DataHotload] Failed to watch new directory {}: {}", changed, e.getMessage());
                    }
                }

                scheduleDebouncedReload(datapackName);
            }

            boolean valid = key.reset();
            if (!valid) {
                keyToDir.remove(key);
                if (keyToDir.isEmpty()) {
                    LOGGER.warn("[DataHotload] Datapacks directory is no longer accessible, stopping watcher");
                    running.set(false);
                    break;
                }
            }
        }
        running.set(false);
    }

    /**
     * Maps a raw filesystem event to the name of the datapack it belongs to.
     *
     * @return the datapack name (top-level entry inside {@code datapacks/}), or {@code null}
     *         if the event is irrelevant (temporary/editor files, stray files next to datapacks)
     */
    private String resolveDatapackName(Path changed, WatchEvent.Kind<?> kind) {
        Path relative;
        try {
            relative = datapacksDir.relativize(changed);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (relative.getNameCount() == 0) {
            return null;
        }

        String topLevel = relative.getName(0).toString();
        String fileName = changed.getFileName().toString();

        if (isTransientArtifact(topLevel) || isTransientArtifact(fileName)) {
            return null;
        }

        boolean isTopLevel = relative.getNameCount() == 1;
        if (isTopLevel) {
            boolean isZip = topLevel.toLowerCase().endsWith(".zip");
            boolean isDir = Files.isDirectory(changed);
            boolean isDelete = kind == StandardWatchEventKinds.ENTRY_DELETE;
            if (!isZip && !isDir && !isDelete) {
                // Loose files (README, notes) do not make up a datapack on their own.
                return null;
            }
        }
        return topLevel;
    }

    /** Editor swap files, OS metadata and partially written downloads must not trigger a reload. */
    private static boolean isTransientArtifact(String name) {
        if (name.isEmpty()) {
            return true;
        }
        if (name.startsWith(".") || name.startsWith("__")) {
            return true;
        }
        String lower = name.toLowerCase();
        return lower.endsWith("~")
                || lower.endsWith(".tmp")
                || lower.endsWith(".swp")
                || lower.endsWith(".swo")
                || lower.endsWith(".part")
                || lower.endsWith(".crdownload");
    }

    private void scheduleDebouncedReload(String name) {
        lastChangedName = name;
        lastEventTime.set(System.currentTimeMillis());

        ScheduledExecutorService executor = this.scheduler;
        if (executor == null) {
            return;
        }
        synchronized (debounceLock) {
            if (pendingReload != null) {
                pendingReload.cancel(false);
            }
            pendingReload = executor.schedule(this::fireReload,
                    DataHotloadConstants.RELOAD_DEBOUNCE_MS, TimeUnit.MILLISECONDS);
        }
        LOGGER.debug("[DataHotload] Change detected in {}, reload scheduled", name);
    }

    private void fireReload() {
        String name;
        synchronized (debounceLock) {
            pendingReload = null;
            name = lastChangedName;
        }
        long sinceLastEvent = System.currentTimeMillis() - lastEventTime.get();
        if (sinceLastEvent < DataHotloadConstants.RELOAD_DEBOUNCE_MS - 50) {
            // Another event arrived after this task was scheduled; its own task will fire.
            return;
        }
        try {
            changeCallback.accept(name);
        } catch (Throwable t) {
            LOGGER.error("[DataHotload] Change callback failed for " + name, t);
        }
    }

    /**
     * @return whether the watcher is currently running
     */
    public boolean isRunning() {
        return running.get();
    }

    /**
     * @return the last changed filename observed by the watcher
     */
    public String getLastChangedName() {
        return lastChangedName;
    }

    /**
     * Stop watching and release resources.
     */
    @Override
    public void close() {
        running.set(false);

        synchronized (debounceLock) {
            if (pendingReload != null) {
                pendingReload.cancel(false);
                pendingReload = null;
            }
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException ignored) {
                // nothing useful to do while shutting down
            }
            watchService = null;
        }
        if (watchThread != null) {
            watchThread.interrupt();
            watchThread = null;
        }
        keyToDir.clear();
    }
}
