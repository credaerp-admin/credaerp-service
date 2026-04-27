package com.saitech.pos.util;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Utility class for safe JDBC operations, preventing common crashes
 * like NullPointerExceptions on date conversions or SQLException on missing columns.
 */
public class JdbcUtil {

    public static BigDecimal safeGetBigDecimal(ResultSet rs, String columnName) {
        try {
            BigDecimal val = rs.getBigDecimal(columnName);
            return val != null ? val : BigDecimal.ZERO;
        } catch (SQLException e) {
            return BigDecimal.ZERO;
        }
    }

    public static BigDecimal safeGetBigDecimal(ResultSet rs, int columnIndex) {
        try {
            BigDecimal val = rs.getBigDecimal(columnIndex);
            return val != null ? val : BigDecimal.ZERO;
        } catch (SQLException e) {
            return BigDecimal.ZERO;
        }
    }

    public static String safeGetString(ResultSet rs, String columnName) {
        try {
            String val = rs.getString(columnName);
            return val != null ? val : "";
        } catch (SQLException e) {
            return "";
        }
    }

    public static String safeGetString(ResultSet rs, int columnIndex) {
        try {
            String val = rs.getString(columnIndex);
            return val != null ? val : "";
        } catch (SQLException e) {
            return "";
        }
    }

    public static int safeGetInt(ResultSet rs, String columnName) {
        try {
            return rs.getInt(columnName);
        } catch (SQLException e) {
            return 0;
        }
    }

    public static int safeGetInt(ResultSet rs, int columnIndex) {
        try {
            return rs.getInt(columnIndex);
        } catch (SQLException e) {
            return 0;
        }
    }

    /**
     * Safely gets an Integer from a ResultSet, returning null if the SQL value is NULL.
     */
    public static Integer safeGetInteger(ResultSet rs, String columnName) {
        try {
            int val = rs.getInt(columnName);
            return rs.wasNull() ? null : val;
        } catch (SQLException e) {
            return null;
        }
    }

    public static long safeGetLong(ResultSet rs, String columnName) {
        try {
            return rs.getLong(columnName);
        } catch (SQLException e) {
            return 0L;
        }
    }

    public static long safeGetLong(ResultSet rs, int columnIndex) {
        try {
            return rs.getLong(columnIndex);
        } catch (SQLException e) {
            return 0L;
        }
    }

    public static LocalDateTime safeGetLocalDateTime(ResultSet rs, String columnName) {
        try {
            Timestamp ts = rs.getTimestamp(columnName);
            return ts != null ? ts.toLocalDateTime() : LocalDateTime.now();
        } catch (SQLException e) {
            return LocalDateTime.now();
        }
    }

    public static LocalDateTime safeGetLocalDateTime(ResultSet rs, int columnIndex) {
        try {
            Timestamp ts = rs.getTimestamp(columnIndex);
            return ts != null ? ts.toLocalDateTime() : LocalDateTime.now();
        } catch (SQLException e) {
            return LocalDateTime.now();
        }
    }

    public static LocalDate safeGetLocalDate(ResultSet rs, String columnName) {
        try {
            java.sql.Date date = rs.getDate(columnName);
            return date != null ? date.toLocalDate() : LocalDate.now();
        } catch (SQLException e) {
            return LocalDate.now();
        }
    }

    public static LocalDate safeGetLocalDate(ResultSet rs, int columnIndex) {
        try {
            java.sql.Date date = rs.getDate(columnIndex);
            return date != null ? date.toLocalDate() : LocalDate.now();
        } catch (SQLException e) {
            return LocalDate.now();
        }
    }

    public static boolean safeGetBoolean(ResultSet rs, String columnName) {
        try {
            return rs.getBoolean(columnName);
        } catch (SQLException e) {
            return false;
        }
    }

    public static boolean safeGetBoolean(ResultSet rs, int columnIndex) {
        try {
            return rs.getBoolean(columnIndex);
        } catch (SQLException e) {
            return false;
        }
    }
}
