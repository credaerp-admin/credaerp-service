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

import time
html = open("/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/1mg_directory_dump.html").read()
print("HTML loaded", len(html))
start = time.time()
res = get_json_from_js(html, "window.__INITIAL_STATE__")
print(res[:100] if res else "None", time.time() - start)
