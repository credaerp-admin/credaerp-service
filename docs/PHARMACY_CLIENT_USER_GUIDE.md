# ArogyaPOS Client User Guide for Pharmacy Operations

## Purpose of This Guide

This guide is written for a medicine pharmacy owner, pharmacist, cashier, purchase operator, or store manager who will use ArogyaPOS in day-to-day business.

It explains:

- what each module is for
- when to use each screen
- the correct sequence of actions in real pharmacy work
- common real-world use cases
- good operating habits that reduce billing, stock, compliance, and reconciliation mistakes

This is an operations guide, not a technical guide.

## Who Should Read This

- Pharmacy owner
- Admin user
- Counter billing staff
- Pharmacist
- Purchase and stock staff
- Store manager
- Accountant or auditor who needs reports and compliance registers

## How to Use This Guide

Use it in this order:

1. First-time setup
2. Daily opening routine
3. Sales and billing
4. Stock and purchase workflows
5. Returns and vendor settlements
6. Reports and compliance
7. Closing and backup

If you are training a new staff member, make them practice the following first:

- enable Training Mode before practice
- Login and navigation
- Create a normal bill
- Search an old invoice
- Do a sales return
- Add a medicine to inventory
- Enter a purchase invoice
- Pay a vendor
- Generate a sales report
- Take a backup

## What the Application Covers

ArogyaPOS is designed to run the full operational cycle of a pharmacy:

- customer billing
- prescription-linked dispensing
- purchase entry
- inventory control
- expiry monitoring
- shortage tracking
- vendor management
- vendor payment
- sales return and purchase return
- debit note workflow
- operational reports
- GST and compliance reports
- clinical and demand insight
- backup and audit visibility

## Main Navigation Overview

After login, the main application opens with the primary work areas:

- Dashboard
- POS Terminal
- Inventory
- Purchase
- Reports and Analytics
- Clinical Analytics
- Stock Forecasting
- Settings / Masters

Each area is intended for a different type of work. Use the correct module for the correct purpose. Do not use one module to compensate for another. For example:

- use Purchase Entry for stock receipt from vendor
- use Stock Adjustment only for exceptional corrections
- use Sales Return for customer returns
- use Purchase Return or Debit Note for vendor-side corrections

The application header also includes a `Training Mode` toggle.

Use it when:

- training a new cashier
- practicing purchase, billing, return, or report workflows
- demonstrating the software without touching live business data

Important:

- Training Mode keeps practice work separate from live data
- training invoices and returns are marked separately
- always confirm Training Mode is off before starting real billing

## Recommended Staff Responsibilities

### Owner / Admin

- configure company details
- manage license and settings
- create users
- review reports
- monitor vendor balances and stock health
- supervise backups

### Pharmacist

- validate medicines during sale
- capture doctor details when required
- handle H1 / controlled medicine documentation
- approve return reasons when needed

### Counter Billing Staff

- create bills
- select customer when required
- take payment
- print invoice
- search old invoices

### Purchase / Stock Staff

- create and maintain medicine master
- receive purchase invoices
- update stock correctly
- handle expiry, shortage, and stock corrections
- create vendor claims when stock is damaged or short

### Accountant / Manager

- vendor payment entry
- report generation
- tax review
- day book review
- audit and reconciliation

## Section 1: First-Time Setup Before Go-Live

This is the recommended setup sequence for a new pharmacy.

### 1. License and Branding Setup

Use when:

- application is being installed for the first time
- clinic or pharmacy branding has changed
- license is renewed or activated

Steps:

1. Open the application.
2. Complete the branding or first setup screen if shown.
3. Enter the pharmacy name exactly as it should appear on invoice and reports.
4. Complete license activation if your deployment requires it.
5. Confirm the business identity is correct before staff start billing.

Best practice:

- do not allow staff to start live billing until the correct pharmacy identity is shown on the invoice preview

### 2. Company Profile Setup

Screen:

- Settings / Pharmacy Profile

Use when:

- setting up the business
- updating address, GST, drug license, contact details, footer, invoice prefix

Steps:

1. Open Settings.
2. Open Pharmacy Profile.
3. Fill in:
   - pharmacy name
   - address
   - city
   - state
   - pincode
   - phone
   - email
   - GST details
   - drug license details
   - invoice / purchase / return prefixes if required
