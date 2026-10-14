# CredaERP Pharmacy User Manual

**Version:** 2.1
**Use this document for:** first-time setup, daily billing, stock and procurement operations, finance/GST work, reporting, and troubleshooting.
**Audience:** business owners, administrators, managers, pharmacists, cashiers, stock managers, and accountants.

This guide uses the labels shown in the CredaERP desktop application. When a button is mentioned, click the button with that exact label. If a menu or button is missing or disabled, your user role does not have that permission; ask an Administrator or Manager to perform the operation or grant access.

### How to use this manual without support

Start with the **Find the operation quickly** table, then follow the numbered steps for that task. At the end of every important operation, perform the **verify** step before moving on. If something does not match the guide, do not guess: use **Common warnings and what to do**, then the **Issue triage decision tree**. When contacting support is unavoidable, send the evidence listed in **Support handoff pack** so the issue can be resolved in one exchange.

## 1. Find the operation quickly

| I need to… | Open this screen |
|---|---|
| See today’s sales, stock, expiry, and master-data counts | **Dashboard** |
| Start a sale, take payment, print an invoice | **POS Terminal** |
| Save a customer/patient | **Customers** |
| Create or search an item, print barcodes | **Inventory** |
| Enter a supplier invoice | **Procurement** |
| Create an advance/customer order | **Advance Orders** |
| Return a sale or exchange an item | **POS Terminal** → invoice history / **EXCHANGE (RETAIL)** |
| Return stock to a vendor | **Procurement** → **Orders & Returns** |
| See expiry or correct physical quantity | **Inventory** → **Stock** |
| Record a customer payment | **Customers** → select customer → payment action |
| Record a vendor payment | **Procurement** → **Vendors** → **Vendor Payment** |
| Review GST, GSTR-1, GSTR-3B, or 2B | **GST Filing**, **CA Dashboard**, or **Reports & Analytics** |
| Generate IRNs | **E-Invoice (IRN)** |
| Review sales, stock, tax, or ledger reports | **Reports & Analytics** |
| Close the till/shift | **Day Closure (EOD)** |
| Close a financial year | **Financial Year End** |
| Add users, business details, printer, backups | **System Settings** |
| Investigate a technical problem | **Diagnostics** |

The bottom status bar also shows shortcuts: **F1 = POS**, **F2 = Purchase**, **F3 = Advance Orders**, **F5 = Customers**, **F8 = Reports**, **F9 = Inventory**, and **Ctrl+L = Logout**.

## 2. First-time onboarding

Complete setup in this order. Use **Training Mode** for practice until the owner confirms the configuration; training transactions belong to the Training Sandbox and must not be used as live sales.

### 2.0 Owner-led onboarding acceptance checklist

Do not start live billing until an owner or manager has checked every item below. The expected result is included so a new operator can self-check the setup.

| Check | Action | Expected result |
|---|---|---|
| Business identity | Open **Business Profile** | Business name, GSTIN, address, and licences are correct on the preview |
| Staff access | Sign in with one test account per role | Each role sees only the screens it needs; no shared credentials are used |
| Printer | Use **Preview Print** | Paper size, orientation, logo, tax summary, licence, and footer are correct |
| Item master | Search several medicines in **Inventory** | Barcode, HSN, schedule, rack, MRP, tax, and reorder level are correct |
| Opening stock | Search a loaded batch | Quantity, batch, expiry, purchase rate, MRP, and selling rate match the source sheet |
| Live sale | In **Training Mode**, complete a cash sale | Invoice prints, tax is correct, stock reduces, and the customer is recorded |
| Credit sale | Complete a training credit sale and receipt | Customer balance increases, then reduces after **Confirm Receipt** |
| Return | Return one training invoice | Return/credit note number is generated and status is visible |
| Shift | Start and close a training shift | Cash/UPI/card reconciliation completes and the closure appears in history |
| Recovery | Open **Diagnostics** | Database and backup health are reported; a health report can be exported |

Keep the approved source sheets, test invoice numbers, and acceptance date with the store’s operating records.

### 2.0.1 Role-based first day

