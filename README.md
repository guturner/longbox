![Longbox Rainbow Logo](docs/img/logo_longbox-rainbow.png)


[![Release](https://github.com/guturner/longbox/actions/workflows/release.yml/badge.svg)](https://github.com/guturner/longbox/actions/workflows/release.yml)
[![Version](https://img.shields.io/github/v/release/guturner/longbox)](https://github.com/guturner/longbox/releases/latest)
[![Coverage](https://codecov.io/gh/guturner/longbox/graph/badge.svg)](https://codecov.io/gh/guturner/longbox)



Scan comic barcodes with your phone, keep your collection in sync on Android, Windows and the web, and check "do I already own this?" in a shop with no signal.

- **Clients:** one Kotlin Multiplatform codebase. Android (Compose + CameraX + ZXing), Windows (Compose Desktop, MSI) and Web (Compose/Wasm, served by the server).
- **Server:** Kotlin + Ktor + Postgres, self-hosted in Docker on a Synology DS923+.
- **Data:** [Metron](https://metron.cloud) — free, has UPC lookup, release dates, variants, events and creator bios. CC BY-SA 4.0.
- **Offline-first:** a cached library plus a durable on-device outbox. Scans made away from home sync when you're back.

## What it does

| Flow | How |
|---|---|
| Scan boxes / weekly pull | **Scan** → *Add to library*. Each barcode is validated on the device, queued, and looked up in the background at Metron's rate limit. |
| Library | Cover A thumbnails, ordered by title then issue number (handles `0`, `½`, `1.MU`, `Annual 1`…). Filter by title, writer, artist, event and publisher. Sort by title or scan date. Multi-select (long-press) to move or remove in bulk. Three views: grid, timeline and cover (immersive card-flip). |
| Comic detail | All main covers, release (store) date and cover date, summary, event tags, creators (tap for a bio), and your copies including variants. Track a series on your pull list from here. |
| Containers | Organise your library into named boxes, binders or stacks. Containers live on a 3-column grid; each row is colour-coded. Long-press to drag a container to any slot; dropping onto an occupied slot swaps. Each container can have a logo label (Marvel, DC, Batman, etc.); the logo appears as a badge on the grid pill and can be embedded in a generated QR code. Scan the QR code to jump straight to that container. |
| In a shop | **Do I own this?** scan → owned / own a different cover or printing / not owned. **I bought it** queues the add until you're home. |
| New releases | Per-publisher filter chips; DC Comics, Marvel, Dynamite Entertainment and Titan Comics on by default. Toggle chips to narrow or expand. Edit `FOLLOWED_PUBLISHERS` in `ReleaseUseCases.kt` to change the defaults. |
| Pull list | Track publishers and series you want to buy each week. Add a publisher from the pull list screen or add a series from any comic's detail page. Stored locally on-device. |

## Project layout

```
shared/domain        entities, use cases, ports              (pure Kotlin, all tests live here)
shared/contract      HTTP DTOs + mappers (server ⇄ clients)
shared/data          Ktor client, offline outbox + cache, token ports, pull list store
shared/presentation  ViewModels
shared/ui            Compose Multiplatform screens + AppGraph
androidApp desktopApp webApp server
deploy/synology      docker-compose for Synology Container Manager
deploy/local         docker-compose for local development
docs/                ARCHITECTURE · SECURITY · DATA-SOURCES · SYNOLOGY
scripts/             release · deploy-local · synology-package · adb-debug · db-console · gen-icons
```

## Prerequisites

1. **Metron account** — [metron.cloud](https://metron.cloud), free. The server uses HTTP Basic auth with your username and password.
2. **Google OAuth clients** — three clients from [Google Cloud Console](https://console.cloud.google.com): one Android, one Desktop, one Web. All three client ids go in the server's `GOOGLE_CLIENT_IDS`. List your Google email in `ALLOWED_GOOGLE_EMAILS`.
3. **Android SDK** — add `sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk` to `local.properties` at the repo root (Android Studio writes this automatically; needed for command-line builds).
4. **Gradle properties** — in `~/.gradle/gradle.properties`:
   ```
   longbox.serverUrl=https://longbox.yourdomain.com   # production, or http://10.0.2.2:8080 for emulator dev
   longbox.googleWebClientId=<web-client-id>.apps.googleusercontent.com
   ```

## Running the server locally

**Option A — Docker (recommended):**
```bash
# 1. Create secret files (one value each)
mkdir -p deploy/local/secrets
echo "anypassword"    > deploy/local/secrets/db_password
echo "yourMetronPass" > deploy/local/secrets/metron_password

# 2. Edit deploy/local/.env — fill in your values:
#   METRON_USERNAME=your-metron-username
#   METRON_USER_AGENT=Longbox/0.1 (github.com/you)
#   GOOGLE_CLIENT_IDS=<android-id>,<desktop-id>,<web-id>
#   ALLOWED_GOOGLE_EMAILS=you@gmail.com
#   BEHIND_PROXY=false

# 3. Build and start (builds fat jar + web distribution + Docker image, then brings up Postgres + server)
./scripts/deploy-local.sh
```
Server is now at **http://localhost:8080**. Watch logs: `docker compose -f deploy/local/docker-compose.yml logs -f server`. Stop: `docker compose -f deploy/local/docker-compose.yml down`.

**Option B — Gradle (faster iteration, needs Postgres running separately):**
```bash
cp server/.env.example server/.env   # then edit with your credentials
./gradlew :server:run
```

## Running the client apps

### Against the local server

**Desktop:**
```bash
./gradlew :desktopApp:run
```
On first launch the app creates `%LOCALAPPDATA%\Longbox\longbox.properties`. Edit it (or use the in-app settings gear) to set:
```
serverUrl=http://localhost:8080
googleDesktopClientId=<desktop-client-id>.apps.googleusercontent.com
googleDesktopClientSecret=<desktop-client-secret>
```

**Android (emulator):**
Set `longbox.serverUrl=http://10.0.2.2:8080` in `~/.gradle/gradle.properties` (the emulator routes `10.0.2.2` to your machine's localhost), rebuild, and run from Android Studio. Note: the debug build variant allows cleartext HTTP so this works without HTTPS.

**Android (physical device):** point `longbox.serverUrl` at your machine's LAN IP, e.g. `http://192.168.1.x:8080`, and rebuild.

**Web:** the web app is always served by the server, so it automatically talks to whichever server served it. With the Docker stack running, open http://localhost:8080 in a browser.

### Against the production server

Change `longbox.serverUrl` in `~/.gradle/gradle.properties` to your production URL (e.g. `https://longbox.yourdomain.com`) and rebuild the Android or Desktop app. The Desktop app can also switch at runtime by editing `longbox.properties` and restarting. See [docs/SYNOLOGY.md](docs/SYNOLOGY.md) for the production server setup.

## Running tests

```bash
# Run all tests
./gradlew :shared:domain:jvmTest :shared:presentation:desktopTest :server:test

# Individual suites
./gradlew :shared:domain:jvmTest          # domain entities, use cases, barcode parsing
./gradlew :shared:presentation:desktopTest  # ViewModel regression tests
./gradlew :server:test                    # Ktor routes, services, Metron mapper, rate limiter
```

> **Note:** `:shared:data` has no JVM test target — its tests run via `wasmJs`. `:shared:presentation:compileKotlinJvm` does not exist; use `desktopTest`.

## Scripts

| Script | Platform | What it does |
|---|---|---|
| `scripts/deploy-local.sh` | Bash | Builds the server fat jar and web Wasm distribution, builds a `longbox-server:local` Docker image, and starts the full local stack (`db` + `server`) via `deploy/local/docker-compose.yml`. Verifies that secrets exist before building. |
| `scripts/synology-package.sh [version]` | Bash | Builds the server fat jar and web distribution, builds a versioned Docker image, and saves it as `longbox-server-<version>.tar.gz` for import into Synology Container Manager. If no version argument is given, the latest git tag is used (falling back to `dev`). |
| `scripts/release.sh <version>` | Bash | Creates a signed annotated git tag (`v<version>`) and pushes it to origin, triggering the GitHub Actions release workflow. Example: `./scripts/release.sh 0.3.0` |
| `scripts/release.ps1 -Version <version>` | PowerShell | Same as `release.sh` but for Windows. Example: `.\scripts\release.ps1 -Version 0.3.0` |
| `scripts/adb-debug.sh` | Bash | Interactive wireless ADB setup. Two modes: (1) USB-connected — switches the device to TCP mode so you can unplug the cable; (2) already-paired — connects by IP/port. Optionally tails logcat filtered to the Longbox process. Requires `adb` in `$PATH`. |
| `scripts/db-console.sh` | Bash | Opens a `psql` shell inside the running local Docker stack (`deploy/local/docker-compose.yml`). Requires the stack to be up. |
| `scripts/gen-icons.ps1 [-Source <path>]` | PowerShell | Generates Android launcher icons from a 512×512 source PNG, resizing to mdpi (48px), hdpi (72px), xhdpi (96px), xxhdpi (144px) and xxxhdpi (192px) using bicubic interpolation. Writes directly to `androidApp/src/main/res/mipmap-*/ic_launcher.png`. |

## Deploying to Synology

See [docs/SYNOLOGY.md](docs/SYNOLOGY.md) for step-by-step instructions including HTTPS setup, secrets, Watchtower auto-updates and the optional Tailscale integration.

## Status

All modules compile. Domain, presentation, data and server tests pass. Android and Desktop clients build and run. The web client (Kotlin/Wasm) is Beta per the KMP stability table — it compiles and runs but `compileCommonMainKotlinMetadata` has a pre-existing failure on `androidx.lifecycle.viewmodel.compose` that does not affect any per-target build.

Release APK: `isMinifyEnabled = true` with no custom ProGuard rules. `kotlinx.serialization`'s serializer lookup relies on class names that R8 may rename, which will cause a launch crash in a minified release build. Add a `proguard-rules.pro` before shipping — see [docs/SECURITY.md](docs/SECURITY.md#known-gaps).

Pending:
- WorkManager so Android drains the outbox when the app isn't in the foreground.
- ProGuard rules for `kotlinx.serialization`.
- Optional Tailscale on the NAS for immediate sync while roaming.

## Style notes

Constructor injection with explicit wiring (no DI framework), `/api/v1` versioned routes, explicit `asX/asXDto` mappers (nullable instead of `Optional`), `// Given / When / Then` tests, and `kotlinx.coroutines.test.runTest` for all multiplatform tests (`runBlocking` compiles on JVM only). These carry over the patterns from `queuehaven` and `codex`, translated to idiomatic Kotlin.
