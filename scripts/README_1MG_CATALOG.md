# 1mg medicine catalog pipeline

The GitHub Actions workflow is the production path. It shards both the drugs
and OTC sitemaps, fetches every detail page, and publishes only verified rows
to the `medicines-catalog` repository. The catalog repository is the SSOT.

For a local run, the detail scraper first reads the 1mg sitemap, then fetches
each product page and extracts the page's Schema.org `Drug` payload and
visible pack text.

```bash
python3 scripts/scrape_1mg_details.py updates/medicines_update.csv \
  --kind drugs --delay 0.8 --retries 3
python3 scripts/validate_1mg_catalog.py updates/medicines_update.csv
```

To build an import artifact from CI shards:

```bash
python3 scripts/build_1mg_catalog.py output/shards/*.csv \
  --output output/medicines_latest.csv \
  --exceptions output/medicines_1mg_exceptions.csv
```

For OTC products use `--kind otc`. `scrape_1mg_sitemap.py` and
`scrape_1mg_otc.py` remain compatibility entry points, but both now invoke the
detail scraper.

The scraper is resumable. It stores `source_url`, `source_product_id`, fetch
status, missing fields, and errors. A page with missing data is marked
`partial`; a failed request is marked `failed`. Re-run with `--retry-failed`
after fixing connectivity. It never fills missing MRP, composition, pack
size, or manufacturer from another product.

The validator and merge gate are intentionally fail-closed. Partial or failed
rows cannot be published; unavailable 1mg pages are recorded in the exception
file and excluded from the SSOT import rather than filled with a median or
guessed value. The importer rejects source-backed rows that are not `ok` and
does not retain stale pack/unit/net-content values when a verified 1mg row is
updated.
