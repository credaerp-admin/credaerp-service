# ArogyaPOS Pharmacy Client User Guide

Operational handbook for pharmacy owners, pharmacists, cashiers, purchase staff, and managers.

## 1. Quick Start

### Daily Use In One View

| If You Want To... | Use This Part Of ArogyaPOS |
| --- | --- |
| bill a customer quickly | POS Terminal |
| pause and continue a bill later | Hold Bill / Resume Bill |
| record a customer payment later | Customer Payment |
| add purchase stock correctly | Purchase Entry |
| handle vendor return or debit note | Purchase Return / Debit Note |
| fix physical stock mismatch | Stock Adjustment |
| review expiry risk | Dashboard, Expiry Register, Expiry Issue |
| check reorder need | Shortage Queue, Inventory Intelligence |
| print GST and compliance reports | Reports and Compliance |
| verify backup status | Database Settings, Dashboard, Support & Diagnostics |

### Daily Launch

Use the desktop launcher created by the installer:

- Windows: `ArogyaPOS`
- macOS: `ArogyaPOS.command`

On a brand-new installation, the very first launch can take longer once while the app loads the offline medicine library and HSN library into the local system database.

### Daily Closing

Before leaving the store:

1. review major warnings on the dashboard
2. confirm pending dues or vendor issues if relevant
3. confirm backup status is healthy
4. if a manual backup was required that day, confirm it completed

## 2. What Problems The System Solves

| Common Pharmacy Headache | What ArogyaPOS Does |
| --- | --- |
| customer queue breaks when one bill is interrupted | hold/resume billing |
| shelf stock and software stock do not match | purchase-linked stock, sales return flow, stock adjustment |
| staff forgets what to reorder | reorder level, shortage queue, intelligence |
| expiring stock is noticed too late | expiry alerts, expiry register, expiry issue |
| vendor balance is unclear | purchase, vendor payment, debit note, purchase return |
| GST or drug register is stressful at review time | reports, compliance, audit logs |
| printer failure stops documentation | print plus PDF fallback |
| password or license issue blocks work | in-app recovery on the same machine |

## 3. Who Should Use Which Module

- Owner or Admin: settings, users, reports, compliance, backup, diagnostics
- Cashier: POS billing, customer return, customer payment
- Pharmacist: batch verification, loose quantity handling, expiry attention
- Purchase Staff: purchase entry, shortage conversion, vendor payment, vendor return
- Manager or Auditor: day book, sales and purchase registers, audit logs, stock and profitability review

## 4. First-Time Setup Before Go-Live

### Company Profile

1. Open `Settings > Company Profile`.
2. Fill pharmacy name, address, GSTIN, drug license, phone, and invoice header details.
3. Verify the same values on print or PDF output.

### Printer Settings

1. Open `Settings > Printer Settings`.
2. Refresh available printers.
3. Select the correct printer and paper size.
4. Run test print.
5. If there is no printer, verify PDF fallback works properly.

### Users

1. Open `Settings > User Management`.
2. Create separate accounts for owner, cashier, and pharmacist.
3. Keep the admin password private.
4. Use strong passwords for all live users.

### Masters

Before live billing, verify:

- tax slabs
- categories
- brands
- manufacturers
- units
- schedules
- doctors if required
- vendors
- customers

### Backup

1. Open `Settings > Database Settings`.
2. Enable automatic backup and choose the daily time.
3. Confirm both `Last Backup` and `Next Backup` are visible.
4. Keep the backup folder synced to Google Drive or another off-site location if possible.

### HSN

- HSN entry is manual in item master.
- If the vendor bill already contains the correct `6-digit` or `8-digit` HSN, enter that exact number.
- If the exact HSN is not yet known, keep it blank and maintain it later from the supplier bill or GST reference.

## 5. Recommended Opening Routine

Start the day with this checklist:

1. log in and review dashboard warnings
2. confirm printer is available or PDF fallback works
3. check shortage queue and expiry attention items
4. verify backup is not overdue
5. confirm the counter machine is not low on disk space

