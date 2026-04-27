# JIRA TASK TEMPLATES - COPY & PASTE READY

**Instructions:**
1. Copy each task below
2. Paste into JIRA "Create Issue" dialog
3. Customize Epic, Sprint, Assignee as needed
4. Link subtasks in order

---

## TASK P0-001: Implement Interstate GST (IGST) Detection & Calculation

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-001] Implement IGST Detection & Tax Calculation Logic

Priority: CRITICAL
Sprint: Phase 0 - Week 2

Story Points: 15

Description:
## Problem
Tax calculation in POSController always divides tax 50-50 as CGST/SGST, ignoring place of supply. 
Inter-state sales incorrectly taxed as intra-state, violating GST Act Section 5.

## Solution
- Detect if place_of_supply_state != company_state
- If interstate: IGST = 100% of tax, CGST = SGST = 0
- If intra-state: CGST = SGST = 50%, IGST = 0
- Validate invoice balance on save

## Technical Details
1. Add method: isInterstate(companyState, posState) in POSController
2. Modify: recalculateItemTaxes() to call state detection
3. Update: billTable display to show IGST column
4. Update: GstInvoiceDocumentFactory to render IGST row

## Acceptance Criteria
- [ ] Inter-state invoices show IGST only (CGST/SGST = 0)
- [ ] Intra-state invoices show CGST+SGST only (IGST = 0)
- [ ] Invoice balance: (ItemPrice + CGST + SGST + IGST) == NetAmount
- [ ] Unit tests: 100% code coverage
- [ ] Invoice PDF displays correct tax row
- [ ] QA validation: Both real & edge cases pass

## Dependencies
- Blocked by: P0-002 (IGST schema columns must exist first)

## Files to Modify
- src/main/java/com/saitech/pos/controller/POSController.java (lines 898-990)
- src/main/java/com/saitech/pos/util/print/GstInvoiceDocumentFactory.java (lines 42-52)
- src/test/java/com/saitech/pos/gst/IgstCalculationTest.java (NEW)

## Subtasks
1. [ ] Implement isInterstate() method with unit tests
2. [ ] Update recalculateItemTaxes() logic
3. [ ] Update UI table to show IGST column
4. [ ] Update invoice template rendering
5. [ ] Create integration test (invoice save + balance check)
6. [ ] Code review + sign-off

## Test Cases
| Scenario | Company State | POS State | Expected CGST | Expected SGST | Expected IGST |
|----------|---------------|-----------|---------------|---------------|---------------|
| Intra-state | WB (19) | WB (19) | 2.50 | 2.50 | 0 |
| Inter-state | WB (19) | MH (27) | 0 | 0 | 5.00 |
| Null POS | WB (19) | NULL | 2.50 | 2.50 | 0 (default) |

## Definition of Done
- Code merged to develop branch
- All tests passing in CI/CD
- Code review approved (2 reviewers)
- QA sign-off on test matrix
- Documentation updated

