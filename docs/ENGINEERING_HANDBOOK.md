# CredaERP Enterprise Engineering Handbook
**Version:** 1.1.0  
**Target Audience:** Backend Developers, DBAs, DevOps, and Support Engineers

---

## 1. System Overview & Architecture

CredaERP is designed as a **Modular Monolith** built on **Java 25**, **JavaFX**, and **PostgreSQL**. The platform serves standalone offline single-till retail pharmacies, achieving banking-grade double-entry financial integrity and Indian GST filing compliance.

### 1.1 Structural Component Architecture

```
┌──────────────────────────────────────────────────────────────────┐
│                       Presentation Layer (GUI)                   │
│         JavaFX Views (.fxml)  <--->  UI Controllers (Thin)       │
└────────────────────────────────┬─────────────────────────────────┘
                                 │ EventBus
                                 ▼
┌──────────────────────────────────────────────────────────────────┐
│                      Application Service Layer                   │
│   SaleService │ PurchaseService │ InventoryService │ GstService  │
└────────────────────────────────┬─────────────────────────────────┘
                                 │
                                 ▼
┌──────────────────────────────────────────────────────────────────┐
│                       Statutory Ledgers & DAOs                   │
│   GlVoucherDAO  │  AuditDAO  │  ItemDAO  │  CustomerLedgerDAO    │
└────────────────────────────────┬─────────────────────────────────┘
                                 │ Parameterized JDBC Transactions
                                 ▼
┌──────────────────────────────────────────────────────────────────┐
│                     PostgreSQL Database Engine                   │
│    Flyway Migrations  │  RLS  │  WORM Triggers  │  Materialized MV│
└──────────────────────────────────────────────────────────────────┘
```

### 1.2 Core Domain Transaction flows

#### 1.2.1 Unified Sales Transaction Flow
When a sale is checked out, `SaleService.processSale` orchestrates the database sequence inside a single database transaction:
1. **Deductions:** Batch-level FIFO inventory deduction (`adjustBatchQuantity` selects earliest batch using `ORDER BY id LIMIT 1` with a `WHERE quantity >= ?` constraint floor).
2. **Registers:** Writes entries to `h1_dispensing_register` or `narcotics_register` if the cart contains controlled medications.
3. **Ledger Posting:** Writes transaction details to the immutable `inventory_ledger`.
4. **General Ledger (GL):** Posts the accounting journal entries atomically to the GL. In `STRICT_ACCOUNTING_MODE` (enabled by default), any GL posting failure or unbalance rolls back the entire invoice transaction.
5. **Hash Chain:** Appends a new event block to `audit_log`, generating a sequential SHA-256 hash chaining back to the previous log entry.

#### 1.2.2 Double-Entry GL Verification
The accounting engine guarantees the single source of truth (SSOT). For every voucher:
- Debit must equal Credit (`debit_amount = credit_amount` down to `0.0001` precision).
- Unbalanced journal entries are rejected by pre-insert Java validations and database-level constraints.
- Digital payment transactions are posted to the unified code `"BANK"`, while cash sales are posted to `"CASH"`.

#### 1.2.3 Indian GST Calculation Mechanics
Taxes are processed through `TaxCalculationService.calculate()` which supports:
- **Intrastate Split:** CGST (50%) + SGST (50%).
- **Interstate Split:** IGST (100%) applied if the customer's state code differs from the company state profile.
- **Rounding:** Residual adjustments ensure that `CGST + SGST + IGST = Total Tax` with zero penny mismatch.
- **Composition Scheme:** Automatic zero-tax passthrough if vendor composition status is active.
- **RCM:** Outward/inward reverse charge mapping.

---

## 2. Local Development Setup

To establish a local development environment, developers run in **Development Mode**. In this mode, since there is no bundled binary layout, `PostgresManager` skips managing the local process, allowing standard development databases to be utilized.

### 2.1 Prerequisites
- **OS:** Windows 10/11, macOS (14+), or Ubuntu Linux (22.04 LTS).
- **RAM:** Minimum 8 GB (Recommended 16 GB).
- **Storage:** Solid State Drive (SSD) with 10 GB free space.

### 2.2 Installing Dependencies

#### macOS Setup:
1. **Java Development Kit (JDK 25):**
   ```bash
   brew install openjdk@25
   export JAVA_HOME=$(/usr/libexec/java_home -v 25)
   ```
2. **PostgreSQL 17:**
   ```bash
   brew install postgresql@17
   brew services start postgresql@17
   ```

#### Windows Setup:
1. Download and install **OpenJDK 25** from a recognized provider (e.g., Eclipse Temurin). Add `JAVA_HOME` to your system environment variables.
2. Download and run the **PostgreSQL 17 installer**. Ensure the PostgreSQL server is running as a local service on port `5432`.

### 2.3 Database Initialization
Create the development database `pos_db` using psql:
```bash
psql -h localhost -U postgres -c "CREATE DATABASE pos_db;"
```

### 2.4 Configuration Setup
Create the folder `CredaERP` in your home directory (`~/CredaERP` on macOS/Linux or `%USERPROFILE%\CredaERP` on Windows).
Create a file named `config.properties` in this directory:
```properties
db.url=jdbc:postgresql://localhost:5432/pos_db
db.user=postgres
db.password=
app.accounting.strictMode=true
app.tenant.id=1
app.environment=development
```

### 2.5 Running the App
To compile, package, and boot the application from Maven:
```bash
mvn clean package -DskipTests
mvn exec:java -Dexec.mainClass="com.saitech.pos.Launcher"
```
During startup, Flyway automatically executes migrations `V1` through `V55`, and the `DatabaseInitializer` imports the offline catalogs (`medicines_master.csv` and `hsn.json` or related seeds).

---

## 3. Build & Release Engineering

CredaERP uses native application launchers built via the Java packaging system.

### 3.1 Git Branching Model
- **`main`:** Stable, production-ready release branch.
- **`develop`:** Integration branch for the next release features.
- **`feature/*`:** Developer topic branches. Must branch off `develop` and require a PR.
- **`release/*`:** Release candidates. Undergo intense automated regression suites.

### 3.2 Compilation and Bundling Commands

#### macOS Release Packaging:
Generates a mountable disk image installer (`.dmg`) enclosing a self-contained macOS App Bundle:
```bash
./packaging/build-mac.sh
```

#### Windows Release Packaging:
Generates a standalone installer executable (`.exe`) with options for desktop shortcut and directory configuration:
```cmd
packaging\build-win.bat
```

This command must run on Windows. Developers working on macOS should build the
macOS `.dmg` locally and use the GitHub Actions Windows runner, or a Windows VM,
for the `.exe` installer.

**Packaging Internals:**
1. Calls `mvn clean package -DskipTests` to package the fat JAR.
2. Invokes `jlink` to build a customized, lightweight runtime JRE containing only required modules.
3. Invokes `jpackage` to generate the native `.exe` or `.dmg` installer bundling the custom JRE, the fat JAR, metadata, and portable PostgreSQL 17 server binaries (packaged inside the runtime subfolder).

### 3.3 Release Verification & QA Checklist
Before any release tag is created, the release manager must verify:
- [ ] No compilation or test warnings (`mvn test` passes cleanly).
- [ ] All Flyway migration scripts are validated and checksums are updated.
- [ ] Trial Balance reports are correct, and GSTR validation runs successfully.
- [ ] SHA-256 release checksum is generated:
  ```bash
  shasum -a 256 packaging/output/mac/CredaERP.dmg > checksum.txt
  ```
