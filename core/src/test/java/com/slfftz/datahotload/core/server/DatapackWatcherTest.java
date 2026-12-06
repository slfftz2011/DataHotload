package com.slfftz.datahotload.core.server;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatapackWatcherTest {

    @TempDir
    Path tempDir;

    private DatapackWatcher watcher;

    @AfterEach
    void tearDown() {
        if (watcher != null) {
            watcher.close();
        }
    }

    private Path datapacksDir() throws IOException {
        Path dir = tempDir.resolve("world").resolve("datapacks");
        Files.createDirectories(dir);
        return dir;
    }

    @Test
    void firesExactlyOnceForABurstOfChanges() throws Exception {
        Path dir = datapacksDir();
        List<String> events = new CopyOnWriteArrayList<>();
        CountDownLatch first = new CountDownLatch(1);

        watcher = new DatapackWatcher(dir, name -> {
            events.add(name);
            first.countDown();
        });
        watcher.start();

        for (int i = 0; i < 4; i++) {
            Files.writeString(dir.resolve("pack" + i + ".zip"), "zip-content-" + i);
        }

        assertTrue(first.await(5, TimeUnit.SECONDS), "no reload was triggered");
        Thread.sleep(1200);
        assertEquals(1, events.size(), "burst of changes must be debounced into a single reload");
        assertTrue(events.get(0).endsWith(".zip"));
    }

    @Test
    void firesWhenAFileInsideAnUnpackedDatapackChanges() throws Exception {
        Path dir = datapacksDir();
        Path packDir = dir.resolve("mypack");
        Path functionDir = packDir.resolve("data").resolve("mypack").resolve("function");
        Files.createDirectories(functionDir);
        Path functionFile = functionDir.resolve("tick.mcfunction");
        Files.writeString(functionFile, "say hello");

        List<String> events = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(1);

        watcher = new DatapackWatcher(dir, name -> {
            events.add(name);
            latch.countDown();
        });
        watcher.start();

        Files.writeString(functionFile, "say hello again");

        assertTrue(latch.await(5, TimeUnit.SECONDS), "editing a file inside a datapack folder must trigger a reload");
        assertEquals("mypack", events.get(0));
    }

    @Test
    void ignoresTemporaryAndHiddenFiles() throws Exception {
        Path dir = datapacksDir();
        Path packDir = dir.resolve("otherpack");
        Files.createDirectories(packDir.resolve("data"));

        List<String> events = new CopyOnWriteArrayList<>();
        watcher = new DatapackWatcher(dir, events::add);
        watcher.start();

        Files.writeString(packDir.resolve("data").resolve("notes.json.tmp"), "partial");
        Files.writeString(packDir.resolve(".hidden"), "x");

        Thread.sleep(1200);
        assertTrue(events.isEmpty(), "editor/OS temp files must not trigger a reload, got " + events);
    }

    @Test
    void ignoresLooseFilesNextToDatapacks() throws Exception {
        Path dir = datapacksDir();

        List<String> events = new CopyOnWriteArrayList<>();
        watcher = new DatapackWatcher(dir, events::add);
        watcher.start();

        Files.writeString(dir.resolve("README.txt"), "not a datapack");

        Thread.sleep(1200);
        assertTrue(events.isEmpty(), "loose files must not trigger a reload, got " + events);
    }

    @Test
    void createsMissingDatapacksDirectoryOnStart() throws Exception {
        Path dir = tempDir.resolve("world").resolve("datapacks");

        watcher = new DatapackWatcher(dir, name -> { });
        watcher.start();

        assertTrue(Files.isDirectory(dir));
        assertTrue(watcher.isRunning());
    }

    @Test
    void closeStopsTheWatcher() throws Exception {
        Path dir = datapacksDir();
        watcher = new DatapackWatcher(dir, name -> { });
        watcher.start();

        watcher.close();

        assertFalse(watcher.isRunning());
        // Closing twice must stay a no-op instead of throwing.
        watcher.close();
    }
}
