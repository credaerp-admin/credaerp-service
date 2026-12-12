package com.saitech.pos.util;

import com.saitech.pos.dao.LicenseDAO;
import com.saitech.pos.model.LicenseFeature;
import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.model.LicensePlan;
import com.saitech.pos.model.ProductProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Manages offline license validation for CredaERP.
 * 
 * License Key Format: BASE64(payload|SIG|rsaSignatureBase64)
 * Payload: pharmacyName|hardwareFingerprint|expiryDate|licenseType|maxUsers|productProfile
 * 
 * The license key is verified locally using the embedded RSA public key.
 * Anti-tampering: compares system clock against last-validated timestamp.
 *
 * Machine binding is enforced at activation time. Ongoing offline use relies on
 * the persisted signed license plus expiry validation so transient network changes
 * do not block a live business installation.
 */
public class LicenseManager {
    private static final Logger logger = LoggerFactory.getLogger(LicenseManager.class);
    
    // RSA Public Key for verification. This can be safely public.
    private static final String RSA_PUBLIC_KEY = 
        "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAkkfC99qHyNZ/6b/Bex3+1fnE0Lj7AloT" +
        "82ZjvP3oPeIXUMY7iWKBVDfTx/anowszKOmhCDSmPv1YPTIjXluOyrXbxsvyDCmFrKiHLad0vGFO" +
        "JUwjC70Gf+lc5DOlsUWMOhauHIDiLiJRFNDVHiEjv/Xc2mpJK1/QP1ImCP4AtjqTrOP/H2zvRKkS" +
        "/hEB8x1JsBlKqaEsTGukjYaifdIvJv9ywjrvFOGYRsPp+pIbK6iAP1eKpv7g3Vbpk6x/2vxENacj" +
        "vnMUPerpDCkgsai4X3bx4QrRcyJQm/H3d/gYtGIV8N+42W7N3+MFt/g14/F5yTVRoowOcDsUAiSG" +
        "1S2AIwIDAQAB";

