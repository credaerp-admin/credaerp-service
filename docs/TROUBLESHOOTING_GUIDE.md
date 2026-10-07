# CredaERP Support Troubleshooting Guide
**Version:** 1.1.0  
**Date:** 2026-05-30  
**Owner:** Support Engineering & SRE  
**Target Audience:** Tier-1 Support, Deployment Engineers, DBAs

---

## Quick Triage Reference

| Symptom | Likely Cause | Jump To |
|---|---|---|
| "Database connection failed" at startup | PostgreSQL server not running or port conflict | Scenario 1 |
| App crashes with OutOfMemoryError | JVM heap too small (needs .cfg update) | Scenario 2 |
| Migration fails at startup | Flyway checksum mismatch | Scenario 3 |
| Invoice prints but GL not updated | Strict mode off or GL failure | Scenario 4 |
| Trial Balance doesn't balance | GL posting failure accumulated | Scenario 5 |
| GST figures don't match portal | Tax calculation or period issue | Scenario 6 |
| Inventory stock shows wrong count | Master stock drift from ledger | Scenario 7 |
| Day closure fails | Unresolved GL failures or lock conflict | Scenario 8 |
| Connection pool exhausted | Long-running queries / leaks | Scenario 9 |
| Printer not responding | Driver or port issue | Scenario 10 |
| Audit chain break alert | Tampered or skipped audit entry | Scenario 11 |
| Replication lag (advanced) | WAL archiving delay | Scenario 12 |
| Batch mismatch on billing | FIFO deduction inconsistency | Scenario 13 |
| Scheduler not running | Quartz job failed silently | Scenario 14 |
| Cache showing stale data | TTL expiry or NOTIFY failure | Scenario 15 |
| Report generating OOM | Large result set, streaming skipped | Scenario 16 |
| PITR recovery needed | WAL archive restore procedure | Scenario 17 |
| Forensic tamper detected | Unauthorized DB modification | Scenario 18 |
| Lost or forgotten Admin credentials | Locked out / forgotten password | Scenario 19 |

---

## Scenario 1: Database Connection Failure

**Error Message:** `"Database connection failed. Please contact support."`  
**Logged As:** `HikariPool-1 - Connection is not available, request timed out after 10000ms` or `PostgresStartupException: PostgreSQL did not accept connections within 30 seconds.`

**Diagnosis Steps:**
CredaERP manages its own portable database lifecycle using `PostgresManager`.
1. Check the logs:
   - Check the application log at `~/CredaERP/logs/pos-application.log` or `%USERPROFILE%\CredaERP\logs\pos-application.log` to see what port was selected (5432, 5433, or 5434).
   - Check the database engine log at `~/CredaERP/logs/pgsql.log` or `%USERPROFILE%\CredaERP\logs\pgsql.log` to identify database startup crashes.
2. Check if a database process is already active or if a stale PID file exists:
   - **macOS:** Check for active postgres processes using `ps aux | grep pgsql`.
   - **Windows:** Check for active processes in PowerShell using `Get-Process postgres, pg_ctl`.

**Fixes:**
1. **Stale PID Recovery:** If the computer crashed hard, `PostgresManager` automatically removes the stale `~/CredaERP/data/pgdata/postmaster.pid` file on startup. If it fails to clean up, stop the app, delete that file manually, and restart the app.
2. **Port Conflict:** If all candidate ports (5432, 5433, 5434) are bound by external instances of PostgreSQL or other services, `PostgresManager` will fail. You must stop the conflicting external service or change the external service's port, then launch CredaERP.
3. **Manual Engine Stop:** If the database process hung in the background:
   - Windows: Run `taskkill /IM postgres.exe /F` and `taskkill /IM pg_ctl.exe /F`
   - macOS: Run `pkill -f pgsql` or `pkill -f postgres`

---

## Scenario 2: JVM OutOfMemoryError

**Error Message:** `java.lang.OutOfMemoryError: Java heap space`  
**Logged In:** `pos-application.log`

**Diagnosis:**
```bash
# Windows
Select-String "OutOfMemoryError" "$env:USERPROFILE\CredaERP\logs\pos-application.log"
# macOS
grep "OutOfMemoryError" ~/CredaERP/logs/pos-application.log
```

**Fix — Increase JVM Heap in jpackage Configuration:**
Because CredaERP is packaged as a single self-contained application via `jpackage`, JVM settings are loaded from a configuration file within the installation directory.
1. Locate the configuration file `CredaERP.cfg` (or `CredaERP.ini` depending on system release):
   - **Windows:** `C:\Program Files\CredaERP\app\CredaERP.cfg` (Requires Administrator permissions to edit).
   - **macOS:** `/Applications/CredaERP.app/Contents/app/CredaERP.cfg`