4. Save the profile.
5. Open a print preview later and confirm details appear correctly.

Real-world use case:

- if the pharmacy changes from provisional GST registration to final GST registration, update the GST details here before the next billing day

### 3. Printer Setup

Screen:

- Settings / Printer Settings

Use when:

- attaching a thermal printer or A4 printer
- changing printer
- testing print alignment

Steps:

1. Open Printer Settings.
2. Refresh printer list.
3. Select the printer.
4. Choose paper format appropriate for your pharmacy.
5. Set print font size if required.
6. Choose silent print mode only if your billing counter is ready for automatic print behavior.
7. Run a test print.
8. Check:
   - text clarity
   - invoice alignment
   - margins
   - footer visibility

Best practice:

- always test print after changing printer, driver, paper width, or Windows printer settings

### 4. Database and Backup Settings

Screen:

- Settings / Backup and Restore

Use when:

- setting backup folder
- taking manual backup
- restoring data
- reviewing backup process

Steps:

1. Open Backup and Restore.
2. Choose a backup location that is not the desktop or a temporary folder.
3. Prefer a dedicated backup folder on a secure drive.
4. Save backup settings.
5. Take a manual backup.
6. Confirm the backup file is created successfully.

Best practice:

- take one backup before go-live
- take daily backup after business close
- keep an off-machine copy if possible

Important:

- restore should only be done by an authorized person
- take a fresh backup before every restore

### 5. Loyalty Program Settings

Screen:

- Settings / Loyalty Program

Use when:

- the pharmacy offers customer loyalty points

Steps:

1. Open Loyalty Program settings.
2. Set:
   - points per spend
   - minimum redeem points
   - value per point
3. Save settings.
4. Test with a dummy customer before using live.

Best practice:

- define a simple policy and train cashiers clearly

### 6. User Management

Screen:

- Settings / User Management

Use when:

- creating cashiers, pharmacists, managers, admins
- disabling old staff accounts
- rotating passwords

Steps:

1. Open User Management.
2. Create each staff user.
3. Assign the correct role.
4. Use individual logins. Do not share one admin login across staff.
5. Disable inactive staff accounts immediately.

Best practice:

- give admin access only to owner or trusted manager
- use role-based access so billing staff do not change settings or reports without approval

### 7. Training Mode for Staff Practice

Location:

- main screen header toggle

Use when:

- onboarding new staff
- practicing billing and return flow
- testing printer layout or report flow without affecting live records

Steps:

1. Login with an authorized user.
2. Turn on Training Mode from the top header.
3. Wait for the workspace to reload.
4. Practice billing, purchase, returns, vendor payment, and reports inside the training workspace.
5. Turn Training Mode off before resuming live operations.

Important:

- do not use Training Mode for actual customer billing
- training documents are for practice only
- use this mode before allowing a new staff member to work on the live counter

## Section 2: Master Setup Before Live Billing

Do this before sales begin.

### 1. Tax Setup

Screen:

- Inventory > Setup > Tax Setup

Use when:

- defining GST slabs used for medicines and products

Steps:

1. Open Tax Setup.
2. Create required slabs such as 0%, 5%, 12%, 18%, or other applicable slabs.
3. Mark the most common slab as default only if that suits the pharmacy.
4. Save.

Use case:

- if OTC wellness products and prescription medicines use different slabs, create both and train staff to select correctly during item creation

### 2. Category Setup

Screen:

- Inventory > Setup > Category Setup

Use when:

- classifying medicines and products into usable groups

Suggested categories:

- Tablets
- Syrups
- Injections
- Surgical
- Baby Care
- Personal Care
- OTC
- Ayurvedic
- Supplements

Why this matters:

- cleaner search
- better stock analytics
- better reporting

### 3. Optional Master Setup

Depending on your build and workflow, also maintain:

- brand
- manufacturer
- generic content
- rack
- group
- unit
- doctor
- schedule

Use these if your store wants better search, shelf mapping, and compliance tracking.

## Section 3: Daily Opening Routine

This should be followed every business day.

### Start of Day Checklist

