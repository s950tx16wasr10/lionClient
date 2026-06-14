<p align="center">
  <img src="doc/lionclient-logo.png" alt="lionClient" width="520">
</p>

<h1 align="center">lionClient</h1>

<p align="center">
  A maintained remake of the <a href="https://github.com/romovs/anemone">Anemone</a> client for
  <a href="https://www.havenandhearth.com/">Haven &amp; Hearth</a> Legacy.<br>
  Builds and runs on current Java, with Windows, Linux, and Apple Silicon native support.
</p>

<p align="center">
  <a href="https://github.com/s950tx16wasr10/lionClient/actions/workflows/ci.yml"><img src="https://github.com/s950tx16wasr10/lionClient/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <img src="https://img.shields.io/badge/Java-21%2B-blue" alt="Java 21+">
  <img src="https://img.shields.io/badge/platforms-Windows%20%7C%20macOS%20%7C%20Linux-lightgrey" alt="Platforms">
  <img src="https://img.shields.io/badge/license-LGPL--3.0-green" alt="LGPL-3.0">
</p>

---

## What is this?

**lionClient** is a maintained remake and fork of the **Anemone** custom client for *Haven & Hearth* Legacy, the version of the game hosted at `legacy.havenandhearth.com`.

The goal is to keep the old Anemone client usable without forcing people to run a dead Java setup or fight with broken platform support. The client keeps the old custom-client feature set, modernizes the build, and makes the launcher work on current Java runtimes.

This is an unofficial fan client. It is not made by Seatribe, and it is not endorsed by Seatribe.

## Platforms

lionClient is built as a multiplatform client.

It supports:

* Windows
* Linux
* macOS
* Apple Silicon native execution
* JDK 21 and newer

The launcher is the normal way to start the client on every platform. The included `.bat`, `.sh`, and `.command` files are there for convenience, but the launcher jar itself should be executable anywhere Java is installed correctly.

## Download and run

You need a **Java 21 or newer** runtime installed first. Temurin 21+ is recommended:
https://adoptium.net/

After Java is installed:

