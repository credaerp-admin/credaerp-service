# CredaERP Release Management Standard Operating Procedure (SOP)
**Version:** 1.1.0  
**Date:** 2026-05-30  
**Owner:** Release Engineering & Technical Lead  
**Target Audience:** Release Managers, Senior Developers, DevOps Engineers

---

## 1. Release Philosophy

Every CredaERP release is treated as a **statutory event**. This means:
- A bad release that corrupts a GST period or GL voucher sequence is a **legal liability**.
- A bad release that breaks batch deduction is a **pharmacy compliance failure**.
- Every release must pass a formal, documented approval gate before client deployment.

No release may be shipped without this SOP being executed in full and signed off.

---

## 2. Versioning Standard

CredaERP follows **Semantic Versioning (SemVer)**:

| Segment | Format | Increment Trigger |
|---|---|---|
| Major | `X.0.0` | Breaking schema changes, major module rewrite, JDK upgrade |
| Minor | `0.Y.0` | New features, new Flyway migrations, new reports |
| Patch | `0.0.Z` | Bug fixes, UI corrections, configuration updates |

**Release Tag Format:** Parent releases use `v{MAJOR}.{MINOR}.{PATCH}`. Product releases use a product prefix, for example `credarx-v2.1.0` or `credaretail-v2.1.0`.

---

## 3. Branching Strategy

```
main ─────────────────────────────────────────────►  (Production)
  │
  └── release/v2.1.0 ──────────────────────────────►  (RC Testing)
         │
         └── develop ────────────────────────────────► (Integration)
                │
                └── feature/gst-cess-fix ────────────► (Dev)
```

### Rules:
- `main` must **only** receive merges from approved `release/*` branches.
- All development begins from `develop` branches, submitted via pull request.
- `release/*` branches are **frozen** — no new features allowed, only bug-fix patches.
- Hotfixes on `main` must be cherry-picked back to `develop` immediately.

---

## 4. Pre-Release Checklist

### 4.1 Flyway Migration Review
```bash
# List all new migrations in this release
find src/main/resources/db/migration -name "*.sql" -newer <last_release_tag_date>

# Dry-run migration against staging database
mvn flyway:info -Dflyway.url=jdbc:postgresql://staging-host:5432/pos_db
```

For every new migration file, verify:
- [ ] Idempotent (`CREATE TABLE IF NOT EXISTS`, `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`)
- [ ] No column drops without data archiving
- [ ] No constraint additions on large existing tables without `CONCURRENTLY`
- [ ] Checked against `schema.sql` to ensure convergence

### 4.2 SQL Query Regression Review
```bash
# Run explain plans on all modified DAOs
rg -l "SELECT|INSERT|UPDATE" src/main/java
```

Verify:
- [ ] All new queries use `PreparedStatement` (no string concatenation)
- [ ] New table joins have covering indexes
- [ ] Aggregate queries on `sales_invoice` / `inventory_ledger` are bounded by `tenant_id` and date range

### 4.3 GST Compliance Regression Tests
```bash
mvn test -Dtest=TaxCalculationServiceTest,GstComplianceServiceTest,Gstr1JsonBuilderTest,Gstr3bJsonBuilderTest
```

- [ ] CGST + SGST = Total Tax (intrastate)
- [ ] IGST = Total Tax (interstate)
- [ ] Composition scheme = 0 tax
- [ ] GSTR-1 B2B / B2CS / CDNR / HSN sections populated correctly
- [ ] GSTR-3B RCM ITC and CESS included

### 4.4 Accounting Regression Tests
```bash
mvn test -Dtest=GlVoucherDAOTest,SaleGlIntegrationTest,TrialBalanceTest
```

- [ ] Trial Balance: Debit total = Credit total
- [ ] GL posting failure in strict mode rolls back the parent transaction
- [ ] Idempotent GL insert (ON CONFLICT DO NOTHING confirmed)

### 4.5 Full Test Suite
```bash
mvn clean test -Dsurefire.failIfNoSpecifiedTests=false
```

- [ ] Zero test failures
- [ ] Zero NPE or NullPointerException in logs

---

## 5. Build Generation & Packaging

CredaERP uses `jlink` to build a optimized custom JRE and `jpackage` to package the application with its runtime dependencies (including Java 25 and PostgreSQL 17 server binaries) into a single installer.

### 5.1 macOS Packaging
To generate the `.dmg` application installer on a macOS build machine:
1. Verify `JAVA_HOME` points to JDK 25.
2. Run the build script:
```bash
PRODUCT_PROFILE=CREDARX ./packaging/build-mac.sh
```

