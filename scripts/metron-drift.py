#!/usr/bin/env python3
"""Check that Metron still answers the way Longbox, and the FakeMetron its tests use, expect.

Usage:
    METRON_USERNAME=... METRON_PASSWORD=... python3 scripts/metron-drift.py [--issue ID] [--api URL]

It looks up one issue and what hangs off it (about ten requests, spaced to stay under Metron's 20 a minute), and
compares each answer with server/src/test/resources/metron-shapes.json: the fields Longbox reads, and their types.
It also checks the filters Longbox searches with, since Metron ignores ones it doesn't know rather than refusing them.

Read-only. It stops at the first 401 or 403: repeating a request with bad credentials can get your address blocked.
Exits 1 when something has changed. A list that was empty on this issue can't be checked, and is listed as not seen;
try another with --issue.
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

SHAPES = pathlib.Path(__file__).resolve().parent.parent / "server/src/test/resources/metron-shapes.json"
USER_AGENT = os.environ.get("METRON_USER_AGENT", "Longbox/0.1 (github.com/guturner)")
PAUSE_SECONDS = 3.5
NO_SUCH_ID = 999_999_999


class Metron:
    def __init__(self, api, username, password):
        self.api = api.rstrip("/") + "/"
        self.auth = "Basic " + base64.b64encode(f"{username}:{password}".encode()).decode()
        self.pause = 0 if api.startswith("http://127.0.0.1") else PAUSE_SECONDS

    def get(self, path, **params):
        """(status, answer) for a request; the answer is None for a 404."""
        url = self.api + path + ("?" + urllib.parse.urlencode(params) if params else "")
        request = urllib.request.Request(url, headers={"Authorization": self.auth, "User-Agent": USER_AGENT, "Accept": "application/json"})
        time.sleep(self.pause)
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return response.status, json.load(response)
        except urllib.error.HTTPError as error:
            if error.code in (401, 403):
                sys.exit(f"Metron refused the credentials (HTTP {error.code}). Nothing more was sent; check them before trying again.")
            if error.code == 429:
                sys.exit(f"Metron asked us to slow down; try again in {error.headers.get('Retry-After', 'a few')} seconds.")
            if error.code == 404:
                return 404, None
            sys.exit(f"Metron answered HTTP {error.code} for {path}. That's its trouble, not drift; try again later.")
        except urllib.error.URLError as error:
            sys.exit(f"Couldn't reach Metron: {error.reason}")

    def results(self, path, **params):
        return self.get(path, **params)[1]["results"]


def compare(shape, answer, path, problems, unseen):
    """Adds to [problems] where [answer] isn't of [shape], and to [unseen] what it had nothing to check with."""
    if isinstance(shape, dict):
        if not isinstance(answer, dict):
            problems.append(f"{path} should be an object, but is {json.dumps(answer)[:60]}")
            return
        for name, field in shape.items():
            if name not in answer:
                problems.append(f"{path}.{name} isn't in the answer at all")
            else:
                compare(field, answer[name], f"{path}.{name}", problems, unseen)
    elif isinstance(shape, list):
        if not isinstance(answer, list):
            problems.append(f"{path} should be a list, but is {json.dumps(answer)[:60]}")
        elif not answer:
            unseen.append(f"{path} was empty")
        for item in answer if isinstance(answer, list) else []:
            compare(shape[0], item, f"{path}[]", problems, unseen)
    elif answer is None:
        (unseen if shape.endswith("?") else problems).append(f"{path} was null")
    else:
        is_number = isinstance(answer, (int, float)) and not isinstance(answer, bool)
        wanted = shape.rstrip("?")
        if not (isinstance(answer, str) if wanted == "string" else is_number):
            problems.append(f"{path} should be a {wanted}, but is {json.dumps(answer)[:60]}")


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--issue", type=int, help="the Metron issue id to check with; by default, one from this month's DC releases")
    parser.add_argument("--api", default="https://metron.cloud/api/", help=argparse.SUPPRESS)  # for trying the script on a stand-in
    args = parser.parse_args()
    try:
        metron = Metron(args.api, os.environ["METRON_USERNAME"], os.environ["METRON_PASSWORD"])
    except KeyError as missing:
        sys.exit(f"Set {missing.args[0]} first.")

    shapes = json.loads(SHAPES.read_text())
    problems, unseen = [], []

    def check(name, answer):
        compare(shapes[name], answer, name, problems, unseen)

    def expect(ok, otherwise):
        if not ok:
            problems.append(otherwise)

    # The weekly releases search, which also gives an issue to go on with.
    month = time.strftime("%Y-%m")
    first, last = f"{month}-01", f"{month}-28"
    releases = metron.results("issue/", store_date_range_after=first, store_date_range_before=last, publisher_name="DC Comics")
    if releases:
        check("issueListItem", releases[0])
        expect(all(first <= (r.get("store_date") or "") <= last for r in releases), "store_date_range_after/before no longer limits the releases")
    issue_id = args.issue or (releases[0]["id"] if releases else None)
    if issue_id is None:
        sys.exit("No DC releases this month to check with; name an issue with --issue.")

    _, issue = metron.get(f"issue/{issue_id}/")
    if issue is None:
        sys.exit(f"Metron has no issue {issue_id}.")
    check("issue", issue)

    if issue.get("upc"):
        found = metron.results("issue/", upc=issue["upc"])
        expect(any(i["id"] == issue_id for i in found) and len(found) < 20, "the upc filter no longer finds an issue by its barcode")
    else:
        unseen.append("the upc filter (this issue has no barcode)")

    found = metron.results("issue/", series_id=issue["series"]["id"], number=issue["number"])
    expect(any(i["id"] == issue_id for i in found) and all(i["number"].lower() == issue["number"].lower() for i in found), "the series_id and number filters no longer find an issue")

    series = metron.results("series/", name=issue["series"]["name"], publisher_id=issue["publisher"]["id"])
    expect(any(s["id"] == issue["series"]["id"] for s in series), "the series name and publisher_id filters no longer find a series")
    if series:
        check("seriesListItem", series[0])

    publishers = metron.results("publisher/", name=issue["publisher"]["name"])
    expect(any(p["id"] == issue["publisher"]["id"] for p in publishers), "the publisher name filter no longer finds a publisher")
    if publishers:
        check("publisherListItem", publishers[0])

    if issue.get("credits"):
        check("creator", metron.get(f"creator/{issue['credits'][0]['id']}/")[1])
    else:
        unseen.append("creator (nobody is credited on this issue)")

    arcs = metron.results("arc/", name=issue["arcs"][0]["name"] if issue.get("arcs") else "crisis")
    if arcs:
        check("arcListItem", arcs[0])
        check("arc", metron.get(f"arc/{arcs[0]['id']}/")[1])

    expect(metron.get(f"issue/{NO_SUCH_ID}/")[0] == 404, "an issue that doesn't exist is no longer a 404")

    print(f"Checked with issue {issue_id}: {issue['series']['name']} #{issue['number']}")
    for note in dict.fromkeys(unseen):
        print(f"  not seen: {note}")
    for problem in dict.fromkeys(problems):
        print(f"  CHANGED: {problem}")
    if problems:
        print("\nMetron's answers have changed. Update Longbox's Metron DTOs, metron-shapes.json and FakeMetron together.")
        sys.exit(1)
    print("Metron still answers the way Longbox expects.")


if __name__ == "__main__":
    main()
