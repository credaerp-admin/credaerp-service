# ArogyaPOS - GST COMPLIANCE IMPLEMENTATION ROADMAP
**Engineering Implementation Plan**  
**Prepared by:** Senior Software Engineer & System Architect  
**Date:** April 25, 2026  
**Based on:** CA Compliance Audit Report  
**Status:** READY FOR SPRINT PLANNING

---

## EXECUTIVE SUMMARY

| Metric | Value |
|--------|-------|
| **Total Issues** | 25 |
| **CRITICAL Issues** | 9 |
| **MODERATE Issues** | 14 |
| **MINOR Issues** | 2 |
| **Estimated Effort (Phase 0)** | 40 person-days |
| **Estimated Effort (Phase 0+1)** | 100 person-days |
| **Estimated Effort (Full)** | 180 person-days |
| **Block Deployment** | YES - Must fix Phase 0 CRITICAL issues |
| **Launch Impact** | CRITICAL - Blocks invoicing until resolved |

---

## ISSUE-TO-TASK MAPPING

### PRIORITY 0 - BLOCKING CRITICAL ISSUES (Must Fix BEFORE Any Invoice)

#### GROUP A: Tax Calculation Gaps

| Issue ID | CA Finding | Root Cause | Impact | Priority | Module | Est. Effort |
|----------|-----------|-----------|--------|----------|--------|-------------|
| 1.1 | No IGST Support | Tax calculation always 50-50 CGST/SGST | Wrong tax on inter-state sales, audit failure | **P0-CRITICAL** | POSController, TaxCalculation | 15 days |
| 1.2 | IGST Not in Schema | DB missing igst_amount columns | Cannot persist IGST data | **P0-CRITICAL** | Database Schema | 3 days |
| 6.1 | No ITC Eligibility | No logic to determine eligible purchases | Cannot claim legitimate ITC, audit disallow | **P0-CRITICAL** | PurchaseDAO, Validation | 12 days |

#### GROUP B: E-Invoice & Invoice Compliance

| Issue ID | CA Finding | Root Cause | Impact | Priority | Module | Est. Effort |
|----------|-----------|-----------|--------|----------|--------|-------------|
| 2.1 | No E-Invoicing/QR | No IRN generation, DSC, API | Non-compliant with mandate, penalties | **P0-CRITICAL** | Invoicing, API Integration | 25 days |
| 2.2 | No QR on Invoices | QR encoding not implemented | Invoices fail GST audit, ITC denied | **P0-CRITICAL** | Printing, ReportPDF | 8 days |
| 3.2 | Missing Invoice Fields | Schema doesn't store all required fields | Audit challenge, incomplete GSTR records | **P0-CRITICAL** | SalesInvoice Schema | 2 days |

#### GROUP C: Data Validation & Audit Trail

| Issue ID | CA Finding | Root Cause | Impact | Priority | Module | Est. Effort |
|----------|-----------|-----------|--------|----------|--------|-------------|
| 8.1 | No GST Audit Trail | Tax changes not logged | Cannot defend modifications in audit | **P0-CRITICAL** | AuditLog, GST Tables | 8 days |
| 8.2 | No Field Validation | No pre-filing checks | Incomplete data filed, authority queries | **P0-CRITICAL** | Validation, UI | 5 days |
| 9.1 | No Composition Scheme | Not recognized in code | Wrong tax for composition vendors | **P0-CRITICAL** | TaxEngine | 6 days |

---

### PRIORITY 1 - HIGH COMPLIANCE ISSUES (First 4-6 weeks)

| Issue ID | CA Finding | Priority | Module | Est. Effort |
|----------|-----------|----------|--------|-------------|
| 1.3 | CGST/SGST Rounding Edge Cases | **P1-HIGH** | TaxCalculation | 5 days |
| 5.1 | Credit Note GST Impact | **P1-HIGH** | Returns, TaxEngine | 8 days |
| 6.2 | Purchase IGST Missing | **P1-HIGH** | PurchaseDAO | 6 days |
| 7.1 | GSTR-1 Incomplete Sections | **P1-HIGH** | Reporting, TaxReportDAO | 10 days |
| 7.3 | GSTR-3B Tie-Out Missing | **P1-HIGH** | Reporting | 12 days |
| 9.2 | No SEZ/Export Handling | **P1-HIGH** | TaxEngine | 10 days |
| 10.2 | Tax Rate Not Date-Effective | **P1-HIGH** | Schema, TaxDAO | 6 days |
| 11.1 | No E-Way Bill Integration | **P1-HIGH** | API, Schema | 15 days |

---

### PRIORITY 2 - MODERATE IMPROVEMENTS (Phase 1+)

| Issue ID | CA Finding | Priority | Module | Est. Effort |
|----------|-----------|----------|--------|-------------|
| 3.1 | Discount Calculation | **P2-MEDIUM** | TaxCalculation | Validation only (1 day) |
| 3.3 | B2CL Threshold Configurable | **P2-MEDIUM** | Settings, Schema | 3 days |
| 3.4 | BoS vs Tax Invoice Distinction | **P2-MEDIUM** | Schema, Reporting | 4 days |
| 4.1 | Round-Off Calculation Logic | **P2-MEDIUM** | TaxCalculation | 3 days |
| 5.2 | Return Type Tracking | **P2-MEDIUM** | Schema, Returns | 2 days |
| 7.2 | HSN Summary Details | **P2-MEDIUM** | Reporting | 4 days |
| 10.1 | HSN Master Validation | **P2-MEDIUM** | Master Data | 5 days |

---

## DETAILED ENGINEERING TASKS

### PHASE 0 - BLOCKING CRITICAL FIXES

---

### **TASK P0-001: Implement Interstate GST (IGST) Detection & Calculation**

**Epic:** Tax Calculation Overhaul  
**Severity:** CRITICAL (Blocks invoicing)  
**Effort:** 15 person-days  
**Sprint:** Week 1-2  
**Dependencies:** Database schema update (P0-002)

#### Problem Statement
- **Technical:** Tax calculation in `POSController.recalculateItemTaxes()` always divides tax 50-50 as CGST/SGST
- **Functional:** Inter-state sales incorrectly show CGST+SGST instead of IGST
- **Compliance:** GST Act, Section 5 requires IGST for inter-state; violates GSTR-1 filing
- **Impact:** Audit will disallow entire return; penalties up to ₹1,00,000

#### Root Cause
1. `place_of_supply_state_code` field exists but tax logic ignores it
2. No comparison of company state vs POS state during calculation
3. No IGST field in database (will be added in P0-002)

#### Solution Design

**Step 1: State Code Detection Logic**
```
isInterstate(companyState, posState):
    IF companyState == NULL OR posState == NULL:
        DEFAULT to intra-state (conservative)
    RETURN companyState.trim() != posState.trim()
```

