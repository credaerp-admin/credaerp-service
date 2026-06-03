#!/usr/bin/env python3
import csv
from collections import Counter, defaultdict

csv_file = '/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/scripts/medicines_master.csv'

# Extract comprehensive drug keywords from the 594k records
common_drugs = Counter()
category_distribution = Counter()

print("Analyzing 594k medicine records...")

with open(csv_file, 'r', encoding='utf-8', errors='ignore') as f:
    reader = csv.DictReader(f)
    total = 0
    for row in reader:
        total += 1
        if total % 100000 == 0:
            print(f"  Processed {total} records...")

        brand = (row.get('brand_name', '') or '').lower()
        generic = (row.get('generic_name1', '') or '').lower()
        category = (row.get('category_name', '') or '').lower()
        category_distribution[category] += 1

        combined = f'{brand} {generic}'

        # Comprehensive drug list-  Common antiabiotics
        if any(x in combined for x in ['cefixime', 'ofloxacin', 'azithromycin', 'amoxicillin', 'cefpodoxime', 'ceftriaxone', 'levofloxacin', 'ciprofloxacin', 'meropenem', 'linezolid']):
            common_drugs['antibiotic'] += 1

        # Analgesics
        if any(x in combined for x in ['diclofenac', 'paracetamol', 'acetaminophen', 'nimesulide', 'mefenamic', 'tramadol', 'etoricoxib', 'aspirin', 'ibuprofen']):
            common_drugs['analgesic'] += 1

        # Antidiabetics
        if any(x in combined for x in ['metformin', 'glimepiride', 'pioglitazone', 'sitagliptin', 'januvia', 'vildagliptin', 'saxagliptin', 'gliclazide', 'insulin', 'glucagon']):
            common_drugs['antidiabetic'] += 1

        # Antihypertensives
        if any(x in combined for x in ['telmisartan', 'losartan', 'amlodipine', 'atenolol', 'metoprolol', 'lisinopril', 'enalapril', 'ramipril', 'furosemide']):
            common_drugs['antihypertensive'] += 1

        # PPIs/Antiulcer
        if any(x in combined for x in ['omeprazole', 'pantoprazole', 'rabeprazole', 'lansoprazole']):
            common_drugs['antiulcer'] += 1

        # Vitamins/Minerals
        if any(x in combined for x in ['vitamin', 'calcium', 'iron', 'zinc', 'magnesium', 'folic', 'methylcobalamin', 'b12']):
            common_drugs['vitamin_mineral'] += 1

        # Antihistamines
        if any(x in combined for x in ['cetirizine', 'levocetirizine', 'loratadine', 'fexofenadine']):
            common_drugs['antihistamine'] += 1

        # Statins/Cholesterol
        if any(x in combined for x in ['atorvastatin', 'simvastatin', 'rosuvastatin', 'pravastatin']):
            common_drugs['statin'] += 1

        # Thyroid
        if any(x in combined for x in ['levothyroxine', 'thyroxine']):
            common_drugs['thyroid'] += 1

print(f"\nTotal records: {total}")
print("\n=== Category Distribution ===")
for cat, count in category_distribution.most_common():
    if cat and count > 10:
        print(f"  {cat}: {count}")

print("\n=== Drug Category Frequency (in combined brand + generic names) ===")
for drug, count in common_drugs.most_common(20):
    percentage = (count / total) * 100
    print(f"  {drug}: {count} ({percentage:.2f}%)")
