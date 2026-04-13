import csv

def convert_seed():
    in_file = 'tools/data/medicines.csv'
    out_file = 'src/main/resources/data/medicine_master_seed.csv'

    with open(in_file, 'r', encoding='utf-8') as f_in, \
         open(out_file, 'w', encoding='utf-8', newline='') as f_out:
        
        reader = csv.DictReader(f_in)
        price_key = [k for k in reader.fieldnames if 'price' in k.lower()]
        price_key = price_key[0] if price_key else None

        fieldnames = [
            'brand_name', 'generic_name', 'hsn_code', 'category_name', 
            'manufacturer_name', 'drug_schedule', 'pack_size_label', 'mrp'
        ]
        
        writer = csv.DictWriter(f_out, fieldnames=fieldnames)
        writer.writeheader()

        for row in reader:
            try:
                # Optional filter: if row.get('Is_discontinued', '').lower() == 'true': continue
                comp1 = row.get('short_composition1', '').strip()
                comp2 = row.get('short_composition2', '').strip()
                generic = comp1
                if comp2 and comp2.lower() != 'null':
                    generic += ' + ' + comp2

                mrp_val = row.get(price_key, '').replace(',', '').strip() if price_key else ''

                writer.writerow({
                    'brand_name': row.get('name', '').upper(),
                    'generic_name': generic.upper(),
                    'hsn_code': '',
                    'category_name': row.get('type', '').upper(),
                    'manufacturer_name': row.get('manufacturer_name', '').upper(),
                    'drug_schedule': 'H',
                    'pack_size_label': row.get('pack_size_label', '').upper(),
                    'mrp': mrp_val
                })
            except Exception as e:
                pass

if __name__ == '__main__':
    convert_seed()
