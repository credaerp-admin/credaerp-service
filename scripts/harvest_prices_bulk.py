import sys
import json
import asyncio
import aiohttp
import random
import time
import os

ALPHABETS = "abcdefghijklmnopqrstuvwxyz"

# SLOW AND STEALTHY SETTINGS
MAX_CONCURRENCY = 2  # Only process 2 pages at a time to mimic human speed
MIN_DELAY = 2.0      # Minimum seconds to wait between requests
MAX_DELAY = 5.0      # Maximum seconds to wait between requests

USER_AGENTS = [
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36",
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36",
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Edge/123.0.0.0 Safari/537.36",
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15"
]

def get_json_from_js(js_code: str, var_name: str) -> str:
    """Extract a JSON object assigned to a JS variable by balancing brackets."""
    start_str = f"{var_name} = "
    start_idx = js_code.find(start_str)
    if start_idx == -1:
        return None
    
    start_idx += len(start_str)
    
    while start_idx < len(js_code) and js_code[start_idx] not in ('{', '['):
        start_idx += 1
        
    if start_idx >= len(js_code):
        return None
        
    depth = 0
    in_string = False
    escape_next = False
    
    for i in range(start_idx, len(js_code)):
        char = js_code[i]
        if escape_next:
            escape_next = False
            continue
        if char == '\\':
            escape_next = True
            continue
        if char == '"':
            in_string = not in_string
            continue
            
        if not in_string:
            if char == '{' or char == '[':
                depth += 1
            elif char == '}' or char == ']':
                depth -= 1
                if depth == 0:
                    return js_code[start_idx:i+1]
    return None

async def fetch_page(session, semaphore, url, retries=3):
    async with semaphore:
        # Random sleep to mimic human browsing
        await asyncio.sleep(random.uniform(MIN_DELAY, MAX_DELAY))
        
        headers = {
            "User-Agent": random.choice(USER_AGENTS),
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
            "Accept-Language": "en-US,en;q=0.5",
            "Connection": "keep-alive",
            "Sec-Fetch-Dest": "document",
            "Sec-Fetch-Mode": "navigate",
            "Sec-Fetch-Site": "none",
            "Sec-Fetch-User": "?1",
            "Upgrade-Insecure-Requests": "1"
        }
        for attempt in range(retries):
            try:
                async with session.get(url, headers=headers, timeout=20) as response:
                    if response.status == 200:
                        html = await response.text()
                        if "window.__INITIAL_STATE__" in html:
                            return html
                        else:
                            # 200 OK but blocked by CAPTCHA/WAF usually hides the script
                            print(f"[Block Detected] No INITIAL_STATE on {url}. Retrying ({attempt+1}/{retries})...")
                            await asyncio.sleep(10 * (attempt + 1))
                            continue
                    elif response.status in (403, 429, 503):
                        print(f"[{response.status}] Blocked on {url}. Sleeping {20*(attempt+1)}s...")
                        await asyncio.sleep(20 * (attempt + 1))
                        continue
                    else:
                        return None
            except Exception as e:
                await asyncio.sleep(5)
                continue
        return None

def extract_medicines(html):
    if not html: return []
    json_str = get_json_from_js(html, "window.__INITIAL_STATE__")
    if not json_str: return []
        
    try:
        data = json.loads(json_str)
    except json.JSONDecodeError:
        return []
        
    skus = []
    def find_skulist(obj):
        nonlocal skus
        if isinstance(obj, dict):
            if 'medicines' in obj and isinstance(obj['medicines'], list):
                skus.extend(obj['medicines'])
            if 'skuList' in obj and isinstance(obj['skuList'], list):
                skus.extend(obj['skuList'])
            for k, v in obj.items():
                find_skulist(v)
        elif isinstance(obj, list):
            for item in obj:
                find_skulist(item)
                
    find_skulist(data)
    
    results = []
    for sku in skus:
        if 'title' in sku and 'price' in sku:
            price_str = str(sku.get('price')).replace('₹', '').replace(',', '').strip()
            try:
                price_val = float(price_str)
                manufacturer = sku.get("manufacturer_name") or sku.get("manufacturerName") or sku.get("brand") or sku.get("manufacturer", "")
                results.append({
                    "name": sku.get("title").upper(),
                    "mrp": price_val,
                    "salt": sku.get("shortComposition", ""),
                    "unit": sku.get("packSizeLabel", ""),
                    "manufacturer": manufacturer
                })
            except ValueError:
                pass
    return results

async def main():
    print("Starting Stealth Price Harvester...")
    
    alphabets_to_process = ALPHABETS
    if len(sys.argv) > 1:
        args = "".join(sys.argv[1:]).lower()
        alphabets_to_process = "".join([c for c in args if c in ALPHABETS])
        if not alphabets_to_process:
            alphabets_to_process = ALPHABETS
    
    print(f"Targeting alphabets: {alphabets_to_process.upper()}")
    
    results = []
    # Load previously harvested data if it exists so we don't start from 0
    if os.path.exists('mrp_harvest.json'):
        try:
            with open('mrp_harvest.json', 'r') as f:
                results = json.load(f)
            print(f"Resuming with {len(results)} previously harvested prices.")
        except Exception:
            pass

    semaphore = asyncio.Semaphore(MAX_CONCURRENCY)
    
    async with aiohttp.ClientSession() as session:
        semaphore = asyncio.Semaphore(MAX_CONCURRENCY)
        total_fetched = 0
        last_saved_count = len(results)
        
        # Determine already processed alphabets to skip ahead if resuming
        processed_chars = set()
        for item in results:
            if item.get('name'):
                processed_chars.add(item['name'][0].lower())
        
        for char in alphabets_to_process:
            # Skip if we already have data for this character
            if char in processed_chars:
                print(f"--- Skipping Alphabet {char.upper()} (Already harvested) ---")
                continue
            
            alphabet_consecutive_fails = 0
            print(f"--- Starting Alphabet {char.upper()} ---")
            
            for p in range(1, 350):
                url = f"https://www.1mg.com/drugs-all-medicines?label={char}&page={p}"
                html = await fetch_page(session, semaphore, url)
                
                if html:
                    extracted = extract_medicines(html)
                    if extracted:
                        results.extend(extracted)
                        total_fetched += len(extracted)
                        alphabet_consecutive_fails = 0
                        print(f"[{char.upper()}-Pg{p}] Success! Extracted {len(extracted)} items. Session Total: {total_fetched}")
                    else:
                        alphabet_consecutive_fails += 1
                        print(f"[{char.upper()}-Pg{p}] No items found. Fail count: {alphabet_consecutive_fails}")
                else:
                    alphabet_consecutive_fails += 1
                    print(f"[{char.upper()}-Pg{p}] Page fetch failed or Blocked. Fail count: {alphabet_consecutive_fails}")
                
                # Periodically save the state every 100 items
                if len(results) >= last_saved_count + 100:
                    with open('mrp_harvest.json', 'w') as f:
                        json.dump(results, f, indent=2)
                    last_saved_count = len(results)
                    print(f"--- Autosaved {len(results)} total items to mrp_harvest.json ---")

                # If we hit 2 empty pages, the alphabet is finished
                if alphabet_consecutive_fails >= 2:
                    print(f"--- Alphabet {char.upper()} ended at page {p-1}. Moving to next. ---")
                    break

    # Final Save
    with open('mrp_harvest.json', 'w') as f:
        json.dump(results, f, indent=2)
    print("Harvest iteration complete!")

if __name__ == "__main__":
    asyncio.run(main())
