"""Score recording-relative Comskip EDLs against reviewed points in public broadcasts."""

import argparse
import json
import math
from pathlib import Path


def read_edl(path):
    intervals = []
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        try:
            start, end, action = line.split()[:3]
            start, end = float(start), float(end)
            if not (0 <= start < end and math.isfinite(end)) or action not in ("0", "1", "2", "3"):
                raise ValueError()
            if action in ("0", "3"):
                intervals.append((start, end))
        except ValueError as exc:
            raise ValueError(f"{path}:{number}: invalid EDL entry") from exc
    return intervals


def hits(intervals, point):
    return any(start <= point < end for start, end in intervals)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="Directory containing one <id>.edl per tested item")
    parser.add_argument("--case", action="append", dest="cases", help="Score only this id (repeatable)")
    args = parser.parse_args()
    corpus = json.loads(Path(__file__).with_name("episodes.json").read_text())
    known = {episode["id"] for episode in corpus}
    if args.cases and not set(args.cases) <= known:
        parser.error("unknown case id")
    print("case\treviewed breaks hit\tprotected points skipped\tad-free seconds skipped")
    missing = False
    total_caught = total_ads = total_skipped = total_protected = 0
    control_seconds = 0.0
    has_control = False
    for episode in corpus:
        key = episode["id"]
        if args.cases and key not in args.cases:
            continue
        path = args.directory / f"{key}.edl"
        if not path.is_file():
            print(f"{key}\tmissing EDL")
            missing = True
            continue
        try:
            intervals = read_edl(path)
        except ValueError as exc:
            parser.error(str(exc))
        ads, protected = episode["commercials"], episode["program"]
        caught = sum(hits(intervals, point) for point, _ in ads)
        skipped = sum(hits(intervals, point) for point, _ in protected)
        total_caught += caught
        total_ads += len(ads)
        total_skipped += skipped
        total_protected += len(protected)
        false_seconds = "—"
        if episode.get("ad_free"):
            # Count the union, including overlapping intervals, within the actual clip.
            covered = last_end = 0.0
            for start, end in sorted(intervals):
                end = min(end, episode["duration_s"])
                covered += max(0.0, end - max(start, last_end))
                last_end = max(last_end, end)
            false_seconds = f"{covered:.2f}"
            control_seconds += covered
            has_control = True
        print(f"{key}\t{caught}/{len(ads)}\t{skipped}/{len(protected)}\t{false_seconds}")
    if not missing:
        control = f"{control_seconds:.2f}" if has_control else "—"
        print(f"total\t{total_caught}/{total_ads}\t{total_skipped}/{total_protected}\t{control}")
    return int(missing)


if __name__ == "__main__":
    raise SystemExit(main())