2. Open the file in a text editor and locate the `[JVMOptions]` section.
3. Find or add the `-Xmx` parameter.
   - To set a 2 GB limit, change/add:
     ```ini
     [JVMOptions]
     jvmarg=-Xmx2g
     ```
4. Save the file and restart the application.

---

## Scenario 3: Flyway Migration Failure

**Error Message:** `"FlywayException: Validate failed: Migration checksum mismatch for migration version V55"`

**Cause:** A database migration file was modified on disk or the database table structures diverged from the release schema.

**Diagnosis:**
```sql
SELECT version, description, checksum, installed_on, success
FROM flyway_schema_history
ORDER BY installed_rank DESC
LIMIT 10;
```

**Fix — Repair Checksum:**
Since the runtime PostgreSQL server runs locally, run Flyway repair using the database tools or through a development environment:
```bash
# Execute flyway repair using Maven or CLI targeting the local DB port (e.g. 5432)
mvn flyway:repair -Dflyway.url=jdbc:postgresql://127.0.0.1:5432/pos_db -Dflyway.user=postgres -Dflyway.password=
```

---

## Scenario 4: GL Posting Failure (Invoice Saved, No Ledger Entry)

**Symptom:** A sale is recorded in invoice history but the General Ledger has no corresponding vouchers.

**Diagnosis:**
```sql
SELECT id, source_module, source_id, error_message, created_at, resolved
FROM gl_posting_failure
WHERE resolved = false
ORDER BY created_at DESC;
```

**Fix:**
1. Identify the `source_id` (sale invoice ID) from the table.
2. Review the logged error message.
3. Once the root cause (e.g., missing account codes or invalid ledger configuration) is corrected, navigate in the app to **Accounting → GL Failure Retry** to re-post.

---

## Scenario 5: Trial Balance Out of Balance

**Symptom:** Trial Balance report shows Debit ≠ Credit total.

**Diagnosis:**
```sql
SELECT v.id, v.voucher_date, v.voucher_type, v.source_id,
       SUM(l.debit_amount) AS total_dr, SUM(l.credit_amount) AS total_cr,
       ABS(SUM(l.debit_amount) - SUM(l.credit_amount)) AS imbalance
FROM gl_voucher v
JOIN gl_voucher_line l ON l.voucher_id = v.id AND l.tenant_id = v.tenant_id
WHERE v.status = 'POSTED'
GROUP BY v.id, v.voucher_date, v.voucher_type, v.source_id
HAVING ABS(SUM(l.debit_amount) - SUM(l.credit_amount)) > 0.0001;
```

**Fix:** Unbalanced vouchers are blocked in production via `app.accounting.strictMode=true`. If one bypassed validation, escalate the `source_id` to engineering. Do not patch voucher lines directly via SQL updates as it breaks the sequential audit log signature.

---

## Scenario 6: GST Figures Don't Match Portal

**Symptom:** GSTR-1 exported reports show differences from actual receipts.

**Diagnosis:**
1. Verify the **GST filing period** is set correctly.
2. Verify that customer state codes are aligned (missing state codes fall back to B2CS intra-state calculations).
3. Search for sales with negative entries or returns:
   ```sql
   SELECT invoice_date, SUM(taxable_amount) AS taxable, SUM(cgst_amount) AS cgst
   FROM sales_invoice
   WHERE tenant_id = 1 AND invoice_date BETWEEN '2026-05-01' AND '2026-05-31'
   GROUP BY invoice_date;
   ```

---

## Scenario 7: Inventory Stock Count Drift

**Symptom:** Item stock levels differ from actual batch sums.

**Diagnosis:**
```sql
SELECT 
    i.item_code, i.item_name, i.current_stock AS master_stock,
    COALESCE(SUM(b.quantity), 0) AS actual_batch_stock,
    i.current_stock - COALESCE(SUM(b.quantity), 0) AS drift
FROM item i
LEFT JOIN item_batch b ON b.item_id = i.id AND b.tenant_id = i.tenant_id
GROUP BY i.id, i.item_code, i.item_name, i.current_stock
HAVING ABS(i.current_stock - COALESCE(SUM(b.quantity), 0)) > 0.001;
```

**Fix:**
1. Navigate to **Inventory → Stock Reconciliation** in the user interface.
2. Run the reconciliation to synchronize `item.current_stock` with active batch sums.

---

## Scenario 8: Day Closure Failure

**Symptom:** Day closure fails or reports a validation error.

**Common Causes:**
1. **Unposted GL Failures:** Resolve all failures listed in Scenario 4 before performing day end.
2. **Missing Cash Input:** Verify that the cashier entered the drawer's physical cash count.

---

## Scenario 9: Connection Pool Exhaustion

**Symptom:** System locks up; logs report connection timeout.

**Diagnosis:**
Use `pg_stat_activity` to find active connections:
```sql
SELECT pid, query_start, NOW() - query_start AS duration, query
FROM pg_stat_activity
WHERE datname = 'pos_db' AND state = 'active'
ORDER BY duration DESC;
```

