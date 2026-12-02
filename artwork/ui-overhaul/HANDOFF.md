# OpenRocket UI overhaul: implementation brief

This folder is a design handoff for a coding agent working in a fork of `openrocket/openrocket`. It describes a redesign of the Swing desktop app's rocket-building and simulation interface. The physics stays as it is. The work is re-plumbing existing engine features into one live workspace.

Baseline: upstream commit `5496188` (28 Nov 2026, 26.11 beta line). If your checkout is newer, re-check every class reference below before relying on it.

## What is in this folder

| Path | What it is |
|---|---|
| `HANDOFF.md` | This brief. The source of truth for scope and order. |
| `START-PROMPT.md` | The prompt the human pastes into the coding agent. |
| `mockups/png/` | Rendered screens, one per area. Look at these first. |
| `mockups/html/` | Same screens as plain HTML. Open in a browser; read the markup for exact labels, layout, and values. |
| `mockups/source/` | Original `.dc.html` design-canvas sources (need the canvas runtime; use `html/` instead for viewing). |
| `sample-data/flight-series-sample.json` | The sample flight used in the mockups: `[t, altitude m, speed m/s, accel G, thrust N, Mach]` per row, for runs J350W, J415W, J350W_gust and J350W_calm. |

**Every number in the mockups is sample data** from a quick point-mass sim, chosen to keep the screens consistent. Do not hard-code any of it, and do not treat it as expected OpenRocket output. Real values must come from OpenRocket's own calculations.

The mockups use web fonts and a hex palette. In the app, use the existing Swing look and feel, `UITheme` (light and dark), and existing fonts. Match layout, information, and behaviour, not pixels.

## Environment

- JDK 17 (OpenRocket targets Java 17). The Gradle wrapper is in the repo; on Windows use `gradlew.bat`.
- The component database is a git submodule: run `git submodule update --init --recursive` after cloning.
- Run the app: `gradlew.bat run` (Windows) or `./gradlew run`.
- Tests: `gradlew.bat test`, or `gradlew.bat core:test` / `gradlew.bat swing:test`. Skip tests that need a live OpenGL context with `-Dopenrocket.test.excludeLiveOpenGl=true`.
- See `docs/source/dev_guide/development_setup.rst` and `testing_and_debugging.rst` for details.

## Rules that apply to everything

