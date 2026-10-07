# CredaERP High Availability & Disaster Recovery (HA/DR) Runbook
**Version:** 1.1.0  
**Date:** 2026-05-30  
**Owner:** SRE Lead & Database Architect  
**Target Audience:** DBAs, Support Engineers, DevOps

---

> [!IMPORTANT]
> **Scope:** This runbook applies to the **standalone single-till retail pharmacy** deployment model. Multi-node replication, logical standby, and automated failover are **out of scope** for this edition and are addressed in `MULTI_TENANT_SAAS.md`.

---

## 1. Recovery Objectives

| Parameter | Target |
|---|---|
| **RTO (Recovery Time Objective)** | ≤ 30 minutes (single-store offline) |
| **RPO (Recovery Point Objective)** | ≤ 24 hours (daily backup) |
| **Maximum Data Loss Acceptable** | One business day (last day closure backup) |
| **Backup Frequency** | Daily (automated at day closure) |
| **Backup Retention** | 30 days local + indefinite cloud drive |

---

## 2. Backup Architecture

CredaERP uses a dual-path backup strategy:

```
PostgreSQL (pos_db)
        │
        ├──► pg_dump (daily, triggered at Day Closure)
        │         │
        │         ├──► Local Backup Path  (D:\CredaERPBackups\)
        │         └──► Cloud Drive Sync   (Google Drive / OneDrive folder)
        │
        └──► WAL Archiving (optional, enabled via wal_level=replica)
                  └──► pgBackRest Archive (advanced deployments only)
```