Assignee: [Backend Dev 1]
Labels: gst, tax, critical-path, phase0
```

---

## TASK P0-002: Add IGST Storage to Database Schema

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-002] Add IGST Columns to Sales/Purchase Tables

Priority: CRITICAL
Sprint: Phase 0 - Week 1

Story Points: 3

Description:
## Problem
Database tables sales_item, sales_invoice, purchase_item, purchase_invoice lack igst_amount columns.
Without IGST storage, interstate tax data is lost on invoice save.

## Solution Add IGST columns to:
- sales_item (igst_amount, is_interstate)
- sales_invoice (igst_amount)
- purchase_item (igst_amount, is_interstate)
- purchase_invoice (igst_amount)
- sales_return, sales_return_item (igst_amount)
- purchase_return, purchase_return_item (igst_amount)

## Technical Details
1. Create SQL migration script (idempotent, can run multiple times)
2. Add CHECK constraint: (cgst + sgst + igst - tax) < 0.01
3. Create performance index on (is_interstate, invoice_date)
4. Update ORM models (Lombok @Data with new fields)
5. Verify backward compatibility (old records: igst = 0)

## Acceptance Criteria
- [ ] All tables updated with IGST columns
- [ ] Data type: DECIMAL(10,2) for items, DECIMAL(12,2) for invoices
- [ ] Constraints enforced tax component sum
- [ ] Indexes created (performance for interstate queries)
- [ ] Migration script is idempotent
- [ ] ORM models compile without errors
- [ ] No data loss after migration

## Files to Modify
- src/main/resources/schema_migration_p0_002.sql (NEW)
- src/main/java/com/saitech/pos/model/SaleItem.java
- src/main/java/com/saitech/pos/model/SaleInvoice.java
- src/main/java/com/saitech/pos/model/PurchaseItem.java
- src/main/java/com/saitech/pos/model/PurchaseInvoice.java
- src/main/java/com/saitech/pos/model/SalesReturn.java
- src/main/java/com/saitech/pos/model/PurchaseReturn.java

## Dependencies
- None (can run in parallel)

## Subtasks
1. [ ] Write SQL migration (test on STAGING first)
2. [ ] Update 7 ORM model classes
3. [ ] Create data validation query
4. [ ] Test idempotency (run migration 2x)
5. [ ] Verify no constraint violations
6. [ ] Documentation

## Deployment Steps
1. BACKUP database (FULL)
2. Run migration on STAGING
3. Test SELECT queries include new columns
4. Verify no data corruption
5. Schedule production deployment
6. Run on PRODUCTION at low-traffic window
7. Run data validation query

## Definition of Done
- Migration script tested on STAGING & PRODUCTION
- Constraints working (no violations in existing data)
- ORM models updated and compile
- Indexed created
- Rollback procedure documented

Assignee: [DBA / Backend Dev]
Labels: database, schema, phase0, migration
Created: 2026-04-25
```

---

## TASK P0-003: Fix CGST/SGST Rounding to Always Balance Invoice

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-003] Fix Tax Rounding - Residual Adjustment Method

Priority: CRITICAL
Sprint: Phase 0 - Week 2

Story Points: 5

Description:
## Problem
Current rounding: CGST = Tax/2, SGST = Tax/2 can cause CGST + SGST ≠ Total Tax
Example: Tax = 1.67 → CGST = 0.84 + SGST = 0.84 = 1.68 (off by 0.01)
Invoice doesn't balance, audit flags as fraud.

## Solution (Residual Adjustment Pattern)
1. Calculate CGST using half rate: CGST = Taxable × (Rate/2 / 100), round to 2 decimals
2. Calculate SGST as residual: SGST = RoundedTotal - CGST (ensures perfect balance)
3. Validate: CGST + SGST == RoundedTotal. If not, log warning.

## Technical Details
Replace lines 930-970 in POSController.recalculateItemTaxes():
- Use rate precision 4 decimals internally
- CGST: Primary calculation (rate-based)
- SGST: Residual (balancing amount)
- Validation before setting on item

## Acceptance Criteria
- [ ] Invoice always balances: CGST + SGST + IGST = Total Tax
- [ ] No residual off-by-penny errors
- [ ] Rounding warnings logged for unusual cases
- [ ] Unit tests cover 10+ edge cases
- [ ] Invoice PDF shows balanced components
- [ ] Audit log can verify balance formula

## Test Cases (10+ scenarios)
| Taxable | Rate | Expected CGST | Expected SGST | Expected Total |
|---------|------|---------------|---------------|----------------|
| 100.00 | 5% | 2.50 | 2.50 | 5.00 |
| 33.33 | 5% | 0.83 | 0.84 | 1.67 |
| 1.00 | 5% | 0.02 | 0.03 | 0.05 |

## Files to Modify
- src/main/java/com/saitech/pos/controller/POSController.java (lines 930-970)
- src/test/java/com/saitech/pos/gst/RoundingTest.java (NEW - 15+ assertions)

## Dependencies
- Must come after P0-001 (IGST calculation depends on balanced tax)

## Subtasks
1. [ ] Implement residual adjustment algorithm
2. [ ] Add rounding validation
3. [ ] Create unit tests (20 scenarios)
4. [ ] Performance test (1000 invoices)
5. [ ] Code review
6. [ ] QA validation

