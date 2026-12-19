# Copyright (C) 2026 ghbarker
# Originally developed for Nuvio + IPTV
# https://github.com/homelessbrian/NuvioPlusIPTV
# SPDX-License-Identifier: GPL-3.0-only

"""Prepare optional Stable returns from verified public assets, without Gradle."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tempfile
from zipfile import ZipFile

from update_version import next_release

APP = "NuvioPlusIPTV"
PACKAGE = "com.nuvio.livetv"
SOURCE = "openvpn2-corresponding-source.tar.gz"


def version_manifest(data, old, new):
    """Change only the typed android:versionCode on the binary XML root."""
    # Android ResourceTypes.h: ResChunk_header, ResXMLTree_node, ResXMLTree_attrExt.
    if struct.unpack_from("<HHI", data) != (3, 8, len(data)) or new <= old:
        raise ValueError("Unexpected manifest or version order")
    pos = 8
    ids = ()
    while pos < len(data):
        kind, header, size = struct.unpack_from("<HHI", data, pos)
        if not 8 <= header <= size <= len(data) - pos:
            raise ValueError("Malformed manifest chunk")
        if kind == 0x0180:  # RES_XML_RESOURCE_MAP_TYPE
            ids = struct.unpack("<" + "I" * ((size - header) // 4), data[pos + header:pos + size])
        if kind == 0x0102:  # First start element is the manifest.
            ext = pos + header
            start, stride, count = struct.unpack_from("<HHH", data, ext + 8)
            if start < 20 or stride != 20 or ext + start + stride * count > pos + size:
                raise ValueError("Unexpected manifest attributes")
            for i in range(count):
                attr = ext + start + stride * i
                name = struct.unpack_from("<I", data, attr + 4)[0]
                if name < len(ids) and ids[name] == 0x0101021B:  # android.R.attr.versionCode
                    if struct.unpack_from("<IHBBI", data, attr + 8) != (0xFFFFFFFF, 8, 0, 0x10, old):
                        raise ValueError("Unexpected Stable version code")
                    return data[:attr + 16] + struct.pack("<I", new) + data[attr + 20:]
            break
        pos += size
    raise ValueError("Missing android:versionCode")


def repack(source, target, old, new):
    with ZipFile(source) as src, ZipFile(target, "w") as dst:
        if len(set(src.namelist())) != len(src.infolist()):
            raise ValueError("Duplicate APK entries")
        manifest = version_manifest(src.read("AndroidManifest.xml"), old, new)
        for item in src.infolist():
            if re.fullmatch(r"META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))", item.filename, re.I):
                continue
            # Discard old alignment padding. Keep compression, notably for native libraries.
            item.extra = b""
            if item.filename == "AndroidManifest.xml":
                dst.writestr(item, manifest)
            else:
                with src.open(item) as reader, dst.open(item, "w") as writer:
                    shutil.copyfileobj(reader, writer, 1024 * 1024)


def run(*args):
    return subprocess.check_output(args, text=True, encoding="utf-8")


def verify(tools, apk, version, code):
    certs = run(tools / "apksigner", "verify", "--print-certs", apk)
    digests = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})$", certs, re.M)
    info = run(tools / "aapt", "dump", "badging", apk)
    expected = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
    if len(digests) != 1 or not info.startswith(expected):
        raise ValueError("Unexpected signing identity, package or version")
    return digests[0], re.findall(r"^native-code:.*$", info, re.M)


def sign_copy(tools, source, output, old, new, work):
    raw, aligned = work / "unsigned.apk", work / "aligned.apk"
    repack(source, raw, old, new)
    run(tools / "zipalign", "-f", "-P", "16", "4", raw, aligned)
    run(tools / "apksigner", "sign", "--ks", os.environ["NUVIO_RELEASE_STORE_FILE"],
        "--ks-key-alias", os.environ["NUVIO_RELEASE_KEY_ALIAS"],
        "--ks-pass", "env:NUVIO_RELEASE_STORE_PASSWORD", "--key-pass", "env:NUVIO_RELEASE_KEY_PASSWORD",
        "--v4-signing-enabled", "false", "--out", output, aligned)
    run(tools / "zipalign", "-c", "-P", "16", "4", output)


def download(asset, path):
    with path.open("wb") as out:
        subprocess.run(["gh", "api", "-H", "Accept: application/octet-stream",
                        f"repos/{os.environ['GITHUB_REPOSITORY']}/releases/assets/{int(asset['id'])}"], stdout=out, check=True)
    with path.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    if asset.get("digest") != "sha256:" + digest:
        raise ValueError("Missing or mismatched Stable release digest")


def prepare(stable, beta, code, tools, out, work):
    old = next_release(stable, [], "stable")[2]
    first, _, first_code = next_release(stable, [stable], "beta")
    prefix, _, number = beta.rpartition("-beta.")
    if (prefix != first.split("-")[0] or not re.fullmatch(r"[1-9]\d{0,2}", number)
            or int(number) > 499 or code != first_code + int(number) * 2 - 1):
        raise ValueError("Inconsistent Stable and Beta versions")
    release = json.loads(run("gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/releases/tags/{stable}"))
    if release["draft"] or release["prerelease"] or release["tag_name"] != stable:
        raise ValueError("Expected a published Stable release")
    assets = {a["name"]: a for a in release["assets"]}
    stage = work / "ready"
    stage.mkdir()
    download(assets[SOURCE], stage / ("stable-" + SOURCE))
    prefix = f"{APP}-{beta}-"
    apks = list(out.glob(prefix + "*.apk"))
    if not apks:
        raise ValueError("No Beta APKs")
    for apk in apks:
        suffix = apk.name.removeprefix(prefix)
        expected = verify(tools, apk, beta, code - 1)
        source = work / "published.apk"
        download(assets[f"{APP}-{stable}-{suffix}"], source)
        if verify(tools, source, stable, old) != expected:
            raise ValueError("Stable and Beta signing certificates or ABIs differ")
        result = stage / f"stable-return-{stable}-for-{beta}-{suffix}"
        sign_copy(tools, source, result, old, code, work)
        if verify(tools, result, stable, code) != expected:
            raise ValueError("Incompatible Stable return APK")
    # Publish only a complete, verified set. Work and output share a filesystem.
    stage.rename(out / "returns")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(dir="out") as folder:
        prepare(os.environ["STABLE"], os.environ["BETA"], int(os.environ["CODE"]),
                Path(os.environ["BUILD_TOOLS"]), Path("out"), Path(folder))
