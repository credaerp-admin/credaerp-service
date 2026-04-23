import json
import test_extract2
html = open("/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/1mg_directory_dump.html").read()
json_str = test_extract2.get_json_from_js(html, "window.__INITIAL_STATE__")
data = json.loads(json_str)

arrs = []
def find_arrays(obj, path=""):
    if isinstance(obj, dict):
        for k, v in obj.items():
            find_arrays(v, f"{path}.{k}")
    elif isinstance(obj, list):
        if len(obj) > 0 and isinstance(obj[0], dict) and 'skuId' in obj[0]:
            print(f"Found match at {path} with length {len(obj)}")
        find_arrays(obj[0] if len(obj) > 0 else None, f"{path}[0]")

find_arrays(data)
