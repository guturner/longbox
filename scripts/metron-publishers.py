#!/usr/bin/env python3
"""Print Metron's publishers as Kotlin enum entries, to check names and ids for ComicBookPublishers.

Usage:
    METRON_USERNAME=... METRON_PASSWORD=... python3 scripts/metron-publishers.py [name-filter ...]

With no filter it walks every page of /api/publisher/ (about one request per 100 publishers).
"""
import os
import re
import sys
import time
import unicodedata

import requests

API = "https://metron.cloud/api/publisher/"
USER_AGENT = os.environ.get("METRON_USER_AGENT", "Longbox/0.1 (github.com/guturner)")


def constant_name(name: str) -> str:
    ascii_name = unicodedata.normalize("NFKD", name).encode("ascii", "ignore").decode()
    constant = re.sub(r"[^A-Za-z0-9]+", "_", ascii_name.replace("'", "").replace("\u2019", "")).strip("_").upper()
    return f"_{constant}" if constant[:1].isdigit() else constant  # Kotlin names can't start with a digit


def fetch(auth, name=None):
    url, params = API, ({"name": name} if name else {})
    while url:
        resp = requests.get(url, params=params, auth=auth, headers={"User-Agent": USER_AGENT}, timeout=30)
        if resp.status_code == 429:
            time.sleep(int(resp.headers.get("Retry-After", "60")))
            continue
        resp.raise_for_status()
        page = resp.json()
        yield from page["results"]
        url, params = page.get("next"), {}
        time.sleep(3.5)  # stay under Metron's 20 requests/minute


def main() -> None:
    auth = (os.environ["METRON_USERNAME"], os.environ["METRON_PASSWORD"])
    filters = sys.argv[1:] or [None]
    seen = {}
    for name in filters:
        for publisher in fetch(auth, name):
            seen[publisher["id"]] = publisher["name"]
    for pid, name in sorted(seen.items(), key=lambda item: item[1].lower()):
        print(f'    {constant_name(name)}("{name}", {pid}),')


if __name__ == "__main__":
    main()
