# QUICK REFERENCE - GST COMPLIANCE IMPLEMENTATION

**Last Updated:** April 25, 2026  
**Status:** READY FOR SPRINT EXECUTION

---

## PHASE 0 CRITICAL PATH (4 Weeks)

### Week 1
- [ ] **P0-002** Database Schema (3 days) - IGST columns + indexes
- [ ] **P0-006** E-Invoice Stub (2 days) - Reserve columns only
- [ ] **P0-008** Invoice Schema (2 days) - Add email/mobile/supply_datetime
- **Total: 7 days in parallel across 3 developers**

### Week 2
- [ ] **P0-001** IGST Tax Calculation (4 days) - State detection + tax splitting
- [ ] **P0-003** Rounding Fix (3 days) - Residual adjustment method
- [ ] **P0-004** DAO Integration (2 days) - Insert IGST values
- [ ] **P0-005** Pre-Filing Validation (2 days) - UI gate
- **Total: 11 days for 4 developers (can overlap with Week 1)**

### Week 3
- [ ] **P0-007** Audit Trail (5 days) - GST-specific event logging
- [ ] **P0-009** ITC Eligibility MVP (4 days) - 5 common scenarios
- [ ] **P0-010** Composition Scheme (3 days) - Flat rate detection
- **Total: 12 days for 3-4 developers**

### Week 4
- [ ] **P0-011** Filing Readiness Gate (2 days) - Dashboard guard
- [ ] **Testing & QA** (3 days) - Full test matrix execution
- [ ] **UAT & Sign-Off** (2 days) - CA/auditor review
- **Total: 7 days for QA team + stakeholders**

---

## CRITICAL BLOCKERS

| Issue | Fix | Module | Owner | Blockers |
|-------|-----|--------|-------|----------|
| No IGST | P0-001, P0-002 | TaxCalculation | Backend | DB schema first |
| Wrong Tax on Interstate | P0-001 | POSController | Backend | State detection logic |
| Lost Tax Data | P0-004 | SaleDAO | Backend | IGST columns exist |
| Cannot Audit | P0-007 | AuditLog | Backend | New table + triggers |
| No Validation | P0-005 | UI | Frontend | P0-009 ITC logic done |

**MUST COMPLETE IN ORDER:**
1. P0-002 → P0-001 → P0-003 → P0-004 (Tax pipeline)
2. P0-007 (Audit trail independent, parallel)
3. P0-005 depends on P0-009
4. P0-011 last (aggregate of all)

---

## KEY FILES TO MODIFY

| File | Changes | Task | LOC |
|------|---------|------|-----|
| `POSController.java` | IGST detection + tax calc | P0-001 | 50 |
| `SaleDAO.java` | Insert IGST params | P0-004 | 10 |
| `schema.sql` | Add IGST columns | P0-002 | 15 |
| `SaleInvoice.java` | Add IGST fields + email | P0-008 | 10 |
| `GstAuditService.java` | NEW: Audit event logging | P0-007 | 80 |
| `ItcEligibilityService.java` | NEW: ITC rules | P0-009 | 100 |
| `GstPreFilingValidator.java` | NEW: Validation checks | P0-005 | 60 |
| `TaxCalculationService.java` | NEW: Composition + IGST switch | P0-010 | 50 |

---

## DATABASE MIGRATION SEQUENCE

```sql
-- Week 1, Day 1 (Morning)
ALTER TABLE sales_item ADD COLUMN igst_amount DECIMAL(10,2) DEFAULT 0;
ALTER TABLE sales_item ADD COLUMN is_interstate BOOLEAN DEFAULT FALSE;
ALTER TABLE sales_invoice ADD COLUMN igst_amount DECIMAL(12,2) DEFAULT 0;

-- Week 1, Day 1 (Afternoon)  
ALTER TABLE sales_item ADD CONSTRAINT check_tax_components 
    CHECK (ABS(cgst_amount + sgst_amount + igst_amount - tax_amount) < 0.01);
CREATE INDEX idx_sales_item_interstate ON sales_item(is_interstate);

-- Week 1, Day 2
ALTER TABLE sales_invoice ADD COLUMN recipient_email VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN recipient_mobile VARCHAR(20);
ALTER TABLE sales_invoice ADD COLUMN supply_date_time TIMESTAMP;

-- Week 1, Day 3
ALTER TABLE sales_invoice ADD COLUMN einvoice_irn VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN einvoice_qr_data TEXT;
ALTER TABLE sales_invoice ADD COLUMN einvoice_status VARCHAR(30) DEFAULT 'PENDING';
ALTER TABLE sales_invoice ADD COLUMN einvoice_generated_at TIMESTAMP;

-- Week 3, Day 1
CREATE TABLE gst_audit_trail (
    id BIGSERIAL PRIMARY KEY,
    ...
);
```

