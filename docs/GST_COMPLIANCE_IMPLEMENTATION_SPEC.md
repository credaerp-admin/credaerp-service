# ArogyaPOS GST Compliance Implementation Spec

## 1. Objective

Build a GST compliance workspace that is strong enough for professional pharmacy deployments.

The target is not "some GST reports". The target is:

- outward return preparation aligned to GST portal sections
- inward ITC reconciliation aligned to GSTR-2B and IMS workflows
- month-end tie-out between books, GSTR-1, GSTR-2B, and GSTR-3B
- accountant-usable exports, mismatch buckets, and audit trail

This document converts the product roadmap into a repo-specific implementation plan for this codebase.

## 2. Current Baseline In Repo

Existing anchors already present:

- tax reports are registered in [src/main/java/com/saitech/pos/controller/ReportsController.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/java/com/saitech/pos/controller/ReportsController.java:309)
- current tax aggregation starts in [src/main/java/com/saitech/pos/dao/TaxReportDAO.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/java/com/saitech/pos/dao/TaxReportDAO.java:21)
- GST invoice rendering already exists in `util/print/*GstInvoice*`
- HSN import and master coverage utilities already exist in [src/main/java/com/saitech/pos/controller/BulkImportController.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/java/com/saitech/pos/controller/BulkImportController.java:188)
- company GST settings already exist in [src/main/resources/schema.sql](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/resources/schema.sql:820)
- sales, purchase, returns, and day closure tables already exist in [src/main/resources/schema.sql](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/resources/schema.sql:300)

Current limitation:

- current `GSTR-1` and `GSTR-2` are report views, not filing/reconciliation workflows
- there is no dedicated portal import model
- there is no structured mismatch engine
- there is no filing snapshot / compliance audit trail
- the current `GSTR-2` naming should eventually be replaced by `GSTR-2B Reconciliation`

## 3. Delivery Principle

Do not clone Marg screen-by-screen.

Do match the accountant outcomes expected from industry-standard GST software:

- clear filing sections
- deterministic invoice classification
- portal import and reconciliation
- mismatch buckets
- drill-down to source invoices
- filing-period snapshots

## 4. Proposed Product Modules

### 4.1 Compliance Overview

One screen per tax period showing:

- filing period and return frequency
- outward turnover and taxable turnover
- B2B vs B2C split
- inward ITC from books
- inward ITC from GSTR-2B
- mismatch counts
- missing GSTIN count
- missing or invalid HSN count
- blocked ITC count
- filing readiness status

### 4.2 GSTR-1 Workspace

Sections should be presented as filing buckets, not generic reports:

- B2B
- B2CL
- B2CS
- CDNR
- CDNUR
- Exports
- HSN Summary
- Nil / Exempt / Non-GST
- Documents Issued
- Amendments

### 4.3 Purchase Reconciliation Workspace

This is the most commercially important screen after GSTR-1.

The matching engine should bucket purchase records into:

- matched
- taxable value mismatch
- tax mismatch
- missing in books
- missing on portal
- blocked ITC
- pending in IMS
- supplier amendment required

### 4.4 IMS Review Workspace

Track recipient-side action readiness for invoices downloaded from the portal:

- accepted
- rejected
- pending
- not eligible
- outside allowed ITC window

### 4.5 GSTR-3B Tie-out Workspace

Show table-wise tie-out between:

- books
- outward prepared data
- inward portal data
- draft 3B working values

### 4.6 Import / Export Center

- import GSTR-2B
- import IMS invoice data
- import supplier-side purchase statement files
- export accountant review sheets
- export filing packs
- show import batch history and row errors

## 5. Existing Schema Anchors

These tables should remain the operational source of truth:

- `sales_invoice`, `sales_item`
- `purchase_invoice`, `purchase_item`
- `sales_return`, `sales_return_item`
- `purchase_return`, `purchase_return_item`
- `customer`, `vendor`
- `item`, `item_batch`, `tax`, `company_settings`
- `day_closure`, `audit_log`

Relevant definitions are in:

- [schema.sql sales and purchase](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/resources/schema.sql:300)
- [schema.sql day closure](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/resources/schema.sql:702)
- [schema.sql company settings](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/resources/schema.sql:820)

## 6. Required Schema Changes

## 6.1 Phase 1 Hardening Columns

These are minimal columns required to classify invoices correctly and improve compliance quality.

### `customer`

Add:

- `legal_name VARCHAR(200)`
- `state_code VARCHAR(5)`
- `gst_registration_type VARCHAR(30)`  
  Example: `REGISTERED`, `UNREGISTERED`, `COMPOSITION`

### `vendor`