**Step 2: Tax Distribution**
```
IF isInterstate:
    cgst = 0
    sgst = 0
    igst = totalTax
ELSE:
    cgst = totalTax / 2 (with rounding per P0-003)
    sgst = totalTax / 2 (with rounding per P0-003)
    igst = 0
```

**Step 3: Validation**
```
Invoice balance check:
    (itemPrice + cgst + sgst + igst) == netAmount
    ✓ Must pass before invoice save
```

#### Code Changes Required

**File: `POSController.java`**
- Add method: `isInterstate(String companyStateCode, String posStateCode)`
- Modify: `recalculateItemTaxes(SaleItem item)` - add state detection
- Update: `updateTotals()` - recalculate with IGST

**File: `SaleDAO.java`**
- Add state code retrieval in `saveSale()` method
- Validate POS state before tax calculation
- Store POS state on sales_invoice record (already exists at line 338)

**File: `POSController.java` (tax display)**
- Update: Balance check validation to include IGST
- Modify: `billTable` columns to show IGST if interstate

**File: `GstInvoiceDocumentFactory.java`**
- Replace hard-coded rate splitting (line 44-45)
- Add conditional: if igst > 0, display IGST; else display CGST/SGST

#### Database Changes
NONE - Schema already supports (handled in P0-002)

#### API Changes
NONE

#### Test Cases

| Scenario | Input | Expected | Validation |
|----------|-------|----------|------------|
| Intra-state sale | Qty=1, Rate=100, Tax%=5%, Company: WB, POS: WB | CGST=2.50, SGST=2.50, IGST=0 | ✓ Balance = 105 |
| Inter-state sale | Qty=1, Rate=100, Tax%=5%, Company: WB, POS: MH | CGST=0, SGST=0, IGST=5 | ✓ Balance = 105 |
| Mixed invoice (edge) | Item1: intra@5%, Item2: inter@5% | Item1 has CGST/SGST, Item2 has IGST | ✓ Each balanced independently |
| Null state code | Company: NULL, POS: NULL | Assume intra-state (CGST/SGST) | ✓ Conservative default |
| Same state (different case) | Company: "WB", POS: "wb" | Treated as intra-state | ✓ Case-insensitive comparison |

#### Acceptance Criteria
- [ ] Inter-state sale generates invoice with IGST only (CGST/SGST = 0)
- [ ] Intra-state sale generates invoice with CGST+SGST only (IGST = 0)
- [ ] Invoice total always balances (itemPrice + taxes = netAmount)
- [ ] Unit test coverage: 100% of state comparison logic
- [ ] QA validated with both real & edge cases
- [ ] Invoice PDF displays correct IGST row

#### Risks & Mitigation
| Risk | Mitigation |
|------|-----------|
| POS state NULL on old invoices | Default to company state; log warning |
| Existing invoices show wrong IGST | Migration handled in P0-008 |
| Calculation creates new rounding issues | See P0-003 (rounding fix) |

---

### **TASK P0-002: Add IGST Storage to Database Schema**

**Epic:** Database Hardening  
**Severity:** CRITICAL (Blocker for P0-001)  
**Effort:** 3 person-days  
**Sprint:** Week 1 (Parallel with P0-001)  
**Dependencies:** NONE  

#### Problem Statement
- `sales_item`, `sales_invoice`, `purchase_item`, `purchase_invoice` tables lack `igst_amount` column
- Without IGST storage, interstate tax data is lost
- Cannot reconcile or export GSTR-1 for interstate sales

#### Solution

**SQL Migration Script (File: `schema_migration_p0_002.sql`)**

```sql
-- ===== SALES ITEM =====
ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;
ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS is_interstate BOOLEAN DEFAULT FALSE;

-- ===== SALES INVOICE =====
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

-- ===== PURCHASE ITEM =====
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS is_interstate BOOLEAN DEFAULT FALSE;

-- ===== PURCHASE INVOICE =====
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

-- ===== SALES RETURN ITEM =====
ALTER TABLE sales_return_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;

-- ===== SALES RETURN =====
ALTER TABLE sales_return ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

-- ===== PURCHASE RETURN ITEM =====
ALTER TABLE purchase_return_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;

-- ===== PURCHASE RETURN =====
ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

-- Create indexes for performance
CREATE INDEX IF NOT EXISTS idx_sales_item_interstate ON sales_item(is_interstate);
CREATE INDEX IF NOT EXISTS idx_purchase_item_interstate ON purchase_item(is_interstate);

-- Add constraint: CGST+SGST+IGST must equal tax_amount
ALTER TABLE sales_item ADD CONSTRAINT check_tax_components 
    CHECK (ABS(cgst_amount + sgst_amount + igst_amount - tax_amount) < 0.01);

ALTER TABLE purchase_item ADD CONSTRAINT check_purchase_tax_components 
    CHECK (ABS(cgst_amount + sgst_amount + igst_amount - tax_amount) < 0.01);
```

#### ORM/JPA Updates

**File: `SaleItem.java`**
```java
@Column(name = "igst_amount", precision = 10, scale = 2, nullable = false)
private BigDecimal igstAmount = BigDecimal.ZERO;

@Column(name = "is_interstate", nullable = false)
private Boolean isInterstate = false;
```

**File: `SaleInvoice.java`**
```java
@Column(name = "igst_amount", precision = 12, scale = 2, nullable = false)
private BigDecimal igstAmount = BigDecimal.ZERO;
```

**Similarly for:** `PurchaseItem.java`, `PurchaseInvoice.java`, `SalesReturn.java`, `PurchaseReturn.java`

#### Migration Data Handler

**File: `GstMigrationService.java` (NEW)**
```java
public class GstMigrationService {
    /**
     * Post-migration: Calculate IGST for existing invoices
     * LOGIC: If invoice has both CGST and SGST, it's intra-state.
     *        Set IGST = 0 for all existing records (conservative)
     */
    public void backfillIgstData() {
        // Set all existing invoices to intra-state (IGST = 0)
        // Mark for review flag on dashboard
    }
}
```

#### Test Cases
- [ ] New sales_item row can insert igst_amount
- [ ] Constraint enforces tax component sum
- [ ] Index created successfully
- [ ] SELECT queries include IGST field
- [ ] Backward compatibility: Old rows with igst=0 work correctly

#### Acceptance Criteria
- [ ] All tables updated with IGST columns
- [ ] Constraints added to prevent invalid tax combinations
- [ ] Data types match scale (2 decimals max)
- [ ] Indexes created for interstate queries
- [ ] Migration script is idempotent (can run multiple times safely)
- [ ] ORM models updated and compile without errors
- [ ] No existing data loss after migration

---

### **TASK P0-003: Fix CGST/SGST Rounding to Always Balance Invoice**

