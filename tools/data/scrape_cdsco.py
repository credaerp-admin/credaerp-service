import requests
from bs4 import BeautifulSoup
import csv
import sys

def scrape_cdsco_approvals(year=2024):
    """
    Scrapes the CDSCO website for new drug approvals and exports to CSV.
    Note: CDSCO often publishes PDF links; this script looks for direct data tables if available
    or provides the links to the documents.
    """
    url = f"https://cdscoonline.gov.in/CDSCO/Drugs"
    print(f"Accessing CDSCO at {url}...")
    
    try:
        response = requests.get(url, timeout=10)
        response.raise_for_status()
        soup = BeautifulSoup(response.text, 'html.parser')
        
        # This is a template for the scraping logic
        # Actual selectors depend on the current live site structure
        medicines = []
        
        # Example: looking for a table with class 'table'
        table = soup.find('table')
        if not table:
            print("No data table found on the main page. It might be behind a search or in a PDF.")
            print("Please download the official master list from CDSCO and use the Bulk Import tool.")
            return

        rows = table.find_all('row')
        for row in rows:
            cols = row.find_all('td')
            if len(cols) >= 2:
                medicines.append({
                    'brand_name': cols[0].text.strip(),
                    'generic_name': cols[1].text.strip(),
                    'hsn_code': '',
                    'category_name': 'TABLET'
                })

        filename = f"cdsco_approvals_{year}.csv"
        with open(filename, 'w', newline='') as f:
            writer = csv.DictWriter(f, fieldnames=['brand_name', 'generic_name', 'hsn_code', 'category_name'])
            writer.writeheader()
            writer.writerows(medicines)
        
        print(f"Successfully scraped {len(medicines)} records to {filename}")

    except Exception as e:
        print(f"Error during scraping: {e}")

if __name__ == "__main__":
    scrape_cdsco_approvals()
