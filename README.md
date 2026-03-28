# ArogyaPOS

Retail pharmacy billing, inventory, procurement, compliance, and support software for single-counter local deployment.

## What This Product Reduces For A Pharmacy

ArogyaPOS is built to remove the daily problems that usually slow down a medical store:

- Counter delays from slow medicine search or re-entering interrupted bills
- Stock mismatches caused by manual return handling, wrong batch selection, or missed purchase entry
- End-of-day cash mismatch caused by split payments, customer dues, or unrecorded refunds
- Vendor follow-up confusion caused by shortage lists, pending purchase balances, and debit-note handling
- Compliance stress around H1, narcotics, GST summaries, and audit trails
- Panic during support situations because of missing backups, unclear diagnostics, or license/password recovery issues

## Core Facilities

| Area | What ArogyaPOS Does | Day-to-Day Benefit |
| --- | --- | --- |
| POS Terminal | Barcode/name search, nearest-expiry batch selection, hold/resume bill, split tender, loyalty, credit notes | Faster billing with fewer manual mistakes |
| Customer Operations | Customer master, due tracking, payment receipts, loyalty redemption | Cleaner receivables and repeat customers |
| Inventory | Item master, stock entry, stock adjustment, expiry issue/register, shortage queue, inventory intelligence | Better stock visibility and lower dead stock |
| Procurement | Purchase entry, receive against PO, vendor payments, purchase return, debit note | Vendor transactions stay tied to inventory and accounts |
| Reports | Sales, purchase, returns, movement, profitability, day book, stock valuation | Faster daily review and owner visibility |
| Compliance | GSTR-1, HSN summary, H1 register, narcotics register, audit logs | Better inspection readiness |
| Settings & Safety | Printer setup, company profile, automatic backup, support diagnostics, recovery tools | Lower downtime and easier support |

## High-Value Workflows

### 1. Faster Billing At The Counter

- Instant medicine lookup by barcode or name
- Hold and resume billing for interrupted customers
- Cash + UPI + Card split payment tracking
- Credit-note based return settlement
- Strip and loose-piece handling without approximation

### 2. Better Inventory Control

- Reorder levels and shortage queue
- Batch-wise stock with expiry awareness
- Expiry write-off and expiry register
- Manual stock reconciliation with audit trail
- Predictive inventory intelligence for reorder planning

### 3. Cleaner Procurement And Vendor Follow-Up

- Receive purchases directly into live stock
- Convert shortage items into purchase orders
- Purchase return and debit-note workflows
- Vendor payment tracking against balances
- Procurement history and register views

### 4. Stronger Compliance And Reporting

- GST-facing reports including GSTR-1 and HSN summary
- Schedule H1 and narcotics registers
- Sales, purchase, return, and audit registers
- Profit/loss and movement analysis

### 5. Lower Operational Risk

- Daily automatic backup with startup catch-up if the machine missed the scheduled window
- Backup health visibility on dashboard, support diagnostics, and database settings
- In-app admin recovery and installed-license export on the same machine
- Support bundle export for faster diagnosis
- Zero-loss updater that replaces the JAR without touching the PostgreSQL database

## Performance And Scale

ArogyaPOS is optimized for local single-counter deployment on PostgreSQL.

In this repository, the heavy-load benchmark was validated on a local benchmark tenant with more than 1 million core rows across:

- items
- item batches
- sales invoices and sales items
- purchase invoices and purchase items
- sales returns and purchase returns

Latest measured p95 on that benchmark tenant:

- Item search: `32ms`
- Inventory search page: `282ms`
- Inventory intelligence search: `116ms`
- Procurement history search: `89ms`
- Sales history search: `380ms`
- Save purchase: `87ms`
- Save sale: `157ms`
- Save customer return: `101ms`
- Save vendor return: `164ms`

These are benchmark numbers from this codebase on a local test machine, not a guarantee for every client machine. They are included here to document the current validated scale envelope.

## Documentation Map

- [Pharmacy Client User Guide](docs/PHARMACY_CLIENT_USER_GUIDE.md)
- [Deployment Engineer Guide](docs/DEPLOYMENT_ENGINEER_GUIDE.md)
- [Sales / Product Positioning Notes](docs/AROGYA_POS_PITCH_DECK.md)
- [Backup Guide](deploy/README_BACKUP_GUIDE.txt)
- [Updater Guide](deploy/README_UPDATER.txt)

## Deployment And Update Flow

The compact deployment path for this repo is now:

1. Build a release bundle with `deploy/build_release_bundle.sh` or `deploy/build_release_bundle.bat`
2. Send the generated zip to the site
3. Client or engineer runs `install_client.command` on macOS or `install_client.bat` on Windows
4. Future patches are applied with `Update ArogyaPOS` using `ArogyaPOS_update.jar`

This was chosen instead of a heavier CI/CD pipeline because the product is currently deployed as a local single-counter desktop application, where a self-contained release bundle is the simplest and most reliable model.

## Recommended Go-Live Practices

- Complete company profile, tax, printer, and user setup before first billing day
- Enable and verify automatic backup in Database Settings
- Sync the backup folder to Google Drive or another off-site location
- Train new staff in Training Mode before giving live access
- Review day book, shortage queue, and expiry alerts every day
- Run the provided performance index script on old production databases before upgrading

## Support And Recovery

Primary recovery paths available inside the application:

- `Recover Admin Access` on the login screen
- `Copy Installed Key` / `Export Installed Key` on the license screen
- `Support & Diagnostics` export for logs and environment summary

Fallback support scripts still ship with the application:

- `reset-admin.sh` / `reset-admin.bat`
- `recover-license.sh` / `recover-license.bat`

## Summary

ArogyaPOS is not just a billing screen. It is a local pharmacy operations system that keeps sales, inventory, procurement, compliance, backup, and support recovery connected, so routine store work requires fewer manual corrections and less owner intervention.