1. Start the application.
2. Login with your own user account.
3. Confirm date and time are correct.
4. Review Dashboard:
   - low stock count
   - today sales summary
   - today purchase summary
   - expiring stock count
5. Check whether printer is online.
6. Check if there are pending shortage items.
7. Check if there are expiring items that need priority sale or removal.
8. Confirm internet, power backup, and printer paper availability.

Real-world use case:

- before the first customer arrives, the pharmacist or manager should quickly review shortage and expiry status so counter staff know what stock is unavailable or risky

## Section 4: Dashboard Usage

Use the Dashboard for quick monitoring, not for data entry.

### What to Review Daily

- low stock items
- expiring items
- today sales
- today purchases
- pharmacy identity
- logged-in user

### Real-World Use Case

If dashboard shows a sudden jump in expiring items:

1. Open Inventory.
2. Open Expiry Register.
3. Identify critical batches.
4. Move them to a priority sale shelf or vendor return decision workflow.

## Section 5: POS Terminal - Sales and Billing

This is the most frequently used module.

Main POS areas:

- Create Invoice
- Invoice History
- Return Invoice
- Modify / Cancel Return
- Customer Master

### A. Normal Walk-In Cash Sale

Use when:

- customer does not need account linkage
- OTC or standard retail sale

Steps:

1. Open POS Terminal.
2. Stay on Create Invoice.
3. Scan barcode or search item name in the search field.
4. Add the item to bill.
5. Repeat for all items.
6. Verify:
   - batch
   - expiry
   - quantity
   - MRP
   - discount
   - final value
7. Keep payment mode as Cash.
8. Click Save / Bill.
9. Print invoice.

Best practice:

- always confirm quantity before saving
- verify similar-looking medicines carefully

### B. Prescription Sale

Use when:

- patient brings a doctor prescription
- doctor name should be recorded
- medicine requires tighter traceability

Steps:

1. Open Create Invoice.
2. Search and add items.
3. Enter doctor name if the prescription is from a doctor.
4. If customer is known, select the customer as well.
5. Review schedule-sensitive medicines carefully.
6. Complete billing.

Real-world use case:

- a patient brings prescription for chronic diabetes medicine every month; select the customer, enter doctor name, bill accurately, and keep the prescription-linked history searchable later

### C. Sale for a Registered Customer

Use when:

- customer should receive loyalty points
- credit balance must be tracked
- customer contact details must be preserved

Steps:

1. In POS, choose customer selection.
2. Search by name or phone.
3. Select the customer.
4. Confirm:
   - name
   - phone
   - outstanding balance
   - location display
5. Add items.
6. Complete billing.

When to use:

- regular patients
- home delivery accounts
- family accounts
- nursing home or clinic-linked customers

### D. Credit Sale

Use when:

- pharmacy allows customer credit

Steps:

1. Select the customer first.
2. Add items.
3. Choose Credit payment mode or include credit in split payment.
4. Review current outstanding before saving.
5. Save the bill.

Important:

- do not give credit to walk-in unknown customers unless your business policy allows it
- credit sales should be owner-approved or policy-approved

### E. Receive Customer Payment Against Old Credit Bills

Use when:

- a customer comes later to clear old dues
- customer pays part of an earlier credit invoice
- staff needs to reduce customer outstanding correctly

Where to do it:

- POS > Customer Master > Receive Payment
- POS > Invoice History > Receive Payment

Steps:

1. Open Customer Master if you want customer-wise receipt entry, or open Invoice History if you want invoice-wise receipt entry.
2. Select the customer or the specific invoice.
3. Enter payment date, amount, and payment mode.
4. Save the receipt.
5. Print or share the payment receipt.

What happens in the system:

- customer outstanding is reduced
- selected invoice balance is reduced, or the amount is auto-allocated across oldest pending invoices
- payment receipt is created for audit and customer proof

Important:

- do not edit the original sales bill manually just because payment is received later
- the original bill remains the sale document
- the payment receipt is the updated proof of settlement

Real-world use case:

- a nursing home account pays Rs. 5,000 against three older credit bills; if no invoice is selected, the system allocates the amount to pending oldest dues and prints a receipt

### F. Split Payment Sale

Use when:

