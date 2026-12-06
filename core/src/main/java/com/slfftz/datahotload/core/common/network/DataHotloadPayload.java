package com.slfftz.datahotload.core.common.network;

import com.slfftz.datahotload.core.common.DataHotloadConstants;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Serializable payload carrying datapack reload error information.
 * <p>
 * Wire format (all strings length-prefixed as big-endian int + UTF-8 bytes):
 * <pre>
 *   int  protocolVersion
 *   long timestamp (epoch millis)
 *   int  severity ordinal
 *   String datapackName
 *   String errorMessage
 *   int  stackTraceLineCount
 *   String[] stackTraceLines
 * </pre>
 * Decoding is defensive: the data arrives over the network, so every length and
 * enum ordinal is validated before use and oversized fields are rejected instead
 * of being allocated.
 */
public class DataHotloadPayload {

    /** Largest accepted UTF-8 byte length of a single string field. */
    public static final int MAX_STRING_BYTES = 16 * 1024;

    /** Largest accepted number of stack trace lines. */
    public static final int MAX_STACK_TRACE_LINES = 512;

    /** Largest accepted encoded payload size. */
    public static final int MAX_ENCODED_BYTES = 1024 * 1024;

    /** Fixed-size header: version (4) + timestamp (8) + severity (4) + 3 length prefixes (12). */
    private static final int MIN_ENCODED_BYTES = 28;

    public enum Severity {
        INFO, WARNING, ERROR, FATAL
    }

    private final int protocolVersion;
    private final long timestamp;
    private final Severity severity;
    private final String datapackName;
    private final String errorMessage;
    private final List<String> stackTrace;

    public DataHotloadPayload(Severity severity, String datapackName, String errorMessage, List<String> stackTrace) {
        this(DataHotloadConstants.PROTOCOL_VERSION, System.currentTimeMillis(), severity,
                datapackName, errorMessage, stackTrace);
    }

    public DataHotloadPayload(int protocolVersion, long timestamp, Severity severity,
                              String datapackName, String errorMessage, List<String> stackTrace) {
        this.protocolVersion = protocolVersion;
        this.timestamp = timestamp;
        this.severity = severity != null ? severity : Severity.ERROR;
        this.datapackName = datapackName != null ? datapackName : "unknown";
        this.errorMessage = errorMessage != null ? errorMessage : "";
        this.stackTrace = stackTrace != null ? new ArrayList<>(stackTrace) : new ArrayList<>();
    }

    // ---- Factory helpers ----

    public static DataHotloadPayload fromException(String datapackName, Throwable throwable) {
        return fromException(datapackName, throwable, Severity.ERROR);
    }

    public static DataHotloadPayload fromException(String datapackName, Throwable throwable, Severity severity) {
        List<String> trace = new ArrayList<>();
        Throwable current = throwable;
        int guard = 0;
        while (current != null && guard++ < 8) {
            if (current != throwable) {
                trace.add("Caused by: " + current);
            }
            for (StackTraceElement el : current.getStackTrace()) {
                trace.add(el.toString());
            }
            current = current.getCause();
        }
        String message;
        if (throwable == null) {
            message = "Unknown error";
        } else {
            message = throwable.getMessage() != null ? throwable.getMessage() : throwable.getClass().getSimpleName();
        }
        return new DataHotloadPayload(severity, datapackName, message, trace);
    }

    // ---- Serialization ----