## Definition of Done
- All test cases passing
- Invoice balance verified: (Item + CGST + SGST + IGST) == Net
- No rounding errors in 1000+ test invoices
- Code review approved

Assignee: [Backend Dev - Math/Precision specialist]
Labels: gst, tax, rounding, critical-path
```

---

## TASK P0-004: Add IGST to DAO Insert Statements

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-004] Update DAO Insert Statements to Persist IGST Values

Priority: CRITICAL
Sprint: Phase 0 - Week 2

Story Points: 2

Description:
## Problem
DAO insert statements hardcoded for CGST/SGST only.
IGST values calculated in P0-001 but not persisted to DB.
Data loss on invoice save.

## Solution
Update all insert statements to include:
1. igst_amount parameter
2. is_interstate flag

Affected DAOs:
- SaleDAO.saveSale() - sales_item & sales_invoice INSERT
- PurchaseDAO.savePurchase() - purchase_item & purchase_invoice INSERT
- SaleDAO.saveReturn() - sales_return & sales_return_item INSERT
- PurchaseDAO.saveReturn() - purchase_return & purchase_return_item INSERT

## Technical Details
1. Modify INSERT SQL statements to include igst_amount
2. Update parameter binding (setBigDecimal, setBoolean)
3. Handle NULL values with default 0 / false
4. No changes to SELECT logic (IgstAmount fetched automatically)

## Files to Modify
- src/main/java/com/saitech/pos/dao/SaleDAO.java (lines 141-145, 172-182)
- src/main/java/com/saitech/pos/dao/PurchaseDAO.java
- src/main/java/com/saitech/pos/dao/dao/SaleReturnDAO.java
- src/main/java/com/saitech/pos/dao/PurchaseReturnDAO.java

## Acceptance Criteria
- [ ] IGST values persist to DB on save
- [ ] is_interstate flag correctly set
- [ ] No SQL errors on insert
- [ ] SELECT same invoice returns IGST value matching input
- [ ] NULL handling: igst_amount defaults to 0

## Test Cases
- [ ] Insert intra-state item: igst = 0, is_interstate = false
- [ ] Insert inter-state item: igst = 5.00, is_interstate = true
- [ ] Insert with NULL igst: Should default to 0

## Dependencies
- Must come after P0-002 (DB columns exist)
- Must come after P0-001 (IGST values calculated)

## Subtasks
1. [ ] Update SaleDAO insert statements
2. [ ] Update PurchaseDAO insert statements
3. [ ] Update Return DAOs
4. [ ] Unit test each DAO
5. [ ] Integration test (end-to-end save)

## Definition of Done
- All DAO methods updated
- No SQL compilation errors
- Data persists correctly
- Integration test passing

Assignee: [Backend Dev 2]
Labels: database, dao, phase0, data-persistence
```

---

## TASK P0-005: Implement Pre-Filing Validation Screen

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-005] Create Pre-Filing Validation Engine & Report Screen

Priority: CRITICAL
Sprint: Phase 0 - Week 2

Story Points: 5

Description:
## Problem
System allows invoice export without checking data completeness.
Invoices missing HSN, state codes, or with tax_rate=0 lead to GSTR rejection.
No pre-filing warning to user.

## Solution
Create validation engine + UI screen that flags:
1. Items without HSN
2. B2B invoices without customer state code
3. Invoices with tax_rate = 0 or NULL
4. Missing place_of_supply determination
5. Count of affected documents

Block filing if ANY issues found.

## Technical Details
1. New file: GstPreFilingValidator.java
2. New DAO methods: find*() queries for each validation
3. New FXML: gst_pre_filing_validation.fxml
4. New Controller: GstPreFilingController.java
5. Dashboard integration: Show validation status

## Acceptance Criteria
- [ ] Detects items without HSN (and shows count)
- [ ] Detects B2B invoices without state code
- [ ] Detects zero or null tax rates
- [ ] Detects missing place_of_supply
- [ ] Blocks GSTR export if ANY issues found
- [ ] Drill-down to individual records
- [ ] "Fix" links to respective masters
- [ ] Validation runs <5 seconds for 1M invoices