- customer pays partly by cash and partly by card or UPI
- part of the bill goes to credit

Example:

- total bill is Rs. 1,250
- customer pays Rs. 500 cash and Rs. 750 by UPI

Steps:

1. Add items normally.
2. Click Split Payment.
3. Enter the payment breakup line by line.
4. Verify the total of all payment lines equals the invoice total.
5. Save the bill.

Best practice:

- for mixed tender bills, confirm the split before final save
- if one part is credit, explain outstanding balance clearly to the customer

### G. Hold Bill

Use when:

- customer leaves temporarily to collect another medicine
- pharmacist needs time to validate a prescription
- billing counter gets crowded and one bill must be paused

Steps:

1. Create the bill normally.
2. Click Hold Bill.
3. The bill is stored without completing sale posting.
4. Later, click Resume Bill.
5. Select the held bill.
6. Continue and save.

Real-world use case:

- customer asks to add one more item from upstairs stock; hold the bill, continue serving other customers, then resume later

Important:

- held bill is not a completed sale
- stock and payment are not finalized until the bill is actually saved

### H. Apply Credit Note

Use when:

- customer has a previous eligible credit note from a return

Steps:

1. In POS, enter or select the credit note reference.
2. Check available redeemable value.
3. Apply the required amount.
4. Add current sale items.
5. Save bill.

Important:

- do not redeem more than available credit
- redeem only when the credit note number matches a valid available note in the system
- a valid note can be redeemed by presenting the note number according to your pharmacy policy
- if the bill amount is lower than the credit note balance, the bill is still saved and the system automatically issues a fresh carry-forward credit note for the remaining amount
- hand over both documents in that case:
  the current sale invoice
  the newly generated carry-forward credit note showing the remaining balance
- once fully used, the credit note status becomes `Redeemed` and it cannot be used again

### I. Invoice History

Use when:

- customer asks for old bill copy
- manager wants invoice lookup
- cashier wants to verify sale details
- customer pays later against an old credit bill
- old invoice needs return processing

Steps:

1. Open POS > Invoice History.
2. Search invoice by number, customer, or date range if available.
3. Open the invoice.
4. Review items and payment.
5. Use:
   - Reprint for invoice copy
   - Receive Payment for old dues
   - Process Return for invoice-based return workflow
   - Cancel only when policy allows
6. Reprint if required.

Real-world use case:

- customer claims one strip was not given; search the invoice and verify billed quantity before taking action

### J. Sales Return

Use when:

- customer returns medicine according to store policy
- wrong medicine was billed
- damaged strip from current sale needs reversal

Steps:

1. Open POS > Return Invoice.
2. Search the original invoice.
3. Load the invoice.
4. Select the original item row to be returned.
5. Add the selected row to return.
6. Enter return reason clearly.
7. Process return.

After return:

- return entry is created
- stock is adjusted according to system logic
- credit note may become available depending on your workflow
- if a credit note is issued, it can be redeemed later by valid credit note number

Best practice:

- always return against the original invoice
- never use stock adjustment to compensate for a customer return

### K. Modify / Cancel Return

Use when:

- a return was entered incorrectly
- manager needs to review return records

Steps:

1. Open POS > Modify / Cancel Return.
2. Search the return.
3. Review item, amount, and reason.
4. Cancel or modify only if your policy allows it.

Important:

- return cancellation affects financial and stock history
- keep reasons documented

### L. Customer Master

Use when:

- creating a new customer
- editing a phone number or address
- enabling account history for regular patients
- receiving outstanding credit payment customer-wise

Recommended fields:

- name
- phone
- address
- pincode
- doctor name if relevant
- GST only if needed for specific account types

Real-world use case:

- register a nursing home purchaser as a customer if the pharmacy maintains recurring supply and credit tracking
- when that same account pays later, open Receive Payment from Customer Master and print the receipt from there

## Section 6: Inventory Management

Main inventory areas:

- Inventory List
- Setup
- Stock

### A. Add a New Medicine or Product

Use when:

- a new SKU is introduced
- a new brand or pack size is stocked

Steps:

