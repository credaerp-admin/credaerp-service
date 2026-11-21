#!/usr/bin/env python3
"""
sync_1mg_catalog.py
-------------------
Resumable background crawler that:
  1. Iterates through all 1mg drug & OTC sitemaps.
  2. Fetches each product page and extracts JSON-LD schema (Drug / Product).
  3. Updates medicine_master.mrp, manufacturer_name, salt_composition.
  4. Syncs changes to the item table (selling_price, generic_name, manufacturer_id).
  5. Writes progress to a local SQLite state DB so it can be stopped and resumed anytime.

Usage:
  python3 sync_1mg_catalog.py [--workers N] [--delay-ms MS] [--limit N]

Requirements:
  pip install requests psycopg2-binary lxml beautifulsoup4
"""

import argparse
import json
import logging
import random
import re
import sqlite3
import sys
import threading
import time
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone
from pathlib import Path

import psycopg2
import requests
from bs4 import BeautifulSoup

# ---------------------------------------------------------------------------
# Configuration
# ---------------------------------------------------------------------------

DB_HOST = "127.0.0.1"
DB_PORT = 5432
DB_NAME = "pos_db"
DB_USER = "postgres"
DB_PASS = "postgres"
TENANT_ID = 1

STATE_DB_PATH = Path(__file__).parent / "sync_1mg_state.db"
LOG_PATH = Path(__file__).parent / "sync_1mg_catalog.log"

DRUG_SITEMAPS = [f"https://www.1mg.com/sitemap_drugs_{i}.xml" for i in range(1, 79)]
OTC_SITEMAPS  = [f"https://www.1mg.com/sitemap_otc_{i}.xml"   for i in range(1, 60)]

HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
        "AppleWebKit/537.36 (KHTML, like Gecko) "
        "Chrome/120.0.0.0 Safari/537.36"
    ),
    "Accept-Language": "en-IN,en;q=0.9",
}

REQUEST_TIMEOUT = 20   # seconds
MIN_DELAY_MS    = 300  # milliseconds between requests (polite crawl)
MAX_RETRIES     = 3

# ---------------------------------------------------------------------------
# Logging
# ---------------------------------------------------------------------------

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(message)s",
    handlers=[
        logging.FileHandler(LOG_PATH),
        logging.StreamHandler(sys.stdout),
    ],
)
logger = logging.getLogger("sync_1mg")

# ---------------------------------------------------------------------------
# State DB (SQLite)
# ---------------------------------------------------------------------------

_state_lock = threading.Lock()


