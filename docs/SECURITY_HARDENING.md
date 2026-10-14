# CredaERP Security Hardening Handbook
**Version:** 1.0.0  
**Date:** 2026-05-30  
**Owner:** Security Architect & Principal Engineer  
**Target Audience:** Security Engineers, DBAs, DevOps, Compliance Auditors

---

## 1. Security Architecture Overview

CredaERP implements a layered defence-in-depth model across the application, database, and operational layers.

```
┌─────────────────────────────────────────────────────────────────┐
│  LAYER 1: Application Authentication & Access Control          │
│  PBKDF2 password hashing · Account lockout · Session versioning │
│  Role-based permission enforcement · 90-day rotation policy     │
├─────────────────────────────────────────────────────────────────┤
│  LAYER 2: Data Integrity & Immutability                        │
│  Append-only triggers · SHA-256 hash-chained audit log         │
│  GST period locks · Financial year locks · GL constraints       │
├─────────────────────────────────────────────────────────────────┤
│  LAYER 3: Database-Level Protections                           │
│  Parameterized JDBC (no SQL injection surface)                  │
│  Row-level constraints · Deferrable FK checks                   │
│  AES-GCM license key encryption                                 │
└─────────────────────────────────────────────────────────────────┘
```

---

## 2. Authentication & Password Security

### 2.1 Password Hashing
CredaERP uses **PBKDF2-HMAC-SHA256** with 600,000 iterations — exceeding NIST SP 800-132 recommendations.

```java
// From CredentialPolicy.java — hashing configuration
private static final int PBKDF2_ITERATIONS = 600_000;
private static final int SALT_LENGTH_BYTES  = 32;
private static final int HASH_LENGTH_BITS   = 256;
```

**Legacy SHA-256 hashes** (from older versions) are automatically upgraded to PBKDF2 on the user's next successful login. No manual migration is required.

### 2.2 Production Password Policy
| Parameter | Enforced Value |
|---|---|
| Minimum length | 8 characters |
| Complexity | At least one digit and one non-alphanumeric character |
| Maximum age | 90 days (enforced by `CredentialPolicy.checkRotation()`) |
| Failed attempt lockout | After 5 failures: account locked for 30 minutes |
| Session timeout | 30 minutes of inactivity |

### 2.3 Enforcing Password Policy for New Installations
When setting up a new client, the deployment engineer must:
1. Set a strong initial admin password (16+ characters) immediately after first launch.
2. Create individual named accounts for each operator — **never share credentials**.
3. Confirm that `CASHIER` role users cannot access accounting, year-end, or user management screens.

### 2.4 Password Reset Procedures
- **Operator password reset:** Admin performs via **Settings → User Management → Reset Password**.
- **Admin account recovery:** Run the support script (developer-only):
  ```bash
  # macOS/Linux
  ./reset-admin.sh

  # Windows
  reset-admin.bat
  ```
  This script is a privileged operation. Keep it in a secure location inaccessible to clients.

---

## 3. Role-Based Access Control (RBAC)

### 3.1 Role Hierarchy
| Role | Permissions |
|---|---|
| `ADMIN` | Full access — all modules, settings, user management, year-end |
| `MANAGER` | POS billing, inventory, procurement, reports, day closure |
| `PHARMACIST` | POS billing with Schedule H/H1/X, prescription register access |
| `CASHIER` | POS billing (non-controlled drugs only), invoice history, cash collection |
| `STAFF` | Inventory view, stock entry, no billing or financial access |

### 3.2 RBAC Enforcement Points
The `AuthorizationService.requirePermission(Permission perm)` method is called at the start of all admin-level controller initializations:

| Controller | Permission Required |
|---|---|
| `YearEndController` | `YEAR_END_CLOSE` |
| `UserManagementController` | `USER_ADMIN` |
| `GstFilingController` | `GST_FILE` |
| `DatabaseSettingsController` | `DATABASE_ADMIN` |
| `CADashboardController` | `CA_DASHBOARD_VIEW` |

Any attempt to access these screens without the correct role throws an `AuthorizationException` and redirects to the dashboard.

### 3.3 Adding New Permission Gates
When developing new features that require access control:
```java
// At the top of the controller's initialize() method:
AuthorizationService.requirePermission(
    Permission.YOUR_NEW_PERMISSION,
    sessionManager.getCurrentUser()
);
```

---

## 4. Database Immutability Controls

### 4.1 Append-Only Triggers
The following tables have `BEFORE UPDATE OR DELETE` triggers that raise exceptions, preventing any modification after insertion:

| Table | Trigger Name | Protected Operation |
|---|---|---|
| `audit_log` | `fn_block_audit_log_mutation` | UPDATE / DELETE |
| `inventory_ledger` | `fn_block_inventory_ledger_mutation` | UPDATE / DELETE |
| `gl_voucher` | `fn_block_gl_voucher_mutation` | UPDATE / DELETE (posted) |
| `gl_voucher_line` | `fn_block_gl_voucher_line_mutation` | UPDATE / DELETE |
| `h1_dispensing_register` | `fn_block_h1_register_mutation` | UPDATE / DELETE |
| `narcotics_register` | `fn_block_narcotics_mutation` | UPDATE / DELETE |
| `sales_invoice` | `fn_block_sales_invoice_mutation` | UPDATE on statutory fields |

