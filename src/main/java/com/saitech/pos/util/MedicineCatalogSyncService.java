package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Properties;

/**
 * Downloads medicine catalog update CSV from configured URL and stages it as medicines_update.csv.
 * DatabaseInitializer then imports the staged file on the same startup.
 */
public class MedicineCatalogSyncService {
    private static final Logger logger = LoggerFactory.getLogger(MedicineCatalogSyncService.class);

    private static final String APP_HOME_DIR = "ArogyaPOS";
    private static final String UPDATES_DIR = "updates";
    private static final String UPDATE_FILE_NAME = "medicines_update.csv";
    private static final String TEMP_FILE_NAME = "medicines_update.tmp";
    private static final String SYNC_STATE_FILE_NAME = "medicine_sync_state.properties";

    private static final String KEY_LAST_CHECK_EPOCH_MS = "lastCheckEpochMs";
    private static final String KEY_LAST_REMOTE_SIGNATURE = "lastRemoteSignature";
    private static final String KEY_LAST_APPLIED_SHA256 = "lastAppliedSha256";

    public void stageRemoteUpdateIfDue() {
        stageRemoteUpdate(false);
    }

    public void stageRemoteUpdate(boolean forced) {
        if (!forced && !Constants.MEDICINE_UPDATE_AUTO_ENABLED) {
            return;
        }

        String url = Constants.MEDICINE_UPDATE_URL != null ? Constants.MEDICINE_UPDATE_URL.trim() : "";
        if (url.isEmpty()) {
            logger.info("Medicine auto-sync is enabled but app.medicine.update.url is empty. Skipping.");
            return;
        }

        File updatesDir = resolveUpdatesDir();
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            logger.warn("Could not create updates directory: {}", updatesDir.getAbsolutePath());
            return;
        }

        File stagedUpdateFile = new File(updatesDir, UPDATE_FILE_NAME);
        // If not forced and already staged, skip
        if (!forced && stagedUpdateFile.exists() && stagedUpdateFile.isFile() && stagedUpdateFile.length() > 0) {
            logger.info("Medicine update file already staged: {}", stagedUpdateFile.getAbsolutePath());
            return;
        }

        File syncStateFile = new File(updatesDir, SYNC_STATE_FILE_NAME);
        Properties state = loadState(syncStateFile);

        if (!forced) {
            long intervalMs = Math.max(1L, Constants.MEDICINE_UPDATE_CHECK_INTERVAL_HOURS) * 60L * 60L * 1000L;
            long now = System.currentTimeMillis();
            long lastCheck = parseLong(state.getProperty(KEY_LAST_CHECK_EPOCH_MS));
            if (now - lastCheck < intervalMs) {
                return;
            }
            state.setProperty(KEY_LAST_CHECK_EPOCH_MS, String.valueOf(now));
        }

