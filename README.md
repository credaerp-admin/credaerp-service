# Tillio POS

Local pharmacy desktop software with billing, inventory, procurement, compliance, backup, and recovery in one native installer.

---

## 1. System Overview & Deployment Model

Tillio is packaged as a **single self-contained native application installer** (`TillioPOS.exe` for Windows and `TillioPOS.dmg` for macOS) using `jpackage`. 

- **Runtime:** Bundled custom JRE built via `jlink` utilizing **Java 25**.
- **Database:** Bundled portable **PostgreSQL 17** server binaries (inside application folder runtime subdirectories).
- **Database Lifecycle:** Automatically started, initialized (`initdb`), configured, and stopped by the application's `PostgresManager` class.
- **Application Home:**
  - Windows: `%USERPROFILE%\Tillio`
  - macOS: `~/Tillio`
- **Application Config:**
  - Mapped to `~/Tillio/config.properties`
- **Database Data Directory:**
  - Mapped to `~/Tillio/data/pgdata`
- **Application Logs:**
  - Mapped to `~/Tillio/logs/pos-application.log` and `~/Tillio/logs/pgsql.log`

---

## 2. Documentation Directory

All authoritative system documentation is located under the `docs/` folder:

- [Documentation Classification & Governance Matrix](docs/GOVERNANCE_MATRIX.md)
- [Go-Live Certification Audit](docs/TILLIO_POS_GO_LIVE_CERTIFICATION_2026-05-30.md)
- [Enterprise Engineering Handbook](docs/ENGINEERING_HANDBOOK.md)
- [Deployment Standard Operating Procedure (SOP)](docs/DEPLOYMENT_SOP.md)
- [Release Management SOP](docs/RELEASE_SOP.md)
- [Operations & Client User Manual](docs/CLIENT_USER_MANUAL.md)
- [Support Troubleshooting Guide](docs/TROUBLESHOOTING_GUIDE.md)
- [High Availability & Disaster Recovery (HA/DR) Runbook](docs/HA_DR_RUNBOOK.md)
- [Backup & Point-in-Time Recovery (PITR) Handbook](docs/BACKUP_PITR.md)

---

## 3. Building a Release

To compile the application fat JAR and generate the native OS installer bundles:

### For macOS (builds `.dmg`):
```bash
# Verify JAVA_HOME is set to JDK 25
./packaging/build-mac.sh
```

### For Windows (builds `.exe`):
```cmd
# Ensure environment is configured with JDK 25
packaging\build-win.bat
```

Windows installers must be built on Windows because `jpackage --type exe`
requires Windows-native installer tooling. From macOS, use
`./packaging/build-mac.sh` for local testing and use the GitHub Actions
`Release Tillio POS` workflow to produce the Windows `.exe`.

Both scripts compile the source code via Maven, construct the lightweight JRE via `jlink`, and use `jpackage` to package the executable alongside the portable PostgreSQL binaries.

---

## 4. Support Tools

Developer-only recovery utilities remain available in the repository root for emergency access:

- `recover-license.sh` / `recover-license.bat` (triggers emergency license recovery)
- `reset-admin.sh` / `reset-admin.bat` (performs emergency password reset)
