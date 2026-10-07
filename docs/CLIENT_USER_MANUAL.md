# CredaERP Pharmacy Client User Manual
**Version:** 1.1.0
**Target Audience:** Pharmacy Owners, Cashiers, Accountants, and Stock Managers

---

## 1. Quick Start & Daily Logins

Welcome to CredaERP, your comprehensive pharmacy billing, inventory, and accounting platform.

### 1.1 Starting the System
Double-click the **CredaERP** desktop shortcut (Windows) or search for **CredaERP** in your Application finder (macOS) to launch the system. The underlying database and runtime will boot automatically in the background.

### 1.2 Access & Roles
Enter your username and password on the login screen. Permissions are strictly enforced depending on your role:
- **Cashier:** Limited to POS billing, invoice history, and cash closure.
- **Pharmacist:** Can access POS billing, batch registers, and patient prescription uploads.
- **Admin/Manager:** Full access to accounting, GST reports, inventory adjustments, and settings.

### 1.3 Recovering Account Access
If a cashier forgets their password, an Administrator can reset it from the **User Management** screen. If the admin password is lost, contact your support engineer to run the secure recovery scripts `reset-admin.sh` / `reset-admin.bat` using the administration utility.

---

## 2. Inventory & Medicine Management

Keeping your inventory up-to-date ensures seamless checkout and exact compliance.

### 2.1 Adding a New Medicine
1. Navigate to **Masters** -> **Item Master** -> click **New Item**.
2. Enter the Product Name, Manufacturer, HSN Code (tax categories will auto-fill), and UQC (Unit of Measure).
3. If it is a controlled substance (e.g., Schedule H1 or Schedule X), ensure the **Prescription Required** box is checked.

### 2.2 Adding and Managing Batches
Every medicine must be entered with a batch number, purchase rate, MRP, and expiry date.
- **FIFO/FEFO Billing:** The system automatically checks out the earliest expiry batch first.
- **Expired Stocks:** The system strictly blocks the checkout of any expired batches at the database level, preventing accidental sales.

---

## 3. POS Billing Workflows

CredaERP provides a highly efficient billing interface.

### 3.1 Regular GST Billing
1. Search for the item by typing the product name or scanning the barcode.
2. Select the customer. If the customer is from another state, the system automatically applies **IGST** (Inter-State Tax); otherwise, it splits it into **CGST** and **SGST**.
3. Select the payment mode (Cash, Card, or UPI) and click **Complete Sale** to print the tax invoice.

### 3.2 Schedule H1 & Schedule X Controlled Billing
If you add a controlled medicine (Schedule H1 or Schedule X) to the cart, the system will prompt you for regulatory details:
1. **Doctor Registration Number:** Enter the prescribing doctor's registration ID.
2. **Patient Information:** Enter the patient's full name, address, and mobile number.
3. The sale will auto-populate the respective **H1 Register** or **Narcotics Register** in real-time.

---

## 4. How CredaERP Reduces Dependence on Manual CA Operations

CredaERP includes automated tax engines and ledger controls that act as a pre-audit dashboard, significantly optimizing your financial workflow.

### 4.1 Automated statutory bookkeeping
- **Automated GST Splits:** Standardizes tax rates and automatically back-calculates tax values for inclusive retail pricing, eliminating manual tax-splitting spreadsheets.
- **Automated Ledger Entries:** Day closures, customer payments, sales, and purchases are automatically compiled into complete double-entry General Ledger (GL) journal entries behind the scenes.
- **Portal-Ready Exports:** Instantly generates **GSTR-1** (B2B, B2CS, CDNR, HSN sections) and **GSTR-3B** JSON payloads which can be uploaded directly to the GST offline utility.
- **Audit Trails:** A tamper-proof SHA-256 hash chain logs every financial modification, creating an auditor-ready journal that protects you during statutory tax inspections.

### 4.2 Safe Compliance Guidance & CA Role

> [!IMPORTANT]
> **Statutory Review Requirement:**
> While CredaERP automates book-keeping, manual reconciliation, and tax calculations, **it does not provide statutory immunity or legal exemption.**
>
> All business owners must submit their automated GST reports, P&L statements, and audit ledgers to a **qualified Chartered Accountant (CA) or certified GST practitioner** for final statutory review, reconciliation against GSTR-2B, and official signature before filing, depending on legal thresholds and local requirements. The platform reduces CA bookkeeping hours but does not replace professional legal oversight.

---

## 5. Manual Journal Vouchers & GST Adjustments

For standard operations like cash sales, patient billing, or supplier stock invoices, CredaERP automatically handles the book-keeping and calculates GST in the background. However, specific non-sale accounting events and tax adjustments must be logged manually.

### 5.1 When to Use a Manual Journal Voucher
Your accountant will need to post a manual voucher in the following scenarios:
* **Medicine Expiry & Loss (ITC Reversal):** Under GST rules (Section 17(5)(h)), you cannot claim tax credit for medicines that are expired, lost, or damaged. When writing off expired stock, you must post a journal to reverse the Input Tax Credit (ITC) originally claimed.
* **Reverse Charge Mechanism (RCM):** For expenses like unregistered transport (GTA) or security, where you must pay GST directly to the government.
* **Month-End Set-Off:** To offset your collected sales tax (Output GST) against paid purchase tax (Input GST) to compute your final monthly payment.
* **Error Correction:** Transferring an entry posted to the wrong ledger account (e.g., correcting rent booked under utilities).

### 5.2 Step-by-Step Guide to Posting a Manual Voucher
1. Navigate to **Accounting** -> **Manual Journal Voucher**.
2. **Voucher Date:** Choose the date of the adjustment (usually the date the loss occurred or the last day of the monthly tax period).
3. **Narration:** Enter a detailed, descriptive reason for the entry (e.g., *"Reversal of ITC on expired batch H459"* or *"Monthly GST set-off for May 2026"*).
4. **Add Rows:** Click **"+ Add Entry Line"** to add a row.
5. **Set Account Code:** Double-click the **GL Account Code** cell and enter the exact ledger code (e.g., `CASH`, `BANK`, `RENT_EXPENSE`, `INPUT_CGST_REVERSAL`).
6. **Enter Values:** Double-click **Debit (Dr)** or **Credit (Cr)** and enter the amount. Note: In double-entry bookkeeping, a row can only have a value in either debit or credit, not both.
7. **Ensure Balance:** Verify the bottom summary totals. The system requires **Total Debit** to exactly equal **Total Credit**.
   * If they do not match, the system will display a warning: `⚠ Unbalanced Voucher: Total Debit must equal Total Credit.` and the save button will be disabled.
8. **Post:** Once balanced and the warning clears, click **"Post Manual Journal"** to commit the entry to your permanent general ledger.

---

## 6. Day Closure & Emergency Procedures

### 6.1 Performing Day Closure
At the end of every business day:
1. Go to **Accounting** -> **Day End Closure**.
2. Count the physical cash in your drawer and enter it under "Actual Cash".
3. Review the summary of payment splits (Cash vs UPI vs Card).
4. Click **Submit Day Closure**. This blocks backdated entry mutations, locks the sales registers, and runs an automated physical stock alignment audit.

### 6.2 Backup and Recovery Procedures
- **Auto-Backups:** The system automatically executes a database backup to your local folder on day closure.
- **Power or Internet Failure:** Because CredaERP runs a standalone offline PostgreSQL engine locally on your workstation, **billing and transactions operate perfectly without internet.** If a power failure occurs, transactions roll back safely, and your database will restore to its exact pre-crash state once powered back on.
