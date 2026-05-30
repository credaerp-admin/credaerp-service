# Tillio POS Deployment Standard Operating Procedure (SOP)
**Version:** 1.1.0  
**Date:** 2026-05-30  
**Owner:** Enterprise DevOps & Release Engineering  
**Target Audience:** Deployment Engineers, Field Installers, Support Engineers

---

## 1. Pre-Deployment Checklist

Before beginning installation at a client site, verify the following:

| Check | Requirement | Notes |
|---|---|---|
| Client Hardware | Intel Core i3 or better, 8 GB RAM minimum, 120 GB SSD | Confirm via system info |
| Operating System | Windows 10/11 64-bit or macOS 14+ | Verify build compatibility |
| Internet (Initial) | Required for first install only | Offline post-installation |
| Power Backup | UPS rated ≥ 1 hour | Mandatory for data safety |
| Backup Drive | External USB or cloud drive accessible | Daily backup target |
| Release Bundle | `TillioPOS-1.0.0.exe` (Windows) or `TillioPOS-1.0.1.dmg` (macOS) | Verify SHA-256 checksum |

### 1.1 Verify Installer Integrity
```bash
# Verify the installer checksum before deployment
shasum -a 256 TillioPOS-1.0.0.exe
# Compare output against the official checksum file released
cat TillioPOS_v1.0.0.checksum.txt
```

---

## 2. Infrastructure Sizing Guide

For a standalone retail pharmacy deployment, the following sizing is authoritative:

| Component | Minimum | Recommended | Notes |
|---|---|---|---|
| CPU | i3 (4 core) | i5/i7 (8 core) | Single cashier; CPU rarely saturated |
| RAM | 8 GB | 16 GB | JVM needs 1 GB, PostgreSQL needs 1-2 GB |
| Disk | 120 GB SSD | 256 GB SSD | 5 years of store data <5 GB; OS needs 40 GB |
| PostgreSQL `shared_buffers` | 64 MB | 256 MB | Configured in postgresql.conf inside DB cluster |
| JVM Heap (`-Xmx`) | 512 MB | 1 GB | JavaFX + virtual threads (`-Xmx1G` by default) |
| HikariCP Pool | 20 connections | 50 connections | `db.pool.maxSize=50` in config |

---

## 3. Step-by-Step Client Installation

Tillio is deployed as a **single, self-contained native application installer** created via `jpackage`. It bundles a custom JRE (Java 25) and a portable, pre-packaged PostgreSQL 17 server. Field engineers do not need to install Java, PostgreSQL, or Flyway separately.

### Step 1: Run the Native Installer

#### For Windows:
1. Copy the `TillioPOS-1.0.0.exe` installer to the client system.
2. Double-click the installer file.
3. Follow the wizard prompts:
   - Accept the license agreement.
   - Choose the installation directory (Default: `C:\Program Files\TillioPOS` or user-defined path).
   - Check options to create a **Desktop Shortcut** and **Start Menu Shortcut**.
4. Click **Install**, then click **Finish** to complete.

#### For macOS:
1. Copy the `TillioPOS-1.0.1.dmg` disk image to the client system.
2. Double-click the `.dmg` file to mount it.
3. Drag the **TillioPOS** app icon into the **Applications** folder.
4. (If blocked by Gatekeeper): Right-click the app, choose **Open**, and confirm on the security prompt.

---

### Step 2: First Launch & Automatic Initialization

Launch the application using the **TillioPOS** desktop shortcut (Windows) or double-clicking the app in the Applications folder (macOS).

The application's `PostgresManager` class automatically initializes and manages the local database lifecycle on startup:
1. **Directory Setup:** Creates the application home directory at `%USERPROFILE%\Tillio` (Windows) or `~/Tillio` (macOS).
2. **Database Initialization (`initdb`):** 
   - Detects that `~/Tillio/data/pgdata` does not exist.
   - Executes the bundled `initdb` command from the installation runtime directory (`{install}/runtime/pgsql/bin/initdb`) to initialize a new PostgreSQL database cluster at `~/Tillio/data/pgdata`.
   - Generates the customized `postgresql.conf` and `pg_hba.conf` files.
3. **Port Selection:** 
   - Probes for available local ports starting at **5432**, falling back to **5433** then **5434** if occupied.
   - Starts the bundled PostgreSQL server on the selected port.
   - Dynamically registers the database connection URL (e.g., `jdbc:postgresql://127.0.0.1:5432/pos_db`) to the system properties.
4. **Flyway Migrations:** Runs migrations `V1` through `V55` automatically.
5. **Catalog Seeding:** Seeds the local database with the master medicine catalog and HSN codes.

> [!NOTE]
> The initial boot and database configuration takes **3–5 minutes** depending on hardware performance. Do not close the application or turn off the computer during this first run.

