# Copyright (C) 2026 ghbarker
# Originally developed for Nuvio + IPTV
# https://github.com/homelessbrian/NuvioPlusIPTV
# SPDX-License-Identifier: GPL-3.0-only

import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import stable_return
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
                change(".github/scripts/stable_return.py", "# migration")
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

    def test_repack_changes_only_the_manifest_code_and_keeps_native_storage(self):
        import struct
        from zipfile import ZIP_STORED, ZipFile


        # Binary XML resource map, root start element, typed versionCode and a
        # second integer with the identical value. A byte search could edit both.
        old, new = 102000999, 102001002
        def manifest(code):
            ids = struct.pack("<HHIII", 0x180, 8, 16, 0x0101021B, 0x01010000)
            node = struct.pack("<HHIII", 0x102, 16, 76, 1, 0xFFFFFFFF)
            root = struct.pack("<IIHHHHHH", 0xFFFFFFFF, 2, 20, 20, 2, 0, 0, 0)
            def attribute(index, value):
                return struct.pack("<IIIHBBI", 3, index, 0xFFFFFFFF, 8, 0, 0x10, value)
            data = ids + node + root + attribute(1, old) + attribute(0, code)
            return struct.pack("<HHI", 3, 8, 8 + len(data)) + data

        with tempfile.TemporaryDirectory() as folder:
            src, dst = Path(folder) / "stable.apk", Path(folder) / "return.apk"
            with ZipFile(src, "w") as apk:
                apk.writestr("AndroidManifest.xml", manifest(old))
                apk.writestr("META-INF/CERT.SF", b"old signature")
                apk.writestr("META-INF/services/example", b"provider")
                apk.writestr("lib/arm64-v8a/test.so", b"native", ZIP_STORED)
            stable_return.repack(src, dst, old, new)
            with ZipFile(dst) as apk:
                self.assertEqual(manifest(new), apk.read("AndroidManifest.xml"))
                self.assertNotIn("META-INF/CERT.SF", apk.namelist())
                self.assertEqual(b"provider", apk.read("META-INF/services/example"))
                self.assertEqual(ZIP_STORED, apk.getinfo("lib/arm64-v8a/test.so").compress_type)
                self.assertEqual(b"native", apk.read("lib/arm64-v8a/test.so"))
            with ZipFile(src) as apk:
                self.assertEqual(manifest(old), apk.read("AndroidManifest.xml"))
        for data in (manifest(old + 1), manifest(old)[:-1], manifest(old)[:8] + bytes(92)):
            with self.assertRaises(ValueError):
                stable_return.version_manifest(data, old, new)
        with self.assertRaises(ValueError):
            stable_return.version_manifest(manifest(old), old, old - 1)

    def test_return_never_publishes_a_partial_set(self):
        stable, beta = "1.2.0", "1.2.1-beta.1"
        app = stable_return.APP
        suffixes = ("arm64-v8a-release.apk", "x86_64-release.apk")
        release = dict(tag_name=stable, draft=False, prerelease=False, assets=[
            {"name": stable_return.SOURCE}, *({"name": f"{app}-{stable}-{s}"} for s in suffixes)
        ])
        with tempfile.TemporaryDirectory() as folder, patch("stable_return.os.environ", {"GITHUB_REPOSITORY": "test/repo"}):
            out = Path(folder)
            for suffix in suffixes:
                (out / f"{app}-{beta}-{suffix}").touch()

            def sign(tools, src, target, old, new, work):
                target.touch()

            # First variant verifies. The second has a different signing identity.
            with patch.object(stable_return, "run", return_value=json.dumps(release)), \
                    patch.object(stable_return, "download"), \
                    patch.object(stable_return, "verify", side_effect=["a", "a", "a", "a", "b"]), \
                    patch.object(stable_return, "sign_copy", side_effect=sign) as signed, \
                    tempfile.TemporaryDirectory(dir=out) as work:
                with self.assertRaisesRegex(ValueError, "certificates or ABIs"):
                    stable_return.prepare(stable, beta, 102001002, Path("tools"), out, Path(work))
                signed.assert_called_once()
            self.assertFalse((out / "returns").exists())
            self.assertFalse(list(out.glob("stable-return-*.apk")))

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