**MUST BE IDEMPOTENT** - Can run multiple times safely

---

## TESTING GATEWAY

**CANNOT PROCEED WITHOUT:**

### Unit Test Coverage
```
POSController.recalculateItemTaxes()      : ≥95%
ItcEligibilityService                    : ≥95%
GstAuditService                          : ≥90%
TaxCalculationService                    : ≥95%
```

### Integration Tests
```
End-to-end invoice save (IGST)          : ✅ Pass
Invoice total balance check              : ✅ Pass
GSTR export validation                   : ✅ Pass
Audit trail immutability                 : ✅ Pass
```

### QA Smoke Tests
```
Create B2B invoice (same state)          : ✅ Pass
Create B2B invoice (different state)     : ✅ Pass
Invoice total: NetAmount == (Base + All Taxes)
Database no constraint violations        : ✅ Pass
```

---

## DEPLOYMENT CHECKLIST

```
PRE-DEPLOYMENT:
- [ ] Code review completed (2 reviewers)
- [ ] All tests passing in CI/CD
- [ ] Performance benchmarks met (<500ms invoice save)
- [ ] Database backup taken (FULL + incremental)
- [ ] Runbook prepared
- [ ] Support team trained
- [ ] Rollback script tested
- [ ] CA/Auditor sign-off (if required)

DEPLOYMENT DAY:
- [ ] Schedule: Low-traffic window (e.g., 2 AM)
- [ ] Pre-deployment: Disable notifications to users
- [ ] Execute schema migrations (STAGING first)
- [ ] Deploy code (blue-green)
- [ ] Run data validation queries
- [ ] Test 5 invoices end-to-end manually
- [ ] Monitor logs for errors
- [ ] Re-enable notifications

POST-DEPLOYMENT (24 hrs):
- [ ] Monitor invoice volume (should be normal)
- [ ] Check audit trail for entries (should have entries)
- [ ] GSTR preview test (not filed yet)
- [ ] User reports any issues
```

---

## DEVELOPER QUICK TIPS

### 1. IGST Detection Formula
```java
boolean isInterstate = companyState != null && posState != null && 
                       !companyState.trim().equalsIgnoreCase(posState.trim());
```

### 2. Tax Distribution
```java
if (isInterstate) {
    cgst = BigDecimal.ZERO;
    sgst = BigDecimal.ZERO;
    igst = totalTax.setScale(2, RoundingMode.HALF_UP);
} else {
    cgst = taxableValue.multiply(rate.divide(2)).divide(100, 2, HALF_UP);
    sgst = totalTax.setScale(2, HALF_UP).subtract(cgst); // Residual
    igst = BigDecimal.ZERO;
}
```

### 3. Invoice Balance Validation
```java
BigDecimal calculated = itemPrice.add(cgst).add(sgst).add(igst).setScale(2, HALF_UP);
if (!calculated.equals(netAmount)) {
    throw new ComplianceException("Invoice not balanced: " + calculated + " vs " + netAmount);
}
```

### 4. Audit Logging Pattern
```java
gstAuditService.log(new GstAuditEvent()
    .withChangeType("RATE_CHANGE")
    .withOldValue(oldTax)
    .withNewValue(newTax)
    .withAffectedCount(impactedInvoices)
    .withChangedBy(userId)
);
```

### 5. ITC Eligibility Check
```java
if (invoice.isReverseCharge()) { /* OK */ }
else if (isFullyExempt(invoice)) { itcEligibility = BLOCKED; }
else if (isOverdue(invoice)) { itcEligibility = BLOCKED; }
else { itcEligibility = ELIGIBLE; }
```

---

## DEBUGGING GUIDE

