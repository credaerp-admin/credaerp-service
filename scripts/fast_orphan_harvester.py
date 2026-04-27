import asyncio
import aiohttp
import json
import csv
import re
import os
from bs4 import BeautifulSoup
from datetime import datetime

# --- CONFIGURATION ---
ORPHANS_FILE = "orphans.csv"
HARVEST_FILE = "mrp_harvest.json"
STATE_FILE = "orphan_sync_state.json"
BATCH_SIZE = 50
CONCURRENT_REQUESTS = 10 

# --- SELECTORS & PARSING ---
def parse_apollo(html):
    """Extremely robust parsing for Apollo Next.js response."""
    try:
        # Apollo stores results in a JSON blob near the end or in the search list
        # We'll look for prices using regex as a secondary fallback if beautifulsoup fails
        soup = BeautifulSoup(html, 'html.parser')
        
        # Look for the first product container
        # Pattern: often contains "ProductCard_price"
        price_tags = soup.select('[class*="price"], [class*="Price"]')
        name_tags = soup.select('[class*="productName"], [class*="Name"]')
        
        if price_tags and name_tags:
            price_text = price_tags[0].get_text()
            name_text = name_tags[0].get_text()
            
            # Extract numeric price
            price_match = re.search(r'₹?\s?(\d+\.?\d*)', price_text)
            if price_match:
                return {
                    "name": name_text.strip(),
                    "price": float(price_match.group(1)),
                    "source": "Apollo"
                }
    except Exception:
        pass
    return None

def parse_1mg(html):
    """Parse 1mg search results."""
    try:
        # 1mg often has data in a JSON script tag or specific spans
        # Example: <span class="style__mrp_...__">MRP 650</span>
        soup = BeautifulSoup(html, 'html.parser')
        price_tag = soup.find(text=re.compile(r'MRP'))
        name_tag = soup.select_one('[class*="style__pro-title"]')
        
        if price_tag and name_tag:
            price_match = re.search(r'(\d+\.?\d*)', price_tag)
            if price_match:
                return {
                    "name": name_tag.get_text().strip(),
                    "price": float(price_match.group(1)),
                    "source": "1mg_Search"
                }
    except Exception:
        pass
    return None

async def fetch_price(session, brand):
    """Try multiple sources for a brand."""
    urls = [
        (f"https://www.apollopharmacy.in/search-medicines/{brand.replace(' ', '%20')}", parse_apollo),
        (f"https://www.1mg.com/search/all?name={brand.replace(' ', '%20')}", parse_1mg)
    ]
    
    headers = {
        "User-Agent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    }

    for url, parser in urls:
        try:
            async with session.get(url, headers=headers, timeout=10) as response:
                if response.status == 200:
                    html = await response.text()
                    result = parser(html)
                    if result:
                        return brand, result
        except Exception:
            continue
    return brand, None

async def main():
    # Load state
    start_index = 0
    if os.path.exists(STATE_FILE):
        with open(STATE_FILE, 'r') as f:
            start_index = json.load(f).get("index", 0)

    # Load orphans
    brands = []
    with open(ORPHANS_FILE, 'r') as f:
        reader = csv.DictReader(f)
        # De-duplicate brands for search
        seen = set()
        for row in reader:
            b = row['brand_name']
            if b not in seen:
                brands.append(b)
                seen.add(b)
    
    total_brands = len(brands)
    print(f"--- Starting Orphan Sweep for {total_brands} brands from index {start_index} ---")

    # Load existing harvest
    harvest_data = {}
    if os.path.exists(HARVEST_FILE):
        with open(HARVEST_FILE, 'r') as f:
            harvest_data = json.load(f)

    conn = aiohttp.TCPConnector(limit_per_host=2)
    async with aiohttp.ClientSession(connector=conn) as session:
        for i in range(start_index, total_brands, BATCH_SIZE):
            batch = brands[i : i + BATCH_SIZE]
            tasks = [fetch_price(session, brand) for brand in batch]
            
            results = await asyncio.gather(*tasks)
            
            found = 0
            for brand, data in results:
                if data:
                    harvest_data[brand.upper()] = {
                        "mrp": data['price'],
                        "scraped_at": datetime.now().isoformat(),
                        "source": data['source']
                    }
                    found += 1
            
            # Save progress
            with open(HARVEST_FILE, 'w') as f:
                json.dump(harvest_data, f, indent=4)
            
            with open(STATE_FILE, 'w') as f:
                json.dump({"index": i + BATCH_SIZE}, f)

            print(f"[{i}/{total_brands}] Batch complete. Found: {found}. Total Harvested: {len(harvest_data)}")
            
            # Anti-throttle
            await asyncio.sleep(2)

if __name__ == "__main__":
    asyncio.run(main())