## Files to Create
- src/main/java/com/saitech/pos/util/GstPreFilingValidator.java (NEW)
- src/main/java/com/saitech/pos/dao/GstValidationDAO.java (NEW)
- src/main/java/com/saitech/pos/controller/GstPreFilingController.java (NEW)
- src/main/resources/fxml/gst_pre_filing_validation.fxml (NEW)

## Files to Modify
- src/main/java/com/saitech/pos/controller/ReportsController.java (add menu entry)

## Dependencies
- Should work with P0-009 (ITC eligibility validation)

## UI Mockup
```
┌──────────────────────────────────────────────────┐
│ GSTR Filing Readiness Check - May 2026           │
├──────────────────────────────────────────────────┤
│ ❌ Items Without HSN: 5 [View / Fix All]         │
│ ❌ B2B Missing State: 2 [View / Fix All]         │
│ ✅ No Zero-Tax Invoices                         │
│ ✅ All POS Determined                           │
│                                                  │
│ 🔴 NOT READY FOR FILING                          │
│                                                  │
│ [View Details] [Block Fixes] [Retry Check]      │
└──────────────────────────────────────────────────┘
```

## Test Cases
- [ ] Empty database: 0 issues found
- [ ] 10 items, 2 without HSN: Shows "Items Without HSN: 2"
- [ ] 5 B2B invoices, 1 without state: Shows warning
- [ ] Drill-down shows individual records
- [ ] Can't export if any issue
- [ ] Validation cached & refreshable

## Definition of Done
- Validation engine complete & tested
- UI displays results correctly
- User cannot export if issues found
- Performance target met

Assignee: [Frontend Dev + Backend Dev]
Labels: ui, validation, phase0, gst-gate
```

---

## TASK P0-006: Add E-Invoice Field Reserved Space (Phase 0 Stub)

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-006] Reserve E-Invoice Fields in Schema (Phase 0 Placeholder)

Priority: CRITICAL
Sprint: Phase 0 - Week 1

Story Points: 2

Description:
## Problem
E-invoicing mandate effective; system not integrated.
Full implementation (Phase 2) = 25 days.
Need placeholder NOW to unblock phase 0 invoicing.

## Solution (Phase 0 Stub Only)
Reserve DB columns for IRN and QR:
- einvoice_irn (VARCHAR 100)
- einvoice_qr_data (TEXT)
- einvoice_status (VARCHAR 30, default='PENDING')
- einvoice_generated_at (TIMESTAMP)

These fields will remain NULL/PENDING until Phase 2 implementation.

## Technical Details
1. Add columns to sales_invoice table (schema migration)
2. Add fields to SaleInvoice ORM model
3. UI: Display "E-Invoice Status: PENDING (Phase 2)" label
4. No API integration or QR generation yet

## Scope (WHAT NOT TO DO)
- ❌ NO IRN generation
- ❌ NO QR code encoding
- ❌ NO e-invoice portal API
- ❌ NO digital signature
- → These are Phase 2

## Acceptance Criteria
- [ ] Columns created but remain NULL
- [ ] No errors when saving invoice without eInvoice values
- [ ] ORM models updated
- [ ] UI shows pending status
- [ ] Can migrate to Phase 2 without data loss
- [ ] Backward compatible (old invoices unaffected)

## Files to Modify
- src/main/resources/schema_migration_p0_006.sql (3 ALTER TABLE)
- src/main/java/com/saitech/pos/model/SaleInvoice.java (4 new fields)
- src/main/java/com/saitech/pos/enum/EInvoiceStatus.java (NEW - enum)
- src/main/resources/fxml/invoice_view.fxml (add "E-Invoice: Pending" label)

## Dependencies
- None (can run in parallel)

## Future Phase 2 Tasks
- P2-001: E-Invoicing Integration (NIC API)
- P2-002: QR Code Generation
- P2-003: Digital Signature (DSC)

## Definition of Done
- Columns created & reserved
- No blocking for Phase 0
- Transition path to Phase 2 clear
- Documentation updated

Assignee: [Backend Dev]
Labels: e-invoice, schema, phase0, placeholder
Timeline: Weeks 1-2 (parallel with P0-002)
```

