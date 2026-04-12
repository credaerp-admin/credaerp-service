# ArogyaPOS Master Certification Guide (Production Sign-Off)
***Version: Final/Vast Edition (Hardened)***

This document is the definitive, exhaustive manual test suite for QA and operational certification of the ArogyaPOS platform. It covers physical, operational, financial, and regulatory edge cases across all 60+ UI screens. 

**Prerequisites for Testing:**
- Fresh test database environment.
- At least two user accounts: 1 `ADMIN` and 1 `STAFF` / `CASHIER`.
- A thermal receipt printer or PDF printer configured.

---

## 🔐 Module 1: System Security & Access Control
**Objective**: Ensure role-based guardrails, audit trails, and forensic accountability.

### TC-SEC-01: Role-Based Authorization
1. **Action**: Login as `CASHIER` or `STAFF`.
2. **Action**: Attempt to open **Masters > User Management**, **Inventory > Setup > Tax Setup**, and **Masters > Database Settings**.
3. **Verify**: UI must block access (buttons hidden or "Access Denied" alerts).
4. **Action**: Login as `ADMIN`.
5. **Verify**: All restricted screens open successfully.

### TC-SEC-02: Forensic Audit Trail Integrity
1. **Action**: (As Admin) Go to **Inventory List**, edit any medicine, and change the MRP. Save.
2. **Action**: Delete an old Purchase Return entry (if system allows), or cancel a POS invoice.
3. **Action**: Navigate to **Masters > Audit Logs**.
4. **Verify**: Logs must capture the exact user, timestamp, table (`item`, `sales_invoice`), and a readable description of the "UPDATE" or "DELETE" action. Old values vs new values must be recorded.

### TC-SEC-03: License & Tenant Isolation
1. **Action**: Go to **Support & Diagnostics** or **Help > License Activation**.
2. **Verify**: License status must show "Active". Tenant ID must be structurally sound and mapped correctly across local DB tables.

---

## 🏛️ Module 2: The Master Data Foundation
**Objective**: Certify the integrity of core registry data and cross-module linkages.

### TC-MST-01: Complex Medicine Setup (Packs & Units)
1. **Action**: Go to **Inventory > Add Medicine**.
2. **Action**: Create "ArogyaTab". Category: Tablet. Rack: R-01. Generic: Paracetamol. 
3. **Action**: Set Unit Ratio: `10` (1 Strip = 10 Tablets). Set HSN code to `3004`.
4. **Verify**: When saving, ensure the system validates the Unit Ratio > 0.
5. **Verify**: The medicine appears in the Inventory List with standard metadata.

### TC-MST-02: Clinical Constraints (Schedule H1 / Narcotics)
1. **Action**: Create a medicine. Select **Schedule: H1** or **Schedule: X**.
2. **Verify**: The "Prescription Required" checkbox automatically becomes checked and disabled (cannot be unchecked).

### TC-MST-03: Financial Configurations
1. **Action**: Go to **Inventory > Tax Setup**. Try adding a tax slab with the same exact name and percentage as an existing one.
2. **Verify**: System rejects the duplicate.
3. **Action**: Go to **Masters > Loyalty Program**. Set points to "1 Point per ₹100", Value = "₹1 per Point", Min Redeem = "50 Points".

---

## 📦 Module 3: Inventory Lifecycle & Tracking
**Objective**: Certify stock accuracy, breakage reporting, and shortage algorithms.

### TC-INV-01: Opening Stock Import
1. **Action**: Go to **Inventory > Setup > Bulk Import**. Upload the CSV file.
2. **Verify**: Successful parsing. 
3. **Verify**: Invalid rows (missing mandatory fields like MRP or Batch) generate an exact error log in the UI. 

### TC-INV-02: Stock Adjustment (Breakage/Expiry) & Shortage Conversion
1. **Action**: Go to **Inventory > Setup > Stock Adjustment**.
2. **Action**: Find a batch with 100 stock. Adjust to 95. Select reason: "Breakage".
3. **Verify**: Inventory decreases to 95 immediately.
4. **Action**: Go to **Inventory > Setup > Shortage**. Manually add the item to Shortage list (Qty: 20).
5. **Action**: Convert Shortage to Purchase Order.
6. **Verify**: PO is generated for the exact Vendor mapped to that item.

