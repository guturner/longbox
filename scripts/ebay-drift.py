#!/usr/bin/env python3
"""Check that eBay still answers the way Longbox, and the FakeEbay its tests use, expect.

Usage:
    EBAY_CLIENT_ID=... EBAY_CLIENT_SECRET=... python3 scripts/ebay-drift.py [--search "batman 1"] [--sandbox]

It asks for an app token, makes three searches of the Comics category (each counts against your 5,000 a day) and one
request for your call limits, and compares each answer with server/src/test/resources/ebay-shapes.json: the fields
Longbox reads, and their types. It also checks the filters Longbox searches with. EBAY_MARKETPLACE_ID works as it does
for the server.

Read-only. It stops at the first refusal: repeating a request with bad credentials can get your address blocked.
Nothing eBay sends is saved or printed beyond field names and types, as its license asks. Exits 1 when something has
changed.
"""
import argparse
import base64
import json
import os
import pathlib
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

SHAPES = pathlib.Path(__file__).resolve().parent.parent / "server/src/test/resources/ebay-shapes.json"
COMICS_CATEGORY = "259104"
SCOPE = "https://api.ebay.com/oauth/api_scope"
PAGE_SIZE = 100
PAUSE_SECONDS = 1


class Ebay:
    def __init__(self, api, client_id, client_secret):
        self.api = api.rstrip("/")
        self.pause = 0 if api.startswith("http://127.0.0.1") else PAUSE_SECONDS
        self.marketplace = os.environ.get("EBAY_MARKETPLACE_ID", "EBAY_US")
        basic = base64.b64encode(f"{client_id}:{client_secret}".encode()).decode()
        form = urllib.parse.urlencode({"grant_type": "client_credentials", "scope": SCOPE}).encode()
        self.token_answer = self.send("/identity/v1/oauth2/token", {"Authorization": "Basic " + basic}, form)
        self.token = self.token_answer.get("access_token")

    def send(self, path, headers, form=None, may_refuse=False):
        """The answer to a request; None if it was refused and [may_refuse]."""
        request = urllib.request.Request(self.api + path, data=form, headers={"Accept": "application/json", **headers})
        time.sleep(self.pause)
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return json.load(response)
        except urllib.error.HTTPError as error:
            if error.code in (401, 403) and may_refuse:
                return None
            if error.code in (401, 403) or (error.code == 400 and form):
                sys.exit(f"eBay refused the keys (HTTP {error.code}). Nothing more was sent; check them before trying again.")
            if error.code == 429:
                sys.exit("eBay says today's calls are used up; try again tomorrow.")
            if error.code == 400:
                sys.exit("CHANGED: eBay no longer accepts a search Longbox makes (HTTP 400). Check EbayBrowseClient against its documentation.")
            sys.exit(f"eBay answered HTTP {error.code}. That's its trouble, not drift; try again later.")
        except urllib.error.URLError as error:
            sys.exit(f"Couldn't reach eBay: {error.reason}")

    def search(self, **params):
        query = urllib.parse.urlencode({"category_ids": COMICS_CATEGORY, "limit": PAGE_SIZE, **params})
        headers = {"Authorization": "Bearer " + self.token, "X-EBAY-C-MARKETPLACE-ID": self.marketplace}
        return self.send("/buy/browse/v1/item_summary/search?" + query, headers)

    def rate_limits(self):
        path = "/developer/analytics/v1_beta/rate_limit/?api_context=buy&api_name=browse"
        return self.send(path, {"Authorization": "Bearer " + self.token}, may_refuse=True)


def type_of(value):
    if isinstance(value, bool) or value is None:
        return json.dumps(value)
    return {dict: "an object", list: "a list", str: "a string"}.get(type(value), "a number")


def compare(shape, answer, path, problems, seen):
    """Adds to [problems] where [answer] isn't of [shape], and to [seen] every field it had."""
    if isinstance(shape, dict):
        if not isinstance(answer, dict):
            problems.append(f"{path} should be an object, but is {type_of(answer)}")
            return
        for key, field in shape.items():
            name = key.rstrip("?")
            if name in answer:
                seen.add(f"{path}.{name}")
                compare(field, answer[name], f"{path}.{name}", problems, seen)
            elif not key.endswith("?"):
                problems.append(f"{path}.{name} is missing")
    elif isinstance(shape, list):
        if not isinstance(answer, list):
            problems.append(f"{path} should be a list, but is {type_of(answer)}")
        for item in answer if isinstance(answer, list) else []:
            compare(shape[0], item, f"{path}[]", problems, seen)
    elif type_of(answer) != f"a {shape}":
        problems.append(f"{path} should be a {shape}, but is {type_of(answer)}")


