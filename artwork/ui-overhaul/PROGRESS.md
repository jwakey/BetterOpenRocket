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

## Status

| Step | Branch | PR | Status |
|---|---|---|---|
| 1a Docked inspector | `ui/01a-docked-inspector` | #1 | Merged. Pref "Edit components in a panel docked in the main window" (on by default) keeps the old dialog available. |
| 1b Sections, placement sentence, computed values | `ui/01b-inspector-sections` | [#2](https://github.com/jwakey/BetterOpenRocket/pull/2) | Merged as `69039eec9`. |
| 1c Multi-select mixed state (#2190) | `ui/01c-mixed-selection` | [#3](https://github.com/jwakey/BetterOpenRocket/pull/3) | Merged as `18d4ab116`. |
| 2a Flight results strip | `ui/02a-flight-results` | [#4](https://github.com/jwakey/BetterOpenRocket/pull/4) | Merged as `5a48d3ddb`. Enable the strip in General preferences and open a new design window. |
| 2b Flight changes and edit history | `ui/02b-edit-history` | [#5](https://github.com/jwakey/BetterOpenRocket/pull/5) | Merged as `4a005a5a9`. |
| 2 remaining | not started | | Next are the in-flight stability range, drift at landing and configured ejection delay. Limits and warning actions follow. |
| 3 to 10 | not started | | |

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

- Extra git worktrees: `C:\Users\the_w\Documents\BOR-01b` (branch `ui/01b-inspector-sections`) and `C:\Users\the_w\Documents\BOR-main` (temporary). Remove with `git worktree remove <path>` when done.