**Epic:** Tax Calculation Accuracy  
**Severity:** CRITICAL (Audit disputes risk)  
**Effort:** 5 person-days  
**Sprint:** Week 2  
**Dependencies:** P0-001  

#### Problem Statement
- Current logic: `CGST = Tax / 2`, `SGST = Tax / 2`
- Issue: Rounding can cause CGST + SGST ≠ Total Tax
- Example: Tax = Rs. 1.67 → CGST = 0.84 + SGST = 0.84 = 1.68 (off by 0.01)
- Impact: Invoice doesn't balance, audit flags as fraud

#### Root Cause
- Division precision loss when splitting odd-paise tax amounts
- Current fallback (line 940-970 POSController.java) is unclear and unpredictable

#### Solution Design

**Algorithm: "Residual Adjustment Pattern"**
```
Given: taxableValue, taxPercent

Step 1: Calculate exact tax (4 decimals internally)
    exactTax = taxableValue × (taxPercent / 100)
    
Step 2: Calculate exact half rate
    halfRate = taxPercent / 2
    
Step 3: Calculate CGST using half rate (round to 2 decimals)
    cgst = taxableValue × (halfRate / 100)
    cgst = ROUND(cgst, 2)
    
Step 4: Calculate SGST as residual (ensures balance)
    sgst = ROUND(exactTax, 2) - cgst
    
Step 5: Validate balance
    ASSERT (cgst + sgst) == ROUND(exactTax, 2)
    IF NOT: log warning, use conservative rounding
```

#### Code Changes

**File: `POSController.java`**
```java
private void recalculateItemTaxes(SaleItem item) {
    // ... existing code ...
    
    BigDecimal exactTax = expectedNetAmount.subtract(itemPrice);
    BigDecimal halfRate = item.getTaxPercent().divide(new BigDecimal(2), 4, RoundingMode.HALF_UP);
    
    // CGST using half rate with full precision
    BigDecimal cgst = taxableValue.multiply(halfRate)
        .divide(new BigDecimal(100), 4, RoundingMode.HALF_UP)
        .setScale(2, RoundingMode.HALF_UP);
    
    // SGST as residual (ensures perfect balance)
    BigDecimal roundedTotal = exactTax.setScale(2, RoundingMode.HALF_UP);
    BigDecimal sgst = roundedTotal.subtract(cgst).setScale(2, RoundingMode.HALF_UP);
    
    // Validation
    BigDecimal balance = cgst.add(sgst);
    if (balance.compareTo(roundedTotal) != 0) {
        logger.warn("Tax rounding discrepancy: expected={}, cgst={}, sgst={}, sum={}",
            roundedTotal, cgst, sgst, balance);
        // Adjust SGST to force balance (CGST is primary rate-based, SGST is residual)
        sgst = roundedTotal.subtract(cgst);
    }
    
    item.setCgstAmount(cgst);
    item.setSgstAmount(sgst);
    item.setTaxAmount(roundedTotal);
}
```

#### Test Cases

| Taxable | Rate | Exact Tax | Expected CGST | Expected SGST | Validation |
|---------|------|-----------|---------------|---------------|------------|
| 100.00 | 5% | 5.00 | 2.50 | 2.50 | ✓ 2.50 + 2.50 = 5.00 |
| 33.33 | 5% | 1.6665→1.67 | 0.83 | 0.84 | ✓ 0.83 + 0.84 = 1.67 |
| 1.00 | 5% | 0.05→0.05 | 0.02 | 0.03 | ✓ 0.02 + 0.03 = 0.05 |
| 9.99 | 12% | 1.1988→1.20 | 0.60 | 0.60 | ✓ 0.60 + 0.60 = 1.20 |
| 0.01 | 5% | 0.0005→0.00 | 0.00 | 0.00 | ✓ No tax |

#### Acceptance Criteria
- [ ] Invoice always balances: CGST + SGST + IGST = Total Tax
- [ ] No residual off-by-penny errors
- [ ] Log warnings for unusual rounding
- [ ] Unit tests cover edge cases (0.01 paise, odd rates, etc.)
- [ ] Invoice PDF shows balanced components
- [ ] Audit report can verify balance formula

---

### **TASK P0-004: Add IGST Columns to Sales/Purchase DAO Insert Statements**

**Epic:** Data Persistence  
**Severity:** CRITICAL  
**Effort:** 2 person-days  
**Sprint:** Week 2  
**Dependencies:** P0-001, P0-002  

#### Problem Statement
- DAO insert statements hardcoded for CGST/SGST only
- IGST values calculated in P0-001 but not persisted
- Data loss on invoice save

#### Code Changes

**File: `SaleDAO.java` - Line 141-145**

Current (OLD):
```java
String sqlItem = "INSERT INTO sales_item (" +
    "sales_id, item_id, batch_id, variant_id, batch_no, hsn_code, expiry_date, " +
    "quantity, loose_quantity, unit_ratio, rate, mrp, item_price, discount_percent, " +
    "discount_amount, taxable_value, tax_percent, gst_supply_category, " +
    "cgst_amount, sgst_amount, tax_amount, net_amount, purchase_rate, free_quantity, tenant_id) ";
```

New (UPDATED):
```java
String sqlItem = "INSERT INTO sales_item (" +
    "sales_id, item_id, batch_id, variant_id, batch_no, hsn_code, expiry_date, " +
    "quantity, loose_quantity, unit_ratio, rate, mrp, item_price, discount_percent, " +
    "discount_amount, taxable_value, tax_percent, gst_supply_category, " +
    "cgst_amount, sgst_amount, igst_amount, is_interstate, tax_amount, net_amount, " +
    "purchase_rate, free_quantity, tenant_id) ";
```

**Parameter binding (OLD line 172-182):**
```java
psItem.setBigDecimal(paramIndex++, item.getCgstAmount());
psItem.setBigDecimal(paramIndex++, item.getSgstAmount());
psItem.setBigDecimal(paramIndex++, item.getTaxAmount());
```

**Parameter binding (NEW):**
```java
psItem.setBigDecimal(paramIndex++, item.getCgstAmount());
psItem.setBigDecimal(paramIndex++, item.getSgstAmount());
psItem.setBigDecimal(paramIndex++, item.getIgstAmount() != null ? item.getIgstAmount() : BigDecimal.ZERO);
psItem.setBoolean(paramIndex++, item.isInterstate());
psItem.setBigDecimal(paramIndex++, item.getTaxAmount());
```

**Similar changes to:**
- `SaleDAO.saveSale()` - sales_invoice INSERT
- `PurchaseDAO.savePurchase()` - purchase_item and purchase_invoice
- `SaleDAO.saveReturn()` - sales_return and sales_return_item
- `PurchaseDAO.saveReturn()` - purchase_return and purchase_return_item

#### Test Cases
- [ ] New IGST value persists to DB
- [ ] is_interstate flag correctly set
- [ ] No data truncation or type errors
- [ ] SELECT same invoice, IGST value matches input

