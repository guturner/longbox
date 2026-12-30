# Contributing to Longbox

Thanks for helping out! Longbox is a personal project, so a few house rules keep it easy to maintain.

## 🏛️ Clean Architecture

Longbox follows a negotiated reading of Clean Architecture, organised package-by-feature
(`com.guturner.longbox.<layer>.<feature>.<role>`). See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

| Layer | Depends on | Holds |
|---|---|---|
| `shared/domain` | nothing (pure Kotlin) | entities, use cases, repository interfaces |
| `shared/contract` | domain | HTTP DTOs and mappers |
| `shared/data` | domain, contract | repository implementations, offline cache and outbox |
| `shared/presentation` | domain | ViewModels and UI state |
| `shared/ui` · apps | presentation, data, domain (never contract) | Compose screens and wiring |
| `shared/testing` | domain | fakes and contracts the client modules' tests share; never shipped |
| `server` | domain, contract | `rest` → `services` → `persistence` / `clients` |

**ArchUnit enforces this.** The tests in `architecture/` fail the build when a rule breaks, for example:

- Dependencies point inward only, and features don't depend on each other in cycles.
- Domain repositories are interfaces whose names end in `Repository`, and use cases end in `UseCase`.
- Server routes go through services. They never touch `persistence` or `clients` directly.
- API clients (Metron, ComicVine, eBay) are reached only through domain interfaces.
- Tests use fakes, not mocks; every fake store, and every fake of a client repository with a contract, passes the same
  contract as the real one; and route tests run the whole server.

```bash
./gradlew :architecture:test
```

If a rule seems wrong for your change, raise it in the pull request rather than working around it.

## ✅ Tests and coverage

- **Requirement:** every module keeps at least **95%** line coverage. `./gradlew verifyModuleCoverage` checks each
  module against the merged Kover report, so a module is credited for every test that runs its code, end-to-end
  ones included, and CI fails when any module is under. Codecov also comments on each pull request: overall coverage
  may not drop by more than 1%, and it reports how much of the new and changed code is covered against a target of
  70%, which doesn't fail the check.
- Test classes end in `Test`, test functions start with `test`, and tests use `// Given`, `// When`, `// Then` comments.
- Coverage is measured with Kover: `./gradlew :koverHtmlReport`, then open `build/reports/kover/html/index.html`.
  Only device glue is left out (`coverageExcludedClasses` in `build.gradle.kts`): code that needs a real camera,
  Keystore or window, and calls logic that is measured. So are the server's `testFixtures`, which are test code.
- Codecov's overall number runs lower than Kover's, because a line with an untaken branch (`?:`, `?.`, `if`) doesn't
  count as covered. Keep it at **93%** or more.

### How Longbox is tested

[docs/TESTING.md](docs/TESTING.md) explains the strategy: classicist tests, a honeycomb for the server, and how they sit
on the rings. From the inside out, each layer tests what the one inside it can't:

| Layer | Where | What it runs |
|---|---|---|
| Unit | each module's `test` source set | one behaviour, through the real classes behind it, with fakes only for repositories, stores and outside services |
| Contracts | `server/.../<feature>/ports/*StoreContract`, `shared/testing` | what each store and the client's main repositories (containers, collection, story arcs, pull list) promise, run on both the real one and the fakes the other tests use |
| Server integration | `*RoutesTest`, `SecurityTest` | the whole server through its API: `Application.module` exactly as `main` wires it, on a real Postgres with Flyway's migrations. Only what's outside it (Google, Metron, ComicVine, eBay, cover hosts, the clock) is swapped, through `OutsideServices` |
| Server as a whole | `ServerEndToEndTest` | the same server, for what's no one route's: background jobs, plugins, starting, stopping, losing the database |
| Stores and caches | `Jdbc*Test`, `Cached*CatalogTest`, `*MigrationTest` | SQL, queues and migrations, on the same Postgres |
| Wire level | `*OverTheWireTest` | the Metron, ComicVine and eBay clients over a real socket: dropped connections, redirects, headers |
| Older apps | `OldAppsTest` | what each release's apps sent, replayed against the server as it is now |
| Client against server | `e2e/` | the apps' repositories and use cases (`AppClient`, wired as `AppGraph` wires them) against the real server: offline-first sync, two devices on one account, roaming between networks |
| UI journeys | `e2e/.../journeys` | the whole `LongboxApp` in a desktop window, driven like a user, against a real server on a port |
| Android | `androidApp/src/test` | the Android shell's screens and storage with Robolectric |