### 2.1 Automated Backup Location
- **Windows:** Configured in Settings → Backup Configuration → Local Path (e.g. `D:\CredaERPBackups\`)
- **macOS:** `~/CredaERPBackups/` (default)
- **Cloud Drive:** Sync the backup folder to Google Drive or OneDrive

### 2.2 Manual Backup Command
If needed, trigger a manual backup using the pg_dump utility located inside the application installation's runtime folder:
```bash
# macOS
/Applications/CredaERP.app/Contents/runtime/pgsql/bin/pg_dump -h 127.0.0.1 -p 5432 -U postgres -F c -b -v \
  -f ~/CredaERPBackups/pos_db_$(date +%Y%m%d_%H%M%S).dump pos_db

# Windows
"C:\Program Files\CredaERP\runtime\pgsql\bin\pg_dump.exe" -h 127.0.0.1 -p 5432 -U postgres -F c -b -v ^
  -f D:\CredaERPBackups\pos_db_manual.dump pos_db
```

---

## 3. Disaster Recovery Scenarios

### Scenario 1: Application Crash (Java OOM or unhandled exception)

**Symptoms:** App window closes unexpectedly; billing interrupted mid-transaction.

**Recovery Steps:**
1. Check the application log:
   - Windows: `%USERPROFILE%\CredaERP\logs\pos-application.log`
   - macOS: `~/CredaERP/logs/pos-application.log`
2. Look for `OutOfMemoryError` → increase JVM heap in the `CredaERP.cfg` configuration file (see details in Scenario 2 of the troubleshooting guide).
3. Re-launch **CredaERP**.
4. ACID compliance guarantees that any uncommitted transaction at crash time was automatically rolled back by the database. No data corruption.

---

### Scenario 2: Accidental Data Deletion or Corruption

**Symptoms:** Wrong items deleted, invoices corrupted, incorrect GL entries found.

> [!CAUTION]
> Do NOT attempt SQL-level fixes without DBA guidance. Incorrect updates on immutable ledger tables will break the audit hash chain.

**Recovery Steps:**
1. **Identify the last clean backup:**
   - Windows: Check `D:\CredaERPBackups\`
   - macOS: Check `~/CredaERPBackups/`
2. **Create a point-in-time restore database** (do NOT overwrite the live `pos_db`):
   Create a temporary database using postgres tools:
   ```bash
   # Utilizing the installation's bundled binaries
   pg_restore -h 127.0.0.1 -p 5432 -U postgres -d pos_db_restore ~/CredaERPBackups/pos_db_backup.dump
   ```
3. **Compare data** between `pos_db` and the restore DB to identify the specific corrupted rows.
4. **Surgical repair:** Extract the specific rows from the restore and re-insert them using a DBA-authored migration script.
5. **Full restore** (nuclear option — use only if corruption is widespread):
   Stop the application, drop the active database, recreate it, and restore from dump:
   ```bash
   # From terminal using bundled bin utilities:
   dropdb -h 127.0.0.1 -p 5432 -U postgres pos_db
   createdb -h 127.0.0.1 -p 5432 -U postgres pos_db
   pg_restore -h 127.0.0.1 -p 5432 -U postgres -d pos_db ~/CredaERPBackups/pos_db_backup.dump
   ```

---

### Scenario 3: PostgreSQL Service Failure

**Symptoms:** App shows "Database connection failed" on startup.

**Diagnosis:**
Since PostgreSQL is portable and managed by `PostgresManager`, check the engine log first:
- Windows: `%USERPROFILE%\CredaERP\logs\pgsql.log`
- macOS: `~/CredaERP/logs/pgsql.log`

**Recovery:**
1. **Conflicting Instances:** Ensure no other PostgreSQL engine is running on the target ports (5432, 5433, 5434). If another service is holding all candidate ports, stop it.
2. **Stale PID Clean:** If the app crashed, `PostgresManager` will clean up any stale `postmaster.pid` file. If database startup issues persist, manually delete the file at `~/CredaERP/data/pgdata/postmaster.pid` and start the CredaERP application again.

---

### Scenario 4: Hardware Failure (Disk / Motherboard)

**Symptoms:** System fails to boot; data inaccessible.

**Recovery Steps:**
1. Procure a replacement machine meeting the hardware specifications in `DEPLOYMENT_SOP.md`.
2. Run the native `CredaERP` installer (`.exe` or `.dmg`).
3. Copy the latest backup file from the external USB or cloud drive.
4. Launch the application to let `PostgresManager` initialize the home directory layout and database structure.
5. Exit the application to stop the background database engine.
6. Run the database restore utilizing the installer's bundled `pg_restore` executable:
   ```bash
   # Windows:
   "C:\Program Files\CredaERP\runtime\pgsql\bin\pg_restore.exe" -h 127.0.0.1 -p 5432 -U postgres -d pos_db D:\CredaERPBackups\pos_db_YYYYMMDD.dump
   
   # macOS:
   /Applications/CredaERP.app/Contents/runtime/pgsql/bin/pg_restore -h 127.0.0.1 -p 5432 -U postgres -d pos_db ~/CredaERPBackups/pos_db_YYYYMMDD.dump
   ```
7. Start **CredaERP** and verify that the data has restored.

---

### Scenario 5: Ransomware or Physical Theft

**Symptoms:** Files encrypted; workstation unrecoverable.

**Recovery:**
1. Procure a new machine.
2. Retrieve the backup from the **cloud drive** (Google Drive / OneDrive — unaffected by local ransomware if the sync was current).
3. Follow **Scenario 4** recovery steps above.
4. Change all user passwords immediately.
5. Review the `audit_log` table on the restored database for any suspicious entries before the ransomware event.

---

## 4. Annual DR Drill Checklist

A recovery drill must be performed **at least once per year** (recommended: before the financial year-end closure):

- [ ] Trigger a manual backup to a test location
- [ ] Recreate a temporary restore database on a testing environment
- [ ] Restore the dump successfully
- [ ] Verify row counts match: `SELECT COUNT(*) FROM sales_invoice;`
- [ ] Verify Trial Balance balances in the restored DB
- [ ] Verify `fn_verify_audit_chain_enterprise()` returns no chain breaks
- [ ] Document RTO: time taken from backup retrieval to verified restore
- [ ] Record drill results and file in the operational log

---

## 5. WAL Archiving (Advanced — Optional)

For deployments requiring sub-day RPO, enable WAL-level archiving. This allows restore to any point within the WAL retention window.

**PostgreSQL configuration additions (added to pgdata/postgresql.conf):**
```ini
wal_level = replica
archive_mode = on
archive_command = 'cp %p /mnt/wal-archive/%f'
restore_command = 'cp /mnt/wal-archive/%f %p'
```

**Point-in-Time Recovery (PITR) to specific timestamp:**
```ini
recovery_target_time = '2026-05-30 14:30:00'
recovery_target_action = 'promote'
```

Full PITR configuration and restore procedures are documented in `BACKUP_PITR.md`.
