#!/usr/bin/env python3
"""Check the current challenge delivery; this does not certify human XR comfort."""

import argparse
import hashlib
import json
from pathlib import Path


def read(path):
    return json.loads(path.read_text())


def require(value, message):
    if not value:
        raise ValueError(message)


def validate_ricochet(root, args):
    evidence = root / "quality/selftest/landing-challenge"
    summary = read(evidence / "candidate-summary.json")
    expected = summary.get("expectedChecks", 144)
    result_file = summary.get("regressionFile", "final-144-results.json")
    for variant, apk in (("debug", args.debug), ("release", args.release)):
        require(hashlib.sha256(apk.read_bytes()).hexdigest() == summary[variant + "Sha256"],
                f"Wrong {variant} candidate APK")
    for name, digest in summary["sourceDigests"].items():
        require(hashlib.sha256((root / name).read_bytes()).hexdigest() == digest,
                f"Candidate source changed: {name}")
    clean = read(evidence / "clean-build-validation.json")
    require({item["variant"] for item in clean["variants"]} == {"debug", "release"},
            "Clean build misses a variant")
    require(all(item["equivalent"] and not item["differences"] and not item["extraEntries"] and
                item["mainSha256"] == summary[item["variant"] + "Sha256"] for item in clean["variants"]),
            "Candidate clean build differs")
    require(all(read(evidence / "release-manifest.json").values()), "Debug harness leaked into Release")
    audit = read(evidence / "project-audit.json")["data"]
    require(audit["passed"] and audit["counts"]["error"] == 0, "Candidate source audit failed")
    if args.static_only:
        print(json.dumps({"staticGate": "PASS", "hardwareGate": "PENDING",
                          "shortRegression": f"{expected} checks not yet verified", "competitionReady": False,
                          "longSoak": summary["longSoak"]}, ensure_ascii=False, indent=2))
        return
    require((evidence / result_file).is_file(), "Current hardware result is missing")
    regression = read(evidence / result_file)
    require(regression["complete"] and regression["error"] is None and
            regression["runId"] == summary["regressionRunId"] and regression["pid"] == summary["regressionPid"],
            "Wrong or incomplete current regression")
    checks = regression["results"]
    require(len(checks) == expected and len({item["name"] for item in checks}) == expected and
            all(item["passed"] is True for item in checks), f"Not all {expected} checks passed")
    release = read(evidence / "release-validation.json")
    require(release["installedSha256"] == summary["releaseSha256"] and release["launchSucceeded"] and
            release["menusRestored"] and release["restartSucceeded"], "Current Release checks failed")
    progress = read(evidence / "progress-restored.json")
    require(progress["equal"], "Player progress was not restored")
    runtime = read(evidence / "release-runtime-audit.json")["data"]
    require(runtime["passed"] and runtime["counts"]["error"] == 0 and
            runtime["coverage"]["discoveredComponents"] > 0 and not runtime["snapshot"]["truncated"],
            "Missing or failed current runtime audit")
    print(json.dumps({"engineeringGate": "PASS", "shortRegression": f"{expected}/{expected}",
                      "scope": summary.get("regressionScope", "full-regression"), "competitionReady": False,
                      "longSoak": summary["longSoak"], "unverified": summary["unverified"]},
                     ensure_ascii=False, indent=2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--debug", type=Path, required=True)
    parser.add_argument("--release", type=Path, required=True)
    parser.add_argument("--candidate", choices=("room-challenges", "ricochet"), default="room-challenges")
    parser.add_argument("--static-only", action="store_true")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    if args.candidate == "ricochet":
        validate_ricochet(root, args)
        return
    require(not args.static_only, "Static-only mode applies to the ricochet candidate")
    evidence = root / "quality/selftest/room-challenges"
    summary = read(evidence / "summary.json")
    for variant, apk in (("debug", args.debug), ("release", args.release)):
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        require(digest == summary[variant + "Sha256"], f"Wrong {variant} APK")
    for name, digest in summary["sourceDigests"].items():
        require(hashlib.sha256((root / name).read_bytes()).hexdigest() == digest,
                f"Source changed since validation: {name}")
    regression = read(evidence / "final-115-results.json")
    require(regression["runId"] == summary["regressionRunId"] and
            regression["pid"] == summary["regressionPid"], "Wrong regression run")
    require(regression["complete"] and regression["error"] is None, "Incomplete regression")
    checks = regression["results"]
    require(len(checks) == 115 and all(item["passed"] is True for item in checks),
            "Not all 115 checks passed")
    require(len({item["name"] for item in checks}) == 115, "Duplicate checks")
    soak = read(evidence / "final-soak.json")
    require(soak["runId"] == summary["soakRunId"] and soak["pid"] == summary["soakPid"],
            "Wrong soak run or process")
    prior = read(evidence / "soak-source-digests.json")
    changed = [name for name, digest in prior.items() if summary["sourceDigests"].get(name) != digest]
    manager = "app/src/main/java/com/example/spatialpaperplane/ecs/systems/GameplayManager.kt"
    require(changed == [manager], "Unverified source changes after gameplay soak")
    old_manager = (evidence / "soak-gameplay-manager-source.txt").read_text()
    require(old_manager.count("碰到家具") == 1 and old_manager.replace("碰到家具", "碰到房间物体") ==
            (root / manager).read_text(), "Soak compatibility exceeds the collision wording change")
    require(soak["complete"] and soak["passed"] and not soak["jobActive"] and
            soak["error"] is None and soak["durationSeconds"] == 1800 and
            soak["elapsedSeconds"] >= 1800, "Thirty-minute soak did not finish successfully")
    require(soak["iterations"] >= 100 and soak["restoredProgress"], "Insufficient soak workload")
    require(all(soak["planeHandCounts"].get(f"{plane}-{hand}", 0) > 0
                for plane in ("CLASSIC", "GLIDER", "JET") for hand in ("right", "left")),
            "Soak misses an aircraft/hand combination")
    clean = read(evidence / "clean-build-validation.json")
    require(all(item["equivalent"] and not item["differences"] and not item["extraEntries"]
                and item["mainSha256"] == summary[item["variant"] + "Sha256"]
                for item in clean["variants"]), "Clean build differs")
    release = read(evidence / "release-validation.json")
    require(release["installedSha256"] == summary["releaseSha256"] and
            release["launchSucceeded"] and release["menusRestored"] and
            release["restartSucceeded"], "Release runtime checks failed")
    manifest = read(evidence / "release-manifest.json")
    require(manifest["debugReceiverAbsentFromDex"] and manifest["soakHarnessAbsentFromDex"],
            "Debug entrypoints leaked into Release")
    progress = read(evidence / "progress-restored.json")
    require(progress["equal"] and all(item == progress["before"] for item in progress["after"]),
            "Player progress was not restored")
    for name in ("project-audit.json", "release-runtime-audit.json"):
        data = read(evidence / name)["data"]
        require(data["passed"] and data["counts"]["error"] == 0, f"Failed {name}")
    runtime = read(evidence / "release-runtime-audit.json")["data"]
    require(runtime["coverage"]["discoveredComponents"] > 0 and
            not runtime["snapshot"]["truncated"], "Empty or truncated runtime audit")
    print(json.dumps({"engineeringGate": "PASS", "shortRegression": "115/115",
                      "debugGameplaySoakSeconds": soak["elapsedSeconds"],
                      "releaseStartupAndMenus": "PASS", "competitionReady": False,
                      "unverified": summary["unverified"]}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