        try {
            logger.info("Executing native python scripts for medicine synchronization...");

            // Resolve scripts directory robustly
            File projectRoot = new File(System.getProperty("user.dir"));
            File scriptsDir = new File(projectRoot, "scripts");
            if (!scriptsDir.exists() || !scriptsDir.isDirectory()) {
                // fallback for some deployment structures
                scriptsDir = new File(new File(System.getProperty("user.home"), APP_HOME_DIR), "scripts");
            }
            
            if (!scriptsDir.exists() || !scriptsDir.isDirectory()) {
                throw new IOException("Cannot locate scripts directory for Python sync: " + scriptsDir.getAbsolutePath());
            }

            // SELF-HEALING: Ensure dependencies like beautifulsoup4 are present
            ensurePythonDependencies();

            // Step 1: Run fast priority refresher
            runPythonScript(new File(scriptsDir, "fast_priority_refresher.py"), "Priority Refresher");

            // Step 2: Run all-db enrichment pipeline (outputs to updates/medicines_update.csv)
            File backupPreEnrich = new File(updatesDir, "medicines_update_backup_pre_enrich.csv");
            File harvestFile = new File(scriptsDir, "mrp_harvest_clean.json");
            
            runPythonScriptWithArgs(new File(scriptsDir, "enrich_all_600k.py"), "Orphan Enrichment & Output Pipeline",
                    backupPreEnrich.getAbsolutePath(),
                    harvestFile.getAbsolutePath(),
                    stagedUpdateFile.getAbsolutePath());

            if (!stagedUpdateFile.exists()) {
                throw new IOException("Python scripts completed but output CSV was not generated at " + stagedUpdateFile.getAbsolutePath());
            }

            if (!forced) {
                saveState(syncStateFile, state);
            }
            logger.info("Successfully staged native medicine update: {}", stagedUpdateFile.getAbsolutePath());
        } catch (Exception e) {
            logger.warn("Native medicine catalog sync failed: {}", e.getMessage(), e);
            if (!forced) {
                saveState(syncStateFile, state);
            } else {
                // Re-throw for manual trigger feedback
                throw new RuntimeException("Sync failed: " + e.getMessage(), e);
            }
        }
    }

    private void runPythonScript(File scriptFile, String stepName) throws IOException, InterruptedException {
        runPythonScriptWithArgs(scriptFile, stepName);
    }

    private void runPythonScriptWithArgs(File scriptFile, String stepName, String... args) throws IOException, InterruptedException {
        if (!scriptFile.exists()) {
            throw new IOException("Script not found: " + scriptFile.getAbsolutePath());
        }
        
        String[] command = new String[args.length + 2];
        command[0] = "python3";
        command[1] = scriptFile.getAbsolutePath();
        System.arraycopy(args, 0, command, 2, args.length);

        logger.info("Starting sync step [{}]: python3 {}", stepName, scriptFile.getName());
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true); // merge stderr and stdout
        
        Process p = pb.start();
        
        // Log python output inline so users can tail the app logs
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                logger.debug("[Python - {}] {}", scriptFile.getName(), line);
            }
        }
        
        int exitCode = p.waitFor();
        if (exitCode != 0) {
            throw new IOException("Python script " + scriptFile.getName() + " exited with error code: " + exitCode);
        }
    }

    private void ensurePythonDependencies() {
        try {
            Process p = new ProcessBuilder("python3", "-c", "import bs4").start();
            if (p.waitFor() != 0) {
                logger.info("Missing Python dependency 'beautifulsoup4'. Attempting automatic installation...");
                new ProcessBuilder("pip3", "install", "--user", "beautifulsoup4").start().waitFor();
            }
        } catch (Exception e) {
            logger.warn("Could not verify or install Python dependencies: {}", e.getMessage());
        }
    }

    public void markApplied(File appliedFile) {
        if (appliedFile == null || !appliedFile.exists() || !appliedFile.isFile()) {
            return;
        }
        try {
            File syncStateFile = new File(resolveUpdatesDir(), SYNC_STATE_FILE_NAME);
            Properties state = loadState(syncStateFile);
            state.setProperty(KEY_LAST_APPLIED_SHA256, sha256Hex(appliedFile));
            saveState(syncStateFile, state);
        } catch (Exception e) {
            logger.debug("Could not persist medicine sync applied marker", e);
        }
    }


    private Properties loadState(File stateFile) {
        Properties props = new Properties();
        if (stateFile.exists() && stateFile.isFile()) {
            try (InputStream in = new FileInputStream(stateFile)) {
                props.load(in);
            } catch (IOException e) {
                logger.debug("Could not load medicine sync state file", e);
            }
        }
        return props;
    }

    private void saveState(File stateFile, Properties props) {
        try (FileOutputStream out = new FileOutputStream(stateFile)) {
            props.store(out, "ArogyaPOS medicine catalog sync state");
        } catch (IOException e) {
            logger.debug("Could not save medicine sync state file", e);
        }
    }

    private File resolveUpdatesDir() {
        return new File(new File(System.getProperty("user.home"), APP_HOME_DIR), UPDATES_DIR);
    }

    private long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private String sha256Hex(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                md.update(buffer, 0, read);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
