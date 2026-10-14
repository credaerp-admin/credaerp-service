#!/usr/bin/env python3
"""
ULTRA-HIGH FIDELITY Multi-Pass Medicine Enrichment (v3) — Form-Aware Matching.

Features:
- Composite Indexing: Matches by (Brand + Form) to avoid Syrup/Drops pricing collisions.
- Specific Variant Logic: Prioritizes the correct variant for multi-form brands (e.g. Ascoril LS).
- Metadata Pre-Pass: Fills Salt/Manufacturer from community data.
- Salt+Strength Matching: High-fidelity fallback for missing brands.
"""
import csv
import json
import re
import os
import sys
import shutil
import statistics
import ssl
from collections import defaultdict

# Bypass SSL certificate verification for macOS environments with missing certifi bundles
if hasattr(ssl, '_create_unverified_context'):
    ssl._create_default_https_context = ssl._create_unverified_context

# --- FILE PATHS ---
# --- DYNAMIC PATHS (Default to legacy if not provided via sys.argv) ---
SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
HOME_DIR = os.path.expanduser("~")

MASTER_CSV = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HOME_DIR, "CredaERP", "updates", "medicines_update_backup_pre_enrich.csv")
HARVEST_FILE = sys.argv[2] if len(sys.argv) > 2 else os.path.join(SCRIPT_DIR, "mrp_harvest_clean.json")
OUTPUT_CSV = sys.argv[3] if len(sys.argv) > 3 else os.path.join(HOME_DIR, "CredaERP", "updates", "medicines_update.csv")
COMMUNITY_URL = "https://raw.githubusercontent.com/junioralive/Indian-Medicine-Dataset/main/DATA/updated_indian_medicine_data.csv"
STRICT_1MG = os.environ.get("STRICT_1MG_CATALOG", "1").lower() not in {"0", "false", "no"}

# ============================================================
# HELPERS
# ============================================================
DOSAGE_FORMS = {
    'TABLET': ['TABLET', 'TAB', 'MD', 'DT', 'DISPERSIBLE', 'COATED'],
    'CAPSULE': ['CAPSULE', 'CAP', 'SOFTGEL', 'SOFGEL'],
    'SYRUP': ['SYRUP', 'SUSPENSION', 'LIQUID', 'SOLN', 'ELIXIR'],
    'DROPS': ['DROPS', 'DROP', 'ORAL DROPS'],
    'INJECTION': ['INJECTION', 'INJ', 'VIAL', 'AMPOULE', 'AMP', 'INFUSION'],
    'CREAM': ['CREAM', 'GEL', 'OINTMENT', 'PASTE', 'LOTION'],
    'INHALER': ['INHALER', 'ROTACAP', 'RESPULES', 'NEBULISER'],
}

def normalize_brand_root(name):
    """Strip everything non-alphanumeric and common form suffixes to find the base brand."""
    if not name: return ""
    name = name.upper()
    # Remove common form suffixes to get the root. Note: Preserved PEDIATRIC/JUNIOR/KID.
    name = re.sub(r'\b(TABLET|CAPSULE|SYRUP|SUSPENSION|DROPS|INJECTION|GEL|CREAM|OINTMENT|MD|DT|DS|SR|TR|XL|XR|VIAL|AMP|LIQUID)\b.*', '', name)
    return re.sub(r'[^A-Z0-9]', '', name).strip()

MANUAL_MANUFACTURERS = {
    'AUTRIN': 'Pfizer Limited',
    'ASCORIL': 'Glenmark Pharmaceuticals Ltd',
    'WYSONLONE': 'Pfizer Limited',
    'AUGMENTIN': 'GlaxoSmithKline Pharmaceuticals Ltd',
    'PAN': 'Alkem Laboratories Ltd',
    'PANTOCID': 'Sun Pharmaceutical Industries Ltd',
    'TELMA': 'Glenmark Pharmaceuticals Ltd',
}

