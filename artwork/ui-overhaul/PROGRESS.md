# UI overhaul progress

Shared state for any agent working on the overhaul. Read this, `AGENTS.md`, `CONTRIBUTING.md` and `HANDOFF.md` before starting. Update this file (status, branch, PR, known issues, next step) before you stop, and push it.

## Working rules

- Joe has delegated the whole overhaul. Work autonomously through the HANDOFF build order; no need to wait for a plan OK. Push step branches, open PRs into `ui-overhaul` on `jwakey/BetterOpenRocket`, and merge them once tests pass.
- Never push to or open PRs against `openrocket/openrocket` (the `upstream` remote's push URL is disabled on purpose). Never commit to `unstable`.
- One branch per step: `ui/NN-short-name` off `ui-overhaul`. Atomic commits as `CONTRIBUTING.md` describes.
- Stay in Swing. Use the existing undo, `UnitSelector`/`UnitGroup`, `SwingPreferences`, `UITheme`, and `l10n/messages.properties` for every string.
- Mockup numbers are sample data; never hard-code them.
- No `.ork` format or simulation changes unless the step says so. Step 6 (launch sites) may touch `.ork`: pick the least invasive storage and explain it in the PR.
- No em dashes in UI text, docs or commit messages.
- Keep the old path behind a preference until the new one is complete.
- PR body: # Description, # Testing (exact commands and results), # Contributor declaration (leave unticked for Joe), # AI assistance (name the model).

## Build and test (Windows, repo root)

- `gradlew.bat run` launches the app.
- Run `gradlew.bat core:test` and `gradlew.bat swing:test` one after the other, not `gradlew.bat test`. In a combined run, the core and swing suites run in parallel, and `PhotoStudioGoldenTest` (live OpenGL) times out after 90 s and can leave a hung test worker. On its own it passes.
- Add `-Dopenrocket.test.excludeLiveOpenGl=true` to skip live OpenGL tests.
- Swing tests that build config panels need `ComponentPresetDao` and `WatchService` bound; see `ComponentInspectorPanelTest`.
- Translators are captured in static fields when a class loads, and swing tests share one JVM, so assert on l10n keys or behaviour rather than English text.

## Handoff (updated 2026-12-02, read this first)

### Faster way of working (approved by Joe on 2026-12-02)

- One full test run per stack of branches, with targeted tests per branch. Skip `core:test` when no code under `core/src/main/java` changed.
- One PR per HANDOFF step with atomic commits, not one PR per sub-step. Check in the app at the end of a step.
- Keep coding while tests run. Subagents on independent steps in their own worktrees are allowed.
- Do not run core tests in parallel forks: some core test classes (for example `FinBodyInterferenceTest`) build a `Rocket` before any test sets up the Guice injector, which poisons `FlightConfiguration` for the whole JVM. In one JVM this only works because those classes happen to run late. Gradle runs previously failed classes first, so after any core failure run `gradlew.bat core:cleanTest core:test` to reset the order.

### 3c merged

PR [#11](https://github.com/jwakey/BetterOpenRocket/pull/11) merged as `e87bda163`. The final Windows core log recorded 1,763 passing tests. The prior handoff recorded 543 passing Swing tests with live OpenGL excluded and a successful app check on the simple model rocket.

### Steps 4 and 5 merged

Step 4 merged in [#12](https://github.com/jwakey/BetterOpenRocket/pull/12) as `bd975e767`. The inspector width, fit-zoom drag and aft insertion fixes passed their targeted checks. The full Windows Swing run passed 573 tests including live OpenGL, with one font test skipped. In the app a drag changed fin height from 3 to 4.44 cm, one Undo restored it, and the aft insert point added and selected a body tube.

Step 5 merged in [#13](https://github.com/jwakey/BetterOpenRocket/pull/13) as `2bfd641e6`. Twenty-one targeted tests passed. The Windows app check dragged a launch lug onto the body tube and used Ctrl+K to find fins, inspect compatibility alternatives and select the existing fin set.

### Flights workspace, analysis and recovery

Steps 6 through 9 are on the integration branch. The Flights matrix fills the design window and restores the drawing and inspector on exit. The Windows app check verified a configuration's apogee against its stored simulation, assigned a named launch site, and switched to the simulations tab. Site names use an optional simulation XML element. The matrix applies shared site changes to the selected simulation and flights assigned to that name. Other variants of the same configuration keep their conditions.

The motor catalogue docks beside the matrix. The Windows check added a sixth configuration with its own motor and launch settings. The Comparison tab overlaid the installed and selected catalogue thrust curves and plotted five completed flights by rail exit speed and apogee. The two Step 7 forecast requirements (flying the candidates automatically, and filtering and counting them by the flight limits) were delivered later by the docked picker in PR #22.

The Windows flight-analysis check opened a saved run from the simulations table and the matrix, froze a snapshot, stepped to an event, scrubbed the linked plots, added a variable and unpinned a run. The stacked plots use the primary flight branch. In the Monte Carlo results window, drawing a polygon around four of eight landings reported 50.0%. The apogee histogram, percentile table, cancellation and clearing were checked. Field boundaries last for the open design session.

### Playback and final verification

Playback merged in [#18](https://github.com/jwakey/BetterOpenRocket/pull/18). Windows app checks exercised single-stage and two-stage recordings, linked scrubbing, event stepping, camera keyframes and all three rendering styles. The final check passed after correcting the end-of-stage readout and preserving the playback framing on resize.

The final core Java and tests passed all 1,765 tests with `gradlew.bat core:cleanTest core:test`. The full Windows Swing run included live OpenGL and passed 594 of 596 cases, skipped one platform font case and failed one outdated motor-picker test fixture. The corrected fixture passed with the playback and analysis tests in an 11-test focused rerun. The final playback display adjustments were checked in the app. Linux and macOS interaction remain unverified. The main BetterOpenRocket checkout is on `ui-overhaul`. The Step 7 forecast requirements were closed later by PR #22.

### Visual pass against the mockup boards

Joe judged the merged steps against `mockups/png` and found the look missing, so each board got a visual pass. Each pass was compared side by side with its board using the snapshot harness (`gradlew.bat swing:snapshot "-Pork=<file>" "-Pout=<dir>" "-Pworkspaces=design,flight,configurations,site,picker,command"`, plus `-Pselect=<part name>` and `-Pdispersion=<runs>`).

- Boards 1 and 2 (Design, Flight): PR [#19](https://github.com/jwakey/BetterOpenRocket/pull/19).
- Board 4 (Configurations): PR [#20](https://github.com/jwakey/BetterOpenRocket/pull/20).
- Board 5 (Site and dispersion): PR [#21](https://github.com/jwakey/BetterOpenRocket/pull/21).
- Board 3 (Motor picker): PR [#22](https://github.com/jwakey/BetterOpenRocket/pull/22). Motor cells open the picker docked in the Configurations workspace. It flies up to 60 candidates on copies of the rocket at the configuration's site, and counts and hides the ones that break the flight limits. This closes the two Step 7 forecast requirements.
- Board 6 (Command bar): PR [#23](https://github.com/jwakey/BetterOpenRocket/pull/23).
- Board 7 (3D playback): not restyled. Step 10 is on the backburner at Joe's request, and the snapshot harness cannot render live OpenGL.

Known gaps against the boards:

- Flight: event labels can overlap, and the board's cursor value chips, run visibility checkboxes, Export CSV and pitch/yaw view are missing.
- Site: no forecast, satellite map, KML export or wind profile chart.
- Picker: no delay scale graphic under the delay choices. Some catalogue entries appear twice under different designations.
- Command bar: the board's per-part actions ("Actions on fin set") are not there; the bar lists menu commands.

### Notes for whoever continues

- `Simulation.duplicateSimulation(rocket)` keeps the document as a listener, so running the copy marks the design as changed and fires events from the worker. Use `duplicateForIndependentSimulation()` for background runs.
- Taller fins can lower the margin when the fins are heavy; test against calculators, not assumed signs.
- App checks on Windows: copy an example .ork to a path without spaces and run `gradlew.bat run --args=<path>`. Helper scripts `tools\shot.ps1` and `tools\ui.ps1` are in `C:\Users\the_w\AppData\Local\Temp\claude\f30da7af1dcedc8f\64f08094-748b-4c62-a019-b8b84820e206\scratchpad`, if that folder still exists. `ui.ps1 -Actions "click:x,y;dclick:x,y;wheel:x,y,n;down:x,y;move:x,y;up;keys:...;wait:s;shot:path" -TitleMatch <title>`; coordinates are window-relative.
- `BetterOpenRocket` is the main checkout. The merged step worktrees are BOR-02d and BOR-03 through BOR-10. The shipped Step 7 branch is `ui/07-catalogue-dock`. `BOR-progress` is used for the handoff. Check `git worktree list` for current branch locations.

## Status

| Step | Branch | PR | Status |
|---|---|---|---|
| 1a Docked inspector | `ui/01a-docked-inspector` | #1 | Merged. Pref "Edit components in a panel docked in the main window" (on by default) keeps the old dialog available. |
| 1b Sections, placement sentence, computed values | `ui/01b-inspector-sections` | [#2](https://github.com/jwakey/BetterOpenRocket/pull/2) | Merged as `69039eec9`. |
| 1c Multi-select mixed state (#2190) | `ui/01c-mixed-selection` | [#3](https://github.com/jwakey/BetterOpenRocket/pull/3) | Merged as `18d4ab116`. |
| 2a Flight results strip | `ui/02a-flight-results` | [#4](https://github.com/jwakey/BetterOpenRocket/pull/4) | Merged as `5a48d3ddb`. Enable the strip in General preferences and open a new design window. |
| 2b Flight changes and edit history | `ui/02b-edit-history` | [#5](https://github.com/jwakey/BetterOpenRocket/pull/5) | Merged as `4a005a5a9`. |
| 2c Stability range, drift, ejection delay | `ui/02c-strip-range-drift-delay` | [#6](https://github.com/jwakey/BetterOpenRocket/pull/6) | Merged. |
| 2d User limits and warning chips | `ui/02d-flight-limits` | [#7](https://github.com/jwakey/BetterOpenRocket/pull/7) | Merged. Limits are in Preferences, Warnings. |
| 2e Strip replaces the painted overlay | `ui/02e-strip-replaces-overlay` | [#8](https://github.com/jwakey/BetterOpenRocket/pull/8) | Merged. Step 2 complete. |
| 3a Contribution strip | `ui/03a-contribution-strip` | [#9](https://github.com/jwakey/BetterOpenRocket/pull/9) | Merged. |
| 3b "What this part does to the flight" | `ui/03b-part-effect` | [#10](https://github.com/jwakey/BetterOpenRocket/pull/10) | Merged. |
| 3c Sensitivity per +1 mm | `ui/03c-sensitivity` (pushed) | [#11](https://github.com/jwakey/BetterOpenRocket/pull/11) | Merged as `e87bda163`. |
| 4 Direct manipulation | `ui/04a-drag-handles` | [#12](https://github.com/jwakey/BetterOpenRocket/pull/12) | Merged. |
| 5 Command bar | `ui/05-command-bar` | [#13](https://github.com/jwakey/BetterOpenRocket/pull/13) | Merged. |
| 6 Configuration matrix | `ui/06-configuration-matrix` | [#16](https://github.com/jwakey/BetterOpenRocket/pull/16) | Merged as `44d07021c`. |
| 7 Motor picker | `ui/07-catalogue-dock` | [#17](https://github.com/jwakey/BetterOpenRocket/pull/17) | Dock, curves and saved-flight comparisons merged as `7d921bbe3`. Candidate forecasts and limit filters followed in #22. |
| 8 Flight analysis | `ui/08-flight-analysis` | [#14](https://github.com/jwakey/BetterOpenRocket/pull/14) | Merged as `b5f6d65b3`. |
| 9 Site and dispersion | `ui/09-site-dispersion` | [#15](https://github.com/jwakey/BetterOpenRocket/pull/15) | Merged as `67a406fcc`. |
| 10 Flight playback | `ui/10-flight-playback` | [#18](https://github.com/jwakey/BetterOpenRocket/pull/18) | Merged as `f9dbed13b`. |

### 1b implementation and verification

Delivered in PR #2:
- `RocketComponentConfig.showTabsAsSections()` converts tabs into collapsible sections and saves their expanded state per title. The Override tab is titled "Mass and overrides". Placement gets its own section after the first, including on parallel stages where its controls previously lived in the second tab.
- Computed mass and CG labels ("Computed: %s") beside the overrides, refreshed in `updateFields()`.
- `PlacementPanel.useSentenceForm()`: sentence ("The top of Fins is 5 mm aft of the bottom of Body tube."), offset, "Measured from" combo, and station from the tip via `getAxialOffset(AxialMethod.ABSOLUTE)`. Extra rows that panels add into the placement panel (fin rotation, packed length and so on) are kept with their original MigLayout constraints.
- `ComponentInspectorPanel` calls `showTabsAsSections()`; tab memory removed.
- New tests in `ComponentInspectorPanelTest`: sections and placement order, expanded state remembered, sentence key follows the component, fin rotation kept, computed labels shown.

Windows verification on December 2: all ten inspector tests pass, including changing the placement reference through its dropdown, remembering a collapsed section, and placing the parallel-stage controls after Separation. Rendered 22 component types in a 360 by 700 Swing test window. Wide forms use horizontal scrolling. These snapshots cover the inspector in a test window. Full-workspace interaction on Linux and macOS remains unverified.

`gradlew.bat core:test` passed 1,763 tests. The first full Swing run timed out in Photo Studio's transparent-background test during window disposal. The seven Photo Studio golden tests passed together in a fresh JVM. On the final code, the remaining Swing suite with only that class excluded passed 539 tests and skipped one platform-specific font metrics case. Together the two runs passed 546 Swing tests.

### 1c implementation and verification

Decimal spinners compare the selected components in the active display unit and show the localized Mixed label when the displayed values differ. Mixed enum dropdowns start blank. Choosing a value applies it to the selection, including when the lead component already has that value. Integer controls, including fin count, retain their existing numeric display.

Different fin shapes share controls for count, cant, thickness, cross section, placement, rotation, materials, fillets and fin tabs. The elliptical editor adds its own shape dimensions. Inspector tests cover invalid input, a shared length edit with undo and redo, and unifying different fin cross sections with undo.

Windows verification passed 1,763 core tests and 548 Swing tests across runs. One platform-specific font test skipped. The combined Swing run stalled in live graphics, and the per-class retry timed out during render-window cleanup. The two remaining MSAA cases passed individually in fresh JVMs.

### 2a implementation and verification

The optional row under the drawing shows the selected configuration, simulation status, apogee, rail exit speed, maximum speed, maximum Mach, maximum acceleration, optimum delay and landing speed. The original overlay remains available while Step 2 is in progress.

Windows checks passed 1,763 core tests and 529 Swing tests. Live OpenGL tests were excluded and one platform-specific font test skipped. A rendered-design check verified the strip against a completed background simulation, a new result after a tube length edit, and clearing the result on switching to a motorless configuration.

### 2b implementation and verification

The strip shows static stability in calibers and signed changes for all eight displayed metrics. Edit history lists the observed design edits in the current window with their configuration, stability change and apogee change. It groups edits at the document's undo boundaries and updates an open history table as results arrive. A missing baseline displays as unavailable. Switching configurations starts a fresh comparison and keeps the history rows.

On Windows, `gradlew.bat core:test` passed 1,763 tests. The final `gradlew.bat -Dopenrocket.test.excludeLiveOpenGl=true swing:test` run passed 531 tests, skipped one platform-specific font test and excluded live OpenGL tests. A full-workspace check lengthened the Estes Alpha III body tube, verified the apogee difference against both background results, opened the named edit in history and switched to a motorless configuration. Linux and macOS interaction remain unverified.

## Local leftovers on Joe's machine (not needed by other agents)

- `BOR-01b` cannot be removed by git because of long file names; delete the folder, then run `git worktree prune`. The other worktrees are listed in the handoff above.