#### Acceptance Criteria
- [ ] All DAO methods updated to include IGST/is_interstate
- [ ] Values correctly bound to PreparedStatement
- [ ] No SQL errors on insert
- [ ] Data retrieval includes IGST

---

### **TASK P0-005: Implement Pre-Filing Validation Screen**

**Epic:** Data Quality Gates  
**Severity:** CRITICAL  
**Effort:** 5 person-days  
**Sprint:** Week 2-3  
**Dependencies:** P0-002  

#### Problem Statement
- System allows invoices with missing HSN, state codes, tax rates = 0
- GSTR-1 filing incomplete or rejected by authority
- No pre-filing warning to user

#### Solution
Create validation engine that flags:
1. Items without HSN
2. Customers without state code
3. Invoices without place_of_supply determined
4. Tax rates = 0 or NULL
5. CGST/SGST/IGST not set

#### New File: `GstPreFilingValidator.java`

```java
public class GstPreFilingValidator {
    
    public PreFilingValidationResult validateForFiling(LocalDate startDate, LocalDate endDate) {
        PreFilingValidationResult result = new PreFilingValidationResult();
        
        // Check 1: Items without HSN
        result.itemsWithoutHsn = itemDAO.findWithoutHsn(startDate, endDate);
        
        // Check 2: B2B invoices without customer state code
        result.b2bInvoicesWithoutStateCode = saleDAO.findB2bInvoicesWithoutStateCode(startDate, endDate);
        
        // Check 3: Invoices with tax_rate = 0
        result.invoicesWithZeroTax = saleDAO.findWithZeroTax(startDate, endDate);
        
        // Check 4: Missing POS determination (interstate but no state code set)
        result.missingPlaceOfSupply = saleDAO.findMissingPlaceOfSupply(startDate, endDate);
        
        result.isReadyForFiling = (
            result.itemsWithoutHsn.isEmpty() &&
            result.b2bInvoicesWithoutStateCode.isEmpty() &&
            result.invoicesWithZeroTax.isEmpty() &&
            result.missingPlaceOfSupply.isEmpty()
        );
        
        return result;
    }
}

public class PreFilingValidationResult {
    public List<Item> itemsWithoutHsn;
    public List<SaleInvoice> b2bInvoicesWithoutStateCode;
    public List<SaleInvoice> invoicesWithZeroTax;
    public List<SaleInvoice> missingPlaceOfSupply;
    public boolean isReadyForFiling;
}
```

#### UI Controller

**File: `GstPreFilingController.java` (NEW)**
- Display validation results in table format
- Show drill-down to individual records
- "Fix" action links to respective masters
- "Block Filing" button if issues exist

#### Test Cases
- [ ] Detects items without HSN
- [ ] Detects B2B without state code
- [ ] Detects zero-tax invoices
- [ ] Detects missing POS
- [ ] Blocks filing if issues found

#### Acceptance Criteria
- [ ] UI shows all validation warnings
- [ ] User cannot export/file if issues exist
- [ ] Drill-down to individual record for fixing
- [ ] Validation runs in <5 seconds for 1M invoices

---

### **TASK P0-006: Add E-Invoice Field Reserved Space (Phase 0 Stub)**

**Epic:** E-Invoicing Readiness  
**Severity:** CRITICAL  
**Effort:** 2 person-days  
**Sprint:** Week 1  
**Dependencies:** P0-002  

#### Problem Statement
- E-invoicing mandate effective; system not ready
- QR code and IRN not generated
- Full integration takes 25 days (Phase 2); need stub NOW to unblock invoicing

#### Phase 0 Solution (Stub/Placeholder)
Prepare database and models for e-invoice fields without full API integration.

#### SQL Changes

```sql
-- Reserve columns for IRN and QR (Phase 2 will populate)
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS einvoice_irn VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS einvoice_qr_data TEXT;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS einvoice_status VARCHAR(30) DEFAULT 'PENDING';
-- Values: PENDING, GENERATED, FAILED, SKIPPED (till Phase 2)
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS einvoice_generated_at TIMESTAMP;

-- For purchase invoices received from vendors
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_einvoice_irn VARCHAR(100);
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_einvoice_qr_data TEXT;
```

#### ORM Changes

**File: `SaleInvoice.java`**
```java
@Column(name = "einvoice_irn")
private String eInvoiceIrn;

@Column(name = "einvoice_qr_data", columnDefinition = "TEXT")
private String eInvoiceQrData;

@Column(name = "einvoice_status")
@Enumerated(EnumType.STRING)
private EInvoiceStatus eInvoiceStatus = EInvoiceStatus.PENDING;

@Column(name = "einvoice_generated_at")
private LocalDateTime eInvoiceGeneratedAt;
```

#### UI Changes
- Add "E-Invoice Status: PENDING" label on invoice view (gray out)
- Document: "Full e-invoicing integration in Phase 2"

#### Test Cases
- [ ] Columns created but remain NULL/PENDING
- [ ] No errors when saving invoice without eInvoice values
- [ ] Can migrate to Phase 2 without data loss

#### Acceptance Criteria
- [ ] E-invoice columns reserved in DB
- [ ] Models updated
- [ ] No blocking for Phase 0 invoice creation
- [ ] Phase 2 can populate without migration

---

### **TASK P0-007: Add Audit Trail for Tax-Related Changes**

**Epic:** Compliance Audit Trail  
**Severity:** CRITICAL  
**Effort:** 8 person-days  
**Sprint:** Week 3  
**Dependencies:** None  

#### Problem Statement
- Tax rate changes not logged
- Cannot prove invoice rate was correct at time of creation
- Auditors query: "Why is this invoice taxed at 5% when current rate is 12%?"

#### Solution: GST-Specific Audit Trail

**New Table: `gst_audit_trail`**
```sql
CREATE TABLE gst_audit_trail (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    tax_period VARCHAR(10),
    change_type VARCHAR(50) NOT NULL,
    -- RATE_CHANGE, HSN_CHANGE, ITEM_TAX_CHANGED, INVOICE_TAX_CORRECTED
    
    affected_entity_type VARCHAR(50),
    -- ITEM, TAX_MASTER, SALES_INVOICE, PURCHASE_INVOICE
    
    affected_entity_id INTEGER,
    -- ID of item, tax, or invoice affected
    
    old_value JSONB,
    new_value JSONB,
    quantity_affected INTEGER,
    -- How many invoices/items changed
    
    notification_status VARCHAR(30) DEFAULT 'UNREVIEWED',
    -- UNREVIEWED, ACKNOWLEDGED, REMEDIAL_ACTION_TAKEN
    
    change_reason TEXT,
    changed_by INTEGER REFERENCES app_user(id),
    changed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    reviewed_by INTEGER REFERENCES app_user(id),
    reviewed_at TIMESTAMP,
    
    UNIQUE (tax_period, change_type, affected_entity_id, changed_at)
);
```