MANUAL_OVERRIDES = {
    'AUTRINHEMATINIC': {
        'generic_name1': 'Iron (98.6mg) + Cyanocobalamin (15mcg) + Folic Acid (1.5mg)',
        'manufacturer_name': 'Pfizer Limited',
        'pack_size_label': 'strip of 30 capsules'
    },
    'AUTRINXT': {
        'generic_name1': 'Ferrous Ascorbate + Folic Acid + Cyanocobalamin + Zinc',
        'manufacturer_name': 'Pfizer Limited',
        'pack_size_label': 'strip of 10 tablets'
    }
}

def extract_standard_form(name, pack_label=''):
    """Resolve raw form text into a canonical DOSAGE_FORMS key."""
    combined = (str(name) + ' ' + (str(pack_label) or '')).upper()
    for canonical, keywords in DOSAGE_FORMS.items():
        for kw in keywords:
            if re.search(r'\b' + re.escape(kw) + r'\b', combined):
                return canonical
    return 'UNKNOWN'

def extract_strength(name):
    if not name: return ""
    matches = re.findall(r'(\d+(?:\.\d+)?\s*(?:MG|ML|MCG|GM|G|IU|MIU|%|W/V|V/V|K))\b', str(name).upper())
    normalized = [re.sub(r'\s+', '', m) for m in matches]
    return "|".join(sorted(list(set(normalized))))

def exact_name_key(name):
    """Stable exact product key; never collapses dosage/variant names."""
    return re.sub(r'[^A-Z0-9]+', '', (name or '').upper())

class MedicineData:
    __slots__ = ['mrp', 'comp1', 'comp2', 'manufacturer', 'pack_size', 'form', 'confidence']
    def __init__(self, mrp=None, comp1='', comp2='', manufacturer='', pack_size='', form='', confidence=0):
        self.mrp = mrp
        self.comp1 = comp1
        self.comp2 = comp2
        self.manufacturer = manufacturer
        self.pack_size = pack_size
        self.form = form
        self.confidence = confidence

