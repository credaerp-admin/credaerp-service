# ArogyaPOS — Pharmacy Operations Guide

**Your complete guide to running ArogyaPOS for daily pharmacy operations.**

---

## Quick Start — What Can I Do With ArogyaPOS?

| I Want To... | Where To Go |
| --- | --- |
| Bill a customer | POS Terminal |
| Pause a bill and serve someone else | Hold Bill → Resume Bill |
| Accept split payment (cash + UPI) | Split Payment in POS |
| Record a customer's pending dues | Customer Payment |
| Add new stock from vendor invoice | Procurement → Purchase Entry |
| Return damaged stock to vendor | Procurement → Purchase Return |
| Fix a physical stock mismatch | Inventory → Stock Adjustment |
| Check medicines expiring soon | Dashboard alerts, Expiry Register |
| Know what to reorder | Shortage Queue, Inventory Intelligence |
| Print GST and compliance reports | Reports & Compliance |
| Check backup health | Dashboard, Database Settings, Support & Diagnostics |

---

## 1. Launching The App

Use the desktop shortcut created during installation:

- **Windows:** double-click `ArogyaPOS` on desktop
- **macOS:** double-click `ArogyaPOS.command` on desktop

On a brand-new installation, the very first launch takes 3–5 minutes while the app loads the offline medicine and HSN libraries. Do not close the app during this time.

---

## 2. First-Time Setup (Do This Before Going Live)

### Company Profile

1. Open `Settings > Company Profile`
2. Enter pharmacy name, address, GSTIN, drug license number, FSSAI, phone number
3. Save — these details will appear on every invoice and receipt

### Printer

1. Open `Settings > Printer Settings`
2. Click Refresh to detect printers
3. Select the correct printer and paper size (thermal 80mm or A4)
4. Run Test Print to confirm
5. If no printer is available, the app automatically saves invoices as PDF

### User Accounts

1. Open `Settings > User Management`
2. Create accounts for each role:
   - **Admin** — full access to everything
   - **Cashier** — POS billing and customer operations
   - **Pharmacist** — can verify batches, handle Schedule H1, loose dispensing
   - **Purchase Staff** — procurement entry, vendor payments, shortage
3. Keep the admin password private and secure

### Tax Setup

1. Open `Inventory > Tax Setup`
2. Verify GST slabs are correct (0%, 5%, 12%, 18%, 28%)
3. Add or edit slabs as needed for your product mix

### Backup

1. Open `Settings > Database Settings`
2. Enable Automatic Backup
3. Choose a daily time when the system is usually on
4. Confirm both `Last Backup` and `Next Backup` are visible
5. Sync the backup folder to Google Drive or another cloud service if possible

---

## 3. Daily Opening Routine

Start each day with this checklist:

- [ ] Log in and review dashboard warnings (expiry alerts, backup status)
- [ ] Confirm printer is available (or PDF fallback works)
- [ ] Check Shortage Queue for items to reorder
- [ ] Check Expiry Register for near-expiry stock
- [ ] Verify backup is not overdue

---

## 4. POS Billing

### Normal Sale

1. Open **POS Terminal**
2. Scan barcode or search medicine by name
3. Verify batch, expiry, quantity, rate, and tax
4. Add customer if needed (for dues tracking or loyalty)
5. Click Save — invoice prints automatically (or PDF saves)

### Loose / Sub-Unit Dispensing

If the item is sold in strips of 10 but the customer wants only 5 tablets:

1. Add the item
2. Enter 5 as loose quantity
3. System calculates price as `(MRP / 10) × 5`
4. Stock adjusts in base units automatically

### Hold And Resume Bill

When a customer pauses or another customer needs priority:

1. Add items as normal
2. Click **Hold Bill** — items are saved and cleared from screen
3. Serve the next customer
4. Click **Resume Bill** — select the held bill — all items reappear

### Split Payment

When payment comes from multiple modes:

1. Finalize items
2. Choose **Split Payment**
3. Enter amount under each mode (Cash, UPI, Card, etc.)
4. Save only when the full bill amount is allocated
5. Receipt shows each payment mode separately

### Customer Dues

1. Select the customer during billing
2. If full amount is not collected, the balance is recorded as a due
3. Later, go to **POS > Customer Payment** to record recovery

### Schedule H1 / Narcotic Drugs

When adding a Schedule H1 or narcotic drug:

1. System will immediately prompt for Doctor Name, Registration Number, and Patient details
2. This popup cannot be bypassed — you must enter the details
3. The bill cannot be saved without this information
4. This data appears in the H1 Register and Narcotics Register for compliance

---

## 5. Customer Returns

**Always use the return module — never use Stock Adjustment for a real customer return.**