#### Event Logging

**File: `GstAuditService.java` (NEW)**
```java
public class GstAuditService {
    
    public void logTaxRateChange(Tax oldTax, Tax newTax, Integer changedBy) {
        GstAuditTrail event = new GstAuditTrail();
        event.setChangeType("RATE_CHANGE");
        event.setAffectedEntityType("TAX_MASTER");
        event.setAffectedEntityId(oldTax.getId());
        event.setOldValue(new ObjectMapper().writeValueAsString(oldTax));
        event.setNewValue(new ObjectMapper().writeValueAsString(newTax));
        event.setChangedBy(changedBy);
        event.setNotificationStatus("UNREVIEWED");
        
        // Identify affected invoices
        List<SalesInvoice> affected = saleDAO.findByTaxRateAndDate(
            oldTax.getPercentage(), 
            LocalDateTime.now().minusDays(90)
        );
        event.setQuantityAffected(affected.size());
        
        repository.save(event);
        LOGGER.warn("Tax rate change logged: {} invoices potentially affected", affected.size());
    }
    
    public void logItemTaxChange(Item oldItem, Item newItem, Integer changedBy) {
        // Similar logic
    }
    
    public void logInvoiceTaxCorrection(SalesInvoice invoice, BigDecimal oldTax, 
                                        BigDecimal newTax, String reason, Integer changedBy) {
        // Log individual invoice corrections
    }
}
```

#### Change Interceptors

**File: `TaxDAO.java`**
- Hook into `update()` method
- Call `gstAuditService.logTaxRateChange()` on any percentage change

**File: `ItemDAO.java`**
- Hook into `update()` method
- Call `gstAuditService.logItemTaxChange()` on tax_id change

#### UI Dashboard

**File: `GstAuditTrailController.java` (NEW)**
- Show recent GST changes
- Flag unreviewed changes (red indicator)
- Manager approval workflow
- Impact analysis: "This rate change affects 5 invoices from last 30 days"

#### Test Cases
- [ ] Rate change logged with old/new values
- [ ] Count of affected invoices calculated
- [ ] Audit trail searchable by date/type/impact
- [ ] Cannot delete audit log entries (append-only)

#### Acceptance Criteria
- [ ] All GST changes logged with timestamp and user
- [ ] Cannot be modified/deleted (audit-proof)
- [ ] Affects count calculated automatically
- [ ] Dashboard shows unreviewed changes

---

### **TASK P0-008: Invoice Schema - Add Missing Compliance Fields**

**Epic:** Invoice Data Completeness  
**Severity:** CRITICAL  
**Effort:** 2 person-days  
**Sprint:** Week 1  
**Dependencies:** None  

#### Problem Statement
- GST Rule 46 mandates certain fields on invoices
- Fields missing: recipient_email, recipient_mobile, supply_date_time
- Cannot export complete GSTR data

#### Schema Changes

```sql
-- SALES_INVOICE additions
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS recipient_email VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS recipient_mobile VARCHAR(20);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS supply_date_time TIMESTAMP;
-- For e-commerce: may differ from invoice_date

-- Make HSN mandatory for GSTR filing (constraint after data cleanup)
-- ALTER TABLE sales_item ADD CONSTRAINT chk_hsn_required CHECK (hsn_code IS NOT NULL);

-- Purchase invoice additions
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_email VARCHAR(100);
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_mobile VARCHAR(20);
```

#### ORM Updates

**File: `SaleInvoice.java`**
```java
@Column(name = "recipient_email")
private String recipientEmail;

@Column(name = "recipient_mobile")
private String recipientMobile;

@Column(name = "supply_date_time")
private LocalDateTime supplyDateTime;
```

#### UI Changes

**File: `POSController.java`**
- Pre-fill recipient_email from customer master if available
- Prompt for recipient_mobile at sale time (scan from phone)
- Pre-fill supply_date_time = invoice_date (can override for e-commerce)

#### Test Cases
- [ ] Email stored correctly
- [ ] Mobile stored correctly
- [ ] supply_date_time defaults to invoice_date
- [ ] Export GSTR includes these fields

#### Acceptance Criteria
- [ ] Columns added to schema
- [ ] ORM models updated
- [ ] UI captures these fields (optional, not blocking)
- [ ] GSTR exports include when populated

---

### **TASK P0-009: Implement ITC Eligibility Framework (MVP)**

**Epic:** Purchase Compliance  
**Severity:** CRITICAL  
**Effort:** 12 person-days  
**Sprint:** Week 3-4  
**Dependencies:** P0-002  

#### Problem Statement
- Purchase invoices stored but ITC eligibility not tracked
- Auditors can challenge entire ITC claim if one ineligible item found
- No system to prevent or flag ineligible purchases

#### MVP Scope (Phase 0)
Support 5 most common scenarios:
1. ✅ Regular eligible purchases
2. ✅ Reverse charge (RCM) - ITC available to recipient
3. ❌ Exempt purchases - NO ITC
4. ❌ Overdue invoices (>180 days) - NO ITC
5. ⚠️ TBD per user configuration

#### Schema Changes

```sql
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS 
    itc_eligibility VARCHAR(30) DEFAULT 'ELIGIBLE';
-- Values: ELIGIBLE, BLOCKED_RCM, BLOCKED_EXEMPT, BLOCKED_OVERDUE, PARTIALLY_BLOCKED

ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS 
    itc_blocked_reason VARCHAR(100);
-- Examples: REVERSE_CHARGE, EXEMPT_SUPPLY, OVERDUE_180_DAYS, INELIGIBLE_SERVICE

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS 
    invoice_overdue_date TIMESTAMP;
-- Calculated as: invoice_date + 180 days (for warning)
```

#### Business Logic

