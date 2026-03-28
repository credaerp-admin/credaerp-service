# ArogyaPOS Pharmacy Client User Guide

Operational handbook for pharmacy owners, pharmacists, cashiers, store managers, and back-office staff.

## 0. Installation, Launch, and Update

### First installation

Your installer may be run by your vendor or by your store staff.

Windows:

- double-click `install_client.bat`
- use the `ArogyaPOS` desktop shortcut after installation

macOS:

- double-click `install_client.command`
- use the `ArogyaPOS.command` desktop launcher after installation

The app is installed into your home ArogyaPOS folder and your live database is not deleted by the installer.

### Daily launch

Use the desktop launcher created by the installer:

- `ArogyaPOS` on Windows
- `ArogyaPOS.command` on macOS

### Software update

When you receive a new update file:

1. close ArogyaPOS
2. copy the file into your ArogyaPOS install folder as `ArogyaPOS_update.jar`
3. run:
   - `Update ArogyaPOS` on Windows
   - `Update ArogyaPOS.command` on macOS

The updater replaces the application file only. It does not erase live billing data.

## 1. What ArogyaPOS Solves In Daily Work

| Common Pharmacy Headache | What To Use In ArogyaPOS |
| --- | --- |
| Customer queue gets stuck because one bill is interrupted | `Hold Bill` and `Resume Bill` in POS |
| Cash drawer does not match at closing | Split payment tracking, customer payment entry, day book |
| Medicines are on shelf but not in system stock | Purchase Entry, Sales Return, Stock Adjustment |
| Staff forgets what to reorder | Reorder level, shortage queue, purchase order flow |
| Expiring stock gets missed | Dashboard expiry alerts, expiry register, expiry issue |
| Vendor balance is unclear | Purchase Entry, Vendor Payment, Purchase Return, Debit Note |
| Inspector asks for drug and tax records | H1, Narcotics, GSTR-1, HSN Summary, Audit Logs |
| Password or license problem blocks billing | In-app admin recovery and license export on the same machine |
| Fear of system crash or machine failure | Automatic backup, backup warning, support diagnostics, off-site sync |

## 2. Who Should Use Which Part

- Owner / Admin: settings, users, reports, backup, compliance, recovery
- Cashier: POS billing, customer returns, customer payments
- Pharmacist: batch verification, prescription-linked billing, expiry handling
- Purchase staff: purchase entry, shortage processing, vendor payments, vendor returns
- Auditor / manager: reports, audit logs, H1, narcotics, GST, stock valuation

## 3. First-Time Setup Before Go-Live

### Company and tax

1. Open `Settings > Company Profile`.
2. Fill pharmacy name, address, GST number, drug license details, phone, and invoice header details.
3. Verify the same details on test print and PDF export.

### Printer

1. Open `Settings > Printer Settings`.
2. Refresh printers and choose the correct printer.
3. Test print.
4. If no printer is available, ArogyaPOS falls back to PDF output.

### Users

1. Open `Settings > User Management`.
2. Create separate accounts for owner, cashier, and pharmacist.
3. Do not share the admin password.
4. Use strong passwords for all staff accounts.

### Masters

Before live billing, confirm:

- tax slabs
- categories
- brands
- manufacturers
- units
- schedules
- doctors if needed
- vendor and customer masters

### Backup

1. Open `Settings > Database Settings`.
2. Enable automatic backup and set the preferred daily time.
3. Confirm `Last Backup` and `Next Backup` are visible.
4. Sync the backup folder to Google Drive or another off-site location.

### Training

- Use `Training Mode` for new staff.
- Training Mode should be used for practice billing, practice returns, and printer familiarization.
- Training Mode does not affect live stock, accounts, or live sales.

### HSN entry

- HSN is currently maintained manually in item master.
- If your vendor invoice already contains the correct 6-digit or 8-digit HSN, enter that number directly.
- If you do not have the exact number, leave it blank and complete it later from the vendor bill or GST HSN reference.

## 4. Daily Opening Routine

Recommended start-of-day checklist:

1. Log in and check dashboard warnings.
2. Confirm printer is available or PDF fallback works.
3. Check shortage queue.
4. Check expiring items and high-risk items.
5. Check backup warning status. If the app says backup is overdue, resolve it before the day becomes busy.

## 5. POS Terminal: Sales and Billing

### Normal billing

1. Open `POS Terminal`.
2. Scan barcode or search by medicine name.
3. Verify batch, expiry, quantity, MRP, and tax.
4. Add customer details only if required.
5. Save and print.

### Hold and resume bill

Use this when a customer pauses billing.

1. Add items normally.
2. Click `Hold Bill`.
3. Continue with other customers.
4. Use `Resume Bill` when the customer returns.

### Split payment

Use when the customer pays using more than one mode.

1. Finalize bill items.
2. Choose split payment.
3. Enter amount by payment mode such as cash, UPI, or card.
4. Save only after the full amount is allocated.

### Customer dues and payments

Use when you allow credit sales or maintain family/nursing-home accounts.

1. Select customer while billing.
2. If full amount is not collected, save with due amount.
3. Later, go to customer payment and record collection properly.

### Loyalty

- Points are awarded based on configured settings.
- Redemption should happen from the POS flow, not by manual discount adjustment.

## 6. Customer Return Workflow

Always process customer returns from the return module, not by stock adjustment.

1. Open `POS > Sales Return`.
2. Search original invoice.
3. Select the exact return item and quantity.
4. Enter the reason.
5. Save the return.

What happens automatically:

- stock comes back correctly
- return history is updated
- credit note or refund impact is recorded
- customer financials stay correct

## 7. Inventory Management

