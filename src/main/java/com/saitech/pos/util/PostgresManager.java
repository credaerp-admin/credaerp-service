package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages the lifecycle of the bundled portable PostgreSQL 17 server.
 *
 * <h3>Production layout (jpackage installer)</h3>
 * <pre>
 *   Windows: {install}\runtime\pgsql\bin\pg_ctl.exe
 *   macOS:   {install}/runtime/pgsql/bin/pg_ctl
 *
 *   Data (user-writable, survives app updates):
 *   Windows: %USERPROFILE%\CredaERP\data\pgdata
 *   macOS:   ~/CredaERP/data/pgdata
 * </pre>
 *
 * <h3>Development mode</h3>
 * When no bundled pg_ctl is found, this class is a no-op and the developer's
 * system-installed PostgreSQL is used unchanged.
 *
 * <h3>Port selection</h3>
 * Prefers port 5432. If occupied (unlikely on a clean pharmacy machine), falls
 * back to 5433 then 5434. The chosen port is stored as a system property
 * {@code db.url} before Constants loads, so HikariCP picks it up automatically.
 */
public class PostgresManager {

    private static final Logger logger = LoggerFactory.getLogger(PostgresManager.class);

    // Relative paths inside the jpackage install directory
    private static final String RUNTIME_DIR  = "runtime";
    private static final String PGSQL_DIR    = "pgsql";

    // Relative paths inside the user's CredaERP home
    private static final String DATA_SUBDIR  = "data";
    private static final String PGDATA_DIR   = "pgdata";
    private static final String LOGS_SUBDIR  = "logs";
    private static final String PG_LOG_NAME  = "pgsql.log";

    private static final int[]  PORT_CANDIDATES        = {5432, 5433, 5434};
    private static final int    READY_POLL_ATTEMPTS    = 30;   // 30 s max wait
    private static final int    READY_POLL_INTERVAL_MS = 1_000;
    private static final int    STOP_TIMEOUT_SECONDS   = 15;

    private static final AtomicBoolean started    = new AtomicBoolean(false);
    private static final AtomicInteger activePort  = new AtomicInteger(0);

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    /**
     * Start the bundled PostgreSQL server, blocking until it is ready.
     * Safe to call multiple times — subsequent calls are no-ops.
     *
     * <p>In development mode (no bundled pg_ctl) this method returns immediately.
     *
     * @throws PostgresStartupException on failure in bundled mode
     */
    public static void start() {
        if (started.get()) return;

        Path pgCtl = findPgCtl();
        if (pgCtl == null) {
            if (isPackagedApplication()) {
                throw new PostgresStartupException(
                    "Bundled PostgreSQL is missing from this installation. " +
                    "Please reinstall CredaERP using a complete installer.");
            }
            logger.info("PostgresManager: No bundled pg_ctl found — running in dev mode (system PostgreSQL).");
            // Still ensure pos_db exists on the system PostgreSQL (same behaviour as production)
            ensurePosDbExists(5432);
            return;
        }

        logger.info("PostgresManager: Bundled pg_ctl found at: {}", pgCtl);
        int port = selectAvailablePort();
        if (port == 0) {
            throw new PostgresStartupException(
                "All candidate ports are in use: " + java.util.Arrays.toString(PORT_CANDIDATES) +
                ". Please free port 5432 and try again.");
        }
        activePort.set(port);

        // Propagate the selected port both to system properties and to the
        // already-loaded DatabaseUtil pool configuration. Constants may have
        // been loaded earlier by tenant/bootstrap code.
        String jdbcUrl = "jdbc:postgresql://127.0.0.1:" + port + "/pos_db";
        System.setProperty("db.url", jdbcUrl);
        DatabaseUtil.switchDatabase(jdbcUrl);
        logger.info("PostgresManager: Set db.url system property → {}", jdbcUrl);

        Path pgData  = getDataDirectory();
        Path logFile = getLogFile();

        try {
            Files.createDirectories(pgData.getParent()); // …/data/
            Files.createDirectories(logFile.getParent()); // …/logs/

            boolean firstBoot = !Files.exists(pgData.resolve("PG_VERSION"));
            if (firstBoot) {
                logger.info("PostgresManager: First boot — initialising database cluster at {}", pgData);
                runInitDb(pgCtl.getParent(), pgData);
                writePostgresConfig(pgData, port);
                writePgHba(pgData);
            } else {
                // Patch port in case the previous run used a different candidate
                patchPort(pgData, port);
                removeStalePidFile(pgData, port);
            }

            logger.info("PostgresManager: Starting PostgreSQL on port {} …", port);
            runPgCtl(pgCtl, pgData, logFile, "start");

            if (!waitUntilReady(port)) {
                throw new PostgresStartupException(
                    "PostgreSQL did not accept connections within " + READY_POLL_ATTEMPTS + " seconds. " +
                    "Check logs at: " + logFile);
            }

            if (firstBoot) {
                createPosDb(port);
            }

            started.set(true);
            logger.info("PostgresManager: PostgreSQL is ready on port {}.", port);

        } catch (PostgresStartupException e) {
            throw e;
        } catch (Exception e) {
            throw new PostgresStartupException("Bundled PostgreSQL startup failed: " + e.getMessage(), e);
        }
    }