**Fix:**
Terminate long-running queries manually:
```sql
SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE pid = <pid>;
```

---

## Scenario 10: Printer Not Responding

**Diagnosis:**
1. Check the physical printer power and USB connection.
2. In the CredaERP app, go to **Settings → Printer Settings** and click **Print Test Page**.
3. If it fails, print a page from the operating system's settings to verify the drivers are functional.

---

## Scenario 11: Audit Chain Break Alert

**Symptom:** Tamper alert banner appears in the application.

> [!CAUTION]
> An audit chain break indicates database tampering. The hash signature chain has broken.

**Diagnosis:**
Run the verification check:
```sql
SELECT * FROM fn_verify_audit_chain_enterprise();
```
Escalate immediately to the security officer. Preserve log files and take a full backup.

---

## Scenario 12: Replication Lag
(Replication is out of scope for local single-till installations).

---

## Scenario 13: Batch Mismatch on Billing
If the batch inventory changed during sale processing (e.g. stock was sold or edited), the FIFO algorithm will auto-allocate the next eligible batch to prevent stock discrepancies. This is by design.

---

## Scenario 14: Scheduler Job Failure

**Symptom:** Scheduled tasks (such as daily backups) are not firing.

**Diagnosis:**
Check `pos-application.log` for Quartz errors:
```bash
grep -i "Quartz" ~/CredaERP/logs/pos-application.log
```
Restart the application to re-initialize the job scheduler threads.

---

## Scenario 15: Cache Showing Stale Data
Navigate to **Settings → Cache Management → Clear All Caches** to flush memory maps.

---

## Scenario 16: Report OOM / Timeout
If a multi-year ledger export fails due to heap limits:
1. Adjust the JVM heap size in `CredaERP.cfg` (Scenario 2).
2. Export the report in shorter monthly or quarterly intervals.

---

## Scenario 17: PITR Recovery Required
Refer to the detailed recovery walkthrough in [BACKUP_PITR.md](file:///Users/saikatmac/Documents/CredaERP/CredaERP/docs/BACKUP_PITR.md).

---

## Scenario 18: Forensic Tamper Detected

**Symptom:** Cryptographic audit trail checks report structural violations.

**Immediate Response:**
1. Preserve log folders: `~/CredaERP/logs/` completely.
2. Take a database dump using the installation's bundled binaries:
```bash
# Windows
"C:\Program Files\CredaERP\runtime\pgsql\bin\pg_dump.exe" -h 127.0.0.1 -p 5432 -U postgres -F c -b pos_db > forensic_backup.dump

# macOS
/Applications/CredaERP.app/Contents/runtime/pgsql/bin/pg_dump -h 127.0.0.1 -p 5432 -U postgres -F c -b pos_db > forensic_backup.dump
```
3. Contact the legal compliance team before modifying any database files.

---

## Scenario 19: Administrator Password Recovery

**Symptom:** The client has forgotten their admin password or is locked out of the `admin` account, and needs to recover access.

**Pre-requisites:**
1. Support Engineer has local or remote terminal/command access to the client machine.
2. The CredaERP application must be closed before running the recovery.

**Step-by-Step Recovery Procedure:**

### Step 1: Open Terminal / Command Prompt with Administrative Privileges
- **Windows:** Right-click Command Prompt (`cmd.exe`) and select **Run as administrator**.
- **macOS / Linux:** Open Terminal.

### Step 2: Navigate to the CredaERP Installation Directory
Navigate to the directory where the CredaERP application is installed:
- **Windows:**
  ```cmd
  cd "C:\Program Files\CredaERP"
  ```
- **macOS:**
  ```bash
  cd "/Applications/CredaERP.app/Contents"
  ```
- **Linux:**
  ```bash
  cd "/opt/CredaERP"
  ```

### Step 3: Run the Recovery Script
Execute the recovery script corresponding to the operating system. The script automatically runs PostgreSQL from the bundled package, boots the Java utility utilizing the local JRE, and terminates the PostgreSQL database cleanly upon completion.

- **Windows:**
  ```cmd
  reset-admin.bat
  ```
- **macOS / Linux:**
  ```bash
  ./reset-admin.sh
  ```

### Step 4: Reset the Admin Password
1. When prompted by the tool:
   `Enter new admin password: `
   Type the new administrative password (minimum 10 characters) and press Enter.
2. When prompted:
   `Confirm new admin password: `
   Retype the password and press Enter.
3. The tool will print the following output on success:
   ```text
   Hashing password...
   Updating database...
   SUCCESS: Admin password has been reset successfully.
   You can now log in to CredaERP with the new credentials.
   ```

### Step 5: Start the Application and Log In
- Launch the CredaERP desktop application.
- Log in using username `admin` and the newly configured password.

