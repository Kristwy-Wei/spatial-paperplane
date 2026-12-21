## Spatial Paper Plane project

- Engineering root: this repository; package `com.example.spatialpaperplane`.
- Kotlin + PICO Spatial SDK BOM 6.2.8; preserve this version.
- MainStage owns one MR stage, room mesh lifecycle, HMD/hand tracking and one Attachment HUD; help/more replace its content on demand.
- Main.kt registers a native planar upgrade shop window; its ID/tag are `paper_plane_shop` / `upgrades`.
- GameplayManager owns respawn, scoring, world roots and shared spatial audio. FlightSystem integrates kinematic movement and sweeps against real room colliders. HandThrowSystem uses raw fingertip distance, keeps the grabbing hand fixed and converts global joints to plane-root coordinates.
- Required device: PB3310PGL7130014B. Complete system room calibration before playing.
- Build: `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew :app:assembleInternalScanDebug :app:assembleInternalScanRelease`.
- Debug-only SelfTestReceiver expects 144 checks. BounceSelfChecks adds 17 checks for dissipative wall/edge reflection, flat-surface landing, bounded randomness, two-bounce limit, target bonuses and a real-room swept-contact flight. This candidate has built successfully but has not run on the disconnected required device. Do not reuse the historical 115-check/1801-second gate. User deferred this iteration's 30-minute soak; prioritize short experience regression and Release runtime checks.
- LandingChallenge selects a measured flat room patch with real clearance; its golden marker has no collider. Direct landing earns 8 extra coins; each actual bounce adds 4 when the flight lands in the target. FlightSystem exclusively owns swept contacts, continuation and terminal settlement, avoiding queued collision events that would stop a bounce.
- MeshScanManager resamples at startup and gates readiness on completed loading, then freezes geometry and poses together. Its 1200ms window is an app strategy, not a documented SDK barrier. Significant abrupt HMD translation requests a full room reread. Preserve real coverage and do not apply guessed camera/floor offsets.
- Current evidence and gaps: `quality/selftest/REPORT.md`; competition description: `quality/competition/SUBMISSION.md`.
- Do not claim human gesture comfort or physical 6DoF alignment from synthetic input or a screenshot. Do not reuse a selftest result without checking its runId/pid and candidate scope.