1. Read `AGENTS.md` and `CONTRIBUTING.md` in the repo root before writing code, and follow them. They take precedence over this brief where they conflict. Key points: one concrete problem per PR, follow existing patterns, no speculative abstractions or new dependencies without saying why, test on behaviour, and report only checks you actually ran.
2. Upstream asks that broad changes be discussed with maintainers before implementation. All work happens in the fork `jwakey/BetterOpenRocket`. The `ui-overhaul` branch is the integration branch; each step below gets its own branch off `ui-overhaul` (for example `ui/01-docked-inspector`) and a PR back into `ui-overhaul` on the fork. Never open PRs against `openrocket/openrocket` and never commit to `unstable`; the human will decide whether and how to propose anything upstream.
3. Stay in Swing. Use MigLayout and the existing component, unit, and preference infrastructure: `UnitSelector` and `UnitGroup` for every number with a unit, `SwingPreferences` for persisted settings, and `core/src/main/resources/l10n/messages.properties` for every user-visible string (no hard-coded English).
4. Every model edit goes through the existing undo system (`OpenRocketDocument.startUndo` / `stopUndo` / `addUndoPosition`). No OK/Cancel buffers.
5. Do not change the `.ork` file format, the simulation math, or `core` behaviour unless a step explicitly says so. If a step seems to need it, stop and explain why.
6. Colour: follow AGENTS.md (colour-vision-safe, vary lightness, never colour alone; always pair with labels or numbers). Keep the mockups' meaning: CG and CP have consistent distinct colours everywhere; warnings use one amber treatment and errors one red treatment.
7. Must work on Linux, macOS, and Windows, at 1366×768 and up. Panels must collapse or scroll rather than overlap (open issue #2789).
8. Each step must leave the app shippable. Keep the old path behind a preference until the new one is complete, then remove it in a separate PR.
9. Tag any test that needs a live OpenGL context with `@Tag("requires-live-opengl")`.

## Today's code, mapped to the change

| Area | Today (where it lives) | Change |
|---|---|---|
| Main window | `gui/main/BasicFrame.java`: `JTabbedPane` with Rocket design, Motors & Configuration, and Flight simulations, above `RocketPanel` in a vertical `JSplitPane`. | One workspace: outline left, drawing centre, inspector right, live flight strip under the drawing. Top nav only rearranges panels. |
| Editing parts | `gui/configdialog/ComponentConfigDialog.java` (singleton `JDialog`, panel found by reflection) hosting `RocketComponentConfig` subclasses (each a `JPanel` with its own tabs). | Docked inspector hosting the same panels. Live edits on the undo stack. |
| Adding parts | `gui/main/ComponentAddButtons.java` (21 buttons, greyed with no reason). Rules are in each component's `isCompatible()`. | Short "add to selection" list plus a command bar that lists disallowed parts with the reason. |
| Drawing | `gui/scalefigure/RocketPanel.java`, `RocketFigure.java`; select-only clicks; calipers in `scalefigure/caliper/CaliperManager.java` have snapping. | Drag handles, snap guides, live dimensions, ghost of previous shape. |
| Live results | `gui/figureelements/RocketInfo.java` paints text from `RocketPanel`'s `BackgroundSimulationWorker`. | Real-component flight strip with deltas since last edit, limits, sparkline, clickable warnings, edit history. |
| Physics breakdown | `dialogs/componentanalysis/ComponentAnalysisDialog.java`; data from `AerodynamicCalculator.getForceAnalysis(...)`. | Contribution strip under the drawing plus a "what this part does" inspector section. |
| Motors | `main/flightconfigpanel/MotorConfigurationPanel.java`; `dialogs/motor/MotorChooserDialog.java` (application modal). | Docked picker that simulates each candidate on this rocket. |
| Simulations | `gui/main/SimulationPanel.java`; `simulation/SimulationConfigDialog.java` (document modal, 5 tabs); `main/FlightConfigurationPanel.java`. | Configuration matrix: one row per flight with live results and checks. |
| Plots | `gui/plot/PlotDialog.java` (document modal, one sim). Issues #1485, #2153, #3127. | Non-modal linked plots, shared time axis, scrubber, multi-run overlay. |
| Site and Monte Carlo | Launch conditions inside each sim's dialog; `simulation/LandingDispersionDialog.java` (application modal). Issue #2737. | Named launch sites shared across configurations; dispersion map with field boundary. |
| 3D playback | Unwired: `figure3d/animation/FlightPoseProvider.java`, `PlaybackClock.java`, `SceneObject.setPoseProvider`, flame and smoke particles. | 3D flight playback view with technical overlays. |

## Build order

Do these in order. Each step lists the screens it implements and what "done" means. Write a short plan for a step and wait for the human's OK before coding it.

### Step 1: Docked inspector
Screens: `01-design-workspace.png` (right column).

- Host the existing `RocketComponentConfig` panels in a docked side panel instead of `ComponentConfigDialog`. Selecting a part in the tree or drawing shows it there.
- Remove OK/Cancel. Edits apply live and are undoable.
- Flatten each panel's tabs into collapsible sections in one scroll (Shape, Placement, Tabs/fillets/material, Mass and overrides, Appearance, Comment). Show each override toggle beside the value it overrides. Show derived values (sweep angle, computed mass) read-only beside inputs.
- Placement section: sentence form ("Trailing edge flush with bottom of Lower airframe, offset 0.0 mm") plus the absolute station from the nose tip, using the existing `AxialMethod`.
- Multi-select: show fields shared by the selection with a "mixed" state (issue #2190).

Done when every component type edits fully in the dock, undo/redo works for every field, the old dialog can be enabled by preference, and existing tests pass.

### Step 2: Live flight strip and edit history
Screens: `01-design-workspace.png` (bottom).

- Replace `RocketInfo`'s painted text with Swing components fed by the existing `BackgroundSimulationWorker` result: apogee, stability (static plus min/max over flight), rail exit velocity, max speed / Mach / acceleration, ejection delay vs optimum, landing speed and drift.
- Keep the previous result and show each metric's delta since the last edit.
- User limits (min rail exit, stability band, max landing speed, waiver ceiling) stored in preferences; each metric shows its limit; warnings appear as clickable chips that select the related component or setting.
- Session history list: each undoable edit with its effect on stability and apogee.

Done when the strip updates after every edit without blocking the UI, deltas are correct, and nothing is lost from what `RocketInfo` showed.

### Step 3: Contribution strip and per-part effect
Screens: `01-design-workspace.png` (strip under the drawing, bottom of inspector).

- Under the side view, aligned to the same station axis: mass per length, CNα by component, drag share by component, with CG and CP lines. Data from `AerodynamicCalculator.getForceAnalysis` and the mass calculator, at the Mach/AoA shown in the drawing toolbar.
- Inspector section "What this part does to the flight": its CNα share, own CP, drag share, mass share.
- Sensitivity per +1 mm for the main dimensions (stability and apogee change), by finite difference on a background thread. Cancel and restart when the design changes.

Done when the strip is pixel-aligned with the drawing at every zoom, and values match the Component Analysis dialog for the same conditions.

### Step 4: Direct manipulation in the drawing
Screens: `01-design-workspace.png` (centre).

- Handles on editable vertices and edges (fin root/tip/sweep/height, tube lengths, nose length, component position). Hit-test with the existing screen-to-model transform.
- Snap guides to neighbouring edges, reusing the caliper snapping logic.
- Live dimension labels while dragging; dashed outline of the pre-drag shape; floating readout of the value and its effect on stability and apogee.
- One drag = one undo step.
- "+" insert points at joints; dragging a part type from the outline's add list onto the drawing places it at that station.

Done when drag edits round-trip exactly with typed values, snapping is predictable, and the side view stays responsive on large rockets.

### Step 5: Command bar
Screens: `06-command-bar.png`.

- Ctrl/Cmd+K opens a searchable list: insert parts into the selection, find components, run actions.
- For parts that can't go into the selection, show the reason from `isCompatible()` in plain language (for example, nose cones and transitions accept only freeform fins) and a one-click alternative.
- Replace `ComponentAddButtons` with a short "add to selection" list showing only valid parts.

### Step 6: Configuration matrix
Screens: `04-configurations.png`.

- Merge the Motors & Configuration tab and the simulations table: one row per flight configuration with motor per mount and delay, ignition, recovery triggers per device, stage settings, launch site, then results (rail exit, apogee, max Mach, stability range, landing speed and drift) and check chips.
- Each row's results re-run in the background when the design changes (issue #1005). Show running and stale state per row.
- Cells open small docked editors, not modal dialogs.
- Named launch sites stored in the document and shared by rows. This is the one place that may touch the `.ork` format; propose the storage approach before implementing.

### Step 7: Docked motor picker
Screens: `03-motor-picker.png`.

- Docked, non-modal. Filters read from the mount (diameter, length, allowed overhang) and the user's limits.
- For every candidate, run a background sim on this rocket and show rail exit, apogee, max Mach, min stability, and optimum delay. Show what each rule hid, with counts.
- Trade-space scatter (apogee vs rail exit) and thrust-curve overlay against the current motor.
- Apply to the current configuration or add a new one.

Done when 30+ candidates simulate without freezing the UI and results match a normal simulation of the same motor.

### Step 8: Flight analysis
Screens: `02-flight-analysis.png`.

- Non-modal plot panel. Stacked plots share one time axis; a scrubber reads every variable for every pinned run into a side table.
- Overlay several runs and frozen snapshots in one plot (issue #1485), distinguished by line style as well as colour.
- Event ribbon from flight events; step between events.
- Stability plot with the user's limit bands.
- Presets plus drag-a-variable-onto-a-plot; custom expressions remain available.

### Step 9: Site and dispersion
Screens: `05-site-and-dispersion.png`.

- Launch site editor: pad, wind by altitude, atmosphere.
- Monte Carlo inputs table, run count, and seed shown.
- Landing map with sigma ellipses, a user-drawn field boundary, and percentage inside it; apogee histogram; percentiles table.
- Forecast import (issue #2737) is optional and needs network access; propose it separately.

### Step 10: 3D flight playback
Screens: `07-3d-playback.png`.

- Wire `FlightPoseProvider` and `PlaybackClock` to the 3D view through `SceneObject.setPoseProvider`. Continuous rendering only while playing.
- Transport: play/pause, step between events, speed 0.1× to 20×, auto slow-motion near events. Scrubbing syncs with Step 8's scrubber.
- Cameras: pad, chase, onboard, ground tracker, orbit, free; keyframes on a timeline.
- Technical render style (default): outlined rocket, body axes, CG/CP, thrust/drag/normal/weight vectors (length ∝ √F, labelled with values), velocity vector, AoA inset with exaggeration labelled, trajectory coloured by Mach, perspective ground grid, field boundary, wind arrow. Shaded and Photo styles reuse the existing renderer and particles.
- Range-camera inset with Monte Carlo runs as faint trajectories and the landing ellipse.
- Readout: time, phase, altitude, speed, Mach, acceleration, thrust, mass, AoA, stability, pitch/heading/roll.
- Honesty about data: roll angle must be integrated from roll rate (only roll rate is stored). Descent after apogee comes from a 3-DOF stepper, so any canopy swing is a visual model and must be labelled as such on screen. The plume is drawn from thrust and labelled visual.
- Multi-stage flights: one scene object per stage branch after separation.
- Use a depth range that works from 0.1 m to tens of km (logarithmic depth or a dynamic near plane).
- Video export (MP4) is a separate, later PR.

## Out of scope

- Any browser or web version.
- Changes to aerodynamics, simulation steppers, or motor data.
- New third-party dependencies, unless a step can't be done without one; explain first.
