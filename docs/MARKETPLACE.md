# Marketplace (FEAT-42)

Longbox has two marketplace integrations, both behind domain interfaces so another marketplace can be added
next to eBay:

| Interface | What it does | eBay implementation | Needs keys? |
|---|---|---|---|
| `ComicBookMarketplaceLinkRepository` | Links into the marketplace's own site: a search, and its sold listings | `EbayMarketplaceLinks` (client) | No |
| `ComicBookMarketplaceRepository` | Live listings for a price check | `EbayMarketplace` (server, Browse API), `LongboxApiMarketplaceRepository` (client) | Yes, on the server |

**Find on eBay** (pull list long-press menu) builds a link, so it works with no setup. **Price Check**
needs eBay keys on the server.

### Preferred sellers

Settings → Marketplace keeps the account's preferred eBay sellers in Postgres (`preferred_seller`), in the order
the user drags them into. With eBay keys set, Find on eBay asks the server which of them has the issue: one Browse
call limited to those sellers (the `sellers` filter), counting only this issue, first printing, raw. The first
seller in order with a copy wins, and Find on eBay opens their cheapest copy's listing (the eBay app drops a seller
filter such as `_ssn` from search links, so a filtered search isn't used). When none has it, or there are no keys
or no connection, it searches every seller. The server logs each lookup's keywords, matches and pick. Price Check
ignores preferred sellers.

Find on eBay wants Cover A, so only Cover A listings count for a preferred seller: a title saying "CVR B",
"Cover C", "#5D" or a variant ("Foil Variant", "1:25 Ratio") is skipped, and a title naming no cover counts as A.
Covers are read from titles rather than searched for, since sellers write the same cover several ways; Price
Check matches a chosen lettered cover the same way.

Adding a preferred seller checks them with eBay: one call listing their Comics-category items. A name with none
is refused ("check the spelling: it's the username, not the store name"). eBay's search can't say whether an
account exists, only what it has listed. With no eBay keys, or eBay unreachable, the name is saved unchecked.
Nothing from that call is stored, so this stays within the "I do not persist eBay data" exemption.

Keywords drop the punctuation catalog titles carry and sellers don't type ("Batman & Robin: Year One – Dynamic
Duos 5" is searched as "Batman Robin Year One Dynamic Duos 5"), since every keyword must match.

## What eBay's license allows

eBay's [API License Agreement](https://developer.ebay.com/develop/api-license-agreement) shapes this feature:

- **No price estimates.** Section 9.5 forbids using eBay content to suggest or model prices for items listed on
  eBay. Price Check shows listings as eBay returns them (asking prices) and links to eBay's own sold listings.
  It never computes a value, median or range.
- **No stored history.** Listing data may be at most six hours older than eBay's site, and copies must be
  deleted once they're not needed. The server keeps results in memory for an hour and never in the database,
  which is why a collection value chart can't be built on eBay data.
- **Sold prices are a separate, restricted API.** The Marketplace Insights API (sales history) is a Limited
  Release that needs eBay's approval, and the old Finding API was shut down in February 2025.

## Getting eBay keys

1. **Create a developer account** at <https://developer.ebay.com> (sign in with your eBay account, or make one)
   and accept the API License Agreement.
2. **Create a production keyset**: *Hi, &lt;name&gt;* → *Application Keysets* → name the app (e.g. "Longbox")
   → *Create a keyset* under **Production**. It starts disabled until step 3 is done.
3. **Opt out of account deletion notifications.** eBay requires every production app to either receive
   marketplace account deletion notifications or claim an exemption. Longbox signs in as an app, not as
   an eBay user, and keeps none of eBay's data in its database, so:
   *Alerts & Notifications* → **Production** → *Marketplace Account Deletion* → turn on the exemption → choose
   **"I do not persist eBay data"** and explain: *"Personal comic collection app. Searches public listings with
   an application token only; no eBay user accounts, no user data, results are not stored."* Submit, then check
   the keyset page shows it as enabled (this can take a while).
4. **Copy the keys** from *Application Keysets* → Production. The Dev ID isn't used.
   - **App ID (Client ID)**: not secret. Set `EBAY_CLIENT_ID` in the `.env` beside the compose file.
   - **Cert ID (Client Secret)**: a Docker secret, like the Metron password. Write it, with no trailing newline,
     to `deploy/local/secrets/ebay_client_secret` locally or `/volume1/docker/longbox/secrets/ebay_client_secret`
     on the NAS. Both compose files mount it as `EBAY_CLIENT_SECRET_FILE`, and `docker compose up`
     refuses to start until the file exists, so create it (even empty, which leaves Price Check off) first.
   - Run `docker compose up -d --force-recreate server`. Without `--force-recreate`, Compose doesn't notice that a secret has changed.
   - Running the server outside Docker, set `EBAY_CLIENT_ID` and `EBAY_CLIENT_SECRET` in its environment instead.
5. **Check the log**: on start it says `marketplace: ebay`. Without both keys it says `marketplace: off`. That
   only means it has keys; run a Price Check to see that eBay takes them.

No user tokens, RuName or redirect URL are needed: Browse API searches use an application token (client
credentials grant, scope `https://api.ebay.com/oauth/api_scope`).

To try things against eBay's sandbox first, create a **Sandbox** keyset instead and set `EBAY_SANDBOX=true`;
its listings are test data.

## Credentials safety

Repeating requests with bad credentials can get the server's IP blocked (it happened with Metron). So:

- A 400 or 401 from eBay's token endpoint, a 403 from search, or a second 401 in a row switches eBay off until
  the server restarts. The log says why once; nothing more is sent to eBay. Fix the keys, then restart.
- A network failure on the token endpoint waits a minute before trying again.
- Tokens last about two hours and are reused, well under eBay's 1,000 token mints a day.
- The app is told eBay's problem in words (a 400 with a message), never a 401 that would sign the user out.

## Limits

- Browse API: 5,000 calls a day by default. The server stops at 4,500: `blockAt` under `ebay` in `integrations.yml`, or
  `EBAY_REQUESTS_PER_DAY` if that file sets no limits for eBay.
- A price check costs one call, or two when a condition is chosen and sellers have tagged their listings with
  grades (one to learn which Grade values they used, one narrowed to the grade's band). A repeat of the same check within an hour costs nothing.

## Checking for drift

Longbox's tests run on `FakeEbay`, so they'd go on passing if eBay changed. `server/src/test/resources/ebay-shapes.json`
lists every field Longbox reads from eBay and its type. The tests hold the DTOs and `FakeEbay` to that file, and this
script holds eBay to it, with your own keys:

```bash
EBAY_CLIENT_ID=... EBAY_CLIENT_SECRET=... python3 scripts/ebay-drift.py                       # searches for "batman"
EBAY_CLIENT_ID=... EBAY_CLIENT_SECRET=... python3 scripts/ebay-drift.py --search "spawn 300"  # or what you like
```

It makes five read-only requests, three of them searches, and stops at the first refusal of your keys. It also checks
that the grade and seller filters still filter. eBay leaves out what a listing hasn't got, so a field counts as gone
only when none of the listings found has it. **CHANGED** means Longbox or `FakeEbay` needs updating; **not seen** means
there was nothing to check it with. It keeps none of what eBay sends, and prints only field names and types.
