package com.saitech.pos.util.tools;

import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.util.LicenseManager;
import java.util.Scanner;

/**
 * Standalone tool to recover or re-inject a license key directly into the database.
 * This tool should be used for out-of-band recovery when the UI is inaccessible 
 * or for automated system restores.
 */
public class LicenseRecoveryTool {

    public static void main(String[] args) {
        System.out.println("========================================");
        System.out.println("   ArogyaPOS License Recovery Tool      ");
        System.out.println("========================================");
        System.out.println("Machine ID: " + LicenseManager.getHardwareFingerprint());
        System.out.println("----------------------------------------");

        Scanner scanner = new Scanner(System.in);
        System.out.println("Please paste your license key below:");
        String licenseKey = scanner.nextLine().trim();

        if (licenseKey.isEmpty()) {
            System.err.println("Error: License key cannot be empty.");
            return;
        }

        // Normalize the key (remove whitespace/newlines)
        licenseKey = licenseKey.replaceAll("\\s+", "");

        try {
            System.out.println("Validating and activating license...");
            LicenseInfo info = LicenseManager.activateLicense(licenseKey);

            if (info != null) {
                System.out.println("SUCCESS: License recovered successfully.");
                System.out.println("Pharmacy: " + info.getPharmacyName());
                System.out.println("Plan    : " + info.getLicenseType());
                System.out.println("Expiry  : " + info.getExpiryDate());
                System.out.println("Tenure  : " + info.getDaysRemaining() + " days remaining.");
                System.out.println("----------------------------------------");
                System.out.println("You can now start ArogyaPOS.");
            } else {
                System.err.println("FAILURE: Invalid license key.");
                System.err.println("Ensure the key matches this Machine ID: " + LicenseManager.getHardwareFingerprint());
            }
        } catch (Exception e) {
            System.err.println("FATAL ERROR: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
