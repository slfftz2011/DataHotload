package com.slfftz.datahotload.core.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WorldLocatorTest {

    @TempDir
    Path runDir;

    @Test
    void prefersSaveWithLevelDat() throws IOException {
        Path world = runDir.resolve("saves").resolve("myworld");
        Files.createDirectories(world);
        Files.writeString(world.resolve("level.dat"), "data");

        assertEquals(world, WorldLocator.resolveWorldDir(runDir));
    }

    @Test
    void fallsBackToDedicatedWorldFolder() throws IOException {
        Files.createDirectories(runDir.resolve("world"));

        assertEquals(runDir.resolve("world"), WorldLocator.resolveWorldDir(runDir));
    }

    @Test
    void fallsBackToRunDirectory() {
        assertEquals(runDir, WorldLocator.resolveWorldDir(runDir));
    }

    @Test
    void nullRunDirectoryIsHandled() {
        assertNull(WorldLocator.resolveWorldDir(null));
    }
}
