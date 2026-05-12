#!/usr/bin/env python3
"""
Scrape OTC names from 1mg.com sitemaps.
Appends to existing CSV with CANONICAL HEADERS.
"""

import csv
import re
import sys
import time
import os
import requests
from xml.etree import ElementTree as ET

OUTPUT_CSV = sys.argv[1] if len(sys.argv) > 1 else "medicines_update.csv"

HEADERS = {"User-Agent": "ArogyaPOS-MedicineSyncBot/1.0"}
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
    for sub in [('Mg', 'mg'), ('Ml', 'ml'), ('Iu', 'IU'), ('D3', 'D3')]:
        name = name.replace(sub[0], sub[1])
    return name

def main():
    print(f"Scraping 1mg OTC Sitemap...")
    existing = set()
    try:
        with open(OUTPUT_CSV, 'r', encoding='utf-8') as f:
            reader = csv.reader(f)
            next(reader)
            for row in reader:
                if len(row) > 0: existing.add(row[0].upper())
    except: pass
    
    root = fetch_xml("https://www.1mg.com/sitemap.xml")
    if root is None: return
    
    otc_urls = [s.find("s:loc", NS).text for s in root.findall("s:sitemap", NS) if "sitemap_otc_" in s.find("s:loc", NS).text]
    
    # Prepare file
    file_exists = os.path.isfile(OUTPUT_CSV)
    
    with open(OUTPUT_CSV, 'a', newline='', encoding='utf-8') as f:
        writer = csv.writer(f)
        
        # Write header if new file
        if not file_exists or os.path.getsize(OUTPUT_CSV) == 0:
            writer.writerow(['brand_name', 'generic_name1', 'manufacturer_name', 'is_prescription_required', 'pack_size_label', 'category', 'hsn_code', 'mrp'])
        for i, sm_url in enumerate(otc_urls):
            print(f"[{i+1}/{len(otc_urls)}] {sm_url.split('/')[-1]}")
            sm_root = fetch_xml(sm_url)
            if sm_root is None: continue
            
            for url_elem in sm_root.findall("s:url", NS):
                loc = url_elem.find("s:loc", NS).text
                slug = loc.split('/')[-1]
                img_title = url_elem.find("image:image/image:title", NS)
                name = clean_name(slug, img_title.text if img_title is not None else None)
                
                if name.upper() in existing: continue
                existing.add(name.upper())
                
                writer.writerow([name, '', '', 'FALSE', '', 'otc', '', ''])
            time.sleep(0.2)

if __name__ == "__main__":
    main()
