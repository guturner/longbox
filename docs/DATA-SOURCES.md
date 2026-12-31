# Data sources

## Chosen: Metron (free)

- **What:** a community comic database with a REST API. Free account, HTTP Basic auth in the `Authorization` header (never in URLs).
- **UPC lookup:** `GET /api/issue/?upc=<17 digits>`. Metron's filter is labelled *UPC Code (main or variant cover)* and matches case-insensitively (`comicsdb/filters/issue.py` in the Metron source on GitHub).
- **Fields we use:** `store_date` (release date), `cover_date`, `desc` (summary), `image` (Cover A), `variants[]` (name, upc, image), `arcs[]` (events and crossovers), `credits[]` (the credit `id` is the **creator** id, per `CreditReadSerializer`), creator `desc` (bio) and `image`.
- **Weekly releases:** `store_date_range_after/before` plus `publisher_name` (icontains).
- **Limits:** 20 requests/minute burst and 5,000/day sustained (`DEFAULT_THROTTLE_RATES` in Metron's settings). The server paces itself at 18/min and 4,500/day and honours `Retry-After`.
- **Licence:** Metron's site content is **CC BY-SA 4.0**, which asks for attribution. The apps credit it under Settings → About (#234), rather than on every screen, and so does the README. Cover images belong to their publishers; this is a private, personal collection app, so don't republish them.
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

Each known publisher (checked or not) costs at least one Metron request per week viewed, one for each page of results up to five, so New Releases spends eleven or more on a cold week. The server keeps the answers in memory for six hours.

### Numbering

Metron tracks each relaunch as a separate series and uses that series' issue numbers. League of Comic Geeks and some other databases display **legacy numbers** that count continuously from the first issue of the original run (e.g., Action Comics #1105 in Metron = #1200 on LOCG, counting from 1938). Both point to the same comic. This is a display difference, not a data error, and it doesn't affect the app.

### Checking for drift

Longbox's tests run on `FakeMetron`, so they'd go on passing if Metron changed. `server/src/test/resources/metron-shapes.json` lists every field Longbox reads from Metron and its type. The tests hold the DTOs and `FakeMetron` to that file, and this script holds Metron to it, with your own account:

```bash
METRON_USERNAME=... METRON_PASSWORD=... python3 scripts/metron-drift.py              # an issue from this month
METRON_USERNAME=... METRON_PASSWORD=... python3 scripts/metron-drift.py --issue 1234  # or one you pick
```

It makes about ten read-only requests, spaced to stay under the limit, and stops at the first refusal of your credentials. It also checks that the filters Longbox searches with still filter. **CHANGED** means Longbox or `FakeMetron` needs updating; **not seen** means that issue had nothing to check a field with, so try one with variants, arcs and credits.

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

### Comics with no barcode (FEAT-55)

Comics from before barcodes, and direct editions printed without one, are added from **Manual Lookup** by choosing
**Title** instead of **UPC**:

1. Type the publisher, if you like, and pick it, to see only its titles.
2. Type the title and pick the series. Metron finds an issue by its series' id and number, so the title has to be one of
   Metron's: "Batman" alone is dozens of series.
3. Type the issue number, choose **Find**, and tap the issue by its cover.

It goes in the box you're in, with its details already known, so it never waits on a lookup. **Already In Collection?**
works the same way, with **Check** in place of **Find**. The search goes through the domain's
`ComicBookCatalogSearchRepository`, which only Metron implements: ComicVine supplies summaries, arcs and characters, not a
catalog (see [INTEGRATIONS.md](INTEGRATIONS.md)). It needs the server.

Such a copy has no `collection_entry.scanned_code` (null), and a check constraint makes sure it always has its issue
instead. Adding the same issue this way again raises its copy count; a scanned copy stays an entry of its own. The API
sends `"scannedCode": ""` rather than null, since older apps need text there and would fail to read the whole library.
The API is `POST /api/v1/collection/comics`.

## Not used, and why

| Source | Why not |
|---|---|
| **League of Comic Geeks** | No public API. Metron's README says LoCG's API is *only available to retailers*. Scraping their site would conflict with their Terms of Use, so it stays a browser bookmark. |
| **Comic Vine** | Free, but *non-commercial use only*, 200 requests/resource/hour, and it has no UPC field: `issues/?filter=upc:…` ignores the unknown filter and returns every issue. So it can't be a barcode fallback (FIX-93). It is used for summaries and story arcs (see [INTEGRATIONS.md](INTEGRATIONS.md)). |
| **Marvel API** | The developer portal redirects to marvel.com and the gateway was returning errors as of 2026, so it isn't usable. |
| **Grand Comics Database** | Great bibliographic data (CC BY-SA) with barcodes, but its strength is older books, and it has no live barcode search: barcodes are only in its data dumps (a free login, ~6 GB). Metron is stronger for current weekly releases. |

## Barcode format

Direct-market comics print a **UPC-A** that identifies the *series* plus a **5-digit add-on** (EAN-5): digits 1–3 = issue number, digit 4 = cover variant (1 = Cover A), digit 5 = printing (Diamond Comic Distributors, *UPC Guide for Comics*, diamondcomics.com).

| Era | Printed as | Digits | Add-on means | Sold through | Scanner format |
|---|---|---|---|---|---|
| 1976–1986 | 11 digits + 2-digit add-on | 13 | Cover month (01–12), recycled every year | Newsstand | 12 + 2 |
| 1979–1993 | Blank, slash or art box | — | Nothing: no barcode to scan | Direct market | — |
| 1987–1993 | 12-digit UPC-A + 2-digit add-on | 14 | Cover month (01–12) | Newsstand | 12 + 2 |
| 1993–now | 12-digit UPC-A + 5-digit add-on | 17 | Issue (001), cover (1), printing (1) | Direct market and newsstand | 12 + 5 |

The 1976–1986 covers print the UPC without its check digit, but the bars still encode all 12 digits (Conan the Barbarian prints `0 71486 02498`; the camera reads `071486024989`), so they scan as 12 + 2. Typed into Manual Lookup, the 11 printed digits work too: the check digit is worked out.

- That's why the Android scanner uses **ZXing**: it returns the add-on as `UPC_EAN_EXTENSION` metadata. Google ML Kit's barcode format list includes UPC-A and EAN-13 but not add-on codes.
- Older newsstand books, such as 1970s–80s Marvel, print a **2-digit periodical add-on** (EAN-2) instead: the issue within its year, which on a monthly is the cover month (Conan the Barbarian #131, Feb 1982: `071486024989 02`). Pick **12 + 2** in the scanner's *Barcode format* dropdown (default **12 + 5**) and the scan keeps it, as a 14-digit code (FIX-101).
  - Where Metron has a UPC for one, it's usually the digits as the cover prints them: these covers leave off the UPC's check digit, so Conan the Barbarian #101 (Aug 1979) is stored as `0714860249808` (`0 71486 02498` + `08`). The scan is looked up with all 14 digits, then in that 13-digit form.
  - The add-on restarts at 01 every year, and Metron reuses the code on each year's issue of that month: `0714860249808` is on Conan the Barbarian #65, #77, #89 and #101 (August 1976–1979), and Batman's July code `0709893043007` on #277 to #325 (checked 2026-12-20). When Metron lists a code on one issue, the scan files there; on several, it's left unmatched rather than filed as the first.
  - Linking one of those by hand starts with every issue Metron lists under the code, by cover and cover date, to tap the one in hand (`GET /api/v1/catalog/issues?barcode=`); the series search is still there below. Many of these books have no UPC on Metron at all (none of Conan #113–#260 or Amazing Spider-Man #200–#365, for instance), so the search is often the way.
  - Each newsstand copy is its own: scanning the same code again adds a new entry instead of a second copy, since it may be another year's issue, and a link files only the copy it's made from, never later scans of the code. The ownership check says *You may own this* rather than *You own this*.
- Books with no add-on at all parse as series-only, and the ownership check reports them as "not owned" unless the exact code was scanned before. Either format scans them, once the scanner has looked for an add-on long enough.
- Variant numbering in the 4th digit isn't always consistent with the catalog's Cover B/C lettering. The resolver names the cover by its UPC, as scanned or as a first printing, and only falls back to catalog position.
