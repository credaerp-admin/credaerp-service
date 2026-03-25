# 🏥 ArogyaPOS: Complete Pharmacy User Guide & Troubleshooting Manual

<div align="center">
  <p><b>Your comprehensive operational guide to Smarter Billing, Automated Purchasing, and Total Compliance.</b></p>
  <i>Designed for Pharmacy Owners, Pharmacists, Cashiers, and Store Managers.</i>
</div>

---

> [!TIP]
> **New to ArogyaPOS?** We highly recommend reading the **[First-Time Setup](#first-time-setup-before-go-live)** section before you begin billing. If you are training new staff, ensure they use **Training Mode** to practice without affecting live financial data!

---

## 📑 Table of Contents
1. [First-Time Setup (Before Go-Live)](#1-first-time-setup-before-go-live)
2. [Daily Opening Routine](#2-daily-opening-routine)
3. [POS Terminal: Sales & Billing](#3-pos-terminal-sales--billing)
4. [Inventory & Stock Management](#4-inventory--stock-management)
5. [Purchase & Vendor Operations](#5-purchase--vendor-operations)
6. [Reports & Compliance](#6-reports--compliance)
7. [🛠️ Master Troubleshooting & FAQ](#7-️-master-troubleshooting--faq)

---

## 1. First-Time Setup (Before Go-Live)

Ensure these steps are completed by the **Pharmacy Owner or Admin** before the first customer walk-in.

<details>
<summary><b>🏢 1. Company Profile & Tax Setup</b></summary>
<br>

1. Go to **Settings > Pharmacy Profile**.
2. Fill in your exact Pharmacy Name, Address, GST Details, and Drug License Numbers. This information will print on every invoice.
3. Go to **Inventory > Setup > Tax Setup**. Create the GST slabs you use (e.g., 0%, 5%, 12%). Avoid creating duplicates.
</details>

<details>
<summary><b>🖨️ 2. Printer Configuration</b></summary>
<br>

1. Go to **Settings > Printer Settings**.
2. Select your installed Thermal or A4 printer from the dropdown. 
3. Choose the correct **Paper Format**.
4. Click **Test Print**. 
> [!IMPORTANT]  
> If the test print is misaligned, ensure your Windows Printer Margins are set to "None" or "Minimal" in the Control Panel before adjusting ArogyaPOS settings.
</details>

<details>
<summary><b>👥 3. User Management & Training Mode</b></summary>
<br>

1. Go to **Settings > User Management** to create individual accounts for your Cashiers and Pharmacists.
2. **Never share the Admin password.**
3. **Training Mode:** Found at the top right of the main screen. Turn this ON to let new cashiers practice making bills and returns. *None of the data in Training Mode affects your real sales or stock.*
</details>

---

## 2. Daily Opening Routine

Run through this 5-minute checklist every single morning.

- [ ] **Login & Dashboard Check:** Ensure the date/time is correct.
- [ ] **Printer Check:** Ensure the printer is turned on and paper is loaded.
- [ ] **Expiry Monitor:** Check the Dashboard for items turning red (expiring within 30-90 days). Move these to the front of the shelf or initiate a vendor return.
- [ ] **Shortage Queue Check:** See what items fell below safety stock yesterday so you know what to order today.

---

## 3. POS Terminal: Sales & Billing

The fastest module in the system. Use keyboard shortcuts wherever possible.

<details>
<summary><b>💵 Normal Walk-In / Cash Sale</b></summary>
<br>

1. Open **POS Terminal**.
2. Scan the barcode, or type the medicine name.
3. Verify the **Batch** and **Expiry** on screen match the physical strip in your hand.
4. Keep payment mode as `Cash`. Press **Save / Print**.
</details>

<details>
<summary><b>💳 Split-Tender Payments (Cash + UPI + Card)</b></summary>
<br>

If a customer pays Rs. 500 in Cash and Rs. 750 via UPI:
1. Add items normally.
2. Click **Split Payment** at the bottom.
3. Enter `500` in the Cash row, and `750` in the UPI row. 
4. The system will perfectly track both ledgers. Press **Save**.
</details>

<details>
<summary><b>⏸️ Hold & Resume Bill (Queue Management)</b></summary>
<br>

If a customer forgets their wallet and you have a queue behind them:
1. Click **Hold Bill**.
2. Serve the next 5 patients normally.
3. When the first customer returns, click **Resume Bill**, select their cart, and finish the transaction without rescanning anything.
</details>

<details>
<summary><b>🔄 Processing a Customer Return</b></summary>
<br>

1. Open **POS > Return Invoice**.
2. Search for the original Invoice Number.
3. Select the exact items and quantity being returned. Ensure you enter a valid Return Reason.
4. The system will automatically restore the stock and issue a **Credit Note**. The customer can use this Credit Note number on their next visit.
> [!WARNING]  
> Never use "Stock Adjustment" to process a customer return. Always use the Return Invoice flow so your financial accounts balance properly.
</details>

---

## 4. Inventory & Stock Management

<details>
<summary><b>📦 Adding New Medicines</b></summary>
<br>

1. Go to **Inventory > Inventory List > Add Medicine**.
2. Enter the Item Name, HSN code, Tax Slab, and **Reorder Level** (Safety Stock). 
3. *Note: You do not add quantity here. Quantity is added via Purchase Entry.*
</details>

<details>
<summary><b>🚨 Handling Shortages & Expiries</b></summary>
<br>

- **Shortages:** ArogyaPOS automatically detects when stock falls below your defined Reorder Level. You can view these in **Inventory > Shortage**.
- **Expiries:** Use the **Expiry Register** to view batches expiring soon. You should run the **Expiry Issue** workflow to physically write-off destroyed stock so it can never be billed accidentally.
</details>

---

## 5. Purchase & Vendor Operations

<details>
<summary><b>📥 Receiving Vendor Purchases (Purchase Entry)</b></summary>
<br>

1. Go to **Purchase > Purchase Entry**.
2. Select the Vendor and enter their physical Invoice Number.
3. Scan/Search items. Enter the received **Batch, Expiry, Quantity, Purchase Rate, and MRP**.
4. Set the payment status. If you are taking it on credit, select `Pending`.
5. Click **Save**. *Your inventory is now instantly updated.*
</details>

<details>
<summary><b>🚀 Dynamic PO Generation from Shortages</b></summary>
<br>

Instead of writing stock orders on paper:
1. Go to **Inventory > Shortage**.
2. In the table, use the **Assign Vendor** dropdown on each row to pick which supplier you want to buy from. (e.g., assign 3 items to Vendor A, 2 items to Vendor B).
3. Click **Process/Order**.
4. ArogyaPOS will instantly generate and split these into separate Purchase Orders automatically!
</details>

<details>
<summary><b>💸 Settling Vendor Payments</b></summary>
<br>

1. Go to **Purchase > Vendors > Vendor Payment**.
2. Select the Vendor. You will see their total outstanding balance.
3. Enter the amount you are paying them today (via Cash, NEFT, Cheque, etc.).
4. This keeps your Supplier Ledgers 100% accurate.
</details>

---

## 6. Reports & Compliance

> [!NOTE]  
> All Registers (Sales, Purchase, Returns, Audit Logs) now feature a unified **Top-Bar Filter** for maximum table visibility. 

- **Day Book:** Run this at the end of every shift. Compare the Cash/UPI totals here against your physical cash drawer.
- **Schedule H1 / Narcotics Register:** Automatically generated based on your billing. Hand this directly to the Drug Inspector during audits.
- **Stock Valuation:** Run this at month-end to see the exact financial worth of your sitting inventory.

---

## 7. 🛠️ Master Troubleshooting & FAQ

Before calling support, please check this list. 90% of issues can be resolved instantly here.

### 🖨️ Printer & Hardware Issues

<details>
<summary><b>Q: My printer is cutting off the edges of the bill, or text is overlapping.</b></summary>
<br>

**Solution:** This is a Windows/OS configuration issue, not a software bug.
1. Open your computer's **Control Panel > Devices and Printers**.
2. Right-click your Thermal Printer -> **Printing Preferences**.
3. Ensure the paper size is set exactly to your roll size (e.g., 80mm or 3-inch).
4. Set all Margins to `0` or `None`.
5. Restart ArogyaPOS and try again.
</details>

<details>
<summary><b>Q: The application says "Printer Not Found" or nothing happens when I click Print.</b></summary>
<br>

**Solution:** 
1. Check the USB cable and ensure the printer is turned ON.
2. Go to **Settings > Printer Settings** inside ArogyaPOS. Click `Refresh Printers` and re-select your printer from the dropdown. 
3. Run a test print to confirm connection.
</details>

### 💻 Billing & Data Entry Issues

<details>
<summary><b>Q: I am trying to bill an item, but the system says "Out of Stock" even though I see it on the shelf.</b></summary>
<br>

**Solution:** Your physical stock and system stock have lost sync.
1. Did you process a Purchase Entry for the invoice it arrived on? If not, do that first.
2. If it was a return, did you use the `Sales Return` screen, or just put it on the shelf? 
3. **Quick Fix:** Go to **Inventory > Stock Adjustment**, select the exact batch, and add the missing quantity. Write "Physical count mismatch recovery" in the reason field.
</details>

<details>
<summary><b>Q: A customer returned a medicine, but my cash drawer is short at the end of the day.</b></summary>
<br>

**Solution:** You likely gave the customer Cash back, but forgot to record it in the system.
1. When doing a `Sales Return`, if you hand the customer physical cash, you must ensure the system records it as a Cash refund.
2. If you issue them a `Credit Note` instead, your cash drawer remains untouched, and they can use the note number on their next visit. Check your Returns Register to see how the return was posted.
</details>

<details>
<summary><b>Q: How do I change an MRP if the manufacturer changes it on a new batch?</b></summary>
<br>

**Solution:** 
You do **not** need to change the main Item Master. 
When you do the **Purchase Entry** for the new stock, simply type the new MRP for that specific Batch. ArogyaPOS tracks MRPs cleanly by Batch. If a customer brings an old batch it will scan at the old MRP, and the new batch will scan at the new MRP automatically.
</details>

### 🏦 Accounting & Balances

<details>
<summary><b>Q: My Vendor's outstanding balance seems terribly wrong.</b></summary>
<br>

**Solution:** You likely paid the vendor physical cash or NEFT but forgot to record it in the app.
1. Go to **Purchase > Vendors > Vendor Payment**. Look at the history.
2. Enter the missing payments correctly.
3. *Never* use Stock Adjustments or manual database edits to fix vendor balances. Always use the Payment screen or issue a `Debit Note` if the vendor short-supplied you.
</details>

<details>
<summary><b>Q: Customer is complaining their "Outstanding Dues" on the bill is incorrect, but they paid me last week!</b></summary>
<br>

**Solution:** You took their money but didn't log the receipt in the system.
1. Go to **POS > Customer Master**.
2. Search the customer and click **Receive Payment**.
3. Enter the amount they paid last week and date it correctly. Their outstanding balance will immediately fix itself, and you can print them a fresh receipt.
</details>

---

## 8. 🛡️ Disaster Recovery & Technical Support

ArogyaPOS is built to never lose your data, but hardware failures happen. Follow these steps to ensure you are 100% protected.

<details>
<summary><b>☁️ Zero-Cost Cloud Backups (Crucial Setup)</b></summary>
<br>

ArogyaPOS automatically creates a compressed backup of your entire pharmacy database every single day in the `ArogyaPOS/backups/` folder.
**To protect yourself from computer crashes or theft:**
1. Install **Google Drive for Desktop**.
2. Sign in with your pharmacy Gmail account.
3. Add the `ArogyaPOS/backups/` folder to sync automatically.
If your computer breaks, simply download your last backup from Google Drive onto a new computer!
</details>

<details>
<summary><b>🛠️ Using the Support & Diagnostics Hub</b></summary>
<br>

If you experience an unfixable bug and need to call Technical Support, do this first:
1. Click the **Support & Diagnostics** button on the left menu (under Settings).
2. Look at the **Database Status**. If it says "Connection Failed", PostgreSQL is turned off on your Windows services.
3. Click the blue **Export Logs to Desktop** button.
4. Email the newly created `.zip` file on your Desktop to technical support. This file tells our engineers exactly what went wrong.
</details>

---

<div align="center">
  <b>ArogyaPOS Advanced Support</b><br>
  <i>Always take a database backup manually from Settings before calling support for severe data recovery scenarios.</i>
</div>