---

## TASK P0-007: Add Audit Trail for Tax-Related Changes

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-007] Implement GST-Specific Audit Trail System

Priority: CRITICAL
Sprint: Phase 0 - Week 3

Story Points: 8

Description:
## Problem
Tax rate changes not logged. Auditors query: 
"Why is this invoice taxed at 5% when current rate is 12%?"
Cannot prove invoice rate was correct at creation time.

## Solution
Create GST-specific audit trail that logs:
1. Tax rate changes (old/new values)
2. HSN changes on items
3. Item tax assignment changes
4. Invoice tax corrections
5. Count of affected invoices

All immutable (append-only, cannot delete).

## Technical Details
1. Create gst_audit_trail table
2. GstAuditService with logging methods
3. Interceptors in TaxDAO, ItemDAO to trigger logging
4. Dashboard to review changes
5. Manager approval workflow (optional)

## New Tables
```sql
CREATE TABLE gst_audit_trail (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    tax_period VARCHAR(10),
    change_type VARCHAR(50), -- RATE_CHANGE, HSN_CHANGE, ITEM_TAX_CHANGED
    affected_entity_id INTEGER,
    old_value JSONB,
    new_value JSONB,
    quantity_affected INTEGER,
    changed_by INTEGER REFERENCES app_user(id),
    changed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    reviewed_by INTEGER REFERENCES app_user(id),
    reviewed_at TIMESTAMP,
    UNIQUE (tax_period, change_type, affected_entity_id, changed_at)
);
```

## Acceptance Criteria
- [ ] All tax changes logged with timestamp & user
- [ ] Cannot delete/edit log entries (immutable)
- [ ] Affects count calculated (e.g., "5 invoices from last 90 days")
- [ ] Dashboard shows unreviewed changes
- [ ] Searchable by date/type/impact
- [ ] Performance: Audit logging <5ms overhead

## Files to Create
- src/main/java/com/saitech/pos/util/GstAuditService.java (NEW, 100 LOC)
- src/main/java/com/saitech/pos/model/GstAuditTrail.java (NEW, ORM)
- src/main/java/com/saitech/pos/dao/GstAuditDAO.java (NEW, CRUD)
- src/main/java/com/saitech/pos/controller/GstAuditController.java (NEW, UI)
- src/main/resources/fxml/gst_audit_trail.fxml (NEW, Dashboard)

## Files to Modify
- src/main/java/com/saitech/pos/dao/TaxDAO.java (add gstAuditService.log on UPDATE)
- src/main/java/com/saitech/pos/dao/ItemDAO.java (intercept tax_id changes)
- src/main/resources/schema_migration_p0_007.sql (NEW)

## Subtasks
1. [ ] Create gst_audit_trail table (migration)
2. [ ] Implement GstAuditService
3. [ ] Add interceptors in DAOs
4. [ ] Create audit dashboard UI
5. [ ] Unit tests (logging logic)
6. [ ] Integration tests (triggering)
7. [ ] Code review

## Test Cases
- [ ] Tax rate change logged with old/new values
- [ ] Affected invoice count calculated
- [ ] Audit trail searchable
- [ ] Cannot delete audit entries (DB constraint)
- [ ] Handles concurrent changes (no race conditions)

## Dashboard Mockup
```
┌───────────────────────────────────────────────┐
│ GST Audit Trail - Unreviewed Changes          │
├───────────────────────────────────────────────┤
│ 🔴 RATE_CHANGE  | Item #5 | 5% → 12% | 
│    Affects: 15 invoices (Mar '26)
│    Changed by: User1 on Apr 20, 2026
│    [Review Changes] [Impact Analysis]
│
│ 🟡 HSN_CHANGE   | Medicine | 30011 → 30019
│    Changed by: User2 on Apr 21, 2026
│
│ ✅ REVIEWED     | Item #10 | (archived)
└───────────────────────────────────────────────┘
```

## Definition of Done
- Audit trail complete & searchable
- All changes logged with user/timestamp
- Immutable (cannot modify/delete)
- Dashboard operational
- No performance degradation

