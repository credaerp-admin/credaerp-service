package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.BackupManager;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.model.ProductProfile;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.ObjectProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;

public class AutoUpdateService {
    private static final Logger logger = LoggerFactory.getLogger(AutoUpdateService.class);
    private static final String GITHUB_API_URL = "https://api.github.com/repos/credaerp-admin/medicines-catalog/releases?per_page=100";
    private static final long MIN_INSTALLER_BYTES = 5L * 1024L * 1024L;
    
    private final ObjectProperty<File> downloadedUpdateProperty = new SimpleObjectProperty<>(null);
    private final HttpClient httpClient;
    private final ObjectMapper mapper;
    private volatile boolean isDownloading = false;
    private volatile boolean isApplying = false;

    private static AutoUpdateService instance;

    public static synchronized AutoUpdateService getInstance() {
        if (instance == null) {
            instance = new AutoUpdateService();
        }
        return instance;
    }

    private AutoUpdateService() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.mapper = new ObjectMapper();
    }

    public ObjectProperty<File> downloadedUpdateProperty() {
        return downloadedUpdateProperty;
    }

    public void checkForUpdates(boolean manual, Runnable onComplete) {
        AppExecutor.execute(() -> {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(GITHUB_API_URL))
                        .header("Accept", "application/vnd.github.v3+json")
                        .timeout(Duration.ofSeconds(10))
                        .GET()
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    JsonNode releases = mapper.readTree(response.body());
                    JsonNode root = findProductRelease(releases);
                    if (root == null) {
                        if (manual) Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showInfo("No product release", "No release is available for " + FeatureFlags.getBrandName() + "."));
                        if (onComplete != null) Platform.runLater(onComplete);
                        return;
                    }
                    String latestVersion = productVersion(root.path("tag_name").asText());
                    String osName = System.getProperty("os.name").toLowerCase();
                    String osArch = System.getProperty("os.arch").toLowerCase();
                    ReleaseAsset selectedAsset = selectInstallerAsset(root.path("assets"), osName, osArch);
                    
                    if (selectedAsset != null && isNewerVersion(Constants.APP_VERSION, latestVersion)) {
                        logger.info("New version {} found. Downloading asset {}", latestVersion, selectedAsset.name());
                        if (manual) Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showInfo("Update Found", "Downloading version " + latestVersion + " in the background."));
                        downloadUpdate(latestVersion, selectedAsset);
                    } else {
                        logger.info("App is up to date (current: {}, remote: {})", Constants.APP_VERSION, latestVersion);
                        if (manual) {
                            String message = selectedAsset == null
                                    ? "Latest release was found, but no installer asset matches this computer."
                                    : FeatureFlags.getBrandName() + " is already on the latest version.";
                            Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showInfo("Up to date", message));
                        }
                    }
                    if (onComplete != null) Platform.runLater(onComplete);
                } else {
                    if (manual) Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showError("Check Failed", "Server returned: " + response.statusCode()));
                    if (onComplete != null) Platform.runLater(onComplete);
                }
            } catch (Exception e) {
                logger.warn("Failed to check for updates: {}", e.getMessage());
                if (manual) Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showError("Check Failed", "Could not reach update server."));
                if (onComplete != null) Platform.runLater(onComplete);
            }
        });
    }

    private JsonNode findProductRelease(JsonNode releases) {
        if (!releases.isArray()) return null;
        String prefix = releaseTagPrefix(FeatureFlags.getProductProfile());
        for (JsonNode release : releases) {
            String tag = release.path("tag_name").asText("");
            if (!release.path("draft").asBoolean(false) && !release.path("prerelease").asBoolean(false)
                    && tag.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                return release;
            }
        }
        return null;
    }

    private String releaseTagPrefix(ProductProfile profile) {
        return switch (profile) {
            case CREDARX -> "credarx-v";
            case CREDARetail -> "credaretail-v";
            case CREDERP -> "v";
        };
    }

    private String productVersion(String tag) {
        return tag.replaceFirst("(?i)^(credarx-|credaretail-)?v", "");
    }

    private ReleaseAsset selectInstallerAsset(JsonNode assets, String osName, String osArch) {
        if (!assets.isArray()) return null;
        String productAssetPrefix = FeatureFlags.getProductProfile().getDisplayName().toLowerCase(Locale.ROOT);
        boolean appleSilicon = osArch.contains("aarch64") || osArch.contains("arm");
        for (JsonNode asset : assets) {
            String assetName = asset.path("name").asText("");
            String lower = assetName.toLowerCase(Locale.ROOT);
            if (!lower.startsWith(productAssetPrefix + "-")) continue;
            if (osName.contains("win") && lower.endsWith(".exe")) {
                return new ReleaseAsset(assetName, asset.path("browser_download_url").asText(""), asset.path("size").asLong(0), normalizeSha256(asset.path("digest").asText("")));
            }
            if (osName.contains("mac") && lower.endsWith(".dmg")) {
                boolean siliconAsset = lower.contains("apple") || lower.contains("silicon") || lower.contains("arm64") || lower.contains("aarch64");
                boolean intelAsset = lower.contains("intel") || lower.contains("x64") || lower.contains("x86_64");
                if ((appleSilicon && siliconAsset) || (!appleSilicon && intelAsset)) {
                    return new ReleaseAsset(assetName, asset.path("browser_download_url").asText(""), asset.path("size").asLong(0), normalizeSha256(asset.path("digest").asText("")));
                }
            }
        }
        return null;
    }

    private void downloadUpdate(String version, ReleaseAsset asset) {
        if (isDownloading) {
            logger.info("Download already in progress, skipping duplicate request.");
            return;
        }
        if (asset == null || asset.url() == null || asset.url().isBlank()) {
            logger.warn("No usable installer asset found for this platform.");
            return;
        }
        isDownloading = true;
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(asset.url()))
                    .timeout(Duration.ofMinutes(5))
                    .GET()
                    .build();

            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() == 200) {
                String extension = asset.name().toLowerCase(Locale.ROOT).endsWith(".dmg") ? ".dmg" : ".exe";
                File tempFile = new File(System.getProperty("java.io.tmpdir"), FeatureFlags.getBrandName() + "-Setup-" + version + extension);
                logger.info("Downloading update to: {}", tempFile.getAbsolutePath());
                try (InputStream is = response.body(); FileOutputStream fos = new FileOutputStream(tempFile)) {
                    byte[] buffer = new byte[8192];
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    int bytesRead;
                    long totalBytes = 0;
                    while ((bytesRead = is.read(buffer)) != -1) {
                        fos.write(buffer, 0, bytesRead);
                        digest.update(buffer, 0, bytesRead);
                        totalBytes += bytesRead;
                    }
                    logger.info("Download complete. Total size: {} MB", totalBytes / (1024 * 1024));

                    String actualSha256 = HexFormat.of().formatHex(digest.digest());
                    if (!asset.sha256().isBlank() && !asset.sha256().equalsIgnoreCase(actualSha256)) {
                        Files.deleteIfExists(tempFile.toPath());
                        throw new IllegalStateException("Downloaded installer checksum mismatch; refusing to apply update.");
                    }
                }
                long downloadedBytes = Files.size(tempFile.toPath());
                if (downloadedBytes < MIN_INSTALLER_BYTES) {
                    Files.deleteIfExists(tempFile.toPath());
                    throw new IllegalStateException("Downloaded installer is too small; refusing to apply update.");
                }
                if (asset.sizeBytes() > 0 && downloadedBytes != asset.sizeBytes()) {
                    Files.deleteIfExists(tempFile.toPath());
                    throw new IllegalStateException("Downloaded installer size mismatch; refusing to apply update.");
                }
                logger.info("Update saved to: {}", tempFile.getAbsolutePath());
                Platform.runLater(() -> downloadedUpdateProperty.set(tempFile));
            } else {
                logger.warn("Installer download failed with HTTP {}", response.statusCode());
            }
        } catch (Exception e) {
            logger.error("Failed to download update: {}", e.getMessage());
        } finally {
            isDownloading = false;
        }
    }

    public void applyUpdateAndRestart() {
        if (isApplying) {
            logger.info("Update apply already in progress.");
            return;
        }
        File installer = downloadedUpdateProperty.get();
        if (installer == null || !installer.exists()) {
            Platform.runLater(() -> AlertUtil.showError("Update Not Ready", "The update installer has not been downloaded yet."));
            return;
        }
        isApplying = true;
        Platform.runLater(() -> AlertUtil.showInfo("Preparing Update",
                FeatureFlags.getBrandName() + " will create a database backup before launching the installer."));
        AppExecutor.execute(() -> {
            try {
                String backupPath = BackupManager.performBackup(BackupManager.BackupTrigger.UPDATE_PRE_INSTALL);
                if (backupPath == null || backupPath.isBlank()) {
                    Platform.runLater(() -> AlertUtil.showError("Update Blocked",
                            "Could not create a pre-update database backup. The installer was not launched, so your data remains untouched."));
                    return;
                }

                logger.info("Launching installer: {}", installer.getAbsolutePath());
                String osName = System.getProperty("os.name").toLowerCase();
                if (osName.contains("win")) {
                    new ProcessBuilder("cmd", "/c", installer.getAbsolutePath()).start();
                } else {
                    new ProcessBuilder("open", installer.getAbsolutePath()).start();
                }
                System.exit(0);
            } catch (Exception e) {
                logger.error("Failed to launch installer", e);
                Platform.runLater(() -> AlertUtil.showError("Update Failed", "Could not launch the installer: " + e.getMessage()));
            } finally {
                isApplying = false;
            }
        });
    }

    private boolean isNewerVersion(String current, String remote) {
        try {
            String cleanCurrent = current.replaceAll("[^0-9.]", "");
            String cleanRemote = remote.replaceAll("[^0-9.]", "");
            String[] currParts = cleanCurrent.split("\\.");
            String[] remParts = cleanRemote.split("\\.");
            int length = Math.max(currParts.length, remParts.length);
            for (int i = 0; i < length; i++) {
                int currVal = i < currParts.length ? Integer.parseInt(currParts[i]) : 0;
                int remVal = i < remParts.length ? Integer.parseInt(remParts[i]) : 0;
                if (remVal > currVal) return true;
                if (remVal < currVal) return false;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static String normalizeSha256(String digest) {
        if (digest == null || digest.isBlank()) return "";
        int separator = digest.indexOf(':');
        return separator >= 0 ? digest.substring(separator + 1).trim() : digest.trim();
    }

    private record ReleaseAsset(String name, String url, long sizeBytes, String sha256) {}
}
