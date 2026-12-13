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

```bash
./gradlew :architecture:test
```

If a rule seems wrong for your change, raise it in the pull request rather than working around it.

## ✅ Tests and coverage

- **Requirement:** new and changed code needs at least **70%** coverage. Codecov checks each pull request
  against this patch target, and overall coverage may not drop by more than 1%.
- **Goal:** aim for **90%**. That's the personal bar for this project.
- Test classes end in `Test`, test functions start with `test`, and tests use `// Given`, `// When`, `// Then` comments.
- Coverage is measured with Kover: `./gradlew :koverHtmlReport`, then open `build/reports/kover/html/index.html`.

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