Guidelines that come with it:

- **Test what it does, not how.** Longbox takes the classicist side of
  [Mocks Aren't Stubs](https://martinfowler.com/articles/mocksArentStubs.html): act, then check the result or the state
  left behind, never which methods were called. Ask of each assertion: could I refactor without changing behaviour and
  break this? A fake may count calls only where the call *is* the behaviour: a request to Metron or eBay (each one is
  rationed), polling, a refresh, or a change that must not have been sent. There's no mocking library, and ArchUnit
  keeps it that way.
  > 💡**Mocks vs. Fakes?** What's the difference? Consider a chef rehearsing for an upcoming restaurant opening. Both Mocks and Fakes setup a fake restaurant for the team to practice in; however, what happens when the waiter takes an order to the kitchen changes.
  >
  > A Mock would have the waiter take a pre-prepared food order to the fake kitchen. After handing it in, the kitchen staff would return a piece of paper listing the food they prepared.
  > 
  > A Fake would have the waiter actually go through the motions of asking a fake customer for their order, taking it back to the fake kitchen, and the chef actually putting together a fake order with plastic food to return to the customer.
  >
  > Why does it matter? A Mock tests the *interaction* (did the waiter say the right things to the kitchen?), a Fake tests the *outcome* (did the customer get the right meal?). Some waiters (or software services) work in different ways, but they still reach the same outcome - that's what matters.
  
- **Fakes work.** A `Fake*` keeps state and follows the real thing's rules, so tests read it back like the real one. A
  fake store's rules are proven by its `*StoreContract`, and a fake client repository's by its
  `*RepositoryContract` in `shared/testing`; add a rule there first, and every side has to keep it. The clients' shared fakes are in
  `shared/testing`: use those rather than writing another.
- **Ask the server, not its parts.** A route test starts with `longboxServer { … }`, signs in, and arranges what it needs
  through the API, or through `db` for what the API can't do. Set `metron`, `ebay` and the rest up as they'd answer.
  Pass `breakable = true` for a database of the test's own, to have it refuse writes or lose a table; it costs a full
  migration, so only for that.
- **One layer owns each behaviour.** Test it there, and not again further out unless the test is about the layers
  fitting together:

  | Layer | Owns |
  |---|---|
  | Store contract | ordering, keys, idempotency, whole-batch writes, each account seeing only its own |
  | Service or use case | the rules: limits, validation, what's announced |
  | Route, on the whole server | sign-in, status codes, JSON, ids that aren't ids, errors that give nothing away, and that the service, its SQL and the outside clients fit together |
  | ViewModel | what the screen shows, and what each action changes |
  | Screen | what's on it and where each tap goes |

- **A test has to earn its place.** Leave out one that only repeats a constant, a getter or a pass-through, or that
  can't fail unless another does too.
- **A journey must fail when what it's named for breaks.** Disconnect it and see. End on something that wasn't already
  on screen: the choice still chosen when the dialog opens again, or the change as another device sees it.
- **Test through the real wiring.** Route and end-to-end tests start the composition roots, not copies of them, so a module
  left out of `Application.module` or `AppGraph` fails a test: the server's through its routes, and the client's through the UI
  journeys. `AppGraph` keeps its repositories to itself, so the client-against-server tests use `AppClient`, built
  the same way; keep the two in step. Fake only what Longbox doesn't own: `FakeMetron`
  and `FakeEbay` (in the server's `testFixtures`) answer as the real services do.
- **Keep `e2e` small.** It's the slowest suite by far. Test there only what needs an app and the server together.
- **One database for the suite.** `TestDatabase` starts one Postgres container and empties it between tests. With no
  Docker, every test that needs it is skipped, route tests included, so check the skipped count, or set
  `LONGBOX_REQUIRE_TEST_DATABASE=true`, as CI does, to have them fail instead. Set
  `LONGBOX_TEST_DATABASE_URL` (and `_USER`, `_PASSWORD`) to use a Postgres you already run instead of Docker.
- **Fail at the wire, not just in a stand-in.** Where a client's handling of a slow, dropped or garbled response matters,
  test it against a local socket that misbehaves.
- **Journeys check the server, not just the screen.** After a UI journey acts, it asks the server, from another of the
  account's devices, whether the change landed.
- UI and end-to-end tests need a display: on Linux without one, run them under `xvfb-run --auto-servernum`.

```bash
# every test, then each module's coverage
xvfb-run --auto-servernum ./gradlew :koverXmlReport verifyModuleCoverage :shared:testing:jvmTest :architecture:test
# just the end-to-end suite
xvfb-run --auto-servernum ./gradlew :e2e:test
```

### When you release

The server on the NAS updates itself, while a phone may be releases behind. So record what this release's apps send and
get back, and commit the file it writes to `server/src/test/resources/releases`:

```bash
LONGBOX_RECORD_RELEASE=1.11.0 ./gradlew :server:test --tests '*OldAppsTest' --rerun
```

Add new requests to `CurrentApps` as the apps start sending them. Don't change an older release's file to make
`OldAppsTest` pass: it's telling you that release's apps would break. Delete one once nobody can still be running it.

### When a Metron DTO changes

`MetronShapesTest` fails until `server/src/test/resources/metron-shapes.json` says the same; copy the new shapes from its
message. Then check them against Metron with `scripts/metron-drift.py`
([docs/DATA-SOURCES.md](docs/DATA-SOURCES.md#checking-for-drift)), and run it now and then anyway.

### When an eBay DTO changes

The same goes for `EbayShapesTest`, `server/src/test/resources/ebay-shapes.json` and `scripts/ebay-drift.py`
([docs/MARKETPLACE.md](docs/MARKETPLACE.md#checking-for-drift)).

## 🧹 Formatting

ktlint runs on every build and pull request:

```bash
./gradlew ktlintFormat   # fix what it can
./gradlew ktlintCheck    # report the rest
```

## 🛡️ Vulnerable dependencies

CI fails when any dependency has a known vulnerability rated medium or worse (CVSS 4.0+, so critical, high and
medium). Low ones, and ones not scored yet, are listed in the run's summary but don't fail it. The scan lists
every dependency Gradle resolves, then checks them against [OSV.dev](https://osv.dev/) with
[OSV-Scanner](https://google.github.io/osv-scanner/). To run the same check locally (with `osv-scanner` installed):

```bash
find . -name '*gradle.lockfile' -not -path './.git/*' -delete
./gradlew --init-script scripts/lock-all-dependencies.init.gradle.kts resolveAndLockAll --write-locks --no-configuration-cache
osv-scanner --config=osv-scanner.toml --recursive ./
```

Locally, `osv-scanner` lists every severity and exits 1 on any of them; check the CVSS column for what CI would fail on.

The first command clears out lockfiles from an earlier scan; the second leaves a fresh `gradle.lockfile` in each
project. Don't commit them; they'd only go stale.

Build tooling isn't scanned, since it never ships: Gradle plugins, ktlint, and AGP's on-device test platform.

The fix is usually bumping the version in `gradle/libs.versions.toml`, or pinning the transitive one that's vulnerable.
If a vulnerability really doesn't apply, add it to `osv-scanner.toml` with a reason and an `ignoreUntil` date.

## 🔀 Pull requests

1. Open or pick an issue, and branch from `main` (e.g. `feat-42`, `fix-90`).
2. Prefix commits with the issue tag, like `[FEAT-42] …`.
3. Before you push, run `./gradlew build :architecture:test`.
4. Never commit secrets: `.env` files and `secrets/` folders are git-ignored for a reason.
5. What you contribute is licensed as Longbox is, under the [AGPL](LICENSE), version 3 or later.
