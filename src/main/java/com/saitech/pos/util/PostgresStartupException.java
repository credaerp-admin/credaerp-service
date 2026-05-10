package com.saitech.pos.util;

/**
 * Thrown when the bundled PostgreSQL server fails to start.
 * Callers should surface this to the user with a clear error dialog.
 */
public class PostgresStartupException extends RuntimeException {

    public PostgresStartupException(String message) {
        super(message);
    }

    public PostgresStartupException(String message, Throwable cause) {
        super(message, cause);
    }
}
