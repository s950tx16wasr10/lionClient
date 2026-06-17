# 2026-06-17-001 — Master Map renderer (viewport, tiles, clipping)

**Branch:** `s950tx16wasr10/jovial-haslett-e54d83` (git worktree under `.claude/worktrees/`)
**Main branch for PRs:** `master`
**Commit as:** `s950tx16wasr10` — **never** add `Co-Authored-By: Claude` trailers.
**Scope of this session:** the lionClient **Master Map** map-viewer rendering — making the persistent map viewport draw and pan/zoom like the in-game MiniMap. Almost everything else (groups/tags/labels, Travel calculator, sidebar modes) was explicitly deferred until the renderer is right.

---

## TL;DR — current state

- The Master Map is a real clipped child widget (`MapViewportWidget`) embedded in `MasterMapWindow`. Terrain now renders **exactly like the MiniMap**: one `g.scale` canvas, every tile blitted at **native size**, no per-tile scaled destination rects, no `glScissor`.
- **Build + tests are green** (`ant clean jars`, `ant test` → **OK (86 tests)**), HEAD compiles standalone, no `glScissor`/`glGetIntegerv` in any Master Map class, detailed-tile source intact.
- **The on-screen result is UNVERIFIED.** I (the previous agent) cannot log in / see the GL client. The structural cause of the reported "swimming/resizing while panning" has been addressed (per-tile resampling removed), but whether it *looks* fixed has **not** been confirmed by a human or a recording. Do not mark this done until it is.
- The user lost confidence after repeated "looks fixed from code" claims that were wrong on screen. **Verify visually (recording or live) before claiming any rendering fix.**

---

## Architecture (the renderer split)

| Class | Responsibility |
|---|---|
| `MasterMapWindow` | Chrome only: layout, tabs, toolbar, inspector, on-map control overlay (zoom/Fit/Cur buttons, palette). **No tile/terrain rendering.** Implements `MapViewportWidget.Host`. |
| `MapViewportWidget` | Real child `Widget`. Owns the framed well, pan/zoom state, input (drag=pan, wheel=zoom-about-cursor, click=select, hover), and the world↔screen transform. `draw()`: well bg → `scene.draw` inside `g.reclip(inner)` → gold frame on top. |
| `MapSceneRenderer` | Draws terrain under ONE `g.scale` canvas + overlays. Owns the `MAP_BG` fill, the clamp helpers (`clampFrect`/`clampRect`/`clampHLine`/`clampVLine`), and the `mm-tiles` probe. |
| `MapTransform` | Pure (no-GL) one-canvas geometry: `nativeTileSize`, `scale`, `hszX/Y`, `tcX/Y`, `fracX/Y`, `tileDrawX/Y`, `worldToScreen`/`screenToWorld`/`tileEdge`/`tileRect`/`cellOutside`. Single source of the canvas params the renderer feeds to `glScale`/`glTranslate`. |
| `TileProvider` | Detailed-first tile source + DB tile cache + worker refresh. `forEachStored(detail,sink)`, `liveGridTex(mini,cg,detail)`, `bestTileTex`, scope-key tracking (`pendingKey`/`readyKey`/`loadedKey`, `loaded()`), `storedTexStatsReset`. |
| `MapLayerRenderer` | Overlays: claims (one merged rect/id, selectable), live-gob markers (framed icon), you-are-here. Loads curated icons from `/res/gfx/hud/mmap/poi/`. |
| `RectI` | Int rect with `intersect`/`contains`/`x0..y1`. |

Tests: `MapTransformNoGapTest`, `MapTransformClipTest`, `MapViewportSelectTest`, `MapRendererContractTest` (registered in `build.xml`). `MasterMapIconsTest` checks the curated icons are bundled.

---

## The current rendering contract (DO NOT REGRESS)

Terrain tiles in `MapSceneRenderer.draw`:
1. `mg = g.reclip(new Coord(vx,vy), new Coord(vw,vh))` — inner viewport.
2. Fill `mg` with `MAP_BG` (= `MasterMapTheme.PANEL_DARK`) **first** — the MiniMap's `bg` equivalent, so uncovered edges/gaps are never black. **This is the fix for edge "breathing", NOT per-tile scaling.**
3. `sg = mg.reclip(mg.ul.mul((1-scale)/scale), new Coord(hszX, hszY))`; `glPushMatrix; sg.scale(scale); sg.gl.glTranslated(-fracX,-fracY,0)`.
4. Each tile: `sg.image(tex, new Coord(tileDrawX(fx), tileDrawY(fy)))` — **NATIVE size, no destination-size argument.** `Tex.crender` clips oversized edge tiles to the viewport. `glPopMatrix`.
5. Overlays drawn after, in `mg`, via `MapTransform.worldToScreen` (aligned to the tiles within ≤1px) and the `clamp*` helpers.