Assignee: [Backend Dev - Audit specialist]
Labels: audit, compliance, phase0, logging
```

---

## TASK P0-008: Invoice Schema - Add Missing Compliance Fields

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-008] Add GST-Mandated Fields to Invoice Schema

Priority: CRITICAL
Sprint: Phase 0 - Week 1

Story Points: 2

Description:
## Problem
GST Invoice Rule 46 mandates:
- Recipient email & mobile (for B2B & B2C record-keeping)
- Supply date/time (may differ from invoice date for e-commerce)
Currently missing from schema.

## Solution
Add columns to sales_invoice & purchase_invoice:
1. recipient_email VARCHAR(100)
2. recipient_mobile VARCHAR(20)
3. supply_date_time TIMESTAMP

## Technical Details
1. ALTER TABLE sales_invoice / purchase_invoice
2. Update ORM models (Lombok @Data)
3. UI: Auto-populate from customer master if available
4. GSTR exports include when populated
5. Optional fields (not blocking invoice creation)

## Acceptance Criteria
- [ ] Columns added to schema
- [ ] ORM models updated and compile
- [ ] UI captures fields (pre-fill from master if available)
- [ ] GSTR export includes these fields when populated
- [ ] Backward compatible (NULL for old invoices)

## Files to Modify
- src/main/resources/schema_migration_p0_008.sql (NEW - 4 ALTER TABLE)
- src/main/java/com/saitech/pos/model/SaleInvoice.java (3 new fields)
- src/main/java/com/saitech/pos/model/PurchaseInvoice.java (2 new fields)
- src/main/java/com/saitech/pos/controller/POSController.java (pre-fill email/mobile in sale flow)

## Test Cases
- [ ] Email stored correctly
- [ ] Mobile stored correctly
- [ ] supply_date_time defaults to invoice_date
- [ ] GSTR export includes when populated
- [ ] NULL handling (doesn't break export)

## Definition of Done
- Columns added to schema
- ORM updated ready
- UI can capture & store values
- GSTR includes when populated

Assignee: [Backend Dev]
Labels: schema, invoicing, compliance, phase0
Timeline: Week 1 (parallel with P0-002 & P0-006)
```

---

## TASK P0-009: Implement ITC Eligibility Framework (MVP)

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-009] Implement ITC Eligibility Determination (MVP - 5 Scenarios)

Priority: CRITICAL
Sprint: Phase 0 - Week 3

Story Points: 12

Description:
## Problem
Purchase invoices stored but ITC eligibility not tracked.
Auditors can challenge entire ITC claim if one ineligible item is found mixed.
No system to prevent or flag ineligible purchases.

## MVP Scope (Phase 0)
Support 5 most common scenarios:
1. ✅ Regular eligible purchases
2. ✅ Reverse charge (RCM) - ITC available to recipient
3. ❌ Exempt purchases - NO ITC
4. ❌ Overdue invoices >180 days - NO ITC
5. ⚠️ Partially exempt (some items 0% tax) - PARTIAL ITC

Future (Phase 1):
- Ineligible services (entertainment, motor vehicles, etc.)
- Personal use goods
- User-configured ineligible categories

## Technical Details

### Schema Updates:
```sql
ALTER TABLE purchase_invoice ADD COLUMN itc_eligibility VARCHAR(30) DEFAULT 'ELIGIBLE';
ALTER TABLE purchase_invoice ADD COLUMN invoice_overdue_date TIMESTAMP;
ALTER TABLE purchase_item ADD COLUMN itc_blocked_reason VARCHAR(100);
```

### Business Logic:
```
1. Check reverse_charge flag → ELIGIBLE_WITH_WARNING
2. Check invoice_date > 180 days → BLOCKED
3. Check all items tax_rate = 0 → BLOCKED (fully exempt)
4. Check any items tax_rate = 0 & others > 0 → PARTIALLY_BLOCKED
5. Otherwise → ELIGIBLE
```

## Acceptance Criteria
- [ ] ITC eligibility calculated on invoice save
- [ ] Status stored in DB (ELIGIBLE / ELIGIBLE_WITH_WARNING / PARTIALLY_BLOCKED / BLOCKED)
- [ ] UI shows colored status (🟢 / 🟡 / 🔴)
- [ ] Blocked invoices flagged in GSTR exports
- [ ] Cannot claim ITC for blocked invoices in reports
- [ ] Reasons shown on hover (e.g., "Overdue by 5 days")

