# CredaERP Knowledge Transfer Handbook
**Version:** 1.1.0  
**Date:** 2026-05-30  
**Owner:** Principal Software Architect & Technical Lead  
**Target Audience:** New Backend Engineers, Junior Developers, Engineering Interns

---

## 1. Codebase Orientation (First Week)

### 1.1 Technology Stack
| Component | Technology | Version |
|---|---|---|
| Language | Java | 25 |
| UI Framework | JavaFX | 25 |
| Build Tool | Maven | 3.9+ |
| Database | PostgreSQL | 17 |
| Migrations | Flyway | 10+ |
| Connection Pool | HikariCP | 5.x |
| Code Reduction | Lombok | 1.18+ |
| Concurrency | Java Virtual Threads | (Project Loom) |

### 1.2 Directory Layout
```
CredaERP/
├── src/
│   ├── main/
│   │   ├── java/com/saitech/pos/
│   │   │   ├── controller/      ← JavaFX UI controllers (THIN — no business logic)
│   │   │   ├── service/         ← Application services (orchestration layer)
│   │   │   ├── dao/             ← Data Access Objects (JDBC queries)
│   │   │   ├── model/           ← Domain model POJOs (Lombok @Data)
│   │   │   └── util/            ← Stateless utility classes
│   │   └── resources/
│   │       ├── db/migration/    ← Flyway SQL migrations (V1__name.sql...)
│   │       ├── fxml/            ← JavaFX layout files (.fxml)
│   │       ├── data/            ← Seed data (medicines_master.csv, hsn.json)
│   │       └── postgres/        ← PostgreSQL tuning configs
│   └── test/                    ← JUnit 5 tests
├── packaging/                   ← Installer packaging assets (.exe/.dmg scripts)
├── docs/                        ← All documentation (this folder)
├── scripts/                     ← Admin and support scripts
└── tools/                       ← Auxiliary database extraction tools
```

---

## 2. Core Domain Design Patterns

### 2.1 The Thin Controller Rule
Controllers must only:
- Bind UI components to model properties
- Call service methods
- Handle UI refresh via the EventBus

Controllers must **NOT**:
- Execute SQL queries directly
- Contain business logic or tax calculations
- Open database connections

```java
// ✅ CORRECT — controller delegates to service
@FXML
private void handleBillComplete() {
    SaleResult result = saleService.processSale(cart, paymentSplit, currentUser);
    eventBus.publish(new SaleCompletedEvent(result.getInvoiceId()));
}

// ❌ WRONG — controller doing DAO work directly
@FXML
private void handleBillComplete() {
    Connection conn = DatabaseUtil.getConnection();  // Never do this in a controller
    String sql = "INSERT INTO sales_invoice...";
    // ...
}
```

### 2.2 DAO Transaction Contract
All DAOs that modify data must accept a `Connection` parameter and must NOT open their own connections internally. This is the **Single Connection Contract**:

```java
// ✅ CORRECT — connection passed in, used throughout
public SaleResult saveSale(SaleInvoice invoice, Connection conn) throws SQLException {
    // All SQL in this method uses the same 'conn'
    // CustomerDAO and other sub-calls also receive 'conn'
}

// ❌ WRONG — dual connection anti-pattern
public SaleResult saveSale(SaleInvoice invoice, Connection conn) throws SQLException {
    // Uses 'conn' for main insert
    CustomerDAO cust = new CustomerDAO();
    cust.updateBalance(id);  // Opens a NEW connection internally — breaks atomicity!
}
```

### 2.3 EventBus for UI Decoupling
The `EventBus` is a simple publish/subscribe system that decouples UI refresh from business logic:

```java
// Publisher (in Service or DAO — after commit)
eventBus.publish(new StockUpdatedEvent(itemId));

// Subscriber (in any Controller)
@Subscribe
public void onStockUpdated(StockUpdatedEvent event) {
    Platform.runLater(() -> refreshStockTable());
}
```

