package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class HsnMappingDAO {
    private static final Logger logger = LoggerFactory.getLogger(HsnMappingDAO.class);
    private static final String NORMALIZED_HSN_EXPR = "regexp_replace(COALESCE(%s, ''), '[^0-9]', '', 'g')";
    private static final String NORMALIZED_TEXT_EXPR = "regexp_replace(UPPER(TRIM(COALESCE(%s, ''))), '\\\\s+', ' ', 'g')";
    private static final String VALID_HSN_CONDITION = NORMALIZED_HSN_EXPR + " ~ '^(\\\\d{4}|\\\\d{6}|\\\\d{8})$'";
    private static final String INVALID_HSN_CONDITION = "NOT (" + VALID_HSN_CONDITION + ")";

    public record CoverageStats(
            int itemTotal,
            int itemMapped,
            int itemPending,
            int medicineTotal,
            int medicineMapped,
            int medicinePending,
            int hsnMasterCount) {
    }

    public record MappingSummary(
            int medicineFromItemBrand,
            int medicineFromGenericManufacturer,
            int medicineFromGeneric,
            int itemFromMedicineBrand,
            int itemFromGenericManufacturer,
            int itemFromGeneric,
            int unresolvedItems,
            int unresolvedMedicine) {
    }

    public record HsnSuggestion(String hsnCode, String source) {
    }

    public CoverageStats getCoverageStats() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            int tenantId = TenantContext.getCurrentTenantId();
            int itemTotal = count(conn, "SELECT COUNT(*) FROM item WHERE tenant_id = ?", tenantId);
            int itemMapped = count(conn,
                    "SELECT COUNT(*) FROM item WHERE tenant_id = ? AND " + validCondition("hsn_code"),
                    tenantId);
            int medicineTotal = count(conn, "SELECT COUNT(*) FROM medicine_master");
            int medicineMapped = count(conn,
                    "SELECT COUNT(*) FROM medicine_master WHERE " + validCondition("hsn_code"));
            int hsnMasterCount = count(conn, "SELECT COUNT(*) FROM hsn_master");
            return new CoverageStats(
                    itemTotal,
                    itemMapped,
                    Math.max(0, itemTotal - itemMapped),
                    medicineTotal,
                    medicineMapped,
                    Math.max(0, medicineTotal - medicineMapped),
                    hsnMasterCount);
        } catch (SQLException e) {
            logger.error("Error collecting HSN coverage stats", e);
            return new CoverageStats(0, 0, 0, 0, 0, 0, 0);
        }
    }

    public MappingSummary applyBestEffortMappings() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int tenantId = TenantContext.getCurrentTenantId();
                int medicineFromItemBrand = updateMedicineMasterFromItemBrand(conn, tenantId);
                int medicineFromGenericManufacturer = updateMedicineMasterFromGenericManufacturer(conn);
                int medicineFromGeneric = updateMedicineMasterFromGeneric(conn);
                int itemFromMedicineBrand = updateItemFromMedicineBrand(conn, tenantId);
                int itemFromGenericManufacturer = updateItemFromGenericManufacturer(conn, tenantId);
                int itemFromGeneric = updateItemFromGeneric(conn, tenantId);

                conn.commit();

                CoverageStats stats = getCoverageStats();
                return new MappingSummary(
                        medicineFromItemBrand,
                        medicineFromGenericManufacturer,
                        medicineFromGeneric,
                        itemFromMedicineBrand,
                        itemFromGenericManufacturer,
                        itemFromGeneric,
                        stats.itemPending(),
                        stats.medicinePending());
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(originalAutoCommit);
            }
        } catch (SQLException e) {
            logger.error("Error applying best-effort HSN mappings", e);
            return new MappingSummary(0, 0, 0, 0, 0, 0, 0, 0);
        }
    }

    public HsnSuggestion findBestSpecificHsn(String itemName, String genericName, String manufacturerName) {
        String normalizedItemName = normalizeLookupKey(itemName);
        String normalizedGenericName = normalizeLookupKey(genericName);
        String normalizedManufacturerName = normalizeLookupKey(manufacturerName);
        int tenantId = TenantContext.getCurrentTenantId();

        List<SuggestionRule> rules = new ArrayList<>();
        if (!normalizedItemName.isEmpty() && !normalizedManufacturerName.isEmpty()) {
            rules.add(new SuggestionRule(
                    "medicine master trade + manufacturer",
                    """
                    SELECT %s AS normalized_hsn
                    FROM medicine_master mm
                    WHERE %s
                      AND %s = ?
                      AND %s = ?
                    """.formatted(normalizedExpr("mm.hsn_code"), validCondition("mm.hsn_code"),
                            normalizedTextExpr("mm.brand_name"), normalizedTextExpr("mm.manufacturer_name")),
                    normalizedItemName,
                    normalizedManufacturerName));
            rules.add(new SuggestionRule(
                    "existing items trade + manufacturer",
                    """
                    SELECT %s AS normalized_hsn
                    FROM item i
                    LEFT JOIN manufacturer m ON m.id = i.manufacturer_id
                    WHERE i.tenant_id = ?
                      AND %s
                      AND %s = ?
                      AND %s = ?
                    """.formatted(normalizedExpr("i.hsn_code"), validCondition("i.hsn_code"),
                            normalizedTextExpr("i.name"), normalizedTextExpr("m.name")),
                    tenantId,
                    normalizedItemName,
                    normalizedManufacturerName));
        }
        if (!normalizedItemName.isEmpty()) {
            rules.add(new SuggestionRule(
                    "medicine master trade",
                    """
                    SELECT %s AS normalized_hsn
                    FROM medicine_master mm
                    WHERE %s
                      AND %s = ?
                    """.formatted(normalizedExpr("mm.hsn_code"), validCondition("mm.hsn_code"),
                            normalizedTextExpr("mm.brand_name")),
                    normalizedItemName));
            rules.add(new SuggestionRule(
                    "existing items trade",
                    """
                    SELECT %s AS normalized_hsn
                    FROM item i
                    WHERE i.tenant_id = ?
                      AND %s
                      AND %s = ?
                    """.formatted(normalizedExpr("i.hsn_code"), validCondition("i.hsn_code"),
                            normalizedTextExpr("i.name")),
                    tenantId,
                    normalizedItemName));
        }
        if (!normalizedGenericName.isEmpty() && !normalizedManufacturerName.isEmpty()) {
            rules.add(new SuggestionRule(
                    "medicine master generic + manufacturer",
                    """
                    SELECT %s AS normalized_hsn
                    FROM medicine_master mm
                    WHERE %s
                      AND %s = ?
                      AND %s = ?
                    """.formatted(normalizedExpr("mm.hsn_code"), validCondition("mm.hsn_code"),
                            normalizedTextExpr("mm.generic_name"), normalizedTextExpr("mm.manufacturer_name")),
                    normalizedGenericName,
                    normalizedManufacturerName));
            rules.add(new SuggestionRule(
                    "existing items generic + manufacturer",
                    """
                    SELECT %s AS normalized_hsn
                    FROM item i
                    LEFT JOIN manufacturer m ON m.id = i.manufacturer_id
                    WHERE i.tenant_id = ?
                      AND %s
                      AND %s = ?
                      AND %s = ?
                    """.formatted(normalizedExpr("i.hsn_code"), validCondition("i.hsn_code"),
                            normalizedTextExpr("i.generic_name"), normalizedTextExpr("m.name")),
                    tenantId,
                    normalizedGenericName,
                    normalizedManufacturerName));
        }
        if (!normalizedGenericName.isEmpty()) {
            rules.add(new SuggestionRule(
                    "medicine master generic",
                    """
                    SELECT %s AS normalized_hsn
                    FROM medicine_master mm
                    WHERE %s
                      AND %s = ?
                    """.formatted(normalizedExpr("mm.hsn_code"), validCondition("mm.hsn_code"),
                            normalizedTextExpr("mm.generic_name")),
                    normalizedGenericName));
            rules.add(new SuggestionRule(
                    "existing items generic",
                    """
                    SELECT %s AS normalized_hsn
                    FROM item i
                    WHERE i.tenant_id = ?
                      AND %s
                      AND %s = ?
                    """.formatted(normalizedExpr("i.hsn_code"), validCondition("i.hsn_code"),
                            normalizedTextExpr("i.generic_name")),
                    tenantId,
                    normalizedGenericName));
        }

        if (rules.isEmpty()) {
            return null;
        }

        try (Connection conn = DatabaseUtil.getConnection()) {
            for (SuggestionRule rule : rules) {
                String suggestedCode = findUniqueSpecificCode(conn, rule.querySql(), rule.params());
                if (suggestedCode != null) {
                    return new HsnSuggestion(suggestedCode, rule.source());
                }
            }
        } catch (SQLException e) {
            logger.error("Error suggesting specific HSN for item='{}', generic='{}', manufacturer='{}'",
                    itemName, genericName, manufacturerName, e);
        }
        return null;
    }

    public static boolean shouldAutoReplaceCurrent(String currentHsn, String candidateHsn) {
        String normalizedCurrent = HsnMasterDAO.normalizeHsnCode(currentHsn);
        String normalizedCandidate = HsnMasterDAO.normalizeHsnCode(candidateHsn);
        if (!HsnMasterDAO.isReportableHsnCode(normalizedCandidate) || normalizedCandidate.length() < 6) {
            return false;
        }
        if (!HsnMasterDAO.isReportableHsnCode(normalizedCurrent)) {
            return true;
        }
        if (normalizedCurrent.length() >= 6) {
            return false;
        }
        return normalizedCandidate.startsWith(normalizedCurrent);
    }

    public int exportUnresolvedReviewCsv(File file) {
        if (file == null) {
            return 0;
        }

        String sql = """
                SELECT 'ITEM_MASTER' AS source,
                       i.name AS brand_name,
                       i.generic_name,
                       COALESCE(m.name, '') AS manufacturer_name,
                       NULL::text AS category_name,
                       COALESCE(i.hsn_code, '') AS current_hsn,
                       COALESCE(i.generic_name, i.name, '') AS lookup_hint
                FROM item i
                LEFT JOIN manufacturer m ON m.id = i.manufacturer_id
                WHERE i.tenant_id = ?
                  AND %s
                UNION ALL
                SELECT 'MEDICINE_MASTER' AS source,
                       mm.brand_name,
                       mm.generic_name,
                       mm.manufacturer_name,
                       mm.category_name,
                       COALESCE(mm.hsn_code, '') AS current_hsn,
                       COALESCE(mm.generic_name, mm.brand_name, '') AS lookup_hint
                FROM medicine_master mm
                WHERE %s
                ORDER BY source, brand_name
                """.formatted(invalidCondition("i.hsn_code"), invalidCondition("mm.hsn_code"));

        int rows = 0;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             PrintWriter writer = new PrintWriter(file)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            writer.println("source,brand_name,generic_name,manufacturer_name,category_name,current_hsn,lookup_hint");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    writer.printf("%s,%s,%s,%s,%s,%s,%s%n",
                            csv(rs.getString("source")),
                            csv(rs.getString("brand_name")),
                            csv(rs.getString("generic_name")),
                            csv(rs.getString("manufacturer_name")),
                            csv(rs.getString("category_name")),
                            csv(rs.getString("current_hsn")),
                            csv(rs.getString("lookup_hint")));
                    rows++;
                }
            }
        } catch (Exception e) {
            logger.error("Error exporting unresolved HSN review CSV", e);
            return 0;
        }
        return rows;
    }

    private int updateMedicineMasterFromItemBrand(Connection conn, int tenantId) throws SQLException {
        String sql = """
                UPDATE medicine_master mm
                   SET hsn_code = src.hsn_code
                  FROM (
                        SELECT UPPER(TRIM(i.name)) AS brand_key,
                               MIN(%s) AS hsn_code
                          FROM item i
                         WHERE i.tenant_id = ?
                           AND %s
                           AND i.name IS NOT NULL
                           AND TRIM(i.name) <> ''
                         GROUP BY UPPER(TRIM(i.name))
                        HAVING COUNT(DISTINCT %s) = 1
                  ) src
                 WHERE %s
                   AND UPPER(TRIM(mm.brand_name)) = src.brand_key
                """.formatted(
                normalizedExpr("i.hsn_code"),
                validCondition("i.hsn_code"),
                normalizedExpr("i.hsn_code"),
                invalidCondition("mm.hsn_code"));
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            return ps.executeUpdate();
        }
    }

    private int updateMedicineMasterFromGenericManufacturer(Connection conn) throws SQLException {
        String sql = """
                UPDATE medicine_master mm
                   SET hsn_code = src.hsn_code
                  FROM (
                        SELECT UPPER(TRIM(generic_name)) AS generic_key,
                               UPPER(TRIM(manufacturer_name)) AS manufacturer_key,
                               MIN(%s) AS hsn_code
                          FROM medicine_master
                         WHERE %s
                           AND generic_name IS NOT NULL AND TRIM(generic_name) <> ''
                           AND manufacturer_name IS NOT NULL AND TRIM(manufacturer_name) <> ''
                         GROUP BY UPPER(TRIM(generic_name)), UPPER(TRIM(manufacturer_name))
                        HAVING COUNT(DISTINCT %s) = 1
                  ) src
                 WHERE %s
                   AND UPPER(TRIM(COALESCE(mm.generic_name, ''))) = src.generic_key
                   AND UPPER(TRIM(COALESCE(mm.manufacturer_name, ''))) = src.manufacturer_key
                """.formatted(
                normalizedExpr("hsn_code"),
                validCondition("hsn_code"),
                normalizedExpr("hsn_code"),
                invalidCondition("mm.hsn_code"));
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            return ps.executeUpdate();
        }
    }

    private int updateMedicineMasterFromGeneric(Connection conn) throws SQLException {
        String sql = """
                UPDATE medicine_master mm
                   SET hsn_code = src.hsn_code
                  FROM (
                        SELECT UPPER(TRIM(generic_name)) AS generic_key,
                               MIN(%s) AS hsn_code
                          FROM medicine_master
                         WHERE %s
                           AND generic_name IS NOT NULL AND TRIM(generic_name) <> ''
                         GROUP BY UPPER(TRIM(generic_name))
                        HAVING COUNT(DISTINCT %s) = 1
                  ) src
                 WHERE %s
                   AND UPPER(TRIM(COALESCE(mm.generic_name, ''))) = src.generic_key
                """.formatted(
                normalizedExpr("hsn_code"),
                validCondition("hsn_code"),
                normalizedExpr("hsn_code"),
                invalidCondition("mm.hsn_code"));
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            return ps.executeUpdate();
        }
    }

    private int updateItemFromMedicineBrand(Connection conn, int tenantId) throws SQLException {
        String sql = """
                UPDATE item i
                   SET hsn_code = src.hsn_code
                  FROM (
                        SELECT UPPER(TRIM(mm.brand_name)) AS brand_key,
                               MIN(%s) AS hsn_code
                          FROM medicine_master mm
                         WHERE %s
                           AND mm.brand_name IS NOT NULL AND TRIM(mm.brand_name) <> ''
                         GROUP BY UPPER(TRIM(mm.brand_name))
                        HAVING COUNT(DISTINCT %s) = 1
                  ) src
                 WHERE i.tenant_id = ?
                   AND %s
                   AND UPPER(TRIM(i.name)) = src.brand_key
                """.formatted(
                normalizedExpr("mm.hsn_code"),
                validCondition("mm.hsn_code"),
                normalizedExpr("mm.hsn_code"),
                invalidCondition("i.hsn_code"));
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            return ps.executeUpdate();
        }
    }

    private int updateItemFromGenericManufacturer(Connection conn, int tenantId) throws SQLException {
        String sql = """
                UPDATE item i
                   SET hsn_code = src.hsn_code
                  FROM manufacturer m,
                       (
                        SELECT UPPER(TRIM(mm.generic_name)) AS generic_key,
                               UPPER(TRIM(mm.manufacturer_name)) AS manufacturer_key,
                               MIN(%s) AS hsn_code
                          FROM medicine_master mm
                         WHERE %s
                           AND mm.generic_name IS NOT NULL AND TRIM(mm.generic_name) <> ''
                           AND mm.manufacturer_name IS NOT NULL AND TRIM(mm.manufacturer_name) <> ''
                        GROUP BY UPPER(TRIM(mm.generic_name)), UPPER(TRIM(mm.manufacturer_name))
                        HAVING COUNT(DISTINCT %s) = 1
                  ) src
                 WHERE i.tenant_id = ?
                   AND %s
                   AND i.manufacturer_id = m.id
                   AND UPPER(TRIM(COALESCE(i.generic_name, ''))) = src.generic_key
                   AND UPPER(TRIM(COALESCE(m.name, ''))) = src.manufacturer_key
                """.formatted(
                normalizedExpr("mm.hsn_code"),
                validCondition("mm.hsn_code"),
                normalizedExpr("mm.hsn_code"),
                invalidCondition("i.hsn_code"));
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            return ps.executeUpdate();
        }
    }

    private int updateItemFromGeneric(Connection conn, int tenantId) throws SQLException {
        String sql = """
                UPDATE item i
                   SET hsn_code = src.hsn_code
                  FROM (
                        SELECT UPPER(TRIM(mm.generic_name)) AS generic_key,
                               MIN(%s) AS hsn_code
                          FROM medicine_master mm
                         WHERE %s
                           AND mm.generic_name IS NOT NULL AND TRIM(mm.generic_name) <> ''
                         GROUP BY UPPER(TRIM(mm.generic_name))
                        HAVING COUNT(DISTINCT %s) = 1
                  ) src
                 WHERE i.tenant_id = ?
                   AND %s
                   AND UPPER(TRIM(COALESCE(i.generic_name, ''))) = src.generic_key
                """.formatted(
                normalizedExpr("mm.hsn_code"),
                validCondition("mm.hsn_code"),
                normalizedExpr("mm.hsn_code"),
                invalidCondition("i.hsn_code"));
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            return ps.executeUpdate();
        }
    }

    private int count(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private String normalizedExpr(String fieldExpression) {
        return NORMALIZED_HSN_EXPR.formatted(fieldExpression);
    }

    private String validCondition(String fieldExpression) {
        return VALID_HSN_CONDITION.formatted(fieldExpression);
    }

    private String invalidCondition(String fieldExpression) {
        return INVALID_HSN_CONDITION.formatted(fieldExpression);
    }

    private String findUniqueSpecificCode(Connection conn, String baseQuery, Object... params) throws SQLException {
        String eightDigit = findUniqueProjectedCode(conn, baseQuery, 8, params);
        if (eightDigit != null) {
            return eightDigit;
        }
        return findUniqueProjectedCode(conn, baseQuery, 6, params);
    }

    private String findUniqueProjectedCode(Connection conn, String baseQuery, int targetLength, Object... params)
            throws SQLException {
        String projection = targetLength == 8
                ? "CASE WHEN LENGTH(normalized_hsn) >= 8 THEN SUBSTRING(normalized_hsn FROM 1 FOR 8) END"
                : "CASE WHEN LENGTH(normalized_hsn) >= 6 THEN SUBSTRING(normalized_hsn FROM 1 FOR 6) END";
        String sql = """
                SELECT candidate_hsn
                FROM (
                    SELECT %s AS candidate_hsn
                    FROM (%s) base_matches
                ) projected
                WHERE candidate_hsn IS NOT NULL
                GROUP BY candidate_hsn
                ORDER BY candidate_hsn
                """.formatted(projection, baseQuery);

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                String candidate = null;
                int distinctCount = 0;
                while (rs.next()) {
                    distinctCount++;
                    if (distinctCount > 1) {
                        return null;
                    }
                    candidate = HsnMasterDAO.normalizeHsnCode(rs.getString("candidate_hsn"));
                }
                return candidate;
            }
        }
    }

    private String normalizeLookupKey(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toUpperCase();
    }

    private String normalizedTextExpr(String fieldExpression) {
        return NORMALIZED_TEXT_EXPR.formatted(fieldExpression);
    }

    private String csv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private record SuggestionRule(String source, String querySql, Object... params) {
    }
}