1. Open **POS > Sales Return**
2. Search the original invoice
3. Select the item and return quantity
4. Enter the reason
5. Choose refund mode: Cash Refund, Credit Note, or Adjust Against Dues
6. Save

This keeps stock, return history, customer accounts, and credit notes aligned.

### Credit Note Usage

If a customer was given a Credit Note (e.g., CN-001 for ₹500):

1. On the customer's next purchase, apply the Credit Note
2. If the new bill is less than the credit amount, a new Credit Note is auto-issued for the remainder
3. Check Credit Note history in **POS > Credit Note History**

---

## 6. Inventory Operations

### Item Master

Maintain medicine details:
- Name, generic name, barcode, category, brand, manufacturer
- Tax slab, HSN code, schedule, prescription requirement
- Pack size / unit ratio, reorder level, rack location

**Do not** use Item Master to add live stock. Use Purchase Entry or Stock Entry for that.

### Stock Entry

Use for:
- Opening stock (during initial setup or migration)
- Approved stock correction outside normal purchase flow

### Stock Adjustment

Use only for:
- Physical count mismatch
- Breakage, spillage, or damage
- Always enter a clear reason — this is audited

### Expiry Management

- **Dashboard alerts** — early attention for near-expiry items
- **Expiry Register** — full review of batch-wise expiry dates
- **Expiry Issue** — remove unsellable expired stock from active inventory

### Shortage And Reorder

- **Shortage Queue** — items below reorder level, ready for vendor assignment
- **Convert to PO** — generates a Purchase Order for the mapped vendor
- **Inventory Intelligence** — stock-out risk, days-of-cover, reorder prioritization

---

## 7. Procurement And Vendor Work

### Purchase Entry

Use for real inward stock from supplier bills:

1. Select Vendor
2. Enter invoice number and date exactly as on vendor bill
3. Add each item: batch, expiry, quantity, free quantity, rate, tax
4. Verify line totals match the vendor bill
5. Apply overall invoice discount if any
6. Set partial payment if not paying in full
7. Save

### Receive Against Purchase Order

If you previously created a PO from Shortage Queue:
1. Open the pending PO
2. Mark items as received with actual quantities
3. This keeps operational history cleaner

### Vendor Payment

Record vendor payments in the system instead of keeping them informal:
1. Go to **Procurement > Vendor Payment**
2. Select vendor, enter amount and payment mode
3. System allocates against oldest invoices first

### Purchase Return / Debit Note

For returning damaged, expired, or disputed stock to vendor:
1. Open **Procurement > Purchase Return**
2. Search the original purchase invoice
3. Select items and return quantities
4. Save — generates a Debit Note automatically
5. Vendor liability reduces by the debit note value

---

## 8. Reports And Compliance

### Daily / Frequent Reports

| Report | Purpose |
| --- | --- |
| Day Book | All transactions for the day |
| Sales Register | Detailed sales with breakdowns |
| Procurement Register | Purchase history |
| Stock Valuation | Current inventory value |
| Movement Analysis | Fast/slow moving items |
| Profitability | Gross profit analysis |

### Compliance Reports

| Report | Purpose |
| --- | --- |
| GSTR-1 | Outward supply summary for GST filing |
| HSN Summary | HSN-wise tax breakup |
| H1 Register | Schedule H1 drug dispensing log |
| Narcotics Register | Controlled substance dispensing log |
| Audit Logs | Who changed what and when |
| Tax Summary | Period-wise tax collection summary |

Use these from the Reports and Compliance screens instead of manual spreadsheets.

---

## 9. Day Closure / Shift Handoff

1. Open **Day Closure Summary** while the shift is still open
2. Verify expected totals match actual transactions
3. Enter actual cash counted
4. If there's a mismatch, enter a remark (e.g., "Drawer mismatch")
5. Close Shift
6. POS locks — no new invoices until a new shift is started

---

## 10. Backup And Recovery

### Backup Rules

- Automatic backup should **always** remain enabled
- If you see "Backup Overdue" on the dashboard — handle it immediately
- Off-site cloud sync (Google Drive, OneDrive) is strongly recommended
- Before any update, confirm a recent backup exists

### Where To Check Backup Health

- **Dashboard** — warning indicator if backup is overdue
- **Settings > Database Settings** — `Last Backup`, `Next Backup`
- **Support & Diagnostics** — backup state in system health

### If Backup Fails

1. Open Database Settings
2. Run a manual backup
3. Check that the backup folder exists and is writable
4. Check that disk space is sufficient
5. Call your engineer if it keeps failing

---

## 11. Printing And PDF

- **Thermal printing** — 80mm receipts for counter transactions
- **A4 printing** — for detailed reports and compliance documents
- **PDF fallback** — if no printer is available, invoices auto-save as PDF
- Both physical print and PDF include: pharmacy name, address, DL No, FSSAI, GSTIN, disclaimers

---

