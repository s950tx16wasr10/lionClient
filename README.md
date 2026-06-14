<p align="center">
  <img src="doc/lionclient-logo.png" alt="lionClient" width="520">
</p>

<h1 align="center">lionClient</h1>

<p align="center">
  A modern remake of the <a href="https://github.com/romovs/anemone">Anemone</a> client for
  <a href="https://www.havenandhearth.com/">Haven &amp; Hearth</a> (Legacy).<br>
  Builds and runs on current Java (JDK&nbsp;21–25)
</p>

<p align="center">
  <a href="https://github.com/s950tx16wasr10/lionClient/actions/workflows/ci.yml"><img src="https://github.com/s950tx16wasr10/lionClient/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <img src="https://img.shields.io/badge/Java-21%2B-blue" alt="Java 21+">
  <img src="https://img.shields.io/badge/platforms-Windows%20%7C%20macOS%20%7C%20Linux-lightgrey" alt="Platforms">
  <img src="https://img.shields.io/badge/license-LGPL--3.0-green" alt="LGPL-3.0">
</p>

---

## What is this?

**lionClient** is a community remake / fork of the **Anemone** custom client for *Haven & Hearth*
(the Legacy world at `legacy.havenandhearth.com`). It keeps Anemone's feature set and brings the
codebase up to date so it builds and runs on **current Java (JDK 21–25)** and **Apple Silicon
(arm64)** without Rosetta.