### TC-INV-03: Expiry Intelligence
1. **Action**: Make a Purchase Entry for an item with an expiry date only 15 days from today.
2. **Action**: Go to **Inventory > Sub-Menu > Expiry Register/Monitoring**.
3. **Verify**: The batch appears highlighted (Orange/Red) indicating near expiry.

---

## 🛒 Module 4: Procurement Financials (Purchase Journey)
**Objective**: Certify exact supplier liabilities, multi-tax bills, and inward stock.

### TC-PUR-01: Multi-Slab & Fractional Vendor Invoice
1. **Action**: Go to **Procurement > Procurement Entry**. Select a Vendor.
2. **Action**: Add Item A (GST 12%, Qty 10 Strips, Free 1 Strip, Rate ₹100).
3. **Action**: Add Item B (GST 18%, Qty 5 Bottles, Rate ₹50, Discount 5%).
4. **Action**: Apply an overall Invoice Discount of ₹10.
5. **Verify**:
    - Taxable bases are scaled proportionally against the overall discount.
    - Final Net Amount calculations match exactly with manual math (allowing +/- ₹0.01 round-off).
6. **Action**: Set "Partial Payment" to ₹500 and Save.

### TC-PUR-02: Purchase Return (Debit Notes) & Reconciliation
1. **Action**: Go to **Procurement > Orders & Returns > Purchase Return**.
2. **Action**: Search the invoice from `TC-PUR-01`. Return 2 Strips of Item A.
3. **Action**: Add a "Damage Reason". System generates a Debit Note.
4. **Verify**: Stock of Item A decreases by 2 strips.
5. **Verify**: **Vendor Payment Screen** > Vendor Ledger. Total Liability must be: `Original Net - ₹500 Paid - Debit Note Value`.

---

## 🎯 Module 5: Point of Sale (Retail Operations)
**Objective**: Certify high-speed billing, clinical warnings, and payment ledgers.

### TC-POS-01: Sub-Unit (Loose) Dispensing
1. **Action**: Open POS. Select the "ArogyaTab" created in `TC-MST-01` (Strip of 10).
2. **Action**: Instead of 1 pack, sell **5 Loose Tablets**.
3. **Verify**: The amount calculated is exactly `(MRP / 10) * 5`.
4. **Verify**: Inventory shows fractional pack or converts base units. Remaining stock should reflect `-0.5` strips (or `-5` base units).

### TC-POS-02: Prescription & Narcotic Enforcement
1. **Action**: Add the **Schedule H1** drug to the bill.
2. **Verify**: A popup immediately demands the **Doctor Name**, **Registration No**, and **Patient Credentials**.
3. **Action**: Attempt to bypass/close the popup without details.
4. **Verify**: Bill cannot be saved/printed.

### TC-POS-03: Loyalty Point Journey
1. **Action**: Bill an existing customer for ₹6,000. 
2. **Verify**: Customer earns 60 Loyalty points (from `TC-MST-03`).
3. **Action**: Create a new bill for the same customer.
4. **Verify**: Points > 50 Minimum. Click "Redeem Points". Customer gets ₹60 discount. Ledger updates immediately.

### TC-POS-04: Split Tender, Hold & Resume
1. **Action**: Add 5 items to a bill. Click **Hold Bill**. Start a new bill.
2. **Verify**: Items clear. 
3. **Action**: Click **Resume Bill**, select the held bill.
4. **Verify**: All 5 items appear perfectly.
5. **Action**: Click **Split Payment**. Total ₹1000. Tender ₹200 Card, ₹800 Cash. Save.
6. **Verify**: Both modes distinct on printout.

---

## ⏳ Module 6: Advance Payments & Future Delivery
**Objective**: Verify Liability-to-Asset conversions block double-cash entry.

### TC-ADV-01: Deposit, Delivery, and Balance
1. **Action**: Go to **POS > Advance Orders**. Customer puts ₹500 deposit via UPI for a ₹2000 machine.
2. **Verify**: The shift "UPI Collection" shows +₹500.
3. **Action**: Next day/shift, go to POS. Select Customer. System flags "Apply Advance: ₹500". Add the ₹2000 item. 
4. **Verify**: Net Payable is exactly ₹1500. Tender it in Cash.
5. **Verify**: Today's "Cash Collection" shows +₹1500. Total revenue recognized correctly over the two shifts.