### Problem: Invoice not balancing (Total tax off by 0.01)

**Diagnosis:**
1. Check: `SELECT cgst + sgst + igst - tax_amount FROM sales_item WHERE id = ?`
2. If result ≠ 0, rounding issue

**Solution:**
- Run: `UPDATE sales_item SET sgst = tax - cgst - igst WHERE id = ?` (rebuild SGST as residual)

### Problem: IGST showing but customer is same state

**Diagnosis:**
1. Check: `SELECT place_of_supply_state_code, customer.state_code FROM sales_invoice JOIN customer`
2. If both show same state but invoice has IGST, state comparison failed

**Solution:**
- Verify: `place_of_supply_state_code != NULL` and correctly set
- Check: POSController detects state in `recalculateItemTaxes()`

### Problem: Audit trail not recording tax changes

**Diagnosis:**
1. Check trigger on `tax` table: `SELECT * FROM gst_audit_trail WHERE change_type='RATE_CHANGE'`
2. If 0 rows, event logging not firing

**Solution:**
- Verify: `GstAuditService.logTaxRateChange()` called in `TaxDAO.update()`
- Check: User has permission to log (not NULL)

---

## PERFORMANCE BENCHMARKS

| Operation | Target | Current | Acceptable |
|-----------|--------|---------|------------|
| Calculate tax for 1 item | <10ms | N/A | ✅ <15ms |
| Validate invoice (P0-005) | <50ms | N/A | ✅ <100ms |
| Log audit event | <5ms | N/A | ✅ <10ms |
| Save invoice (with all checks) | <500ms | N/A | ✅ <800ms |
| Load 1M invoices for GSTR export | <30s | N/A | ✅ <60s |

**If benchmark exceeded:**
1. Profile with JProfiler
2. Check indexes (especially `(is_interstate, invoice_date, tenant_id)`)
3. Optimize queries (use EXPLAIN ANALYZE)

---

## ROLLBACK COMMANDS

**If critical issue found in production:**

```sql
-- IMMEDIATE (within 2 hours)
1. Revert code deployment (blue-green switch back)
2. Disable new features in UI
3. Notify stakeholders

-- DATABASE ROLLBACK (if schema broke)
ALTER TABLE sales_item DROP COLUMN IF EXISTS igst_amount;
ALTER TABLE sales_item DROP COLUMN IF EXISTS is_interstate;
ALTER TABLE sales_item DROP CONSTRAINT IF EXISTS check_tax_components;
DROP INDEX IF EXISTS idx_sales_item_interstate;

-- DATA RECOVERY
pg_restore -Fc -d prod_db prod_db_backup_TIMESTAMP.sql

-- VERIFY
SELECT COUNT(*) FROM sales_item; -- Should match pre-deployment count
```

**Time to rollback: <15 minutes**

---

## SIGN-OFF SIGNATURES

| Role | Name | Date | Signature |
|------|------|------|-----------|
| Development Lead | _____ | _____ | _____ |
| QA Lead | _____ | _____ | _____ |
| Chartered Accountant | _____ | _____ | _____ |
| Finance Manager | _____ | _____ | _____ |
| CTO / Tech Lead | _____ | _____ | _____ |

---

## CONTACT & ESCALATION

| Issue | Escalate To | Response Time |
|-------|-------------|----------------|
| Tax calculation doubt | Chartered Accountant | 24 hours |
| Code review stuck | Tech Lead | 4 hours |
| DB schema question | DevOps + DBA | 2 hours |
| User blocking issue | Product Manager | 1 hour |
| Production outage | On-call SRE | IMMEDIATE |

---

## BOOKMARKS

- 📄 Full Audit Report: `/ArogyaPOS/GST_COMPLIANCE_AUDIT_REPORT.md`
- 📋 Implementation Plan: `/ArogyaPOS/ENGINEERING_IMPLEMENTATION_PLAN.md`
- 🗂️ Schema Changes: `/ArogyaPOS/src/main/resources/schema_migration_p0_*.sql`
- 📊 Test Cases: `/ArogyaPOS/src/test/java/com/saitech/pos/gst/`
- 📢 CI/CD Pipeline: `https://jenkins.yourcompany.com/job/ArogyaPOS-GST-Phase0`