**File: `ItcEligibilityService.java` (NEW)**
```java
public class ItcEligibilityService {
    
    public ItcEligibility determineEligibility(PurchaseInvoice invoice) {
        ItcEligibility result = new ItcEligibility();
        result.invoice = invoice;
        result.status = ItcStatus.ELIGIBLE;
        result.reasons = new ArrayList<>();
        
        // Check 1: Reverse charge flag
        if (invoice.isReverseCharge()) {
            // ITC still available but seller must deduct & pay GST
            // Flag for review but allow ITC
            result.reasons.add("RCM applies - verify deduction from supplier rate");
            result.status = ItcStatus.ELIGIBLE_WITH_WARNING;
        }
        
        // Check 2: Overdue (>180 days from invoice date)
        LocalDate cutoffDate = invoice.getInvoiceDate().toLocalDate().plusDays(180);
        if (LocalDate.now().isAfter(cutoffDate)) {
            result.status = ItcStatus.BLOCKED;
            result.reasons.add("Invoice overdue by " + 
                ChronoUnit.DAYS.between(cutoffDate, LocalDate.now()) + " days");
            result.blockedReason = "OVERDUE_180_DAYS";
        }
        
        // Check 3: Exempt supply (determined by tax rate = 0)
        boolean hasExemptItems = invoice.getItems().stream()
            .anyMatch(item -> item.getTaxPercent().equals(BigDecimal.ZERO));
        if (hasExemptItems) {
            result.reasons.add("Contains exempt-rated items");
            if (invoice.getItems().stream().allMatch(i -> i.getTaxPercent().equals(BigDecimal.ZERO))) {
                result.status = ItcStatus.BLOCKED;
                result.blockedReason = "FULLY_EXEMPT";
            } else {
                result.status = ItcStatus.PARTIALLY_BLOCKED;
                result.blockedReason = "PARTIALLY_EXEMPT";
            }
        }
        
        // Check 4: User-configured ineligible services (future)
        // Check for service codes in ineligible list
        
        result.eligibleForFiling = (result.status != ItcStatus.BLOCKED);
        return result;
    }
}

public enum ItcStatus {
    ELIGIBLE,
    ELIGIBLE_WITH_WARNING,
    PARTIALLY_BLOCKED,
    BLOCKED
}

public class ItcEligibility {
    public PurchaseInvoice invoice;
    public ItcStatus status;
    public List<String> reasons;
    public String blockedReason;
    public boolean eligibleForFiling;
}
```

#### UI Changes

**File: `PurchaseInvoiceHistoryController.java`**
- Add "ITC Status" column to table
- Color code: 🟢 ELIGIBLE, 🟡 WARNING, 🔴 BLOCKED
- Hover to show reasons

**File: `PurchaseController.java`**
- On save: Calculate and display eligibility
- Warning dialog if BLOCKED
- Allow save but flag for review

#### Test Cases

| Scenario | Input | Expected Status | Blocking? |
|----------|-------|-----------------|-----------|
| Fresh invoice, taxed | Date today, Tax 5% | ELIGIBLE | No |
| RCM invoice | is_reverse_charge=TRUE | ELIGIBLE_WITH_WARNING | No |
| Fully exempt | Tax % = 0 | BLOCKED | Yes |
| Partially exempt | Item1: Tax 5%, Item2: Tax 0% | PARTIALLY_BLOCKED | Warn |
| >180 days old | Invoice date = 200 days ago | BLOCKED | Yes |
| Nil-rated (0% but not exempt) | HSN: 0% rate goods | ELIGIBLE | No |

#### Acceptance Criteria
- [ ] ITC eligibility calculated on invoice save
- [ ] Status stored in DB
- [ ] UI shows eligibility with reasons
- [ ] Blocked invoices flagged in GSTR export
- [ ] Cannot claim ITC for blocked invoices in reports

---

### **TASK P0-010: Add Composition Scheme Recognition**

**Epic:** Special Schemes Support  
**Severity:** CRITICAL  
**Effort:** 6 person-days  
**Sprint:** Week 3  
**Dependencies:** P0-002  

#### Problem Statement
- Field `gst_registration_type` has COMPOSITION value
- But tax calculation ignores it
- Composition vendors taxed wrong (still paying full GST instead of composition rate)

#### Composition Scheme Summary
- Small vendor (turnover < ₹40 lac/year) optionally registers
- Charges FIXED flat rate: 1%, 2%, or 5% of turnover (no ITC)
- No CGST/SGST itemization
- Files GSTR-4 (not GSTR-1/2B/3B)

#### Changes Required

**Schema**
```sql
ALTER TABLE vendor ADD COLUMN IF NOT EXISTS composition_rate DECIMAL(5,2);
-- E.g., 2.0 for 2% flat rate

ALTER TABLE customer ADD COLUMN IF NOT EXISTS is_composition_vendor BOOLEAN DEFAULT FALSE;
-- For reference if selling to composition vendors
```

**ORM: `Vendor.java`**
```java
@Column(name = "composition_rate")
private BigDecimal compositionRate;
```

**Business Logic: `TaxCalculationService.java` (NEW)**
```java
public class TaxCalculationService {
    
    public TaxCalculation calculateTax(SaleItem item, Customer customer, 
                                       CompanySettings company) {
        TaxCalculation result = new TaxCalculation();
        
        // Check 1: Customer is composition vendor?
        if (customer.getGstRegistrationType().equals("COMPOSITION")) {
            // No tax breakdown, flat rate
            BigDecimal netAmount = item.getMrp();
            BigDecimal compositionTax = netAmount.multiply(customer.getCompositionRate())
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            
            result.cgst = BigDecimal.ZERO;
            result.sgst = BigDecimal.ZERO;
            result.igst = BigDecimal.ZERO;
            result.compositionTax = compositionTax;
            result.total = netAmount.add(compositionTax);
            
            result.supplyCategory = "COMPOSITION";
            return result;
        }
        
        // Otherwise: Normal CGST/SGST/IGST logic (P0-001)
        return normalTaxCalculation(item, customer, company);
    }
}
```

**File: `POSController.java`**
- Detect if customer is COMPOSITION
- Use alternate calculation
- Display as single "GST" line (not CGST/SGST)

**Invoice Template Changes**
- If supplyCategory = COMPOSITION, show single tax line
- Label: "Composition GST: X%"
- No CGST/SGST rows

#### Test Cases

| Customer Type | MRP | ExpectedTax | Tax Rate Display |
|---------------|-----|-------------|------------------|
| Regular B2B | 1000 | 50 (5%) | CGST 25 + SGST 25 |
| Composition 2% | 1000 | 20 (2%) | Composition GST 2% |
| Composition 5% | 1000 | 50 (5%) | Composition GST 5% |

#### Acceptance Criteria
- [ ] Composition vendor recognized
- [ ] Flat tax rate applied (no CGST/SGST split)
- [ ] Invoice shows single composition tax line
- [ ] GSTR-4 export flag enabled for filing

---

### **TASK P0-011: UI Binary Gate - "GSTR Filing Ready" Toggle**

**Epic:** Compliance Gateway  
**Severity:** CRITICAL  
**Effort:** 2 person-days  
**Sprint:** Week 4  
**Dependencies:** P0-005, P0-007, P0-009  

#### Problem Statement
- System allows export/filing without checking completeness
- Need gate: "ReadyForFiling" checkbox that user must verify

#### Solution

**UI: Dashboard > GST Compliance Section**

```
┌─────────────────────────────────────────┐
│ GSTR FILING READINESS (May 2026)        │
├─────────────────────────────────────────┤
│ ✓ All invoices have HSN assigned        │
│ ✓ All B2B invoices have customer PAN    │
│ ✓ No zero-tax invoices                  │
│ ✓ All tax rates verified & current      │
│ ✓ No outstanding audit log items        │
│                                         │
│ 🟢 READY FOR FILING                     │
│                                         │
│ [Export GSTR-1]  [Dry Run Check]       │
└─────────────────────────────────────────┘
```

