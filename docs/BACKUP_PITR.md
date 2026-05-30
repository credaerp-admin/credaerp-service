# Tillio Backup & Point-in-Time Recovery (PITR) Handbook
**Version:** 1.1.0  
**Date:** 2026-05-30  
**Owner:** Database Architect & SRE Lead  
**Target Audience:** DBAs, Support Engineers, System Administrators

---

## 1. Backup Strategy Overview

| Backup Type | Frequency | RPO | Retention | Storage |
|---|---|---|---|---|
| **pg_dump logical backup** | Daily (at day closure) | 24 hours | 30 days local | Local disk + cloud drive |
| **WAL archiving** | Continuous (optional) | Minutes | WAL retention period | Archive volume |
| **Year-end archival dump** | Annual (March 31) | N/A | 7 years minimum | External USB + cloud drive |

---

## 2. Automated Daily Backup

### 2.1 How the Automated Backup Works
When the operator performs **Day Closure**, the application's `BackupService` triggers a database dump:
1. A `pg_dump` is executed using the database binaries embedded within the application folder.
2. The filename format is: `pos_db_backup_YYYYMMDD_HHMMSS.dump`
3. The default target folder is `~/TillioBackups/` (macOS) or `D:\TillioBackups\` (Windows, configured in settings).
4. If cloud sync is set up, the backup folder is automatically synced by the OS.

### 2.2 Verify Backup Completeness
To verify that a backup is valid, run pg_restore with `--list` on the backup file using the installation's bundled utilities:
```bash
# macOS
/Applications/TillioPOS.app/Contents/runtime/pgsql/bin/pg_restore --list ~/TillioBackups/pos_db_backup_20260530_180000.dump | head -20

# Windows
"C:\Program Files\TillioPOS\runtime\pgsql\bin\pg_restore.exe" --list D:\TillioBackups\pos_db_backup_20260530_180000.dump | head -20
```

---

### 2.3 Manual Backup (Emergency)
To perform an emergency manual backup:
```bash
# macOS
/Applications/TillioPOS.app/Contents/runtime/pgsql/bin/pg_dump \
  -h 127.0.0.1 \
  -p 5432 \
  -U postgres \
  -F c \
  -b \
  -v \
  -f ~/TillioBackups/pos_db_manual_$(date +%Y%m%d_%H%M%S).dump \
  pos_db

# Windows
"C:\Program Files\TillioPOS\runtime\pgsql\bin\pg_dump.exe" ^
  -h 127.0.0.1 -p 5432 -U postgres -F c -b -v ^
  -f "D:\TillioBackups\pos_db_manual.dump" ^
  pos_db
```

---

## 3. Standard Restore Procedure

### 3.1 Restore to Same Server (Overwrite)
> [!WARNING]
> This destroys the current database. Only proceed if you have confirmed the backup is valid.

```bash
# Step 1: Stop the TillioPOS application (Windows: taskkill /IM TillioPOS.exe /F, macOS: pkill -f TillioPOS)

# Step 2: Recreate the database using the bundled commands
# macOS:
/Applications/TillioPOS.app/Contents/runtime/pgsql/bin/dropdb -h 127.0.0.1 -p 5432 -U postgres pos_db
/Applications/TillioPOS.app/Contents/runtime/pgsql/bin/createdb -h 127.0.0.1 -p 5432 -U postgres pos_db

# Windows:
"C:\Program Files\TillioPOS\runtime\pgsql\bin\dropdb.exe" -h 127.0.0.1 -p 5432 -U postgres pos_db
"C:\Program Files\TillioPOS\runtime\pgsql\bin\createdb.exe" -h 127.0.0.1 -p 5432 -U postgres pos_db

# Step 3: Restore from backup
# macOS:
/Applications/TillioPOS.app/Contents/runtime/pgsql/bin/pg_restore \
  -h 127.0.0.1 -p 5432 -U postgres -d pos_db -v \
  ~/TillioBackups/pos_db_backup_20260530_180000.dump

# Windows:
"C:\Program Files\TillioPOS\runtime\pgsql\bin\pg_restore.exe" ^
  -h 127.0.0.1 -p 5432 -U postgres -d pos_db -v ^
  D:\TillioBackups\pos_db_backup_20260530_180000.dump

