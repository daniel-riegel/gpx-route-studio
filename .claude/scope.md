# Delivery Scope

GPX Route Studio is built in small, independently testable increments. Each step below is a discrete unit of work that ends with a runnable, verifiable result on the target Samsung Galaxy S26 Ultra. We do not start a step until the previous one is verified working.

The end of step 4b is **Beta v1** — the first complete viewing/following experience without editing. Editing (move/add/delete points, save, snap-to-roads) is planned as later increments, scoped after Beta v1 is in real-world use.

## Conventions for this document

- Each step has: **Goal** (why), **Scope** (what's in), **Out of scope** (what's deliberately deferred), **Implementation notes** (concrete pieces of work), and **Done when** (verification criteria).
- "Out of scope" entries make explicit that we are *not* forgetting something — we are postponing it on purpose.
- When a step starts, copy the "Done when" criteria into a TaskCreate list so progress is tracked.
- If reality forces a step to expand, update this file before doing the work — not after.

## Step 0: Project shell

**Goal.** Get a Compose-ready Android project on disk with our app-scoped boilerplate in place, ready for the map and feature steps.

**Approach.** The user regenerates the `app/` module from Android Studio's "Empty Activity" (Compose) template, then we add the small amount of project-specific scaffolding on top. This is cleaner and lower-risk than hand-converting the original Views-based scaffold.

**Scope.**
- User regenerates the project from Android Studio's "Empty Activity" Compose template into `C:\Workspace\repos\GpxRouteStudio\` (package `com.example.gpxroutestudio`, minSdk 36, Kotlin DSL).
- `.claude/` directory is preserved across regeneration.
- Create `GpxRouteStudioApplication` (subclass of `android.app.Application`); register it in `AndroidManifest.xml` via `android:name=".GpxRouteStudioApplication"`. Empty body for now — populated in step 1 with osmdroid configuration.
- Replace the auto-generated `Greeting` / sample composable in `MainActivity` with a minimal `Scaffold` containing a `TopAppBar` (titled "GPX Route Studio") and an empty body. Ready to host the map and overflow actions.
- Verify the generated theme files (`ui/theme/`) are Material 3 and untouched; no edits needed unless we want custom colors.
- Set `FLAG_KEEP_SCREEN_ON` on the Activity window in `onCreate` (hardcoded `true` for now). Step 3b upgrades this to a DataStore-backed toggle.

**Out of scope.** Map integration, location, GPX parsing, caching, any feature code, any custom theming.

**Implementation notes.**
- The Compose template already provides the correct Kotlin + Compose plugin setup, Compose BOM, `activity-compose`, `material3`, `ui-tooling-preview` deps, and `MaterialTheme`. We do not need to configure any of that ourselves.
- `Application` subclass MUST exist before step 1 because step 1's osmdroid configuration (User-Agent, cache path override) runs in `Application.onCreate`.

**Done when.**
- `./gradlew assembleDebug` produces a working APK.
- Installing on the S26 Ultra and launching shows a Compose Scaffold with "GPX Route Studio" in the top bar and an empty body.
- `GpxRouteStudioApplication.onCreate` is called on launch (verify by logging).

## Step 1: Map view with osmdroid

**Goal.** Show a working OpenStreetMap map filling the Scaffold body, with osmdroid correctly configured per ADR-001 and ADR-007.

**Scope.**
- Add `org.osmdroid:osmdroid-android` dependency.
- In `GpxRouteStudioApplication.onCreate`: configure `Configuration.getInstance()` with a unique User-Agent string and override the tile cache path to `cacheDir/osmdroid/` (ADR-007).
- Create a `MapView` Composable wrapping osmdroid's `MapView` in `AndroidView { }`. Default to multi-touch + zoom controls on, hardcoded initial camera at a sensible European coordinate (e.g., Brussels 50.85, 4.35; change in one line later) and a moderate zoom (~12).
- Wire `MapView` into `MainActivity`'s Scaffold body.
- Add `android.permission.INTERNET` to the manifest (needed for tile fetching).

**Out of scope.** Location, GPS, GPX, caching prefetch, any user-triggered actions (no buttons wired yet — top bar stays empty).