**Clipping is the MiniMap way:** `GOut.reclip(...) + g.image(...) + Tex.crender(...)`. `crender` (`Tex.java:54`) trims image quads to the GOut `ul/sz` in **logical** pixels (resolution-independent, Retina-safe). Raw vectors (claim rects, grid lines, extent, you-are-here) are clamped in logical-int math. **Never use `glScissor`** — it operates in physical framebuffer px and breaks on HiDPI.

**Tile source priority (`TileProvider`/`MiniMap.getViewerGridTex`):** detailed live (`getgrid`, server PNG) → cached detailed (`detailedTexByMnm`) → simplified DB/`getsimple` fallback. The simplified DB tile is the geoloc fingerprint and is **fallback only** — never call it "the minimap". Below `DETAIL_MIN` (scale < 0.5, grid < ~50px) the viewer uses simple/flat only to avoid a storm of detailed-PNG fetches.

---

## The saga — dead-ends ruled out (so you don't repeat them)

The renderer was rewritten many times. In order, and **why each was wrong**:

1. **Scattered manual clamping in `drawCanvas`** → unmaintainable; replaced by a real `MapViewportWidget`.
2. **Raw `glScissor` / `GL_SCISSOR_TEST`** (commit `6a0825f3`) → `glScissor` is in **physical framebuffer pixels**; the UI draws under a logical `glOrtho`. On the user's Retina/Apple-Silicon display the clip landed at a shrunken sub-region. The logical→physical scale hack via `glGetIntegerv(GL_VIEWPORT)` was a patch on a wrong approach. **Removed (`b727b368`). Do not reintroduce `glScissor` in Master Map code.**
3. **Per-tile pixel-exact destination rects** (`g.image(tex, pos, Coord(w,h))`, commits `0d547cdc`, `b05ddfbb`) → fixed the edge "breathing" but **each tile is independently resampled**, so detailed terrain shimmers/"swims"/appears to resize while panning at high zoom. Even a *uniform integer* `tilePx` is still a per-tile scaled blit and still wrong.
4. **Detail-gating to the simplified map when zoomed out** → the user explicitly rejected downgrading to the simple map; reverted in intent (detailed is used whenever available; the gate only avoids the fetch *storm* at very low zoom).

**The accepted approach (current, `2f7818a3`):** one `g.scale` canvas + native tiles + `MAP_BG` fill, i.e. the literal MiniMap model (`MiniMap.draw`, lines 482–610). This was driven by an external review the user pasted; it is the right abstraction.

There is **no offscreen-buffer / FBO** support in this engine (grep-confirmed), so Option-B "render to a viewport-sized buffer then blit" is not available without building FBO support from scratch.

**Honest caveat to carry forward:** nearest-neighbor magnification (`GL_NEAREST`, set in `TexGL.java:60-61`) at a *non-integer* zoom (e.g. 698%) has inherent per-texel stepping. The one-canvas model makes it uniform/minimap-like rather than literally zero. If the user still reports "swimming" after this, that residual texel stepping (not per-tile resampling) is the likely cause — options would be integer-snapped zoom levels or `GL_LINEAR`, both of which change the look and should be discussed with the user first.

---

## Verification status

