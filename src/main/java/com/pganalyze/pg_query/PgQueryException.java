package com.pganalyze.pg_query;

/**
 * Thrown when libpg_query reports a parse or normalization error.
 */
public class PgQueryException extends Exception {

    private final int cursorPosition;
    private final String filename;
    private final int lineno;
    private final String funcname;
    private final String context;

    public PgQueryException(String message, int cursorPosition,
                            String filename, int lineno,
                            String funcname, String context) {
        super(message);
        this.cursorPosition = cursorPosition;
        this.filename       = filename;
        this.lineno         = lineno;
        this.funcname       = funcname;
        this.context        = context;
    }

    /** 0-based byte offset into the query string where the error occurred, or -1 if unknown. */
    public int getCursorPosition() { return cursorPosition; }

    /** Source file inside PostgreSQL where the error originated (may be null). */
    public String getFilename()    { return filename; }

    /** Line number in that source file, or 0. */
    public int getLineno()         { return lineno; }

    /** Name of the C function that raised the error (may be null). */
    public String getFuncname()    { return funcname; }

    /** Additional context from PostgreSQL (may be null). */
    public String getContext()     { return context; }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("PgQueryException: ").append(getMessage());
        if (cursorPosition >= 0) sb.append(" at position ").append(cursorPosition);
        if (context != null) sb.append(" (").append(context).append(")");
        return sb.toString();
    }
}