Add:

- `legal_name VARCHAR(200)`
- `state_code VARCHAR(5)`
- `gst_registration_type VARCHAR(30)`

### `sales_invoice`

Add:

- `document_type VARCHAR(30) DEFAULT 'INV'`  
  Example: `INV`, `CRN`, `DBN`
- `supply_type VARCHAR(30) DEFAULT 'DOMESTIC'`  
  Example: `DOMESTIC`, `EXPORT_WP`, `EXPORT_WOP`, `SEZ_WP`, `SEZ_WOP`
- `place_of_supply_state_code VARCHAR(5)`
- `is_reverse_charge BOOLEAN DEFAULT FALSE`
- `einvoice_irn VARCHAR(100)`
- `einvoice_irn_date TIMESTAMP`
- `filing_period VARCHAR(10)`  
  Example: `2026-04`

### `purchase_invoice`

Add:

- `vendor_invoice_no VARCHAR(80)` if `invoice_no` is not strictly the supplier invoice number in practice
- `place_of_supply_state_code VARCHAR(5)`
- `is_reverse_charge BOOLEAN DEFAULT FALSE`
- `filing_period VARCHAR(10)`

### `sales_return`

Add:

- `filing_period VARCHAR(10)`
- `return_document_type VARCHAR(20) DEFAULT 'CDN'`

### `purchase_return`

Add:

- `filing_period VARCHAR(10)`

## 6.2 New Compliance Tables

These should be added as first-class tables, not temporary JSON blobs.

### `gst_filing_period`

Purpose: maintain period-level working status.

Suggested columns:

- `id SERIAL PRIMARY KEY`
- `tenant_id INTEGER NOT NULL`
- `financial_year VARCHAR(10) NOT NULL`
- `tax_period VARCHAR(10) NOT NULL`
- `return_frequency VARCHAR(20) NOT NULL`
- `gstr1_status VARCHAR(20) DEFAULT 'OPEN'`
- `gstr3b_status VARCHAR(20) DEFAULT 'OPEN'`
- `portal_2b_imported_at TIMESTAMP`
- `ims_imported_at TIMESTAMP`
- `snapshot_locked BOOLEAN DEFAULT FALSE`
- `created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP`
- `updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP`
- `UNIQUE (tenant_id, tax_period)`

### `gst_portal_import_batch`

Purpose: import history for portal files.

Suggested columns:

- `id SERIAL PRIMARY KEY`
- `tenant_id INTEGER NOT NULL`
- `tax_period VARCHAR(10) NOT NULL`
- `import_type VARCHAR(30) NOT NULL`  
  Example: `GSTR2B_JSON`, `GSTR2B_EXCEL`, `IMS_JSON`, `GSTR1_ERROR_FILE`
- `source_filename VARCHAR(255)`
- `source_checksum VARCHAR(128)`
- `status VARCHAR(20) DEFAULT 'PROCESSING'`
- `total_rows INTEGER DEFAULT 0`
- `imported_rows INTEGER DEFAULT 0`
- `error_rows INTEGER DEFAULT 0`
- `imported_by INTEGER REFERENCES app_user(id)`
- `started_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP`
- `completed_at TIMESTAMP`

### `gst_portal_purchase_doc`

Purpose: normalized inward records imported from portal.

Suggested columns:

- `id BIGSERIAL PRIMARY KEY`
- `tenant_id INTEGER NOT NULL`
- `batch_id INTEGER REFERENCES gst_portal_import_batch(id) ON DELETE CASCADE`
- `tax_period VARCHAR(10) NOT NULL`
- `source_type VARCHAR(20) NOT NULL`  
  Example: `GSTR2B`, `IMS`
- `supplier_gstin VARCHAR(20)`
- `supplier_name VARCHAR(255)`
- `document_type VARCHAR(20)`
- `document_no VARCHAR(100)`
- `document_date DATE`
- `irn VARCHAR(100)`
- `pos_state_code VARCHAR(5)`
- `taxable_value DECIMAL(14,2) DEFAULT 0`
- `igst_amount DECIMAL(14,2) DEFAULT 0`
- `cgst_amount DECIMAL(14,2) DEFAULT 0`
- `sgst_amount DECIMAL(14,2) DEFAULT 0`
- `cess_amount DECIMAL(14,2) DEFAULT 0`
- `total_tax DECIMAL(14,2) DEFAULT 0`
- `invoice_value DECIMAL(14,2) DEFAULT 0`
- `itc_availability VARCHAR(30)`  
  Example: `ELIGIBLE`, `INELIGIBLE`, `PENDING`