- **Cashier:** sign in, confirm Production/Training environment, start a shift, practise a sale, hold/resume, cash/card/UPI, and print; learn the close-shift handoff.
- **Pharmacist:** complete the cashier path, then practise customer/prescription details, controlled medicines, returns, expiry review, and clinical access.
- **Stock manager:** verify item masters, opening stock, procurement entry, purchase return, expiry issue, physical adjustment, and expiry export.
- **Manager/owner:** verify users, business profile, printer, backup health, GST/IRN queues, reports, day closure, and year-end controls.
- **Accountant/CA:** verify purchase/sales registers, GST Filing, 2B reconciliation, CA Dashboard, reports, journal-voucher approval, and export packs.

### 2.1 Sign in safely

1. Start CredaERP from the desktop shortcut/application launcher.
2. Confirm the login page shows the database and system health indicators.
3. Enter **USERNAME** and **PASSWORD**, then click **SIGN IN →** (or press Enter).
4. If Caps Lock is on, the login page displays **Caps Lock is ON**; turn it off before retrying.
5. Do not repeatedly guess a password. Failed attempts can trigger a temporary account lockout. Wait for the displayed lockout period or ask an Administrator to help.
6. Use **Forgot password?** to open the reset instructions. Password resets are administrator/support operations; never share a password in chat or by email.

### 2.2 Configure the business profile

1. Click **System Settings** in the sidebar.
2. Open **Business Profile**.
3. Enter and verify the business name, GSTIN, address, and drug/license details. These values appear on invoices and reports.
4. Save the profile and verify the receipt/invoice preview before billing.

### 2.3 Create staff accounts and roles

1. Open **System Settings** → **User Management**.
2. Click **Add New**.
3. Enter **Username**, **Password**, and **Full Name**.
4. Select the least-privileged appropriate role: **ADMIN**, **MANAGER**, **PHARMACIST**, **CASHIER**, or **STAFF**.
5. Leave **Active** selected for a current employee, then click **Save User**.
6. Test the new login. When an employee leaves, edit the account and clear **Active** rather than sharing or deleting another employee’s account.

Typical access expectations are: Cashiers use POS and routine customer work; Pharmacists additionally handle prescription/clinical details; Managers handle stock, procurement, reports, and closures; Administrators handle users, settings, financial controls, and recovery. The application’s permission checks are authoritative, so the visible screens can vary by role.

### 2.4 Configure the printer before the first sale

1. Open **System Settings** → **Printer Settings**.
2. Select the **Default Printer**; click the refresh button if it is not listed.
3. Choose **Paper Size**, **Page Orientation**, and either **Thermal Printer (Roll)** or **Standard Printer (A4/Letter)**.
4. Set a readable **Base Font Size**. The screen recommends 9–12px for thermal and 11–14px for A4.
5. Select the receipt options needed by the business: logo, GST summary, drug license, and prescribing doctor.
6. Enter the **Receipt Footer Template** if required.
7. Click **Preview Print**, correct the layout, then click **Save Configuration**.

### 2.5 Configure master data

1. Open **Inventory** and select the **⚙️ Setup** tab.
2. Create or verify **Tax Setup**, **Brand Setup**, **Unit Setup**, **Category Setup**, **Sub Category**, **Manufacturer**, **Doctor Setup**, **Rack Setup**, **Group Setup**, **Schedule Setup**, **Item Setup**, and **Content Setup** as applicable.
3. Add an item from **Inventory** → **Inventory List** → **Add Item**. At minimum verify the item name, barcode, generic, HSN, manufacturer, category, unit/pack size, MRP, selling rate, reorder minimum, rack, and medicine schedule.
4. Mark prescription-controlled items correctly. A wrong schedule or HSN can affect checkout controls, registers, tax, and invoice output.
5. Use **Export** to keep a reference copy of the item master. Use **Import** only with a prepared CSV and verify the result afterward.

### 2.6 Load opening stock

Use this screen only for opening stock or non-vendor inward stock. Normal supplier invoices must be entered through **Procurement**.

1. Open **Inventory** → **📈 Stock** → **Opening Stock / Import**.
2. For one item, use **Single Item Entry**: search by name or barcode, confirm the selected item, enter **Batch Number**, **Expiry (MM/YY)**, **Quantity**, **Purchase Rate**, **MRP**, and **Selling Rate**.
3. Click **Save Opening Stock**.
4. For multiple items, use **Bulk CSV Import** → **Select CSV File**. The column order is `ItemCode/Barcode, BatchNo, Expiry (MM/YY), Quantity, PurchaseRate, MRP, SellingRate`.
5. Click **Start Opening Stock Import** and review the completion message and inventory quantities.

