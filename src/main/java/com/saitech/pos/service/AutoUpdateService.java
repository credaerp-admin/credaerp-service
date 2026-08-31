package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.AppExecutor;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.ObjectProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class AutoUpdateService {
    private static final Logger logger = LoggerFactory.getLogger(AutoUpdateService.class);
    private static final String GITHUB_API_URL = "https://api.github.com/repos/SAdhikari2/medicines-catalog/releases/latest";
    
    private final ObjectProperty<File> downloadedUpdateProperty = new SimpleObjectProperty<>(null);
    private final HttpClient httpClient;
    private final ObjectMapper mapper;
    private volatile boolean isDownloading = false;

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
                    JsonNode root = mapper.readTree(response.body());
                    String latestVersion = root.path("tag_name").asText().replace("v", "");
                    String osName = System.getProperty("os.name").toLowerCase();
                    String osArch = System.getProperty("os.arch").toLowerCase();
                    String downloadUrl = null;
                    
                    JsonNode assets = root.path("assets");
                    if (assets.isArray()) {
                        for (JsonNode asset : assets) {
                            String assetName = asset.path("name").asText().toLowerCase();
                            if (osName.contains("win") && assetName.endsWith(".exe")) {
                                downloadUrl = asset.path("browser_download_url").asText();
                                break;
                            } else if (osName.contains("mac")) {
                                if ((osArch.contains("aarch64") || osArch.contains("arm")) && assetName.contains("silicon")) {
                                    downloadUrl = asset.path("browser_download_url").asText();
                                    break;
                                } else if (!osArch.contains("aarch64") && !osArch.contains("arm") && assetName.contains("intel")) {
                                    downloadUrl = asset.path("browser_download_url").asText();
                                    break;
                                }
                            }
                        }
                    }

                    if (downloadUrl != null && !downloadUrl.isEmpty() && isNewerVersion(Constants.APP_VERSION, latestVersion)) {
                        logger.info("New version {} found. Downloading from {}", latestVersion, downloadUrl);
                        if (manual) Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showInfo("Update Found", "Downloading version " + latestVersion + " in the background."));
                        downloadUpdate(latestVersion, downloadUrl);
                    } else {
                        logger.info("App is up to date (current: {}, remote: {})", Constants.APP_VERSION, latestVersion);
                        if (manual) Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showInfo("Up to date", "CredaERP is already on the latest version."));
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

    private void downloadUpdate(String version, String urlStr) {
        if (isDownloading) {
            logger.info("Download already in progress, skipping duplicate request.");
            return;
        }
        isDownloading = true;
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(urlStr))
                    .timeout(Duration.ofMinutes(5))
                    .GET()
                    .build();

            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() == 200) {
                String extension = urlStr.toLowerCase().endsWith(".dmg") ? ".dmg" : ".exe";
                File tempFile = new File(System.getProperty("java.io.tmpdir"), "CredaERP-Setup-" + version + extension);
                logger.info("Downloading update to: {}", tempFile.getAbsolutePath());
                try (InputStream is = response.body(); FileOutputStream fos = new FileOutputStream(tempFile)) {
                    byte[] buffer = new byte[8192];
                    int bytesRead;
                    long totalBytes = 0;
                    while ((bytesRead = is.read(buffer)) != -1) {
                        fos.write(buffer, 0, bytesRead);
                        totalBytes += bytesRead;
                    }
                    logger.info("Download complete. Total size: {} MB", totalBytes / (1024 * 1024));
                }
                logger.info("Update saved to: {}", tempFile.getAbsolutePath());
                Platform.runLater(() -> downloadedUpdateProperty.set(tempFile));
            }
        } catch (Exception e) {
            logger.error("Failed to download update: {}", e.getMessage());
        } finally {
            isDownloading = false;
        }
    }

    public void applyUpdateAndRestart() {
        File installer = downloadedUpdateProperty.get();
        if (installer != null && installer.exists()) {
            try {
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
            }
        }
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
}