def main():
    print("=" * 75)
    print("  ULTRA-HIGH FIDELITY MEDICINE ENRICHMENT (v3)")
    print("  Form-Aware Matching for Absolute Accuracy")
    print("=" * 75)

    # ================================================================
    # STEP 1: Load sources
    # ================================================================
    print("\n[1/4] Loading data sources...")
    
    harvest_data = []
    if os.path.exists(HARVEST_FILE):
        with open(HARVEST_FILE, 'r') as f:
            harvest_data = json.load(f)
    print(f"  1mg harvest: {len(harvest_data):,} entries")

    community_data = []
    try:
        import urllib.request
        print("  Downloading community dataset...")
        req = urllib.request.Request(COMMUNITY_URL)
        with urllib.request.urlopen(req, timeout=120) as response:
            if response.status == 200:
                content = response.read().decode('utf-8')
                community_data = list(csv.DictReader(content.splitlines()))
                print(f"  Community dataset: {len(community_data):,} entries")
            else:
                print(f"  Community dataset: FAILED (Status {response.status})")
    except Exception as e:
        print(f"  Community dataset: FAILED ({e})")

    # ================================================================
    # STEP 2: Build Form-Aware Index
    # ================================================================
    print("\n[2/4] Building enrichment indexes...")

    # Community Index (Metadata Source)
    meta_norm = {}
    for row in community_data:
        name = row.get('name', '').strip().upper()
        if not name: continue
        data = MedicineData(
            comp1=row.get('short_composition1', '').strip(),
            comp2=row.get('short_composition2', '').strip(),
            manufacturer=row.get('manufacturer_name', '').strip(),
            pack_size=row.get('pack_size_label', '').strip(),
        )
        meta_norm[name] = data

    # 1mg Harvest Index (Pricing Source - ULTRA FIDELITY)
    price_composite = {} # (Root, Form) -> Data
    price_root_only = {}  # Root -> Data (only if single variant)
    price_exact = {}      # Exact product name -> Data (strict source match)
    price_salt_map = {}
    variants_per_root = defaultdict(set)
    form_mrps = defaultdict(list)
    all_mrps = []

    for item in harvest_data:
        name = item.get('name', '').strip().upper()
        if not name: continue
        mrp = item.get('mrp')
        if not mrp or mrp <= 0: continue
        
        root = normalize_brand_root(name)
        form = extract_standard_form(name, item.get('unit', ''))
        salt = item.get('salt', '').strip()
        manufacturer = item.get('manufacturer', '').strip()
        
        data = MedicineData(mrp=float(mrp), confidence=1, comp1=salt, manufacturer=manufacturer, pack_size=item.get('unit', ''))
        price_exact[exact_name_key(name)] = data
        
        # 1. Composite Match (ROOT + FORM) - Higher precision than exact string
        # TIE-BREAKING: Pick the higher price (Full size usually)
        key = (root, form)
        if key not in price_composite or mrp > price_composite[key].mrp:
            price_composite[key] = data
        variants_per_root[root].add(form)
        
        # 2. Root Index (Fallback)
        if root not in price_root_only or mrp > price_root_only[root].mrp:
            price_root_only[root] = data

        # 3. Salt + Strength Index
        strength = extract_strength(name) or extract_strength(salt)
        if salt and strength:
            for s in [p.strip() for p in salt.split('+')]:
                s_base = re.sub(r'\(.*?\)', '', s).strip().upper()
                s_strength = extract_strength(s) or strength
                if s_base and s_strength:
                    price_salt_map[f"{s_base}|{s_strength}"] = data

        form_mrps[form].append(float(mrp))
        all_mrps.append(float(mrp))

    form_medians = {f: round(statistics.median(ps), 2) for f, ps in form_mrps.items()}
    global_median = round(statistics.median(all_mrps), 2) if all_mrps else 100.0

    print(f"  Pricing composite index (Root+Form): {len(price_composite):,}")
    print(f"  Salt-Strength index (1mg): {len(price_salt_map):,}")

    # ================================================================
    # STEP 3: Ultra-Fidelity Enrichment Pass
    # ================================================================
    print(f"\n[3/4] Enriching master records...")

    stats = {
        'total': 0, 'price_refreshed': 0,
        'matches': defaultdict(int)
    }
    rows_out = []

    with open(MASTER_CSV, 'r', encoding='utf-8') as f_in:
        reader = csv.DictReader(f_in)
        fieldnames = reader.fieldnames
        for row in reader:
            stats['total'] += 1
            brand = row['brand_name'].strip()
            brand_upper = brand.upper()
            
            # --- PASS A: Metadata ---
            meta = meta_norm.get(brand_upper)
            if meta:
                if not row.get('generic_name1'): row['generic_name1'] = meta.comp1
                if not row.get('manufacturer_name'): row['manufacturer_name'] = meta.manufacturer
                if not row.get('pack_size_label'): row['pack_size_label'] = meta.pack_size

            # --- PASS B: Form-Aware Pricing ---
            best_price = None
            match_type = None

            root = normalize_brand_root(brand)
            form = extract_standard_form(brand, row.get('pack_size_label'))

            # 1. Exact product match is the only safe match for a strict catalog.
            # This prevents a different pack/form of the same brand from leaking in.
            if STRICT_1MG and exact_name_key(brand) in price_exact:
                best_price = price_exact[exact_name_key(brand)]
                match_type = 'exact_match'
            # 2. Composite (Root + Form) - compatibility mode only
            elif not STRICT_1MG and (root, form) in price_composite:
                best_price = price_composite[(root, form)]
                match_type = 'composite_match'
            
            # 2. Root match (Safe only if brand has NO other variants)
            elif not STRICT_1MG and root in price_root_only and len(variants_per_root[root]) == 1:
                best_price = price_root_only[root]
                match_type = 'root_exclusive'

            # 3. Salt + Strength match (High fidelity fallback)
            if best_price is None and not STRICT_1MG:
                salt_raw = row.get('generic_name1', '').strip()
                salt_base = re.sub(r'\(.*?\)', '', salt_raw).strip().upper()
                strength = extract_strength(brand) or extract_strength(salt_raw)
                if salt_base and strength:
                    for s_part in [p.strip() for p in salt_base.split('+')]:
                        key = f"{s_part}|{strength}"
                        if key in price_salt_map:
                            best_price = price_salt_map[key]
                            match_type = 'salt_strength'
                            break

            # --- Apply with Force Overwrite ---
            is_stale = row.get('mrp') in ('', '0', '0.0', '118', '25.06', '72') # Force override specific stale values
            # --- Apply Enrichment ---
            if root in MANUAL_OVERRIDES:
                ov = MANUAL_OVERRIDES[root]
                row['generic_name1'] = ov.get('generic_name1', row.get('generic_name1'))
                row['manufacturer_name'] = ov.get('manufacturer_name', row.get('manufacturer_name'))
                row['pack_size_label'] = ov.get('pack_size_label', row.get('pack_size_label'))

            if best_price:
                # Fill missing/poor metadata from the matched price record
                if (not row.get('generic_name1') or len(row['generic_name1']) < 3) and best_price.comp1:
                    row['generic_name1'] = best_price.comp1
                
                # Overwrite pack_size if it's just a generic form name or empty
                current_pack = row.get('pack_size_label', '').upper()
                if not current_pack or current_pack in DOSAGE_FORMS or current_pack in [v for l in DOSAGE_FORMS.values() for v in l]:
                    if best_price.pack_size:
                        row['pack_size_label'] = best_price.pack_size

                if not row.get('manufacturer_name') and best_price.manufacturer:
                    row['manufacturer_name'] = best_price.manufacturer
                
                # Apply manual manufacturer mapping if still missing
                if not row.get('manufacturer_name') and root in MANUAL_MANUFACTURERS:
                    row['manufacturer_name'] = MANUAL_MANUFACTURERS[root]

                if is_stale or best_price.confidence == 1:
                    row['mrp'] = str(best_price.mrp)
                    stats['price_refreshed'] += 1
                    stats['matches'][match_type] += 1

            # 4. Strict mode never fabricates a price from a median or another
            # product. Missing source data remains blank and is auditable.
            if STRICT_1MG and best_price is None:
                row['mrp'] = ''
                stats['matches']['unresolved_source'] += 1
            elif not STRICT_1MG and (not row.get('mrp') or row['mrp'] in ('0', '0.0')):
                row['mrp'] = str(form_medians.get(form, global_median))
                stats['matches']['median_fallback'] += 1

            rows_out.append(row)
            if stats['total'] % 100000 == 0:
                print(f"  Processed {stats['total']:,} records...")

    # ================================================================
    # STEP 4: Save & High-Fidelity Audit
    # ================================================================
    print(f"\n[4/4] Writing output to {OUTPUT_CSV}...")
    with open(OUTPUT_CSV, 'w', newline='', encoding='utf-8') as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(rows_out)

    print("\n" + "="*40)
    print(" ULTRA-FIDELITY AUDIT")
    print("="*40)
    
    audit_brands = ["Wysolone 10", "Ascoril LS Syrup", "Augmentin 625 Duo", "Autrin", "Autrin XT"]
    for ab in audit_brands:
        r = next((row for row in rows_out if ab.upper() in row['brand_name'].upper()), None)
        if r:
            print(f"  {r['brand_name']:<25} | MRP: ₹{r['mrp']:<8} | Variant: {extract_standard_form(r['brand_name'])}")

    print("\n--- PERFORMANCE SUMMARY ---")
    print(f"  Total records:         {stats['total']:>10,}")
    print(f"  Composite Matches:     {stats['matches']['composite_match']:>10,}")
    print(f"  Salt-based hits:       {stats['matches']['salt_strength']:>10,}")
    print(f"  Prices Corrected:      {stats['price_refreshed']:>10,}")
    print("=" * 75)

if __name__ == '__main__':
    main()