def fields(shape, path):
    """Every field in [shape], as [compare] names them."""
    if isinstance(shape, list):
        yield from fields(shape[0], f"{path}[]")
    elif isinstance(shape, dict):
        for key, field in shape.items():
            name = f"{path}.{key.rstrip('?')}"
            yield name
            yield from fields(field, name)


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--search", default="batman", help="what to search for; something with plenty of graded copies for sale")
    parser.add_argument("--sandbox", action="store_true", help="use eBay's sandbox, with sandbox keys; its listings are few, so expect more not seen")
    parser.add_argument("--api", help=argparse.SUPPRESS)  # for trying the script on a stand-in
    args = parser.parse_args()
    api = args.api or ("https://api.sandbox.ebay.com" if args.sandbox else "https://api.ebay.com")
    shapes = json.loads(SHAPES.read_text())
    problems, seen, unseen = [], set(), []
    try:
        ebay = Ebay(api, os.environ["EBAY_CLIENT_ID"], os.environ["EBAY_CLIENT_SECRET"])
    except KeyError as missing:
        sys.exit(f"Set {missing.args[0]} first.")

    def check(name, answer):
        compare(shapes[name], answer, name, problems, seen)

    check("token", ebay.token_answer)
    if not isinstance(ebay.token, str):
        sys.exit("CHANGED: eBay's token answer has no access_token to go on with.")

    # A price check's first search: listings, and which grades they come in.
    found = ebay.search(q=args.search, fieldgroups="MATCHING_ITEMS,ASPECT_REFINEMENTS")
    check("search", found)
    listings = found.get("itemSummaries") or []
    if not listings:
        sys.exit(f"Nothing for sale matches \"{args.search}\", so there's nothing to check with; try another --search.")

    # Its second: only the listings of one grade.
    aspects = (found.get("refinement") or {}).get("aspectDistributions") or []
    grades = next((a.get("aspectValueDistributions") or [] for a in aspects if a.get("localizedAspectName") == "Grade"), [])
    grade = next((g.get("localizedAspectValue") for g in grades if g.get("localizedAspectValue")), None)
    if grade:
        graded = ebay.search(q=args.search, aspect_filter=f"categoryId:{COMICS_CATEGORY},Grade:{{{grade}}}")
        check("search", graded)
        if not graded.get("itemSummaries"):
            problems.append("aspect_filter finds nothing for a grade eBay says is there")
        elif found.get("total") and graded.get("total", 0) >= found["total"]:
            problems.append("aspect_filter no longer narrows a search to a grade")
    else:
        unseen.append("the Grade filter (no listing had a grade)")

    # A preferred seller's listings.
    seller = next((i["seller"]["username"] for i in listings if (i.get("seller") or {}).get("username")), None)
    if seller:
        theirs = ebay.search(filter=f"sellers:{{{seller}}}")
        check("search", theirs)
        names = {((i.get("seller") or {}).get("username") or "").lower() for i in theirs.get("itemSummaries") or []}
        if names != {seller.lower()}:
            problems.append("the sellers filter no longer limits a search to one seller")
    else:
        unseen.append("the sellers filter (no listing named its seller)")

    limits = ebay.rate_limits()
    if limits is None:
        unseen.append("rateLimits (these keys can't use the Analytics API, so Longbox counts calls itself)")
    else:
        check("rateLimits", limits)

    # Every field may be missing from one listing, so one eBay has renamed shows only as missing from all of them.
    few = len(listings) < 20
    for field in fields(shapes["search"], "search"):
        if field not in seen:
            (unseen if few else problems).append(f"{field} wasn't in any of {len(listings)} listings" if "itemSummaries[]" in field else f"{field} wasn't in the answer")
    if limits is not None:
        unseen.extend(f"{field} wasn't in the answer" for field in fields(shapes["rateLimits"], "rateLimits") if field not in seen)

    print(f"Checked with {len(listings)} listings.")
    for note in dict.fromkeys(unseen):
        print(f"  not seen: {note}")
    for problem in dict.fromkeys(problems):
        print(f"  CHANGED: {problem}")
    if problems:
        print("\neBay's answers have changed. Update Longbox's eBay DTOs, ebay-shapes.json and FakeEbay together.")
        sys.exit(1)
    print("eBay still answers the way Longbox expects.")


if __name__ == "__main__":
    main()
