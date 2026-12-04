# BetterOpenRocket

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)
[![Download](https://img.shields.io/badge/download-latest%20build-1d5fc7)](https://github.com/jwakey/BetterOpenRocket/releases/latest)
[![Built on OpenRocket](https://img.shields.io/badge/built%20on-OpenRocket-16191d)](https://github.com/openrocket/openrocket)

A redesigned desktop interface for [OpenRocket](https://github.com/openrocket/openrocket). Same simulator, same `.ork` files, new window. Not an official OpenRocket release.

![The Design workspace](.github/screenshots/design.png)

## Download

Get the installer for Windows, macOS or Linux from the [latest release](https://github.com/jwakey/BetterOpenRocket/releases/latest). Java is included. The installers are not signed yet, so confirm the first launch (Windows: **More info > Run anyway**; Mac: **System Settings > Privacy & Security > Open Anyway**). A plain `.jar` is also attached (needs Java 17+).

It installs alongside OpenRocket and tells you at startup when a new release is out.

## What is new

- **Design:** live apogee, stability and rail exit results after every edit, a docked inspector, drag handles, and per-part mass, CP and drag strips.
- **Command bar (Ctrl+K):** insert parts, find components or run any command.
- **Flight:** stacked plots on one time axis, pinned runs, and 3D playback with multiple cameras, stage separation and parachutes.
- **Configurations:** every motor and recovery setup in one table, with RSO flight cards and CSV export.
- **Motor picker:** flies each candidate motor on your rocket and compares the results.
- **Site:** launch site picker (Only SRA for rich now), NOAA forecast, satellite imagery, and Monte Carlo landing dispersion on a map or in 3D.

The classic OpenRocket window is still available under **Preferences > General**.

## Build

```
git clone https://github.com/jwakey/BetterOpenRocket.git
cd BetterOpenRocket
./gradlew run        # .\gradlew.bat run on Windows
```

Tests: `gradlew core:test` then `gradlew swing:test`. Add `-Dopenrocket.test.excludeLiveOpenGl=true` to skip OpenGL tests.

## Status

Work in progress, tested mainly on Windows. [Report a problem](https://github.com/jwakey/BetterOpenRocket/issues).

## Credits and license

Built on [OpenRocket](https://openrocket.info/), created by Sampo Niskanen and maintained by the OpenRocket team and [contributors](https://github.com/openrocket/openrocket/graphs/contributors). Redesign by [jwakey](https://github.com/jwakey). No telemetry.

GPL v3, see [LICENSE.TXT](LICENSE.TXT).
