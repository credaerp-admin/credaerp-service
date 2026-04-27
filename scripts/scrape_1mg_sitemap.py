#!/usr/bin/env python3
"""
Scrape medicine names from 1mg.com sitemaps.
Generates a CSV with CANONICAL HEADERS for ArogyaPOS.
"""

import csv
import re
import sys
import time
import requests
from xml.etree import ElementTree as ET

SITEMAP_INDEX_URL = "https://www.1mg.com/sitemap.xml"
OUTPUT_CSV = sys.argv[1] if len(sys.argv) > 1 else "medicines_update.csv"

HEADERS = {
    "User-Agent": "ArogyaPOS-MedicineSyncBot/1.0",
}

NS = {"s": "http://www.sitemaps.org/schemas/sitemap/0.9", "image": "http://www.google.com/schemas/sitemap-image/1.1"}

def fetch_xml(url):
    try:
        resp = requests.get(url, headers=HEADERS, timeout=30)
        resp.raise_for_status()
        return ET.fromstring(resp.content)
    except: return None

def clean_name(slug, image_title):
    if image_title: return image_title.strip()
    slug = re.sub(r'-\d+$', '', slug)
    name = slug.replace('-', ' ').strip().title()
    for sub in [('Mg', 'mg'), ('Ml', 'ml'), ('Iu', 'IU'), ('Sr', 'SR'), ('Er', 'ER'), ('Md', 'MD'), ('Dt', 'DT'), ('D3', 'D3')]:
        name = name.replace(sub[0], sub[1])
    return name

def get_form(name):
    for f in ['Tablet', 'Capsule', 'Syrup', 'Drops', 'Injection', 'Cream', 'Gel', 'Suspension', 'Spray']:
        if f.lower() in name.lower(): return f
    return 'Tablet'

def main():
    print(f"Scraping 1mg Drug Sitemap...")
    root = fetch_xml(SITEMAP_INDEX_URL)
    if root is None: return
    
    drug_sitemaps = [s.find("s:loc", NS).text for s in root.findall("s:sitemap", NS) if "sitemap_drugs_" in s.find("s:loc", NS).text]
    
    with open(OUTPUT_CSV, 'w', newline='', encoding='utf-8') as f:
        writer = csv.writer(f)
        # EXACT CANONICAL HEADERS EXPECTED BY ArogyaPOS MedicineMasterDAO
        writer.writerow(['brand_name', 'generic_name1', 'generic_name2', 'is_discontinued', 'manufacturer_name', 'category_name', 'pack_size_label', 'mrp'])
        
        seen = set()
        for i, sm_url in enumerate(drug_sitemaps):
            print(f"[{i+1}/{len(drug_sitemaps)}] {sm_url.split('/')[-1]}")
            sm_root = fetch_xml(sm_url)
            if sm_root is None: continue
            
            for url_elem in sm_root.findall("s:url", NS):
                loc = url_elem.find("s:loc", NS).text
                slug = loc.split('/')[-1]
                img_title = url_elem.find("image:image/image:title", NS)
                name = clean_name(slug, img_title.text if img_title is not None else None)
                
                if name.upper() in seen: continue
                seen.add(name.upper())
                
                writer.writerow([name, '', '', 'FALSE', '', 'allopathy', get_form(name), ''])
            time.sleep(0.2)

if __name__ == "__main__":
    main()