## 3. Daily operating routine

1. Sign in with your own account and confirm the correct environment. The header normally shows **Environment: Production**. If it shows **Training Sandbox**, switch back only after confirming you are not entering live transactions.
2. Check the Dashboard cards for stock, today’s sales, purchases, near-expiry items, customers, and vendors.
3. Start or verify the till shift in **Day Closure (EOD)** before billing. If the POS says a shift is required, follow the prompt to start one with the opening float.
4. Perform sales, receipts, purchases, returns, and stock work using the sections below.
5. At the end of the shift, reconcile and submit **Day Closure**. Do not leave the till open overnight.
6. Log out with **Logout** or **Ctrl+L** when changing operators.

**Daily handoff checkpoint:** the incoming operator should be able to see the correct environment, identify the active shift, find the last closure, and confirm the first invoice number of the day. If any of these cannot be confirmed, stop and ask the manager before billing.

## 4. POS billing

### 4.1 Standard sale

1. Click **POS Terminal** or press **F1**.
2. Confirm the **Create Invoice** view is open.
3. In **Scan Barcode or Type Medicine Name**, scan the barcode or type the medicine name. Select the correct result and batch; verify the displayed batch, expiry, rack, quantity, MRP, discount, tax, and net amount.
4. Click **Select Customer**. Search and select an existing customer, or create the customer from **Customers** first. The POS displays **Customer Not Selected** until a customer is selected; customer selection is mandatory before saving.
5. If the medicine needs a doctor, enter the **Prescribing Doctor** field and complete the required prescription/patient details shown by the application.
6. Check the customer location and the displayed tax type (**INTRA-STATE** or inter-state tax). Do not manually override a tax result without confirming the customer/business master data.
7. If applicable, enter the **CASH DISC (₹)**, redeem loyalty points with **Redeem**, or enter a valid **Redeem Credit Note #** and click **APPLY**.
8. Select **CASH**, **CARD**, **UPI**, or **CREDIT**. For cash, enter **Cash received** and verify **Change due**.
9. For more than one payment method, click **SPLIT TENDER**, enter each amount, and verify the **Tender Plan/payment summary** equals the amount payable.
10. Review the payable amount and click **SAVE & PRINT**. Confirm the invoice number and printed/PDF output before handing over the medicine.

Keyboard shortcuts on POS: **Alt+H = HOLD BILL**, **Alt+R = RESUME HOLD**, **F12 = SAVE**.

### 4.2 Hold and resume a bill

1. Add the items already discussed with the customer.
2. Click **HOLD BILL** when the customer is not ready to complete payment. Confirm the message if shown; the cart should clear.
3. Click **RESUME HOLD** and select the correct held bill from the **Held Bills** list.
4. Click the resume confirmation button, verify the customer and items, then continue payment and **SAVE & PRINT**.

### 4.3 Credit sale and customer collection

1. Select the customer and add the items.
2. Select **CREDIT** and click **SAVE & PRINT**.
3. Note the invoice number and outstanding balance shown for the customer.
4. Later open **Customers**, search by name/phone, select the customer, and choose **Receive Customer Payment**.
5. Select the customer and invoice, enter the amount, choose the payment mode, and click **Confirm Receipt**.
6. Confirm the success message and verify the invoice/customer balance is reduced. Keep the receipt/payment reference with the day’s records.

### 4.4 Controlled medicines and warnings

When the item’s schedule requires it, stop and provide every field requested by the screen. Verify the prescribing doctor, patient name, address, mobile number, and registration/prescription details before saving. Do not bypass a prescription warning or substitute a generic customer record. The sale is recorded in the relevant controlled-drug register only after the invoice is saved.

Expired or unavailable stock must not be sold. If the wrong batch appears, cancel the line and correct the batch/stock master; do not create a fake batch.

### 4.5 Sales return, credit note, and exchange

**Return / credit note**

1. Open POS invoice history (the **📜 Invoice History** tab) or open the return action from the invoice list.
2. Search by invoice number and select the original invoice.
3. Select the original item, click **Add**/the arrow to place it in **Items to Return**, and remove any accidental line.
4. Enter **Return Reason**, choose the refund mode, and verify **Return Total**.
5. Click **Process Return**. Store the generated credit note/return number and the status shown (for example, **Available**).

**Redeem a credit note**

