import sys
import json
def get_json_from_js(js_code: str, var_name: str) -> str:
    start_str = f"{var_name} = "
    start_idx = js_code.find(start_str)
    if start_idx == -1:
        return None
    start_idx += len(start_str)
    while start_idx < len(js_code) and js_code[start_idx] not in ('{', '['):
        start_idx += 1
    if start_idx >= len(js_code):
        return None
    depth = 0; in_string = False; escape_next = False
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
            if char == '{' or char == '[': depth += 1
            elif char == '}' or char == ']':
                depth -= 1
                if depth == 0: return js_code[start_idx:i+1]
    return None

html = open("/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/1mg_directory_dump.html").read()
json_str = get_json_from_js(html, "window.__INITIAL_STATE__")
data = json.loads(json_str)

skus = []
def find_skulist(obj):
    global skus
    if isinstance(obj, dict):
        if 'skuList' in obj and isinstance(obj['skuList'], list):
            skus.extend(obj['skuList'])
        for v in obj.values():
            find_skulist(v)
    elif isinstance(obj, list):
        for item in obj:
            find_skulist(item)
            
find_skulist(data)
print("Found skus length:", len(skus))
results = []
for sku in skus:
    if 'title' in sku and 'price' in sku:
        price_str = str(sku.get('price')).replace('₹', '').replace(',', '').strip()
        try:
            price_val = float(price_str)
            results.append({"name": sku.get("title").upper(), "mrp": price_val})
        except Exception as e:
            print(e)
print("Extracted:", len(results))
