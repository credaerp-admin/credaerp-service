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
                    
                    String downloadUrl = null;
                    JsonNode assets = root.path("assets");
                    if (assets.isArray()) {
                        for (JsonNode asset : assets) {
                            if (asset.path("name").asText().endsWith(".exe")) {
                                downloadUrl = asset.path("browser_download_url").asText();
                                break;
                            }
                        }
                    }

                    if (downloadUrl != null && isNewerVersion(Constants.APP_VERSION, latestVersion)) {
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
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(urlStr))
                    .timeout(Duration.ofMinutes(5))
                    .GET()
                    .build();

            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() == 200) {
                File tempFile = new File(System.getProperty("java.io.tmpdir"), "CredaERP-Setup-" + version + ".exe");
                try (InputStream is = response.body(); FileOutputStream fos = new FileOutputStream(tempFile)) {
                    is.transferTo(fos);
                }
                logger.info("Update downloaded successfully to {}", tempFile.getAbsolutePath());
                
                Platform.runLater(() -> downloadedUpdateProperty.set(tempFile));
            }
        } catch (Exception e) {
            logger.error("Failed to download update", e);
        }
    }

    public void applyUpdateAndRestart() {
        File installer = downloadedUpdateProperty.get();
        if (installer != null && installer.exists()) {
            try {
                logger.info("Launching installer: {}", installer.getAbsolutePath());
                new ProcessBuilder("cmd", "/c", installer.getAbsolutePath()).start();
                System.exit(0);
            } catch (Exception e) {
                logger.error("Failed to launch installer", e);
            }
        }
    }

    private boolean isNewerVersion(String current, String remote) {
        try {
            String[] currParts = current.split("\\.");
            String[] remParts = remote.split("\\.");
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
