# Data sources

## Chosen: Metron (free)

- **What:** a community comic database with a REST API. Free account, HTTP Basic auth in the `Authorization` header (never in URLs).
- **UPC lookup:** `GET /api/issue/?upc=<17 digits>`. Metron's filter is labelled *UPC Code (main or variant cover)* and matches case-insensitively (`comicsdb/filters/issue.py` in the Metron source on GitHub).
- **Fields we use:** `store_date` (release date), `cover_date`, `desc` (summary), `image` (Cover A), `variants[]` (name, upc, image), `arcs[]` (events and crossovers), `credits[]` (the credit `id` is the **creator** id, per `CreditReadSerializer`), creator `desc` (bio) and `image`.
- **Weekly releases:** `store_date_range_after/before` plus `publisher_name` (icontains).
- **Limits:** 20 requests/minute burst and 5,000/day sustained (`DEFAULT_THROTTLE_RATES` in Metron's settings). The server paces itself at 18/min and 4,500/day and honours `Retry-After`.
- **Licence:** Metron's site content is **CC BY-SA 4.0**, so every screen that shows its data carries an attribution line (`MetronAttribution`). Cover images belong to their publishers; this is a private, personal collection app, so don't republish them.
- **Cost:** $0. Metron accepts donations through OpenCollective if you want to support it.

### Publisher names

The `publisher_name` parameter is case-insensitive but must match a name in Metron's publisher index. Verify with `/api/publisher/?name=<term>` (or run `scripts/metron-publishers.py`) before adding a new entry to `ComicBookPublishers`. Every entry is fetched for New Releases (`NEW_RELEASE_PUBLISHERS`) and gets a filter chip; most start checked (`DEFAULT_NEW_RELEASE_PUBLISHERS`); only the original four are pull list defaults (`DEFAULT_PULL_LIST_PUBLISHERS`). Known names:

| Name in `ComicBookPublishers` | Metron id | Checked on New Releases | Pull list | Notes |
|---|---|---|---|---|
| `Ablaze Publishing` | 53 | | | Fetched, unchecked by default. |
| `Archie Comics` | 13 | | | Fetched, unchecked by default. |
| `Benitez Productions` | 262 | ✓ | | |
| `Boom! Studios` | 20 | ✓ | | Metron writes `Boom!`, not `BOOM!`. |
| `Dark Horse Comics` | 3 | ✓ | | |
| `DC Comics` | 2 | ✓ | ✓ | |
| `Dynamite Entertainment` | 21 | ✓ | ✓ | |
| `IDW Publishing` | 6 | ✓ | | |
| `Image Comics` | 4 | ✓ | | |
| `Marvel` | 1 | ✓ | ✓ | |
| `Titan Comics` | 123 | ✓ | ✓ | `"Titan Books"` does **not** exist in Metron and always returns 0 results. |

VIZ Media is not in Metron's publisher index (checked December 2026), so it can't be followed yet. Add it to `ComicBookPublishers` once Metron lists it.

Each known publisher (checked or not) costs one Metron request per week viewed (then cached), so New Releases now spends eleven requests on a cold week instead of four.

### Numbering

Metron tracks each relaunch as a separate series and uses that series' issue numbers. League of Comic Geeks and some other databases display **legacy numbers** that count continuously from the first issue of the original run (e.g., Action Comics #1105 in Metron = #1200 on LOCG, counting from 1938). Both point to the same comic. This is a display difference, not a data error, and it doesn't affect the app.

### Data lag for future releases

Metron is community-maintained. For weeks two or more weeks out, the entry count is typically lower than on retail-feed databases. Data fills in as the community submits issues. The app will show fewer titles for a future week than League of Comic Geeks does for the same week — this is expected.

### When Metron can't match a barcode (FIX-93)

Now and then a scan stays **Not found in catalog** because Metron's record for the issue has a mistyped or missing barcode. No free catalog offers a second barcode lookup (see the table below), so Longbox lets you link the scan by hand instead:

1. Tap the failed scan and choose **Link to a Metron issue…**.
2. Search for the series, then the issue. The issue number from the barcode's add-on is filled in for you. Each candidate shows its cover and the barcode Metron lists, so the typo is easy to spot.
3. Tap the issue that matches your copy.

The copy keeps the barcode you **scanned**; Metron's barcode is never written over it. The link belongs to your account and covers every copy with that barcode, including later scans, which skip the catalog. Copies the catalog matched itself are never moved.

Copies linked by hand carry a **warning badge** in the corner of their cover, wherever they appear. On the comic's page, the copy is marked **Linked by hand** and shows the barcode scanned next to the one Metron lists. That's the data to fix on [metron.cloud](https://metron.cloud). Once it's fixed, **Unlink** sends the copies back to Metron for a normal lookup.

The server stores links in `barcode_link` (per user and barcode), and `collection_entry.linked_by_hand` marks each copy filed that way. The API is `PUT`/`DELETE /api/v1/collection/{entryId}/link` and `GET /api/v1/catalog/issues?seriesId=&number=`.

## Not used, and why

| Source | Why not |
|---|---|
| **League of Comic Geeks** | No public API. Metron's README says LoCG's API is *only available to retailers*. Scraping their site would conflict with their Terms of Use, so it stays a browser bookmark. |
| **Comic Vine** | Free, but *non-commercial use only*, 200 requests/resource/hour, and it has no UPC field: `issues/?filter=upc:…` ignores the unknown filter and returns every issue. So it can't be a barcode fallback (FIX-93). It is used for summaries and story arcs (see [INTEGRATIONS.md](INTEGRATIONS.md)). |
| **Marvel API** | The developer portal redirects to marvel.com and the gateway was returning errors as of 2026, so it isn't usable. |
| **Grand Comics Database** | Great bibliographic data (CC BY-SA) with barcodes, but its strength is older books, and it has no live barcode search: barcodes are only in its data dumps (a free login, ~6 GB). Metron is stronger for current weekly releases. |

## Barcode format

Direct-market comics print a **UPC-A** that identifies the *series* plus a **5-digit add-on** (EAN-5): digits 1–3 = issue number, digit 4 = cover variant (1 = Cover A), digit 5 = printing (Diamond Comic Distributors, *UPC Guide for Comics*, diamondcomics.com).

- That's why the Android scanner uses **ZXing**: it returns the add-on as `UPC_EAN_EXTENSION` metadata. Google ML Kit's barcode format list includes UPC-A and EAN-13 but not add-on codes.
- Older newsstand books, such as 1970s–80s Marvel, print a **2-digit periodical add-on** (EAN-2) instead: the issue within its year, which on a monthly is the cover month (Conan the Barbarian #131, Feb 1982: `071486024989 02`). Pick **12 + 2** in the scanner's *Barcode format* dropdown (default **12 + 5**) and the scan keeps it, as a 14-digit code (FIX-101).
  - Metron often has no UPC for these books: none of Conan the Barbarian (1970)'s issues has one (checked 2026-12-20 with `scripts/metron-upc-probe.py`). Those scans stay unmatched, so link them by hand (see above). A link is per code, so it also files later scans of the same month from another year; check the year on those.
  - The add-on restarts at 01 every year, so the code tells an issue apart only from the rest of its year's. When Metron lists it on one issue, the scan files there; on several (one per year), it's left unmatched to link by hand rather than filed as the first. Two copies with the same code count as copies of one comic.
- Books with no add-on at all parse as series-only, and the ownership check reports them as "not owned" unless the exact code was scanned before. Either format scans them, once the scanner has looked for an add-on long enough.
- Variant numbering in the 4th digit isn't always consistent with the catalog's Cover B/C lettering. The resolver prefers an exact UPC match on the variant and only falls back to catalog position.