## Files to Create
-src/main/java/com/saitech/pos/service/ItcEligibilityService.java (NEW, 100 LOC)
- src/main/java/com/saitech/pos/model/ItcEligibility.java (NEW, DTO)
- src/main/java/com/saitech/pos/dao/PurchaseItcDAO.java (NEW, queries)
- src/test/java/com/saitech/pos/tax/ItcEligibilityTest.java (NEW, unit tests)

## Files to Modify
- src/main/java/com/saitech/pos/dao/PurchaseDAO.java (call service on save)
- src/main/java/com/saitech/pos/controller/PurchaseHistoryController.java (add ITC column)
- src/main/java/com/saitech/pos/controller/ReportsController.java (GSTR export filter)

## Test Cases

| Scenario | Tax % | Days Old | Expected Status | ITC Available |
|----------|-------|----------|-----------------|---------------|
| Regular | 5% | 30 | ELIGIBLE | ✅ Yes |
| RCM | 5% | 30 | ELIGIBLE_WARNING | ✅ Yes (verify) |
| Fully Exempt | 0% | 30 | BLOCKED | ❌ No |
| Partially Exempt | Mix | 30 | PARTIALLY_BLOCKED | ⚠️ Partial |
| >180 days old | 5% | 181 | BLOCKED | ❌ No |

## UI Changes
- Add "ITC Status" column to purchase history table
- Color code: 🟢 / 🟡 / 🔴
- Hover shows reason/days remaining

## Definition of Done
- Eligibility engine complete
- All 5 MVP scenarios working
- UI displays correctly
- GSTR export respects eligibility
- Unit tests ≥95% coverage

Assignee: [Backend Dev - Tax specialist]
Labels: gst, itc, purchases, phase0, compliance
```

---

## TASK P0-010: Implement Composition Scheme Recognition

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-010] Add Composition Scheme Tax Calculation Support

Priority: CRITICAL
Sprint: Phase 0 - Week 3

Story Points: 6

Description:
## Problem
Field gst_registration_type has COMPOSITION value but tax calculation ignores it.
Composition vendors taxed wrong (paying full GST instead of fixed composition rate).

## Composition Scheme Overview
- Small vendors: turnover < ₹40 lac/year
- Fixed flat rate: 1%, 2%, or 5% (no ITC, no itemization)
- Different GSTR filing: GSTR-4 (not GSTR-1/2B/3B)

## Solution
1. Add composition_rate to vendor master (e.g., 2.0 for 2%)
2. Detect if customer is COMPOSITION in tax calculation
3. Apply flat rate (no CGST/SGST breakdown)
4. Show as single "Composition GST" line on invoice

## Technical Details

### Schema:
```sql
ALTER TABLE vendor ADD COLUMN composition_rate DECIMAL(5,2);
ALTER TABLE sales_item ADD COLUMN supply_category VARCHAR(30);
-- Values: REGULAR, COMPOSITION, EXPORT, SEZ, etc.
```

### Tax Calculation:
```java
if (customer.getGstRegistrationType().equals("COMPOSITION")) {
    compositionTax = netAmount × compositionRate / 100
    grossTax = compositionTax  // No CGST/SGST split
} else {
    // Normal P0-001 logic (IGST/CGST/SGST)
}
```

## Acceptance Criteria
- [ ] Composition vendor recognized
- [ ] Flat tax rate applied (no CGST/SGST split)
- [ ] Invoice shows single "Composition GST" line
- [ ] GSTR filing distinguishes composition sales
- [ ] ITC marked as NOT AVAILABLE
- [ ] UI prevents ITC claim for composition invoices

## Files to Modify
- src/main/java/com/saitech/pos/service/TaxCalculationService.java (NEW, route logic)
- src/main/java/com/saitech/pos/model/Vendor.java (add composition_rate)
- src/main/java/com/saitech/pos/controller/POSController.java (detect composition)
- src/main/java/com/saitech/pos/util/print/GstInvoiceDocumentFactory.java (render single tax line)

## Test Cases
- [ ] Regular vendor (5% tax): Shows CGST 2.5 + SGST 2.5
- [ ] Composition vendor (2% rate): Shows "Composition GST 2%"
- [ ] Invoice balance correct for both types
- [ ] GSTR flags composition sales separately

## Definition of Done
- Composition vendors recognized
- Flat rate applied correctly
- Invoice renders correctly
- GSTR export handles composition
- ITC not claimable for composition

Assignee: [Backend Dev]
Labels: gst, composition, special-schemes, phase0
```

