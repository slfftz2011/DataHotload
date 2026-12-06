package com.slfftz.datahotload.core.common;

/**
 * Global constants for DataHotload.
 */
public final class DataHotloadConstants {

    private DataHotloadConstants() {}

    public static final String MOD_ID = "datahotload";
    public static final String MOD_NAME = "DataHotload";

    /**
     * Fallback version, used when the jar manifest carries no
     * {@code Implementation-Version}. Keep in sync with {@code mod_version}
     * in {@code gradle.properties}.
     */
    private static final String FALLBACK_VERSION = "0.1.0-snapshot";

    /** Resolved mod version (jar manifest first, bundle default second). */
    public static final String VERSION = resolveVersion();

    /** Network channel namespace used by all loaders. */
    public static final String CHANNEL_NAMESPACE = "slfftz";
    public static final String CHANNEL_PATH = "datahotload";
    public static final String CHANNEL_ID = CHANNEL_NAMESPACE + ":" + CHANNEL_PATH;

    /** Protocol version for payload serialization. */
    public static final int PROTOCOL_VERSION = 1;

    /** Debounce interval (ms) between datapack change detection and reload. */
    public static final long RELOAD_DEBOUNCE_MS = 500;

    /** Subdirectory name for datapacks within a world folder. */
    public static final String DATAPACKS_DIR = "datapacks";

    private static String resolveVersion() {
        Package pkg = DataHotloadConstants.class.getPackage();
        String implementationVersion = pkg != null ? pkg.getImplementationVersion() : null;
        return implementationVersion != null && !implementationVersion.isBlank()
                ? implementationVersion
                : FALLBACK_VERSION;
    }
}
