# Plan: Step 1 — Map view with osmdroid

Scope reference: `.claude/scope.md` § "Step 1: Map view with osmdroid"

This plan covers every file that will be created or modified, the decisions baked into each one, and the gotchas to watch for. No code is written until this plan is agreed.

## Package structure introduced in this step

```
app/src/main/java/com/example/gpxroutestudio/
├── GpxRouteStudioApplication.kt   ← modified
├── MainActivity.kt                ← modified
└── ui/
    ├── MapScreen.kt               ← new
    └── theme/                     ← untouched
```

`ui/` is the home for all composable screens and components. Subsequent steps will add sibling packages (`location/`, `gpx/`, `cache/`) for non-UI code.

## Dependencies to add

In `gradle/libs.versions.toml`:
- New version entry: `osmdroid = "6.1.20"` (latest stable, confirmed)
- New library entry: `osmdroid = { group = "org.osmdroid", name = "osmdroid-android", version.ref = "osmdroid" }`

In `app/build.gradle.kts`:
- `implementation(libs.osmdroid)` under `dependencies`

## Files and what goes in each

### `GpxRouteStudioApplication.kt` — osmdroid global config

Two things are set in `onCreate` before any `MapView` can be created:

1. **User-Agent string.** OSM tile policy requires a meaningful User-Agent. We use the application ID: `"com.example.gpxroutestudio"`. Set via `Configuration.getInstance().userAgentValue`.

2. **Tile cache path override.** osmdroid defaults to a path on shared external storage that Android's "Clear app data" does not wipe (Decision 7). We override it to `context.cacheDir` so it is managed correctly. Set via `Configuration.getInstance().osmdroidTileCache`.

No other osmdroid config is needed at this stage.

### `ui/MapScreen.kt` — new file, two composables

**`OsmdroidMapView` composable** — the AndroidView bridge. Responsibilities:
- Creates a `MapView` instance using `LocalContext.current` (Activity context, not Application context — some osmdroid internals need it).
- Wraps it in `remember { }` so the same `MapView` instance survives recompositions.
- Configures it once on creation: `setTileSource(TileSourceFactory.MAPNIK)`, multi-touch enabled, zoom controls visible, initial camera set to the hardcoded starting point (Grote Markt, Antwerp: lat 51.2213, lon 4.3997, zoom 15.0). This starting point is a one-line constant — easy to change.
- Handles osmdroid's View lifecycle via a `DisposableEffect` tied to the `LifecycleOwner`: calls `mapView.onResume()` on `ON_RESUME`, `mapView.onPause()` on `ON_PAUSE`, and `mapView.onDetach()` on disposal. This is required — skipping it causes tile-loading hangs and resource leaks.
- Passes the `MapView` to `AndroidView(factory = { mapView })`. The update lambda is empty for now (all state lives inside osmdroid; we don't push state into it from Compose yet).

**`MapScreen` composable** — top-level screen composable, called from `MainActivity`. For this step it is a thin wrapper: just calls `OsmdroidMapView` with `Modifier.fillMaxSize()`. In later steps this is where the FAB, overlays, and snackbars will be added.

### `MainActivity.kt` — wire MapScreen in

Replace the placeholder `Box` inside `MainScreen`'s Scaffold body with `MapScreen(modifier = Modifier.fillMaxSize().padding(innerPadding))`.

The `innerPadding` from Scaffold is applied so the map fills the area between the TopAppBar and the system navigation bar. The map does not bleed behind the TopAppBar for now — clean enough, and revisable later if we want a full-bleed look.

## Key decisions in this step

**`remember { MapView(...) }` vs. creating in `AndroidView` factory.**
Creating in `remember` is intentional. The `AndroidView` factory is called only once, but `remember` makes the instance explicitly stable across recompositions and gives us a reference for the lifecycle observer. Both approaches work; `remember` makes the intent clearer.

**Activity context vs. Application context for MapView.**
`LocalContext.current` in a composable inside an Activity returns the Activity context. This is correct for `MapView`. Using `applicationContext` breaks certain osmdroid internals. Not a problem with our setup, but worth noting so it is not "fixed" later.

**Zoom controls on vs. off.**
Keeping osmdroid's built-in zoom controls (`+` / `−` buttons) on for now. They look dated but are useful when testing on a physical device with a case that makes pinch gestures awkward. We can style or remove them later.

**Starting coordinates.**
Grote Markt (city hall), Antwerp — lat 51.2213, lon 4.3997 — is the placeholder constant in `MapScreen.kt`. It is replaced in step 3a when the map centers on the loaded GPX bounding box. Named constant so it is obvious and easy to find.

## Gotchas

- `mapView.onDetach()` must be called in the `DisposableEffect`'s `onDispose` block. Forgetting this causes a background tile-download thread to keep running after the composable leaves the screen. For a single-screen app this is harmless now but is a correctness issue.
- Gradle sync is required after adding the osmdroid dep before the code will compile. Write the dependency first, sync, then write the Kotlin.
- osmdroid's `Configuration.getInstance()` is a singleton initialized lazily. It must be called after `Application.onCreate` has run. Our setup in `GpxRouteStudioApplication.onCreate` guarantees this.

## Order of implementation

1. Add osmdroid dep to TOML + `build.gradle.kts` → Gradle sync.
2. Fill in `GpxRouteStudioApplication.onCreate` with the two config calls.
3. Create `ui/MapScreen.kt` with `OsmdroidMapView` and `MapScreen`.
4. Update `MainActivity.kt` to call `MapScreen` in the Scaffold body.
5. Build and run.

## Done when

(From scope.md, repeated here for completeness)
- App opens to a visible OSM map at the Brussels default coordinates.
- Pinch-zoom and pan work.
- With network on, pan around to load tiles, then enable airplane mode — recently-rendered tiles still show from cache. This confirms the `cacheDir` override is live.