---

## TASK P0-011: UI Binary Gate - "GSTR Filing Ready" Toggle

```
Project: ArogyaPOS
Issue Type: Task
Epic: GST Compliance Phase 0

Title:
[P0-011] Create GSTR Filing Readiness Dashboard Gate

Priority: CRITICAL
Sprint: Phase 0 - Week 4

Story Points: 2

Description:
## Problem
System allows export/filing without completeness checks.
Need gate: "ReadyForFiling" checkpoint that user must verify before export.

## Solution
Dashboard showing per-period filing readiness:

🟢 READY (all checks pass)
- All invoices have HSN
- All B2B have customer state
- No zero-tax invoices
- No unreviewed audit events
- All purchases eligible for ITC

🔴 NOT READY (any check fails)
- Shows what's blocking
- Links to fix individual issues

## Technical Details
1. Create GstFilingReadinessDAO with readiness queries
2. Dashboard endpoint: GET /gst/filing-ready?period=2026-05
3. Result: { isReady: boolean, issues: [...] }
4. Block export if isReady = false

## Acceptance Criteria
- [ ] Gate shows 🟢 only when ALL validations pass
- [ ] Gate shows 🔴 with specific blockers
- [ ] Cannot export if gate 🔴
- [ ] Drill-down shows affected documents
- [ ] Updates dynamically when issues fixed

## Files to Create
- src/main/java/com/saitech/pos/dao/GstFilingReadinessDAO.java (NEW)
- src/main/java/com/saitech/pos/model/FilingReadiness.java (NEW, DTO)

## Files to Modify
- src/main/java/com/saitech/pos/controller/GstComplianceDashboardController.java (add gate)
- src/main/java/com/saitech/pos/util/print/GstExporter.java (check gate before export)

## Dashboard Mockup
```
┌────────────────────────────────────────────────┐
│ GSTR Filing Readiness: MAY 2026                │
├────────────────────────────────────────────────┤
│ ✅ All invoices have HSN (500/500)             │
│ ✅ All B2B have state code (50/50)             │
│ ✅ No zero-tax invoices                        │
│ ✅ No unreviewed audit changes                 │
│ ✅ All purchases eligible for ITC              │
│                                                │
│ 🟢 READY FOR FILING                            │
│                                                │
│ [Export GSTR-1]  [Dry-Run Check]  [Details]  │
└────────────────────────────────────────────────┘
```

## Test Cases
- [ ] All checks pass → 🟢
- [ ] 1 check fails → 🔴 with specific blocker
- [ ] Multiple blockers shown, sorted by severity
- [ ] Cannot export when 🔴

## Definition of Done
- Gate fully functional
- Blocks export when not ready
- Shows specific blockers
- User can drill-down to issues

Assignee: [Frontend Dev + Backend Dev]
Labels: ui, gate, compliance, phase0, aggregation
Sprint: Phase 0 - Week 4 (LAST task after P0-005, P0-007, P0-009)
```

---

## SUMMARY

**Total Phase 0 Tasks: 11**  
**Total Story Points: 63**  
**Total Effort: 40 person-days**  
**Timeline: 4 weeks (Weeks 1-4)**

**Critical Dependencies:**
1. P0-002 (Schema) → P0-001 (IGST Calc) → P0-003 (Rounding) → P0-004 (DAO)
2. P0-007 (Audit trail - parallel)
3. P0-009 (ITC logic) → P0-005 (Validation)
4. P0-011 (Gate - last, aggregates all)

**Ready to Proceed:** YES ✅