**Verified by code/build/grep/tests:**
- One `g.scale` canvas, native-size tiles, no per-tile scaled terrain blit (the only terrain draw is `MapSceneRenderer` `sg.image(t, Coord)` with no size).
- No `glScissor`/`glGetIntegerv` in any Master Map class.
- `MasterMapWindow` has no tile-render logic.
- Overlay↔tile alignment ≤1px incl. the odd-`hsz` parity case at zoom 8 (`MapRendererContractTest`).
- Detailed-first source; tile refresh does not call `fit()`; frame drawn after content.
- `ant clean jars` + `ant test` (86) green; HEAD builds standalone.
- Detailed terrain tiles DO display (confirmed from the user's screen recordings — forest/clay/claims, not flat colors).

**UNVERIFIED (needs a human or a recording):**
- Whether the pan/zoom **swimming/resizing is actually gone on screen.** Do not claim it fixed from code alone.

---

## How to build / run / verify

```sh
# build (JDK 25 on Apple Silicon)
JAVA_HOME=$(/usr/libexec/java_home -v 25) ant jars
ant test                                   # OK (86 tests)

# run (defaults to legacy.havenandhearth.com; needs a live login the agent does not have)
./run.sh                                    # or: ant run
# with the diagnostic probe on:
JAVA_TOOL_OPTIONS="-Dlionclient.mapprobe=true" ./run.sh legacy.havenandhearth.com
```

**Probe log:** `~/.lionclient/maps/probe.log` (gated by `-Dlionclient.mapprobe=true`). Tags: `mm-tiles` (per-frame tile resolution: zoom/scale/gridPx/useDetail/detail-simple-streaming-null counts), `mm-markers`, `mm-claims`, `B5-mnm`. These `mm-*` diagnostics are **temporary** — remove once the renderer is confirmed good.

**Verifying renderer behavior from a user screen recording** (the only way the agent could "see" it):
- The user drops a `.mov` in `codePen/anemone`. It may live in a **TCC-blocked dir** (`~/Desktop`) the agent can't read even with the sandbox off; ask them to copy it into the repo. macOS screen-recording filenames contain a **U+202F narrow-no-break-space** before "PM" — match with a glob, not a typed literal.
- Extract frames with `swift` + AVFoundation. **`asset.duration` returns 0 on macOS 15** — use `await asset.load(.duration)` and `gen.image(at:)`. (Working scripts were left in `/tmp/extract.swift`, `/tmp/margin.swift`, `/tmp/reg.swift` this session — not committed.)
- **Frame registration** (best integer-translation between consecutive frames + residual): a rigid one-canvas pan should hold residual near the static level (~0–1px); the old per-tile approach showed 2–5px during pan. **Border-margin measurement** (dark-band width per edge per frame): the old reclip-trick breathed 0–24px; per-tile blit was constant 6px.

---

## Data / storage

- Live DB: `~/.lionclient/maps/master_map.sqlite` (schema migrator `SQLiteSchemaMigrator`, `TARGET_VERSION=11`). **Validate migrations on a copy, never the live DB.** The geoloc DB stores **simplified** tile PNGs (fingerprints); detailed terrain comes from the `mm` server via `getgrid`, not the DB.
- Curated marker icons: `resources/mmap/poi/*.png` → bundled to `/res/gfx/hud/mmap/poi/` by the `haven-client` ant target.
- Two user screen recordings are sitting in `codePen/anemone/` (parent of the worktree): `Screen Recording 2026-06-16 at 10.45.45 PM.mov` and `...11.08.38 PM.mov`. Not tracked; safe to delete.

---

## Pre-existing / environment notes

- `pre-src` rewrites `src/haven/Version.java`'s date token every build, so it always shows as modified — ignore it.
- `highlight.cfg` is a pre-existing untracked file, unrelated.
- Stage-1 runtime facts (JDK 25 / JogAmp 2.6.0 / Groovy 4, required JVM flags, `lib/haven.jar` vestigial, dead res-jar download, TLS cert bundle) are in the agent memory note `anemone-stage1-runtime`. The GOut/Tex clipping contract and this renderer history are in `haven-ui-clipping`.

---

## Deferred work (do NOT start until the renderer is visually confirmed)

- Confirm the swimming/resizing is gone on screen; only then remove the temporary `mm-tiles`/`mm-markers`/`mm-claims` probe diagnostics.
- Travel Weariness calculator (handoff §11.3: `cost_fraction ≈ distance^1.5 / (13705 × agility)`).
- Groups-as-folders tree; tag-edit write path; global text search; sidebar mode polish (Overview/Layers/Marks/Claims/Travel/Sessions/Conflicts); tactile button states.
- Auto-POI management UI. (Schema v11 already hides existing runestone/hearth POI rows; detection defaults for those are off per §8.)

---

## Process notes (why this took so long / how to do better)

The repeated failures were not "the goal is impossible" — they were **diagnosing from code instead of from the screen, and shipping "looks fixed" without visual confirmation.** Concretely:
- Get a recording (or live eyes) and measure the actual artifact before changing code.
- This is a custom GL UI on Haven's `GOut`/`Tex`/`MiniMap` path — **copy the existing working widget (MiniMap), don't invent a new renderer.** When the MiniMap already solves a problem (clipping, canvas pan), clone its contract.
- "Compiles + tests pass" is **not** done for a renderer. Visual behavior is the bar. If you can't verify visually, say **"unverified: visual pan/zoom"** explicitly and ask the user to confirm.
