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
| `server` | domain, contract | `rest` → `services` → `persistence` / `clients` |

**ArchUnit enforces this.** The tests in `architecture/` fail the build when a rule breaks, for example:

- Dependencies point inward only, and features don't depend on each other in cycles.
- Domain repositories are interfaces whose names end in `Repository`, and use cases end in `UseCase`.
- Server routes go through services. They never touch `persistence` or `clients` directly.
- API clients (Metron, eBay) are reached only through domain interfaces.
- Tests use fakes, not mocks, and every fake store passes the same contract as the real one.

```bash
./gradlew :architecture:test
```

If a rule seems wrong for your change, raise it in the pull request rather than working around it.

## ✅ Tests and coverage

- **Requirement:** every module keeps at least **95%** line coverage. `./gradlew verifyModuleCoverage` checks each
  module against the merged Kover report, so a module is credited for every test that runs its code, end-to-end
  ones included, and CI fails when any module is under. Codecov also checks each pull request: new and changed code
  needs **70%**, and overall coverage may not drop by more than 1%.
- Test classes end in `Test`, test functions start with `test`, and tests use `// Given`, `// When`, `// Then` comments.
- Coverage is measured with Kover: `./gradlew :koverHtmlReport`, then open `build/reports/kover/html/index.html`.
  Only device glue is left out (`coverageExcludedClasses` in `build.gradle.kts`): code that needs a real camera,
  Keystore or window, and calls logic that is measured. So are the server's `testFixtures`, which are test code.
- Codecov's overall number runs lower than Kover's, because a line with an untaken branch (`?:`, `?.`, `if`) doesn't
  count as covered. Keep it at **93%** or more.

### How Longbox is tested

From the inside out, each layer tests what the one inside it can't:

| Layer | Where | What it runs |
|---|---|---|
| Unit | each module's `test` source set | one behaviour, through the real classes behind it, with fakes only for repositories, stores and outside services |
| Store contracts | `server/.../<feature>/ports/*StoreContract` | what each store promises, run on both the real Postgres store and the fake the other tests use |
| Server integration | `server/src/test` | the server's routes and stores against a real Postgres, with Flyway's migrations |
| Composition root | `ServerEndToEndTest` | `Application.module` exactly as `main` wires it; only the outside services (Google, Metron, ComicVine, eBay) are swapped, through `OutsideServices` |
| Wire level | `MetronClientOverTheWireTest` | the HTTP clients against a real socket: timeouts, dropped connections, malformed bodies |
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
- **Fakes work.** A `Fake*` keeps state and follows the real thing's rules, so tests read it back like the real one. A
  fake store's rules are proven by its `*StoreContract`; add a rule there first, and both sides have to keep it.
- **One layer owns each behaviour.** Test it there, and not again further out unless the test is about the layers
  fitting together:

  | Layer | Owns |
  |---|---|
  | Store contract | ordering, keys, idempotency, whole-batch writes, each account seeing only its own |
  | Service or use case | the rules: limits, validation, what's announced |
  | Route | sign-in, status codes, JSON, ids that aren't ids, errors that give nothing away |
  | ViewModel | what the screen shows, and what each action changes |
  | Screen | what's on it and where each tap goes |

- **A test has to earn its place.** Leave out one that only repeats a constant, a getter or a pass-through, or that
  can't fail unless another does too.
- **Test through the real wiring.** End-to-end tests start the composition roots, not copies of them, so a module
  left out of `Application.module` or `AppGraph` fails a test: the server's whole, and the client's through the UI
  journeys. `AppGraph` keeps its repositories to itself, so the client-against-server tests use `AppClient`, built
  the same way; keep the two in step. Fake only what Longbox doesn't own: `FakeMetron`
  and `FakeEbay` (in the server's `testFixtures`) answer as the real services do.
- **One database for the suite.** `TestDatabase` starts one Postgres container and empties it between tests. Set
  `LONGBOX_TEST_DATABASE_URL` (and `_USER`, `_PASSWORD`) to use a Postgres you already run instead of Docker.
- **Fail at the wire, not just in a mock.** Where a client's handling of a slow, dropped or garbled response matters,
  test it against a local socket that misbehaves.
- **Journeys check the server, not just the screen.** After a UI journey acts, it asks the server, from another of the
  account's devices, whether the change landed.
- UI and end-to-end tests need a display: on Linux without one, run them under `xvfb-run --auto-servernum`.

```bash
xvfb-run --auto-servernum ./gradlew :koverXmlReport verifyModuleCoverage   # every test, then each module's coverage
./gradlew :e2e:test                                                       # just the end-to-end suite
```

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
