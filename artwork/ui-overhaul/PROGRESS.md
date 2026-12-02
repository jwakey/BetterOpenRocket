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

## Handoff (written 2026-12-02 by Claude Opus 5.5, read this first)

### Faster way of working (approved by Joe on 2026-12-02)

- One full test run per stack of branches, with targeted tests per branch. Skip `core:test` when no code under `core/src/main/java` changed.
- One PR per HANDOFF step with atomic commits, not one PR per sub-step. Check in the app at the end of a step.
- Keep coding while tests run. Subagents on independent steps in their own worktrees are allowed.
- Do not run core tests in parallel forks: some core test classes (for example `FinBodyInterferenceTest`) build a `Rocket` before any test sets up the Guice injector, which poisons `FlightConfiguration` for the whole JVM. In one JVM this only works because those classes happen to run late. Gradle runs previously failed classes first, so after any core failure run `gradlew.bat core:cleanTest core:test` to reset the order.

### 3c: open and merge the PR

- Worktree `C:\Users\the_w\Documents\BOR-03`, branch `ui/03c-sensitivity`, one commit `972b968eb` on top of 3b (already merged).
- `gradlew.bat swing:test "-Dopenrocket.test.excludeLiveOpenGl=true"`: 543 tests passed.
- `gradlew.bat core:cleanTest core:test` was still running at handoff. Log: `C:\Users\the_w\AppData\Local\Temp\claude\f30da7af1dcedc8f\64f08094-748b-4c62-a019-b8b84820e206\scratchpad\core-03c.log`. If it is gone or failed, rerun it in BOR-03.
- Draft PR body: `C:\Users\the_w\AppData\Local\Temp\claude\f30da7af1dcedc8f\64f08094-748b-4c62-a019-b8b84820e206\scratchpad\pr03c.md` (replace CORE_COUNT and SWING_COUNT). If that file is gone, write it from the commit message. Open the PR into `ui-overhaul` and merge it.

### Step 4: finish on `ui/04a-drag-handles`

Worktree `C:\Users\the_w\Documents\BOR-04`. Commits on top of 3c:
- `dc200ca79` 4a: `ShapeHandles` (scalefigure) draws handles on the selected part in the side and top views. Fin height, sweep, tip and root chord; tube, nose and transition length; tube diameter; dragging the part moves it (`AxialOffset`). Each handle's movement per meter is measured on a rocket copy, so handles that cannot follow the mouse are hidden. One `startUndo`/`stopUndo` per drag. The drag keeps the projection from the press. Values are rounded to a power of ten about one pixel in the length unit. Dashed ghost of the old shape and a value readout. Preference `SwingPreferences.isShapeHandlesEnabled` (General). `RocketFigure` gained `getFigureTransformation`, `modelToFigure`, `getFigureToModelTransform`, `getDrawnShapes`, `addOverlay`.
- `8aef9c5cf` 4b: snapping within 6 px to the caliper snap targets (`CaliperSnapRegistry`) of parts the drag does not move or reshape (found by probing a copy). Snapped values are not rounded; Alt drags freely. The readout shows stability and its change (`RocketPanel` calls `shapeHandles.setStability`).
- `0c1978344` 4c: `InsertPoints` draws "+" marks above body joints; clicking one offers a body tube, transition or bulkhead, inserted as one undo step and selected.
- Targeted tests pass: `ShapeHandlesTest` (5) and `InsertPointsTest` (3). Full suites not run yet.

Uncommitted in BOR-04, in progress at handoff:
1. Inspector width bug found in the app check. After a live edit (drag, or any external change), the fin set's General fields were pushed out of view to the right. Cause: wrapping `JTextArea`s (the placement sentence in `PlacementPanel`, the comment area in `RocketComponentConfig.commentTab`) prefer their unwrapped text width (about 2000 px), so `ComponentInspectorPanel.ScrollableHolder` stops tracking the viewport width and scrolls horizontally. The uncommitted fix gives both `w 10:10:max` in MigLayout (comment also `hmin 60lp`). It is untested.
2. `ComponentInspectorPanelTest` contains a temporary diagnostic test `zzDiagWidths` and helper `dumpWide`. Run it once to confirm the holder's preferred width drops to near the viewport width (it prints `DIAG` lines with `-i`), then delete both before committing. If other components are still wider than the viewport, fix them the same way. Commit as its own commit ("Keep wrapping text from widening the inspector"), then run `ComponentInspectorPanelTest`.

