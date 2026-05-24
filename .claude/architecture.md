# Architecture

This file is the single source of truth for locked technical decisions on GPX Route Studio. Each entry records what was chosen, what else was considered, and what trade-offs we accepted.

## How to read this

Each decision is one section. The header gives a number and short title; the body gives status, the decision itself, the alternatives we weighed, and the consequences.

When we change our mind about something, do not delete the old entry — change its **Status** to `Superseded by Decision N` and add a new section below. The history is the point.

## When to add a decision

Add an entry when you:
- Pick a library or framework.
- Choose between architectural patterns.
- Set a project-wide convention (file storage, error handling, threading model).
- Deliberately rule something out (e.g., "we will not use Hilt").

Routine code choices (variable names, small refactors) do not need an entry.

## Decision 1: OSM library — osmdroid

**Status:** Accepted 2026-05-24

**Decision.** Use `org.osmdroid:osmdroid-android` (MIT). Wrap its `MapView` in a Compose `AndroidView { }` adapter so the rest of the UI stays Compose-native.

**Why.** It is the path of least resistance for "load GPX, draw a polyline, follow GPS, cache tiles offline". Trivial to integrate, small dep, first-class offline support via SQLite/MBTiles archives. Well-trodden ground.

**Alternatives.**
- *MapLibre Native Android.* GPU vector tiles, prettier, smoother. Rejected: vector-tile offline requires sourcing/serving our own tiles (PMTiles/MBTiles pipeline); larger native binary (~10MB); much more setup for what is effectively "draw a line on a map".
- *Mapsforge / VTM.* Best pure-offline story (renders from country-sized `.map` files). Rejected: no live online story without extra work; less common; overkill for our opportunistic-cache offline model.

**Consequences.**
- Raster tiles look dated compared to a styled vector map; pinch-zoom is less smooth. Acceptable for this app.
- Not Compose-native — one `AndroidView` bridge required.
- osmdroid requires a unique User-Agent string per OSM tile policy. We will set one at app startup.
- Default tile cache path lives on shared external storage and is NOT wiped by Android's "Clear app data". We must override it. See Decision 7.
- We will respect the OSM tile usage policy (reasonable User-Agent, no bulk downloading, graceful error handling).

## Decision 2: GPX parser — jpx

**Status:** Accepted 2026-05-24

**Decision.** Use `io.jenetics:jpx` (Apache 2.0). Read and write GPX 1.1 with its immutable model.

**Why.** Proven, well-maintained, full GPX 1.1 support including waypoints, routes, tracks, metadata, and extensions. Pure JVM, ~200KB, no Android-specific transitive deps. Matches the "use proven libraries, don't reinvent" half of our minimal-deps rule.

**Alternatives.**
- *Hand-rolled `XmlPullParser` parser (~150 LOC).* Rejected: GPX has enough optional fields, namespacing quirks, and extension blocks that "150 lines" understates the maintenance burden. No reason to own that code.
- *`io.ticofab:android-gpx-parser`.* Rejected: older, less actively maintained, read-only.

**Consequences.**
- One JVM jar dep. No Android-specific surface.
- We get write support for free, which we will need for the post-beta editing feature.

## Decision 3: Offline strategy — opportunistic per-route cache

**Status:** Accepted 2026-05-24

**Decision.** The app does not require an "offline mode" toggle. It uses online tiles when available and works from cache when not. Two mechanisms:
1. **On GPX load**, compute the route bounding box, expand by `max(2 km, 20% of bbox dimension)` per side, and prefetch tiles at zooms 12–16 into `context.cacheDir`.
2. **On app launch**, synchronously check cached-region timestamps and delete any region older than the stale threshold (default 7 days, stored in DataStore for later tunability).

A manual "Clear cached tiles" action wipes everything immediately.

No background services, no `WorkManager`, no `AlarmManager`, no foreground notifications.

**Why.** The user typically has connectivity (5G) in their usage areas. Full pre-downloaded regional maps would be overkill. Opportunistic prefetch on load gives a useful offline safety net for the exact area the user just loaded, at minimal cost. The user does not want background work.

