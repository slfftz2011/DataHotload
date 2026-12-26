package com.slfftz.datahotload.core.common.network;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataHotloadPayloadTest {

    private static DataHotloadPayload sample() {
        List<String> trace = List.of(
                "java.lang.IllegalArgumentException: Unknown recipe type",
                "\tat net.minecraft.recipe.RecipeManager.apply(RecipeManager.java:120)",
                "\tat net.minecraft.server.MinecraftServer.reloadResources(MinecraftServer.java:900)");
        return new DataHotloadPayload(DataHotloadPayload.Severity.ERROR, "broken_pack.zip",
                "Unknown recipe type: foo:bar", trace);
    }

    @Test
    void wireFormatMatchesProtocolVersionOne() {
        DataHotloadPayload payload = new DataHotloadPayload(1, 1_700_000_000_000L,
                DataHotloadPayload.Severity.WARNING, "pack.zip", "boom", List.of("line1", "line2"));

        assertEquals("000000010000018bcfe5680000000001000000087061636b2e7a697000000004626f6f6d"
                        + "00000002000000056c696e6531000000056c696e6532",
                HexFormat.of().formatHex(payload.encode()));
    }

    @Test
    void roundTripPreservesAllFields() {
        DataHotloadPayload original = sample();
        DataHotloadPayload decoded = DataHotloadPayload.decode(original.encode());

        assertEquals(original, decoded);
        assertEquals(DataHotloadPayload.Severity.ERROR, decoded.getSeverity());
        assertEquals("broken_pack.zip", decoded.getDatapackName());
        assertEquals(original.getStackTrace(), decoded.getStackTrace());
        assertEquals(original.getTimestamp(), decoded.getTimestamp());
    }

    @Test
    void roundTripHandlesMultibyteCharacters() {
        DataHotloadPayload original = new DataHotloadPayload(
                DataHotloadPayload.Severity.WARNING, "数据包.zip",
                "无法解析的配方类型：中文测试", List.of("第一行", "第二行"));
        DataHotloadPayload decoded = DataHotloadPayload.decode(original.encode());

        assertEquals(original, decoded);
        assertEquals("无法解析的配方类型：中文测试", decoded.getErrorMessage());
        assertEquals(2, decoded.getStackTrace().size());
    }

    @Test
    void constructorNormalisesNulls() {
        DataHotloadPayload payload = new DataHotloadPayload(null, null, null, null);

        assertEquals(DataHotloadPayload.Severity.ERROR, payload.getSeverity());
        assertEquals("unknown", payload.getDatapackName());
        assertEquals("", payload.getErrorMessage());
        assertTrue(payload.getStackTrace().isEmpty());
    }

    @Test
    void emptyStackTraceIsEncodable() {
        DataHotloadPayload original = new DataHotloadPayload(
                DataHotloadPayload.Severity.INFO, "ok.zip", "nothing wrong", new ArrayList<>());

        DataHotloadPayload decoded = DataHotloadPayload.decode(original.encode());

        assertTrue(decoded.getStackTrace().isEmpty());
        assertEquals(original, decoded);
    }

    @Test
    void decodeRejectsTruncatedBuffer() {
        byte[] encoded = sample().encode();
        byte[] truncated = new byte[encoded.length - 5];

        System.arraycopy(encoded, 0, truncated, 0, truncated.length);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> DataHotloadPayload.decode(truncated));
        assertTrue(error.getMessage().contains("truncated"));
    }

    @Test
    void decodeRejectsEmptyBuffer() {
        assertThrows(IllegalArgumentException.class, () -> DataHotloadPayload.decode(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> DataHotloadPayload.decode(null));
    }

    @Test
    void decodeRejectsNegativeStringLength() {
        byte[] encoded = sample().encode();
        // Overwrite the datapackName length prefix (offset 16) with -1.
        encoded[16] = (byte) 0xFF;
        encoded[17] = (byte) 0xFF;
        encoded[18] = (byte) 0xFF;
        encoded[19] = (byte) 0xFF;

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> DataHotloadPayload.decode(encoded));
        assertTrue(error.getMessage().contains("invalid string length"));
    }

    @Test
    void decodeRejectsAbsurdStackTraceCount() {
        byte[] encoded = sample().encode();
        int countOffset = 16 + 4 + "broken_pack.zip".getBytes(StandardCharsets.UTF_8).length;
        int messageLength = "Unknown recipe type: foo:bar".getBytes(StandardCharsets.UTF_8).length;
        countOffset += 4 + messageLength;
        // Write Integer.MAX_VALUE as the trace line count.
        encoded[countOffset] = 0x7F;
        encoded[countOffset + 1] = (byte) 0xFF;
        encoded[countOffset + 2] = (byte) 0xFF;
        encoded[countOffset + 3] = (byte) 0xFF;

        assertThrows(IllegalArgumentException.class, () -> DataHotloadPayload.decode(encoded));
    }

    @Test
    void decodeFallsBackToErrorSeverityForUnknownOrdinal() {
        byte[] encoded = sample().encode();
        // severity ordinal sits right after version (4) + timestamp (8)
        encoded[12] = 0x00;
        encoded[13] = 0x00;
        encoded[14] = 0x00;
        encoded[15] = 0x63;

        assertEquals(DataHotloadPayload.Severity.ERROR, DataHotloadPayload.decode(encoded).getSeverity());
    }

    @Test
    void oversizedStringsAreTruncatedOnEncode() {
        String huge = "x".repeat(DataHotloadPayload.MAX_STRING_BYTES + 500);
        DataHotloadPayload payload = new DataHotloadPayload(
                DataHotloadPayload.Severity.ERROR, "big.zip", huge, List.of());

        DataHotloadPayload decoded = DataHotloadPayload.decode(payload.encode());

        assertEquals(DataHotloadPayload.MAX_STRING_BYTES, decoded.getErrorMessage().length());
        assertTrue(decoded.getErrorMessage().chars().allMatch(c -> c == 'x'));
    }

    @Test
    void factoryBuildsPayloadFromExceptionWithCauseChain() {
        RuntimeException root = new IllegalStateException("root cause");
        RuntimeException wrapper = new RuntimeException("outer", root);

        DataHotloadPayload payload = DataHotloadPayload.fromException("pack.zip", wrapper);

        assertEquals("outer", payload.getErrorMessage());
        assertTrue(payload.getStackTrace().stream().anyMatch(line -> line.startsWith("Caused by:")));
        assertFalse(payload.getStackTrace().isEmpty());
    }

    @Test
    void getStackTraceReturnsDefensiveCopy() {
        DataHotloadPayload payload = sample();
        payload.getStackTrace().clear();

        assertEquals(3, payload.getStackTrace().size());
    }
}
