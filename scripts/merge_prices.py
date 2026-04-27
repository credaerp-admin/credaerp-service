#!/usr/bin/env python3
"""
Merge community price data and official 1mg harvested prices into the 600k catalog.
"""
import csv
import sys
import json
import requests
import os

MASTER_CSV = "/Users/saikatmac/ArogyaPOS/updates/medicines_update_applied_20260420_142343.csv"
PRICE_SOURCE_URL = "https://raw.githubusercontent.com/junioralive/Indian-Medicine-Dataset/main/DATA/updated_indian_medicine_data.csv"
HARVEST_FILE = "/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/scripts/mrp_harvest.json"
OUTPUT_CSV = "/Users/saikatmac/ArogyaPOS/updates/medicines_update.csv"

def normalize_brand(name):
    if not name: return ""
    import re
    # Convert to uppercase
    s = name.strip().upper()
    
    # 1. Expand standard noise list
    noise_words = [
        'TABLET', 'CAPSULE', 'STRIP', 'PACK', 'SYRUP', 'DROPS', 'INJECTION', 'SOLUTION', 'CREAM', 'GEL', 'OINTMENT', 
        'MG', 'ML', 'L', 'GM', 'G', 'K', 'IU', 'USP', 'BP', 'IP', 'W/V', 'V/V', 'MD', 'SR', 'CR', 'ER', 'MR', 'PR', 'SL', 'TR',
        'TABLETS', 'CAPSULES', 'STRIPS', 'PACKS', 'SUSPENSION', 'OINT', 'INJ', 'DROP', 'PC', 'PCS', 'PIECE', 'PIECES', 'TAB', 'CAP',
        'LIQUID', 'EMULSION', 'PASTE', 'FORTE', 'PLUS', 'EX', 'JR', 'ADULT', 'PEDIATRIC', 'KID', 'DT', 'DS', 'LX', 'FX', 'AX',
        'RESPULES', 'SACHET', 'SPRAY', 'LOTION', 'WASH', 'SOAP', 'SHAMPOO', 'POWDER', 'INHALER', 'ROTACAP', 'PEN', 'PFS', 'F.C.', 
        'DISPERSIBLE', 'SUGAR FREE', 'S.F.', 'M.P.S.', 'H.A.', 'FILM COATED', 'SOFTGEL', 'DISINTEGRATING', 'MOUTH DISSOLVING'
    ]
    
    # Remove noise words (escaped for regex)
    pattern = r'\b(' + '|'.join(re.escape(word) for word in noise_words) + r')\b'
    s = re.sub(pattern, '', s)
    
    # 2. Extract digits separately to ensure "PAN 40" matches "PAN 40" even if spacing changes
    # but keep them in order.
    s = re.sub(r'[^A-Z0-9]', '', s)
    
    return s

def main():
    price_map = {}
    
    # 1. Load Community References First
    print("Downloading community price data...")
    try:
        resp = requests.get(PRICE_SOURCE_URL, timeout=60)
        resp.raise_for_status()
        price_lines = resp.text.splitlines()
        price_data = list(csv.DictReader(price_lines))
        print(f"Loaded {len(price_data)} community reference prices.")
        for row in price_data:
            raw_name = row.get('name', '').strip()
            norm_name = normalize_brand(raw_name)
            mrp = row.get('price', '').strip()
            if norm_name and mrp and mrp not in ('0', '0.0'):
                price_map[norm_name] = mrp
    except Exception as e:
        print(f"Failed to fetch community prices: {e}")

    # 2. Overlay Official Harvested Prices (ABSOLUTE PRIORITY - 2024 DATA)
    if os.path.exists(HARVEST_FILE):
        print(f"Loading official 1mg harvested prices (2024) from {HARVEST_FILE}...")
        try:
            with open(HARVEST_FILE, 'r') as f:
                harvest_data = json.load(f)
            
            print(f"Loaded {len(harvest_data)} official harvested prices.")
            for row in harvest_data:
                raw_name = row.get('name', '').strip()
                norm_name = normalize_brand(raw_name)
                mrp = str(row.get('mrp', '')).strip()
                
                # Overwrite community data with 1mg data if overlap exists
                if norm_name and mrp and mrp not in ('0', '0.0'):
                    price_map[norm_name] = mrp
        except Exception as e:
            print(f"Failed to parse harvested prices: {e}")
    else:
        print("No local harvested prices found. Skipping official overlay.")

    print(f"Processing 600k master records using Universal Smart Merge...")
    with open(MASTER_CSV, 'r', encoding='utf-8') as f_in, \
         open(OUTPUT_CSV, 'w', newline='', encoding='utf-8') as f_out:
        
        reader = csv.DictReader(f_in)
        writer = csv.DictWriter(f_out, fieldnames=reader.fieldnames)
        writer.writeheader()
        
        found_count = 0
        total_count = 0
        for row in reader:
            total_count += 1
            raw_brand = row['name'].strip()
            norm_brand = normalize_brand(raw_brand)
            
            if norm_brand in price_map:
                row['mrp'] = price_map[norm_brand]
                found_count += 1

            writer.writerow(row)

    print(f"Universal Merge Complete!")
    print(f"Total Master Records: {total_count}")
    print(f"Prices Linked (Combined): {found_count} (Hit Rate: {found_count/total_count:.1%})")
    print(f"Saved to: {OUTPUT_CSV}")
    print("Delete /Users/saikatmac/ArogyaPOS/updates/medicine_sync_state.properties to trigger DB import.")

if __name__ == "__main__":
    main()
