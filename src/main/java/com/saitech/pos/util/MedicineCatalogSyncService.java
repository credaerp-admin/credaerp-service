package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Properties;

/**
 * Downloads a pre-built medicine catalog CSV from the configured remote URL and
 * stages it as {@code medicines_update.csv} for import by DatabaseInitializer.
 *
 * <p><b>Architecture note:</b> The developer-side Python enrichment pipeline
 * ({@code enrich_all_600k.py}, {@code fast_priority_refresher.py}) runs
 * <em>offline on the developer's machine</em> and publishes the final CSV to
 * the configured GitHub URL. This class only performs an HTTP download on
 * deployed pharmacy machines — no Python, no external runtimes required.
 */
public class MedicineCatalogSyncService {

    private static final Logger logger = LoggerFactory.getLogger(MedicineCatalogSyncService.class);

    private static final String UPDATES_DIR          = "updates";
    private static final String UPDATE_FILE_NAME     = "medicines_update.csv";
    private static final String TEMP_FILE_NAME       = "medicines_update.tmp";
    private static final String SYNC_STATE_FILE_NAME = "medicine_sync_state.properties";

    private static final String KEY_LAST_CHECK_MS    = "lastCheckEpochMs";
    private static final String KEY_LAST_ETAG        = "lastRemoteEtag";
    private static final String KEY_LAST_APPLIED_SHA = "lastAppliedSha256";

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    public void stageRemoteUpdateIfDue() {
        stageRemoteUpdate(false);
    }

    /**
     * Download the remote catalog CSV if the check interval has elapsed (or
     * {@code forced} is {@code true}) and stage it for import.
     *
     * <p><b>Behavior:</b>
     * <ul>
     *   <li>Non-forced (auto-sync): Respects ETag cache and check interval
     *   <li>Forced with empty database (first-time): Clears ETag cache, forces fresh download
     *   <li>Forced with data (manual re-sync): Clears ETag cache, checks for updates
     * </ul>
     *
     * @param forced skip the time-gate and force a fresh download attempt (user clicked "Sync now")
     * @throws RuntimeException only when {@code forced} and the download fails
     */
    public void stageRemoteUpdate(boolean forced) {
        // Guard: Medicine catalog sync is pharmacy-only
        if (!FeatureFlags.isMedicineCatalogEnabled()) {
            logger.debug("Medicine catalog sync skipped — not a pharmacy/catalog vertical.");
            return;
        }
        if (!forced && !Constants.MEDICINE_UPDATE_AUTO_ENABLED) {
            return;
        }

        String url = Constants.MEDICINE_UPDATE_URL != null
                     ? Constants.MEDICINE_UPDATE_URL.trim() : "";
        if (url.isEmpty()) {
            logger.info("Medicine auto-sync enabled but app.medicine.update.url is empty. Skipping.");
            return;
        }

        File updatesDir = resolveUpdatesDir();
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            logger.warn("Could not create updates directory: {}", updatesDir.getAbsolutePath());
            return;
        }

        File stagedFile  = new File(updatesDir, UPDATE_FILE_NAME);
        File stateFile   = new File(updatesDir, SYNC_STATE_FILE_NAME);
        Properties state = loadState(stateFile);

        // Skip if already staged (non-forced)
        if (!forced && stagedFile.exists() && stagedFile.length() > 0) {
            logger.info("Medicine update already staged: {}", stagedFile.getAbsolutePath());
            return;
        }

        // Respect the configured check interval (non-forced)
        if (!forced) {
            long intervalMs = Math.max(1L, Constants.MEDICINE_UPDATE_CHECK_INTERVAL_HOURS) * 3_600_000L;
            long lastCheck  = parseLong(state.getProperty(KEY_LAST_CHECK_MS));
            if (System.currentTimeMillis() - lastCheck < intervalMs) {
                return;
            }
        }

        // Clean up any stale temp file left from a previous interrupted download
        File tempFile = new File(updatesDir, TEMP_FILE_NAME);
        if (tempFile.exists()) {
            if (!tempFile.delete()) {
                logger.warn("Could not delete stale temp file: {}", tempFile.getAbsolutePath());
            } else {
                logger.info("Cleaned up stale temp file before sync.");
            }
        }

        // Always record the attempt time, even if download fails
        state.setProperty(KEY_LAST_CHECK_MS, String.valueOf(System.currentTimeMillis()));

