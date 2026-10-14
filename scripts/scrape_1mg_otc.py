#!/usr/bin/env python3
"""Backward-compatible OTC entry point for the detail-page scraper."""

import sys

from scrape_1mg_details import main


if __name__ == "__main__":
    raise SystemExit(main([*sys.argv[1:], "--kind", "otc"]))
