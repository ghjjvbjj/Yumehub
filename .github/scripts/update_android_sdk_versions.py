#!/usr/bin/env python3
import argparse
import json
import os
import re
import sys
import tomllib
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
CATALOG = ROOT / "gradle/libs.versions.toml"
GLASMIO_BUILD = ROOT / "third_party/glasmio/glasmio-glass/build.gradle.kts"


def version_key(version):
    return tuple(int(part) for part in version.split("."))


def android_sdk_versions(readme):
    rows = {}
    for line in readme.splitlines():
        if line.startswith("| Android SDK Build-tools"):
            rows["build_tools"] = line.split("|")[2]
        elif line.startswith("| Android SDK Platforms"):
            rows["platforms"] = line.split("|")[2]
        elif line.startswith("| CMake "):
            rows["cmake"] = line.split("|")[2]
        elif line.startswith("| NDK "):
            rows["ndk"] = line.split("|")[2]

    required = {"build_tools", "platforms", "cmake", "ndk"}
    if required - rows.keys():
        raise ValueError(f"Android SDK inventory is missing: {sorted(required - rows.keys())}")

    build_tools = re.findall(r"(?<![\d.])\d+(?:\.\d+){2}(?![\d.])", rows["build_tools"])
    cmake = re.findall(r"(?<![\d.])\d+(?:\.\d+){1,2}(?![\d.])", rows["cmake"])
    ndk = re.findall(r"(?<![\d.])\d+\.\d+\.\d+(?![\d.])", rows["ndk"])
    platforms = re.findall(r"android-(\d+)(?:\.(\d+))?(?=\s|<br>|$|\()", rows["platforms"])

    if not build_tools or not cmake or not ndk or not platforms:
        raise ValueError("Could not determine all stable Android SDK package versions")

    platform_major, platform_minor = max(
        ((int(major), int(minor or 0)) for major, minor in platforms)
    )
    return {
        "androidCompileSdk": str(platform_major),
        "androidCompileSdkMinor": str(platform_minor),
        "androidBuildTools": max(build_tools, key=version_key),
        "androidNdk": max(ndk, key=version_key),
        "androidCmake": max(cmake, key=version_key),
    }


def write_catalog_versions(versions):
    original = CATALOG.read_text()
    content = original
    for key, value in versions.items():
        pattern = re.compile(rf"(?m)^({re.escape(key)}\s*=\s*)\"[^\"]*\"$")
        content, replacements = pattern.subn(rf'\g<1>"{value}"', content)
        if replacements != 1:
            raise ValueError(f"Expected exactly one version entry for {key}; found {replacements}")
    if content != original:
        CATALOG.write_text(content)
        return True
    return False


def write_github_output(path):
    catalog = tomllib.loads(CATALOG.read_text())["versions"]
    platform = catalog["androidCompileSdk"]
    minor = catalog["androidCompileSdkMinor"]
    platform_id = f"{platform}.{minor}" if minor != "0" else platform

    glasmio = GLASMIO_BUILD.read_text()
    match = re.search(
        r'externalNativeBuild\s*\{\s*cmake\s*\{[^}]*?\bversion\s*=\s*"([^"]+)"',
        glasmio,
        re.DOTALL,
    )
    if not match:
        raise ValueError(f"Could not find Glasmio's pinned CMake version in {GLASMIO_BUILD}")

    outputs = {
        "platform": platform_id,
        "build_tools": catalog["androidBuildTools"],
        "ndk": catalog["androidNdk"],
        "cmake": catalog["androidCmake"],
        "glasmio_cmake": match.group(1),
    }
    with Path(path).open("a") as output:
        for key, value in outputs.items():
            output.write(f"{key}={value}\n")
    print(json.dumps(outputs, sort_keys=True))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--write-output", metavar="GITHUB_OUTPUT")
    args = parser.parse_args()

    if args.write_output:
        write_github_output(args.write_output)
        return

    versions = android_sdk_versions(sys.stdin.read())
    changed = write_catalog_versions(versions)

    output = Path(os.environ["GITHUB_OUTPUT"])
    output.write_text(f"changed={str(changed).lower()}\n")
    print(json.dumps(versions, sort_keys=True))


if __name__ == "__main__":
    main()