### TC-ADV-02: Overpaid Advance Refund
1. **Action**: Customer pays ₹500 advance. Final bill turns out to purely be ₹300.
2. **Verify**: Attempting to convert the bill triggers an auto-refund workflow or a warning to issue a ₹200 refund.

---

## 🔄 Module 7: Sales Returns & Credit Note Ledger
**Objective**: Prevent revenue leakage and certify stock reinstatement.

### TC-RET-01: Partial Return with Split Re-issue
1. **Action**: Customer returns 1 item worth ₹500 from an old ₹2000 invoice. 
2. **Action**: Choose **Refund Mode: Credit Note**. Save. (CN-001 generated for ₹500).
3. **Action**: Customer buys ₹300 items next week. Apply CN-001.
4. **Verify**: System warns: "Bill saved. Remaining credit of ₹200 re-issued as credit note CN-002".
5. **Action**: Verify **Credit Note History** screen -> CN-001 status is Redeemed. CN-002 is Available.

---

## 📅 Module 8: Accounts Receivable & Payable Settling
**Objective**: Certify the financial B2B/B2C clearing house.

### TC-FIN-01: Settling Vendor Multi-Invoices
1. **Action**: Go to **Procurement > Vendors > Vendor Payment**.
2. **Action**: Select a Vendor with 3 unpaid purchases.
3. **Action**: Make a bulk payment of ₹10,000 via NetBanking.
4. **Verify**: The ₹10,000 distributes allocation automatically across the oldest invoices first, marking them "Paid" or "Partial".

### TC-FIN-02: Settling Customer Account (Credit Sales)
1. **Action**: Do a POS sale and use **Refund Mode: Credit (Unpaid)**.
2. **Action**: Go to **POS > Customer Payment**. Select Customer.
3. **Verify**: The unpaid bill appears in the ledger. 
4. **Action**: Process a cash payment against the ledger. Balance becomes 0.

---

## 📊 Module 9: Forensic Reporting & Tax Reconciliation
**Objective**: Certify compliance reporting rules.

### TC-REP-01: The Trinity Match (Sales, GST, P&L)
1. **Action**: Run the **Detailed Sales Register** for today. Total = X.
2. **Action**: Run the **GST Summary Account** for today. Total Taxable + SGST + CGST = Y.
3. **Action**: Run the **Profit & Loss (Gross)** for today.
4. **Verify**: `X` must equal `Y`. And Profit must strictly be `(Total Sales - Cost of Goods Sold)`. COGS must utilize the exact batch purchase rate per invoice.

### TC-REP-02: Clinical Intelligence
1. **Action**: Run **Narcotics / Schedule H1 Register**.
2. **Verify**: Displays dispensed AT, Patient Details, Doctor Details, and accurate batch info per CDSCO compliance.

---

## 🌖 Module 10: Shift Handoff & Vault Closure
**Objective**: Certify the absolute lockdown parameters of Day Closure.

### TC-DAY-01: Physical vs System Reconciliation
1. **Action**: Check **Day Closure Summary** actively while shift is open.
2. **Verify**: Expected totals match the sum of transactions executed in TC-POS.
3. **Action**: "Actual Cash Counted" -> input a value ₹50 strictly *less* than expected.
4. **Verify**: UI shows "Shortage: ₹50" in Red. 
5. **Action**: Add remark "Drawer mismatch". Close Shift.
6. **Verify**: POS interface locks out absolutely. Any attempt to create an invoice must trigger a "Please Start a New Shift" blocker.

---

## 🖨️ Module 11: Print Formatting
**Objective**: Ensure physical and digital receipts are professional and legally compliant.

### TC-PRN-01: PDF and Thermal Symmetry
1. **Action**: Print a POS Invoice and a Purchase Debit Note.
2. **Verify**: 
    - Business Profile (Pharmacy Name, Address, DL No, FSSAI, GSTIN) appears in headers.
    - Expiry dates read universally (e.g. `05/27`).
    - Standard disclaimers printed at the footer.
    - Fractions (Loose quantities) do not break layout on 80mm thermal widths.

---

## 🏗️ Module 12: Bulk Data & Intelligence
**Objective**: Verify system performance during mass operations and data auto-fill accuracy.

