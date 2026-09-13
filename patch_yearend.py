import re

with open('src/main/java/com/saitech/pos/controller/YearEndController.java', 'r') as f:
    content = f.read()

old_text = """
                "━━━━ MIGRATING FROM ANOTHER SOFTWARE ━━━━\\n" +
                "If you are setting up for the FIRST TIME and have existing stock\\n" +
                "from a previous system (Tally / Marg / manual), enter it as follows:\\n\\n" +
                "STEP 1: Export from your old system\\n" +
                "   Use the Export buttons below (Item Master & Stock CSV).\\n\\n" +
                "STEP 2: Go to Procurement → New Purchase Invoice\\n" +
                "   Vendor name: type 'Opening Stock' or 'Previous System'\\n" +
                "   Enter each item with: Batch No, Expiry Date, Qty,\\n" +
                "   Purchase Rate (your cost price), MRP.\\n" +
                "   Set Tax = Exempt (no GST on opening stock entry).\\n" +
                "   Save — this creates proper batch records in inventory.\\n\\n" +
"""

new_text = """
                "━━━━ MIGRATING FROM ANOTHER SOFTWARE ━━━━\\n" +
                "If you are setting up for the FIRST TIME and have existing stock\\n" +
                "from a previous system, please follow the safe migration path:\\n\\n" +
                "STEP 1: Prepare Master Data & Opening Stock CSV\\n" +
                "   Ensure all products and vendors are imported first.\\n\\n" +
                "STEP 2: Go to Inventory → Opening Stock / Import\\n" +
                "   Use the Bulk Upload tool to import your Opening Stock CSV.\\n" +
                "   This ensures your stock is migrated safely WITHOUT generating\\n" +
                "   fake GST ITC or inflating Vendor Payables.\\n" +
                "   Do NOT use Procurement for opening stock.\\n\\n" +
"""

if old_text.strip() in content:
    content = content.replace(old_text.strip(), new_text.strip())
else:
    # Try a regex or just replace the inner string
    pass

with open('src/main/java/com/saitech/pos/controller/YearEndController.java', 'w') as f:
    f.write(content)