# Step 4: Verify row count
# macOS:
/Applications/TillioPOS.app/Contents/runtime/pgsql/bin/psql -h 127.0.0.1 -p 5432 -U postgres -d pos_db -c "SELECT COUNT(*) FROM sales_invoice;"

# Step 5: Restart TillioPOS
```

---

## 4. WAL Archiving Setup (Advanced — For Sub-Day RPO)

WAL archiving can be configured for advanced, high-safety configurations during local development or specialized installations.

### 4.1 Enable WAL Archiving
Add the following lines to `~/Tillio/data/pgdata/postgresql.conf` (macOS) or `%USERPROFILE%\Tillio\data\pgdata\postgresql.conf` (Windows):
```ini
wal_level = replica
archive_mode = on
archive_command = 'test ! -f /mnt/wal-archive/%f && cp %p /mnt/wal-archive/%f'
archive_timeout = 300     # Force WAL segment switch every 5 minutes
```

Restart the application to recycle the PostgreSQL engine connection.

### 4.2 Verify WAL Archiving is Active
Check the archiver stats in the database:
```sql
SELECT archived_count, failed_count, last_archived_wal, last_archived_time
FROM pg_stat_archiver;
```

---

## 5. Point-in-Time Recovery (PITR) Procedure

If a database corruption occurs and you need to restore the state to a specific hour (e.g. 14:00 today):

### Step 1: Stop the Application
- Windows: Run `taskkill /IM TillioPOS.exe /F`
- macOS: Run `pkill -f TillioPOS`

### Step 2: Backup the Current (Corrupt) Database
Take a copy of the database data directory located at `~/Tillio/data/pgdata/` or `%USERPROFILE%\Tillio\data\pgdata\` and archive it.

### Step 3: Restore the Most Recent Base Backup
1. Ensure the PostgreSQL process is stopped.
2. Clean out the active data directory `~/Tillio/data/pgdata/`.
3. Extract the clean base backup files into `~/Tillio/data/pgdata/`.

### Step 4: Configure Recovery Target
Add these lines to the bottom of `~/Tillio/data/pgdata/postgresql.conf`:
```ini
restore_command = 'cp /mnt/wal-archive/%f %p'
recovery_target_time = '2026-05-30 14:00:00'
recovery_target_action = 'promote'
```

### Step 5: Create Recovery Signal File
Create a file named `recovery.signal` directly in the database cluster:
- macOS: `touch ~/Tillio/data/pgdata/recovery.signal`
- Windows: `New-Item -Path "$env:USERPROFILE\Tillio\data\pgdata\recovery.signal" -ItemType File`

### Step 6: Launch TillioPOS
Upon launch, the application's `PostgresManager` starts PostgreSQL. The engine detects `recovery.signal`, replays the WAL logs up to the configured `recovery_target_time`, and promotes the database to active state.

---

## 6. pgBackRest Integration (Enterprise Grade)

For deployments requiring incremental and compressed WAL backups, `pgBackRest` can be configured on the host system pointing to the Tillio database paths.

### 6.1 pgBackRest Configuration
Add a stanza configuration in `/etc/pgbackrest/pgbackrest.conf`:
```ini
[global]
repo1-path=/mnt/pgbackrest
repo1-retention-full=4
start-fast=y
stop-auto=y

[pos_db]
pg1-path=/Users/saikatmac/Tillio/data/pgdata # Target macOS user directory
# On Windows, target %USERPROFILE%\Tillio\data\pgdata
```

Stanza operations, backups, and restores can then be performed using standard pgBackRest commands.

---

## 7. Backup Retention Policy

| Backup Type | Retention Period | Legal Basis |
|---|---|---|
| Daily logical backup | 30 rolling days | Operational recovery |
| Year-end annual dump | 7 years minimum | GST Act: 6-year record retention requirement |
| WAL archive segments | 7–14 days | Operational PITR window |
| Forensic tamper copy | Indefinitely (incident-specific) | Legal hold |

Store year-end backups in **at least two physically separate locations**: one on external USB and one on a cloud drive (Google Drive / OneDrive).
