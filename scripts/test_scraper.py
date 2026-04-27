import sys
import json
import re

def test_fetch():
    # Read from the dump file first
    with open('/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/1mg_directory_dump.html', 'r', encoding='utf-8') as f:
        html = f.read()
        
    print(f"HTML length: {len(html)}")
    
    # Extract JSON state - splitting is safer than complex regex due to semi-colons
    parts = html.split('window.__INITIAL_STATE__ = ')
    if len(parts) < 2:
        print("Could not find INITIAL_STATE")
        return
        
    data_str = parts[1]
    
    # Try to find the end of the JSON object
    # It usually ends right before another script or variable assignment
    end_idx1 = data_str.rfind('};')
    end_idx2 = data_str.rfind('}</script>')
    
    if end_idx1 != -1:
        data_str = data_str[:end_idx1+1]
    elif end_idx2 != -1:
        data_str = data_str[:end_idx2+1]
        
    print(f"Found JSON string length: {len(data_str)}")
    
    try:
        data = json.loads(data_str)
        print("JSON decoded successfully!")
    except json.JSONDecodeError as e:
        print(f"JSON decode error: {e}")
        # Save problematic string for debugging
        with open('debug_json.txt', 'w') as f:
            f.write(data_str)
        return
    
    # Find the pagination total pages
    total_pages = 1
    skus = []
    
    def find_keys(obj):
        nonlocal total_pages, skus
        if isinstance(obj, dict):
            if 'paginationStatus' in obj and 'totalPages' in obj['paginationStatus']:
                total_pages = obj['paginationStatus']['totalPages']
                print("Total Pages Found:", total_pages)
            if 'skuList' in obj and isinstance(obj['skuList'], list):
                skus = obj['skuList']
                print("Found skuList with", len(skus), "items")
            for k, v in obj.items():
                find_keys(v)
        elif isinstance(obj, list):
            for item in obj:
                find_keys(item)
    
    find_keys(data)
    
    for sku in skus[:3]:
        print(f"Title: {sku.get('title')}, Price: {sku.get('price')}, Salt: {sku.get('shortComposition')}, Unit: {sku.get('packSizeLabel')}")

if __name__ == "__main__":
    test_fetch()