1. Start a new POS invoice for the same customer.
2. Add the new items, enter the credit note number in **Redeem Credit Note #**, and click **APPLY**.
3. Verify the available and applied amounts, then complete the balance by cash/card/UPI/credit if required.
4. Save the invoice. A partially used credit note may produce a new carry-forward credit note; record that number.

**Retail exchange**

1. From POS, click **EXCHANGE (RETAIL)**.
2. Search the old invoice and move the returned items to **Items Returning**.
3. Search and add the replacement items under **New Items (Exchange)**.
4. Compare **Return Value**, **New Value**, and **Collect**. Click **Complete Exchange** only after the customer and quantities are correct.

## 5. Customers, orders, and loyalty

### 5.1 Customer/patient master

1. Open **Customers** and click **NEW PATIENT**.
2. Enter the customer/patient name, contact number, address, email, GSTIN or other requested details, and doctor information when applicable.
3. Save, then search the new record to confirm it appears in the table.
4. Use the table actions to edit, view credit, receive a payment, or export the customer list. Search accepts name, phone, email, or ID.

### 5.2 Advance order

1. Open **Advance Orders** and click **＋ New Advance Order**.
2. Select or create the customer, add requested medicines, and enter required-by date, notes, and advance payment if requested.
3. Save the order and give the customer the order number.
4. Use **All Orders**, **Pending**, **Procurement**, and **Ready for Pickup** to track status.
5. Search by customer name, phone, or order number. When stock is ready, open the order, complete fulfillment/collection through POS, and confirm the status becomes ready/completed.

### 5.3 Loyalty

An Administrator can open **System Settings** → **Loyalty Program** to configure earning and redemption rules. In POS, review **Points** and use **Redeem** only after the customer confirms the deduction. Verify the deduction in the invoice totals.

## 6. Procurement and vendors

### 6.1 Add a vendor

1. Open **Vendors** or **Procurement** → **Vendors** → **Vendor Master**.
2. Click the new/add action, enter supplier name, contact, address, GSTIN, and payment terms, and save.
3. Reopen/search the vendor before entering an invoice.

### 6.2 Enter a supplier invoice

1. Open **Procurement** → **Purchase Entry** and click **➕ New Purchase**.
2. Select the vendor. Use **+ NEW VENDOR** if the supplier does not exist.
3. Enter the supplier invoice number and purchase details. If using the optional **Smart Procurement Scan**, review every extracted value before saving.
4. Search an item, then enter **Batch**, **Expiry (MM/YY)**, **Net Qty**, **MRP**, discount, **Net Rate (incl. GST)**, free quantity, and tax percentages. Verify the item before clicking **ADD TO INVOICE**.
5. Use CGST/SGST for an intra-state purchase and IGST for an inter-state purchase; the application disables the non-applicable tax inputs according to the purchase type.
6. Repeat for all lines. Review **SUBTOTAL (BASE)**, **TAX AMOUNT**, discount, other charges and its audit reason, round off, and **NET PAYABLE**.
7. Enter the amount paid if the vendor is only partially settled; verify the displayed balance due.
8. Click **SAVE PURCHASE** and confirm stock and payable balances.

**Important:** MRP is inclusive of GST in the purchase screen. The green net rate is the amount paid to the vendor; the purchase rate is the ex-GST base used for GST calculation. If an HSN warning appears, correct the item master or consciously confirm only after reviewing the invoice.

### 6.3 Purchase orders, returns, and payments

1. In **Procurement**, open **Orders & Returns**.
2. Use **Purchase Order** for planned procurement, **Purchase Return** to send received stock back, and **Debit Note** for the supplier adjustment.
3. Select the original purchase/batch where required, enter the reason and reference, review quantities and value, then save/process.
4. Use **Registers** → **Purchase Invoice Register**, **Return Register**, or **Purchase Register** to verify the result.
5. Use **Vendors** → **Vendor Payment** to record a settlement. Select the vendor and payable/invoice, enter amount and mode, save, and verify the balance.

### 6.4 Expiry return to vendor

1. Open **Inventory** → **Stock** → **Expiry Issue**.
2. Set the **Expiring Within** filter and refresh data.
3. Select the batches to return. Choose **Vendor / Supplier**, enter **Credit Note / DN Number**, and enter **Remarks / Notes**.
4. Click **Process Selected Returns**. Selected quantities are deducted from active stock, so verify the selection carefully first.

## 7. Inventory control

### 7.1 Search, edit, import, and print