- `ims_action VARCHAR(20)`  
  Example: `ACCEPTED`, `REJECTED`, `PENDING`, `NONE`
- `raw_payload JSONB`
- `created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP`

### `gst_reconciliation_result`

Purpose: store deterministic matching result per document.

Suggested columns:

- `id BIGSERIAL PRIMARY KEY`
- `tenant_id INTEGER NOT NULL`
- `tax_period VARCHAR(10) NOT NULL`
- `recon_type VARCHAR(20) NOT NULL`  
  Example: `PURCHASE_2B`, `PURCHASE_IMS`, `OUTWARD_3B`
- `purchase_invoice_id INTEGER REFERENCES purchase_invoice(id)`
- `sales_invoice_id INTEGER REFERENCES sales_invoice(id)`
- `portal_purchase_doc_id BIGINT REFERENCES gst_portal_purchase_doc(id)`
- `match_key VARCHAR(255)`
- `status VARCHAR(30) NOT NULL`
- `reason_code VARCHAR(50)`
- `taxable_diff DECIMAL(14,2) DEFAULT 0`
- `tax_diff DECIMAL(14,2) DEFAULT 0`
- `invoice_value_diff DECIMAL(14,2) DEFAULT 0`
- `action_required VARCHAR(50)`
- `reviewed_by INTEGER REFERENCES app_user(id)`
- `reviewed_at TIMESTAMP`
- `created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP`

### `gst_reconciliation_action`

Purpose: audit the user decisions on mismatches.

Suggested columns:

- `id BIGSERIAL PRIMARY KEY`
- `tenant_id INTEGER NOT NULL`
- `reconciliation_result_id BIGINT REFERENCES gst_reconciliation_result(id) ON DELETE CASCADE`
- `action_type VARCHAR(50) NOT NULL`  
  Example: `MARK_MATCHED`, `IGNORE`, `SUPPLIER_FOLLOWUP`, `BOOKS_FIX_REQUIRED`
- `action_note TEXT`
- `action_by INTEGER REFERENCES app_user(id)`
- `created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP`

### `gst_filing_snapshot`

Purpose: freeze a filing-period view for accountant sign-off and export consistency.

Suggested columns:

- `id SERIAL PRIMARY KEY`
- `tenant_id INTEGER NOT NULL`
- `tax_period VARCHAR(10) NOT NULL`
- `snapshot_type VARCHAR(20) NOT NULL`  
  Example: `GSTR1_PREPARED`, `GSTR3B_WORKING`, `MONTH_CLOSE`
- `payload JSONB NOT NULL`
- `generated_by INTEGER REFERENCES app_user(id)`
- `created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP`

## 7. Java Package / Class Plan

Use current DAO/controller patterns. Do not introduce a second architectural style.

### 7.1 DAO Layer

Add:

- `com.saitech.pos.dao.GstComplianceDAO`
- `com.saitech.pos.dao.GstPortalImportDAO`
- `com.saitech.pos.dao.GstReconciliationDAO`
- `com.saitech.pos.dao.GstFilingSnapshotDAO`

Responsibilities:

- read period dashboard metrics
- store import batches
- upsert normalized portal rows
- persist reconciliation results
- read filing sections for export

### 7.2 Service Layer

Add:

- `com.saitech.pos.service.gst.GstClassificationService`
- `com.saitech.pos.service.gst.Gstr1PreparationService`
- `com.saitech.pos.service.gst.Gstr2bReconciliationService`
- `com.saitech.pos.service.gst.Gstr3bTieOutService`
- `com.saitech.pos.service.gst.GstPortalImportService`
- `com.saitech.pos.service.gst.GstValidationService`

Service rules:

- controllers should not contain filing logic
- DAOs should not perform classification policy decisions
- imports should normalize first, reconcile second

### 7.3 DTO / Model Layer

Add compact view models:

- `GstComplianceSummary`
- `Gstr1SectionRow`
- `GstPortalPurchaseDoc`
- `GstReconciliationRow`
- `Gstr3bTieOutRow`
- `GstImportBatchSummary`

## 8. FXML / Controller Plan

## 8.1 New Screens

Add:

- `src/main/resources/fxml/gst_compliance_dashboard.fxml`
- `src/main/resources/fxml/gst_gstr1_workspace.fxml`
- `src/main/resources/fxml/gst_purchase_reconciliation.fxml`
- `src/main/resources/fxml/gst_ims_review.fxml`
- `src/main/resources/fxml/gst_3b_tieout.fxml`
- `src/main/resources/fxml/gst_import_center.fxml`
- `src/main/resources/fxml/gst_master_health.fxml`

Controllers:

