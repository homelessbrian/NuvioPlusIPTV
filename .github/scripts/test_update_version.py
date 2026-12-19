# Copyright (C) 2026 ghbarker
# Originally developed for Nuvio + IPTV
# https://github.com/homelessbrian/NuvioPlusIPTV
# SPDX-License-Identifier: GPL-3.0-only

import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from update_version import next_release, return_source


class ReleaseVersionTest(unittest.TestCase):
    def test_migrate_before_testing(self):
        legacy = ["downloader", "1.2.0-beta.6.2", "1.1.0-beta.6-iptv.3"]
        for base in ("1.1.0-beta.8", "1.2.0-beta.8"):
            with self.assertRaises(ValueError):
                next_release(base, legacy, "beta")
            version, tag, code = next_release(base, legacy, "stable")
            self.assertEqual(base.split("-")[0], version)
            self.assertEqual(version, tag)
            self.assertGreater(code, 108602)

    def test_last_test_still_has_room_for_a_return_and_stable(self):
        tags = ["1.2.0", "test-1.2.1-beta.498"]
        _, tag, beta = next_release("1.2.0", tags, "beta")
        self.assertEqual(beta + 2, next_release("1.2.0", tags, "stable")[2])
        with self.assertRaises(ValueError):
            next_release("1.2.0", tags + [tag], "beta")

    def test_return_stops_on_storage_change_even_after_revert(self):
        with tempfile.TemporaryDirectory() as folder:
            previous = Path.cwd()
            try:
                os.chdir(folder)

                def git(*args):
                    subprocess.run(["git", "-c", "user.name=Tests", "-c", "user.email=test@example.org",
                                    *args], check=True, capture_output=True)

                def change(path, content):
                    Path(path).write_text(content, encoding="utf-8")
                    git("add", "--", path)
                    git("commit", "-qm", "Fixture")

                git("init", "-q")
                Path(".github/scripts").mkdir(parents=True)
                change(".github/scripts/update_version.py", "# migration")
                git("tag", "1.2.0")
                tags = ["1.2.0"]
                change("Screen.kt", "fun draw() {}")
                self.assertEqual("1.2.0", return_source("1.2.1-beta.1", tags))
                change("Screen.kt", "fun draw() { db.execSQL(\"ALTER TABLE example ADD age INT\") }")
                self.assertFalse(return_source("1.2.1-beta.1", tags))
                git("tag", "test-1.2.1-beta.1")
                tags.append("test-1.2.1-beta.1")
                change("Screen.kt", "fun draw() {}")
                self.assertFalse(return_source("1.2.1-beta.2", tags))
                change("EpgDatabase.kt", "val version = 5")
                self.assertFalse(return_source("1.2.1-beta.1", ["1.2.0"]))
            finally:
                os.chdir(previous)

    def test_tests_then_hotfix_then_more_tests(self):
        tags = ["1.2.9", "1.2.10", "test-1.2.10-beta.40"]
        codes = []
        for n in range(1, 13):
            version, tag, code = next_release("1.3.0-beta.1", tags, "beta")
            self.assertEqual(f"1.2.11-beta.{n}", version)
            self.assertEqual("test-" + version, tag)
            tags.append(tag)
            codes.extend((code, code + 1))  # Beta then its optional Stable return APK
        version, tag, code = next_release("1.2.0-beta.8", tags, "stable")
        self.assertEqual("1.2.11", tag)
        codes.append(code)
        tags.append(tag)
        version, _, code = next_release("1.3.0", tags, "beta")
        self.assertEqual("1.2.12-beta.1", version)
        codes.append(code)
        self.assertEqual(sorted(set(codes)), codes)
        self.assertGreater(next_release("1.3.0", tags, "stable")[2], code)


if __name__ == "__main__":
    unittest.main()
