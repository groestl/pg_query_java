package com.pganalyze.pg_query;

/**
 * Holds the raw protobuf-serialized parse tree returned by libpg_query.
 *
 * <p>The bytes are a serialized {@code pg_query.ParseResult} protobuf message
 * (defined in {@code pg_query.proto} shipped with libpg_query).  Callers that
 * want a fully-decoded AST can add {@code com.google.protobuf:protobuf-java}
 * to their dependencies and deserialize with:
 * <pre>{@code
 *   PgQuery.ParseResult proto = PgQuery.ParseResult.parseFrom(result.getProtobufBytes());
 * }</pre>
 */
public final class ParseResult {

    private final byte[] protobufBytes;

    ParseResult(byte[] protobufBytes) {
        this.protobufBytes = protobufBytes;
    }

    /**
     * Returns the raw protobuf bytes of the {@code pg_query.ParseResult} message.
     * Never null; may be an empty array if the input SQL was empty.
     */
    public byte[] getProtobufBytes() {
        return protobufBytes;
    }
}
