package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Vendor-side tenant selection helper for support utilities.
 * This stays out of the client runtime jar.
 */
public final class SupportTenantResolver {
    private static final Logger logger = LoggerFactory.getLogger(SupportTenantResolver.class);

    private SupportTenantResolver() {
    }

    public static List<TenantOption> findUserTenants() {
        String sql = """
                SELECT u.tenant_id,
                       COALESCE(MAX(cs.pharmacy_name), 'Tenant ' || u.tenant_id) AS tenant_name,
                       COUNT(*) AS record_count
                FROM app_user u
                LEFT JOIN company_settings cs ON cs.tenant_id = u.tenant_id
                GROUP BY u.tenant_id
                ORDER BY u.tenant_id
                """;
        return loadTenantOptions(sql);
    }

    public static List<TenantOption> findLicensedTenants() {
        String sql = """
                SELECT l.tenant_id,
                       COALESCE(MAX(l.pharmacy_name), MAX(cs.pharmacy_name), 'Tenant ' || l.tenant_id) AS tenant_name,
                       COUNT(*) AS record_count
                FROM license_info l
                LEFT JOIN company_settings cs ON cs.tenant_id = l.tenant_id
                GROUP BY l.tenant_id
                ORDER BY l.tenant_id
                """;
        return loadTenantOptions(sql);
    }

    public static TenantOption chooseTenant(List<TenantOption> options, Scanner scanner, String purpose, int fallbackTenantId) {
        if (options == null || options.isEmpty()) {
            System.out.println("No tenant list could be detected for " + purpose + ". Defaulting to tenant " + fallbackTenantId + ".");
            return new TenantOption(fallbackTenantId, "Tenant " + fallbackTenantId, 0);
        }

        if (options.size() == 1) {
            TenantOption onlyOption = options.get(0);
            System.out.println("Detected tenant: " + formatOption(onlyOption));
            return onlyOption;
        }

        System.out.println("Detected tenants for " + purpose + ":");
        for (int i = 0; i < options.size(); i++) {
            System.out.println((i + 1) + ". " + formatOption(options.get(i)));
        }
        System.out.print("Choose tenant number (press Enter for " + options.get(0).tenantId() + "): ");
        String input = scanner.nextLine();
        if (input == null || input.trim().isEmpty()) {
            return options.get(0);
        }
        try {
            int index = Integer.parseInt(input.trim());
            if (index >= 1 && index <= options.size()) {
                return options.get(index - 1);
            }
        } catch (NumberFormatException e) {
            logger.warn("Invalid tenant selector input: {}", input);
        }

        System.out.println("Invalid selection. Defaulting to " + formatOption(options.get(0)) + ".");
        return options.get(0);
    }

    private static List<TenantOption> loadTenantOptions(String sql) {
        List<TenantOption> options = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                options.add(new TenantOption(
                        rs.getInt("tenant_id"),
                        rs.getString("tenant_name"),
                        rs.getInt("record_count")));
            }
        } catch (SQLException e) {
            logger.error("Failed to resolve support tenant list", e);
        }
        return options;
    }

    private static String formatOption(TenantOption option) {
        return option.tenantName() + " [tenant " + option.tenantId() + ", records " + option.recordCount() + "]";
    }

    public record TenantOption(int tenantId, String tenantName, int recordCount) {
    }
}