1. Go to Inventory > Inventory List.
2. Click Add Medicine or open item form.
3. Fill at least:
   - name
   - barcode
   - HSN code
   - generic name if applicable
   - manufacturer
   - brand
   - MRP
   - selling rate
   - purchase rate
   - reorder level
   - category
   - tax slab
4. Save.

Best practice:

- create the item master before purchase entry if possible
- standardize naming to avoid duplicates

### B. Edit Existing Item

Use when:

- MRP changes
- tax slab is corrected
- barcode was entered wrong
- reorder level needs change

Steps:

1. Search item in Inventory List.
2. Open item edit form.
3. Correct the required fields.
4. Save.

Important:

- changing master data does not replace the need for proper stock receipt at batch level

### C. Inventory Setup Masters

Use Setup for:

- Tax
- Category
- Manufacturer
- Brand
- Rack
- Unit
- Schedule
- Group

When to use:

- during initial configuration
- when the business expands product range

### D. Stock Entry

Use when:

- stock comes physically into the pharmacy
- you need to receive item batch, expiry, quantity, rate, and MRP

Typical scenarios:

- manual stock addition for opening stock
- stock correction under approval

Steps:

1. Go to Inventory > Stock > Stock Entry.
2. Search item.
3. Enter batch number.
4. Enter expiry date.
5. Enter quantity.
6. Enter purchase rate and MRP.
7. Save the stock entry.

Important:

- use Purchase Entry for normal vendor invoice receipt whenever possible
- use Stock Entry for controlled internal stock creation only if your SOP allows it

### E. Stock Adjustment

Use only for exceptional cases:

- physical count mismatch
- breakage
- missing strip
- approved correction after audit

Steps:

1. Open Inventory > Stock > Stock Adjustment.
2. Select item and batch.
3. Review current quantity.
4. Enter new quantity or adjustment difference.
5. Enter reason in detail.
6. Save.

Best practice:

- every stock adjustment should have a reason
- avoid frequent stock adjustments; they usually indicate process failure

### F. Expiry Register

Use when:

- checking near-expiry and expired batches
- planning shelf removal
- planning vendor return or write-off

Steps:

1. Open Inventory > Stock > Expiry Register.
2. Review:
   - expired
   - expiring soon
   - batch quantity
   - value at risk
3. Act based on urgency.

Real-world use case:

- a batch expires in 20 days; move it to front shelf, stop over-ordering, and evaluate vendor return or fast-moving sale plan

### G. Expiry Issue / Write-Off

Use when:

- expired or damaged stock must be removed from saleable inventory

Steps:

1. Open expiry issue workflow if available in your stock section.
2. Select batch.
3. Enter quantity to remove.
4. Enter remarks.
5. Save only after manager or pharmacist confirmation.

Important:

- never continue selling expired stock
- maintain remarks for audit clarity

### H. Shortage Register

Use when:

- customer demand exceeds stock
- a required medicine is unavailable
- store wants to create a follow-up purchase queue

Steps:

1. Open Inventory > Stock > Shortage.
2. Add or review shortage item.
3. Enter requested quantity if needed.
4. Link vendor or order reference where appropriate.
5. Track fulfillment later through purchase receipt.

Real-world use case:

- doctor-prescribed antibiotic is unavailable; record shortage so purchase staff procure it on priority

### I. Year-End Stock Closure

Use when:

- financial year closes
- owner wants a frozen stock snapshot

Steps:

1. Ensure daily operations are completed.
2. Review pending stock discrepancies.
3. Run the year-end closure / stock snapshot action from inventory workflow.
4. Preserve the generated closure record for audit and accounting review.

Best practice:

- perform year-end closure only after checking major stock mismatches and pending returns

## Section 7: Purchase and Procurement

Main purchase areas:

- Purchase Entry
- Orders and Returns
- Registers
- Vendors

### A. Vendor Master

Use when:

- adding a new supplier
- updating GST, contact, address, credit terms

Steps:

1. Open Purchase > Vendors > Vendor Master.
2. Add vendor details:
   - name
   - contact person
   - phone
   - email
   - GST number
   - address
3. Save.

Best practice:

- create vendor before entering purchase

### B. Purchase Entry

This is the main stock receipt workflow.

Use when:

- physical goods are received against supplier invoice

Steps:

1. Open Purchase > Purchase Entry.
2. Select vendor.
3. Enter supplier invoice number.
4. Search item by barcode or name.
5. Add each received item.
6. Enter:
   - batch number
   - expiry date
   - quantity
   - rate
   - MRP
   - tax where applicable
7. Repeat for all line items.
8. Choose payment status:
   - Paid
   - Partial
   - Pending
9. If partial, enter paid amount.
10. Save purchase.

System effect:

- purchase invoice is recorded
- stock is updated
- vendor outstanding is updated if payment is pending or partial

Real-world use cases:

- full cash purchase from a local distributor
- month-end credit purchase from main wholesaler
- partial payment at the time of receipt

### C. Purchase Entry with Partial Payment

Example:

- purchase bill is Rs. 12,000
- you pay Rs. 5,000 immediately
- Rs. 7,000 remains payable

Steps:

1. Enter purchase invoice.
2. Select Partial payment status.
3. Enter paid amount.
4. Save.

Result:

- invoice is recorded
- stock is received
- vendor outstanding remains for remaining balance

### D. Vendor Payment

Use when:

- paying supplier after purchase
- settling a pending or partial invoice

Steps:

1. Open Purchase > Vendors > Vendor Payment.
2. Select vendor.
3. Select a pending invoice if you want invoice-specific settlement.
4. Enter amount and payment mode.
5. Save.

Note:

- if no specific invoice is selected, the application can allocate payment across pending vendor invoices according to outstanding logic

Best practice:

- use invoice-specific payment whenever possible for cleaner reconciliation

### E. Purchase Return

Use when:

- goods are physically sent back to vendor
- wrong product received
- damaged stock is returned physically
- shortage at delivery needs reverse stock correction

Steps:

1. Open Purchase > Orders and Returns > Purchase Return.
2. Load the related purchase invoice.
3. Select items and quantity to return.
4. Enter reason.
5. Save return.

Effect:

- stock is reduced for the returned quantity
- financial return entry is created

### F. Debit Note

Use when:

- supplier claim is financial, not physical stock movement
- damage or shortage is being claimed without physically reversing stock in the same way as a normal return

Common scenarios:

- short quantity billed
- rate mismatch
- non-saleable stock under claim process

Steps:

1. Open Purchase > Orders and Returns > Debit Note.
2. Load the purchase context.
3. Enter issue type and claim details.
4. Save the debit note.

Best practice:

- use Debit Note for supplier claim workflow
- use Purchase Return for physical stock return workflow

### G. Purchase Order from Shortage

Use when:

- you want to raise procurement action from shortage queue

Steps:

1. Open Purchase Order or Shortage workflow.
2. Review shortage lines.
3. Choose vendor if needed.
4. Generate or record order reference.
5. Follow up when stock arrives.

Important:

- current stock receipt is completed through Purchase Entry when goods are actually received

### H. Registers in Purchase Module

Use these for review and audit.

Available registers typically include:

- Purchase Invoice Register
- Return Register
- Order Register

When to use:

- checking month invoices
- validating vendor disputes
- tracing return history
- reviewing order follow-up

## Section 8: Reports and Analytics

Use reports for decision-making, reconciliation, and compliance.

### A. Day Book

Use when:

- reviewing daily sales collection
- shift handover
- cashier reconciliation

What to review:

- invoice count
- total cash
- total card
- total UPI
- total credit

### B. Sales Register

Use when:

- reviewing completed sales
- searching invoice-wise business
- checking payment mode and billing user

### C. Purchase Register

Use when:

- reviewing vendor bills
- reconciling stock receipt against purchases

### D. Returns Register

Use when:

- checking sales and purchase reverse flows
- validating return reasons and amounts

### E. Reorder Alerts

Use when:

- planning daily or weekly restocking

### F. Movement Analysis

Use when:

- identifying fast-moving, slow-moving, and non-moving stock

Real-world use case:

- if one vitamin brand is non-moving for months, reduce future purchase and promote existing stock before expiry

### G. Stock Valuation

Use when:

- owner wants working capital visibility
- finance wants cost and MRP value

### H. Profit and Loss

Use when:

- owner wants high-level profitability review

### I. Item Performance

Use when:

- checking which items contribute most to value and tax

### J. Doctor Insights

Use when:

- analyzing doctor-linked prescription patterns

### K. GST and Tax Reports

Use reports such as:

- GSTR-1
- GSTR-2
- Tax Summary
- HSN Summary

Use when:

- accountant review
- return filing preparation
- tax validation

### L. Compliance Registers

Use:

- Schedule H1 Register
- Narcotics Register
- Expiry Monitoring

Use when:

- inspector visit
- controlled medicine audit
- regulatory review

### M. Export and Print

Use when:

- sending report data to accountant
- printing physical report copy

Steps:

1. Choose report type.
2. Select date range.
3. Generate report.
4. Use search filter if needed.
5. Export filtered result set if required.
6. Print when hard copy is required.

Best practice:

- always check the period before exporting or printing

## Section 9: Clinical Analytics

Use when:

- reviewing prescription-linked dispensing trends
- understanding doctor contribution
- monitoring clinical demand patterns

This area is useful for:

- owner review
- pharmacist planning
- demand planning

## Section 10: Stock Forecasting / Inventory Intelligence

Use when:

- planning next purchase cycle
- identifying dead stock
- understanding demand-driven replenishment

Review this weekly for:

- fast movers
- low stock high demand items
- overstocked lines
- items with poor movement

## Section 11: Audit Logs

Use when:

- management wants to know who changed what
- billing or stock dispute occurs
- internal review is required

Best practice:

- review audit logs when unexplained stock or financial changes appear

## Section 12: Real-World Standard Operating Procedures

### SOP 1: Morning Opening

1. Login.
2. Check dashboard.
3. Confirm printer.
4. Review low stock and expiry.
5. Review pending vendor payments if large suppliers are expected.

### SOP 2: Normal OTC Counter Sale

1. Search medicine.
2. Add correct quantity.
3. Take payment.
4. Save and print.

### SOP 3: Prescription Medicine Sale

1. Check prescription.
2. Add correct medicine and strength.
3. enter doctor details if needed.
4. bill to customer.
5. print and hand over medicine with correct counseling.

### SOP 4: Customer Return with Credit

1. find original invoice.
2. select return line.
3. enter reason.
4. process return.
5. explain credit note usage to customer.

### SOP 5: Customer Pays Old Credit Balance

1. open Customer Master or Invoice History.
2. select customer or pending invoice.
3. enter received amount and payment mode.
4. save payment receipt.
5. hand over the receipt to the customer.
6. do not overwrite the old bill manually.

### SOP 6: Weekly Stock Refill

1. open Reorder Alerts.
2. open Shortage.
3. review Movement Analysis.
4. decide vendor-wise purchase.
5. complete Purchase Entry when goods arrive.

### SOP 7: Vendor Dispute

1. open purchase invoice.
2. check actual received item.
3. if physical return: Purchase Return.
4. if financial claim: Debit Note.
5. if payment already pending: update vendor settlement after agreement.

### SOP 8: Expiry Control

1. open Expiry Register.
2. identify near-expiry items.
3. move to fast-sale shelf or vendor claim decision.
4. remove expired stock from sale.
5. record remarks properly.

### SOP 9: Day-End Close

1. open Day Book.
2. compare counter collections with report totals.
3. verify credit sales if any.
4. review returns.
5. take backup.
6. logout all users.

## Section 13: Common Mistakes and How to Avoid Them

### Mistake 1: Creating stock by adjustment instead of purchase

Correct action:

- receive normal stock through Purchase Entry

### Mistake 2: Returning stock through manual adjustment

Correct action:

- customer return through Sales Return
- vendor-side stock return through Purchase Return

### Mistake 3: Not selecting customer for repeat customers

Impact:

- no loyalty
- no credit visibility
- weak history tracking

### Mistake 4: Ignoring expiry register

Impact:

- dead stock
- compliance risk
- financial loss

### Mistake 5: Paying vendor without recording it

Impact:

- vendor outstanding becomes inaccurate
- invoice reconciliation becomes difficult

Correct action:

- always use Vendor Payment screen

### Mistake 6: Receiving old customer dues without recording receipt entry

Impact:

- customer balance remains wrong
- invoice outstanding remains wrong
- audit trail becomes weak

