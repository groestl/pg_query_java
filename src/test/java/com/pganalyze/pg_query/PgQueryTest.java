package com.pganalyze.pg_query;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

class PgQueryTest {

    @BeforeAll
    static void requireNative() {
        assumeTrue(PgQuery.isAvailable(),
            "Native pg_query library not available on this platform — skipping tests");
    }

    // ── parseProtobuf ──────────────────────────────────────────────────────

    @Test
    void parseProtobufReturnsNonEmptyBytes() throws PgQueryException {
        ParseResult result = PgQuery.parseProtobuf("SELECT 1");
        assertNotNull(result);
        byte[] bytes = result.getProtobufBytes();
        assertNotNull(bytes);
        assertTrue(bytes.length > 0, "protobuf bytes should not be empty");
    }

    @Test
    void parseProtobufMultipleStatements() throws PgQueryException {
        ParseResult result = PgQuery.parseProtobuf("SELECT 1; SELECT 2");
        assertTrue(result.getProtobufBytes().length > 0);
    }

    @Test
    void parseProtobufSyntaxError() {
        PgQueryException ex = assertThrows(PgQueryException.class,
            () -> PgQuery.parseProtobuf("SELECT FROM FROM"));
        assertNotNull(ex.getMessage());
        assertTrue(ex.getMessage().length() > 0);
    }

    // ── parseToJson ────────────────────────────────────────────────────────

    @Test
    void parseToJsonReturnsJson() throws PgQueryException {
        String json = PgQuery.parseToJson("SELECT 1");
        assertNotNull(json);
        assertTrue(json.startsWith("{") || json.startsWith("["),
            "Expected JSON but got: " + json.substring(0, Math.min(50, json.length())));
    }

    @Test
    void parseToJsonSelect() throws PgQueryException {
        String json = PgQuery.parseToJson("SELECT a, b FROM t WHERE id = 1");
        assertTrue(json.contains("SelectStmt"), "JSON should mention SelectStmt: " + json);
    }

    @Test
    void parseToJsonInsert() throws PgQueryException {
        String json = PgQuery.parseToJson("INSERT INTO t (a) VALUES (1)");
        assertTrue(json.contains("InsertStmt"));
    }

    @Test
    void parseToJsonCreateTable() throws PgQueryException {
        String json = PgQuery.parseToJson(
            "CREATE TABLE foo (id integer PRIMARY KEY, name text NOT NULL)");
        assertTrue(json.contains("CreateStmt"));
    }

    @Test
    void parseToJsonSyntaxError() {
        PgQueryException ex = assertThrows(PgQueryException.class,
            () -> PgQuery.parseToJson("SELECT FROM FROM"));
        assertNotNull(ex.getMessage());
        assertTrue(ex.getCursorPosition() >= 0,
            "Cursor position should be non-negative for syntax errors");
    }

    @Test
    void parseToJsonNullInput() throws PgQueryException {
        // null treated as empty string — should succeed or throw a meaningful error
        // (empty input is valid in PostgreSQL — returns an empty statement list)
        assertDoesNotThrow(() -> PgQuery.parseToJson(null));
    }

    // ── normalize ──────────────────────────────────────────────────────────

    @Test
    void normalizeLiterals() throws PgQueryException {
        String norm = PgQuery.normalize("SELECT * FROM t WHERE id = 42 AND name = 'alice'");
        assertNotNull(norm);
        assertTrue(norm.contains("$1") || norm.contains("$2"),
            "Normalized query should contain parameter placeholders: " + norm);
        assertFalse(norm.contains("42"), "Literal 42 should be replaced");
        assertFalse(norm.contains("alice"), "Literal 'alice' should be replaced");
    }

    @Test
    void normalizePreservesStructure() throws PgQueryException {
        String norm = PgQuery.normalize("SELECT id FROM users WHERE id = 1");
        assertTrue(norm.toLowerCase().contains("select"), "Structure should be preserved: " + norm);
        assertTrue(norm.toLowerCase().contains("where"),  "WHERE clause should survive: " + norm);
    }

    @Test
    void normalizeError() {
        assertThrows(PgQueryException.class,
            () -> PgQuery.normalize("NOT VALID SQL @@@ !!!"));
    }

    // ── fingerprint ────────────────────────────────────────────────────────

    @Test
    void fingerprintIsHexString() throws PgQueryException {
        String fp = PgQuery.fingerprint("SELECT 1");
        assertNotNull(fp);
        assertTrue(fp.matches("[0-9a-f]+"),
            "Fingerprint should be a hex string: " + fp);
    }

    @Test
    void fingerprintInsensitiveToLiterals() throws PgQueryException {
        String fp1 = PgQuery.fingerprint("SELECT * FROM t WHERE id = 1");
        String fp2 = PgQuery.fingerprint("SELECT * FROM t WHERE id = 99");
        assertEquals(fp1, fp2, "Fingerprints should be equal for structurally identical queries");
    }

    @Test
    void fingerprintInsensitiveToWhitespace() throws PgQueryException {
        String fp1 = PgQuery.fingerprint("SELECT   1");
        String fp2 = PgQuery.fingerprint("SELECT 1");
        assertEquals(fp1, fp2, "Fingerprints should be insensitive to whitespace");
    }

    @Test
    void fingerprintDiffersForDifferentStructure() throws PgQueryException {
        // Use queries with clearly different structures (not just different literal counts)
        String fp1 = PgQuery.fingerprint("SELECT a FROM t");
        String fp2 = PgQuery.fingerprint("SELECT a, b FROM t");
        assertNotEquals(fp1, fp2, "Fingerprints should differ for structurally different queries");
    }

    // ── isAvailable ────────────────────────────────────────────────────────

    @Test
    void isAvailableReturnsTrue() {
        // This test only runs when native is available (see @BeforeAll)
        assertTrue(PgQuery.isAvailable());
    }
}
