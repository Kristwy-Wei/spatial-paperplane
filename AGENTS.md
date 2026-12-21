## Spatial Paper Plane project

- Engineering root: this repository; package `com.example.spatialpaperplane`.
- Kotlin + PICO Spatial SDK BOM 6.2.8; preserve this version.
- MainStage owns one MR stage, room mesh lifecycle, HMD/hand tracking and one Attachment HUD; help/more replace its content on demand.
- Main.kt registers a native planar upgrade shop window; its ID/tag are `paper_plane_shop` / `upgrades`.
- GameplayManager owns respawn, scoring, world roots and shared spatial audio. FlightSystem integrates kinematic movement and sweeps against real room colliders. HandThrowSystem uses raw fingertip distance, keeps the grabbing hand fixed and converts global joints to plane-root coordinates.
- Required device: PB3310PGL7130014B. Complete system room calibration before playing.
- Build: `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew :app:assembleInternalScanDebug :app:assembleInternalScanRelease`.
- Debug-only SelfTestReceiver and SelfTestService run the same 144 checks. ROM manifest broadcasts were deferred in Full Space; use `am startservice -n com.example.spatialpaperplane/.quality.SelfTestService --es command run`. Final 144/144 passed: runId1797838613278/PID32107, input synthetic joints with actual SDK/room. Contact fixture carries continuously; wall fixture requires covered approach and faces the measured obstacle. Release startup/shop/restart/displayed progress and current runtime A11Y audit passed; exact player preferences restored after Debug tests. All four test entrypoints absent from Release. This iteration's 30-minute soak remains deferred by user. Human throw/appearance/hearing/physical alignment and recording are still separate.
- Instant collision effects use one explicit 36/64-particle burst, zero continuous birth rate, one cycle and probability1. Runtime capture found90FPS, but app FPS had no fresh sample; do not claim90FPS application performance.
- LandingChallenge selects a measured flat room patch with real clearance; its golden marker has no collider. Direct landing earns 8 extra coins; each actual bounce adds 4 when the flight lands in the target. FlightSystem exclusively owns swept contacts, continuation and terminal settlement, avoiding queued collision events that would stop a bounce.
- MeshScanManager resamples at startup and gates readiness on completed loading, then freezes geometry and poses together. Its 1200ms window is an app strategy, not a documented SDK barrier. Significant abrupt HMD translation requests a full room reread. Preserve real coverage and do not apply guessed camera/floor offsets.
- Current evidence and gaps: `quality/selftest/REPORT.md`; competition description: `quality/competition/SUBMISSION.md`.
- Do not claim human gesture comfort or physical 6DoF alignment from synthetic input or a screenshot. Do not reuse a selftest result without checking its runId/pid and candidate scope.