1. Open **Inventory** → **📦 Inventory List**.
2. Search by item name, barcode, or generic; filter by category or **Stock Status**.
3. Use row **Actions** to edit an item. Use **Import** for a prepared item CSV, **Export** for a backup/reference copy, **Refresh** after a change, and **Print Barcodes** after verifying the selected items.
4. Check quantity, minimum/reorder level, rack, MRP, HSN, and batch information before billing.

### 7.2 Physical stock adjustment

1. Open **Inventory** → **Stock** → **Stock Adjustment**.
2. Search the item. Review **System Qty**, then double-click **Physical Qty** and enter the actual count.
3. Enter **Reason / Narrative** such as Damage, Donation, or Found. Add **Reference Number** if available.
4. Review every difference and click **Save All Adjustments**. This is an auditable stock correction; do not use it to hide a sale or purchase error.

### 7.3 Expiry and shortage reports

1. Open **Inventory** → **Expiry Register** for a date-range batch report. Choose **From** and **To**, click **Generate Report**, and use **Export to CSV** if needed.
2. Open **Expiry Report** for the current batch status and value summary; use **Export to CSV**.
3. Open **Shortage** to review missing/short stock and follow the screen’s reconciliation actions.

## 8. GST, e-invoice, accounting, and CA handoff

### 8.1 GST Filing workspace

1. Open **GST Filing** and select the tax period.
2. Review the dashboard cards for outward supplies (GSTR-1), inward supplies/ITC, and net tax liability (GSTR-3B).
3. Use the tabs/actions shown for GSTR-1, GSTR-3B, HSN summary, filing evidence, and period close. If required, use **Set Opening ITC** only with the accountant’s approved opening balance.
4. Reconcile the application figures with the GST portal/2B documents. Resolve diagnostics before closing the period.
5. Export the required filing/offline pack, hand it to the CA/GST practitioner, and retain the filed acknowledgement. CredaERP prepares data; it does not replace statutory professional review or portal filing responsibility.

### 8.2 CA Dashboard and reports

1. Open **CA Dashboard**, select a period, and click **Refresh**.
2. Review Total Sales, Total Purchase, Output Tax Liability, ITC Available, ITC Reversed, Net GST Payable, the GST Summary table, and Diagnostic Alerts.
3. Use **Run GST Health Check**, **Open GSTR-1**, **Open GSTR-3B**, and **Run 2B Reconciliation** as directed by the accountant. Use **Export** to share the reviewed pack.

In **Reports & Analytics**, choose a report from **Select Report…**, set **FROM** and **TO**, click **GENERATE**, and inspect the record count and period shown. Use **Export** or **Print**. The GST compliance workspace includes actions for GSTR-1, 2B reconciliation, IMS, 3B tie-out, HSN summary, tax integrity, period overview, offline-tool pack, portal upload pack, and accountant pack. Import actions are for GSTR-2B/IMS JSON and filed/amendment CSV evidence; confirm the file period before importing.

### 8.3 E-Invoice (IRN)

1. Open **E-Invoice (IRN)**.
2. Click **Refresh** and filter/search by invoice number, customer, or IRN status.
3. Review the table’s invoice, amount, IRN status, acknowledgement number, retries, and actions.
4. Click **Process Queue** for pending eligible invoices. Use **Retry All Failed** only after correcting the cause and checking connectivity/configuration.
5. Confirm the IRN status and acknowledgement number. Do not tell a customer that an IRN exists based only on a queued row.

### 8.4 Journal Voucher

Use this for approved non-routine accounting adjustments—not for ordinary sales, purchases, returns, or payments that the application already posts.

1. Open **Journal Voucher**.
2. Choose the **Voucher Date**, enter a clear narration, and click **+ Add Entry Line**.
3. Enter a valid GL account code and an amount in either **Debit (Dr)** or **Credit (Cr)** for each line, never both.
4. Confirm **Total Debit = Total Credit**. The post button remains disabled and/or the screen warns while unbalanced.
5. Correct any invalid account-code warning, then click **Post Manual Journal**. Save the voucher reference with the supporting document.

Examples include approved ITC reversal on expired/damaged stock, RCM, month-end set-off, and correcting a wrong ledger. Obtain CA approval before posting a statutory adjustment.

## 8.5 Insights and assistant screens

### Business Assistant

