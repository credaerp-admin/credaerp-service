package com.saitech.pos.util;

import com.saitech.pos.dao.LicenseDAO;
import com.saitech.pos.model.LicenseInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/**
 * Local support utility to export the currently installed license key and metadata
 * from a client machine without changing license tenure.
 */
public class LicenseRecoveryUtil {
    private static final Logger logger = LoggerFactory.getLogger(LicenseRecoveryUtil.class);

    public static void main(String[] args) {
        try (Scanner scanner = new Scanner(System.in)) {
            System.out.println("\n========================================");
            System.out.println("   ArogyaPOS License Recovery Utility");
            System.out.println("========================================\n");

            System.out.println("This tool exports the currently installed license from the local machine.");
            System.out.print("Type RECOVER to continue: ");
            String confirm = scanner.nextLine();
            if (!"RECOVER".equalsIgnoreCase(confirm != null ? confirm.trim() : "")) {
                System.out.println("Aborted.");
                return;
            }

            DatabaseInitializer.initialize();
            SupportTenantResolver.TenantOption selectedTenant = SupportTenantResolver.chooseTenant(
                    SupportTenantResolver.findLicensedTenants(),
                    scanner,
                    "license recovery",
                    1);
            int tenantId = selectedTenant.tenantId();
            TenantContext.setCurrentTenantId(tenantId);

            LicenseDAO licenseDAO = new LicenseDAO();
            LicenseInfo license = licenseDAO.getActiveLicense();
            if (license == null) {
                System.out.println("No active license found for tenant " + tenantId + ".");
                return;
            }

            System.out.println("\nInstalled license found:");
            System.out.println("Pharmacy: " + license.getPharmacyName());
            System.out.println("Plan: " + license.getLicenseType());
            System.out.println("Expiry: " + license.getExpiryDate());
            System.out.println("Machine ID: " + license.getHardwareFingerprint());
            System.out.println("Key suffix: " + maskKeySuffix(license.getLicenseKey()));

            System.out.print("\nExport full installed license key to a secure local file? (y/n): ");
            String export = scanner.nextLine();
            if (!"y".equalsIgnoreCase(export != null ? export.trim() : "")) {
                System.out.println("No file exported.");
                return;
            }

            File configDir = new File(System.getProperty("user.home"), "ArogyaPOS");
            if (!FileSecurityUtil.ensureOwnerOnlyDirectory(configDir)) {
                System.out.println("FAILED: Could not secure support directory.");
                return;
            }

            File outputFile = new File(configDir, "license_recovery_tenant_" + tenantId + ".txt");
            String content = buildExportContent(tenantId, license);
            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
            if (!FileSecurityUtil.ensureOwnerOnlyFile(outputFile)) {
                System.out.println("FAILED: License file written but could not secure permissions.");
                return;
            }

            System.out.println("SUCCESS: License exported to:");
            System.out.println(outputFile.getAbsolutePath());
            System.out.println("You can reuse this same key on the same machine without reducing tenure.");
        } catch (Exception e) {
            System.err.println("CRITICAL ERROR: " + e.getMessage());
            logger.error("License recovery failed", e);
        } finally {
            DatabaseUtil.closePool();
        }
    }

    private static String buildExportContent(int tenantId, LicenseInfo license) {
        return "ArogyaPOS Installed License Recovery\n"
                + "Tenant ID: " + tenantId + "\n"
                + "Pharmacy: " + license.getPharmacyName() + "\n"
                + "Plan: " + license.getLicenseType() + "\n"
                + "Expiry: " + license.getExpiryDate() + "\n"
                + "Machine ID: " + license.getHardwareFingerprint() + "\n"
                + "License Key:\n"
                + (license.getLicenseKey() != null ? license.getLicenseKey() : "") + "\n";
    }

    private static String maskKeySuffix(String licenseKey) {
        if (licenseKey == null || licenseKey.isBlank()) {
            return "Unavailable";
        }
        int visible = Math.min(12, licenseKey.length());
        return "..." + licenseKey.substring(licenseKey.length() - visible);
    }
}
