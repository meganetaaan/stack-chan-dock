"""Summarize raw DockPTT logcat JSON by output, trigger, recognizer and process state."""

import argparse
import csv
import json
import math
from collections import Counter, defaultdict
from pathlib import Path
from uuid import UUID

PIPELINE = ("start", "release", "final", "text", "sentence", "tts", "queued")
STAGES = tuple(zip(PIPELINE[1:], PIPELINE[2:]))
INTERVALS = (*STAGES, ("release", "queued"), ("release", "lastPcm"), ("release", "firstAccept"))
LABELS = {
    "route": ("phone", "usb"),
    "trigger": ("app", "host"),
    "mode": ("whisper", "stream", "batch", "fallback"),
    "outcome": ("ok", "empty", "short", "cancelled", "error", "no_audio"),
}


def valid_id(value):
    return isinstance(value, str) and str(UUID(value)) == value


def read_turns(lines):
    groups = defaultdict(list)
    seen = set()
    invalid = 0
    for line in lines:
        if not line.lstrip().startswith("{"):
            continue
        try:
            turn = json.loads(line)
            if not any(field in turn for field in ("id", "startNs", "mode", "outcome")):
                continue
            uid = turn["id"]
            if not valid_id(uid) or uid in seen or type(turn["cold"]) is not bool:
                raise ValueError
            if any(turn[key] not in choices for key, choices in LABELS.items()):
                raise ValueError
            times = {key: turn.get(key + "Ns") for key in (*PIPELINE, "lastPcm", "firstAccept")}
            if times["start"] is None or any(
                type(ns) is not int or not -(2**63) <= ns < 2**63
                for ns in times.values() if ns is not None
            ):
                raise ValueError
            for path in (PIPELINE, ("start", "lastPcm", "final"), ("start", "firstAccept", "final")):
                known = [times[key] for key in path if times[key] is not None]
                if known != sorted(known):
                    raise ValueError
        except (KeyError, ValueError):
            invalid += 1
            continue
        seen.add(uid)
        group = (turn["route"], turn["trigger"], turn["mode"], "cold" if turn["cold"] else "warm")
        groups[group].append((uid, turn["outcome"], times))
    return groups, invalid


def read_acoustic(file):
    rows = csv.DictReader(file)
    if rows.fieldnames != ["id", "physical_to_audible_ms"]:
        raise ValueError
    result = {}
    for row in rows:
        uid = row["id"]
        ms = float(row["physical_to_audible_ms"])
        if None in row or not valid_id(uid) or uid in result or not math.isfinite(ms) or ms < 0:
            raise ValueError
        result[uid] = ms
    return result


def summarize(turns, acoustic):
    counts = Counter(outcome for _, outcome, _ in turns)
    outcomes = " ".join(f"{key}={count}" for key, count in sorted(counts.items()))
    print(f"turns={len(turns)} failed={len(turns) - counts['ok']} {outcomes}")
    metrics = {f"{a}_to_{b}": [] for a, b in INTERVALS}
    metrics["physical_to_audible"] = []
    for uid, outcome, times in turns:
        if outcome != "ok":
            continue
        for a, b in INTERVALS:
            if times[a] is not None and times[b] is not None:
                metrics[f"{a}_to_{b}"].append((times[b] - times[a]) / 1e6)
        if uid in acoustic:
            metrics["physical_to_audible"].append(acoustic[uid])

    medians = {}
    for key, samples in metrics.items():
        samples.sort()
        n = len(samples)
        print(f"  {key} n={n} missing={counts['ok']-n}", end="")
        if n:
            p50 = samples[math.ceil(n * .50) - 1]
            p95 = samples[math.ceil(n * .95) - 1]
            print(f" p50_ms={p50:.3f} p95_ms={p95:.3f}", end="")
            if n == counts["ok"]:
                medians[key] = p50
        print()
    stages = [f"{a}_to_{b}" for a, b in STAGES]
    if all(key in medians for key in stages):
        print("largest_stage_p50=" + max(stages, key=medians.get))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    parser.add_argument("--acoustic", type=Path)
    args = parser.parse_args()
    with args.log.open(encoding="utf-8-sig") as file:
        groups, invalid = read_turns(file)
    acoustic = {}
    if args.acoustic:
        with args.acoustic.open(encoding="utf-8-sig", newline="") as file:
            try:
                acoustic = read_acoustic(file)
            except (ValueError, TypeError, csv.Error):
                parser.error("invalid acoustic CSV, expected unique UUIDs and nonnegative finite milliseconds")
    print(f"invalid={invalid}")
    if not groups:
        parser.error("no valid DockPTT turns")
    unmatched = set(acoustic)
    for key, turns in sorted(groups.items()):
        print(*key)
        summarize(turns, acoustic)
        unmatched.difference_update(uid for uid, outcome, _ in turns if outcome == "ok")
    print(f"unmatched_acoustic={len(unmatched)}")


if __name__ == "__main__":
    main()