## 6. POS Billing

### Normal Billing

1. Open `POS Terminal`.
2. Scan barcode or search medicine by name.
3. Verify batch, expiry, quantity, rate, and tax.
4. Add customer only if required.
5. Save and print or export.

### Hold and Resume Bill

Use this when a customer pauses or delays payment:

1. add items normally
2. click `Hold Bill`
3. continue serving other customers
4. use `Resume Bill` when the customer returns

### Split Payment

Use when payment comes from more than one mode:

1. finalize items
2. choose split payment
3. enter amount under cash, UPI, card, or other supported modes
4. save only when the full bill amount is allocated

### Customer Dues

1. select the customer while billing
2. collect full or partial amount
3. save the due correctly
4. later record recovery from `Customer Payment`

## 7. Customer Return

Always use the return module, not stock adjustment, for a real customer return.

1. Open `POS > Sales Return`.
2. Search the original invoice.
3. Select the correct item and return quantity.
4. Enter the reason.
5. Save the return.

This keeps stock, return history, customer accounts, and credit note logic aligned.

## 8. Inventory Operations

### Item Master

Use item master to maintain:

- barcode
- medicine name
- generic name
- tax
- reorder level
- ratio or pack size
- schedule and prescription requirement
- optional manual HSN

Do not use item master to add live stock from a purchase. Use purchase entry or stock entry for that.

### Stock Entry

Use for:

- opening stock
- controlled correction during migration
- approved stock addition outside normal purchase flow

### Stock Adjustment

Use only for:

- physical count mismatch
- breakage
- controlled operational correction

Always enter a clear reason.

### Expiry Handling

Use:

- dashboard alerts for early attention
- expiry register for review
- expiry issue for removing unsellable stock from active availability

### Shortage and Reorder

Use shortage queue to:

- identify low stock
- assign vendor
- convert requirement into purchase action

### Inventory Intelligence

Use this for:

- stock-out risk review
- days-of-cover review
- reorder suggestion prioritization

## 9. Procurement and Vendor Work

### Purchase Entry

Use purchase entry for real inward stock from supplier bills.

Best practice:

1. select vendor
2. enter invoice details exactly
3. verify item, batch, expiry, quantity, free quantity, and tax
4. save only after line values match the vendor bill

### Receive Against Purchase Order

Use this if shortage or planning was already converted into a PO. It keeps operational history cleaner.

### Vendor Payment

Use vendor payment to record settlement instead of keeping it informal outside the system.

### Purchase Return and Debit Note

Use these when stock goes back to vendor or vendor liability changes because of damaged, expired, or disputed items.

## 10. Reports and Compliance

### Daily or Frequent Review

- Day Book
- Sales Register
- Procurement Register
- Shortage and expiry views
- Customer and vendor balance views

### Compliance and Inspection

- GSTR-1
- HSN Summary
- H1 Register
- Narcotics Register
- Audit Logs

Use these from the dedicated Reports and Compliance screens rather than manual spreadsheet work.

## 11. Backup, Recovery, and Safety

### Backup Rules

- automatic backup should remain enabled
- overdue backup warning should never be ignored
- off-site sync is strongly recommended

### Password Recovery

If login is blocked and site policy allows it, use `Recover Admin Access` from the login screen.

### License Recovery

If the same machine needs license recovery, use `Copy Installed Key` or `Export Installed Key` from the license screen.

## 12. What Staff Should Never Do

- do not delete app files from the install folder
- do not manually edit PostgreSQL files
- do not use stock adjustment instead of real sales return or purchase return
- do not run updates during peak billing hours unless instructed
- do not share the admin password casually
- do not ignore repeated backup warnings

## 13. When To Call The Engineer Or Vendor

Ask for help if:

- the app does not open
- printer is missing from the operating system itself
- backup keeps failing
- reports appear structurally wrong
- the machine was replaced and license must be moved
- there is any doubt before a major update

For issue handling, also use the [Client Troubleshooting and Resolution Guide](CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md).