1. Go to the [Releases](https://github.com/s950tx16wasr10/lionClient/releases) page.
2. Download the archive for your operating system.
3. Extract the archive somewhere normal, not inside the zip file.
4. Run `lionclient-launcher.jar`.

On most systems, you should be able to launch it by double-clicking:

```text
lionclient-launcher.jar
```

If double-clicking jars is not set up on your system, run it from a terminal in the extracted folder:

```sh
java -jar lionclient-launcher.jar
```

The helper scripts do the same thing and are included for convenience:

| Platform | Main launcher             | Helper script |
| -------- | ------------------------- | ------------- |
| Windows  | `lionclient-launcher.jar` | `run.bat`     |
| macOS    | `lionclient-launcher.jar` | `run.command` |
| Linux    | `lionclient-launcher.jar` | `run.sh`      |

By default, the launcher connects to the Legacy server:

```text
legacy.havenandhearth.com
```

To connect to a different server, pass the server host after the jar name:

```sh
java -jar lionclient-launcher.jar <server-host>
```

For example:

```sh
java -jar lionclient-launcher.jar legacy.havenandhearth.com
```

## Using the client

Most of lionClient is controlled through the Options window and through client keybinds. Some of these are normal UI options, and some are direct hotkeys for older Anemone behavior.

After logging in, open **Options** and check the client-specific settings. This is where you can toggle things like the session bar, overlays, camera settings, alarms, name display, health bars, toolbars, screenshot behavior, and other client features.

## Multi-client

lionClient supports running several sessions in one client window. This is useful if you play more than one account.

This does not bypass the game rule of one character per account. If you want multiple characters online at once, log in with different accounts.

The session bar is shown at the top of the screen by default. If it is disabled, turn it back on here:

```text
Options -> Show session bar (multi-client)
```

To open another session:

1. Log in to the first account normally.
2. Click the green `+` button on the session bar.
3. A second login screen will open.
4. Log in with a different account.
5. Use the session bar to switch between logged-in accounts.

You can also open a new session with either of these keybinds:

```text
Alt+Insert
Ctrl+S
```

Session controls:

| Action              | How to do it                                               |
| ------------------- | ---------------------------------------------------------- |
| Open another login  | Click the green `+`, press `Alt+Insert`, or press `Ctrl+S` |
| Switch to a session | Left-click that session's avatar                           |
| Cycle sessions      | Press `Alt+Page Up` or `Alt+Page Down`                     |
| Close a session     | Right-click that session's avatar                          |

Closing a session from the bar sends a real logout to the server. It is meant to disconnect cleanly instead of leaving the character link-dead.

## Keybinds

### Vision and overlays

These keybinds control visibility, screen overlays, and debug information.

| Key      | Action                             |
| -------- | ---------------------------------- |
| `Ctrl+X` | Toggle X-ray                       |
| `Ctrl+N` | Toggle nightvision                 |
| `Ctrl+G` | Toggle tile grid                   |
| `Ctrl+H` | Hide or show selected object types |
| `Ctrl+F` | Toggle FPS counter                 |
| `Ctrl+D` | Toggle debug text overlay          |

The object hiding option is useful for walls, idols, supports, bushes, and other objects that can block the view.

### Windows and camera

These keybinds open common windows or control the camera.

| Key      | Action                    |
| -------- | ------------------------- |
| `Ctrl+B` | Toggle Kin / Buddy window |
| `Ctrl+T` | Toggle Character window   |
| `Home`   | Reset the camera          |
| `End`    | Take a screenshot         |

Screenshots are saved here:

```text
screenshots/
```

### Movement and combat

These keybinds control movement speed and combat targeting.

| Key     | Action                              |
| ------- | ----------------------------------- |
| `Alt+Q` | Set speed to crawl                  |
| `Alt+W` | Set speed to walk                   |
| `Alt+E` | Set speed to run                    |
| `Alt+R` | Set speed to sprint                 |
| `Up`    | Cycle to the previous combat target |
| `Down`  | Cycle to the next combat target     |
| `Alt+A` | Toggle auto-aggro                   |

Auto-aggro requires Criminal Acts to be enabled in-game.

### Automation and utility

These keybinds control small automation features and client utility actions.

| Key       | Action                                         |
| --------- | ---------------------------------------------- |
| `Ctrl+A`  | Toggle auto-drinker                            |
| `Ctrl+M`  | Toggle mining safety                           |
| `Alt+C`   | Mute chat                                      |
| `Alt+S`   | Clean up 1 item from the hovered container     |
| `Shift+S` | Clean up 1000 items from the hovered container |
| `:`       | Open the command console                       |

Auto-drinker refills stamina automatically when configured. Mining safety is meant to stop unsafe mining before it causes a cave-in.

### Groovy scripting

lionClient includes Groovy scripting support through the old maid scripting system.

Scripts can be bound to function keys in:

```text
maid.conf
```

Once configured, use these keybinds:

| Key                       | Action                                    |
| ------------------------- | ----------------------------------------- |
| `Shift+F1` to `Shift+F12` | Run the script bound to that function key |
| `Shift+Esc`               | Stop the currently running script         |

## Features

### Multi-client and session management

The client can run several logged-in accounts at once through the session bar. Each session has its own avatar on the bar, and you can switch between them without launching separate client windows.

The session system was rewritten around a proper session manager. That means session switching, rendering, logout, and disconnect behavior are handled as real client state instead of being hacked around old single-session assumptions.

### Vision, overlays, and information display

lionClient includes the usual custom-client visibility tools, including X-ray, nightvision, tile grid, view distance changes, object hiding, FPS display, and debug overlays.

It also includes information overlays for normal play. This includes the FEP bar, object health bars, item quality, container amount bars, liquid bars, dowsing direction, player names, and kin names. These are meant to reduce the amount of clicking and guessing needed during normal gameplay.

### Alarms and awareness

The client can play alerts when players or animals come into view. This can apply to known and unknown characters, depending on your settings.

The goal is not to replace paying attention. It is there so the client can warn you when something important appears on screen while you are doing repetitive tasks.

### Movement, camera, and combat

Movement speed can be changed directly with keybinds for crawl, walk, run, and sprint. The camera has several modes from older custom clients, including Predictor, Borderizer, Fixator, Pan-O-Rama, and Freestyle.

Combat support includes target highlighting, target cycling, and auto-aggro. Auto-aggro still depends on the game's Criminal Acts setting.

### Automation and repetitive actions

lionClient keeps several older automation features, including auto-hearth, auto-drinker, mining safety, run-on-flask, autosliders, and bulk item cleanup.

These features are there for repetitive client-side actions. They do not remove the need to understand what the game is doing, especially with mining safety and anything involving stamina or combat.

### Map, pathfinding, and navigation

The minimap is enhanced, and the client can display movement paths for yourself and for other characters.

World-map geolocation is included and matches local map data against the live Ferine Legacy map:
https://ferine-world.ru/legacy_map/

The geolocation uses a 3x3 neighbour-consensus match instead of trusting a single matching tile. This makes false matches much less likely because the surrounding map area has to agree before the client accepts the location.

The client also includes pathfinding and a targeting system.

### Scripting, console, and interface tools

Groovy scripting is supported through the maid scripting system. Scripts can be bound to `Shift+F1` through `Shift+F12`, and the running script can be stopped with `Shift+Esc`.

The client also includes an in-client command console, F-key toolbars, digit toolbars, numpad toolbars, mouse-wheel zoom, fullscreen support, screenshots, smileys, and chat timestamps.

## Client internals, stability, and account handling

lionClient is not just the old client repacked with a new README. The backend work matters because a lot of old Haven client problems come from state being handled loosely across rendering, sessions, resources, and logout.

The multi-client backend is built around a real session manager. Each session is tracked as its own client state, and session switching is handled directly instead of relying on fragile old assumptions. This is what fixes the old crash-on-render behavior and the logout hangs that could happen when the client was forced into multiple sessions.

Disconnects are also handled more cleanly. When you close a session from the session bar, the client sends a real logout to the server instead of just dropping the connection and leaving the character link-dead.

The launcher is also part of the modernization work. It gives the project one normal entry point across Windows, Linux, and macOS, while still allowing helper scripts for people who prefer them. The project builds in CI, runs tests, and produces release artifacts instead of relying on local machine setup and manual packaging.

Account handling is kept local. Passwords are not stored in this repository, and they are not stored in release artifacts. The client stores your username and login token through the operating system's Java Preferences store on your own machine. The plaintext password is not written to disk.

Runtime files are ignored by git, including:

```text
haven.conf
map/
screenshots/
```

## Build from source

You need:

* JDK 21 or newer
* Apache Ant

JDK 25 is recommended if you want to match the current development setup.

On macOS, you can select JDK 25 like this:

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
```

Build the client jar:

```sh
ant jars
```

Output:

```text
build/maid.jar
```

Build the launcher:

```sh
ant launcher
```

Output:

```text
build/lionclient-launcher.jar
```

Run tests:

```sh
ant test
```

Build if needed and launch:

```sh
./run.sh
```

Game resources are fetched from the Haven & Hearth resource server on first run.
`haven-res.jar` is downloaded during the build. It is not redistributed in this repository.

## Credits

lionClient is based on years of open-source Haven & Hearth client work.

* **Anemone**, by [romovs](https://github.com/romovs/anemone). This is the client lionClient is based on.
* **Ender's client**, by [EnderWiggin](https://github.com/EnderWiggin/Haven-and-Hearth-client-modified-by-Ender).
* **Groovy Maid**, the scripting system used by the client.
* Autodrink, safe mining, and autosliders from **Xcom's client**, by [X-com](https://github.com/X-com/Haven-and-Hearth-client-modified-by-Ender/tree/Ender-Edited).
* The original **Haven & Hearth client**, copyright 2009 Fredrik Tolf and Björn Johannessen, released under LGPL-3.0.
* [JogAmp / JOGL](https://jogamp.org/)
* [Apache Groovy](https://groovy.apache.org/)
* [ASM](https://asm.ow2.io/)
* [ANTLR](https://www.antlr.org/)
* [JOrbis / JOgg](http://www.jcraft.com/jorbis/)

*Haven & Hearth* is a trademark of Seatribe.
lionClient is an independent, unofficial project.

## License

Licensed under the **GNU Lesser General Public License v3.0**, with some portions under GPL-3.0.
This follows the upstream Haven & Hearth client licensing.

See:

* [`COPYING`](COPYING)
* [`doc/LGPL-3`](doc/LGPL-3)
* [`doc/GPL-3`](doc/GPL-3)