        try {
            logger.info("Checking for medicine catalog update at: {}", url);
            String knownEtag = state.getProperty(KEY_LAST_ETAG, "");

            // When forced (user clicked "Sync now"), ignore cached ETag to force fresh download
            if (forced && !knownEtag.isEmpty()) {
                logger.info("Forced sync: Clearing cached ETag to ensure fresh download from server...");
                knownEtag = "";
            }

            String newEtag   = downloadIfChanged(url, stagedFile, knownEtag);

            if (newEtag == null) {
                if (forced) {
                    logger.warn("UNEXPECTED: Forced sync but remote server returned 304 (Not Modified). " +
                               "This may indicate the remote file hasn't changed. Verify your internet connection and remote URL.");
                } else {
                    logger.info("Medicine catalog is already up to date (ETag match).");
                }
            } else {
                state.setProperty(KEY_LAST_ETAG, newEtag);
                logger.info("Medicine catalog update staged successfully: {}", stagedFile.getName());
            }
            saveState(stateFile, state);

        } catch (Exception e) {
            saveState(stateFile, state);
            String reason;
            if (e.getMessage() != null && e.getMessage().contains("timed out")) {
                reason = "Connection timed out. The catalog file is large — check your internet connection and try again.";
            } else if (e.getMessage() != null && e.getMessage().contains("HTTP")) {
                reason = "Server error: " + e.getMessage();
            } else if (e.getMessage() != null && e.getMessage().contains("too small")) {
                reason = "Download was incomplete. Please check your internet connection and try again.";
            } else {
                reason = "Network error. Please check your internet connection and try again.";
            }
            logger.warn("Medicine catalog sync failed: {}", e.getMessage());
            if (forced) {
                throw new RuntimeException(reason, e);
            }
        }
    }

    /**
     * Persist the SHA-256 of a successfully applied update file so duplicate
     * re-imports can be detected on subsequent boots. Also mark the ETag as applied
     * so it won't be re-downloaded unnecessarily.
     */
    public void markApplied(File appliedFile) {
        if (appliedFile == null || !appliedFile.exists()) return;
        try {
            File stateFile   = new File(resolveUpdatesDir(), SYNC_STATE_FILE_NAME);
            Properties state = loadState(stateFile);
            state.setProperty(KEY_LAST_APPLIED_SHA, sha256Hex(appliedFile));
            // IMPORTANT: Preserve the current ETag so the file won't be re-downloaded
            // If ETag is not set, get it from the staged file's download response
            // For now, just ensure we save current state (ETag should already be set from download)
            logger.info("Marking medicine update as applied. ETag state preserved: {}", state.getProperty(KEY_LAST_ETAG, "not set"));
            saveState(stateFile, state);
        } catch (Exception e) {
            logger.debug("Could not persist medicine sync applied marker", e);
        }
    }

    // -----------------------------------------------------------------------
    // Internal helpers
    // -----------------------------------------------------------------------

    /**
     * Downloads {@code url} to {@code dest}, using a conditional GET with the
     * stored ETag to avoid redundant downloads.
     *
     * @return the new ETag string if downloaded, or {@code null} if the server
     *         returned 304 Not Modified
     */
    private String downloadIfChanged(String url, File dest, String knownEtag)
            throws IOException, InterruptedException {

        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofMillis(Constants.MEDICINE_UPDATE_CONNECT_TIMEOUT_MS))
                .build();

        HttpRequest.Builder req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(Constants.MEDICINE_UPDATE_READ_TIMEOUT_MS))
                .GET();

        if (!knownEtag.isBlank()) {
            req.header("If-None-Match", knownEtag);
        }

        HttpResponse<InputStream> response = client.send(
                req.build(), HttpResponse.BodyHandlers.ofInputStream());

        int status = response.statusCode();
        if (status == 304) return null; // Not Modified
        if (status != 200) {
            throw new IOException("HTTP " + status + " from: " + url);
        }

        // Write to temp file first, then atomically move to dest
        Path tempPath = dest.toPath().getParent().resolve(TEMP_FILE_NAME);
        try (InputStream body = response.body()) {
            Files.copy(body, tempPath, StandardCopyOption.REPLACE_EXISTING);
        }

        long size = Files.size(tempPath);
        if (size < 1024) {
            Files.deleteIfExists(tempPath);
            throw new IOException("Download too small (" + size + " bytes) — aborting.");
        }

        Files.move(tempPath, dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
        logger.info("Medicine catalog downloaded: {} bytes", size);
        return response.headers().firstValue("ETag").orElse("downloaded");
    }

    private File resolveUpdatesDir() {
        return new File(Constants.getAppHome(), UPDATES_DIR);
    }

    private Properties loadState(File stateFile) {
        Properties props = new Properties();
        if (stateFile.exists() && stateFile.isFile()) {
            try (InputStream in = new FileInputStream(stateFile)) {
                props.load(in);
            } catch (IOException e) {
                logger.debug("Could not load sync state file", e);
            }
        }
        return props;
    }

    private void saveState(File stateFile, Properties props) {
        try (FileOutputStream out = new FileOutputStream(stateFile)) {
            props.store(out, "CredaERP medicine catalog sync state");
        } catch (IOException e) {
            logger.debug("Could not save sync state file", e);
        }
    }

    private long parseLong(String value) {
        if (value == null || value.isBlank()) return 0L;
        try { return Long.parseLong(value.trim()); }
        catch (NumberFormatException e) { return 0L; }
    }

    private String sha256Hex(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