**Attempting a direct SQL delete on these tables will fail:**
```sql
DELETE FROM audit_log WHERE id = 123;
-- ERROR: Audit log entries are immutable and cannot be deleted.
```

### 4.2 GST Period Lock Trigger
Once a GST filing period is locked (`snapshot_locked = TRUE`), the trigger `fn_block_closed_gst_period_mutation()` prevents INSERT or UPDATE of any sales or purchase invoices in that period:
```sql
UPDATE sales_invoice
SET taxable_amount = 0
WHERE invoice_date BETWEEN '2026-04-01' AND '2026-04-30';
-- ERROR: Cannot modify invoices in a locked GST filing period.
```

### 4.3 Financial Year Lock Trigger
After year-end closure, the trigger `fn_block_closed_financial_year_mutation()` prevents backdated entries in the closed year. This is a mandatory control for statutory audit defensibility.

---

## 5. SHA-256 Audit Hash Chain

### 5.1 How the Chain Works
Every write to `audit_log` generates:
```
current_hash = SHA-256(previous_hash || entity_type || entity_id || action || user_id || timestamp)
```

This creates a cryptographic chain where any modification to an existing row — even changing a single character — will cause the hash of all subsequent rows to be invalid.

### 5.2 Verifying Chain Integrity
```sql
-- Returns rows for any chain break detected
-- Should return 0 rows in a healthy system
SELECT * FROM fn_verify_audit_chain_enterprise();
```

**Run schedule:** At minimum once per week and immediately after any suspected tampering event.

### 5.3 Incident Response for Chain Breaks
A chain break is a **Severity 1 security event**. Follow the complete procedure in `TROUBLESHOOTING_GUIDE.md` Scenario 18.

---

## 6. Encryption Controls

### 6.1 License Key Encryption
Software license keys are encrypted using **AES-256-GCM** with a system-derived salt:
- The encryption key is derived from system hardware identifiers.
- The encrypted blob is stored in `LicenseDAO`.
- Decryption is performed in `EncryptionUtil.decrypt()`.
- The signed license payload includes the product profile (`CREDARX`, `CREDARetail`, or `CREDERP`).
- Activation compares that signed product profile with the installed product, so a CredaRx license cannot activate CredaRetail and vice versa.
- Legacy five-field license payloads without a product profile are rejected and must be reissued.

**Never transmit license keys in plain text.** Use the `recover-license.sh` script for legitimate key recovery only.

### 6.2 Database Password Storage
- Database credentials are stored in `config.properties` in plain text on the local file system.
- The config file is readable only by the OS user running CredaERP.
- For production hardening, consider setting file permissions:
  ```bash
  # macOS/Linux — restrict config.properties to owner only
  chmod 600 ~/CredaERP/config.properties
  ```

---

## 7. SQL Injection Prevention

All database queries in CredaERP use JDBC `PreparedStatement` with parameterized placeholders (`?`). String concatenation of user input into SQL is prohibited and verified in code review.

```java
// ✅ CORRECT — parameterized query
String sql = "SELECT * FROM item WHERE tenant_id = ? AND item_name ILIKE ?";
PreparedStatement ps = conn.prepareStatement(sql);
ps.setInt(1, tenantId);
ps.setString(2, "%" + searchTerm + "%");

// ❌ PROHIBITED — SQL injection vulnerability
String sql = "SELECT * FROM item WHERE item_name LIKE '%" + searchTerm + "%'";
```

This is enforced through code review and repository-wide static analysis checks.

---

## 8. Audit Retention Policy

| Data Type | Retention Period | Basis |
|---|---|---|
| `audit_log` table | 3 years rolling in database; archived thereafter | GST Act compliance |
| `inventory_ledger` | 5 years rolling in database; archived thereafter | Drugs & Cosmetics Act |
| `gl_voucher` / `gl_voucher_line` | 7 years minimum | Income Tax Act |
| `sales_invoice` | 7 years minimum | GST Act |
| Application logs (`pos-application.log`) | 90 days | Operational |
| Year-end pg_dump archives | 7 years minimum | Statutory audit |

**Archive Procedure:** The `InventoryLedgerDAO` supports ledger archiving beyond 5 years. GL vouchers older than 7 years may be archived to a cold storage table (`gl_voucher_archive`) after year-end closure.

---

## 9. Production Hardening Checklist

Before a production system is considered security-hardened, verify:

- [ ] Admin password changed from default (min 16 characters, complex)
- [ ] Individual accounts created per operator (no shared accounts)
- [ ] `config.properties` file permissions set to owner-only (`chmod 600`)
- [ ] Default PostgreSQL `postgres` superuser password is set to a strong value
- [ ] PostgreSQL `pg_hba.conf` restricts access to `localhost` only (no remote connections unless required)
- [ ] UPS installed and tested (minimum 1 hour runtime)
- [ ] Automated backup verified and tested with a restore drill
- [ ] `fn_verify_audit_chain_enterprise()` returns 0 rows (chain intact)
- [ ] Application log rotation configured
- [ ] `reset-admin.sh` and `recover-license.sh` scripts stored securely (not on client-accessible desktop)
- [ ] All operator accounts have 90-day password rotation enforced
- [ ] No ADMIN-role accounts issued to daily cashiers
