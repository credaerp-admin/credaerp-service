package com.saitech.pos.util;

import com.saitech.pos.dao.LicenseDAO;
import com.saitech.pos.model.LicenseInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.NetworkInterface;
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

/**
 * Manages offline license validation for ArogyaPOS.
 * 
 * License Key Format: BASE64(payload|SIG|rsaSignatureBase64)
 * Payload: pharmacyName|hardwareFingerprint|expiryDate|licenseType|maxUsers
 * 
 * The license key is verified locally using the embedded RSA public key.
 * Anti-tampering: compares system clock against last-validated timestamp.
 */
public class LicenseManager {
    private static final Logger logger = LoggerFactory.getLogger(LicenseManager.class);
    
    // RSA Public Key for verification. This can be safely public.
    private static final String RSA_PUBLIC_KEY = 
        "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA7/QtEQCCEBdnBIybJJ668e+oamOnvs++" +
        "62Ruf3MDiiNeR3+EutSpW6tONya0crl8MbZZqoyV1tkFzZUOij8PCQCGTyZMBKXJ5Vk83MjHbrNn" +
        "cql+++i91t+IJlK2QKLzZzRiHaY2Jv70QYZza5qFV7ZAVpEnz0hLSJcH17xOzvEnha5Ad4MWKId1" +
        "mYDxxaGMD7nMYXksHKw+813+lHcmvcW8HYs2h5K0bMLOeFPvHml2WP/XcmAsJNk1xB2AH0+wkSc0" +
        "JNsmnspl5VYmUjVAeSD3As74RBRbQSaQouQpAeYK6+WecsgyUmKdjovQ0bX/lKdhpPqBH1RWc/aB" +
        "7pbF+wIDAQAB";

    private static final int CLOCK_TAMPER_TOLERANCE_HOURS = 48;
    
    private static LicenseInfo cachedLicense = null;
    private static String cachedFingerprint = null;
    
    private static LicenseDAO licenseDAO = new LicenseDAO();

    /**
     * Generate hardware fingerprint for this machine.
     * Uses MAC address + hostname hash.
     */
    public static String getHardwareFingerprint() {
        if (cachedFingerprint != null) return cachedFingerprint;
        
        try {
            StringBuilder sb = new StringBuilder();
            
            // Get hostname
            String hostname = InetAddress.getLocalHost().getHostName();
            sb.append(hostname).append("|");
            
            // Sort physical network interfaces for deterministic MAC selection
            java.util.List<NetworkInterface> validInterfaces = new java.util.ArrayList<>();
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                // We exclude loopback, virtual, and point-to-point (vpn, tunnels)
                if (ni.isLoopback() || ni.isVirtual() || ni.isPointToPoint()) continue;
                
                byte[] mac = ni.getHardwareAddress();
                if (mac != null && mac.length == 6) { 
                    validInterfaces.add(ni);
                }
            }
            
            // Sort deterministically to avoid fingerprint changing based on interface enum order
            validInterfaces.sort(java.util.Comparator.comparing(NetworkInterface::getName));
            
            if (!validInterfaces.isEmpty()) {
                byte[] mac = validInterfaces.get(0).getHardwareAddress();
                for (byte b : mac) {
                    sb.append(String.format("%02X", b));
                }
            } else {
                sb.append("NO_MAC");
            }
            
            // Hash the combined string
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            cachedFingerprint = bytesToHex(hash).substring(0, 32); // First 32 chars
            return cachedFingerprint;
        } catch (Exception e) {
            logger.error("Failed to generate hardware fingerprint", e);
            // Fallback fingerprint using username + OS
            String fallback = System.getProperty("user.name") + "|" + 
                              System.getProperty("os.name") + "|" +
                              System.getProperty("os.arch");
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] hash = md.digest(fallback.getBytes(StandardCharsets.UTF_8));
                cachedFingerprint = bytesToHex(hash).substring(0, 32);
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
            
            // Save to database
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
        LicenseInfo license = getLicenseInfo();
        if (license == null) return false;
        
        String currentFp = getHardwareFingerprint();
        if (!license.isValid(currentFp)) return false;
        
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
     * Get cached or DB-loaded license info.
     */
    public static LicenseInfo getLicenseInfo() {
        if (cachedLicense != null) return cachedLicense;
        cachedLicense = licenseDAO.getActiveLicense();
        return cachedLicense;
    }

    /**
     * Get days remaining on current license.
     */
    public static long getDaysRemaining() {
        LicenseInfo license = getLicenseInfo();
        return license != null ? license.getDaysRemaining() : 0;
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
            
            // Parse payload: pharmacyName|fingerprint|expiryDate|type|maxUsers
            String[] fields = payload.split("\\|");
            if (fields.length != 5) {
                logger.warn("Invalid license payload structure");
                return null;
            }
            
            LicenseInfo info = new LicenseInfo();
            info.setLicenseKey(licenseKey);
            info.setPharmacyName(fields[0]);
            info.setHardwareFingerprint(fields[1]);
            info.setExpiryDate(LocalDate.parse(fields[2], DateTimeFormatter.ISO_LOCAL_DATE));
            info.setLicenseType(fields[3]);
            info.setMaxUsers(Integer.parseInt(fields[4]));
            
            return info;
        } catch (Exception e) {
            logger.error("Failed to decode license key", e);
            return null;
        }
    }

    private static String buildPayload(String pharmacyName, String fingerprint,
                                        LocalDate expiryDate, String type, int maxUsers) {
        return pharmacyName + "|" + fingerprint + "|" +
               expiryDate.format(DateTimeFormatter.ISO_LOCAL_DATE) + "|" +
               type + "|" + maxUsers;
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
    }
}
