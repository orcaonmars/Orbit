#!/usr/bin/env python3
"""Build the unsigned release APK twice from clean checkouts and compare the files byte for byte.

  python scripts/reproducible_build.py                       build the current commit twice and compare
  python scripts/reproducible_build.py compare A.apk B.apk   compare two files
  python scripts/reproducible_build.py compare --ignore-signature published.apk own.apk
                                                             compare a signed file with an unsigned one
  python scripts/reproducible_build.py self-test             check the comparison itself

Exit code: 0 when the files match, 1 when they differ, 2 when a file is missing or a build fails.
"""

import argparse
import contextlib
import hashlib
import io
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
APK = Path("app/build/outputs/apk/release/app-release-unsigned.apk")
MAX_LINES = 20


class Failure(Exception):
    """A missing file or a failed build: there is nothing to compare."""


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def differences(first, second):
    """Describe, one line per entry, how two APKs differ. Empty when no entry accounts for it."""
    try:
        with zipfile.ZipFile(io.BytesIO(first)) as a, zipfile.ZipFile(io.BytesIO(second)) as b:
            left = {entry.filename: entry for entry in a.infolist()}
            right = {entry.filename: entry for entry in b.infolist()}
            lines = [f"only in first: {name}" for name in left if name not in right]
            lines += [f"only in second: {name}" for name in right if name not in left]
            for name in left:
                if name not in right:
                    continue
                x, y = left[name], right[name]
                if a.read(x) != b.read(y):
                    lines.append(f"content: {name} ({x.file_size} and {y.file_size} bytes)")
                elif x.date_time != y.date_time:
                    lines.append(f"timestamp: {name}")
                elif (x.compress_type, x.compress_size) != (y.compress_type, y.compress_size):
                    lines.append(f"compression: {name}")
            if not lines and list(left) != list(right):
                lines.append("the entries are in a different order")
            return lines
    except (zipfile.BadZipFile, EOFError) as error:
        return [f"not a readable APK: {error}"]


def without_signature(data):
    """Take out the APK signing block, which sits just before the ZIP directory. Everything else stays as it is."""
    end = data.rfind(b"PK\5\6")
    if end < 0 or len(data) < end + 22:
        return data
    directory = struct.unpack_from("<I", data, end + 16)[0]
    if directory < 32 or data[directory - 16:directory] != b"APK Sig Block 42":
        return data
    start = directory - struct.unpack_from("<Q", data, directory - 24)[0] - 8
    if start < 0 or data[start:start + 8] != data[directory - 24:directory - 16]:
        return data
    return data[:start] + data[directory:end + 16] + struct.pack("<I", start) + data[end + 20:]


def compare(first, second, ignore_signature=False):
    for path in (first, second):
        if not path.is_file():
            raise Failure(f"File not found: {path}")
    a, b = first.read_bytes(), second.read_bytes()
    print(f"first   {sha256(a)}  {len(a)} bytes")
    print(f"second  {sha256(b)}  {len(b)} bytes")
    if ignore_signature:
        a, b = without_signature(a), without_signature(b)
    if a == b:
        print("Identical" + (" apart from the signature" if ignore_signature else "") + ": every byte matches.")
        return 0
    print("Different:")
    lines = differences(a, b) or ["every entry matches; only the ZIP structure around them differs"]
    for line in lines[:MAX_LINES]:
        print(f"  {line}")
    if len(lines) > MAX_LINES:
        print(f"  and {len(lines) - MAX_LINES} more")
    return 1


def run(command, cwd, env=None):
    result = subprocess.run([str(part) for part in command], cwd=cwd, env=env)
    if result.returncode:
        raise Failure(f"Command failed ({result.returncode}): {Path(str(command[0])).name}")


def sdk_folder():
    configured = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    properties = ROOT / "local.properties"
    if not configured and properties.is_file():
        for line in properties.read_text(encoding="utf-8").splitlines():
            if line.startswith("sdk.dir="):
                configured = line.split("=", 1)[1].strip().replace("\\:", ":").replace("\\\\", "\\")
    if not configured:
        raise Failure("Set ANDROID_HOME to the Android SDK folder.")
    return configured