This is an **unofficial, fan-made** client and is **not affiliated with or endorsed by Seatribe**,
the developers of Haven & Hearth. See [Credits](#credits).

## How to use

Most of lionClient's power is in **toggles and keybinds that the game itself never tells you about**. Here's the map.

### Multiple accounts (multi-client)

Run several accounts at once — one character per account, which is a game rule, so true multi-boxing means logging in **different accounts**.

- A **session bar** sits at the top of the screen (turn it on/off in **Options → "Show session bar (multi-client)"**, on by default).
- Click the green **`+`** on the bar — or press **`Alt+Insert`** / **`Ctrl+S`** — to open another login, then sign in a **different account**.
- **Left-click** a session's avatar to **switch** to it; **`Alt+Page Up`** / **`Alt+Page Down`** cycle through sessions.
- **Right-click** a session's avatar to **close** it — this sends a real logout to the server (clean disconnect, not a link-dead character).

### Hidden keybinds

**Vision & overlays**

| Key | Action |
|-----|--------|
| `Ctrl+X` | X-ray — see through terrain & objects |
| `Ctrl+N` | Nightvision |
| `Ctrl+G` | Tile grid overlay |
| `Ctrl+H` | Hide objects (walls, idols, supports, …) |
| `Ctrl+F` | FPS counter |
| `Ctrl+D` | Debug text overlay (FPS, memory, caches) |

**Windows & camera**

| Key | Action |
|-----|--------|
| `Ctrl+B` | Toggle Kin / Buddy window |
| `Ctrl+T` | Toggle Character window |
| `Home` | Reset the camera |
| `End` | Take a screenshot (saved to `screenshots/`) |

**Movement & combat**

| Key | Action |
|-----|--------|
| `Alt+Q` / `Alt+W` / `Alt+E` / `Alt+R` | Speed: crawl / walk / run / sprint |
| `Up` / `Down` | Cycle the current combat target |
| `Alt+A` | Toggle auto-aggro (needs Criminal Acts ON) |

**Automation & misc**

| Key | Action |
|-----|--------|
| `Ctrl+A` | Auto-drinker (auto-refill stamina) |
| `Ctrl+M` | Mining safety (halts risky mining) |
| `Alt+C` | Mute chat |
| `Alt+S` | Clean up **1** item from the hovered container |
| `Shift+S` | Clean up **1000** items from the hovered container |
| `:` | Open the command console |

**Scripting (Groovy)**

| Key | Action |
|-----|--------|
| `Shift+F1` … `Shift+F12` | Run the script bound to that F-key (configured in `maid.conf`) |
| `Shift+Esc` | Stop the running script |

Everything else (FEP bar, health bars, alarms, name overlays, camera modes, toolbars, screenshots, …) is toggled in the **Options** window.

## Features

### Gameplay & quality-of-life

- **Multi-client** — run several accounts side by side via the session bar (see [How to use](#how-to-use)).
- **Vision overlays** — X-ray, nightvision, tile grid, view distance, and a *hide objects* filter (walls, village idols, mine supports, bushes, flavor objects, …).
- **Info overlays** — on-screen **FEP bar**, object **health** bars, **item quality**, container amount/liquid bars, dowsing direction, and always-on player & kin **names**.
- **Alarms** — audible alerts when players or animals (known *or* unknown) come into view.
- **Combat** — target highlighting, combat-target cycling, and **auto-aggro**.
- **Automation** — auto-hearth, auto-drinker, mining safety, run-on-flask, and bulk item cleanup.
- **Movement & camera** — one-key speed control and several camera modes (Predictor, Borderizer, Fixator, Pan-O-Rama, Freestyle, …).
- **Map** — enhanced minimap, **world-map geolocation** (3×3 neighbour-consensus matching, aligned 1:1 with the live [Ferine map](https://ferine-world.ru/legacy_map/) — no false matches), and movement **path display** (your own and others').
- **Pathfinding** and a **targeting** system.
- **Groovy scripting** — bind scripts to `Shift+F1`–`F12`, plus an in-client command console.
- Toolbars (F-key / digit / numpad), mouse-wheel zoom, screenshots, smileys & chat timestamps, fullscreen.

### Stability & modernization

- Runs on **current Java (JDK 21–25)**; the multi-client is rewritten around a proper session manager that fixes the old crash-on-render and logout-hang bugs, and disconnects now log out cleanly server-side.
- **Cross-platform launcher**, CI build + tests, and prebuilt release downloads.

## Download & run

> **Requires a Java 21+ runtime** (e.g. [Temurin 21+](https://adoptium.net/)). lionClient compiles to
> Java 8 bytecode but the launcher relies on JVM flags only available on JDK 21 and newer.

1. Download the archive for your OS from the [**Releases**](https://github.com/s950tx16wasr10/lionClient/releases) page.
2. Extract it.
3. Launch:
   - **Windows** — double-click `lionclient-launcher.jar`, or run `run.bat`
   - **macOS** — run `./run.command`, or `java -jar lionclient-launcher.jar`
   - **Linux** — run `./run.sh`, or `java -jar lionclient-launcher.jar`

The launcher connects to `legacy.havenandhearth.com` by default. To point at a different server:

```sh
java -jar lionclient-launcher.jar <server-host>
```

## Build from source

You need **JDK 21+** (25 recommended) and **Apache Ant**.

```sh
# macOS: select a JDK with  export JAVA_HOME=$(/usr/libexec/java_home -v 25)
ant jars        # build the client      -> build/maid.jar
ant launcher    # build the launcher    -> build/lionclient-launcher.jar
ant test        # run the unit tests
./run.sh        # build (if needed) and launch
```

Resources are fetched from the game's resource server on first run; `haven-res.jar` is downloaded at
build time and is not redistributed in this repository.

## Privacy & credentials

Account credentials are **never stored in this repository or in the build artifacts**. The client
persists only a login **token** and your username through the OS-level Java `Preferences` store on
your own machine — the plaintext password is never written to disk. Runtime files such as
`haven.conf`, `map/`, and `screenshots/` are git-ignored.

## Credits

lionClient stands on a long line of open-source work:

- **Anemone** — the client this is a remake of, by **[romovs](https://github.com/romovs/anemone)**.
- **Ender's client** — **[EnderWiggin](https://github.com/EnderWiggin/Haven-and-Hearth-client-modified-by-Ender)**.
- **Groovy Maid** scripting engine — *hnh-groovy-maid*.
- Autodrink, safe mining, and autosliders ported from **Xcom's client** — **[X-com](https://github.com/X-com/Haven-and-Hearth-client-modified-by-Ender/tree/Ender-Edited)**.
- The original **Haven & Hearth client** © 2009 **Fredrik Tolf** and **Björn Johannessen**
  (Seatribe / dolda2000 / loftar), released under the LGPL-3.
- [JogAmp / JOGL](https://jogamp.org/), [Apache Groovy](https://groovy.apache.org/),
  [ASM](https://asm.ow2.io/), [ANTLR](https://www.antlr.org/), and [JOrbis / JOgg](http://www.jcraft.com/jorbis/).

*Haven & Hearth* is a trademark of Seatribe. lionClient is an independent, unofficial project.

## License

Licensed under the **GNU Lesser General Public License v3.0** (with portions under the GPL-3),
inherited from the upstream Haven & Hearth client. See [`COPYING`](COPYING),
[`doc/LGPL-3`](doc/LGPL-3), and [`doc/GPL-3`](doc/GPL-3).