**Alternatives.**
- *Pure opportunistic cache (only what you've actually rendered).* Rejected: insufficient if the user scrolls/zooms without seeing all tiles before going offline.
- *Pre-downloaded full regions, on-demand by user.* Deferred: more UI, more storage, not needed for the primary use case. Could be added later if needed.
- *Background scheduled purge via WorkManager.* Rejected: user does not want background tasks.

**Consequences.**
- A first-time load of a new GPX requires connectivity to prefetch. If offline at that moment, the app still works but the safety net is empty.
- The on-open purge runs in the foreground on launch. Must be fast (timestamp compare, not file scan). Acceptable up to a few seconds of latency.
- Tunable knobs (zoom range, buffer size, stale threshold) start as hardcoded constants and move to DataStore when we add a settings screen.

## Decision 4: Snap-to-roads — OpenRouteService, post-beta

**Status:** Accepted 2026-05-24 (deferred to post-beta)

**Decision.** When the editing feature ships (post-beta), use **OpenRouteService** for snap-to-roads. API key stored in `local.properties` and read via Gradle into `BuildConfig`. If the snap call fails (no network, quota exceeded, error response), the editor falls back to a straight-line segment between the user-placed points and surfaces a non-blocking warning.

Snap is not in the beta v1 release.

**Why.** OpenRouteService offers a free tier (~2,000 requests/day), no credit card, OSM-aligned routing, hosted by a stable non-profit (Heidelberg Institute). The user will mostly edit routes at home with internet; snap during on-the-road editing is best-effort.

**Alternatives.**
- *OSRM public demo server.* Rejected as primary: explicitly "not for production use", may be rate-limited or blocked. Acceptable as a no-key starting point during dev if we choose, but not the production target.
- *Mapbox Map Matching.* Rejected: requires a Mapbox account and is overbuilt for our needs.
- *Embedded offline GraphHopper.* Rejected for now: ~50MB lib plus per-region routing graphs of hundreds of MB. Massive disproportion to value gained.

**Consequences.**
- Requires the user to create an OpenRouteService account when this feature is implemented.
- The snap interface in our code will be abstracted (interface + single impl) so swapping providers later is one-file work.
- Editing without snap is still useful and is what the first edit increment will ship.

## Decision 5: File access — Storage Access Framework

**Status:** Accepted 2026-05-24

**Decision.** All GPX read/write goes through the **Storage Access Framework** (`ACTION_OPEN_DOCUMENT`, `ACTION_CREATE_DOCUMENT`). No `READ_EXTERNAL_STORAGE`, no `MANAGE_EXTERNAL_STORAGE`. Per-file URIs returned by SAF are persisted via `ContentResolver.takePersistableUriPermission` when we need stable handles (e.g., "recent files").

**Why.** SAF is the Android-blessed modern approach. No broad storage permissions to request. Works cleanly on Android 11+ scoped storage. Aligns with single-device personal use.

**Alternatives.**
- *App-specific external dir (`getExternalFilesDir`).* Rejected as primary: files invisible to user, lost on uninstall, awkward for "open this GPX I just downloaded from Chrome".
- *`MANAGE_EXTERNAL_STORAGE`.* Rejected: intrusive, requires Play Store justification (not an issue here but still overkill), wrong tool.

**Consequences.**
- We work with `Uri` and `ContentResolver`, not `File`, for user-chosen files. Slightly more verbose than `File` APIs.
- "Recent files" list requires persisting per-URI permission grants and handling the case where the user has since revoked access.

## Decision 6: GPS source — system LocationManager

**Status:** Accepted 2026-05-24

**Decision.** Use Android's built-in `LocationManager` with `GPS_PROVIDER`. Subscribe via `LocationListener` (wrapped in a `callbackFlow` for use with Compose/coroutines).

**Why.** For an outdoor route-following app, raw GPS is the ground truth — exactly what we want when walking a hiking route. No Google Play Services dependency required.

**Alternatives.**
- *`FusedLocationProviderClient` (Google Play Services).* Sensor-fused, smoother indoors/urban, marginal battery edge. Rejected: adds Google Play Services dep, and the smoothing/lag can be a *negative* when actively following a route outdoors.

**Consequences.**
- One runtime permission: `ACCESS_FINE_LOCATION`. Requested at first use of GPS-dependent features.
- Indoor accuracy is poor (as expected). For this app, indoor is not a real use case.
- If we ever need WiFi/cell fallback (e.g., a "where am I" feature in a city), we can add the Fused provider then — same `callbackFlow` interface from upstream callers.

## Decision 7: Tile cache location — context.cacheDir

**Status:** Accepted 2026-05-24

**Decision.** Override osmdroid's default tile cache path to `context.cacheDir/osmdroid/`. Set this at app startup via `Configuration.getInstance().osmdroidTileCache = ...` before any `MapView` is created.

**Why.** Two requirements drive this:
1. Cache must be wiped by Android's "Clear app data" — only paths under the app's own data scope qualify.
2. The user wants the OS to be free to reclaim space if needed — `cacheDir` is exactly the directory Android may evict under storage pressure, which is the correct semantics for refetchable tiles.

osmdroid's default lives on shared external storage and meets neither requirement.

**Alternatives.**
- *`context.filesDir`.* Same wiping behaviour but never auto-evicted by the OS. Rejected: tiles are explicitly disposable; we want them to be evictable.
- *`context.getExternalFilesDir("tiles")`.* Slightly more storage budget but also not auto-evicted. Rejected for the same reason.

**Consequences.**
- Cached tiles may disappear if the device gets very low on storage. Acceptable — they re-download next time the user is online.
- Manual "Clear cached tiles" is a recursive delete of `context.cacheDir/osmdroid/`.

## Decision 8: Architecture — single Activity, Compose + ViewModel, no DI library

**Status:** Accepted 2026-05-24

**Decision.** App structure:
- One `MainActivity` hosting the Compose UI.
- Screen state lives in `ViewModel`s, exposed as `StateFlow`. UI is unidirectional: state flows down, events flow up.
- Coroutines (`viewModelScope`) for all async work: GPX parsing, tile prefetch, GPS subscription.
- No DI library (Hilt, Koin, Dagger). Dependencies are constructed manually — typically in an `Application` subclass that exposes singletons, with `ViewModel`s receiving them via a custom `ViewModelProvider.Factory` or `viewModel(factory = ...)`.
- No Room. Files on disk and SAF URIs are the source of truth for GPX data. Settings/preferences go in DataStore if and when we need them.

**Why.** Personal-use app, single developer, minimal-deps rule. The standard Android/Compose toolkit handles everything we need without third-party frameworks. A DI library would not pay for itself at this scale.

**Alternatives.**
- *Add Hilt.* Rejected: more code, more compile time, more concepts for a hobby project. Manual wiring is fine at this size.
- *Multi-module Gradle layout.* Rejected: premature for a single-author MVP. Revisit only if build times become a problem.
- *MVI / Redux-style state container.* Rejected: ViewModel + StateFlow + sealed events is already a unidirectional pattern and is the Compose-native idiom.

**Consequences.**
- App will have an `Application` subclass for app-scoped objects (osmdroid `Configuration`, location source, tile cache manager). Registered in `AndroidManifest.xml`.
- Manual wiring scales until it doesn't. If the app grows past ~10 screens or starts needing test fakes everywhere, we revisit and add DI then.
- No `@Inject`. No annotation processors needed beyond what Compose already requires.

## Decision 9: GPX semantics — symmetric handling of routes and tracks

**Status:** Accepted 2026-05-24

**Decision.** Treat `<rte>` (planned route) and `<trk>` (recorded track) symmetrically. The internal model has a single `Line` concept (an ordered list of points). On load, we extract all routes and all track segments and render them all. If a file has multiple lines, the first non-empty one is the **active line** (the one used for "follow", and later for "edit"). The user can change the active selection if a file has more than one.

Waypoints (`<wpt>`) are always rendered as map markers, separate from lines.

**Why.** GPX files in the wild come from many sources; the user does not want to know or care whether a file is route-flavored or track-flavored. Symmetric handling is the only model that just works for arbitrary input.

**Alternatives.**
- *Treat only routes as first-class, ignore tracks.* Rejected: many hiking sites export tracks.
- *Treat only tracks as first-class, ignore routes.* Rejected: many planning sites export routes.
- *Keep them as separate model types with separate UI.* Rejected: doubles code for no user benefit.

**Consequences.**
- Internal model is simpler — one `Line` type — at the cost of losing the route-vs-track distinction in our domain. We preserve the original flavor on the parsed `Gpx` so save can round-trip correctly (write back as the same flavor it was read as).
- "Active line" selection UI is needed even in beta if a file has multiple lines.
