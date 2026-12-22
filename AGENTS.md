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
- Main.kt registers only the default stage. More expands directly in the existing Attachment HUD; three aircraft choices stay inline. No secondary WindowContainer or shop Activity remains.
- GameplayManager owns respawn, scoring, world roots and shared spatial audio. FlightSystem integrates kinematic movement and sweeps against real room colliders. HandThrowSystem uses raw fingertip distance, keeps the grabbing hand fixed and converts global joints to plane-root coordinates.
- Required device: PB3310PGL7130014B. Complete system room calibration before playing.
- Build: `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew :app:assembleInternalScanDebug :app:assembleInternalScanRelease`.
- Debug-only SelfTestReceiver and SelfTestService now expect299 checks. Use `am startservice -n com.example.spatialpaperplane/.quality.SelfTestService --es command run`; verify current APK/run identity and do not reuse older169/197/225 results. Input fixtures are synthetic; room geometry, motion, contacts and audio use the real SDK. Capture the current durable progress guard before completion, compare exact preferences afterward and never roll back later player progress. Debug harnesses remain absent from Release. Human perception and physical alignment remain separate;30-minute soak is deferred.
- Default aircraft is38cm ahead and22cm below the current head, with nearby measured furniture clearance. Initial placement is rechecked after1500ms of room preparation; an idle aircraft stranded too far/low is recovered after300ms. Held/flying aircraft stay in world space.
- HandThrowSystem requires a12cm near pinch, three distinct frames and70ms stability; release needs two distinct opening frames at least16ms apart. It preserves samples at the first actual opening so confirmation does not reduce throw speed. Collapsed hand data is rejected while anatomically valid tight pinches remain supported.
- FlightSystem sweeps only the small nose region, including orientation changes. Wing/tail contacts do not trigger reflection, effects or rewards. Flight lifetime is14s; low-speed airflow lift is stronger, remains perpendicular to velocity and capped below gravity. Real floor contacts and coverage boundaries still settle.
- Physical near-hand catch uses8cm range and stable pinch. Rethrowing continues flown distance/contact totals; carrying counts neither distance nor coins. Rewards settle once at the terminal end.
- FlightFeedbackSystem magnifies model child groups smoothly by distance, up to3x; held aircraft return to normal. Root/collider/nose/grasp sizes stay unchanged.

- CollisionFlash adds contact-bound star/ring with96–160 burst particles and no collider. FlightRewardFx sends3–8 visual gold coins toward the HUD, uses the actual one-time earned amount and cleans up within1.25s. FlightFeedbackSystem owns folding wing transforms: idle/settled folded, grabbed/flying unfolded in0.24s; collider and grip offset are stable. Do not claim application90FPS from old Runtime-only measurements.
- LandingChallenge selects measured support and real clearance for an upright metal ring at least2.4m horizontally from the head. Only a flying nose passing through the opening earns8 extra coins, plus4 per actual bounce; landing on the support earns no ring reward. FlightSystem exclusively owns swept contacts, continuation and terminal settlement, avoiding queued collision events that would stop a bounce.
- MeshScanManager resamples at startup and gates readiness on completed loading, then freezes geometry and poses together. Its 1200ms window is an app strategy, not a documented SDK barrier. Significant abrupt HMD translation requests a full room reread. Preserve real coverage and do not apply guessed camera/floor offsets.
- Current evidence and gaps: `quality/selftest/REPORT.md`; competition description: `quality/competition/SUBMISSION.md`.
- Do not claim human gesture comfort or physical 6DoF alignment from synthetic input or a screenshot. Do not reuse a selftest result without checking its runId/pid and candidate scope.

- BalloonChallenge adds up to24 warm-colored floating targets in measured room clearance; only an actual swept flight nose pops them. Clip nose paths before the nearest real furniture hit. Targets have no collider. Pops create16 confetti pieces, a750ms bounded effect and positional mono pop audio; no filled contact flash is used. Score rises10..60 points per pop, then stays60;10 points convert to1 coin only at terminal settlement. Catch/rethrow retains score; carrying earns nothing. Debug balloon-only scope is31 checks; full suite is299.

- Air ring: measured support plus upright metal tube in actual clearance, at least2.4m horizontally from the head at selection. Real MR environment lighting, metallic0.82/roughness0.22, no idle emissive glow. Success adds two bounded waves,36 rays and a native chime, cleared after1.05s. HUD remains a transparent instrument; More unfolds inline and closes on grab.299 checks include gold success FX.

- Connected goals: RoomFlightPath tests actual coverage and furniture clearance from several nearby release poses.3–7 warm balloons form a route to the metal ring, with small direction arrows. Completing the route adds4 coins. BankShotChallenge adds6-coin balloon /10-coin ring bonus after any verified native furniture nose bounce, settled once. There are no furniture overlays or location markers. CatchCueFx predicts a nearby tracked hand, shows a visual halo and positional chime without flight force or an automatic grab. Catch still requires8cm proximity,3 distinct frames and40ms active pinch; idle grab remains70ms. Resources are preloaded before play.

- Balloon targets freeze the completed room snapshot before appearing. Keep target entities and layout across plane respawn; pop hides the model children, the next round restores them in place. Plane-local roomReady dips do not clear a valid room snapshot. Real room teardown or a moved gold-ring target still clears all targets. Balloon pops use colored confetti and audio without a filled contact flash; aircraft default particle sprites are hidden; FlightPathFx uses actual motion segments. Full regression is299, balloon-only31 and feedback-trajectory-and-grip60; see balloon-flicker local review.

- Furniture overlays, arrows and text have been removed at the user request. Pop and passage sounds remain attached to actual world-space event positions; monoPCM peaks retain1dB headroom, with gentler manual room-scale attenuation for clear feedback.

- AimGuide shows a three-second curved glide and real furniture rebound preview only while deliberately holding with valid room/tracking data. TrajectoryPlanner integrates the same GlideMotion and sweeps the nose against real mesh; the preview never changes aircraft velocity or scores. Stationary input uses a labeled reference, recent fitted input uses measured launch velocity; release hides it. Reference bounce variation is the midpoint and does not promise an exact later path. GripAim keeps held pitch near level and suppresses small wrist noise; grip offset is fixed near the center while translation and measured release remain immediate. FlightPathFx draws at most16 thin segments from actual flight, each bounded to0.65s; default main/sub particle sprites stay hidden. Feedback-trajectory-and-grip scope is60 checks; full suite299 is not claimed executed.

- Closed held fingertips keep visual aircraft contact at their current midpoint; on opening, freeze the last closed contact in palm space. The separate immutable palm reference still owns velocity fitting, so finger flex cannot inject flight force. Current feedback-trajectory-and-grip scope60 includes stationary-palm fingertip flex; full299 remains unexecuted.
