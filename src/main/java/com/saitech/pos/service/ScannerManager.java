package com.saitech.pos.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.SecureRandom;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Singleton facade that owns the lifecycle of both the WebSocket server (port 9090)
 * and the UDP discovery server (port 9091) for the mobile scanner companion.
 *
 * <p>PIN auto-rotates every 30 minutes. Existing authenticated sessions are NOT
 * disconnected — only NEW pair attempts require the new PIN.</p>
 *
 * <p>Called from {@code App.start()} and {@code App.shutdownBackgroundServices()}.</p>
 */
public class ScannerManager {

    private static final Logger logger = LoggerFactory.getLogger(ScannerManager.class);
    private static final ScannerManager INSTANCE = new ScannerManager();

    /** Auto-rotate PIN every 30 minutes */
    private static final long PIN_ROTATION_MINUTES = 30;

    private volatile ScannerWebSocketServer wsServer;
    private volatile ScannerDiscoveryServer discoveryServer;
    private volatile String currentPin;

    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "scanner-pin-rotator");
                t.setDaemon(true);
                return t;
            });

    private ScheduledFuture<?> pinRotationTask;

    private ScannerManager() {}

    public static ScannerManager getInstance() {
        return INSTANCE;
    }

    private volatile boolean billingScreenActive = false;
    private volatile boolean itemFormActive = false;

    public void setBillingScreenActive(boolean active) {
        this.billingScreenActive = active;
    }

    public boolean isBillingScreenActive() {
        return billingScreenActive;
    }

    public void setItemFormActive(boolean active) {
        this.itemFormActive = active;
    }

    public boolean isItemFormActive() {
        return itemFormActive;
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    /**
     * Generates a PIN, starts the WebSocket + UDP discovery servers,
     * and schedules automatic PIN rotation every 30 minutes.
     * Safe to call multiple times (no-op if already started).
     */
    public synchronized void start() {
        if (wsServer != null) {
            logger.warn("ScannerManager already started — call stop() first to restart");
            return;
        }

        currentPin = generatePin();
        logger.info("Scanner pairing PIN: {}", currentPin);

        SSLContext sslContext;
        try {
            sslContext = buildTlsContext();
        } catch (Exception e) {
            logger.error("Scanner TLS is enabled but its keystore could not be loaded; mobile scanner startup aborted", e);
            return;
        }

        wsServer = new ScannerWebSocketServer(currentPin, sslContext);
        try {
            wsServer.start();
        } catch (Exception e) {
            logger.error("Failed to start ScannerWebSocketServer — mobile scanning unavailable", e);
            wsServer = null;
            return;
        }

        discoveryServer = new ScannerDiscoveryServer(currentPin);
        try {
            discoveryServer.start();
        } catch (Exception e) {
            logger.warn("ScannerDiscoveryServer failed (manual IP entry still works): {}", e.getMessage());
            discoveryServer = null;
        }

        schedulePinRotation();
    }

    /** Returns whether the scanner endpoint is configured for WSS. */
    public boolean isTlsEnabled() {
        return com.saitech.pos.util.Constants.SCANNER_TLS_ENABLED;
    }

    private SSLContext buildTlsContext() throws Exception {
        if (!isTlsEnabled()) return null;

        String keyStorePath = com.saitech.pos.util.Constants.SCANNER_TLS_KEYSTORE;
        String keyStorePassword = com.saitech.pos.util.Constants.SCANNER_TLS_KEYSTORE_PASSWORD;
        String keyStoreType = com.saitech.pos.util.Constants.SCANNER_TLS_KEYSTORE_TYPE;
        if (keyStorePath.isBlank() || keyStorePassword.isBlank()) {
            throw new IllegalStateException("scanner.websocket.tls.keystore and scanner.websocket.tls.keystore.password are required");
        }

        KeyStore keyStore = KeyStore.getInstance(keyStoreType);
        try (InputStream input = Files.newInputStream(Path.of(keyStorePath))) {
            keyStore.load(input, keyStorePassword.toCharArray());
        }
        KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagers.init(keyStore, keyStorePassword.toCharArray());
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(keyManagers.getKeyManagers(), null, new SecureRandom());
        return sslContext;
    }


    /**
     * Stops both servers gracefully and cancels PIN rotation.
     */
    public synchronized void stop() {
        cancelPinRotation();

        if (discoveryServer != null) {
            try { discoveryServer.stop(); } catch (Exception e) {
                logger.warn("Error stopping ScannerDiscoveryServer", e);
            }
            discoveryServer = null;
        }
        if (wsServer != null) {
            try { wsServer.stop(1000); } catch (Exception e) {
                logger.warn("Error stopping ScannerWebSocketServer", e);
            }
            wsServer = null;
        }
    }

    /**
     * Rotates to a new PIN without restarting the servers.
     * Existing authenticated sessions remain connected — only new pairings need the new PIN.
     * Also called manually from the pairing dialog "Rotate PIN" button.
     */
    public synchronized String regeneratePin() {
        cancelPinRotation();
        currentPin = generatePin();
        logger.info("Scanner pairing PIN rotated: {}", currentPin);

        if (wsServer != null) {
            wsServer.updatePin(currentPin);
        }
        schedulePinRotation();
        return currentPin;
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    public String getCurrentPin()                     { return currentPin; }
    public ScannerWebSocketServer getWsServer()       { return wsServer; }
    public ScannerDiscoveryServer getDiscoveryServer(){ return discoveryServer; }
    public boolean isRunning()                        { return wsServer != null; }

    public long getConnectedDeviceCount() {
        return wsServer != null ? wsServer.getConnectedDeviceCount() : 0L;
    }

    // ── Internal ──────────────────────────────────────────────────────────────

    private void schedulePinRotation() {
        pinRotationTask = scheduler.schedule(
                () -> {
                    logger.info("Auto-rotating pairing PIN after {} minutes", PIN_ROTATION_MINUTES);
                    regeneratePin();
                },
                PIN_ROTATION_MINUTES, TimeUnit.MINUTES);
    }

    private void cancelPinRotation() {
        if (pinRotationTask != null && !pinRotationTask.isDone()) {
            pinRotationTask.cancel(false);
            pinRotationTask = null;
        }
    }

    private static String generatePin() {
        return String.format("%06d", new SecureRandom().nextInt(1_000_000));
    }
}
