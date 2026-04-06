# Reports Compliance Matrix

Date: April 6, 2026

This document maps the requested reference-POS report list to what ArogyaPOS can now support safely from the current schema, what already existed, and what should not be presented as production-ready until the required data or external integrations exist.

## Reporting Rule

- Only reports derivable from posted invoices, line items, payments, returns, stock ledger, expiry returns, and schedule tagging are exposed as production-safe outputs.
- Reports that require GST portal auto-drafted data, place-of-supply breakdown, scheme tagging, or annual-composition context are intentionally not exposed as filing-ready outputs.
- Where the app shows a GST preview, it should be treated as an internal reconciliation worksheet unless the exact statutory source data exists.

## Available In ArogyaPOS

Already present before this change:
- Sales Register
- Procurement Register
- Stock Valuation
- Movement Analysis
- Returns Register
- Credit Notes
- Reorder Alerts
- Item Performance
- Doctor Insights
- Profit and Loss
- GSTR-1
- GSTR-2 preview
- Tax Summary
- HSN Summary
- Expiry Monitoring
- Narcotics Register
- Schedule H1 Register

Added in the extended library in this change:
- Sales Summary
- Purchase Summary
- Stock Register
- Customer Ledger
- Vendor Ledger
- Item Wise Purchase
- Sales Return Summary
- Purchase Return Summary
- Item Wise Sales Return
- Item Wise Purchase Return
- Free Qty
- Groupwise Stock Value
- Vendorwise Stock
- Vendor Wise Expiry Issue
- Purchase Order Adjustment
- Tax Integrity
- H Register

## Deferred For Compliance Reasons

The following requested reports are not being marked production-ready yet:

- `B2CS`
  Reason: current schema does not maintain recipient place of supply or state-wise unregistered outward classification needed for a reliable B2CS breakup.

- `GSTR-3B`
  Reason: current schema does not fully capture all 3B-specific buckets such as exempt/non-GST inward details, reverse-charge handling, and all output-tax classification dimensions required for filing-grade accuracy.

- `GSTR-9 / 9A`
  Reason: annual return logic needs financial-year consolidation, amendment handling, and regime-specific treatment beyond the current report layer.

- `GSTR-4`
  Reason: this applies to composition taxpayers and requires composition-regime return treatment that is not modeled today.

- `GSTR-2B`
  Reason: GSTN describes GSTR-2B as an auto-drafted ITC statement generated from supplier filings and other system sources; it should come from portal data or imported JSON, not be inferred from local purchase entries alone.

- `TB Register`
  Reason: no TB-program, disease, or prescription-program tagging exists in current masters or transactions.

- `ESI / ONGC Register`
  Reason: no scheme or institutional billing tag exists on customer/sale records to isolate these transactions safely.

## External Source Notes

- GSTN guidance for `GSTR-2B` identifies it as a system-generated ITC statement built from supplier filings and other official feeds, not from a local purchase book alone:
  - https://tutorial.gst.gov.in/downloads/news/auto_population_of_details_in_gstr3b_5122020.pdf

- GSTN guidance for annual and composition returns confirms that `GSTR-9`, `GSTR-4`, and `GSTR-3B` have form-specific filing structures and conditions that go beyond a simple sales/purchase summary:
  - https://tutorial.gst.gov.in/downloads/gstr9offlineutility.pdf
  - https://tutorial.gst.gov.in/userguide/returns/Manual_GSTR4.htm
  - https://tutorial.gst.gov.in/userguide/returns/GSTR3B.htm

## Required Future Enhancements

To close the remaining requested gaps safely:

- Add recipient state and place-of-supply data to customer/sales flow.
- Add scheme/program tagging for ESI, ONGC, TB, and similar institutional registers.
- Continue clearing or manually validating `Unassigned Legacy Stock` rows created from historical batches whose vendor ownership could not be inferred uniquely.
- Add GSTN import workflow for GSTR-2B JSON or reconciled portal downloads.
- Add annual return aggregation rules for GSTR-9 / 9A and composition-mode rules for GSTR-4.