### Item master

Use item master to define:

- barcode
- medicine name
- generic name
- tax slab
- reorder level
- ratio / pack size
- schedule and prescription requirement

Do not use item master to add live stock quantity from a purchase. Live stock should come through purchase entry or stock entry.

### Stock entry

Use for:

- opening stock
- migration corrections
- stock received outside standard purchase flow when approved operationally

### Stock adjustment

Use only for physical count mismatch, breakage correction, or controlled operational correction.

Always enter a clear reason because this is an auditable action.

### Expiry handling

Use:

- dashboard expiry alerts for attention
- expiry register to review expiring/expired batches
- expiry issue to remove unusable stock from live sale availability

### Shortage handling

Shortage queue helps when stock falls below reorder level.

Use it to:

- review low stock
- assign vendor
- convert demand into purchase orders

### Inventory intelligence

This screen highlights:

- stock-out risk
- days of cover
- reorder suggestions

It is paged and searchable, so large catalogs can still be handled without loading all rows at once.

## 8. Procurement and Vendor Operations

### Purchase entry

Use this when stock is physically received.

1. Open purchase entry.
2. Select vendor.
3. Enter vendor invoice number and date.
4. Add item, batch, expiry, purchase rate, quantity, free quantity, MRP, and tax.
5. Save.

What this updates:

- item stock
- batch stock
- procurement history
- vendor payable position

### Receive against purchase order

Use this when you first create a PO and later convert it into actual received stock.

### Vendor payments

Use vendor payment instead of manual balance correction.

Record:

- payment amount
- payment mode
- remarks or reference

### Purchase return and debit note

Use purchase return when stock goes back to vendor.

Use debit note when:

- vendor short-supplied
- damaged goods are returned
- commercial claim is raised

These flows protect both inventory and vendor ledger correctness.

## 9. Reports and Compliance

### Daily and business control reports

- Day Book
- Sales Register
- Purchase Register
- Returns Register
- Stock Valuation
- Profit / Loss
- Item Performance

### Tax and statutory reports

- GSTR-1
- HSN Summary
- Audit Logs

### Pharmaceutical compliance

- H1 Register
- Narcotics Register

### Best practice

Run these routinely:

- every day: day book, sales, shortage, expiry
- every week: vendor outstanding, customer outstanding, audit logs
- every month: stock valuation, profit/loss, GST-facing reports

## 10. Settings, Backup, Recovery, and Support

### Automatic backup

ArogyaPOS supports:

- scheduled daily automatic backup
- startup catch-up backup if the machine missed the scheduled time
- backup health warning if the last successful backup is too old

Open `Settings > Database Settings` to verify:

- auto backup is enabled
- last backup time
- next backup time

### Printer and PDF fallback

- If printer exists, the system prints normally.
- If printer is unavailable, reports fall back to PDF.
- Report PDF export is structured and text-based, not a blurred screenshot.

### Support diagnostics

Use `Support & Diagnostics` when you need a support bundle.

It can help you verify:

- database status
- backup health
- environment details
- logs and diagnostics bundle export

### Admin recovery

If staff forgets the admin password on the same machine:

1. On the login screen, use `Recover Admin Access`.
2. Follow the in-app steps.
3. Set a new strong password.

Fallback scripts still exist for advanced support use:

- `reset-admin.sh`
- `reset-admin.bat`

### License recovery

If the license needs to be re-applied on the same machine:

1. Open the license screen.
2. Use `Copy Installed Key` or `Export Installed Key`.
3. Re-apply the same key if needed.

Fallback scripts still exist:

- `recover-license.sh`
- `recover-license.bat`

## 11. Day-End Routine

Recommended closing checklist:

1. Verify day book against cash drawer and digital collections.
2. Review customer returns and vendor returns entered during the day.
3. Check shortage queue.
4. Check backup health.
5. Make sure the system closes normally.

## 12. Weekly and Monthly Routine

### Weekly

- review expired and near-expiry batches
- settle vendor payment entries
- review customer dues
- review audit logs for unusual activity

### Monthly

- stock valuation
- GST reports
- profit/loss review
- H1 / narcotics review if applicable
- verify backup restore readiness

## 13. Troubleshooting Quick Answers

### Printer not working

1. Refresh printer settings.
2. Test print again.
3. If still unavailable, use PDF fallback temporarily.

### Stock is wrong

Check in this order:

1. Was purchase entry done?
2. Was customer return processed from return module?
3. Was expiry issue posted?
4. If physical mismatch remains, use stock adjustment with reason.

### Vendor balance looks wrong

Check:

1. purchase entries
2. vendor payments
3. purchase returns
4. debit notes

Do not correct vendor balance by direct DB edits.

### Customer due looks wrong

Check:

1. original sale payment mode
2. recorded customer payment
3. credit note usage

### Backup warning is visible

1. Open database settings.
2. Check last successful backup.
3. Run a manual backup if necessary.
4. Confirm backup folder exists and is writable.
5. Confirm cloud sync is still working if configured.

## 14. Operating Principles

To keep the system clean:

- use the correct module for each business action
- avoid manual stock fixes unless truly required
- avoid shared logins
- review backups regularly
- use Training Mode for practice
- use support export instead of guessing when something is unclear

## 15. Summary

ArogyaPOS works best when each pharmacy action is recorded in its proper workflow:

- sell from POS
- return from return module
- receive stock from purchase entry
- correct stock from stock adjustment
- pay vendors from vendor payment
- recover data from backup tools

If you follow that discipline, the software reduces the most common pharmacy headaches: queue delays, stock mismatch, vendor confusion, compliance stress, and support downtime.
