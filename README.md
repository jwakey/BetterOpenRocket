# BetterOpenRocket

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)
[![Download](https://img.shields.io/badge/download-latest%20build-1d5fc7)](https://github.com/jwakey/BetterOpenRocket/releases/latest)
[![Built on OpenRocket](https://img.shields.io/badge/built%20on-OpenRocket-16191d)](https://github.com/openrocket/openrocket)

**OpenRocket, but better**

BetterOpenRocket is a redesigned desktop interface for [OpenRocket](https://github.com/openrocket/openrocket), the free model rocket simulator. The simulator, the physics and the `.ork` files are the same. The window around them is new. Every edit re-flies the rocket, every number tells you whether it is safe, and the tools you used to dig for in dialogs sit in four workspaces: **Design**, **Flight**, **Configurations** and **Site and dispersion**.

![The Design workspace: parts outline, rocket drawing, docked inspector and live flight results](.github/screenshots/design.png)

> This is an independent project and not an official OpenRocket release. Your existing `.ork` files open unchanged, and saved files stay in the OpenRocket format.

---

## Download and run

Open the [latest release](https://github.com/jwakey/BetterOpenRocket/releases/latest) and download the installer for your computer. Java is included, so you do not need to install it.

| Computer | Download |
| --- | --- |
| Windows | `BetterOpenRocket-<version>-installer-Windows-x86_64.exe` (`-Windows-Arm64.exe` for ARM) |
| Mac with Apple silicon (M1 and later) | `BetterOpenRocket-<version>-installer-macOS-AppleSilicon.dmg` |
| Mac with Intel | `BetterOpenRocket-<version>-installer-macOS-Intel.dmg` |
| Linux | `BetterOpenRocket-<version>-installer-Linux-x86_64.sh` (`-Linux-Arm64.sh` for ARM) |

The installers are not code-signed yet, so your computer asks you to confirm the first time:

- **Windows:** if SmartScreen says "Windows protected your PC", choose **More info** and then **Run anyway**.
- **Mac:** if it says the app cannot be opened, open **System Settings > Privacy & Security** and choose **Open Anyway**.
- **Linux:** run the installer with `sh BetterOpenRocket-<version>-installer-Linux-x86_64.sh`.

BetterOpenRocket installs next to OpenRocket and does not replace it.

**Prefer a single file?** Each release also has `BetterOpenRocket-<version>.jar`. Install Java 17 or newer and run it with `java -jar BetterOpenRocket-<version>.jar`.

**Updates:** every improvement is published as a new numbered release. When one is out, the app tells you at startup and links to its download page. Run the new installer and it updates your installed copy; your preferences and designs carry over.

Prefer the old window? Turn off **Preferences > General > Main window with a workspace header** and open a new design window. The docked inspector, the flight results strip, the contribution strips and the docked motor picker each have their own switch in the preferences too.

---

## What is new

### Design: see the flight while you build

- **Live flight results under the drawing.** Apogee, stability, rail exit speed, max speed, ejection delay and landing speed are re-simulated after every edit, with the change since your last edit and a check against your own limits.
- **Edit in place.** The selected part's settings sit in a panel beside the drawing. Changes apply as you type, and Ctrl+Z undoes them. No OK and Cancel dialogs.
- **Drag to resize.** Grab a handle on the selected fins, tube or transition in the drawing and pull it to a new size.
- **Know what each part does.** Mass, normal force and drag contribution strips show where each part pulls the CG and CP. The inspector shows what one more millimetre of a dimension does to the flight.
- **An outline with stations and masses** for every part, and guidance on what can go inside what.

### Command bar: Ctrl+K for everything

![The command bar searching for fins with a nose cone selected](.github/screenshots/command.png)

Type to insert a part, find a component or run any menu command. When a part cannot go where you asked, the bar says why and offers the place it can go.

### Flight: every plot on one time axis

![The Flight workspace: linked plots, event table and the state at the scrub line](.github/screenshots/flight.png)

- Stacked plots share one time axis. Scrub with the mouse or step from event to event, and read every variable at that moment.
- Pin several runs to compare them on the same plots, and freeze a snapshot before you change the design.
- Presets for ascent, whole flight, stability, drag and roll. Drag any variable onto a plot to add it.
- **Watch in 3D** plays the flight back along its trajectory, with camera keyframes and three render styles.

### Configurations: every motor and recovery setup at once

![The Configurations workspace: one row per flight configuration with live results](.github/screenshots/configurations.png)

- One row per configuration with its motors, recovery events, launch site and live results, checked against your limits.
- **Flight card for RSO** prints what the range safety officer needs. Export everything to CSV.
- Results re-run when the design changes.

### Motor picker: fly every candidate on your rocket

![The motor picker: candidates flown on this rocket, trade space and thrust curves](.github/screenshots/picker.png)

Click a motor cell and the picker opens in place. It finds the motors that fit the mount, then **flies the closest ones on your rocket** at that configuration's launch site. You compare candidates by real apogee, rail exit speed, max Mach and stability, not just total impulse.

- Motors that break your limits are hidden and counted by rule, or shown greyed out.
- A trade-space chart of apogee against rail exit speed, and the thrust curve against your current motor.
- The change against your current motor, and how each ejection delay lines up with the best delay.
- Use the motor in this configuration, add it as a new configuration, or pin its flight to the plots.

### Site and dispersion: where will it land?

![The Site and dispersion workspace: launch site settings and a Monte Carlo landing map](.github/screenshots/site.png)

- Pad, wind by altitude and atmosphere in one place, shared by every configuration that uses the site.
- **Monte Carlo landing dispersion** with 1, 2 and 3 sigma ellipses, the mean landing point, the wind and range rings.
- Draw your field boundary and see what share of landings stay inside it.
- Apogee spread, percentiles for apogee, Mach, speed and landing distance, and an export of every run.

---

## Build from source

```
git clone https://github.com/jwakey/BetterOpenRocket.git
cd BetterOpenRocket
.\gradlew.bat run
```

That is for Windows PowerShell; in Command Prompt `gradlew run` also works. Use `./gradlew run` on macOS and Linux. In VS Code, press Ctrl+Shift+B and choose **OpenRocket: run**. The overhaul lives on the `ui-overhaul` branch, which is the default.

Run the tests with `.\gradlew.bat core:test` and then `.\gradlew.bat swing:test` (one after the other, not `.\gradlew.bat test`). Add `-Dopenrocket.test.excludeLiveOpenGl=true` to skip the tests that need OpenGL.

## Status

The redesign is a work in progress. The app has been checked on Windows; Linux and macOS should work but have not been tested. The Windows, macOS and Linux installers are built automatically for every release but have not yet been tried by hand on each system. Known gaps against the design mockups, such as weather forecasts on the Site workspace and per-part actions in the command bar, are listed in [`artwork/ui-overhaul/PROGRESS.md`](artwork/ui-overhaul/PROGRESS.md). The design brief and the mockups are in [`artwork/ui-overhaul`](artwork/ui-overhaul).

Found a problem? [Open an issue](https://github.com/jwakey/BetterOpenRocket/issues).

---

## Built on OpenRocket

Everything under the hood is [OpenRocket](https://openrocket.info/): the six-degree-of-freedom simulation, the component and motor databases, staging and clustering, RockSim and RASAero export, OBJ and SVG export, the 3D renderer and the translations. Documentation for the simulator itself is on [ReadTheDocs](https://openrocket.readthedocs.io/en/latest/).

OpenRocket was created by [Sampo Niskanen](https://github.com/plaa) and is maintained by the OpenRocket team, including [Sibo Van Gool](https://github.com/SiboVG), [Joe Pfeiffer](https://github.com/JoePfeiffer), [Daniel Williams](https://github.com/teyrana) and [Billy Olsen](https://github.com/wolsen), with many [contributors](https://github.com/openrocket/openrocket/graphs/contributors) and translators. See the [OpenRocket README](https://github.com/openrocket/openrocket#readme) for full credits.

Redesign by [jwakey](https://github.com/jwakey).

Like OpenRocket, BetterOpenRocket does not collect telemetry or upload rocket designs. It only goes online for things you ask for, such as motor database updates, and internet access can be turned off in the preferences.

## License

BetterOpenRocket is free software under the [GNU General Public License v3](LICENSE.TXT), the same license as OpenRocket.
