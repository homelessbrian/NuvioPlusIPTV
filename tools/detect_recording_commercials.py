"""Create commercial markers for completed Nuvio recordings using an installed Comskip."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


def finished_files(root):
    """Nuvio finalizes joined files by renaming .ts.part to .ts; raw pieces lack a finished index."""
    metadata = root / ".nuvio" / "recordings"
    metadata = metadata if metadata.is_dir() else root
    for index in sorted(metadata.glob("*/join.idx")):
        if not index.resolve().is_relative_to(root) or index.parent.name.startswith("."):
            continue
        with index.open(encoding="utf-8") as stream:
            output = [line.rstrip("\n").split("\t", 4) for line in stream if line.startswith("F\t")]
        if len(output) != 1:
            continue
        row = output[0]
        if len(row) != 5 or row[3] != "1" or row[2] not in ("L", "N"):
            continue
        base = root if row[2] == "N" else index.parent
        path = (base / row[4]).resolve()
        if path.is_relative_to(base.resolve()) and path.suffix.lower() == ".ts" and path.is_file():
            yield path


def detect(video, executable, custom_ini):
    target = video.with_suffix(".edl")
    if target.exists():
        return
    with tempfile.TemporaryDirectory(prefix=".nuvio-comskip-", dir=video.parent) as work:
        workdir = Path(work)
        ini = workdir / "comskip.ini"
        # Preserve the user's station tuning. Output must use the recording's original timeline.
        options = custom_ini.read_text(encoding="utf-8-sig").splitlines() if custom_ini else []
        owned = {"output_edl", "edl_skip_field", "edl_offset"}
        options = [line for line in options if line.partition("=")[0].strip().lower() not in owned]
        ini.write_text("\n".join([*options, "output_edl=1", "edl_skip_field=0", "edl_offset=0", ""]), encoding="utf-8")
        result = subprocess.run(
            [executable, "--threads=1", "--playnice", f"--ini={ini}", f"--output={workdir}", str(video)],
            cwd=workdir, stdin=subprocess.DEVNULL,
        )
        # Comskip uses 1 for commercials found and 0 for none. Only publish its completed EDL.
        edl = workdir / target.name
        if result.returncode not in (0, 1):
            raise RuntimeError(f"Comskip exited with status {result.returncode}")
        if edl.is_file() and not target.exists() and video.is_file():
            # Stage on the recording volume and publish only after Comskip finishes.
            os.replace(edl, target)
            print(f"Saved {target}")
        else:
            print(f"No new commercial markers for {video}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("recordings", type=Path, help="Nuvio recording root, mounted network share, or a finished .ts file")
    parser.add_argument("--comskip", default="comskip", help="Comskip executable or path")
    parser.add_argument("--ini", type=Path, help="Optional station-specific Comskip configuration")
    args = parser.parse_args()
    executable = shutil.which(args.comskip)
    if not executable:
        parser.error("Install Comskip or specify its executable with --comskip.")
    root = args.recordings.resolve()
    if args.ini and not args.ini.is_file():
        parser.error("The specified Comskip configuration file could not be found.")
    if root.is_dir():
        videos = finished_files(root)
    elif root.is_file() and root.suffix.lower() == ".ts":
        videos = [root]
    else:
        parser.error("Choose a recordings directory or a finished .ts file.")
    failed = False
    for video in videos:
        try:
            detect(video, str(Path(executable).resolve()), args.ini)
        except (OSError, RuntimeError) as error:
            print(f"{video}: {error}", file=sys.stderr)
            failed = True
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