def check_metadata(path, roots):
    """Check the uncompressed contents, including paths shared by both builds."""
    paths = set()
    for root in roots:
        folder = Path(root).absolute()
        paths.update((str(folder), folder.as_posix(), folder.as_uri()))
    markers = {s.encode(encoding) for s in paths for encoding in ("utf-8", "utf-16le")}
    with zipfile.ZipFile(path) as archive:
        for number, entry in enumerate(archive.infolist(), 1):
            # The pinned Android packager gives every entry this fixed DOS time.
            if entry.date_time != (1981, 1, 1, 1, 1, 2):
                raise Failure(f"Unexpected timestamp in APK entry {number}.")
            fields = (entry.filename.encode(), entry.comment, archive.read(entry))
            if any(marker in field for field in fields for marker in markers):
                raise Failure(f"Local build path in APK entry {number}.")


def build(commit, checkout, gradle_home, timezone, seed=None):
    """Build one clean checkout with a Gradle home of its own."""
    checkout.parent.mkdir(parents=True)
    run(["git", "clone", "--quiet", "--no-checkout", "--no-hardlinks", ROOT, checkout], ROOT)
    run(["git", "-c", "advice.detachedHead=false", "checkout", "--quiet", "--detach", commit], checkout)
    run(["git", "submodule", "update", "--init", "--depth", "1", "--", "engine-llama/vendor/llama.cpp"], checkout)
    # Signing variables would produce a signed file; Gradle options could switch a cache back on.
    env = {key: value for key, value in os.environ.items()
           if not key.startswith(("ORBIT_SIGNING_", "ORG_GRADLE_PROJECT_"))
           and key not in ("GRADLE_OPTS", "GRADLE_RO_DEP_CACHE")}
    epoch = subprocess.check_output(["git", "show", "-s", "--format=%ct", commit], cwd=checkout, text=True).strip()
    env.update(GRADLE_USER_HOME=str(gradle_home), ANDROID_HOME=sdk_folder(), TZ=timezone, SOURCE_DATE_EPOCH=epoch)
    if seed:
        # Reuse downloads only. Nothing Gradle built or transformed is under these two folders.
        shutil.copytree(seed / "wrapper", gradle_home / "wrapper")
        env["GRADLE_RO_DEP_CACHE"] = str(seed / "caches")
    launcher = [checkout / "gradlew.bat"] if os.name == "nt" else ["bash", "gradlew"]
    run([*launcher, f"-Dorg.gradle.jvmargs=-Xmx4096m -Dfile.encoding=UTF-8 -Duser.timezone={timezone}",
         "--no-daemon", "--no-build-cache", "--no-configuration-cache", "--max-workers=2", "--console=plain",
         ":app:assembleRelease"], checkout, env)
    roots = [checkout, gradle_home, Path.home(), env["ANDROID_HOME"]]
    roots.extend(env[key] for key in ("JAVA_HOME", "GRADLE_RO_DEP_CACHE") if env.get(key))
    check_metadata(checkout / APK, roots)
    return checkout / APK


def build_twice(work):
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    if subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT, text=True).strip():
        print("Note: uncommitted changes are left out. Only the commit is built.")
    print(f"Commit {commit}", flush=True)
    # The folders differ in name and depth, and the time zones differ, so either one leaking into the APK shows up.
    homes = work / "gradle-1", work / "gradle-2"
    first = build(commit, work / "one" / "Orbit", homes[0], "UTC")
    second = build(commit, work / "two" / "another-folder" / "Orbit-second", homes[1], "Pacific/Auckland", homes[0])
    return compare(first, second)