    private static final int CLOCK_TAMPER_TOLERANCE_HOURS = 48;
    private static final int PROCESS_TIMEOUT_SECONDS = 3;
    private static final String MACHINE_ID_OVERRIDE_PROPERTY = "pos.license.machineId";
    private static final String MACHINE_ID_OVERRIDE_ENV = "CREDAERP_MACHINE_ID";
    private static final Pattern MAC_IOREG_PATTERN = Pattern.compile("\"IOPlatformUUID\"\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern WINDOWS_MACHINE_GUID_PATTERN = Pattern.compile("MachineGuid\\s+REG_SZ\\s+(.+)");
    
    private static LicenseInfo cachedLicense = null;
    private static String cachedFingerprint = null;
    
    private static LicenseDAO licenseDAO = new LicenseDAO();

    /**
     * Generate hardware fingerprint for this machine.
     * Prefers a stable OS machine identifier instead of live network MAC state,
     * because Wi-Fi private/random MACs can change by network.
     */
    public static String getHardwareFingerprint() {
        if (cachedFingerprint != null) return cachedFingerprint;
        
        try {
            String seed = resolveFingerprintSeed();
            cachedFingerprint = hashFingerprint(seed);
            return cachedFingerprint;
        } catch (Exception e) {
            logger.error("Failed to generate hardware fingerprint", e);
            // Fallback fingerprint using username + OS
            String fallback = System.getProperty("user.name") + "|" + 
                              System.getProperty("os.name") + "|" +
                              System.getProperty("os.arch");
            try {
                cachedFingerprint = hashFingerprint(fallback);
            } catch (Exception ex) {
                cachedFingerprint = "FALLBACK-" + fallback.hashCode();
            }
            return cachedFingerprint;
        }
    }

    /**
     * Validate a license key and activate it.
     * 
     * @param licenseKey The full license key string
     * @return LicenseInfo if valid, null if invalid
     */
    public static LicenseInfo activateLicense(String licenseKey) {
        try {
            // Decode the license key
            LicenseInfo info = decodeLicenseKey(licenseKey);
            if (info == null) {
                logger.warn("Invalid license key format");
                return null;
            }

            if (!isProductCompatible(info.getProductProfile())) {
                logger.warn("License product mismatch. License: {}, Installed: {}",
                        info.getProductProfile(), getExpectedProductProfile());
                return null;
            }
            
            // Verify hardware fingerprint
            String currentFp = getHardwareFingerprint();
            if (!currentFp.equals(info.getHardwareFingerprint())) {
                logger.warn("License hardware fingerprint mismatch. Expected: {}, Got: {}", 
                    info.getHardwareFingerprint(), currentFp);
                return null;
            }
            
            // Verify expiry
            if (info.getExpiryDate().isBefore(LocalDate.now())) {
                logger.warn("License has already expired: {}", info.getExpiryDate());
                return null;
            }
            
            LicenseInfo current = getLicenseInfo();
            if (current != null && !current.isExpired()) {
                LocalDate scheduledStart = current.getExpiryDate().plusDays(1);
                if (!info.getExpiryDate().isAfter(current.getExpiryDate())) {
                    logger.warn("Renewal expiry {} is not after current expiry {}",
                            info.getExpiryDate(), current.getExpiryDate());
                    return null;
                }
                if (!info.getExpiryDate().isAfter(scheduledStart.minusDays(1))) {
                    logger.warn("Renewal expiry {} is before its scheduled start {}",
                            info.getExpiryDate(), scheduledStart);
                    return null;
                }
                info.setActivationDate(scheduledStart);
                info.setLastValidatedAt(LocalDateTime.now());
                if (!licenseDAO.stagePendingLicense(info, scheduledStart)) {
                    logger.error("License validation passed but renewal staging failed.");
                    return null;
                }
                logger.info("License renewal staged for '{}' from {}. Expires: {}",
                        info.getPharmacyName(), scheduledStart, info.getExpiryDate());
                return info;
            }

            // No live license remains: activate immediately. This also clears
            // any older pending renewal through saveLicense's replacement.
            info.setActivationDate(LocalDate.now());
            info.setLastValidatedAt(LocalDateTime.now());
            if (!licenseDAO.saveLicense(info)) {
                logger.error("License validation passed but persistence failed.");
                return null;
            }

            cachedLicense = info;
            logger.info("License activated successfully for '{}'. Expires: {}",
                info.getPharmacyName(), info.getExpiryDate());
            return info;
            
        } catch (Exception e) {
            logger.error("License activation failed", e);
            return null;
        }
    }

    /**
     * Check if current license is valid.
     * Loads from DB if not cached.
     */
    public static boolean isLicenseValid() {
        // Training is an isolated replica of the licensed production workspace.
        // It must expose the same modules without making training depend on a
        // second license record in the sandbox database.
        if (SessionManager.isTrainingMode()) {
            return true;
        }
        LicenseInfo license = getLicenseInfo();
        if (license == null) return false;

        LicenseInfo decoded = decodeLicenseKey(license.getLicenseKey());
        if (decoded == null) {
            logger.warn("Stored license could not be decoded or signature verification failed.");
            return false;
        }
        if (!isProductCompatible(decoded.getProductProfile())) {
            logger.warn("Stored license product mismatch. License: {}, Installed: {}",
                    decoded.getProductProfile(), getExpectedProductProfile());
            return false;
        }
        if (decoded.getExpiryDate() == null || decoded.getExpiryDate().isBefore(LocalDate.now())) {
            return false;
        }

        String currentFp = getHardwareFingerprint();
        boolean fingerprintMatches = currentFp.equals(decoded.getHardwareFingerprint())
                || currentFp.equals(license.getHardwareFingerprint());
        if (!fingerprintMatches) {
            logger.warn("Installed license fingerprint mismatch. Stored: {}, Current: {}. "
                            + "Allowing signed installed license to continue for offline reliability.",
                    license.getHardwareFingerprint(), currentFp);
        }
        
        // Anti-tampering: check if system clock has been rolled back
        if (license.getLastValidatedAt() != null) {
            LocalDateTime lastValidated = license.getLastValidatedAt();
            LocalDateTime now = LocalDateTime.now();
            long hoursDiff = java.time.Duration.between(now, lastValidated).toHours();
            if (hoursDiff > CLOCK_TAMPER_TOLERANCE_HOURS) {
                logger.error("Clock tampering detected! System time appears to have been rolled back by {} hours", hoursDiff);
                return false;
            }
        }
        
        // Update last validated timestamp
        license.setLastValidatedAt(LocalDateTime.now());
        licenseDAO.updateLastValidated(license.getId());
        
        return true;
    }

    /**
     * Stable, non-secret cloud subject for this licensed installation.
     * The signed license key itself contains an expiry date and changes on
     * renewal, so it must not be used as a Firestore document path.
     */
    public static String getCloudLicenseSubject() {
        LicenseInfo license = getLicenseInfo();
        if (license == null || license.getLicenseKey() == null
                || license.getLicenseKey().isBlank()) return null;

        // Always derive the cloud subject from the signed license payload. Older
        // installations may have a null product_profile column because that
        // field was added after the original license was activated. Reading the
        // persisted projection alone would then produce a blank subject even
        // though the signed retail license contains all required values.
        LicenseInfo signedLicense = decodeLicenseKey(license.getLicenseKey());
        String hardwareFingerprint = signedLicense != null
                ? signedLicense.getHardwareFingerprint() : license.getHardwareFingerprint();
        ProductProfile productProfile = signedLicense != null
                ? signedLicense.getProductProfile() : license.getProductProfile();
        if (hardwareFingerprint == null || hardwareFingerprint.isBlank()
                || productProfile == null || !isProductCompatible(productProfile)) return null;
        return sha256Hex("credaerp-cloud-license-subject|"
                + hardwareFingerprint + "|" + productProfile.name());
    }

    /** Digest for audit/provisioning metadata; the raw license key never leaves the desktop. */
    public static String getLicenseKeyDigest() {
        LicenseInfo license = getLicenseInfo();
        return license == null || license.getLicenseKey() == null
                ? null : sha256Hex(license.getLicenseKey());
    }

    /**
     * Get cached or DB-loaded license info.
     */
    public static LicenseInfo getLicenseInfo() {
        // Reload after the date boundary so DAO promotion can atomically move
        // a staged renewal into the active license slot.
        if (cachedLicense != null && !cachedLicense.isExpired()) return cachedLicense;
        cachedLicense = licenseDAO.getActiveLicense();
        return cachedLicense;
    }

    /** Return the replacement license waiting for the current one to expire. */
    public static LicenseInfo getPendingLicense() {
        return licenseDAO.getPendingLicense();
    }

    public static boolean hasPendingRenewal() {
        return getPendingLicense() != null;
    }

    /**
     * Get days remaining on current license.
     */
    public static long getDaysRemaining() {
        LicenseInfo license = getLicenseInfo();
        return license != null ? license.getDaysRemaining() : 0;
    }

    public static LicensePlan getCurrentPlan() {
        LicenseInfo license = getLicenseInfo();
        return license != null ? license.getPlan() : LicensePlan.STARTER;
    }

    public static boolean hasPlanAtLeast(LicensePlan requiredPlan) {
        if (requiredPlan == null) {
            return false;
        }
        return getCurrentPlan().includes(requiredPlan);
    }

    /**
     * Check for license expiry milestones and show notification if needed.
     */
    public static void checkAndNotifyExpiry() {
        LicenseInfo license = getLicenseInfo();
        if (license == null) return;

        // A staged renewal has already been validated and is promoted
        // automatically after the current license expires. Do not show the
        // urgent "contact your vendor" dialog in that case; it is misleading
        // and makes the user think another action is required.
        LicenseInfo pendingRenewal = getPendingLicense();
        if (pendingRenewal != null
                && pendingRenewal.getActivationDate() != null
                && pendingRenewal.getExpiryDate() != null
                && !pendingRenewal.getExpiryDate().isBefore(pendingRenewal.getActivationDate())) {
            logger.info("Suppressing expiry warning because a renewal is scheduled from {}.",
                    pendingRenewal.getActivationDate());
            return;
        }

        long days = license.getDaysRemaining();
        int milestone = -1;

        if (days == 30) milestone = 30;
        else if (days == 15) milestone = 15;
        else if (days == 7) milestone = 7;
        else if (days == 0) milestone = 0;

        if (milestone == -1) return;

        // "last day everytime whenever login" -> milestone 0
        // Others are one-time per milestone
        if (milestone == 0 || license.getLastNotifiedMilestone() != milestone) {
            String title = "License Expiry Warning";
            String msg = "Your license will expire in " + days + " days (on " + license.getExpiryDate() + ").";
            if (days == 0) {
                title = "License Expires Today";
                msg = "Your license expires TODAY! Please contact your vendor immediately to avoid interruption.";
            }

            AlertUtil.showWarning(title, msg + "\n\nPlease contact your vendor to renew your license.");

            if (milestone > 0) {
                license.setLastNotifiedMilestone(milestone);
                licenseDAO.updateLastNotifiedMilestone(license.getId(), milestone);
            }
        }
    }

    public static boolean hasFeature(LicenseFeature feature) {
        if (feature == null) {
            return false;
        }
        if (SessionManager.isTrainingMode()) {
            return true;
        }
        // A plan alone is not sufficient: expired, tampered, or product-mismatched
        // licenses must not continue to unlock premium modules during a running session.
        if (!isLicenseValid()) {
            return false;
        }
        LicenseInfo license = getLicenseInfo();
        return license != null && license.hasFeature(feature);
    }

    /**
     * Generate a license key (for the license generator tool).
     * This method would typically be in a separate admin tool.
     */
    public static String generateLicenseKey(String pharmacyName, String hardwareFingerprint,
                                             LocalDate expiryDate, String licenseType, int maxUsers) {
        // RSA Generation should only be done in a separate utility. 
        // This method is kept for compatibility but will fail without the private key.
        throw new UnsupportedOperationException("RSA license generation requires the private key (not in this app)");
    }

    /**
     * Decode and verify a license key.
     */
    private static LicenseInfo decodeLicenseKey(String licenseKey) {
        try {
            String decoded = new String(Base64.getDecoder().decode(licenseKey), StandardCharsets.UTF_8);
            
            // Split payload and signature
            String[] parts = decoded.split("\\|SIG\\|");
            if (parts.length != 2) {
                logger.warn("Invalid license key structure");
                return null;
            }
            
            String payload = parts[0];
            String providedSignature = parts[1];
            
            // Verify RSA signature
            if (!verifyRsaSignature(payload, providedSignature)) {
                logger.warn("RSA License signature verification failed");
                return null;
            }
            
            // Parse payload: pharmacyName|fingerprint|expiryDate|type|maxUsers|product
            // Five-field legacy keys are intentionally rejected: they are not
            // scoped to a product and could otherwise cross-activate.
            String[] fields = payload.split("\\|", -1);
            if (fields.length != 6) {
                logger.warn("Invalid or legacy unscoped license payload structure");
                return null;
            }

            ProductProfile productProfile = ProductProfile.fromStringStrict(fields[5]);
            if (productProfile == null) {
                logger.warn("Unknown product in license payload: {}", fields[5]);
                return null;
            }
            if (!isProductCompatible(productProfile)) {
                logger.warn("License product mismatch. License: {}, Installed: {}",
                        productProfile, getExpectedProductProfile());
                return null;
            }
            
            LicenseInfo info = new LicenseInfo();
            info.setLicenseKey(licenseKey);
            info.setPharmacyName(fields[0]);
            info.setHardwareFingerprint(fields[1]);
            info.setExpiryDate(LocalDate.parse(fields[2], DateTimeFormatter.ISO_LOCAL_DATE));
            info.setLicenseType(LicensePlan.fromLicenseType(fields[3]).name());
            info.setMaxUsers(Integer.parseInt(fields[4]));
            info.setProductProfile(productProfile);
            
            return info;
        } catch (Exception e) {
            logger.error("Failed to decode license key", e);
            return null;
        }
    }

    private static String buildPayload(String pharmacyName, String fingerprint,
                                        LocalDate expiryDate, String type, int maxUsers,
                                        ProductProfile productProfile) {
        return pharmacyName + "|" + fingerprint + "|" +
               expiryDate.format(DateTimeFormatter.ISO_LOCAL_DATE) + "|" +
               type + "|" + maxUsers + "|" + productProfile.name();
    }

    /** Product selected by the packaged installer or the saved business profile. */
    public static ProductProfile getExpectedProductProfile() {
        String packagedProduct = System.getProperty("creda.product");
        ProductProfile packaged = ProductProfile.fromStringStrict(packagedProduct);
        if (packaged != null) {
            return packaged;
        }
        ProductProfile configured = FeatureFlags.getProductProfile();
        return configured != null ? configured : ProductProfile.CREDERP;
    }

    private static boolean isProductCompatible(ProductProfile licensedProduct) {
        return licensedProduct != null && licensedProduct == getExpectedProductProfile();
    }

    private static boolean verifyRsaSignature(String data, String signatureBase64) throws Exception {
        byte[] publicBytes = Base64.getDecoder().decode(RSA_PUBLIC_KEY);
        X509EncodedKeySpec keySpec = new X509EncodedKeySpec(publicBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        PublicKey publicKey = keyFactory.generatePublic(keySpec);

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initVerify(publicKey);
        sig.update(data.getBytes(StandardCharsets.UTF_8));
        return sig.verify(Base64.getDecoder().decode(signatureBase64));
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /**
     * Invalidate cached license (call after license update).
     */
    public static void invalidateCache() {
        cachedLicense = null;
        cachedFingerprint = null;
    }

    private static String resolveFingerprintSeed() throws Exception {
        String override = firstNonBlank(System.getProperty(MACHINE_ID_OVERRIDE_PROPERTY),
                System.getenv(MACHINE_ID_OVERRIDE_ENV));
        if (override != null) {
            logger.info("Using overridden machine identifier source.");
            return "override|" + override;
        }

        String osMachineId = resolveOsMachineId();
        if (osMachineId != null) {
            String hostname = safeHostname();
            logger.info("Using stable OS machine identifier for license fingerprint.");
            return "stable|" + hostname + "|" + osMachineId;
        }

        logger.warn("Stable OS machine identifier unavailable. Falling back to legacy network-derived fingerprint.");
        return resolveLegacyNetworkSeed();
    }

    private static String resolveOsMachineId() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (osName.contains("mac")) {
                return resolveMacPlatformUuid();
            }
            if (osName.contains("win")) {
                return resolveWindowsMachineGuid();
            }
            return resolveLinuxMachineId();
        } catch (Exception e) {
            logger.warn("Could not resolve stable OS machine identifier: {}", e.getMessage());
            return null;
        }
    }

    private static String resolveMacPlatformUuid() throws IOException, InterruptedException {
        String output = runCommand(List.of("ioreg", "-rd1", "-c", "IOPlatformExpertDevice"));
        if (output == null) {
            return null;
        }
        Matcher matcher = MAC_IOREG_PATTERN.matcher(output);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    private static String resolveWindowsMachineGuid() throws IOException, InterruptedException {
        String output = runCommand(List.of("reg", "query",
                "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Cryptography",
                "/v", "MachineGuid"));
        if (output == null) {
            return null;
        }
        Matcher matcher = WINDOWS_MACHINE_GUID_PATTERN.matcher(output);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    private static String resolveLinuxMachineId() throws IOException {
        for (String candidate : List.of("/etc/machine-id", "/var/lib/dbus/machine-id")) {
            Path path = Path.of(candidate);
            if (!Files.exists(path)) {
                continue;
            }
            String value = Files.readString(path, StandardCharsets.UTF_8).trim();
            if (!value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String resolveLegacyNetworkSeed() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append(safeHostname()).append("|");

        List<NetworkInterface> validInterfaces = new java.util.ArrayList<>();
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        while (interfaces.hasMoreElements()) {
            NetworkInterface ni = interfaces.nextElement();
            if (ni.isLoopback() || ni.isVirtual() || ni.isPointToPoint()) {
                continue;
            }
            byte[] mac = ni.getHardwareAddress();
            if (mac != null && mac.length == 6) {
                validInterfaces.add(ni);
            }
        }

        validInterfaces.sort(java.util.Comparator.comparing(NetworkInterface::getName));
        if (validInterfaces.isEmpty()) {
            sb.append("NO_MAC");
            return sb.toString();
        }

        for (NetworkInterface ni : validInterfaces) {
            byte[] mac = ni.getHardwareAddress();
            if (mac == null) {
                continue;
            }
            sb.append(ni.getName()).append('=');
            for (byte b : mac) {
                sb.append(String.format("%02X", b));
            }
            sb.append('|');
        }
        return sb.toString();
    }

    private static String runCommand(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();
        boolean finished = process.waitFor(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            return null;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder output = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append('\n');
            }
            return output.toString();
        }
    }

    private static String safeHostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return firstNonBlank(System.getenv("COMPUTERNAME"), System.getenv("HOSTNAME"), "unknown-host");
        }
    }

    private static String hashFingerprint(String seed) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] hash = md.digest(seed.getBytes(StandardCharsets.UTF_8));
        return bytesToHex(hash).substring(0, 32);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return bytesToHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Could not derive license cloud subject", e);
        }
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