Behind the gate:
- Run P0-005 validation
- Check audit trail for unreviewed items
- Verify ITC eligibility (P0-009)

#### DAO Query: `GstFilingReadinessDAO.java`

```java
public class GstFilingReadinessDAO {
    public FilingReadiness checkReadiness(String taxPeriod) {
        FilingReadiness result = new FilingReadiness();
        
        result.allItemsHaveHsn = itemDAO.findWithoutHsn(taxPeriod).isEmpty();
        result.allB2bHaveState = saleDAO.findB2bWithoutState(taxPeriod).isEmpty();
        result.noZeroTaxInvoices = saleDAO.findWithZeroTax(taxPeriod).isEmpty();
        result.noUnreviewedAuditEvents = auditDAO.findUnreviewed(taxPeriod).isEmpty();
        result.allPurchasesEligible = purchaseDAO.findIneligibleForItc(taxPeriod).isEmpty();
        
        result.isReady = result.allItemsHaveHsn && result.allB2bHaveState && 
                       result.noZeroTaxInvoices && result.noUnreviewedAuditEvents && 
                       result.allPurchasesEligible;
        
        return result;
    }
}
```

#### Test Cases
- [ ] Gate shows RED if any validation fails
- [ ] Gate shows GREEN only if all pass
- [ ] Clicking issues drill-down shows details
- [ ] Cannot export if gate RED

#### Acceptance Criteria
- [ ] Gate prevents accidental filing
- [ ] User can see why not ready
- [ ] Dashboard shows per-period readiness

---

## PHASE 1 - HIGH PRIORITY COMPLIANCE (Weeks 4-8)

### Task Summary

| Task ID | Title | Effort | Sprint | Priority |
|---------|-------|--------|--------|----------|
| P1-001 | Fix Rounding in CGST/SGST Residual Method | 5 days | Week 4 | P1 |
| P1-002 | Credit Note GST Component Handling | 8 days | Week 5-6 | P1 |
| P1-003 | Purchase Invoice IGST Support | 6 days | Week 4 | P1 |
| P1-004 | Implement GSTR-1 Export (B2B/B2CL/B2CS/CDNR) | 10 days | Week 6-7 | P1 |
| P1-005 | GSTR-3B Tie-Out Month-End Reconciliation | 12 days | Week 7-8 | P1 |
| P1-006 | SEZ/Export Supply Classification | 10 days | Week 8 | P1 |
| P1-007 | Date-Effective Tax Rate Master | 6 days | Week 5 | P1 |
| P1-008 | E-Way Bill Integration (API stub) | 15 days | Week 8-9 | P1 |

*(Details to follow similar format to Phase 0 if needed)*

---

## TEST PLAN

### Test Matrix - CRITICAL PATH

#### Section 1: IGST Calculation Tests

**Test Set: TC-IGST-001**

| ID | Scenario | Setup | Expected Output | Pass Criteria |
|----|----------|-------|-----------------|----------------|
| TC-IGST-001-1 | Intra-state sale, 5% rate | Company: WB (19), Customer: WB (19) | CGST=2.50, SGST=2.50, IGST=0 | Balance=105 ✓ |
| TC-IGST-001-2 | Inter-state sale, 5% rate | Company: WB (19), Customer: MH (27) | CGST=0, SGST=0, IGST=5 | Balance=105 ✓ |
| TC-IGST-001-3 | SEZ sale, 0% IGST | Company: WB, Customer: SEZ Unit | IGST=0 | No tax charged ✓ |
| TC-IGST-001-4 | Null customer state (default) | Company: WB, Customer: NULL | CGST, SGST (conservative) | Default to intra-state ✓ |

**Test Set: TC-IGST-002 - Edge Cases**

| ID | Scenario | Input | Expected | Validation |
|----|----------|-------|----------|------------|
| TC-IGST-002-1 | Exact 0.01 paise tax (IGST) | Taxable=0.20, Rate=5% | IGST=0.01 | Rounds correctly |
| TC-IGST-002-2 | Large IGST amount | Taxable=1000000, Rate=28% | IGST=280000 | No overflow |
| TC-IGST-002-3 | Mixed items (some inter, some intra) | Item1: inter@5%, Item2: intra@5% | Item1 IGST, Item2 CGST/SGST | Calculated separately |

#### Section 2: Rounding Accuracy Tests

**Test Set: TC-ROUNDING-001**

| Tax Amount | CGST Expected | SGST Expected | Total Check | Pass |
|------------|---------------|---------------|-------------|------|
| 5.00 | 2.50 | 2.50 | 5.00 ✓ | ✅ |
| 1.67 | 0.83 | 0.84 | 1.67 ✓ | ✅ |
| 3.33 | 1.67 | 1.66 | 3.33 ✓ | ✅ |
| 0.01 | 0.00 | 0.01 | 0.01 ✓ | ✅ |

**Validation Rule:** `CGST + SGST ≠ Total Tax` → LOG WARNING, USE RESIDUAL

#### Section 3: ITC Eligibility Tests

**Test Set: TC-ITC-001**

| Purchase Type | Tax Rate | Days Old | Expected Status | ITC Claimable |
|---------------|----------|----------|-----------------|---------------|
| Regular | 5% | 30 | ELIGIBLE | ✅ Yes |
| RCM (Reverse Charge) | 5% | 30 | ELIGIBLE_WARNING | ✅ Yes (verify deduction) |
| Exempt goods | 0% | 30 | BLOCKED | ❌ No |
| Overdue | 5% | 181+ | BLOCKED | ❌ No |
| Composition | Flat 2% | 30 | BLOCKED | ❌ No |

#### Section 4: Audit Trail Tests

**Test Set: TC-AUDIT-001**

| Action | Expected Log | Searchable | Immutable |
|--------|--------------|-----------|----------|
| Create invoice | Added to trail ✓ | By date/user ✓ | Cannot delete ✓ |
| Update tax rate | Old/new recorded ✓ | By change type ✓ | Cannot edit ✓ |
| Mark reviewed | Review user/date ✓ | As reviewed ✓ | Append-only ✓ |

#### Section 5: GSTR Export Consistency Tests

**Test Set: TC-GSTR-001 - Export Validation**

```
Input: Invoice set for May 2026
Expected GSTR-1 Sections:
- B2B: All invoices with customer GSTIN
- B2CL: Inter-state B2C > ₹100,000
- B2CS: Intra-state or B2C < ₹100,000
- CDNR: Credit notes to registered customers
- CDNUR: Credit notes to unregistered
- HSN Summary: All items grouped by HSN
- Nil/Exempt/Non-GST: Separate rows

Validation:
Total of all sections = Total invoices ✓
Tax sum matches book total ✓
IGST properly categorized ✓
```