### TC-BLK-01: CSV Import with Validation Errors
1. **Action**: Go to **Inventory > Setup > Bulk Import**.
2. **Action**: Upload a CSV where the "Price" column contains text instead of numbers for one row.
3. **Verify**: System must skip the invalid row and provide a downloadable or visible error summary with line numbers.

### TC-BLK-02: HSN Intelligence & Suggestion
1. **Action**: Start adding a medicine. Type "3004" in the HSN field.
2. **Verify**: System provides a dropdown of matches from the HSN Master data.
3. **Action**: Type a medicine name like "Paracetamol".
4. **Verify**: System suggests the matching HSN/Tax slab automatically if it exists in the reference database.

---

## 🔒 Module 13: Data Integrity Guardrails
**Objective**: Prevent database corruption via unintentional deletions.

### TC-INT-01: Blocked Master Deletion (Record in Use)
1. **Action**: Identify a **Category** (e.g., "Tablets") that is currently assigned to 5 medicines.
2. **Action**: Go to **Masters > Category** and attempt to delete "Tablets".
3. **Verify**: System MUST block deletion with an alert: *"Cannot delete category. It is currently linked to existing items."*

### TC-INT-02: Blocked Item Deletion (Transaction History)
1. **Action**: Choose an item that has at least one POS sale invoice.
2. **Action**: Attempt to delete the item from the **Inventory List**.
3. **Verify**: System MUST block deletion to preserve financial history. User should only be allowed to mark it as "Inactive" (if supported).

---

## 🛠️ Module 14: Support & Diagnostics
**Objective**: Verify system maintenance and backup readiness.

### TC-SUP-01: Support Bundle Export
1. **Action**: Go to **Support & Diagnostics**. 
2. **Action**: Click **Export Support Bundle**.
3. **Verify**: System generates a ZIP file containing the current log files (`pos-application.log`) and a sanitized configuration manifest.

### TC-SUP-02: System Health Refresh
1. **Action**: Purposefully disconnect the network/internet (if using remote DB) or stop the local DB service.
2. **Action**: Click **Refresh Status** in the Health tab.
3. **Verify**: Status changes from "HEALTHY" to "CRITICAL" with exact error details (e.g. "Database Connection Failed").

---

## ⚠️ Module 15: Negative Workflows & Safety
**Objective**: Verify the "Anti-Fragility" of the POS engine.

### TC-NEG-01: Over-Tendering Block
1. **Action**: POS Bill for ₹100.
2. **Action**: In the payment dialog, enter ₹500 in the **Card** field.
3. **Verify**: System must either block input or show a warning that card tender cannot exceed the bill amount (since card cannot return change).

### TC-NEG-02: Stock Lock (Zero Stock Sales)
1. **Action**: Navigate to an item with 0 stock.
2. **Action**: Attempt to add it to a POS bill.
3. **Verify**: If `Strict Inventory Control` is ON in settings, system must block selection. If OFF, system must warn about negative inventory.

---

# 🏁 Formal QA Certification Matrix
*(To be completed by QA Lead/Operations Manager)*

| Module | Category | Passed? (Y/N) | Defect IDs | Sign-off |
| :--- | :--- | :---: | :--- | :--- |
| **M01** | Security & Roles | [ ] | | |
| **M02** | Master Data Foundation | [ ] | | |
| **M03** | Inventory Lifecycle | [ ] | | |
| **M04** | Procurement Financials | [ ] | | |
| **M05** | Point of Sale Engine | [ ] | | |
| **M06** | Advance Payments | [ ] | | |
| **M07** | Returns & Credit Notes | [ ] | | |
| **M08** | Debt/Vendor Settling | [ ] | | |
| **M09** | Forensic Reporting | [ ] | | |
| **M10** | Shift Handoff/Closure | [ ] | | |
| **M11** | Print Formatting | [ ] | | |
| **M12** | Bulk Data/Intelligence | [ ] | | |
| **M13** | Integrity Guardrails | [ ] | | |
| **M14** | Support & Diagnostics | [ ] | | |
| **M15** | Negative Workflows | [ ] | | |

*By signing off on all categories, the testing team officially declares the ArogyaPOS platform fully hardened and mathematically fault-tolerant for live production.*