**What the script does:**
- Compiles and packages the Maven fat JAR (`pos-2.1.0.jar`).
- Generates a customized JRE (`custom-jre`) via `jlink` containing only the required modules:
  `java.base,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.security.jgss,java.security.sasl,java.sql,jdk.jfr,jdk.unsupported,jdk.unsupported.desktop,java.desktop,java.logging,jdk.crypto.ec,jdk.charsets,java.xml`
- Packages the fat JAR, custom JRE, application metadata, and icons into a native disk image (`packaging/output/mac/CredaERP.dmg`) configured with GC flags (`-XX:+UseZGC -XX:+ZGenerational`) and 1 GB max heap (`-Xmx1G`).

---

### 5.2 Windows Packaging
To generate the `.exe` application installer on a Windows build machine:
1. Verify `JAVA_HOME` is set to JDK 25 in the shell context.
2. Verify WiX Toolset is installed and available on `PATH`.
3. Run the packaging batch file:
```cmd
set PRODUCT_PROFILE=CREDARX
packaging\build-win.bat
```

The Windows `.exe` cannot be generated from macOS because `jpackage --type exe`
depends on Windows-native installer tooling. Use a Windows workstation, a
Windows VM, or the GitHub Actions `Release CredaERP` workflow.

The selected product profile controls the installer name and product key. For
example, `CREDARX` produces `CredaRx-Windows.exe`; the same shared codebase is
used for `CREDERP`, `CREDARX`, and `CREDARetail`.

**What the batch file does:**
- Executes `mvn clean package -DskipTests` to package the fat JAR.
- Performs `jlink` assembly of the lightweight custom JRE (matching macOS modules).
- Executes `jpackage` to build the Windows installer (`packaging/output/win/CredaERP-2.1.0.exe`) configured with native installer attributes:
  - `--win-dir-chooser` (allows custom directory path choice)
  - `--win-shortcut` (desktop shortcut generation)
  - `--win-menu` (Start Menu items creation)

---

## 6. Artifact Signing & Checksum

After building the installer executables, generate and record SHA-256 checksums:

```bash
# macOS checksum
shasum -a 256 packaging/output/mac/CredaERP.dmg > packaging/output/mac/CredaERP.dmg.checksum.txt

# Windows checksum
shasum -a 256 packaging/output/win/CredaERP.exe > packaging/output/win/CredaERP.exe.checksum.txt
```

Store both the installers and their respective checksums on a controlled release directory. Installation engineers must verify the checksum on the client system prior to running the setup files.

---

## 7. Release Tagging

```bash
# Create an annotated CredaRx release tag
git tag -a credarx-v2.1.0 -m "CredaRx v2.1.0 release"

# Push tag to origin
git push origin credarx-v2.1.0
```

Create a release entry in the central repository with:
- Full changelog.
- Attached checksum listings.
- Link to updated user manuals.

---

## 8. Rollback Strategy

Because CredaERP stores client databases in the persistent directory `~/CredaERP/data/pgdata` (which is kept separate from the installation folder), application rollback is straightforward:

1. Stop the active process:
   - Windows: Run `taskkill /IM CredaERP.exe /F`
   - macOS: Run `pkill -f CredaERP`
2. Uninstall the current version.
3. Run the installer for the previous stable release.
4. **Database Rollback:** If the new release applied database migrations that must be rolled back, restore the pre-release `pg_dump` backup file using `pg_restore` bundled with the previous installation:
```bash
"{install}/runtime/pgsql/bin/pg_restore" -h 127.0.0.1 -p 5432 -U postgres -d pos_db -c "D:\CredaERPBackups\pre_release_v2.1.0_backup.dump"
```

---

## 9. Release Approval Gate

Before any release is deployed, verify the sign-off list:

| Role | Sign-off Required For |
|---|---|
| Technical Lead | Code review completeness, regression tests pass |
| DBA | Flyway migration scripts safety and index review |
| Release Manager | Checksum files generated, rollback package verified |
| GST/Compliance Auditor | GSTR calculations and filing periods validation |

---

## 10. Post-Release Monitoring (First 48 Hours)

After client setup, monitor:
- Log files: Check `~/CredaERP/logs/pos-application.log` and `~/CredaERP/logs/pgsql.log`.
- Posting failures: `SELECT COUNT(*) FROM gl_posting_failure WHERE resolved = false;` must be 0.
- Forensic logs: Verify the integrity of the audit chain: `SELECT fn_verify_audit_chain_enterprise();`.
- Backup verification: Confirm database backup files are created correctly at the scheduled closure.
