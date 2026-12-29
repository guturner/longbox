![Longbox Rainbow Logo](docs/img/logo_longbox-rainbow.png)
 
 
[![Release](https://github.com/guturner/longbox/actions/workflows/release.yml/badge.svg)](https://github.com/guturner/longbox/actions/workflows/release.yml)
[![Version](https://img.shields.io/github/v/release/guturner/longbox)](https://github.com/guturner/longbox/releases/latest)
[![Coverage](https://codecov.io/gh/guturner/longbox/graph/badge.svg)](https://codecov.io/gh/guturner/longbox)
[![OSV-Scanner](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fguturner%2Flongbox%2Fbadges%2Fosv-scanner.json)](https://github.com/guturner/longbox/actions/workflows/vulnerabilities.yml)
 
# **Longbox**
**See your comic book collection on any device, anytime, anywhere!**
 
Longbox keeps your collection in sync across Android, Windows, and the Web. Generate and print QR codes to attach to your boxes in the real world, scan them with the app, and then scan comic book barcodes to fill your digital collection.
 
<p align="center">
  <img src="docs/img/longbox-promo.gif" width="100%"
       alt="Longbox running on the web, Windows and Android, showing comic shelves, new releases and issue details">
</p>
 
**Your data, your server.**
 
- **It's your database.** Your collection lives in a [Postgres database](https://www.postgresql.org/) on a machine you control. While Google is used for authentication, there is no Longbox account and the application collects no analytics. [See a list of what data leaves Longbox here.](docs/SECURITY.md#what-leaves-your-network).
- **Only you get in.** Sign-in is through Google, but the server accepts only the accounts on your `ALLOWED_GOOGLE_EMAILS` list.
- **Backed up daily.** The Docker setup takes a `pg_dump` every 24 hours and keeps 30 days of them. Here's [how to check and restore one](docs/SYNOLOGY.md#backups).
- **No lock-in.** The comic book catalog comes from Metron under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.en), and the code is open source under the [AGPL](LICENSE).
- **Works offline.** Phones keep a cache and an outbox, so you're never stuck waiting on the server.
 
## ✨ What it does
 
Longbox is a **physical comic book** collection management suite. It is designed to manage a physical comic book collection. It is not a comic book reader.
 
| | Feature | |
|---|---|---|
| 📷 | **Scan** | Scan comic barcodes into any box, even offline. They're looked up in the background once your server is in reach. |
| 📚 | **Collect** | Easy to see comic book cover grids grouped by series. Filter, sort, and multi-select to move or remove in bulk. |
| 🔍 | **Search** | Filter your collection in any view. `writer CONTAINS king`, `year >= 2020`, or plain words, with autocomplete. |
| 🆕 | **New Releases** | This week's covers, streamed in publisher by publisher. |
| 📋 | **Pull List** | Follow publishers, series or single issues. Long-press an issue → **Find on eBay**, preferred sellers first. |
| 💲 | **Price Check** | Pick printing, cover, grade, raw or slabbed → live eBay listings, plus a link to what copies sold for on eBay. |
| 📖 | **Comic pages** | Covers, release dates, and folding sections for the summary (from ComicVine, falling back to Metron), story arcs, credits, your copies, and pull list switches. Tap the pencil to give an issue your own title and issue number to sort and search by. |
| 🗂️ | **Dividers** | Stand dividers between the comics in a box, in six colours, with a title handwritten on the tab. Long-press one to move it; each takes a comic's room. |
| 🌈 | **Story arcs** | ComicVine's or Metron's arcs and events, or your own, shown on covers in colour. Your comics' arcs join your list by themselves; give any an alias to sort and search by. |
| 🔌 | **Integrations** | Turn ComicVine and eBay on or off, or swap who does what, in one [`integrations.yml`](docs/INTEGRATIONS.md). |
| ⏳ | **Tasks** | Every scan, sync, lookup and bulk move working in the background, one line each. Pause, resume or stop any of them. |
| 📈 | **API Monitor** | Under Settings → Debug Tools: charts of your server's Metron, ComicVine and eBay usage against each limit, with the warn and block thresholds from `integrations.yml`. Metron and eBay report their own counts; ComicVine's are estimated. |
| 🩺 | **Logs and debug dumps** | Also under Debug Tools: search the app's log, open an entry for its `curl` command and both bodies, or save the last hour of it, the API Monitor and the server's health as one `.zip`, without tokens or email addresses. |
 
## 🗂️ Project layout
 
| Path | What's there |
|---|---|
| `shared/domain` | Entities, use cases, repository interfaces (pure Kotlin) |
| `shared/contract` | HTTP DTOs and mappers |
| `shared/data` | API client, offline cache and outbox |
| `shared/presentation` | ViewModels |
| `shared/ui` | Compose Multiplatform screens |
| `shared/testing` | Fakes and contracts the client modules' tests share |
| `androidApp` · `desktopApp` · `webApp` | App entry points |
| `server` | Ktor server, Postgres, and the Metron, ComicVine and eBay clients |
| `architecture` · `e2e` | Tests only: the Clean Architecture rules, and the apps against the whole server |
| `deploy/local` · `deploy/synology` | Docker Compose files and `integrations.yml` |
| `docs/` | [Architecture](docs/ARCHITECTURE.md) · [Testing](docs/TESTING.md) · [Security](docs/SECURITY.md) · [Signing in](docs/SIGN-IN.md) · [Data sources](docs/DATA-SOURCES.md) · [Integrations](docs/INTEGRATIONS.md) · [Settings](docs/CONFIGURATION.md) · [Marketplace](docs/MARKETPLACE.md) · [Synology](docs/SYNOLOGY.md) · [Signing](docs/SIGNING.md) |
| `scripts/` | Release, deploy and dev helpers (see [Scripts](#scripts)) |
 
## 🧰 Prerequisites
 
1. **Metron account**: free at [metron.cloud](https://metron.cloud). The server signs in with your username and password.
2. **A Google OAuth client**: create one of type *Web application* in [Google Cloud Console](https://console.cloud.google.com). It covers every app. [docs/SIGN-IN.md](docs/SIGN-IN.md) has the steps. Your email goes in `ALLOWED_GOOGLE_EMAILS`.
3. **eBay developer account** (optional, for Price Check and Find on eBay preferred sellers): sign up at [developer.ebay.com](https://developer.ebay.com).
   > ⏳ **Approval takes about 1 business day**, so sign up early. After that, create a production keyset and claim the account-deletion exemption. [docs/MARKETPLACE.md](docs/MARKETPLACE.md#getting-ebay-keys) has the steps.
4. **ComicVine API key** (optional, for issue summaries and story arcs): free at [comicvine.gamespot.com/api](https://comicvine.gamespot.com/api/) for non-commercial use. The key shows as soon as you sign in. [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md#comicvine) explains its limits.
5. **To build it yourself**: JDK 21 (Gradle won't download one for you) and Docker, for the local stack.
6. **Android SDK**, also for building: Android Studio writes `sdk.dir=…` to `local.properties` for you. Command-line builds need it too.
 
## 🚀 Running Longbox
 
### 💻 Local
 
**1. Add secrets.** Use one value per file, with no trailing newline:
```bash
mkdir -p deploy/local/secrets && cd deploy/local/secrets
printf '%s' 'any-db-password'   > db_password
printf '%s' 'your-metron-pass'  > metron_password
printf '%s' 'GOCSPX-…'          > google_client_secret
printf '%s' 'your-ebay-cert-id' > ebay_client_secret   # leave it empty to turn Price Check off
printf '%s' 'your-comicvine-key' > comicvine_api_key   # leave it empty to use Metron only
cd -
```
 
**2. Add settings.** Copy [`deploy/synology/.env.example`](deploy/synology/.env.example) to `deploy/local/.env`, fill it in, and add `BEHIND_PROXY=false`. [`deploy/local/integrations.yml`](deploy/local/integrations.yml) already puts ComicVine first with Metron to fall back on; change it to suit ([docs/INTEGRATIONS.md](docs/INTEGRATIONS.md)).
 
**3. Start it.**
```bash
./scripts/deploy-local.sh      # builds everything, then starts Postgres and the server
```
The server is now at **http://localhost:8080**. If it doesn't load, see `docker compose -f deploy/local/docker-compose.yml logs server`.

> ⚠️ This setup is for your own computer. It opens the server (8080) and Postgres (5432) to your whole network, over plain HTTP.
 
**4. Open an app.**
 
| App | How |
|---|---|
| 🌐 Web | Open http://localhost:8080 |
| 🖥️ Desktop | `./gradlew :desktopApp:run`, then type `localhost:8080` as the server |
| 📱 Android phone or emulator | Run a debug build, then `adb reverse tcp:8080 tcp:8080` and type `localhost:8080` as the server |
 
> 💡 For faster server changes, run `./gradlew :server:run` (or from IntelliJ) against your own Postgres. It reads only environment variables (see [`server/.env.example`](server/.env.example)). To serve the web app from it too, build it with `./gradlew :webApp:wasmJsBrowserDistribution` and set `WEB_DIST_DIR` to the full path of `webApp/build/dist/wasmJs/productionExecutable`. For ComicVine, add `COMICVINE_API_KEY_FILE` and set `INTEGRATIONS_FILE` to the full path of `deploy/local/integrations.yml`. Use full paths for all three: Gradle runs the server from `server/`, not the repo's root.
>
> Stop the stack: `docker compose -f deploy/local/docker-compose.yml down`
 
### 🗄️ Synology NAS
 
**1. Make the folder** `/volume1/docker/longbox/` and put these files in it:
```
docker-compose.yml          ← deploy/synology/docker-compose.yml
.env                        ← deploy/synology/.env.example, filled in
secrets/db_password         ← random, 32+ letters and digits
secrets/metron_password
secrets/google_client_secret
secrets/ebay_client_secret  ← may be empty
secrets/comicvine_api_key   ← may be empty
integrations.yml            ← deploy/synology/integrations.yml
pgdata/                     ← empty, for Postgres
backups/                    ← empty, for the daily backups
```
Then run `chmod 700 secrets && chmod 644 secrets/*`. That keeps other NAS users out, and lets the server, which isn't root, read them.
 
**2. Start it.** In Container Manager, go to **Project → Create**, choose that folder, and use the existing compose file. It pulls the server from GHCR, and Watchtower keeps it up to date. Backups go to `backups/` every 24 hours, starting when the stack does.
 
**3. Add HTTPS.** In **Control Panel → Login Portal → Advanced → Reverse Proxy**, forward `https://longbox.<your-domain>` to `http://localhost:8080`, and add a certificate for that hostname.
 
**4. Get the apps.** Download them from the [latest release](https://github.com/guturner/longbox/releases/latest), and type `longbox.<your-domain>` when they ask for your server. For the web app, just open that address.
 
**5. Reach it from anywhere with [Tailscale](https://tailscale.com)** (optional, free for personal use). Tailscale puts your NAS and phone on a private WireGuard network, so Longbox syncs away from home without opening any router ports.
 
1. On the NAS, open **Package Center**, search for **Tailscale**, and install it.
2. Open the Tailscale package and sign in. This creates your private network (a *tailnet*).
3. Install the Tailscale app on your phone and laptop, and sign in with the same account.
4. In the [admin console](https://login.tailscale.com/admin/dns), turn on **MagicDNS** and **HTTPS Certificates**. Your NAS now has the name `<nas-name>.<tailnet>.ts.net`; the next step puts Longbox on it.
5. Add a second reverse-proxy rule for that `ts.net` hostname to `http://localhost:8080`, using a certificate from `tailscale cert` (see [docs/SYNOLOGY.md](docs/SYNOLOGY.md#4-https-on-your-home-network)).
6. Add the `ts.net` address to your Google client's redirect URIs ([docs/SIGN-IN.md](docs/SIGN-IN.md)), and give it to the apps under ⚙️ → **Server** → **Change server**. Your library stays as it is.
 
> 📘 Tailscale's [Synology guide](https://tailscale.com/kb/1131/synology) has screenshots and manual installs. Longbox only needs inbound connections to the NAS, so you can skip its "outbound connections" step. Away from Tailscale, the apps fall back to their offline cache and outbox.
 
## 🧪 Running tests
 
```bash
# Run all tests, then check each module's coverage
./gradlew :koverXmlReport verifyModuleCoverage :shared:testing:jvmTest :architecture:test
 
# Individual suites
./gradlew :shared:domain:jvmTest            # domain entities, use cases, barcode parsing
./gradlew :shared:contract:jvmTest          # DTO mappers
./gradlew :shared:data:desktopTest          # API client, offline cache and outbox
./gradlew :shared:presentation:desktopTest  # ViewModels
./gradlew :shared:ui:desktopTest            # Compose screens
./gradlew :shared:testing:jvmTest           # the shared fakes, against the real ones' contract
./gradlew :server:test                      # the whole server on a real Postgres, its services, and the Metron, ComicVine and eBay clients
./gradlew :androidApp:testDebugUnitTest :desktopApp:desktopTest   # the app shells
./gradlew :e2e:test                         # the apps against the server, and UI journeys
./gradlew :architecture:test                # ArchUnit: Clean Architecture and testing rules
```
 
> 🏛️ **ArchUnit tests** in `architecture/` enforce the layering: dependencies point inward only, domain repositories are interfaces, server routes go through services, and API clients are reached only through domain interfaces. CI fails on any violation, so run them before you push.
 
> 🐳 **Docker** needs to be running for the server's and `e2e` tests: they start a Postgres container, and are skipped, not failed, without one. To use a Postgres you already have, see [CONTRIBUTING.md](CONTRIBUTING.md#how-longbox-is-tested).
>
> 🖥️ On Linux without a display, put `xvfb-run --auto-servernum` in front of the UI and `e2e` tests.
>
> 📖 [docs/TESTING.md](docs/TESTING.md) explains the strategy.
 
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
| `scripts/deploy-local.sh` | Bash | Builds the server fat jar and web Wasm distribution, builds a `longbox-server:local` Docker image, and starts the full local stack (`db`, `server` and `backup`) via `deploy/local/docker-compose.yml`. Checks for `.env` and the three required secrets before building; the eBay and ComicVine ones must exist too, even empty, or Compose won't start. |
| `scripts/synology-package.sh [version]` | Bash | Builds the server fat jar and web distribution, builds a versioned Docker image, and saves it as `longbox-server-<version>.tar.gz` for import into Synology Container Manager. If no version argument is given, the latest git tag is used (falling back to `dev`). |
| `scripts/release.sh <version>` | Bash | Creates an annotated git tag (`v<version>`) and pushes it to origin, triggering the GitHub Actions release workflow. [Record the release's requests](CONTRIBUTING.md#when-you-release) first. Example: `./scripts/release.sh 0.3.0` |
| `scripts/release.ps1 -Version <version>` | PowerShell | Same as `release.sh` but for Windows. Example: `.\scripts\release.ps1 -Version 0.3.0` |
| `scripts/adb-debug.sh` | Bash | Interactive wireless ADB setup. Two modes: (1) USB-connected — switches the device to TCP mode so you can unplug the cable; (2) already-paired — connects by IP/port. Optionally tails logcat filtered to the Longbox process. Requires `adb` in `$PATH`. |
| `scripts/db-console.sh` | Bash | Opens a `psql` shell inside the running local Docker stack (`deploy/local/docker-compose.yml`). Requires the stack to be up. |
| `scripts/metron-publishers.py [name …]` | Python | Lists Metron's publishers with their ids, as entries for `ComicBookPublishers`. Needs `requests`, and your Metron account in `METRON_USERNAME` and `METRON_PASSWORD`. |
| `scripts/metron-drift.py [--issue <id>]` | Python | Checks that Metron still answers the way Longbox and its tests expect ([docs](docs/DATA-SOURCES.md#checking-for-drift)). Needs your Metron account, as above. |
| `scripts/ebay-drift.py [--search <words>] [--sandbox]` | Python | The same for eBay ([docs](docs/MARKETPLACE.md#checking-for-drift)). Needs your eBay keys in `EBAY_CLIENT_ID` and `EBAY_CLIENT_SECRET`. |
| `scripts/lock-all-dependencies.init.gradle.kts` | Gradle init script | Writes the lockfiles the vulnerability scan reads (see [CONTRIBUTING.md](CONTRIBUTING.md#%EF%B8%8F-vulnerable-dependencies)). |
| `scripts/gen-icons.ps1 [-Source <path>]` | PowerShell | Generates Android launcher icons from a 512×512 source PNG, resizing to mdpi (48px), hdpi (72px), xhdpi (96px), xxhdpi (144px) and xxxhdpi (192px) using bicubic interpolation. Writes directly to `androidApp/src/main/res/mipmap-*/ic_launcher.png`. |
| `scripts/gen-installer-art.sh` | Bash | Redraws the Windows installer's two bitmaps (`desktopApp/installer/*.bmp`) from the logo. Needs ImageMagick. |
 
## 🤝 Contributing
 
See [CONTRIBUTING.md](CONTRIBUTING.md). In short:
 
- 🏛️ **Clean Architecture.** Keep dependencies pointing inward (`ui → presentation → domain ← data`). The ArchUnit tests check this on every build.
- ✅ **Test coverage.** Every module keeps at least **95%** line coverage, and CI fails under it. Codecov's stricter overall number should stay at **93%** or more.
- 🧹 **Formatting.** Run `./gradlew ktlintFormat` before you push.

## 📄 Licence

Copyright © 2026 Guy Turner. Longbox's code is free software under the [GNU Affero General Public License](LICENSE), version 3 or later. You can run it, change it and share it. If you share it, or let others use a changed version over a network, offer them the source under the same licence.

The licence doesn't cover what isn't Longbox's to give: the publishers' and characters' names and logos on container labels, the comic covers and data the apps show, and the *Scribble marker* font by Bearytypestudio.
