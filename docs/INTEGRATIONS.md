# Integrations (FEAT-45)

Longbox gets its comic data from outside services. **`integrations.yml`** decides which service does each job,
so you can switch providers with a one-line change and turn any of them off.

| Provider | Jobs it can do | Key |
|---|---|---|
| **Metron** | `catalog`, `storyArcs`, `issueSummaries`, `characters` | `METRON_USERNAME` + `metron_password` secret (required) |
| **ComicVine** | `storyArcs`, `issueSummaries`, `characters` | `comicvine_api_key` secret |
| **eBay** | `marketplace` | `EBAY_CLIENT_ID` + `ebay_client_secret` secret ([MARKETPLACE.md](MARKETPLACE.md)) |

## The file

```yaml
providers:
  comicvine:
    enabled: true
    requestsPerHour: 180            # per resource; ComicVine allows 200
    backgroundRequestsPerHour: 120  # library refresh share; 0 turns the refresh off
capabilities:
  catalog:        [metron]
  storyArcs:      [comicvine, metron]
  issueSummaries: [comicvine, metron]
  characters:     [metron]
  marketplace:    [ebay]
```

- **Order matters.** The first provider in a list with an answer wins. With `[comicvine, metron]`, an issue
  ComicVine knows nothing about shows Metron's summary.
- **An empty list (`[]`) switches a job off.** A list of only `[comicvine]` shows nothing until ComicVine
  answers, so keep Metron last to fall back on.
- **A job you leave out keeps its default**: Metron for everything, eBay for `marketplace`.
- **A provider without its key is skipped**, with a warning in the log, the same as `enabled: false`.
- **Mistakes stop the server** with a message naming them, such as an unknown provider or one listed for a
  job it can't do.
- **No file at all** works as Longbox did before FEAT-45: Metron for everything.

The server reads the file named by `INTEGRATIONS_FILE`. Both Docker Compose setups mount `integrations.yml`
from beside the compose file, at `/app/integrations.yml`. Restart the server after editing it.

## Characters

`characters` lists who appears in each issue, on its detail page, in the library's filter menu, and in the search bar
(`character IS Batman`) (FEAT-49). Metron sends them with every issue, so it costs nothing extra; ComicVine sends
them with the issue lookup it already makes for summaries and arcs.

Like story arcs, a character's id belongs to its catalog, so choosing a character in the filter finds the comics
that catalog credits them in. Pick one provider for `characters` to keep a character in one place: with
`[comicvine, metron]`, an issue ComicVine hasn't linked shows Metron's cast, and the filter lists each catalog's
Batman separately.

Issues looked up before FEAT-49 have no characters yet. The background refresh fills them in by itself: for Metron
at one issue every 30 seconds (about 8 hours for a 1,000-comic library), for ComicVine within
`backgroundRequestsPerHour`. Opening a comic fills in its own straight away.

## Switching story arcs between catalogs

Story arc ids belong to a catalog: Metron's arc 2071 and ComicVine's arc 2071 are different arcs, so every id
carries its source (`comicvine:61292`). When `storyArcs` lists a new catalog first, Longbox moves your saved arcs
to it on the next start, using the ComicVine ids Metron records for its arcs. An arc with no match stays on
its old catalog and still opens, as long as that catalog is enabled. The log says how many moved.

Moving arcs back from ComicVine to Metron isn't automatic: those arcs keep their ComicVine ids.

The arcs your comics are in join your arcs list by themselves, from whichever catalog `storyArcs` answers with (FEAT-46).
An arc you take off the list stays off, but only under that catalog's id: after a switch, the new catalog's copy of it
can join again.

## ComicVine

The API is free for **non-commercial use** at **200 requests per resource per hour** (issue lookups, arc lookups and
arc searches each count separately). It also blocks clients that send bursts. Longbox:

- **Paces every request** at one every 1.5 seconds, and keeps each resource under `requestsPerHour`.
- **Never makes a page wait for ComicVine's budget.** When it's spent, or ComicVine says to slow down, that
  resource rests for an hour and Longbox shows Metron's details instead.
- **Reads the library from the cache only.** Opening a comic looks it up if it isn't cached yet. A background
  refresh fills in the rest of your collection at `backgroundRequestsPerHour`, so a 1,000-comic library takes
  about 8 hours the first time.
- **Caches summaries for 90 days** (7 days for issues out in the last 90 days, 14 days when ComicVine had
  nothing), and arcs for 30 days.
- **Stops on the first rejected key or block page** until the server restarts. A bad key or a firewall block
  that's retried is how an IP gets banned.
- **Matches issues through Metron.** Metron records each issue's ComicVine id. An issue Metron hasn't linked
  shows Metron's details.

### Getting a key

1. Sign in, or create a free account, at <https://comicvine.gamespot.com/api/>. The page shows your key.
2. Write it, with no trailing newline, to `deploy/local/secrets/comicvine_api_key` (locally) or
   `/volume1/docker/longbox/secrets/comicvine_api_key` (on the NAS), then `chmod 600` it.
3. Run `docker compose up -d server`. A plain restart doesn't pick up new secrets.
4. Check the log: it lists each job's providers, such as `storyArcs: comicvine, metron`.

Running the server outside Docker, set `COMICVINE_API_KEY_FILE` (or `COMICVINE_API_KEY`) and
`INTEGRATIONS_FILE` in its environment.

## Adding a provider

1. **A client package** under `server/.../clients/<name>/`. It implements the domain interfaces for the jobs
   it can do: `IssueDetailsRepository`, `StoryArcCatalogRepository`, or `ComicBookMarketplaceRepository`.
   Follow ComicVine's rules: a `RateLimiter`, a `CredentialGuard`, and a Postgres cache.
2. **An entry in `Integrations.Provider`**, listing those jobs.
3. **A line in `Integrations.build`**, which builds it when it's enabled and has its key.

The domain chooses between providers (`EnrichComicBooksUseCase`, `FindStoryArcUseCase`,
`SearchStoryArcsUseCase`), so nothing else changes.