**Implementation notes.**
- osmdroid requires a unique User-Agent per OSM tile policy. Use the application ID: `"com.example.gpxroutestudio"`.
- The cache path override MUST happen *before* any `MapView` is instantiated; doing it in `Application.onCreate` guarantees this.
- osmdroid's `MapView` is a `View`; the `AndroidView` factory creates it once and the update lambda re-applies state on recomposition. Camera state is held inside osmdroid's `MapView`, not hoisted — fine for now, we hoist when we need to react to it in Compose.

**Done when.**
- App opens to a visible OSM map at the default coordinates.
- Pinch-zoom, two-finger rotation (or single-finger pan) works.
- After loading and panning around with network on, then enabling airplane mode, the recently-rendered tiles still appear from cache — confirms cache path override is wired.

## Step 2: Location marker that follows with a recenter button

**Goal.** Show the user's live GPS position as a marker on the map. Map starts centered on the first fix, then the user can pan freely; a "my location" FAB recenters on demand.

**Scope.**
- Add `android.permission.ACCESS_FINE_LOCATION` to the manifest.
- Implement a runtime permission flow via `rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission())`. On first launch (or when the user later opts in), request the permission. Handle the "denied" and "permanently denied" cases gracefully (show a small inline notice; don't crash, don't loop the dialog).
- Define `LocationSource` interface and a `SystemLocationSource` implementation that subscribes to `LocationManager.GPS_PROVIDER` and exposes updates as a `Flow<Location>` via `callbackFlow`.
- Create `MainViewModel` that consumes `LocationSource` and exposes `StateFlow<Location?>` (null until first fix).
- In the Compose `MapScreen`: collect the location flow, draw a marker overlay at the current point. On the *first non-null* location, animate the map to that coordinate at zoom ~15.
- Add a Material 3 `FloatingActionButton` (icon: `Icons.Default.MyLocation`) anchored to the Scaffold. Tapping it animates the camera back to the current location.
- If permission is denied or location is unavailable, the FAB is disabled with appropriate visual state.

**Out of scope.** GPX, file picking, follow-mode auto-tracking (single-tap recenter only, no continuous follow yet), background location, any indoor positioning sources.

**Implementation notes.**
- `MainViewModel` is constructed manually via a `ViewModelProvider.Factory` that receives the `LocationSource` from `GpxRouteStudioApplication`. This is the manual-DI pattern from ADR-008 in practice.
- `callbackFlow` correctly handles `removeUpdates` on cancellation, preventing leaks when the screen leaves composition.
- We do NOT request location at app launch unconditionally. Request only when the user grants permission and the map screen is visible.

**Done when.**
- With location enabled and permission granted: a marker appears at the device's GPS position within a few seconds of launch.
- Marker updates visibly as the device moves (testable by walking outside).
- After panning the map away from the marker, tapping the FAB re-centers the map on the current location.
- Denying the location permission shows a clean inline notice and does not crash; the FAB is disabled.

## Step 2b: Three-state location button

**Goal.** Upgrade the single-tap recenter FAB from step 2 into a Google Maps-style three-state location button, so the user can toggle between "tap to recenter once" and "stay centered as I move".

**Scope.**
- Replace the simple FAB from step 2 with a stateful button that has three modes:
  - **Disabled / no-fix.** Gray outline icon. No permission granted, or no GPS fix yet. Tapping triggers the permission request if missing; otherwise inert.
  - **Recenter.** Default state once we have a fix. Outline icon. Tap animates the camera to the current location. After centering, the state stays "Recenter" — the next tap centers again. Map remains freely pannable; panning has no effect on this state.
  - **Follow.** Filled / highlighted icon. Entered by tapping the button when the map is already centered on the current location (i.e., a second tap when Recenter just fired and the user has not panned). In Follow state, the camera auto-recenters on every GPS update. Any user pan or zoom gesture exits Follow and returns to Recenter.