    public byte[] encode() {
        List<byte[]> parts = new ArrayList<>();
        int total = 0;

        byte[] pv = intToBytes(protocolVersion);
        parts.add(pv); total += pv.length;

        byte[] ts = longToBytes(timestamp);
        parts.add(ts); total += ts.length;

        byte[] sv = intToBytes(severity.ordinal());
        parts.add(sv); total += sv.length;

        byte[] dn = encodeString(datapackName);
        parts.add(dn); total += dn.length;

        byte[] em = encodeString(errorMessage);
        parts.add(em); total += em.length;

        byte[] sc = intToBytes(stackTrace.size());
        parts.add(sc); total += sc.length;
        for (String line : stackTrace) {
            byte[] ln = encodeString(line != null ? line : "");
            parts.add(ln); total += ln.length;
        }

        byte[] result = new byte[total];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, result, offset, part.length);
            offset += part.length;
        }
        return result;
    }

    /**
     * Decodes a payload produced by {@link #encode()}.
     *
     * @throws IllegalArgumentException if the buffer is truncated or contains invalid values
     */
    public static DataHotloadPayload decode(byte[] data) {
        if (data == null) {
            throw new IllegalArgumentException("payload data is null");
        }
        if (data.length > MAX_ENCODED_BYTES) {
            throw new IllegalArgumentException("payload too large: " + data.length + " bytes");
        }
        if (data.length < MIN_ENCODED_BYTES) {
            throw new IllegalArgumentException("payload truncated: " + data.length + " bytes");
        }

        Cursor cursor = new Cursor(data);
        int protocolVersion = cursor.readInt();
        long timestamp = cursor.readLong();
        int severityOrdinal = cursor.readInt();
        Severity severity = severityOrdinal >= 0 && severityOrdinal < Severity.values().length
                ? Severity.values()[severityOrdinal]
                : Severity.ERROR;
        String datapackName = cursor.readString();
        String errorMessage = cursor.readString();
        int traceCount = cursor.readInt();
        if (traceCount < 0 || traceCount > MAX_STACK_TRACE_LINES) {
            throw new IllegalArgumentException("invalid stack trace line count: " + traceCount);
        }
        List<String> stackTrace = new ArrayList<>(traceCount);
        for (int i = 0; i < traceCount; i++) {
            stackTrace.add(cursor.readString());
        }

        return new DataHotloadPayload(protocolVersion, timestamp, severity, datapackName, errorMessage, stackTrace);
    }

    // ---- Getters ----

    public int getProtocolVersion() { return protocolVersion; }
    public long getTimestamp() { return timestamp; }
    public Severity getSeverity() { return severity; }
    public String getDatapackName() { return datapackName; }
    public String getErrorMessage() { return errorMessage; }
    public List<String> getStackTrace() { return new ArrayList<>(stackTrace); }

    @Override
    public String toString() {
        return "DataHotloadPayload{" +
                "severity=" + severity +
                ", datapack='" + datapackName + '\'' +
                ", message='" + errorMessage + '\'' +
                ", traceLines=" + stackTrace.size() +
                '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DataHotloadPayload other)) {
            return false;
        }
        return protocolVersion == other.protocolVersion
                && timestamp == other.timestamp
                && severity == other.severity
                && datapackName.equals(other.datapackName)
                && errorMessage.equals(other.errorMessage)
                && stackTrace.equals(other.stackTrace);
    }

    @Override
    public int hashCode() {
        int result = protocolVersion;
        result = 31 * result + Long.hashCode(timestamp);
        result = 31 * result + severity.hashCode();
        result = 31 * result + datapackName.hashCode();
        result = 31 * result + errorMessage.hashCode();
        result = 31 * result + stackTrace.hashCode();
        return result;
    }

    // ---- Utility ----

    private static byte[] encodeString(String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_STRING_BYTES) {
            bytes = truncateUtf8(bytes, MAX_STRING_BYTES);
        }
        byte[] result = new byte[4 + bytes.length];
        System.arraycopy(intToBytes(bytes.length), 0, result, 0, 4);
        System.arraycopy(bytes, 0, result, 4, bytes.length);
        return result;
    }

    /** Cuts at a UTF-8 character boundary so the trailing sequence is not corrupted. */
    private static byte[] truncateUtf8(byte[] bytes, int limit) {
        int end = limit;
        while (end > 0 && (bytes[end] & 0xC0) == 0x80) {
            end--;
        }
        return Arrays.copyOf(bytes, end);
    }

    private static byte[] intToBytes(int v) {
        return new byte[] {
                (byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v
        };
    }

    private static byte[] longToBytes(long v) {
        byte[] result = new byte[8];
        for (int i = 7; i >= 0; i--) {
            result[i] = (byte) (v & 0xFF);
            v >>>= 8;
        }
        return result;
    }

    /** Bounds-checked reader; the offset advances by exactly the number of bytes consumed. */
    private static final class Cursor {
        private final byte[] data;
        private int offset;

        Cursor(byte[] data) {
            this.data = data;
        }

        int readInt() {
            require(4);
            int value = ((data[offset] & 0xFF) << 24)
                    | ((data[offset + 1] & 0xFF) << 16)
                    | ((data[offset + 2] & 0xFF) << 8)
                    | (data[offset + 3] & 0xFF);
            offset += 4;
            return value;
        }

        long readLong() {
            require(8);
            long value = 0;
            for (int i = 0; i < 8; i++) {
                value = (value << 8) | (data[offset + i] & 0xFF);
            }
            offset += 8;
            return value;
        }

        String readString() {
            int length = readInt();
            if (length < 0 || length > MAX_STRING_BYTES) {
                throw new IllegalArgumentException("invalid string length: " + length);
            }
            require(length);
            String value = new String(data, offset, length, StandardCharsets.UTF_8);
            offset += length;
            return value;
        }

        private void require(int count) {
            if (offset + count > data.length) {
                throw new IllegalArgumentException(
                        "payload truncated: need " + count + " bytes at offset " + offset
                                + " but only " + (data.length - offset) + " remain");
            }
        }
    }
}
