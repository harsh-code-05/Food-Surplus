package com.foodsurplus.common;

import java.sql.SQLException;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;

/**
 * Helpers for inspecting PostgreSQL SQLSTATE details from Spring DataAccessException chains
 * without requiring driver-specific compile dependencies.
 */
public final class PostgresErrors {

    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    private PostgresErrors() {
    }

    public static boolean isUniqueViolation(DataAccessException exception) {
        if (exception instanceof DuplicateKeyException) {
            return true;
        }
        Throwable cause = exception.getMostSpecificCause();
        return cause instanceof SQLException sql && UNIQUE_VIOLATION_SQL_STATE.equals(sql.getSQLState());
    }

    public static boolean mentionsConstraint(DataAccessException exception, String constraintName) {
        Throwable cause = exception.getMostSpecificCause();
        String message = cause == null ? exception.getMessage() : cause.getMessage();
        return message != null && message.contains(constraintName);
    }
}
