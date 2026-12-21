<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
## Plugin Context

### Spatial Accessibility Runtime Fast Path

For gameplay or a business goal, load the `spatial-accessibility` Skill directly.
Reject requests requiring real-time reactions before code, device queries or dispatch.
Unknown scenes fail closed. A supplied source-proven static initial state uses one goal
call without an extra setup query; cosmetic NPC movement alone does not reject the task.

For a clear single action, when project instructions already declare the CLI entry, device,
package, target and action arguments, use this fast path:
- execute exactly one declared `interact act` command, one `interact route` command for a
  Contract-declared cross-surface target, or one `interact batch` command for multiple
  ordered actions;
- do not read additional plugin context, invoke a Skill, inspect source, query first, call
  `--help`, or repeat a performed mutation;
- use `--action <string-key>` and `--arguments '<json-object>'`; never use `--args`,
  `--key`, or put JSON after `--action`;
- append `--refresh never --compact --format json` for local transform actions;
- return dispatch results separately from application goal completion; `performed` is not
  completion evidence.

Exact single-action shape:

```bash
pico-cli interact act --device <serial> --package <package> \
  --semantic-id <semantic-id> --action <string-key> \
  --arguments '<json-object>' --refresh never --compact --format json
```

Exact cross-surface shape:

```bash
pico-cli interact route --device <serial> --project <app-project> \
  --component <contract-id> --action <string-key> \
  --arguments '<json-object>' --compact --format json
```

For development, authoring, audit, unknown targets or arguments, ambiguity, or runtime failure, read `./PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` for the full PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->

## Spatial Paper Plane project

- Engineering root: this repository; package `com.example.spatialpaperplane`.
- Kotlin + PICO Spatial SDK BOM 6.2.8; preserve this version.
- MainStage owns one MR stage, room mesh lifecycle, HMD/hand tracking and one Attachment HUD; help/more replace its content on demand.
- Main.kt registers a native planar aircraft-switch window; its ID/tag are `paper_plane_shop` / `upgrades`.
- GameplayManager owns respawn, scoring, world roots and shared spatial audio. FlightSystem integrates kinematic movement and sweeps against real room colliders. HandThrowSystem uses raw fingertip distance, keeps the grabbing hand fixed and converts global joints to plane-root coordinates.
- Required device: PB3310PGL7130014B. Complete system room calibration before playing.
- Build: `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew :app:assembleInternalScanDebug :app:assembleInternalScanRelease`.
- Debug-only SelfTestReceiver and SelfTestService run169 checks. Current generated-GLB169/169 passed: runId1797848062475/PID27677 with synthetic joints and real SDK/room; exact current player preferences preserved. Release start/plane-switch/return/restart and audits passed. Three airframes were generated at3d.bytedance.net, normalized into model-local GLBs, loaded once and cloned; no procedural airframe fallback. Use `am startservice -n com.example.spatialpaperplane/.quality.SelfTestService --es command run`; preserve current APK/run identity. Debug harnesses remain absent from Release. Human comfort, hearing, visual perception and physical alignment remain separate;30-minute soak stays deferred.
- CollisionFlash adds contact-bound star/ring with96/128 burst particles and no collider. FlightRewardFx sends3–8 visual gold coins toward the HUD, uses the actual one-time earned amount and cleans up within1.25s. FlightFeedbackSystem owns folding wing transforms: idle/settled folded, grabbed/flying unfolded in0.24s; collider and grip offset are stable. Do not claim application90FPS from old Runtime-only measurements.
- LandingChallenge selects a measured flat room patch with real clearance; its golden marker has no collider. Direct landing earns 8 extra coins; each actual bounce adds 4 when the flight lands in the target. FlightSystem exclusively owns swept contacts, continuation and terminal settlement, avoiding queued collision events that would stop a bounce.
- MeshScanManager resamples at startup and gates readiness on completed loading, then freezes geometry and poses together. Its 1200ms window is an app strategy, not a documented SDK barrier. Significant abrupt HMD translation requests a full room reread. Preserve real coverage and do not apply guessed camera/floor offsets.
- Current evidence and gaps: `quality/selftest/REPORT.md`; competition description: `quality/competition/SUBMISSION.md`.
- Do not claim human gesture comfort or physical 6DoF alignment from synthetic input or a screenshot. Do not reuse a selftest result without checking its runId/pid and candidate scope.