def self_test():
    def apk(entries, day=1):
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w") as archive:
            for name, content in entries:
                archive.writestr(zipfile.ZipInfo(name, (1981, 1, day, 1, 1, 2)), content)
        return data.getvalue()

    base = [("classes.dex", b"one"), ("assets/a.txt", b"text")]
    many = [(f"file-{number}", b"x") for number in range(30)]
    cases = [
        ("same", apk(base), apk(base), 0, "Identical"),
        ("content", apk(base), apk([base[0], ("assets/a.txt", b"other")]), 1, "content: assets/a.txt (4 and 5 bytes)"),
        ("extra entry", apk(base), apk([*base, ("extra", b"")]), 1, "only in second: extra"),
        ("missing entry", apk(base), apk(base[:1]), 1, "only in first: assets/a.txt"),
        ("timestamp", apk(base), apk(base, day=2), 1, "timestamp: classes.dex"),
        ("order", apk(base), apk(base[::-1]), 1, "different order"),
        ("trailing byte", apk(base), apk(base) + b"\0", 1, "Different:"),
        ("not an APK", apk(base), b"broken", 1, "not a readable APK"),
        ("long list", apk(base), apk([*base, *many]), 1, "and 10 more"),
    ]
    with tempfile.TemporaryDirectory() as directory:
        first, second = Path(directory, "first.apk"), Path(directory, "second.apk")
        # Two builds can agree even if both contain the same SDK path or timestamp.
        sdk = Path(directory, "local sdk")
        first.write_bytes(apk(base))
        check_metadata(first, [sdk])
        for label, sample in (
            ("build time", apk(base, day=2)),
            ("SDK path", apk([("classes.dex", str(sdk).encode())])),
            ("resource path", apk([("resources.arsc", sdk.as_posix().encode("utf-16le"))])),
            ("encoded path", apk([("assets/source", sdk.as_uri().encode())])),
        ):
            first.write_bytes(sample)
            try:
                check_metadata(first, [sdk])
            except Failure:
                continue
            raise SystemExit(f"Self-test failed to detect {label}.")
        for name, a, b, wanted, text in cases:
            first.write_bytes(a)
            second.write_bytes(b)
            output = io.StringIO()
            with contextlib.redirect_stdout(output):
                code = compare(first, second)
            if code != wanted or text not in output.getvalue():
                raise SystemExit(f"Self-test failed: {name}\n{output.getvalue()}")
        # A signing block holds its size, the signatures, its size again and a marker.
        plain = apk(base)
        end = plain.rfind(b"PK\5\6")
        directory = struct.unpack_from("<I", plain, end + 16)[0]
        size = struct.pack("<Q", 40)
        block = size + b"0123456789abcdef" + size + b"APK Sig Block 42"
        signed = plain[:directory] + block + plain[directory:end + 16] + struct.pack("<I", directory + len(block)) + plain[end + 20:]
        first.write_bytes(signed)
        for content, ignore, wanted in ((plain, True, 0), (plain, False, 1), (apk(base, day=2), True, 1)):
            second.write_bytes(content)
            with contextlib.redirect_stdout(io.StringIO()):
                if compare(first, second, ignore) != wanted:
                    raise SystemExit("Self-test failed: signed file")
        second.unlink()
        for paths in ((first, second), (second, first)):
            with contextlib.redirect_stderr(io.StringIO()):
                if main(["compare", *map(str, paths)]) != 2:
                    raise SystemExit("Self-test failed: a missing file must not pass")
    print("Comparison self-test passed.")
    return 0


def main(arguments=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--work", type=Path, help="build in this new folder and keep it (default: a temporary folder)")
    commands = parser.add_subparsers(dest="command")
    commands.add_parser("self-test")
    pair = commands.add_parser("compare")
    pair.add_argument("--ignore-signature", action="store_true", help="leave the APK signing block out")
    pair.add_argument("first", type=Path)
    pair.add_argument("second", type=Path)
    options = parser.parse_args(arguments)
    try:
        if options.command == "self-test":
            return self_test()
        if options.command == "compare":
            return compare(options.first, options.second, options.ignore_signature)
        if options.work:
            options.work.mkdir(parents=True)
            return build_twice(options.work.resolve())
        with tempfile.TemporaryDirectory(prefix="orbit-", ignore_cleanup_errors=True) as directory:
            return build_twice(Path(directory).resolve())
    except (Failure, OSError) as error:
        print(f"error: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