1. Click **Business Assistant** in the sidebar, or click the floating chat button at the bottom-right of the application.
2. Ask a concise business question using the period and subject, for example: “Show sales and returns for this month” or “Which batches are near expiry?”
3. Treat the response as a navigation and review aid. Verify important amounts in the relevant register/report before making a financial, tax, or stock decision.
4. Do not enter passwords, payment credentials, prescription details, or unnecessary personal information in the chat.

### Clinical Analytics

1. Open **Clinical Analytics**.
2. Select the available period/filter and review the patient/prescription/medicine analytics shown.
3. Use this screen for operational review only. Restrict access to authorized staff, avoid exporting more patient information than required, and verify clinical decisions with a qualified pharmacist/doctor.

### Stock Forecasting

1. Open **Stock Forecasting**.
2. Review the forecast, low-stock/reorder signals, and the items contributing to the recommendation.
3. Use the result to plan a Purchase Order; confirm current **Inventory** quantity, expiry, supplier, and cash/credit terms before ordering. A forecast is not a purchase approval.

### Install Mobile App

1. Click **Install Mobile App** in the sidebar.
2. Follow the displayed download/install instructions and use only the official link or QR code shown by the application.
3. Sign in with the user account assigned to you. If the mobile screen does not show the expected business/environment, stop and contact the Administrator; do not reuse another person’s credentials.

## 9. Shift/day closure

### 9.1 Start a shift

1. Open **Day Closure (EOD)**.
2. If prompted to start a shift, enter the **Opening Cash (Float)** or use **Last** only after verifying the amount.
3. Confirm the displayed amount and click the start action. Transactions are enabled only after the shift starts.

### 9.2 Close a shift

1. Stop new billing and count the physical drawer. Include the opening float and account for refunds/partial payments.
2. Open **Day Closure (EOD)** and click **Refresh Totals**.
3. Compare **System Cash**, **System UPI**, **System Card**, and **EXPECTED TOTAL** with the cash drawer, EDC settlement, and UPI batch totals.
4. Enter **Actual Cash Counted in Drawer (Rs)**; use **Denominations** if helpful. Enter **Actual Card (EDC Total)** and **Actual UPI (Batch Total)**.
5. Review **Cash Short/Excess**. If there is any difference, enter the reason in **Closure Notes / Discrepancy Reason**; the application requires a reason before submission.
6. Review the sales, returns/refunds, GST, gross profit, receivables, and payables summary.
7. Click **Submit Day Closure**, confirm the finalization prompt, and wait for **Shift closed successfully**.

Day closure is a strict audit event. The screen warns that it cannot be edited or rolled back. Do not submit until cash and digital totals are checked. If there are unposted accounting entries, read the warning and resolve/approve them before continuing.

## 10. Financial year end

1. Open **Financial Year End** and select the financial-year range.
2. Run the pre-flight checks. Resolve every **FAIL** item (open shifts, unposted entries, unfiled GST, or other displayed blockers); **Finalize & Close Financial Year** stays disabled while blockers remain.
3. Before closing, export or review **Closing Stock Report**, **Trading Account**, and **GSTR-9 Summary** as needed.
4. Click **Finalize & Close Financial Year** only after the owner/CA approves, then confirm.
5. Use the history table to retain the closure record. **Reopen Selected Year** is Admin Only, is logged as a critical event, and must be used only with documented approval.
6. Stock carries forward; year-end closure takes an audit snapshot and does not delete or reset live stock.

## 11. Training, backups, and diagnostics

### 11.1 Training Mode

1. Click **Training Mode** in the header.
2. Confirm the switch and verify **TRAINING SANDBOX** and **Environment: Training Sandbox** are visible.
3. Practice sales, holds, returns, and payments there.
4. Toggle Training Mode off, confirm, and verify **Environment: Production** before entering a real transaction. Never assume the environment from memory.

### 11.2 Backup and restore

Open **System Settings** → **Backup & Restore** to view/configure the available backup and maintenance functions. Follow the organization’s backup SOP, keep backups in a protected location, and test restoration with an Administrator. Do not edit database files manually. A backup is not confirmed until the screen/log reports success and the file is present in the approved backup location.

### 11.3 Diagnostics and support handoff

