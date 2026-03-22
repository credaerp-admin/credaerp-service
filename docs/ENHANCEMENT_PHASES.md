# ArogyaPOS Enhancement Phases

## Phase 0: Production Hardening
- Status: in progress
- Completed in code:
  - Screen coverage and FXML smoke validation across the main product surface.
  - Shared dialog styling/ownership cleanup for secondary windows.
  - Vendor payment ledger alignment and auto-allocation.
  - Performance hardening on DB pool and item search.
  - Real backup settings persistence and scheduler wiring.
  - Real year-end financial closure snapshot with audit trail.
- Remaining:
  - Dedicated E2E coverage for setup and onboarding flows.
  - Stronger validation and audit coverage for admin/settings pages.

## Phase 1: Core Operations Completeness
- Status: in progress
- Completed in code:
  - Persistent POS hold/resume bills with resume-safe recovery before stock posting.
  - Split-tender POS checkout with persisted invoice payment lines and hold/resume restoration.
  - Procurement queue now generates vendor-linked purchase order references.
  - Purchase receipt automatically fulfills matching shortages and preserves partial-fulfillment state.
  - Supplier debit-note claim flow with explicit document type, claim status, and non-stock financial adjustment tracking.
- POS:
  - Exchange workflow.
  - Quote/proforma invoice mode.
- Purchase:
  - Purchase order lifecycle with partial receipt.
  - GRN-style receiving workflow.
- Inventory:
  - Stock transfer between locations.
  - Scheduled cycle counts.
  - Batch reservation for open bills/orders.

## Phase 2: Finance and Reconciliation
- Day-end closure with cashier-wise reconciliation.
- Cash drawer variance reporting.
- Vendor and customer account statements.
- Payment mismatch and settlement exception reports.
- Approval gates for credit sales, high-value returns, and stock write-offs.

## Phase 3: Compliance and Clinical Controls
- Stronger H1/Schedule X enforcement with mandatory metadata capture.
- Prescription attachment/validation workflow.
- Compliance exception queue.
- Inspection-ready exports for narcotics, H1, GST, and audit history.

## Phase 4: Scale and Enterprise Operations
- Multi-location inventory and inter-branch stock movement.
- Job monitoring dashboard for backups, reports, and scheduled tasks.
- Large-volume performance regression suite.
- Operational telemetry around DB latency, pool pressure, and slow reports.

## Recommended Delivery Order
1. Finish remaining Phase 0 verification gaps.
2. Build Phase 1 operational workflows before adding more analytics.
3. Add Phase 2 finance controls once split payments and purchasing are stable.
4. Expand Phase 3 compliance after core flows are deterministic.
5. Reserve Phase 4 for post-pilot scaling.
