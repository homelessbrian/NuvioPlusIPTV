# Copyright (C) 2026 ghbarker
# Originally developed for Nuvio + IPTV
# https://github.com/homelessbrian/NuvioPlusIPTV
# SPDX-License-Identifier: GPL-3.0-only

"""Version the public APK independently of upstream's prerelease suffix."""
import os
import re
import subprocess
import sys


def next_release(base, tags, channel):
    if channel not in ("stable", "beta"):
        raise ValueError("Select stable or beta")
    versions = [tuple(map(int, t.split("."))) for t in tags if re.fullmatch(r"\d+\.\d+\.\d+", t)]
    if channel == "beta" and not versions:
        raise ValueError("Publish the first Stable release before offering Beta")

    # Beta always targets the patch after the latest Stable, even when dev has
    # moved ahead of main. A main hotfix must still be able to supersede it.
    core = tuple(map(int, base.split("-")[0].split(".")))
    if versions:
        major, minor, patch = max(versions)
        following = (major, minor, patch + 1)
        core = following if channel == "beta" else max(following, core)
    major, minor, patch = core
    if not (0 <= major <= 20 and 0 <= minor < 100 and 0 <= patch < 1000):
        raise ValueError("Version is outside Android release numbering")
    version = f"{major}.{minor}.{patch}"
    # Each test gets an odd code and its optional Stable return gets the
    # following even code. The next test and the final release both sort above it.
    build = 999
    tag = version
    if channel == "beta":
        prefix = f"test-{version}-beta."
        build = 1 + max((int(t[len(prefix):]) for t in tags
                         if t.startswith(prefix) and t[len(prefix):].isdigit()), default=0)
        if build > 499:
            raise ValueError("Publish a Stable release before the next Beta")
        version += f"-beta.{build}"
        # Legacy clients automatically enrolled in beta. Hide these builds
        # from their strict SemVer parser until the user explicitly opts in.
        tag = "test-" + version
        build = build * 2 - 1
    code = major * 100_000_000 + minor * 1_000_000 + patch * 1000 + build
    return version, tag, code


# A previous Beta can have upgraded storage even if the change was later
# reverted. Check every published Beta of this patch against the Stable tag.
# Treat changes to persisted formats conservatively, including renamed files.
STORAGE_PATHS = (
    "*.sq", "*.sqm", "*.sql", "*.proto", "*Database*.kt", "*Store*.kt",
    "*Preferences*.kt", "*Migration*.kt", "*Serializer*.kt", "*Schema*.kt",
    "*Backup*.kt", "*/data/local/*", "*/sync/*", "*/model/*", "*/models/*",
    "*/datastore/*", "*/database/*", "*/schemas/*", ".github/no-stable-return",
)


def compatible(stable, candidate):
    changes = subprocess.run(["git", "diff", "--quiet", "--no-renames", stable, candidate,
                              "--", *STORAGE_PATHS])
    if changes.returncode:
        return False
    # Also catch new database helpers and persistence operations in other files.
    storage = ("SQLiteOpenHelper|@Database|DataStore|SharedPreferences|SqlDriver|"
               "CREATE TABLE|ALTER TABLE|DROP TABLE|SerialName|@Serializable|"
               "PreferencesKey|writeText\\(|writeBytes\\(|FileOutputStream")
    return subprocess.run(["git", "diff", "--quiet", "--no-renames", "-G", storage,
                           stable, candidate, "--", "*.kt", "*.java"]).returncode == 0


def return_source(version, tags):
    patch = version.split("-")[0]
    major, minor, number = patch.split(".")
    stable = f"{major}.{minor}.{int(number) - 1}"
    if stable not in tags or os.path.exists(".github/no-stable-return"):
        return ""
    ref = "refs/tags/" + stable
    # Only return to a Stable that checks Android's installed version code on re-entry.
    if subprocess.run(["git", "cat-file", "-e", ref + ":.github/scripts/stable_return.py"]).returncode:
        return ""
    candidates = ["HEAD"] + ["refs/tags/" + t for t in tags
                             if re.fullmatch("test-" + re.escape(patch) + r"-beta\.\d+", t)]
    if not all(compatible(ref, candidate) for candidate in candidates):
        return ""
    return stable


if __name__ == "__main__":
    tags = subprocess.check_output(["git", "tag", "--list"], text=True).splitlines()
    version, tag, code = next_release(sys.argv[1], tags, sys.argv[2])
    print(f"Public APK {version} ({code}), GitHub tag {tag}")
    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        print(f"version={version}\ntag={tag}\ncode={code}", file=output)
        if sys.argv[2] == "beta":
            source = return_source(version, tags)
            print(f"return_tag={source}", file=output)
            print(f"return_code={code + 1}", file=output)
            if not source:
                print("::notice::Storage compatibility not established. Wait for the next Stable.")