- Track button state in `MainViewModel` (sealed class: `LocationButtonState.Disabled | Recenter | Follow`).
- Listen for user map gestures (`MapView` touch events or osmdroid's `MapEventsReceiver` / scroll listener) to detect "user panned" and drop out of Follow.

**Out of scope.** Compass / heading-up mode (a fourth state in real Google Maps); animations for the icon transition; haptic feedback.

**Implementation notes.**
- "Centered on current location" detection: after we animate to the user's position, we set a flag; that flag clears the moment the user pans. The second-tap-to-enter-Follow check reads that flag.
- Distinguishing "user pan" from "programmatic pan" (our own auto-recenter): track programmatic camera changes and ignore the matching `onScroll` event. Alternatively, only listen for `MotionEvent.ACTION_DOWN` on the `MapView` as the "user touched the map" signal.
- The Follow state must survive screen rotation if we ever support it (the ViewModel survives configuration changes, so it does).

**Done when.**
- With no permission: button shows disabled appearance; tap requests permission.
- With permission and a fix: button shows Recenter appearance; tap centers map; can pan away and tap again to recenter again.
- Tapping the button a second time immediately after centering enters Follow mode (filled icon); map auto-recenters on each new GPS fix.
- Panning the map while in Follow mode drops it back to Recenter state (icon flips to outline).

## Step 3a: Render a bundled GPX

**Goal.** Prove the parsing + rendering pipeline works against a known-good file, without the complexity of file picking.

**Scope.**
- Add `io.jenetics:jpx` dependency.
- Create `app/src/main/assets/sample.gpx` — a real GPX file (use the one the user downloaded, or a small public one we agree on).
- Define internal domain types: `Gpx`, `Line`, `LinePoint`, `Waypoint`. `Line` is a single ordered list of points covering both route and track semantics (ADR-009).
- `GpxParser` reads from an `InputStream`, parses via `jpx`, returns the internal `Gpx` model. Tracks which flavor each line came from so save can round-trip (post-beta).
- `MainViewModel` loads the bundled asset on first launch into `StateFlow<Gpx?>`.
- `MapScreen` observes the loaded `Gpx` and draws: polylines for each line (active line styled prominently, others muted), markers for each waypoint.

**Out of scope.** SAF picker, multiple-file management, active-line selection UI (just pick the first non-empty line as active for now), caching prefetch.

**Implementation notes.**
- Loading happens on `Dispatchers.IO` via `viewModelScope.launch`. UI shows a brief "Loading..." state.
- osmdroid `Polyline` and `Marker` overlays are added to `mapView.overlays`; remember to `invalidate()` after additions.
- Marker icons: stock osmdroid marker for now; custom styling deferred.

**Done when.**
- On app launch, the route from the bundled GPX is drawn as a polyline on the map.
- Waypoints (if any) appear as markers.
- The map's initial camera centers on the route's bounding box (replaces the hardcoded coordinates from step 1).

## Step 3b: SAF file picker

**Goal.** Replace the bundled fixture as the primary source. Let the user open any valid GPX from device storage.

**Scope.**
- Add a top-bar overflow menu (`DropdownMenu` triggered by an overflow icon) with:
  - "Open GPX..." — SAF file picker.
  - "Keep screen on" — checkable toggle; defaults to **on**.
- Implement the picker via `ActivityResultContracts.OpenDocument(arrayOf("application/gpx+xml", "application/xml", "*/*"))`.
- On selection, persist the URI permission via `contentResolver.takePersistableUriPermission`.
- Load and parse the chosen file into the same `StateFlow<Gpx?>`, replacing whatever was loaded before.
- Persist two preferences in DataStore (preferences flavor):
  - Most-recently-opened URI. On app launch, re-load the last file if its URI is still accessible; fall back to the bundled fixture if not.
  - "Keep screen on" boolean (default `true`). Applied via `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON` on the Activity window inside a `DisposableEffect` in `MainScreen` — flag is added when `true` and cleared when `false`. No manifest permission needed; this flag only applies while the app is in the foreground.
- Handle parsing errors: show a snackbar with a clear message ("Couldn't parse this file as GPX"); keep the previous file loaded.

**Out of scope.** Multi-file management, a recents list (only "last opened" is persisted), file metadata UI, editing.

**Implementation notes.**
- DataStore (preferences) requires `androidx.datastore:datastore-preferences`. This is a real dep added for a real need — fits the minimal-deps rule.
- The `*/*` MIME fallback is included because many file managers report GPX files as `application/octet-stream`. We rely on extension/content as a secondary check.
- Persistable URI permissions can be revoked by the user or by uninstall/reinstall of the source app; handle `SecurityException` on re-open and fall back to the fixture.

**Done when.**
- Tapping "Open GPX..." opens the system file picker.
- Selecting a valid GPX renders it (replaces any prior route).
- Killing and relaunching the app reloads the last-opened file.
- Selecting a non-GPX file shows a clean error message; previous file stays loaded.

## Step 4a: On-load tile prefetch

**Goal.** Whenever a GPX loads, prefetch tiles for the route's region so the app degrades gracefully if connectivity drops.

**Scope.**
- Define `TilePrefetcher` (interface) and `OsmdroidTilePrefetcher` (impl using osmdroid's `CacheManager.downloadAreaAsync`).
- Compute the prefetch region: route bounding box expanded by `max(2 km, 20% of bbox dimension)` per side. Zoom range 12 to 16.
- When a new `Gpx` is loaded (from fixture or SAF), trigger prefetch. Surface a small indeterminate-then-determinate progress indicator in the Scaffold (likely a `LinearProgressIndicator` under the top bar) showing tile count progress.
- Write a small metadata file per region into `cacheDir/osmdroid-regions/<hash>.json` with: bbox, zoom range, downloaded-at timestamp. This is what step 4b's purge consults.
- Cancellable: if a new file is loaded while a prefetch is in progress, cancel the old one and start the new.

**Out of scope.** User-configurable buffer/zoom (defer to settings UI later), download-this-area-now feature for arbitrary regions, prefetch progress notifications outside the app.

**Implementation notes.**
- Tile counts at this zoom range for a typical hike are on the order of low thousands. Estimate before starting so the progress bar is accurate.
- Throttle the download via osmdroid's `CacheManager` defaults (it batches sensibly); we don't need to hand-roll rate limiting.
- Tile region hashing: stable hash of `(minLat, minLon, maxLat, maxLon, minZoom, maxZoom)` rounded to 5 decimal places.

**Done when.**
- Loading a GPX kicks off a visible prefetch with a progress indicator.
- After prefetch completes, toggling airplane mode and panning around the route area renders cached tiles without network.
- A region metadata file appears in `cacheDir/osmdroid-regions/` after each successful prefetch.

## Step 4b: Manual clear + on-open stale purge — Beta v1

**Goal.** Give the user control over the cache and prevent unbounded growth, without using any background machinery.

**Scope.**
- "Clear cached tiles" action in the top-bar overflow menu. Confirms via dialog, then recursive-deletes `cacheDir/osmdroid/` and `cacheDir/osmdroid-regions/`. Shows a snackbar with freed bytes.
- In `GpxRouteStudioApplication.onCreate`: synchronously read all region metadata files, delete any region (tiles + metadata) whose `downloaded-at` is older than 7 days. This must complete in well under a second — it's just timestamp reads.
- Store the stale threshold (default 7 days) in DataStore. No UI to change it yet; later settings screen will expose it.
- Touch a region's `downloaded-at` timestamp whenever its GPX is re-loaded (so "stale" effectively means "not used recently", not "downloaded long ago").

**Out of scope.** Settings UI, fine-grained per-region clearing, cache size cap, low-storage handling beyond Android's own `cacheDir` eviction.

**Implementation notes.**
- "Synchronously in `Application.onCreate`" is acceptable here because the operation is a tiny file scan, not network I/O. If this ever exceeds a few hundred milliseconds in practice, we move it to a background coroutine started in `onCreate` and let the map screen wait briefly.
- Recursive delete uses `java.io.File.deleteRecursively()` — stdlib, no dep.
- `Application.onCreate` must NOT touch the network or do anything that can fail noisily — keep it minimal.

**Done when.**
- "Clear cached tiles" wipes the cache; reload a GPX and the prefetch runs again.
- Manually backdating a region's metadata timestamp by 8 days and relaunching the app removes that region.
- Cold-launch time is not visibly affected by the purge.

**End of step 4b = Beta v1.**

## Post-Beta — to be scoped later

These are explicitly out of scope for Beta v1 and will be re-planned (with their own incremental sub-steps) after Beta v1 is in real use:

- Edit GPX: move/add/delete points with drag handles on the map.
- Save edited GPX via SAF (`ACTION_CREATE_DOCUMENT`).
- Snap-to-roads via OpenRouteService with graceful offline fallback.
- Active-line selection UI when a file has multiple lines.
- Settings screen (cache zoom range, stale threshold, buffer size).
- Distance/elevation/duration readouts for the loaded route.
