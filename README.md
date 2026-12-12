![Longbox Rainbow Logo](docs/img/logo_longbox-rainbow.png)


[![Release](https://github.com/guturner/longbox/actions/workflows/release.yml/badge.svg)](https://github.com/guturner/longbox/actions/workflows/release.yml)
[![Version](https://img.shields.io/github/v/release/guturner/longbox)](https://github.com/guturner/longbox/releases/latest)
[![Coverage](https://codecov.io/gh/guturner/longbox/graph/badge.svg)](https://codecov.io/gh/guturner/longbox)

# **Longbox**
**See your comic book collection on any device, anytime, anywhere!**

Longbox keeps your collection in sync across Android, Windows, and the Web. Generate and print QR codes to attach to your boxes in the real world, scan them with the app, and then scan comic book barcodes to fill your digital collection.

![Longbox Devices](docs/img/gif_longbox_devices.gif)

**Your data, your server.**

- **It's your database.** Everything lives in Postgres on a machine you control. No Longbox account, no third-party analytics.
- **Only you get in.** Sign-in is through Google, but the server accepts only the accounts on your `ALLOWED_GOOGLE_EMAILS` list.
- **Backed up nightly.** The Synology setup takes a nightly `pg_dump`, a standard file any Postgres can restore.
- **No lock-in.** The comic book catalog comes from Metron under CC BY-SA 4.0, and the code is open-source.
- **Works offline.** Phones keep a cache and an outbox, so you're never stuck waiting on the server.

## What it does

| Flow | How |
|---|---|
| Scan boxes / weekly pull | The barcode button in a container → *Add to Collection*. Each barcode is validated on the device, queued, and looked up in the background at Metron's rate limit. |
| Library | Cover A thumbnails, grouped by series then issue number (handles `0`, `½`, `1.MU`, `Annual 1`…). Filter by series, writer, artist, story arc, publisher and container. Sort by series, newest release, or recently added. Long-press to multi-select, then move or remove in bulk. Grid view everywhere; open a container to flip through it like a real box. |
| Comic detail | All main covers, release (store) date and cover date, summary, event tags, creators (tap for a bio), and your copies including variants. Track a series on your pull list from here. |
| Containers | Organise your library into named stacks, short boxes (up to 150), and long boxes (up to 300). A full box takes no more comics: scanning or moving into it warns you and stops, and the fill label turns amber at 80% and red at 95%. Containers live on a 3-column grid; each row is colour-coded. Long-press to drag a container to any slot; dropping onto an occupied slot swaps. Each container can have a logo label (Marvel, DC, Batman, etc.); the logo appears as a badge on the grid pill and can be embedded in a generated QR code. Scan the QR code to jump straight to that container. |
| In a shop | **Already In Collection?** scan → owned / own a different cover or printing / not owned. **I bought it** queues the add until you're home. |
| New releases | A cover grid like All Comics, filled in publisher by publisher as each one loads (checked publishers first); a publisher that fails can be retried on its own. Per-publisher filter chips; Benitez Productions, Boom! Studios, Dark Horse Comics, DC Comics, Dynamite Entertainment, IDW Publishing, Image Comics, Marvel and Titan Comics on by default; Ablaze Publishing and Archie Comics listed but off. Toggle chips to narrow or expand. Add a publisher to `ComicBookPublishers.kt` to fetch it; `DEFAULT_PULL_LIST_PUBLISHERS` in `PullListPublishers.kt` keeps the pull list to DC, Marvel, Dynamite and Titan. |
| Search | The search bar above the shelves searches the whole collection: `publisher IS DC Comics AND issue BETWEEN 30 AND 50`, `writer CONTAINS king`, `year >= 2020`, or plain words. Suggestions complete fields, operators and your own values as you type. Containers with matches stay in full colour with a count; the rest fade. The barcode button beside it scans to `barcode = …`. |
| Story arcs | **Story Arcs** (in the Show All Comics menu) lists your arcs, synced across devices. Add Metron's story arcs and events, or make your own with the same fields (name, description, image) plus a colour. Attach arcs to a comic from its page, or to a selection with **Tag**. Arcs show on covers by colour and name (a long name ends in "…"; up to 3, then "+N more"), and in the arc filter. |
| Pull list | Track publishers and series you want to buy each week. Add a publisher from the pull list screen or add a series from any comic's detail page. On desktop and web the week's issues fill the window as a grid of cards. Long-press an issue and choose **Find on eBay** to search for it (opens the eBay app on Android). With preferred sellers set (Settings → Marketplace, drag to order), it opens the listing of the first of them who has the issue, or searches every seller when none does. Stored locally on-device. |
| Price Check | Select one comic in All Comics and choose **Price Check**: printing (read from the barcode), cover, condition (M, NM, VF, FN, VG, GD, FR, PR) and raw or slabbed, then live eBay listings for it, plus a link to what it sold for on eBay. Needs eBay keys on the server; see [docs/MARKETPLACE.md](docs/MARKETPLACE.md). |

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

## Formatting

Kotlin formatting is enforced by [ktlint](https://pinterest.github.io/ktlint/) with the rules in `.editorconfig`. It runs as part of `./gradlew build` (via `check`) and on every pull request, and any violation fails the build.

```bash
./gradlew ktlintCheck    # report violations
./gradlew ktlintFormat   # fix the ones ktlint can fix itself
```

Test conventions: test classes and files end in `Test`, test functions start with `test`, `@Test` sits on its own line, and tests aren't grouped with divider comments — the test names say what they cover.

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