Correct action:

- always use `Receive Payment` from Customer Master or Invoice History
- give payment receipt instead of trying to manually change the old invoice

## Section 14: Troubleshooting by Situation

### Customer says bill amount is wrong

1. Check bill line quantities.
2. Check discount.
3. Check applied credit note.
4. Check split payment setup if used.
5. compare with printed invoice or invoice history.

### Customer pays old credit and asks for updated proof

1. open Customer Master or Invoice History.
2. enter the receipt through Receive Payment.
3. print the payment receipt.
4. reprint the original invoice only if needed for reference.
5. explain that the sale invoice stays original and the receipt is the settlement proof.

### Stock on shelf does not match system

1. verify recent purchase entry
2. verify sales return or purchase return
3. verify stock adjustment logs
4. verify expiry issue
5. perform approved stock adjustment only after root cause review

### Vendor says payment not received in system

1. open Vendor Payment
2. search vendor
3. review payment history
4. review linked purchase invoice balance

### Report does not show expected transaction

1. check date range
2. check selected report type
3. check search filter
4. confirm the transaction is not cancelled or outside range

### Printer does not print

1. open Printer Settings
2. refresh printer list
3. confirm printer is online
4. run test print
5. check paper and Windows printer queue

## Section 15: Best Practices for a Pharmacy Owner

- Use separate user IDs for each staff member.
- Do not allow billing from admin account unless necessary.
- Review Day Book daily.
- Review expiry and shortage every morning.
- Review vendor outstanding every week.
- Take backup every day.
- Use reports, not guesswork, for purchase planning.
- Train staff on return policy.
- Train staff to use Training Mode before live counter work.
- Keep medicine master clean and standardized.
- Use debit note and purchase return correctly based on actual business event.

## Section 16: Best Practices for Cashier and Counter Staff

- verify medicine name, strength, and quantity before bill save
- never guess barcode or substitute without pharmacist approval
- select customer for repeat patients
- record return reason honestly
- do not use stock adjustment screens unless authorized
- check payment mode before final save
- use Receive Payment for old dues; do not manually alter old invoice history

## Section 17: Best Practices for Purchase and Stock Staff

- enter vendor invoice number exactly
- enter batch and expiry carefully
- do not combine different batches as one
- check MRP and rate before saving purchase
- review reorder and movement before placing vendor order
- separate damaged, expired, and good stock physically

## Section 18: Suggested Daily / Weekly / Monthly Routine

### Daily

- Dashboard review
- shortage review
- expiry review
- billing reconciliation
- backup

### Weekly

- movement analysis review
- reorder planning
- vendor payment review
- stock discrepancy review

### Monthly

- sales register review
- purchase register review
- return register review
- tax summary review
- HSN and GST export for accountant
- expiry and dead stock action review

## Section 19: Suggested Training Plan for New Staff

### Day 1

- turn on Training Mode
- login
- dashboard
- create cash bill
- search old invoice

### Day 2

- customer selection
- receive old customer payment
- credit note usage
- sales return

### Day 3

- inventory search
- add medicine
- stock adjustment with supervisor

### Day 4

- purchase entry
- vendor payment
- purchase return / debit note difference

### Day 5

- reports
- backup
- printer test
- audit review

## Section 20: Go-Live Checklist

Before starting real billing, confirm:

- license activated
- pharmacy profile correct
- printer tested
- backup path set
- tax slabs configured
- categories configured
- at least one admin and one cashier user created
- major items loaded
- test purchase completed
- test sale completed
- test return completed
- Training Mode demonstrated to staff
- sales and purchase reports generated once

## Section 21: Final Operating Principle

Use the application based on the real business event:

- sale -> POS
- customer pays old dues -> Customer Master or Invoice History -> Receive Payment
- customer return -> Sales Return
- new received stock -> Purchase Entry
- stock correction -> Stock Adjustment
- vendor payment -> Vendor Payment
- vendor stock return -> Purchase Return
- financial claim to vendor -> Debit Note
- review and audit -> Reports
- control and policy -> Settings

If staff follow that rule consistently, the pharmacy will maintain cleaner stock, cleaner accounts, better compliance, and easier audits.