## 12. What Staff Should NEVER Do

- ❌ Delete app files from the install folder
- ❌ Manually edit PostgreSQL database files
- ❌ Use Stock Adjustment instead of Sales Return or Purchase Return
- ❌ Run updates during peak billing hours without planning
- ❌ Share the admin password casually
- ❌ Ignore repeated backup warnings
- ❌ Click print/export buttons repeatedly when the system is processing

---

## 13. When To Call Your Engineer

Call for help if:

- The app does not open at all
- Printer is missing from the operating system
- Backup keeps failing after basic checks
- Reports appear structurally wrong (not just a date filter issue)
- The machine was replaced and a new license is needed
- **You forgot the admin password** — your engineer will recover it for you
- **License needs to be activated or recovered** — your engineer handles this
- There is any doubt before a major update
- The database needs to be restored from backup

---

## 14. Frequently Asked Questions

**Q: What if I accidentally close the app during a sale?**
A: Reopen the app and check for held bills. Unsaved transactions are not committed — you may need to re-enter the current bill.

**Q: Can I change a sale after it's submitted?**
A: No. Create a **Sales Return** to reverse it, then create a corrected new sale.

**Q: How do I know if backup is working?**
A: Check `Settings > Database Settings` — `Last Backup` should show today or yesterday's date. The dashboard will also warn you if backup is overdue.

**Q: What if the system crashes during a sale?**
A: Your data is safe. Reopen the app and continue. Committed transactions are in the database. The current unsaved bill may need to be re-entered.

**Q: Can I access old sales from previous months?**
A: Yes. Go to Reports and set the date range to any past period.

**Q: What if I forget the admin password?**
A: Contact your engineer. They will recover or reset it for you. This is intentionally an engineer-only operation for security.

**Q: What if there's a license problem?**
A: Contact your engineer. License generation, activation support, and recovery are handled by your engineer only. You can view your license status in the app, and the login screen has a `Recover Admin Access` button for basic self-service.

**Q: Can multiple pharmacies share the same system?**
A: No. Each pharmacy has its own installation, database, and license.

**Q: Is data backed up to the cloud automatically?**
A: ArogyaPOS saves backups locally. For cloud protection, set up Google Drive or similar to sync your backup folder — your engineer can help configure this.

**Q: Can multiple users use the system at the same time?**
A: This is a single-counter system designed for one active user at a time.

**Q: What happens during a power cut?**
A: Already-saved transactions are safe in the database. The current unsaved bill is lost and needs to be re-entered when power returns. Consider using a UPS.

**Q: How do I reprint an old receipt?**
A: Go to **Reports > Sales Register** or **POS > Invoice History**, find the invoice, and click Print.

---

## 15. Best Practices

### Security
- ✅ Never share login credentials between staff
- ✅ Log out when leaving the counter unattended
- ✅ Use strong passwords (mix of letters, numbers, symbols)
- ✅ Keep backup drive in a safe, secure location

### Data Accuracy
- ✅ Verify medicine name, batch, and quantity before adding to a sale
- ✅ Match purchase entry exactly to the vendor's physical invoice
- ✅ Enter customer phone number accurately for dues tracking
- ✅ Use the correct module: Sales Return for customer returns, Purchase Return for vendor returns, Stock Adjustment only for physical mismatches

### Daily Discipline
- ✅ Review dashboard alerts at the start of each day
- ✅ Process Day Closure / shift handoff at end of day
- ✅ Reconcile cash drawer against Day Closure summary
- ✅ Never ignore backup overdue warnings
- ✅ Review shortage queue and expiry register regularly

### Efficiency
- ✅ Use barcode scanning for faster billing
- ✅ Use Hold/Resume to serve multiple customers without losing work
- ✅ Use customer quick-lookup by phone number
- ✅ Review low-stock alerts and shortage queue daily
- ✅ Keep the system updated when your engineer provides patches

### Professionalism
- ✅ Always provide a receipt (print or PDF) to every customer
- ✅ Keep the receipt printer clean and stocked with paper
- ✅ If the printer fails, use PDF fallback — never skip documentation
- ✅ For Schedule H1 drugs, always complete the prescription details fully

---

## 16. Important Contacts

**For Technical Support:** Contact your installation engineer.

Your engineer manages:
- System installation and updates
- License activation and recovery
- Admin credential recovery (if you forget your password)
- Database backup restoration
- Emergency system recovery

**Keep your engineer's contact information accessible at all times.**

---

## 17. Daily Closing Routine

Before leaving the store:

- [ ] Process Day Closure — reconcile cash
- [ ] Review dashboard for any unresolved warnings
- [ ] Confirm backup ran today (check Database Settings)
- [ ] Ensure pending vendor dues or customer issues are noted
- [ ] Shut down the app properly (do not just power off the machine)
