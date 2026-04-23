#!/usr/bin/env python3
"""
Fast Priority Refresher — Fetches live 1mg prices for specific brands.
Targeting high-volume brands to ensure 100% accuracy for the most common drugs.
"""
import requests
import json
import re
import time
import os
from bs4 import BeautifulSoup

TARGETS_FILE = "/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/scripts/discrepancy_targets.txt"
HARVEST_FILE = "/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/scripts/mrp_harvest_clean.json"

def search_1mg(query):
    url = f"https://www.1mg.com/search/all?name={query.replace(' ', '%20')}"
    headers = {
        "User-Agent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    }
    try:
        resp = requests.get(url, headers=headers, timeout=10)
        if resp.status_code == 200:
            soup = BeautifulSoup(resp.text, 'html.parser')
            # 1mg search results are often in a specific container
            # We look for the first card and extract price and name
            cards = soup.select('[class*="style__container___"]')
            results = []
            for card in cards:
                name_tag = card.select_one('[class*="style__pro-title___"]')
                price_tag = card.select_one('[class*="style__price-tag___"]')
                unit_tag = card.select_one('[class*="style__pack-size___"]')
                
                if name_tag and price_tag:
                    name = name_tag.get_text().strip()
                    price_text = price_tag.get_text().strip()
                    unit = unit_tag.get_text().strip() if unit_tag else ""
                    
                    # Extract numeric price
                    price_match = re.search(r'₹(\d+\.?\d*)', price_text)
                    if price_match:
                        results.append({
                            "name": name,
                            "mrp": float(price_match.group(1)),
                            "unit": unit
                        })
            return results
    except Exception as e:
        print(f"Error searching for {query}: {e}")
    return []

def main():
    if not os.path.exists(TARGETS_FILE):
        print("No targets file found.")
        return

    with open(TARGETS_FILE, 'r') as f:
        targets = [line.strip() for line in f if line.strip()]

    print(f"Refreshing {len(targets)} priority brands...")
    
    def save_harvest(data):
        # Atomic write to avoid corruption if interrupted during save
        tmp_file = HARVEST_FILE + ".tmp"
        with open(tmp_file, 'w') as f:
            json.dump(data, f, indent=4)
        os.replace(tmp_file, HARVEST_FILE)
    
    # Load existing harvest
    if os.path.exists(HARVEST_FILE):
        with open(HARVEST_FILE, 'r') as f:
            harvest = json.load(f)
    else:
        harvest = []

    # Map name to index for easy update or tracking
    seen_names = {item['name'].upper(): i for i, item in enumerate(harvest)}
    
    new_data = []
    for brand in targets:
        print(f"  Searching 1mg for: {brand}...")
        found = search_1mg(brand)
        if found:
            for item in found:
                item_upper = item['name'].upper()
                if item_upper in seen_names:
                    # Update existing
                    harvest[seen_names[item_upper]]['mrp'] = item['mrp']
                    harvest[seen_names[item_upper]]['unit'] = item['unit']
                    print(f"    - Updated: {item['name']} -> ₹{item['mrp']}")
                else:
                    # Add new
                    harvest.append(item)
                    seen_names[item_upper] = len(harvest) - 1
                    new_data.append(item)
                    print(f"    - Added: {item['name']} -> ₹{item['mrp']}")
                
                # Progressive Save after every successful resolution
                save_harvest(harvest)
        else:
            print(f"    - No results for {brand}")
        
        # Anti-throttle
        time.sleep(2)

    # Final Save
    save_harvest(harvest)
    
    print(f"\nRefresh Complete. Updated/Added {len(new_data) + len(targets)} records.")

if __name__ == "__main__":
    main()
