# Current verification · 2026-12-22

The latest grip repair passed **106/106 focused checks** on the required PICO hardware. It replaces the universal grip offset with a measured point on each loaded GLB fuselage underside, includes model scale, and preserves all three palm rotation axes. Closed tips own visual contact; opening retains the last closed contact in palm space. All five original GLB bytes are unchanged.

Twelve added checks inspect the native loaded fuselage triangles and four wrist poses for each aircraft, keeping model contact within2mm under synthetic tracking input. Clear sustained opening and measured palm translation remain required to throw; stationary wrist turns, relaxed pinches and put-downs add no flight impulse or rewards. These checks do not certify human visual alignment or comfort.

The full short regression executed368 checks: **362 passed and6 failed** because the current real-room pose did not yield a qualifying connected balloon route to the ring. Grip and release checks all passed. Coverage and furniture constraints were retained; the six failures are recorded, not counted as passes.

Independent builds compared112 build inputs and matched409 Debug/405 Release runtime entries. Ordinary Release installation, inline menus, restart and current native progress preservation passed. The non-truncated five-owner Accessibility audit returned zero errors. No current-process fatal crash was found, and Release contains no debug regression entry points.

[Portable verification summary](current-summary.json) · [Build and play instructions](../../README.md) · [Competition description](../competition/SUBMISSION.md).

Current-version human grip comfort, physical room alignment, spatial sound perception, application FPS and formal submission remain unverified. The30-minute soak is deferred. Original recordings, room captures, preferences and logs remain only in the local engineering workspace.
