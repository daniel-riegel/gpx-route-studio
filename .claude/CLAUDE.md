# GPX Route Studio

A personal-use native Android app for loading, viewing, following, editing, and saving GPX route files on top of OpenStreetMap. Built for a single user on a single device — no Play Store, no team, no other users.

## Target

- **Device:** Samsung Galaxy S26 Ultra (Android 16+, high-DPI)
- **Platform:** Android, Kotlin, Jetpack Compose
- **Basemap:** OpenStreetMap
- **Single Activity, Compose-first**

## How we work

- **Plan before code.** Architecture and trade-offs are discussed before implementation. If a decision has meaningful options, they are surfaced and weighed — not silently picked.
- **Minimal dependencies, with sense.** Every library must justify itself. Don't add a framework for fun. But don't reinvent a wheel that's already a proven, well-maintained library (e.g., GPX parsing uses `jpx`, not a hand-rolled parser).
- **Incremental delivery.** Features ship in small testable slices. No big-bang MVP. Each slice must be runnable and verifiable on the target device.
- **No background or scheduled tasks** unless explicitly justified later. Work happens during foreground use only.
- **Flat docs.** Project documentation lives in a small number of files in `.claude/`. We do not split decisions across many tiny ADR files.

## Where things live

- `.claude/CLAUDE.md` — this file. Project overview and working style.
- `.claude/architecture.md` — all locked architecture decisions, with context, alternatives, and consequences.
- `.claude/scope.md` — incremental delivery plan: what's in each release slice and what's deferred.
- `.claude/plans/` — one implementation plan per scope step (`plan_step_1.md`, `plan_step_2.md`, …). Written and agreed before any code is written for that step.
- `app/` — application source code (Gradle module).

## Stack snapshot

See `architecture.md` for full rationale. In short:

- **Map:** osmdroid (raster tiles, wrapped via `AndroidView`)
- **GPX parsing:** `io.jenetics:jpx`
- **GPS:** Android system `LocationManager`
- **File access:** Storage Access Framework
- **Offline:** on GPX load, prefetch tiles for route bbox + buffer into `context.cacheDir`. Manual clear + on-open purge of stale entries. No background tasks.
- **Snap-to-roads:** OpenRouteService, post-beta only
- **Architecture:** Compose + ViewModel + StateFlow. No DI library. No Room.
