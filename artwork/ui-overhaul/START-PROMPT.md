Paste this into the coding agent (for example Claude Code) from the root of the BetterOpenRocket clone, with the `ui-overhaul` branch checked out.

---

I'm redesigning OpenRocket's desktop interface. The full brief is in `artwork/ui-overhaul/HANDOFF.md`, with rendered screens in `artwork/ui-overhaul/mockups/png/` and plain-HTML versions in `artwork/ui-overhaul/mockups/html/`.

Before doing anything else:
1. Read `AGENTS.md`, `CONTRIBUTING.md`, and `artwork/ui-overhaul/HANDOFF.md` in full.
2. Look at every PNG in `artwork/ui-overhaul/mockups/png/`.
3. Check that each class the brief references still exists where it says, and tell me about anything that has moved or changed.
4. Confirm you can build and run the app and the test suite, and tell me the exact commands.

Then work through the brief's build order one step at a time. For each step: write a short plan (files to touch, approach, how you'll test it) and wait for my OK before coding. Work on a branch per step off `ui-overhaul`. When a step is done, run the tests, tell me exactly what you ran and what passed or failed, and tell me how to try the new behaviour in the app.

The numbers in the mockups are sample data; never hard-code them. Keep the app in Swing, use the existing undo, units, preferences, theme and l10n systems, and don't change the .ork format or simulation code unless the brief's step says so and I've agreed.

Start with the four checks above.