- `GstComplianceDashboardController`
- `GstGstr1WorkspaceController`
- `GstPurchaseReconciliationController`
- `GstImsReviewController`
- `Gst3bTieOutController`
- `GstImportCenterController`
- `GstMasterHealthController`

## 8.2 Navigation Placement

Do not scatter GST work across generic reports only.

Recommended approach:

- keep current `Reports & Analytics`
- add a top-level compliance entry under reports named `GST Compliance`
- open the compliance dashboard first, then drill to GSTR-1, reconciliation, and 3B

## 9. Phase 1 Scope: Master Data Hardening

Phase 1 is about making books reliable enough for compliance.

### 9.1 Work Items

- validate GSTIN format for customers and vendors on save
- derive or capture `state_code` for customer and vendor
- harden HSN capture and warning messages
- ensure item tax rate and HSN are present before compliance export
- capture `place_of_supply_state_code` on sales and purchase invoices
- mark invoice classification basis:
  - registered vs unregistered
  - intra-state vs inter-state
  - export vs domestic
  - reverse charge where applicable

### 9.2 Existing Files To Extend

- customer and vendor forms/controllers
- item form/controller
- purchase controller
- POS / sales flow
- schema maintenance block in `schema.sql`

### 9.3 Outputs

- GST data health score on the dashboard
- unresolved HSN report
- unresolved GSTIN / state-code report
- invoices blocked from compliance export

### 9.4 Acceptance Criteria

- every outward invoice can be deterministically classified as B2B/B2C/export bucket
- every purchase invoice can be mapped to supplier GSTIN and state
- HSN summary can be generated without uncontrolled null leakage
- all new validation failures are actionable and visible in UI

## 10. Phase 2 Scope: Deterministic Book Reports

Phase 2 converts the current report set into compliance-ready datasets.

### 10.1 Replace Loose Reports With Filing Sections

Current items in [ReportsController.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/java/com/saitech/pos/controller/ReportsController.java:309) should be refactored so outputs are:

- section-oriented
- tax-period oriented
- stable across repeated exports

### 10.2 GSTR-1 Preparation Engine

Implement classification logic that prepares:

- `B2B`
- `B2CL`
- `B2CS`
- `CDNR`
- `CDNUR`
- `HSN Summary`
- `Nil/Exempt/Non-GST`

Use `company_settings.state_code`, customer GSTIN/state, and invoice totals for bucket assignment.

### 10.3 TaxReportDAO Refactor

Current methods in [TaxReportDAO.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/java/com/saitech/pos/dao/TaxReportDAO.java:21) should be split into:

- pure extraction queries
- section-wise preparation methods
- export-ready DTO mapping

Recommended new methods:

- `getGstr1B2bRows(period)`
- `getGstr1B2clRows(period)`
- `getGstr1B2csRows(period)`
- `getGstr1CdnrRows(period)`
- `getGstr1CdnurRows(period)`
- `getGstr1HsnSummaryRows(period)`
- `getNilExemptRows(period)`
- `getDocumentIssuedSummary(period)`

### 10.4 Export Formats

Phase 2 must support:

- accountant review Excel
- stable CSV exports
- JSON-ready intermediate structures for later portal integration

### 10.5 Acceptance Criteria

- one tax period produces one stable outward dataset
- export totals match internal tax summary
- HSN summary totals tie back to outward taxable totals
- reports can be signed off by an accountant without manual regrouping

## 11. Future Phase Notes

## 11.1 Phase 3

Portal import center and filing snapshots.

## 11.2 Phase 4

GSTR-2B and IMS reconciliation engine with mismatch buckets.

## 11.3 Phase 5

GSTR-3B tie-out with books vs portal vs filing figures.

## 11.4 Phase 6

API / GSP integration after JSON/Excel workflow is stable.

## 12. Non-Negotiable Rules

- compliance numbers must be reproducible for a period
- classification must be deterministic and testable
- import files must be preserved by batch
- every override must be auditable
- no report should silently exclude bad records; it must surface them

## 13. Recommended First Build Order

1. schema hardening columns
2. validation service and master health report
3. GSTR-1 section extraction
4. compliance dashboard
5. filing snapshot support
6. GSTR-2B import and reconciliation

## 14. Repo Tasks To Open Next

Recommended implementation tickets:

1. Add GST hardening columns and maintenance migrations in `schema.sql`
2. Add `GstValidationService` and wire item/customer/vendor save validation
3. Add `gst_master_health.fxml` and controller
4. Refactor `TaxReportDAO` into section-wise GSTR-1 preparation
5. Add `gst_filing_period` and `gst_filing_snapshot`
6. Add compliance dashboard screen and DAO

