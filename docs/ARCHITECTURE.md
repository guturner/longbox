# Architecture

## Rings (Clean Architecture)

Source-code dependencies point inward only: the Dependency Rule ([UWaterloo CS 346, *Clean Architecture*](https://student.cs.uwaterloo.ca/~cs346/site/slides/clean-architecture.pdf), after R. C. Martin). Inner rings declare interfaces ("ports"), and outer rings implement them (dependency inversion). Wiring happens in one composition root per process.

How the tests sit on these rings is in [TESTING.md](TESTING.md).

```
                 ┌─────────────────────────── frameworks & drivers ───────────────────────────┐
                 │ androidApp   desktopApp   webApp           server (Ktor, Postgres, Metron)   │
                 │   │ CameraX+ZXing │ browser sign-in│ cookies │ routes, JDBC, MetronClient   │
                 │   └──────┬────────┴──────┬─────────┘         │                               │
                 │      :shared:ui (Compose MP screens, AppGraph = client composition root)    │
                 │          │                                    │                               │
                 │  :shared:presentation (ViewModels)   :shared:data (Ktor client, outbox,     │
                 │          │                             cache, token ports, pull list)        │
                 │          │            :shared:contract (HTTP DTOs + mappers)                 │
                 │          └─────────────► :shared:domain ◄──────────────────────┘              │
                 │      entities · use cases · ports (ComicBookCollectionRepository,            │
                 │      ComicBookCatalogRepository, ComicBookBarcodeRepository,                 │
                 │      ContainerRepository, SyncRepository, SessionRepository, …)              │
                 └──────────────────────────────────────────────────────────────────────────────┘
```

| Module | Ring | Depends on | Notes |
|---|---|---|---|
| `:shared:domain` | Entities + use cases | coroutines only | Barcode parsing, issue-number ordering, filters/facets and the collection search language, the rules a box, a pull list and an arc must meet (checked on the device and on the server), and the use cases: `ResolveBarcodeUseCase`, `CheckComicBookOwnershipUseCase`, `StreamWeeklyReleasesUseCase` and one per change the apps make. No framework imports. |
| `:shared:contract` | Interface adapters | domain | One HTTP DTO definition shared by the server and the clients, so the wire format can't drift. |
| `:shared:data` | Interface adapters | contract | `OfflineFirstComicBookCollectionRepository` (outbox + cache), `LongboxApiComicBookCatalogRepository`, `LongboxApiSessionRepository`, `OfflineFirstPullListRepository`, `KeyValueStoreDisplaySettingsRepository`, `LongboxApiClient`. |
| `:shared:presentation` | Interface adapters | domain | ViewModels expose `StateFlow` UI state. They read repositories, and make every change through a use case. Never imports `:shared:data`. |
| `:shared:ui` | Frameworks | presentation, data | Compose Multiplatform screens; `AppGraph` is the only client code that touches `:shared:data`, and it builds every ViewModel, so screens never see a repository or a use case. |
| `:server` | Frameworks | contract | Ktor; `Application.module` is the server's composition root. Routes map the contract's DTOs to domain types and parse ids; services take domain types and declare the stores they need in `ports`, which `persistence` implements. The database keeps its own JSON formats (`CatalogRecords`, `PullListEntryRecord`), never the API's. |
| `:shared:testing` | none (test code) | domain | The fakes and contracts the client modules' tests share. Nothing shipped depends on it. |

### Enforced by tests

The `:architecture` module runs [ArchUnit](https://www.archunit.org/) over the compiled classes of every JVM-built module, so `./gradlew build` fails when a rule is broken:

- **Dependency Rule:** each layer may only use the layers listed in the table above. The Android app is imported from its build directory, since it isn't on a JVM classpath; the web app compiles to Wasm, so its imports are checked in the source. The app shells only hand `AppGraph` their platform (HTTP engine, storage, sign-in), never reaching the repositories, the contract or the server.
- **Package-by-feature:** packages are `com.guturner.longbox.<layer>.<feature>.<role>` with a role the layer allows (for example `entities`, `repositories`, `usecases` in the domain), all lowercase, and **features don't depend on each other in cycles**. Shared code goes in `<layer>.common`; `:shared:ui` is grouped by feature only. In the domain the order is `common` ← `crediting` ← `collecting` ← `scanning`, `sorting`, `pulling` and the rest. For example, story arcs and issue numbers live in `collecting` because `ComicBook` uses them, and sorting builds on the collection rather than the other way round.
- **Domain:** plain Kotlin (coroutines and the standard library only), with no mutable globals or dispatchers; `repositories` hold interfaces named `*Repository`; `usecases` hold `*UseCase` classes, and only use cases depend on other use cases. `AppLogger` is the one known exception to the mutable-globals rule, due to move out of the domain.
- **Contract:** only kotlinx.serialization; every DTO is `@Serializable` and knows nothing of the domain; mappers are named `*Mapper`.
- **Presentation:** no Compose or networking; ViewModels are named `*ViewModel` and live in `views` packages; they change data only through use cases.
- **Data / UI:** data repositories implement the domain's interfaces, in `repositories` packages; `AppGraph` is the only UI code that touches `:shared:data`, Ktor, or the domain's repositories and use cases.
- **Server:** `rest` goes through `services`, never `ports`, `persistence` or `clients`; services know nothing of the contract or of `persistence`; `ports` know nothing of their implementations; `persistence` and `clients` keep their own formats, never the contract's; the Metron, ComicVine and eBay clients are only reached through the domain's interfaces, wired in `Application.module`.
- **Tests:** no mocking libraries or `Mock*` classes; every `Fake*Store` runs the same `*StoreContract` as its `Jdbc*Store`, and every fake `ContainerRepository` the same contract as the real one; route tests run the whole server. See [How Longbox is tested](../CONTRIBUTING.md#how-longbox-is-tested).

**Why Kotlin Multiplatform plus Compose Multiplatform for all three clients:** Android, desktop (JVM) and server-side JVM are *Stable* targets, and Compose UI is Stable on Android and desktop. Web on Kotlin/Wasm is *Beta* ([kotlinlang.org, stability of supported platforms](https://kotlinlang.org/docs/multiplatform/supported-platforms.html)). Beta is acceptable for a personal web client. If it bites, Kotlin/JS (Stable) is the fallback.

**Windows packaging:** `./gradlew :desktopApp:packageInstaller` (on Windows) builds an MSI through `jpackage`, with a private JRE and a per-user install. Its pages, wording and art are in `desktopApp/installer/`; `scripts/gen-installer-art.sh` redraws the art from the logo. An upgrade keeps the folder and shortcuts picked the first time. [SIGNING.md](SIGNING.md) covers signing.

**DI:** explicit constructor injection, as in `codex`. `AppGraph` (clients) and `Application.module` (server) are readable, single-file object graphs, and no DI framework leaks into the inner rings.

## Data source

**Metron** (metron.cloud) is a free community API with a `upc` filter that matches the main *or variant* cover. It has store (release) dates, story arcs, credits, variants and creator bios. See [DATA-SOURCES.md](DATA-SOURCES.md).

## The scan pipeline

```
camera ─► ZXing (UPC-A + EAN-5) ─► QueueComicBookScanUseCase (validates check digit, offline)
      ─► OfflineFirstComicBookCollectionRepository.queueComicBookScan
            └─ append to on-device OUTBOX (persisted first) ─► library shows "Saved offline"
      ─► syncNow(): probe /healthz (server + DB) ─► replay outbox in order, idempotently
      ─► server: insert PENDING entry ─► ScanWorker drains at Metron's pace (≤18 req/min)
            └─ ResolveBarcodeUseCase: exact UPC+supplement, else retry as Cover A
            └─ skips lookups paused or stopped from the Tasks screen
      ─► client refreshes ─► cache replaced with the server's copy
```

Metron allows 20 requests/minute (burst) and 5,000/day (sustained). These are the `DEFAULT_THROTTLE_RATES` in Metron's `settings.py`. A new comic costs about two requests (UPC search plus issue detail), so the server accepts scans instantly and resolves them in the background. Books not in Metron yet (common in release week) are rechecked daily for 14 days.

## Offline-first (roaming)

The NAS is only reachable at home (or over a VPN). Each client follows Android's **lazy writes** strategy: write to local storage first, then notify the network at the earliest opportunity. The guide calls this *the correct choice when the data is critical to the app*, and treats the local data source as the canonical source of truth for reads ([developer.android.com, offline-first](https://developer.android.com/topic/architecture/data-layer/offline-first); a vendor source, there's no .org equivalent).

- **Read path:** `observeComicBookCollectionEntries()` = cached server library ⊕ queued local adds ⊖ queued removals.
- **Write path:** the outbox is persisted *before* the UI is updated, using atomic file replace (`AtomicFile` on Android, `ATOMIC_MOVE` on Windows), so a crash never loses a scan.
- **Reconnect:** probe every 30 s while away and on every `onResume`. When `/healthz` (which also pings Postgres) returns 200, replay in order, then fetch the library and replace the cache.
- **Idempotency:** each queued scan has a device-generated UUID (`clientMutationId`). The server keeps it, on the entry the scan created or in `collection_rescan` if it added a copy or retried a lookup, so a replay after a dropped connection can never add a duplicate or count a copy twice. Deletes are idempotent (404 on replay counts as done).
- **Conflicts:** none in practice. Adds are append-only and deletes target server ids, and the server stays the source of truth.
- **Why no Kafka or SQS:** the queue has to be reachable when *nothing else is*. A broker on the NAS is offline when you are, and SQS needs an internet connection the shop basement may not have. The server-side lookup queue lives in Postgres (`FOR UPDATE SKIP LOCKED`), so the stack stays two containers.

### "Already In Collection?" in a shop

`CheckComicBookOwnershipUseCase` runs only against the cached library plus the outbox. Because the barcode encodes series (UPC) and issue/cover/printing (supplement), it can tell three cases apart: *you own this exact copy*, *you own this issue but a different cover/printing*, and *not owned*. Tapping **I bought it** queues an add that syncs when you get home.

## Background tasks

Anything the apps do asynchronously that changes the account's data, or keeps the device in step with it, is an `AsyncTask` (`domain/tasking`, FEAT-52): it has a `summary`, and can `pause`, `resume` and `stop`. The Tasks screen (Menu → Tasks, or any "Syncing…" message) lists them all, and the ones that finished since the app opened.

A repository that works in the background implements `AsyncTaskRepository.observeTasks()` for its own work, and `AppGraph` lists it in `CombinedAsyncTaskRepository`. Do both for anything new, and it's on the screen.

| Task | Run by | Paused | Stopped |
|---|---|---|---|
| Add scan, remove comic | `OfflineFirstComicBookCollectionRepository`, one per outbox change | skipped, while the rest of the outbox goes on | dropped from the outbox: the scan isn't added, the comic comes back. Too late once it's sent |
| Sync library | the same, one for the whole sync | nothing is sent or fetched | this sync ends; the next starts when something asks for one |
| Look up comic | the server's `ScanComicBookConsumer` | `collection_entry.lookup_state`, so for every device | the scan stays, as not in the catalog, and isn't rechecked until it's scanned again |
| Sync pull list | `OfflineFirstPullListRepository`, all changes together since their order matters | changes wait, new ones too | unsent changes are lost |
| Save shelf layout | `OfflineFirstContainerRepository` | shown here, not saved | the shelves go back to the server's |
| Move comics | `InMemoryAsyncTaskRunnerRepository`, for work made of steps | after the steps under way | comics not moved yet stay put |

- Pausing never interrupts a request already sent; it takes effect before the next one.
- What waits on the device keeps its pause there, next to it, so it's still paused after a restart. A lookup's pause is the server's: `PUT /api/v1/collection/{entryId}/lookup`.
- Not tasks: a screen fetching what it shows, a change saved in one request while you wait, and the server's own upkeep (refreshing details, clearing old usage), which belongs to no account.

## Container grid layout

Containers are arranged in a sparse 3-column grid, shared by every device on the account. The layout is a `List<String?>` (slot map) where each index is one slot and `null` means empty. This lets the user leave gaps anywhere, unlike the previous shelf-break model which could only mark row starts.

```
ContainerRepository.observeContainerSlotMap(): Flow<List<String?>>   ← derived from the cached containers
ContainerRepository.updateContainerSlotMap(map: List<String?>)       ← shown at once, then PUT /containers/layout
```

The server stores each container's slot as its 1-based `sort_order` (slot index + 1); a gap between sort orders is an empty slot, and `(user_id, sort_order)` stays unique. `ShelfLayout` (domain) holds the rules both sides share: `assign` works out the slots when a layout is saved — ids that no longer exist count as empty, and containers the layout leaves out (created on another device since it was read) keep their slot if free, otherwise take the first free one — and `grid` expands sort orders back into a slot map. A new container takes the first empty slot.

`ContainerViewModel` joins the slot map against the live container list: unknown ids are filtered out, and containers not yet in the map are appended. `moveContainerToSlot` swaps source and target slots. Dropping below all rows appends a new slot at `slotMap.size`.

A move made while the server is unreachable is kept on the device (key `shelf-layout-pending-v1`), stays on screen, and is saved on the next refresh; saves go out one at a time so an older layout never lands after a newer one. Other devices pick up a move when they next refresh their containers.

Before layouts synced, each device kept its own under `slot-map-v1`. On first launch after updating, that layout is sent once with `onlyIfUnarranged`: the server saves it only if the account's shelves are still in creation order, so the first device to update keeps its arrangement and the rest adopt it. The old key is then deleted.

### Counts while the library syncs

A container's count comes from the comics on the device, not from the server. The containers arrive in one quick
request, though, while the library is only fetched once the whole outbox has been replayed, so after a lot of changes
they can be well ahead of it. `Container.countedAtEpochMillis` says when the server counted, and
`Container.isAheadOfLibrary` compares that with the library's last sync: until the library catches up, the shelves show
the server's count when it's higher, with an hourglass on the container, and opening it says its comics are syncing
rather than that it's empty (FIX-102). Scans queued on the device show the hourglass too while the server is reachable.
`ContainerViewModel` fetches the library once whenever newer containers turn out to be ahead of it.

## Comic book dividers

A box (never a stack) can hold dividers between its comics (FEAT-47), saved with the container so every device shows
them: `Container.dividers`, each a `ComicBookDivider` with an optional title of up to 12 characters, a colour, and a
`position`. The position is the divider's place among *everything* in the box, dividers included, counting from 0, and
it stays put whatever the box's sort: re-sorting, or filing a comic in the middle, moves comics past a divider rather
than the divider with them.

- **Room:** each divider takes the room of one comic, so `Container.capacity` is the kind's capacity minus the dividers.
  Every check (`CheckContainerRoomUseCase`, `moveEntry`, the Overflow box) and every "108/148" label uses it.
- **Fitting:** `BoxContents.fit` keeps positions distinct and inside the box. A divider dropped where another stands
  takes the place, and the other moves back one. When comics leave (`ContainerService` moves, `DividerFitter` as a
  `ContainerContentsListener` for removals), a divider left past the end moves to the end and is saved there.
- **Showing:** `BoxContents.of` slots the dividers in among the comics in the order shown. The view model only does
  this for one whole box: while a search or another filter narrows it, positions wouldn't line up, so dividers hide.
- **Changes need the server**, like moving comics: `POST/PUT/DELETE /api/v1/containers/{id}/dividers[/{dividerId}]`
  and `PUT …/{dividerId}/position`, each answering the box as it now stands.

## Pull list

`PullListRepository` stores a list of `PullListEntry` values — either `ByPublisher(publisherName)` or `BySeries(seriesId, seriesName, publisherName)` — plus picked-up and skipped marks by release week. `OfflineFirstPullListRepository` keeps the account's list on the device and queues each change (`PullListChange`) for the server, which keeps the list for every device (`POST /api/v1/pull-list/changes`). The rules an entry must meet (`PullListEntry.problem`) are the domain's, so the server checks the same ones the apps would.

The pull list is intended as a weekly shopping helper: compare it against the New Releases screen to see what you're missing.

## Display settings

Everything the user chooses syncs to the account, except how this device shows the app: cover size, light or dark, and shelf zoom (`DisplaySettings`). A phone and a wide monitor want different sizes and zooms, and a phone may be dark at night while the desktop isn't, so these stay on the device by design (`KeyValueStoreDisplaySettingsRepository`), read and changed through `DisplaySettingsViewModel` rather than held by `AppGraph`.

## Logs and debug dumps

`AppLogger` keeps the last 1,000 entries in memory, so they go when the app closes. An entry has a message for people, `fields` with the same facts under fixed names (OpenTelemetry's body and attributes), and, when it's about a request, the `LoggedApiCall` itself (#155).

- **Requests:** `ApiCallLog` wraps every request `LongboxApiClient` sends: debug when it worked, a warning when the server refused it, an error when it failed or got no answer. Failures carry a `hint` at the usual cause. The reachability probe is logged only when it fails.
- **Request ids:** each request carries an `X-Request-Id`, which the server's `CallId` plugin takes up, so the same id is in the app's log and in square brackets in the server's.
- **Logging something new:** pass facts as `fields`, not only in the message, and never a token, password or email (see [SECURITY.md](SECURITY.md)).
- **Debug dump:** `CreateDebugDumpUseCase` takes the last hour of the log, the API Monitor's hour and `GET /api/v1/diagnostics`; `DebugFindings` works out what looks wrong for the top of `summary.md`; `ZipDebugDumpRepository` packs it, and the shell's `FileSaver` saves it. A server that can't be asked is noted in the dump, not an error.

## Navigation

Every page has the same bar, `LongboxNavigationBar` (`ui/navigation`, FEAT-53): the logo, the back button, the title, the page's own icons, the settings cog and the menu. A page passes only its title and its own parts (`actions`, `center`, `pageMenuItems`); where the shared parts lead is one `NavigationActions`, made in `SignedInApp`, which also shows Settings, so it opens over any page. The menu is `NavigationMenuItem`: add an item there and every page has it. Tools for troubleshooting go in Settings → Debug Tools instead (#155).

- **Narrow windows:** under 700dp wide (`SingleRowMinWidth`), the icons stay in the one row, closer together, and the title is cut short to fit; only `center` (Prev and Next) moves to a second row. `actions` and `center` are told when the bar is narrow: the library stacks Sort and Filter into one button (`SortAndFilterButtons`).
- **Height:** 80dp on desktop and web; 64dp on Android and in a narrow window.
- **Back stack:** a page opened from the menu goes on top of the one showing (`LongboxNavigator.open`), so back returns to it. Picking the page already showing does nothing.

The logo goes home through `LongboxNavigator.goHome`, `nav.popBackStack(ContainersRoute, inclusive = false)`: it pops everything above the shelves without re-creating them.

**Type annotation required:** `nav.popBackStack()` returns `Boolean`. Without an explicit type annotation, Kotlin infers the lambda as `() -> Boolean`, which does not satisfy `() -> Unit` and cascades into a wall of unrelated type errors at every call site. Always declare it as:

```kotlin
val goHome: () -> Unit = { nav.popBackStack(ContainersRoute, inclusive = false) }
```

## Build notes

### Ktor 3.x breaking change

`HttpRequestBuilder.url(urlString: String)` was removed in Ktor 3.x. Inside a request builder block, replace it with `url.takeFrom(urlString)`. The extension is in `io.ktor.http` and needs an explicit import — the compiler's "unresolved reference" message will not suggest it:

```kotlin
import io.ktor.http.takeFrom

// inside get(...) { ... }
url.takeFrom("https://example.com/api/...")
```

### `compileCommonMainKotlinMetadata` failure

The metadata compiler reports an unresolved reference on `androidx.lifecycle.viewmodel.compose`. This is a pre-existing KMP toolchain issue — the per-target compilations (`compileAndroidMain`, `compileKotlinDesktop`, `compileKotlinWasmJs`) all succeed. Don't route around it by moving that import; it will resolve itself as the KMP toolchain matures.

### Multiplatform tests

Use `kotlinx.coroutines.test.runTest` for all tests in `commonTest`. `runBlocking` compiles on JVM but fails to compile for `wasmJs` and native targets.

### KMP Comparator pitfall

`Comparator.thenComparing()` is a Java method not available on all KMP targets. Use Kotlin's `comp.then(otherComp)` extension instead. `Comparator.reversed()` is fine — the Kotlin stdlib provides it cross-platform.

## Pending

- WorkManager job so Android drains the outbox when the app isn't in the foreground.
- ProGuard rules for `kotlinx.serialization` in the release APK — see [SECURITY.md](SECURITY.md#known-gaps).
- Optional Tailscale on the NAS for immediate sync while roaming (see [SYNOLOGY.md](SYNOLOGY.md)).
