package com.pganalyze.pg_query;

import java.io.*;
import java.nio.file.*;
import java.util.Locale;

/**
 * Java binding for libpg_query — PostgreSQL's parser exposed as a standalone C library.
 *
 * <p>The native library ({@code libpg_query_java.so} / {@code .dylib} / {@code .dll}) is
 * bundled inside the JAR under {@code /native/<platform>/} and extracted to a temporary
 * directory on first use.
 *
 * <h2>Supported platforms</h2>
 * <ul>
 *   <li>Linux x86_64 (glibc)</li>
 *   <li>Linux aarch64 (glibc)</li>
 *   <li>macOS x86_64</li>
 *   <li>macOS aarch64 (Apple Silicon)</li>
 * </ul>
 *
 * <h2>Usage</h2>
 * <pre>{@code
 *   // Parse to protobuf
 *   ParseResult result = PgQuery.parseProtobuf("SELECT 1");
 *   byte[] bytes = result.getProtobufBytes();  // pg_query.ParseResult proto
 *
 *   // Parse to JSON (for debugging / tooling)
 *   String json = PgQuery.parseToJson("SELECT 1");
 *
 *   // Normalize query (replace literals with $1, $2, ...)
 *   String norm = PgQuery.normalize("SELECT * FROM t WHERE id = 42");
 *   // → "SELECT * FROM t WHERE id = $1"
 *
 *   // Fingerprint
 *   String fp = PgQuery.fingerprint("SELECT 1");
 * }</pre>
 */
public final class PgQuery {

    // ── Native library loading ────────────────────────────────────────────

    private static final boolean LOADED;
    private static final Throwable LOAD_ERROR;

    static {
        Throwable err = null;
        boolean ok = false;
        try {
            loadNativeLibrary();
            ok = true;
        } catch (Throwable t) {
            err = t;
        }
        LOADED = ok;
        LOAD_ERROR = err;
    }

    private PgQuery() {}

    /**
     * Returns {@code true} if the native library loaded successfully.
     * When false, all parse methods throw {@link UnsupportedOperationException}.
     */
    public static boolean isAvailable() {
        return LOADED;
    }

    // ── Public API ────────────────────────────────────────────────────────

    /**
     * Parse {@code sql} and return the result as a protobuf-serialized
     * {@code pg_query.ParseResult} message.
     *
     * @param sql the SQL query to parse; multiple statements separated by {@code ;}
     *            are supported
     * @return the parse result wrapping raw protobuf bytes
     * @throws PgQueryException         if the SQL contains a syntax error
     * @throws UnsupportedOperationException if the native library is not available
     */
    public static ParseResult parseProtobuf(String sql) throws PgQueryException {
        requireLoaded();
        if (sql == null) sql = "";
        return new ParseResult(nativeParseProtobuf(sql));
    }

    /**
     * Parse {@code sql} and return a JSON representation of the parse tree.
     *
     * @param sql the SQL query to parse
     * @return JSON string
     * @throws PgQueryException         if the SQL contains a syntax error
     * @throws UnsupportedOperationException if the native library is not available
     */
    public static String parseToJson(String sql) throws PgQueryException {
        requireLoaded();
        if (sql == null) sql = "";
        return nativeParseToJson(sql);
    }

    /**
     * Normalize {@code sql} by replacing all literal values with numbered
     * parameter placeholders ({@code $1}, {@code $2}, …).
     *
     * @param sql the SQL query to normalize
     * @return the normalized query string
     * @throws PgQueryException         if the SQL contains a syntax error
     * @throws UnsupportedOperationException if the native library is not available
     */
    public static String normalize(String sql) throws PgQueryException {
        requireLoaded();
        if (sql == null) sql = "";
        return nativeNormalize(sql);
    }

    /**
     * Compute a stable fingerprint for {@code sql}.
     * Fingerprints are insensitive to whitespace and literal values and can be
     * used to identify structurally equivalent queries.
     *
     * @param sql the SQL query to fingerprint
     * @return a 16-character hex fingerprint string
     * @throws PgQueryException         if the SQL contains a syntax error
     * @throws UnsupportedOperationException if the native library is not available
     */
    public static String fingerprint(String sql) throws PgQueryException {
        requireLoaded();
        if (sql == null) sql = "";
        return nativeFingerprint(sql);
    }

    // ── Native method declarations ────────────────────────────────────────

    private static native byte[]  nativeParseProtobuf(String sql) throws PgQueryException;
    private static native String  nativeParseToJson(String sql)   throws PgQueryException;
    private static native String  nativeNormalize(String sql)      throws PgQueryException;
    private static native String  nativeFingerprint(String sql)    throws PgQueryException;

    // ── Helpers ───────────────────────────────────────────────────────────

    private static void requireLoaded() {
        if (!LOADED) {
            throw new UnsupportedOperationException(
                "pg_query_java native library is not available on this platform: " + LOAD_ERROR);
        }
    }

    private static void loadNativeLibrary() throws IOException {
        String resourcePath = "/native/" + platformDir() + "/" + libName();
        InputStream in = PgQuery.class.getResourceAsStream(resourcePath);
        if (in == null) {
            throw new UnsupportedOperationException(
                "Native library not bundled for platform: " + platformDir()
                + " (resource path: " + resourcePath + ")");
        }
        // Extract to a temp file
        Path tmp = Files.createTempFile("pg_query_java_", libName());
        tmp.toFile().deleteOnExit();
        try (in; OutputStream out = Files.newOutputStream(tmp)) {
            in.transferTo(out);
        }
        System.load(tmp.toAbsolutePath().toString());
    }

    private static String platformDir() {
        String os   = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String normArch = arch.contains("aarch64") || arch.contains("arm64") ? "aarch64" : "x86_64";
        if (os.contains("linux"))   return "linux-"   + normArch;
        if (os.contains("mac"))     return "macos-"   + normArch;
        if (os.contains("windows")) return "windows-" + normArch;
        throw new UnsupportedOperationException("Unsupported OS: " + os);
    }

    private static String libName() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("windows")) return "pg_query_java.dll";
        if (os.contains("mac"))     return "libpg_query_java.dylib";
        return "libpg_query_java.so";
    }
}
