#!/usr/bin/env python3
import csv
import os
import tempfile
import unittest

from build_1mg_catalog import build
from scrape_1mg_details import parse_product_page
from validate_1mg_catalog import validate


class DetailScraperTest(unittest.TestCase):
    def test_extracts_exact_product_commercial_fields(self):
        html = '''<h1>Reswas Cough Syrup Sugar Free</h1>
        <script type="application/ld+json">{
          "drug": {"@type":"Drug", "name":"Reswas Cough Syrup Sugar Free",
          "activeIngredient":"Chlorpheniramine Maleate+Levodropropizine",
          "dosageForm":"Syrup", "marketer":{"legalName":"Dr Reddy's Laboratories Ltd"},
          "offers":{"price":163.44}}
        }</script><div>120 ml Syrup</div><div>MRP ₹163.44</div>'''
        row = parse_product_page(html, "https://www.1mg.com/drugs/reswas-cough-syrup-sugar-free-964858")
        self.assertEqual(row["mrp"], "163.44")
        self.assertEqual(row["pack_size_label"], "120 ml Syrup")
        self.assertEqual(row["net_content"], "120 ml")
        self.assertEqual(row["unit_symbol"], "ML")
        self.assertEqual(row["source_product_id"], "964858")
        self.assertEqual(row["scrape_status"], "ok")

    def test_validator_rejects_partial_rows(self):
        with tempfile.NamedTemporaryFile(mode="w", suffix=".csv", encoding="utf-8", newline="") as handle:
            writer = csv.DictWriter(handle, fieldnames=["brand_name", "generic_name1", "manufacturer_name",
                                                        "pack_size_label", "mrp", "source_url", "scrape_status"])
            writer.writeheader()
            writer.writerow({"brand_name":"Incomplete", "source_url":"https://www.1mg.com/drugs/incomplete-1",
                             "scrape_status":"partial"})
            handle.flush()
            self.assertTrue(validate(handle.name))

    def test_catalog_builder_publishes_only_verified_rows(self):
        fields = [
            "brand_name", "generic_name1", "generic_name2", "is_discontinued",
            "manufacturer_name", "category_name", "pack_size_label", "unit_name",
            "unit_symbol", "mrp", "ratio", "net_content", "source_url",
            "source_product_id", "source_fetched_at", "scrape_status", "missing_fields",
            "scrape_error", "selling_price",
        ]
        with tempfile.TemporaryDirectory() as directory:
            shard = os.path.join(directory, "shard.csv")
            output = os.path.join(directory, "catalog.csv")
            exceptions = os.path.join(directory, "exceptions.csv")
            with open(shard, "w", newline="", encoding="utf-8") as handle:
                writer = csv.DictWriter(handle, fieldnames=fields)
                writer.writeheader()
                writer.writerow({
                    "brand_name": "Exact Syrup", "generic_name1": "Salt",
                    "manufacturer_name": "Maker", "pack_size_label": "100 ml Syrup",
                    "unit_name": "ML", "unit_symbol": "ML", "mrp": "10.00",
                    "source_url": "https://www.1mg.com/drugs/exact-1", "scrape_status": "ok",
                })
                writer.writerow({
                    "brand_name": "Gone", "source_url": "https://www.1mg.com/drugs/gone-2",
                    "scrape_status": "unavailable", "scrape_error": "404",
                })
            stats = build([shard], output, exceptions, expected_count=2)
            self.assertEqual(stats["published"], 1)
            with open(output, newline="", encoding="utf-8") as handle:
                self.assertEqual(len(list(csv.DictReader(handle))), 1)
            with open(exceptions, newline="", encoding="utf-8") as handle:
                self.assertEqual(len(list(csv.DictReader(handle))), 1)


if __name__ == "__main__":
    unittest.main()