---

### Step 3: Create the Company Profile
1. Log in with the default operator credentials: `admin` / `admin123` (must be changed immediately).
2. Navigate to **Settings → Company Profile**.
3. Enter:
   - Business name, address, and GSTIN
   - State code (critical for CGST/SGST vs. IGST tax determination)
   - Bank account details (for general ledger matching)
   - Pharmacy and drug license numbers
4. Save the company profile.
5. **Navigate to Settings → User Management and change the admin password immediately.**

### Step 4: Configure Invoice Series
1. Navigate to **Settings → Invoice Configuration**.
2. Set the starting invoice number sequence (e.g., `SALE-2026-0001`).
3. Set the starting purchase return sequences.

### Step 5: Configure GST Tax Slabs
1. Navigate to **Masters → Tax Master**.
2. Verify that the default tax slabs are seeded: 0%, 5%, 12%, 18%, 28%.
3. Verify HSN tax rate assignments for major medicine lines.

### Step 6: Configure Printers
1. Navigate to **Settings → Printer Settings**.
2. Select your thermal invoice printer or A4 laser printer from the system device list.
3. Print a test slip to verify layout boundaries and character rendering.

### Step 7: Configure Backup
1. Navigate to **Settings → Backup Configuration**.
2. Set the local backup path (e.g., `D:\TillioBackups` on a separate drive partition).
3. Optionally configure synchronization to a cloud-synced folder (Google Drive/OneDrive).
4. Verify that **Daily Automatic Backup** is enabled to trigger during day closure.

### Step 8: Create Operator Accounts
1. Navigate to **Settings → User Management**.
2. Create cashier/pharmacist accounts with appropriate restricted roles.
3. Never share the master admin account credentials with daily operators.

### Step 9: Smoke Test Verification
Execute the following checklist to certify the deployment:
```
✅ Login with a cashier account
✅ Search and select a medicine with 12% GST
✅ Execute a test bill (e.g., ₹100 cash sale)
✅ Verify printed invoice lists correct GST rates
✅ Navigate to Reports → Trial Balance and confirm total debits equal credits
✅ Run Day Closure and confirm the physical drawer count matches
✅ Run a manual database backup and verify the .dump file is created successfully
```

---

## 4. Production Configuration Reference

### 4.1 config.properties (Location and Properties)
The runtime configuration file is located at `~/Tillio/config.properties` (macOS) or `%USERPROFILE%\Tillio\config.properties` (Windows).

```properties
# Database URL (dynamically overwritten by PostgresManager if port 5432 is occupied)
db.url=jdbc:postgresql://localhost:5432/pos_db
db.user=postgres
db.password=

# Connection Pool Limits
db.pool.maxSize=50
db.pool.minIdle=5
db.pool.connectionTimeout=10000
db.pool.leakDetectionThreshold=60000
db.pool.maxLifetime=1800000

# Strict Regulatory and Accounting Checks
app.accounting.strictMode=true
app.tenant.id=1
```

### 4.2 PostgresManager Database Configurations
The `PostgresManager` writes these production settings to `~/Tillio/data/pgdata/postgresql.conf`:
```ini
listen_addresses = '127.0.0.1'
port = 5432 # (or 5433 / 5434 depending on port scan)
max_connections = 20
shared_buffers = 64MB
work_mem = 4MB
maintenance_work_mem = 32MB
fsync = on
log_destination = 'stderr'
```

---

## 5. Rollback and Maintenance Procedures

If a version deployment fails or a database recovery is required:

### Step 1: Stop the Application & Database
To close the application, simply exit the window. If the UI is locked up:
```bash
# Windows: Terminate TillioPOS process (which kills Java and the DB process)
taskkill /IM TillioPOS.exe /F

# macOS:
pkill -f TillioPOS
```

### Step 2: Roll Back to a Previous Version
Since the application database is stored safely in `~/Tillio/data/pgdata` (outside the installation folder), you can safely uninstall the current version and run the installer for the previous release (`.exe` or `.dmg`).

### Step 3: Restore Database from Backup
If migration discrepancies occurred or database files got corrupted:
1. Stop the application.
2. Open terminal and navigate to the installation directory.
3. Run `pg_restore` using the bundled binaries inside the runtime directory:
```bash
# Windows:
"{install}\runtime\pgsql\bin\pg_restore.exe" -h 127.0.0.1 -p 5432 -U postgres -d pos_db -c "D:\TillioBackups\pos_db_manual_20260530_180000.dump"

# macOS:
/{install}/runtime/pgsql/bin/pg_restore -h 127.0.0.1 -p 5432 -U postgres -d pos_db -c "~/TillioBackups/pos_db_manual_20260530_180000.dump"
```
4. Restart the application.
