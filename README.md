# ArogyaPOS

Local pharmacy operations software for single-counter deployment with billing, inventory, procurement, compliance, backup, and recovery in one system.

## Why Pharmacies Use It

ArogyaPOS is designed to reduce the small daily failures that consume time at a medical store:

- interrupted billing and rescanning at the counter
- stock mismatches between shelf and software
- missed expiry and reorder follow-up
- unclear vendor and customer balances
- manual return handling that breaks stock and accounts
- GST and drug-compliance stress during review or inspection
- panic during printer, backup, password, or license issues

## Product Snapshot

| Area | What It Covers | Practical Outcome |
| --- | --- | --- |
| POS Terminal | barcode/name search, hold/resume, split payment, loyalty, credit note | faster billing with fewer corrections |
| Customer Operations | customer master, dues, payment receipts, loyalty redemption | better receivable control |
| Inventory | item master, stock entry, stock adjustment, expiry issue/register, shortage queue, intelligence | tighter stock discipline |
| Procurement | purchase entry, receive against PO, vendor payment, purchase return, debit note | vendor transactions stay tied to stock and accounts |
| Reports | day book, sales, purchase, returns, profitability, stock and movement reports | quicker owner review |
| Compliance | GSTR-1, HSN summary, H1, narcotics, audit logs | stronger inspection readiness |
| Settings and Safety | printer setup, company profile, automatic backup, diagnostics, recovery | lower downtime and simpler support |

## Deployment Model

ArogyaPOS is intentionally optimized for:

- single-counter local deployment
- local PostgreSQL database
- desktop-launcher startup
- one-click install and one-click update
- safe app-code replacement without touching live data

This keeps billing fast and reduces dependency on internet connectivity during day-to-day use.

## Heavy-Data Validation

The codebase has been benchmarked on a local tenant with more than 1 million core rows across items, batches, invoices, lines, and returns.

Latest validated p95 examples:

- item search: `32ms`
- inventory search page: `282ms`
- inventory intelligence search: `116ms`
- procurement history search: `89ms`
- save purchase: `87ms`
- save sale: `157ms`
- save customer return: `101ms`
- save vendor return: `164ms`

These are benchmark results from this codebase on a local test setup, not a blanket promise for every machine. They document the current validated scale envelope.

## Documentation Map

### Start Here

- [Documentation Hub](docs/README.md)
- [Pharmacy Client User Guide](docs/PHARMACY_CLIENT_USER_GUIDE.md)
- [Client Troubleshooting and Resolution Guide](docs/CLIENT_TROUBLESHOOTING_AND_RESOLUTION_GUIDE.md)

### Deployment and Operations

- [Deployment Engineer Guide](docs/DEPLOYMENT_ENGINEER_GUIDE.md)
- [Backup and Recovery Guide](deploy/README_BACKUP_GUIDE.md)
- [Install and Update Guide](deploy/README_UPDATER.md)

### Product and Positioning

- [Sales and Product Positioning Notes](docs/AROGYA_POS_PITCH_DECK.md)

## One-Click Install and Update Flow

### New Client Install

1. Build a release bundle with `deploy/build_release_bundle.sh` or `deploy/build_release_bundle.bat`.
2. Send the generated zip from `dist/`.
3. Client or deployment engineer runs:
   - `install_client.bat` on Windows
   - `install_client.command` on macOS
4. Launch from the desktop shortcut created by the installer.

For a brand-new site, the first application launch may take longer once because ArogyaPOS loads the bundled offline medicine master and HSN master into the local PostgreSQL database.

### Future Updates

1. Close ArogyaPOS.
2. Copy the new application file into the install folder as `ArogyaPOS_update.jar`.
3. Run:
   - `Update ArogyaPOS` on Windows
   - `Update ArogyaPOS.command` on macOS

The updater replaces application code only. It does not erase live PostgreSQL data.

## Recommended Go-Live Checklist

- complete company profile, GST, and printer setup
- create users and verify roles
- enable automatic backup and confirm `Last Backup` and `Next Backup`
- run [performance_indexes.sql](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/main/resources/performance_indexes.sql) on older production databases
- verify one real invoice print or PDF fallback
- verify POS, procurement, reports, backup, and login flows on the actual counter machine

## Support and Recovery Model

Client-visible recovery inside the app:

- `Recover Admin Access` on login screen
- `Copy Installed Key` and `Export Installed Key` on license screen
- `Support & Diagnostics` export

Vendor-only recovery or license-generation tooling is intentionally not shipped in the client bundle or client runtime JAR.

## Repository Note

Release the client only from the generated `dist/` bundle. Do not send raw workspace files or support-only tooling to client systems.