def init_state_db() -> sqlite3.Connection:
    """Create / open the local progress state database (thread-safe)."""
    conn = sqlite3.connect(str(STATE_DB_PATH), check_same_thread=False)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS sitemap_progress (
            sitemap_url TEXT PRIMARY KEY,
            status      TEXT DEFAULT 'pending',   -- pending | done | error
            updated_at  TEXT
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS url_progress (
            url         TEXT PRIMARY KEY,
            sitemap_url TEXT,
            status      TEXT DEFAULT 'pending',   -- pending | done | skipped | error
            updated_at  TEXT
        )
    """)
    conn.commit()
    return conn


def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def mark_sitemap(state_conn: sqlite3.Connection, sitemap_url: str, status: str):
    with _state_lock:
        state_conn.execute(
            "INSERT OR REPLACE INTO sitemap_progress (sitemap_url, status, updated_at) VALUES (?, ?, ?)",
            (sitemap_url, status, _now_iso()),
        )
        state_conn.commit()


def get_sitemap_status(state_conn: sqlite3.Connection, sitemap_url: str) -> str:
    with _state_lock:
        row = state_conn.execute(
            "SELECT status FROM sitemap_progress WHERE sitemap_url = ?", (sitemap_url,)
        ).fetchone()
    return row[0] if row else "pending"


def mark_url(state_conn: sqlite3.Connection, url: str, sitemap_url: str, status: str):
    with _state_lock:
        state_conn.execute(
            "INSERT OR REPLACE INTO url_progress (url, sitemap_url, status, updated_at) VALUES (?, ?, ?, ?)",
            (url, sitemap_url, status, _now_iso()),
        )
        state_conn.commit()


def get_url_status(state_conn: sqlite3.Connection, url: str) -> str:
    with _state_lock:
        row = state_conn.execute(
            "SELECT status FROM url_progress WHERE url = ?", (url,)
        ).fetchone()
    return row[0] if row else "pending"

# ---------------------------------------------------------------------------
# 1mg Scraping Helpers
# ---------------------------------------------------------------------------

def fetch_with_retry(url: str, delay_ms: int) -> requests.Response | None:
    """GET a URL with retry and polite delay."""
    for attempt in range(1, MAX_RETRIES + 1):
        try:
            time.sleep(delay_ms / 1000.0 + random.uniform(0, 0.2))
            resp = requests.get(url, headers=HEADERS, timeout=REQUEST_TIMEOUT)
            if resp.status_code == 200:
                return resp
            if resp.status_code == 429:
                wait = 60 * attempt
                logger.warning("429 rate-limit on %s — waiting %ds", url, wait)
                time.sleep(wait)
            elif resp.status_code in (404, 410):
                return None   # skip gracefully
            else:
                logger.warning("HTTP %d for %s (attempt %d)", resp.status_code, url, attempt)
        except requests.RequestException as exc:
            logger.warning("Request error for %s (attempt %d): %s", url, attempt, exc)
        time.sleep(2 ** attempt)
    return None


def fetch_sitemap_urls(sitemap_url: str, delay_ms: int) -> list[str]:
    """Parse a sitemap XML and return all <loc> URLs."""
    resp = fetch_with_retry(sitemap_url, delay_ms)
    if not resp:
        return []
    urls = []
    try:
        root = ET.fromstring(resp.content)
        ns = {"sm": "http://www.sitemaps.org/schemas/sitemap/0.9"}
        for loc in root.findall(".//sm:loc", ns):
            if loc.text:
                urls.append(loc.text.strip())
    except ET.ParseError as exc:
        logger.error("Failed to parse sitemap %s: %s", sitemap_url, exc)
    return urls


def extract_product_data(html: str, url: str) -> dict | None:
    """
    Extract product details from 1mg HTML page.
    Handles both Rx drugs ('schema':{'drug':...}) and OTC products ('schema':{'product':...})
    as well as standard <script type='application/ld+json'>.
    """
    data = None

    # 1. Try embedded Redux schema for Drug or Product
    for key in ['"schema":{"drug":', '"schema":{"product":']:
        pos = html.find(key)
        if pos != -1:
            start = pos + len(key)
            depth = 0
            for i in range(start, min(start + 50000, len(html))):
                if html[i] == '{':
                    depth += 1
                elif html[i] == '}':
                    depth -= 1
                    if depth == 0:
                        try:
                            data = json.loads(html[start:i + 1])
                        except Exception:
                            pass
                        break
            if data:
                break

    # 2. Fallback to standard <script type="application/ld+json">
    if not data:
        soup = BeautifulSoup(html, "html.parser")
        for tag in soup.find_all("script", type="application/ld+json"):
            try:
                d = json.loads(tag.string or "")
                if isinstance(d, list):
                    d = d[0]
                schema_type = d.get("@type", "")
                if schema_type in ("Drug", "Product", "MedicalSubstance"):
                    data = d
                    break
            except Exception:
                continue

    if not data:
        return None

    name = data.get("name", "").strip()
    if not name:
        return None

    # MRP: extract unrounded exact MRP via regex first, fallback to offers.price
    mrp = None
    mrp_m = re.search(r'\"mrp\"\s*:\s*([0-9]+\.?[0-9]*)', html)
    if mrp_m:
        try:
            mrp = float(mrp_m.group(1))
        except ValueError:
            mrp = None

    if mrp is None:
        offers = data.get("offers", {})
        if isinstance(offers, list):
            offers = offers[0] if offers else {}
        price_val = offers.get("price") or offers.get("highPrice")
        if isinstance(price_val, (int, float)):
            mrp = float(price_val)
        elif isinstance(price_val, str):
            try:
                mrp = float(price_val.replace(",", "").strip())
            except ValueError:
                mrp = None

    # Manufacturer / Marketer
    manufacturer = ""
    mfg_raw = data.get("marketer") or data.get("manufacturer") or data.get("brand") or {}
    if isinstance(mfg_raw, list):
        mfg_raw = mfg_raw[0] if mfg_raw else {}
    if isinstance(mfg_raw, dict):
        manufacturer = (mfg_raw.get("legalName") or mfg_raw.get("name") or "").strip()
    elif isinstance(mfg_raw, str):
        manufacturer = mfg_raw.strip()

    # Generic salt composition
    salt_composition = ""
    active_ingredients = data.get("activeIngredient", [])
    if isinstance(active_ingredients, str):
        salt_composition = active_ingredients.strip()
    elif isinstance(active_ingredients, list):
        salt_composition = " + ".join(
            (ai.get("name", ai) if isinstance(ai, dict) else str(ai))
            for ai in active_ingredients
        ).strip()

    if not salt_composition:
        salt_composition = (data.get("nonProprietaryName") or data.get("description") or "").strip()[:500]

    return {
        "name": name,
        "mrp": mrp,
        "manufacturer": manufacturer,
        "salt_composition": salt_composition,
        "url": url,
    }

# ---------------------------------------------------------------------------
# Database Update
# ---------------------------------------------------------------------------

def get_pg_conn():
    conn = psycopg2.connect(
        host=DB_HOST, port=DB_PORT, dbname=DB_NAME,
        user=DB_USER, password=DB_PASS,
    )
    conn.autocommit = False
    with conn.cursor() as cur:
        cur.execute(f"SET app.tenant_id = '{TENANT_ID}'")
    return conn


def update_database(pg_conn, product: dict) -> bool:
    """
    Update medicine_master and item with fresh data from 1mg.
    Uses indexed queries (idx_medicine_master_lower_brand, idx_item_name_lower).
    """
    name = product["name"]
    if not name:
        return False

    mrp = product["mrp"]
    manufacturer = product["manufacturer"]
    salt = product["salt_composition"]

    # Also build an alternate clean name (slashes replaced with space, e.g. '2mg/500mg' -> '2mg 500mg')
    name_clean = name.replace("/", " ")

    updated = False
    try:
        with pg_conn.cursor() as cur:
            # 1. Update medicine_master (using lower(brand_name) index scan)
            cur.execute("""
                UPDATE medicine_master
                SET
                    mrp = COALESCE(%s, mrp),
                    manufacturer_name = CASE
                        WHEN %s != '' THEN %s
                        ELSE manufacturer_name
                    END,
                    generic_name = CASE
                        WHEN %s != '' THEN %s
                        ELSE generic_name
                    END
                WHERE (lower(brand_name) = lower(%s) OR lower(brand_name) = lower(%s))
                  AND (
                      mrp IS DISTINCT FROM COALESCE(%s, mrp)
                      OR (%s != '' AND manufacturer_name IS DISTINCT FROM %s)
                      OR (%s != '' AND generic_name IS DISTINCT FROM %s)
                  )
            """, (
                mrp,
                manufacturer, manufacturer,
                salt, salt,
                name, name_clean,
                mrp,
                manufacturer, manufacturer,
                salt, salt,
            ))
            mm_rows = cur.rowcount

            # 2. If manufacturer is non-empty, ensure it exists in tenant manufacturer table
            if manufacturer:
                cur.execute("""
                    INSERT INTO manufacturer (name, is_active, tenant_id)
                    VALUES (%s, true, %s)
                    ON CONFLICT (tenant_id, name) DO NOTHING
                """, (manufacturer, TENANT_ID))

            # 3. Sync item table (mrp, selling_rate, generic_name, manufacturer_id)
            cur.execute("""
                UPDATE item
                SET
                    mrp = COALESCE(%s, mrp),
                    selling_rate = COALESCE(%s, selling_rate),
                    generic_name = CASE
                        WHEN %s != '' THEN %s
                        ELSE generic_name
                    END,
                    manufacturer_id = CASE
                        WHEN %s != '' THEN COALESCE(
                            (SELECT id FROM manufacturer WHERE tenant_id = %s AND lower(name) = lower(%s) LIMIT 1),
                            manufacturer_id
                        )
                        ELSE manufacturer_id
                    END
                WHERE tenant_id = %s
                  AND (lower(name) = lower(%s) OR lower(name) = lower(%s))
                  AND (
                      mrp IS DISTINCT FROM COALESCE(%s, mrp)
                      OR selling_rate IS DISTINCT FROM COALESCE(%s, selling_rate)
                      OR (%s != '' AND generic_name IS DISTINCT FROM %s)
                  )
            """, (
                mrp, mrp,
                salt, salt,
                manufacturer, TENANT_ID, manufacturer,
                TENANT_ID,
                name, name_clean,
                mrp, mrp,
                salt, salt,
            ))
            item_rows = cur.rowcount

            pg_conn.commit()
            if mm_rows > 0 or item_rows > 0:
                updated = True
                logger.info(
                    "Updated: %-50s | mm=%d | item=%d | mrp=%s | mfg=%s",
                    name[:50], mm_rows, item_rows, mrp, manufacturer[:30] if manufacturer else "-"
                )
    except Exception as exc:
        pg_conn.rollback()
        logger.error("DB update error for '%s': %s", name, exc)
    return updated

# ---------------------------------------------------------------------------
# Main Crawl Loop
# ---------------------------------------------------------------------------

_thread_local = threading.local()


def _get_thread_pg_conn():
    """Return (or create) a per-thread PostgreSQL connection."""
    conn = getattr(_thread_local, "pg_conn", None)
    if conn is None or conn.closed:
        conn = get_pg_conn()
        _thread_local.pg_conn = conn
    return conn


def crawl_url(url: str, delay_ms: int) -> str:
    """Fetch a single product page and update DB. Returns 'done'/'skipped'/'error'."""
    resp = fetch_with_retry(url, delay_ms)
    if not resp:
        return "skipped"

    product = extract_product_data(resp.text, url)
    if not product or not product["name"]:
        return "skipped"

    pg_conn = _get_thread_pg_conn()
    update_database(pg_conn, product)
    return "done"


def run_crawl(all_sitemaps: list[str], workers: int, delay_ms: int, limit: int | None):
    state_conn = init_state_db()

    total_processed = 0
    total_updated = 0

    for sitemap_url in all_sitemaps:
        status = get_sitemap_status(state_conn, sitemap_url)
        if status == "done":
            logger.info("Skipping already-done sitemap: %s", sitemap_url)
            continue

        logger.info("▶ Processing sitemap: %s", sitemap_url)
        urls = fetch_sitemap_urls(sitemap_url, delay_ms)
        if not urls:
            mark_sitemap(state_conn, sitemap_url, "error")
            continue

        # Filter to pending URLs only
        pending_urls = [u for u in urls if get_url_status(state_conn, u) != "done"]
        if limit is not None:
            remaining = max(0, limit - total_processed)
            pending_urls = pending_urls[:remaining]
            if not pending_urls:
                logger.info("Reached limit of %d URLs — stopping.", limit)
                break

        logger.info("  %d / %d URLs pending to crawl", len(pending_urls), len(urls))

        def process_url(url: str, _sitemap_url: str = sitemap_url):
            result = crawl_url(url, delay_ms)
            mark_url(state_conn, url, _sitemap_url, result)
            return result

        with ThreadPoolExecutor(max_workers=workers) as pool:
            futures = {pool.submit(process_url, u): u for u in pending_urls}
            for future in as_completed(futures):
                url = futures[future]
                try:
                    result = future.result()
                    total_processed += 1
                    if result == "done":
                        total_updated += 1
                except Exception as exc:
                    logger.error("Unexpected error processing %s: %s", url, exc)
                    mark_url(state_conn, url, sitemap_url, "error")

                if limit and total_processed >= limit:
                    logger.info("Reached limit of %d URLs — stopping.", limit)
                    state_conn.close()
                    return

        mark_sitemap(state_conn, sitemap_url, "done")
        logger.info(
            "✔ Sitemap done: %s  (processed=%d  updated=%d)",
            sitemap_url, total_processed, total_updated,
        )

    logger.info("=== Crawl complete. Total processed: %d  Updated: %d ===",
                total_processed, total_updated)
    state_conn.close()


# ---------------------------------------------------------------------------
# Entry Point
# ---------------------------------------------------------------------------

def main():
    parser = argparse.ArgumentParser(description="Sync 1mg medicine data into CredaRx DB")
    parser.add_argument("--workers",  type=int, default=3,    help="Parallel worker threads (default: 3)")
    parser.add_argument("--delay-ms", type=int, default=MIN_DELAY_MS, help="Min delay between requests in ms")
    parser.add_argument("--limit",    type=int, default=None, help="Stop after N URLs (for testing)")
    parser.add_argument("--drug-only", action="store_true",  help="Crawl only drug sitemaps")
    parser.add_argument("--otc-only",  action="store_true",  help="Crawl only OTC sitemaps")
    args = parser.parse_args()

    if args.drug_only:
        sitemaps = DRUG_SITEMAPS
    elif args.otc_only:
        sitemaps = OTC_SITEMAPS
    else:
        sitemaps = DRUG_SITEMAPS + OTC_SITEMAPS

    logger.info(
        "Starting 1mg catalog sync: %d sitemaps, %d workers, %dms delay",
        len(sitemaps), args.workers, args.delay_ms,
    )

    run_crawl(sitemaps, workers=args.workers, delay_ms=args.delay_ms, limit=args.limit)


if __name__ == "__main__":
    main()