### 2.4 Immutable Ledger Tables
The following tables are **append-only** and enforced by database triggers:
- `audit_log` — SHA-256 hash-chained event log
- `inventory_ledger` — stock movement journal
- `gl_voucher` / `gl_voucher_line` — double-entry accounting entries
- `h1_dispensing_register` — Schedule H1 drug register
- `narcotics_register` — Schedule X narcotics log

**Never** attempt to `UPDATE` or `DELETE` from these tables. Corrections are made via counter-entries (reversal vouchers), not deletions.

---

## 3. Understanding the General Ledger (GL)

The GL is the accounting backbone. Every financial event creates a pair of GL entries:

```
SALE of ₹1,180 (₹1,000 + 9% CGST + 9% SGST)
  → DEBIT:  CASH         ₹1,180
  → CREDIT: SALES_REVENUE ₹1,000
  → CREDIT: CGST_PAYABLE    ₹90
  → CREDIT: SGST_PAYABLE    ₹90
  ─────────────────────────────
  Debit Total: ₹1,180 = Credit Total: ₹1,180 ✅
```

The `GeneralLedgerService` constructs these vouchers. `GlVoucherDAO.insertVoucherIfAbsent` inserts them with an idempotency constraint on `(tenant_id, source_module, source_id)` — so re-running the same posting is safe.

---

## 4. Understanding GST Tax Flow

```
POS Checkout
  └── TaxCalculationService.calculate(item, taxPercent, quantity, supplyType)
        ├── Inclusive mode: back-calculate taxableValue from MRP
        ├── Exclusive mode: add tax on top of net price
        ├── Determine interstate: GstComplianceUtil.resolvePlaceOfSupply(customerGSTIN)
        │     ├── if company.stateCode == customer.stateCode → CGST + SGST
        │     └── if different state codes            → IGST only
        └── Return: TaxResult { taxableValue, cgst, sgst, igst, cessAmount, netAmount }
```

HSN codes drive the tax slabs. Every item must have an HSN code with a corresponding tax record in the `tax` master table.

---

## 5. Running Tests

```bash
# Full test suite
mvn test

# Specific test class
mvn test -Dtest=TaxCalculationServiceTest

# Integration tests only
mvn test -Dtest="*IntegrationTest,*E2ETest"

# Skip tests (build only)
mvn package -DskipTests
```

**Critical tests to understand first:**
- `TaxCalculationServiceTest` — GST math
- `GlVoucherDAOTest` — double-entry validation
- `SaleGlIntegrationTest` — end-to-end sale with GL posting
- `TrialBalanceTest` — Trial Balance correctness
- `GstComplianceServiceTest` — interstate detection

---

## 6. Common New-Developer Mistakes

| Mistake | Correct Approach |
|---|---|
| Formatting SQL strings with user input | Always use `PreparedStatement` with `?` parameters |
| Opening a `Connection` inside a DAO that already received one | Propagate the existing connection; never open a second one |
| Adding business logic in a Controller | Move logic to a dedicated Service class |
| Writing a `DELETE` on `audit_log` or `inventory_ledger` | These are append-only; write a correction entry instead |
| Changing a Flyway migration that's already been applied | Create a **new** migration version instead |
| Hardcoding `tenant_id = 1` in queries | Always parameterize `tenant_id` using `TenantContext.getCurrentTenantId()` |
| Running `VACUUM FULL` during business hours | This takes an exclusive lock — run only in maintenance windows |

---

## 7. Getting Help

- **Deployment issues:** `DEPLOYMENT_SOP.md`
- **DB or infrastructure questions:** `PRODUCTION_OPERATIONS.md`
- **GST calculations:** `ENGINEERING_HANDBOOK.md`
- **Production incidents:** `TROUBLESHOOTING_GUIDE.md`
- **Audit or security concerns:** `SECURITY_HARDENING.md`
