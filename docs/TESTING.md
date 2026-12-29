# How Longbox is tested, and why

Three ideas shape Longbox's tests. Each answers a different question, so they don't compete:

| Idea | Decides | In Longbox |
|---|---|---|
| **Clean Architecture** | where a stand-in *can* go | at a port, or at an outside service's protocol. Nowhere else has a seam |
| **Classicist testing** | how one test is written | real collaborators, then a check of the result or the state left behind |
| **Testing honeycomb** | where most of the effort goes | for the server, through its API on a real database |

[CONTRIBUTING.md](../CONTRIBUTING.md#-tests-and-coverage) has the rules to follow when adding a test. This page is the reasoning.

## The honeycomb, negotiated

Spotify's [honeycomb](https://engineering.atspotify.com/2018/01/testing-of-microservices/) is about testing *one service*: mostly **integration tests** that start it with its database and use its API, a few **implementation detail tests** for code that is complicated in itself, and as few as possible of what it calls **integrated tests**, which pass or fail by whether some other system is right.

Longbox has one service, `server`, and three clients that must work without it. So it takes the honeycomb where it fits:

| Honeycomb | Longbox |
|---|---|
| **Integration** (most) | Every `*RoutesTest`, `SecurityTest` and `ServerEndToEndTest` runs `Application.module`, exactly as `main` wires it, on a migrated Postgres, over HTTP (`longboxServer`). Metron, ComicVine, eBay, Google and the cover CDNs are stood in for at their protocol, so the real clients, caches and mappers run too. The JDBC stores and cached catalogs are tested on Postgres directly |
| **Implementation detail** (some) | Barcodes, sorting, search, mappers, rate limiters, box dividers: rules with many cases, tested where they live |
| **Integrated** (few) | `e2e`: the apps against the server. Kept small, but kept (below) |

Where it departs from the original, on purpose:

- **The domain keeps its own tests.** It isn't an implementation detail of the server: the phone runs the same rules offline. A business rule tested through an entity's or use case's public API is behaviour, not structure.
- **Service tests keep their fakes.** They hold the rules with the most cases (limits, naming, retries), and their fakes are proven (below). Measured in December 2026, a service test took about 3 ms and a route test on the whole server about 160 ms, so moving the 190 or so of them would add some 30 seconds to every run for little: the route tests already prove the wiring and the SQL.
- **`e2e` stays.** Spotify avoids tests that need another team's system. Here both ends are ours and ship together, and offline sync, the riskiest thing Longbox does, only exists between them.
- **Contract tests fill the gap honeycombs leave.** A stand-in is only as good as its likeness to the real thing, so each kind has something to hold it to it.

## Classicist, and what keeps it honest

Longbox takes the classicist side of [Mocks Aren't Stubs](https://martinfowler.com/articles/mocksArentStubs.html). The unit is a behaviour, not a class, and there's no mocking library. That's a house rule rather than part of the school, which allows mocks where a collaborator is awkward. It's stricter because a fake that works can be read back like the real thing, and can be held to a contract.

**Counting calls** is for when the call *is* the requirement: a request to a rationed API, a poll, or a change that must not be sent twice. A published event is an output, so recording those is checking a result.

The weak point of this style is a fake that drifts from what it stands for. So:

| Stand-in | Held to the real thing by |
|---|---|
| `Fake*Store` (server) | `*StoreContract`, run on both the fake and the `Jdbc*Store` |
| The clients' fake containers, collection, story arcs and pull list (`shared/testing`, and the screens' `FakeLibrary`) | `ContainerRepositoryContract`, `ComicBookCollectionRepositoryContract`, `UserStoryArcRepositoryContract` and `PullListRepositoryContract`, run on each fake and, in `e2e`, on the real repository against the real server |
| `FakeMetron` | `metron-shapes.json`: `MetronShapesTest` checks the fake and the DTOs against it, and [`scripts/metron-drift.py`](DATA-SOURCES.md#checking-for-drift) checks Metron itself |
| `FakeEbay` | `ebay-shapes.json`: `EbayShapesTest` checks the fake and the DTOs against it, and [`scripts/ebay-drift.py`](MARKETPLACE.md#checking-for-drift) checks eBay itself. Shapes rather than captured answers, since eBay's license doesn't let its listings be kept |
| `FakeComicVine` | answers captured from ComicVine |
| Today's apps, standing in for older ones | `OldAppsTest`: what each release's apps sent, replayed against the server as it is now |

**Not covered:** the smaller client fakes (sessions, aliases, catalog searches) have no contract, and the web app is compiled but not tested as Wasm: the shared code's tests run on the JVM.

## Can it fail?

A test that passes whatever the code does is worse than none, since it reads as cover. In December 2026 two journeys turned out to be like that: with the settings dialog's choices and the shelves' gestures disconnected, both still passed, as did nearly every screen test. Line coverage can't show this, because the lines did run.

So break it and see: disconnect what the test is named for, and check that the test fails. It matters most for journeys, whose ending is easily something that was on screen all along, and for ownership checks, where a store may refuse to write a stranger's row, or only to show it. A test of the second kind has to look at the rows (`testAttachWritesNothingForSomeoneElsesComic`).

Who owns what is tested twice over, deliberately. The store contracts, on Postgres, hold each query to it. `SecurityTest` sends every request that names something by its id as another account, and then as its owner, which shows it was the account that was refused. **Add new routes with an id in them there.**

## On the rings

From the inside out. Each ring's tests use the real code of the rings inside it.

| Ring | Modules | Tested by | Real | Stood in for |
|---|---|---|---|---|
| Entities, use cases | `shared/domain` | its own tests | all domain code | the ports |
| Interface adapters | `shared/contract`, `shared/data`, `shared/presentation` | mappers; repositories on a scripted HTTP engine; ViewModels with real use cases | adapters and domain | the server, the ports |
| Interface adapters | `server`: `rest`, `services`, `persistence`, `clients` | the honeycomb above | everything, Postgres included | outside services |
| Frameworks and drivers | `shared/ui`, `androidApp`, `desktopApp` | Compose and Robolectric tests | screens, ViewModels, use cases | platform, repositories |
| Every ring at once | `e2e` | repositories, then whole journeys through the screens | apps, server, Postgres | outside services |
| The arrows between them | `architecture` | ArchUnit | | |

The Dependency Rule is what makes the rest possible: inner rings name what they need as ports, so there's always a seam where a stand-in belongs, and never a reason to put one anywhere else. No behavioural test can show that the rule is kept, so ArchUnit checks it, along with the testing rules themselves: no mocks, every fake store under contract, along with every fake of a client repository that has one, and route tests on the whole server.