Still to do for Step 4:
3. In fit zoom the drawing rescales while a drag changes the rocket's size, so the handle drifts away from the mouse (the values are right). Fix: hold the figure's scale and origin during a drag. For example, add a flag to `RocketFigure` that skips `updateSubjectDimensions`, `updateCanvasOrigin`, `updateCanvasSize` and `updateTransform` in `paintComponent` while `ShapeHandles` is dragging, and refit on release.
4. The "+" mark after the last body part of a stage sits inside the fin outline. Place end-of-stage marks aft of the end on the axis instead (`InsertPoints.markPosition`).
5. Dragging a part type from the outline's add list onto the drawing waits for Step 5's add list.
6. Then run the full suites, check in the app (select fins, drag the tip, check the readout, undo, snapping, "+" menu), and open one PR for Step 4 into `ui-overhaul` after 3c is merged.

Verified in the app before the fixes: handles appear on the right points; dragging height 3 to 4.35 cm showed "Height 4.35 cm (+1.35 cm), Stability 3.35 cal (+0.515 cal)" and the flight strip updated its deltas.

### Step 5 and Step 8 subagents (stopped)

- `C:\Users\the_w\Documents\BOR-05`, branch `ui/05-command-bar` off `ui-overhaul` at #9. Uncommitted, untested changes: `BasicFrame`, `ComponentAddButtons`, `ComponentButton`, `DesignPanel`, `GeneralPreferencesPanel`, `SwingPreferences`, `messages.properties`, and new `AddPartsPanel`, `CommandBar`, `CommandBarModel`, `ComponentInserter`, `InsertionAdvice`, `ComponentInserterTest` (all in `gui/main`). Review, compile, test and finish, or discard with `git checkout . && git clean -fd` in that worktree.
- `C:\Users\the_w\Documents\BOR-08`, branch `ui/08-flight-analysis` off `ui-overhaul` at #9. Only untracked `gui/plot/analysis/` files: `FlightAnalysisChart`, `FlightAnalysisModel`, `FlightRun`. An early start; review or discard.
- Both worktrees have a local, gitignored copy of `CLAUDE.md`. Never stage it.

### Notes for whoever continues

- `Simulation.duplicateSimulation(rocket)` keeps the document as a listener, so running the copy marks the design as changed and fires events from the worker. Use `duplicateForIndependentSimulation()` for background runs.
- Taller fins can lower the margin when the fins are heavy; test against calculators, not assumed signs.
- App checks on Windows: copy an example .ork to a path without spaces and run `gradlew.bat run --args=<path>`. Helper scripts `tools\shot.ps1` and `tools\ui.ps1` are in `C:\Users\the_w\AppData\Local\Temp\claude\f30da7af1dcedc8f\64f08094-748b-4c62-a019-b8b84820e206\scratchpad`, if that folder still exists. `ui.ps1 -Actions "click:x,y;dclick:x,y;wheel:x,y,n;down:x,y;move:x,y;up;keys:...;wait:s;shot:path" -TitleMatch <title>`; coordinates are window-relative.
- Worktrees beside the repo: `BOR-01b`, `BOR-02d` (merged, removable), `BOR-03` (3c), `BOR-04` (Step 4), `BOR-05` (Step 5), `BOR-08` (Step 8), `BOR-progress` (detached, for editing this file).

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
| 3c Sensitivity per +1 mm | `ui/03c-sensitivity` (pushed) | none yet | Committed and tested, PR not opened. See "Handoff" below. |
| 4 Direct manipulation | `ui/04a-drag-handles` (pushed, based on 3c) | none yet | Three commits done, fixes in progress. See "Handoff". |
| 5 Command bar | `ui/05-command-bar` (local only) | | Subagent stopped mid-work; uncommitted, untested. See "Handoff". |
| 8 Flight analysis | `ui/08-flight-analysis` (local only) | | Subagent stopped early; three untracked files. See "Handoff". |
| 6, 7, 9, 10 | not started | | |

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