    /**
     * Gracefully stop the bundled server (fast shutdown mode).
     * No-op if this manager did not start the server.
     */
    public static void stop() {
        if (!started.compareAndSet(true, false)) return;

        Path pgCtl = findPgCtl();
        if (pgCtl == null) return;

        try {
            logger.info("PostgresManager: Stopping PostgreSQL (mode: fast) …");
            runPgCtl(pgCtl, getDataDirectory(), null, "stop", "-m", "fast");
            logger.info("PostgresManager: PostgreSQL stopped.");
        } catch (Exception e) {
            logger.warn("PostgresManager: Stop error (may already be stopped): {}", e.getMessage());
        }
        activePort.set(0);
    }

    /** @return true if PostgreSQL is accepting connections on the managed port. */
    public static boolean isReady() {
        int p = activePort.get();
        return p > 0 && isAccepting(p);
    }

    /** @return the port PostgreSQL was started on, or 0 if not managed. */
    public static int getActivePort() {
        return activePort.get();
    }

    /**
     * @return true when a bundled pg_ctl binary is present (production / installer mode).
     *         false in development (system PostgreSQL assumed).
     */
    public static boolean isBundledMode() {
        return findPgCtl() != null;
    }

    /**
     * The pgdata directory path (may not exist yet before first boot).
     *
     * <pre>
     *   Windows: %USERPROFILE%\CredaERP\data\pgdata
     *   macOS:   ~/CredaERP/data/pgdata
     * </pre>
     */
    public static Path getDataDirectory() {
        return Paths.get(Constants.getAppHome(), DATA_SUBDIR, PGDATA_DIR);
    }

    // -----------------------------------------------------------------------
    // Internal helpers
    // -----------------------------------------------------------------------

