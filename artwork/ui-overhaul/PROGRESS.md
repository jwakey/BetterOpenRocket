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
| 1b Sections, placement sentence, computed values | `ui/01b-inspector-sections` | none yet | Work in progress, pushed, **not compiled or tested yet**. See below. |
| 1c Multi-select mixed state (#2190) | not started | | Design notes below. |
| 2 to 10 | not started | | |

### 1b: what is done and what is left

Done in commit "WIP: Show inspector tabs as sections with a placement sentence":
- `RocketComponentConfig.showTabsAsSections()`: tabs become `CollapsiblePanel` sections; expanded state saved per section title (`ComponentInspector.SectionExpanded.<title>`); the Override tab is titled "Mass and overrides"; the `PlacementPanel` moves out of the first tab into its own "Placement" section after the first.
- Computed mass and CG labels ("Computed: %s") beside the overrides, refreshed in `updateFields()`.
- `PlacementPanel.useSentenceForm()`: sentence ("The top of Fins is 5 mm aft of the bottom of Body tube."), offset, "Measured from" combo, and station from the tip via `getAxialOffset(AxialMethod.ABSOLUTE)`. Extra rows that panels add into the placement panel (fin rotation, packed length and so on) are kept with their original MigLayout constraints.
- `ComponentInspectorPanel` calls `showTabsAsSections()`; tab memory removed.
- New tests in `ComponentInspectorPanelTest`: sections and placement order, expanded state remembered, sentence key follows the component, fin rotation kept, computed labels shown.

Left to do:
1. Compile and run `ComponentInspectorPanelTest`, then both suites.
2. Check every component type by eye in `gradlew.bat run` (narrow inspector widths too; issue #2789 says panels must scroll, not overlap).
3. Squash or reword the WIP commit into atomic commits, open the PR, merge.

### 1c design notes (not started)

- Mixed values: `DoubleModel` captures `component.getConfigListeners()` at construction (the inspector attaches listeners while building the panel). `isMixed()` compares the getter across those peers by displayed value; `ValueSpinnerModel.getValue()` returns an l10n "Mixed" string when mixed. Typing a value sets all of them through the config listeners. `EnumModel.getSelectedItem()` can return null when mixed (blank combo). `IntegerModel` uses a number formatter, so leave it for now.
- Issue #2190 (different fin set types only get Override/Appearance/Comment): in `ComponentConfigDialog.createConfigPanel`, when every selected component is a `FinSet`, use a new concrete `FinSetConfig` subclass with the shared fields: fin count, cant, cross section, thickness, placement and rotation, material, fillets, fin tabs. FinSet setters already forward to listeners by `instanceof FinSet`.

## Local leftovers on Joe's machine (not needed by other agents)

- Extra git worktrees: `C:\Users\the_w\Documents\BOR-01b` (branch `ui/01b-inspector-sections`) and `C:\Users\the_w\Documents\BOR-main` (temporary). Remove with `git worktree remove <path>` when done.