1. Open **Diagnostics** when the system reports a database, printer, sync, or service problem.
2. Open **Health & Diagnostics** and click **Refresh Status**. Check **Application Health Status**, **Database Status**, and **Backup Health**.
3. Click **Export Health Report** and retain the generated file.
4. Open **Support & Logs**, choose a **Log Range**, and click **Export Support Bundle**. This creates a ZIP with diagnostics, filtered logs, and configuration details for support.
5. Record the exact screen, invoice/order number, date/time, user, warning text, and whether the issue affects one workstation or all workstations.
6. Do not click **🔐 Rehash DR Checkpoints** unless you are an Administrator and an authorized database change specifically requires it. Rehashing is not a normal repair step.
7. Do not retry a financial save repeatedly after an unknown error. First check whether the invoice/purchase/return already exists in its history/register.
8. Provide support the exported evidence and exact warning; never send passwords, database credentials, or customer medical data unnecessarily. If remote assistance is approved, keep AnyDesk or RustDesk open with its ID ready.

### 11.4 Safe correction rules

- **Wrong master data before saving:** cancel/clear the form, correct the item/customer/vendor master, and reload the record.
- **Wrong quantity or batch after saving:** use the relevant return, purchase return, or approved Stock Adjustment flow. Never edit database files or delete a financial row manually.
- **Wrong payment mode or amount:** do not create a balancing fake sale. Ask the manager/accountant to follow the approved correction flow and retain the original reference.
- **Duplicate-looking record:** search the register by invoice/order/reference number and timestamp before creating anything else.
- **Unknown warning:** capture the exact text and screen, then use the triage section below. Similar-looking warnings can have different causes.

## 12. Common warnings and what to do

| Warning/symptom | Correct response |
|---|---|
| “Customer selection is mandatory before saving” | Click **Select Customer**, choose/create the customer, then review the invoice again. |
| Shift/till required or open-shift warning | Open **Day Closure (EOD)**, start the shift with the verified opening float, then return to POS. |
| Expired/unavailable batch | Do not override. Select a valid batch or correct stock through Procurement/Stock Adjustment. |
| Prescription/doctor details requested | Stop checkout, collect and verify the required regulatory details, then continue. |
| Unbalanced voucher | Recheck every Dr/Cr line until Total Debit equals Total Credit. |
| Cash short/excess | Count again, compare payment reports, and enter a truthful closure note. |
| Year-end button disabled / FAIL status | Open the failed check’s cause, resolve it, refresh the pre-flight check, and obtain approval. |
| IRN failed or queued | Review invoice/customer/GST data and configuration, refresh/process the queue, and retry only after correcting the cause. |
| Permission denied | Ask an Administrator/Manager with the required permission; do not share credentials. |
| Login locked | Wait for the lockout countdown or follow the administrator password-reset process. |
| Printer not found | Open **System Settings** → **Printer Settings**, refresh printers, select the correct device, preview, and save. |
| Duplicate-looking save after a timeout | Search the relevant invoice/purchase/return register before retrying. |

## 13. Issue triage decision tree

Use this sequence in order. It is designed to prevent duplicate transactions and unsafe data changes.

### 13.1 The application does not open or login fails

1. Is the application window open? If no, restart the application once and check whether the operating system reports a database/runtime problem.
2. Is **Database** healthy on the login page? If no, do not keep retrying credentials; an Administrator should inspect **Diagnostics**.
3. Is Caps Lock on? Turn it off and retry once.
4. Is the account locked? Wait for the displayed countdown or use the administrator password-reset process.
5. Does another authorized user also fail? Record the time and exact message and export diagnostics after login is restored.

### 13.2 A transaction will not save

1. Read the entire warning and note the screen.
2. Check the environment label: **Production** for a real transaction, **Training Sandbox** for practice.
3. Check required context: active shift, selected customer, valid item/batch, payment mode, prescription details, and non-negative quantities.
4. Check that the total/payment/tender plan is mathematically complete.
5. If the save timed out or the application became busy, wait for it to return, then search the history/register by reference before clicking save again.
6. If no record exists, correct the displayed validation problem and retry once. If it still fails, export a health report/support bundle.

### 13.3 The stock number is wrong

1. Search the item by barcode and name and inspect the batch and expiry—not just the item total.
2. Compare the quantity against the latest purchase, sale, return, expiry issue, and adjustment records.
3. If a transaction is missing, check the relevant register and refresh the screen.
4. If the physical count is different, use **Stock Adjustment** with a truthful reason and reference.
5. If the wrong batch/expiry/master is involved, stop billing that item and ask the stock manager to correct the master through the approved flow.

