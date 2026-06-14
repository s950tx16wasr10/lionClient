<p align="center">
  <img src="doc/lionclient-logo.png" alt="lionClient" width="520">
</p>

<h1 align="center">lionClient</h1>

<p align="center">
  A modern remake of the <a href="https://github.com/romovs/anemone">Anemone</a> client for
  <a href="https://www.havenandhearth.com/">Haven &amp; Hearth</a> (Legacy world).<br>
  Builds and runs on current Java (JDK&nbsp;21–25) and Apple&nbsp;Silicon — no Rosetta.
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

## Features

Inherited from Anemone and its ancestors:

- **Multi-session** support — play several characters at once
- On-screen **FEP bar** and container amount / liquid bars
- **Targeting** and object **health statuses**
- **Geolocation** and an enhanced **minimap**
- **Alarms** for players / animals (known & unknown)
- **Pathfinding** framework
- Improved **login screen**
- Expanded **Groovy scripting API** with F-key scripts
- Quality-of-life overlays — x-ray, hidden objects, radius, names, nightvision, screenshots, and more

Added in lionClient (modernization):

- Builds & runs on **JDK 21–25**, **native arm64** macOS (no Rosetta, no x86 emulation)
- **JogAmp / JOGL 2.6.0** graphics stack with universal / arm64 natives
- **Apache Groovy 4** (replaces the end-of-life Groovy 1.8)
- Updated **TLS certificate** for the Legacy authentication server
- A **cross-platform launcher jar** for Windows / macOS / Linux
- **Continuous integration** (build + unit tests) and **prebuilt release downloads**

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