---

## RISK ANALYSIS & MITIGATION

### Risk 1: Breaking Existing Invoices

**Risk:** Adding IGST breaks existing invoice total calculation  
**Severity:** CRITICAL  
**Mitigation:**
1. Set igst_amount = 0 for all existing invoices (conservative)
2. Mark existing invoices as "intra-state" by default
3. Run data validation query POST-migration: `SELECT SUM(cgst + sgst + igst) - SUM(tax_amount) as diff FROM sales_item GROUP BY sales_id`
4. If diff ≠ 0, trigger remedial workflow

---

### Risk 2: GSTR Filing Report Mismatch

**Risk:** GSTR-1 totals don't match book records  
**Severity:** CRITICAL  
**Mitigation:**
1. Add reconciliation query: Compare daily book closing vs GSTR section totals
2. Dashboard warning if mismatch > ₹1
3. Block filing if mismatch exists
4. Audit trail shows when discrepancy introduced

---

### Risk 3: ITC Over-Claim

**Risk:** System claims ITC on ineligible purchases  
**Severity:** CRITICAL  
**Mitigation:**
1. Pre-filing validation (P0-005) blocks export if blocked ITC exists
2. Dashboard highlights ineligible purchases
3. Audit log shows which invoices claim ITC
4. GSTR-3B tie-out prevents over-claim

---

### Risk 4: Data Loss on IGST Migration

**Risk:** Existing IGST values = 0, but actual might be non-zero  
**Severity:** MEDIUM  
**Mitigation:**
1. Backup database BEFORE migration
2. Query to identify inter-state invoices post-migration: `WHERE place_of_supply_state_code != company_state`
3. Run recalculation on identified invoices
4. Audit trail logs all recalculations

---

### Risk 5: Performance Degradation

**Risk:** New validation checks slow down invoice save  
**Severity:** MEDIUM  
**Mitigation:**
1. Index on (is_interstate, invoice_date, tenant_id) for quick queries
2. Validation runs async in background
3. Cache tax eligibility rules in memory
4. Benchmark: Validation should complete in <100ms per invoice

---

## ROLLBACK STRATEGY

If critical issue found during Phase 0:

**Immediate Actions:**
1. Roll back last deployment
2. Revert database migration (idempotent script: DROP new columns)
3. Notify stakeholders
4. Post-mortem within 24 hours

**Data Rollback:**
- All migrations are reversible
- Audit trail immutable (keep for investigation)
- IGST values = 0 on rollback (safe)

---

## SIGN-OFF CHECKLIST

### Phase 0 Completion Gates

- [ ] All P0 tasks code-complete and merged to develop
- [ ] Unit test coverage ≥ 95% on new code
- [ ] QA sign-off on manual test matrix
- [ ] No HIGH/CRITICAL bugs in current build
- [ ] Performance benchmarks met (invoice save <500ms)
- [ ] Audit trail working and immutable
- [ ] GSTR filing readiness gate operational
- [ ] Rollback procedure tested and documented
- [ ] Trainer prepared user documentation
- [ ] Deployment checklist prepared

### Pre-Go-Live Sign-Off

- [ ] Invoice balance verification: 100% of test invoices pass
- [ ] GSTR export dry-run successful
- [ ] Auditor review & sign-off (if required)
- [ ] Production database backup taken
- [ ] Runbook prepared for support team
- [ ] Go/No-Go meeting held

---

## SUCCESS METRICS

### By End of Phase 0 (4 weeks):

| Metric | Target | Current | Gap |
|--------|--------|---------|-----|
| GST Compliance Score | 70/100 | 40/100 | +30 |
| IGST Support | 100% | 0% | +100% |
| Audit Trail Coverage | 100% | 10% | +90% |
| Pre-Filing Validation | 100% | 0% | +100% |
| E-Invoice Ready | 50% (stub) | 0% | +50% |
| ITC Eligibility Tracked | 100% | 0% | +100% |

### By End of Phase 1 (8 weeks):

| Metric | Target | Current | Gap |
|--------|--------|---------|-----|
| GST Compliance Score | 85/100 | 70/100 | +15 |
| Full GSTR-1 Support | 100% | 60% | +40% |
| GSTR-3B Reconciliation | 100% | 0% | +100% |
| E-Way Bill Support | 50% (API only) | 0% | +50% |
| SEZ/Export Support | 100% | 0% | +100% |

---

## APPENDIX A: DATABASE MIGRATION CHECKLIST

```sql
-- Pre-Migration
1. BACKUP DATABASE FULL
   pg_dump -Fc prod_db > prod_db_backup_$(date +%s).sql

2. Test migrations on STAGING first
   psql staging_db < schema_migration_p0_002.sql
   psql staging_db < schema_migration_p0_008.sql

-- Phase 0 Migrations
3. Apply P0-002: IGST columns
4. Apply P0-008: Invoice fields
5. Apply P0-007: Audit trail table
6. Apply P0-006: E-invoice stub
7. Apply indexes for performance
8. Validate all constraints

-- Post-Migration
9. Data validation query:
   SELECT COUNT(*) FROM sales_item WHERE (cgst_amount + sgst_amount + igst_amount - tax_amount) > 0.01;
   Expected: 0 rows

10. Archive old reports
11. Clear caches
12. Run smoke tests
```

---

## APPENDIX B: Measurement Points for CA Audit Readiness

| Audit Question | Where Verified | Implementation Task |
|----------------|---------------|--------------------|
| Are all interstate sales showing IGST? | Query: WHERE is_interstate=TRUE | P0-001 |
| Can you prove tax rates were correct at invoice time? | Audit trail table | P0-007 |
| Are ineligible purchases flagged? | Purchase invoice eligibility column | P0-009 |
| Do invoices have all GST-required fields? | Invoice schema + export test | P0-008 |
| Is GSTR-1 data consistent with books? | GSTR-3B reconciliation report | P1-005 |
| What's the ITC claim breakdown? | DBGrid with eligibility | P0-009 + reports |

---

**END OF ENGINEERING IMPLEMENTATION PLAN**

---

**Next Steps:**
1. Review with CA and technical team (1 day)
2. Finalize sprint assignments (1 day)
3. Begin Phase 0 sprint planning (Week 1 Monday)
4. Execute on timeline (Weeks 1-4 for Phase 0)

**Questions for Clarification:**
1. Is DSC (Digital Signing Certificate) already available, or need procurement? (Affects P2-001 timeline)
2. Do you have vendor/customer contact details in master for email/mobile population? (Affects P0-008 effort)
3. Is there existing 3rd-party library for e-way bill API, or build from scratch? (Affects P1-008 effort)