### 13.4 The amount, tax, or payment is wrong

1. Check the customer/vendor state, GSTIN, item HSN, tax setup, discount, and whether the price is GST-inclusive.
2. Check whether the sale is intra-state/inter-state and whether the payment is split or credit.
3. For a saved sale, use the return/credit-note/exchange process where applicable; do not overwrite the original invoice.
4. For a saved purchase, use Purchase Return/Debit Note or the accountant-approved correction process.
5. For a ledger-only adjustment, obtain approval and use Journal Voucher with balanced Dr/Cr lines.
6. If the period is closed, do not bypass the lock. Escalate with the original document number and supporting evidence.

### 13.5 Printing, IRN, or report output is missing

1. **Printing:** open Printer Settings, refresh the printer list, verify paper/orientation/type, use **Preview Print**, save, and try one controlled reprint.
2. **IRN:** open E-Invoice (IRN), refresh, inspect status/retries, correct invoice/GST data, then process/retry the queue once.
3. **Report:** confirm the selected period and FROM/TO dates, click **GENERATE**, and verify the record count before exporting.
4. If the output is still wrong, keep the invoice/report/IRN number and export diagnostics. Do not recreate a transaction merely to obtain a print/report.

### 13.6 Permission or “button missing”

1. Confirm that you are signed in with your own intended role.
2. Check whether the button is disabled because a row, period, customer, vendor, or item must first be selected.
3. If the screen is absent or access is denied, ask a Manager/Administrator to check the user’s active status and permission. Do not use another person’s login.

## 14. Support handoff pack

Only escalate after the relevant triage steps are complete, except for suspected data loss, security incidents, or a blocked production operation. Send:

- application version and operating system from **Diagnostics**;
- exact screen and button being used;
- exact warning text or a screenshot with private data masked;
- user role (never the password), date/time, environment, and workstation;
- invoice/order/purchase/return/IRN/reference number;
- what was expected, what actually happened, and whether the record appears in history;
- **Export Health Report** and, when requested, the **Export Support Bundle**;
- the last successful action and the first failed action.

Do not send database credentials, passwords, full customer lists, prescription scans, or an unredacted support bundle to an unapproved recipient.

## 15. Owner’s control checklist

### Daily

- Verify the correct **Production** environment and active shift.
- Review near-expiry stock and critical shortages.
- Check sales/payment totals and credit balances.
- Submit and retain Day Closure with explanations for variances.

### Weekly

- Review stock adjustments, returns, expiry processing, vendor/customer balances, and audit logs.
- Export key reports and verify backups.
- Review failed/queued e-invoices and unresolved GST diagnostics.

### Monthly / filing period

- Reconcile sales and purchase registers with bank/UPI/card settlement and supplier records.
- Review GSTR-1, GSTR-3B, HSN, ITC/2B, and CA Dashboard figures with the CA.
- Export the accountant/portal/offline pack and retain filed evidence.

### Before year end

- Close open shifts and post/resolve approved entries.
- Resolve all financial-year pre-flight failures.
- Obtain owner/CA approval before finalizing or reopening a year.

## 16. Glossary and responsibility note

### Glossary

- **Batch:** a stock lot with its own batch number, expiry, quantity, rate, and MRP.
- **FEFO/FIFO:** the stock-selection rules used to prefer earlier expiry/older stock where configured; always verify the batch shown on the invoice.
- **ITC:** input tax credit arising from eligible purchases; the CA must approve eligibility and reversals.
- **IRN:** the invoice reference number generated through the e-invoice workflow for eligible invoices.
- **Tender:** a payment method or a component of a split payment.
- **Credit note:** a return value that can be refunded or applied to a later eligible sale according to the workflow.
- **Day closure:** the irreversible audit event that reconciles a shift’s sales and payment totals.
- **Financial-year closure:** the controlled audit snapshot/lock for a financial year; it is separate from daily shift closure.

## 16.1 Responsibility and compliance note

CredaERP automates billing, stock, tax calculations, registers, ledger entries, and audit evidence according to the configured data and current application rules. Staff remain responsible for entering correct item, batch, customer, supplier, payment, prescription, and tax information. Statutory GST filing, controlled-drug compliance, accounting judgments, and legal review must be approved by the business owner and qualified CA/GST or pharmacy professionals where required.

When the UI changes, update this manual from the exact labels and behavior in the corresponding screen before issuing a new version.
