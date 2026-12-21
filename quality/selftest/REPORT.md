# Candidate verification

Current ricochet candidate adds palm-relative release, measured flat-surface landing targets, up to two real wall/furniture-edge reflections, bounded dissipative variation and target bonuses. Debug/Release builds pass. Independent clean builds match 395 Debug and 391 Release runtime entries. Release DEX contains no SelfTestReceiver, SoakSession or BounceSelfChecks. Source accessibility audit has 2 owners and zero errors or warnings.

**Hardware validation is pending.** The selected real headset is disconnected. No current 144-check regression or Release runtime pass is claimed. The user deferred this iteration's 30-minute soak; prior 115-check and 1801-second results do not cover this candidate. Human gesture comfort, bounce appearance, spatial hearing, physical room alignment and continuous human recording still require the same final build.

The static gate binds both APK hashes to 46 portable compilation inputs and clean-build evidence. Run `quality/selftest/validate_room_challenges.py --candidate ricochet --static-only --debug <Debug.apk> --release <Release.apk>` for that limited gate. A full gate requires current hardware receipts; no fabricated results are supplied. Aggregate source/build metadata: [candidate summary](landing-challenge/candidate-summary.json).

The user confirmed late-submission permission through the evening of 2026-12-21. Formal VibeLab and competition submission have not been performed. System saved-room archive binding remains an interface gap; gameplay uses explicit room-calibration confirmation and current real Mesh data.