    /**
     * Locate the bundled pg_ctl binary.
     *
     * Searches relative to the running JAR (jpackage layout):
     * <pre>
     *   {install}/app/CredaERP.jar   ← code source
     *   {install}/runtime/pgsql/bin/pg_ctl[.exe]
     * </pre>
     * Also honours the system property {@code tillio.postgres.bin} for
     * overriding the bin directory path (useful for CI or manual installs).
     */
    static Path findPgCtl() {
        String exe = isWindows() ? "pg_ctl.exe" : "pg_ctl";

        // 1. Derive install root from code-source location (jpackage layout)
        try {
            Path jarPath = Paths.get(
                PostgresManager.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            // JAR sits in {install}/app/ → parent twice = {install}/
            Path installRoot = jarPath.getParent().getParent();
            Path[] candidates = {
                // Current bundled layout: jpackage --app-content .../pgsql
                installRoot.resolve("app").resolve(PGSQL_DIR).resolve("bin").resolve(exe),
                // Optional installer/runtime layout retained for compatibility.
                installRoot.resolve(RUNTIME_DIR).resolve(PGSQL_DIR).resolve("bin").resolve(exe),
                installRoot.resolve(PGSQL_DIR).resolve("bin").resolve(exe)
            };
            for (Path candidate : candidates) {
                if (Files.isExecutable(candidate)) {
                    return candidate;
                }
            }
        } catch (Exception e) {
            logger.trace("PostgresManager: JAR-relative pg_ctl probe failed: {}", e.getMessage());
        }

        // 2. System-property override (testing / custom installs)
        String binOverride = System.getProperty("tillio.postgres.bin");
        if (binOverride != null) {
            Path candidate = Paths.get(binOverride).resolve(exe);
            if (Files.isExecutable(candidate)) {
                return candidate;
            }
        }

        return null; // not bundled — dev mode
    }

    private static Path getLogFile() {
        return Paths.get(Constants.getAppHome(), LOGS_SUBDIR, PG_LOG_NAME);
    }

    private static int selectAvailablePort() {
        for (int port : PORT_CANDIDATES) {
            if (!isAccepting(port)) {
                return port;
            }
            logger.debug("PostgresManager: Port {} occupied, trying next.", port);
        }
        return 0;
    }

    private static boolean isAccepting(int port) {
        try (Socket s = new Socket("127.0.0.1", port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void runInitDb(Path pgBin, Path pgData)
            throws IOException, InterruptedException {
        String exe = isWindows() ? "initdb.exe" : "initdb";
        runProcess(new ProcessBuilder(
            pgBin.resolve(exe).toString(),
            "-D", pgData.toString(),
            "-U", "postgres",
            "-A", "trust",
            "-E", "UTF8",
            "--locale=C"
        ), "initdb");
    }

    private static void writePostgresConfig(Path pgData, int port) throws IOException {
        Path conf = pgData.resolve("postgresql.conf");
        String extra =
            "\n# --- CredaERP managed settings ---\n" +
            "listen_addresses = '127.0.0.1'\n" +
            "port = " + port + "\n" +
            "max_connections = 20\n" +
            "shared_buffers = 64MB\n" +
            "work_mem = 4MB\n" +
            "maintenance_work_mem = 32MB\n" +
            "fsync = on\n" +
            "log_destination = 'stderr'\n";
        Files.writeString(conf, Files.readString(conf) + extra);
        logger.info("PostgresManager: postgresql.conf written (port={}).", port);
    }

    private static void writePgHba(Path pgData) throws IOException {
        String hba =
            "# TYPE  DATABASE  USER  ADDRESS        METHOD\n" +
            "local   all       all                  trust\n" +
            "host    all       all   127.0.0.1/32   trust\n" +
            "host    all       all   ::1/128        trust\n";
        Files.writeString(pgData.resolve("pg_hba.conf"), hba);
        logger.info("PostgresManager: pg_hba.conf written (local + 127.0.0.1 only).");
    }

    private static void patchPort(Path pgData, int port) throws IOException {
        Path conf = pgData.resolve("postgresql.conf");
        if (!Files.exists(conf)) return;
        String content = Files.readString(conf);
        content = content.replaceAll("(?m)^\\s*port\\s*=.*$", "port = " + port);
        if (!content.contains("port = " + port)) {
            content += "\nport = " + port + "\n";
        }
        Files.writeString(conf, content);
    }

    private static void removeStalePidFile(Path pgData, int port) {
        Path pid = pgData.resolve("postmaster.pid");
        if (!Files.exists(pid)) return;
        // If the port isn't responding, the server crashed — PID file is stale
        if (!isAccepting(port)) {
            try {
                Files.delete(pid);
                logger.warn("PostgresManager: Removed stale postmaster.pid (hard crash recovery).");
            } catch (IOException e) {
                logger.warn("PostgresManager: Could not remove stale postmaster.pid: {}", e.getMessage());
            }
        }
    }

    private static void runPgCtl(Path pgCtl, Path pgData, Path logFile, String... args)
            throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add(pgCtl.toString());
        for (String a : args) cmd.add(a);
        cmd.add("-D"); cmd.add(pgData.toString());
        if (logFile != null) { cmd.add("-l"); cmd.add(logFile.toString()); }
        cmd.add("-w");
        cmd.add("-t"); cmd.add(String.valueOf(STOP_TIMEOUT_SECONDS));
        runProcess(new ProcessBuilder(cmd), "pg_ctl[" + args[0] + "]");
    }

    private static void runProcess(ProcessBuilder pb, String label)
            throws IOException, InterruptedException {
        // Keep PostgreSQL's native dependencies tied to the bundled binaries.
        // This is important on Windows, where a machine-wide PostgreSQL or
        // another application may otherwise win DLL resolution via PATH.
        if (!pb.command().isEmpty()) {
            try {
                Path executable = Paths.get(pb.command().get(0)).toAbsolutePath();
                Path executableDir = executable.getParent();
                if (executableDir != null) {
                    String existingPath = pb.environment().get("PATH");
                    String bundledPath = executableDir.toString();
                    if (existingPath != null && !existingPath.isBlank()) {
                        bundledPath += java.io.File.pathSeparator + existingPath;
                    }
                    pb.environment().put("PATH", bundledPath);
                }
            } catch (RuntimeException e) {
                logger.debug("PostgresManager: Could not prepend bundled PostgreSQL bin to PATH: {}",
                        e.getMessage());
            }
        }
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) {
                out.append(line).append('\n');
                logger.debug("[{}] {}", label, line);
            }
        }
        int exit = p.waitFor();
        if (exit != 0) {
            throw new IOException(label + " exited " + exit + ": " + out);
        }
    }

    private static boolean waitUntilReady(int port) {
        logger.info("PostgresManager: Waiting for PostgreSQL on port {} …", port);
        for (int i = 0; i < READY_POLL_ATTEMPTS; i++) {
            if (isAccepting(port)) return true;
            try { Thread.sleep(READY_POLL_INTERVAL_MS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
            logger.debug("PostgresManager: … attempt {}/{}", i + 1, READY_POLL_ATTEMPTS);
        }
        return false;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static boolean isPackagedApplication() {
        try {
            Path codeSource = Paths.get(PostgresManager.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            return codeSource.getParent() != null
                    && "app".equalsIgnoreCase(codeSource.getParent().getFileName().toString());
        } catch (Exception e) {
            return false;
        }
    }

    private static void ensurePosDbExists(int port) {
        String url = "jdbc:postgresql://127.0.0.1:" + port + "/postgres";
        try (java.sql.Connection conn = java.sql.DriverManager.getConnection(url, "postgres", "");
             java.sql.Statement stmt = conn.createStatement()) {
            // Check if pos_db already exists before trying to create it
            try (java.sql.ResultSet rs = stmt.executeQuery(
                    "SELECT 1 FROM pg_database WHERE datname='pos_db'")) {
                if (rs.next()) {
                    logger.info("PostgresManager: 'pos_db' already exists — skipping creation.");
                    return;
                }
            }
            stmt.executeUpdate("CREATE DATABASE pos_db");
            logger.info("PostgresManager: 'pos_db' created successfully.");
        } catch (Exception e) {
            logger.warn("PostgresManager: Could not ensure 'pos_db' exists: {}", e.getMessage());
        }
    }

    private static void createPosDb(int port) {
        logger.info("PostgresManager: Creating 'pos_db' database on first boot...");
        String url = "jdbc:postgresql://127.0.0.1:" + port + "/postgres";
        try (java.sql.Connection conn = java.sql.DriverManager.getConnection(url, "postgres", "");
             java.sql.Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE DATABASE pos_db");
            logger.info("PostgresManager: 'pos_db' created successfully.");
        } catch (Exception e) {
            logger.warn("PostgresManager: Could not create 'pos_db' (might already exist): {}", e.getMessage());
        }
    }
}
