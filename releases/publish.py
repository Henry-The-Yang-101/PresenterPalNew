#!/usr/bin/env python3
"""Build Presenter Pal and publish a versioned GitLab release on demand."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from urllib.error import HTTPError, URLError
from urllib.parse import quote
from urllib.request import Request, urlopen
from uuid import uuid4
import zipfile


ROOT = Path(__file__).resolve().parents[1]
PROJECT_URL = "https://git.uwaterloo.ca/h74yang/cs346project"
PROJECT_API = "https://git.uwaterloo.ca/api/v4/projects/" + quote("h74yang/cs346project", safe="")
TOKEN_NAME = "GITLAB_PROJECT_ACCESS_TOKEN"


def release_version(value):
    if not re.fullmatch(r"(?:0|[1-9][0-9]{0,4})(?:\.(?:0|[1-9][0-9]{0,4})){2}", value):
        raise argparse.ArgumentTypeError("use a version like 0.4.1 with no leading zeroes")
    parts = tuple(map(int, value.split(".")))
    if not any(parts) or max(parts) > 65535:
        raise argparse.ArgumentTypeError("Chrome version components must be 0–65535 and cannot all be zero")
    return value


def project_token(path):
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except FileNotFoundError:
        raise RuntimeError(f"Add {TOKEN_NAME} to {path}") from None
    for line in lines:
        key, separator, value = line.strip().removeprefix("export ").partition("=")
        if separator and key.strip() == TOKEN_NAME:
            value = value.strip()
            if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
                value = value[1:-1]
            if re.fullmatch(r"[A-Za-z0-9_.-]+", value):
                return value
            break
    raise RuntimeError(f"Set {TOKEN_NAME} to a valid project access token in {path}")


def package_extension(source, destination, version):
    manifest = json.loads((source / "manifest.json").read_text())
    manifest["version"] = version
    with zipfile.ZipFile(destination, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("manifest.json", json.dumps(manifest, indent=2) + "\n")
        for directory, suffix in (("scripts", ".js"), ("styles", ".css")):
            for path in sorted((source / directory).rglob(f"*{suffix}")):
                archive.write(path, path.relative_to(source))
    with zipfile.ZipFile(destination) as archive:
        paths = [manifest["background"]["service_worker"]]
        for script in manifest["content_scripts"]:
            paths.extend(script.get("js", []) + script.get("css", []))
        for resources in manifest["web_accessible_resources"]:
            paths.extend(resources["resources"])
        if archive.testzip() or not set(paths).issubset(archive.namelist()):
            raise RuntimeError("The extension ZIP is corrupt or missing a manifest resource")


def java_environment():
    environment = os.environ.copy()
    if sys.platform == "darwin" and not environment.get("JAVA_HOME"):
        environment["JAVA_HOME"] = subprocess.check_output(
            ["/usr/libexec/java_home", "-v", "21"], text=True
        ).strip()
    return environment


def package_ios_simulator(app, destination):
    """Zip the .app bundle without AppleDouble (._*) files; macOS adds them for extended attributes otherwise."""
    subprocess.run(["ditto", "-c", "-k", "--norsrc", "--keepParent", str(app), str(destination)], check=True)
    with zipfile.ZipFile(destination) as archive:
        names = archive.namelist()
        if archive.testzip() or f"{app.name}/Info.plist" not in names or any("/._" in name for name in names):
            raise RuntimeError("The iOS simulator ZIP is corrupt or missing Info.plist")


def build_ios_simulator(source, destination, version, environment):
    """Build the Debug app for the iOS Simulator from the archived source. Needs macOS and Xcode."""
    if not shutil.which("xcodebuild"):
        raise RuntimeError("xcodebuild was not found. Build on a Mac with Xcode, or pass --skip-ios")
    mobile = source / "mobile/PresenterPal"
    # local.properties is ignored by Git, so the archive has none; Gradle needs the Android SDK location.
    local_properties = ROOT / "mobile/PresenterPal/local.properties"
    if local_properties.exists():
        shutil.copyfile(local_properties, mobile / "local.properties")
    elif not environment.get("ANDROID_HOME"):
        raise RuntimeError("Set ANDROID_HOME or create mobile/PresenterPal/local.properties with sdk.dir, "
                           "or pass --skip-ios")
    derived = source / "ios-build"
    subprocess.run([
        "xcodebuild", "-project", str(mobile / "iosApp/iosApp.xcodeproj"), "-scheme", "iosApp",
        "-configuration", "Debug", "-sdk", "iphonesimulator", "-destination", "generic/platform=iOS Simulator",
        "-derivedDataPath", str(derived), "CODE_SIGNING_ALLOWED=NO", f"MARKETING_VERSION={version}", "build",
    ], cwd=mobile, env=environment, check=True)
    package_ios_simulator(derived / "Build/Products/Debug-iphonesimulator/PresenterPal.app", destination)


def build_assets(sha, version, output, include_ios=True):
    if include_ios and not shutil.which("xcodebuild"):
        # Fail before the long extension and backend builds, not after them.
        raise RuntimeError("xcodebuild was not found. Build on a Mac with Xcode, or pass --skip-ios")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as temporary:
        staging = Path(temporary)
        source = staging / "source"
        source.mkdir()
        with tempfile.TemporaryFile() as snapshot:
            paths = ["chrome-extension", "backend"] + (["mobile/PresenterPal"] if include_ios else [])
            subprocess.run(["git", "archive", sha, *paths],
                           cwd=ROOT, stdout=snapshot, check=True)
            snapshot.seek(0)
            with tarfile.open(fileobj=snapshot) as archive:
                archive.extractall(source, filter="data")

        extension_source = source / "chrome-extension"
        subprocess.run(["npm", "ci"], cwd=extension_source, check=True)
        subprocess.run(["npm", "test"], cwd=extension_source, check=True)

        backend = source / "backend"
        environment = java_environment()
        subprocess.run([
            "bash", "./gradlew", "--no-daemon", "-Pkotlin.compiler.execution.strategy=in-process",
            "-Pkotlin.incremental=false", "test", "shadowJar", "--console=plain",
        ], cwd=backend, env=environment, check=True)

        assets = staging / "assets"
        assets.mkdir()
        extension = assets / f"presenter-pal-extension-{version}.zip"
        jar = assets / f"presenter-pal-backend-{version}.jar"
        package_extension(extension_source, extension, version)
        shutil.copyfile(backend / "build/libs/backend-all.jar", jar)
        with zipfile.ZipFile(jar) as archive:
            if "application.yaml" not in archive.namelist() or archive.testzip():
                raise RuntimeError("The backend JAR is corrupt or missing application.yaml")
        files = [extension, jar]
        if include_ios:
            ios = assets / f"presenter-pal-ios-simulator-{version}.zip"
            build_ios_simulator(source, ios, version, environment)
            files.append(ios)
        (assets / "SHA256SUMS").write_text("".join(
            f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}\n" for path in files
        ))
        assets.rename(output)
    return [output / name for name in [*(path.name for path in files), "SHA256SUMS"]]


def release_description(sha, assets):
    text = (
        f"Built from commit `{sha}`. Verify the downloads with `SHA256SUMS`.\n\n"
        "Extract the extension ZIP and select its directory with Chrome's **Load unpacked**. "
        "The backend JAR runs with Java 21."
    )
    if any(asset.name.startswith("presenter-pal-ios-simulator-") for asset in assets):
        text += (
            "\n\nThe iOS ZIP is a Debug build for the Simulator on Apple Silicon Macs. Extract it, boot a "
            "simulator in Xcode, then run `xcrun simctl install booted PresenterPal.app` and "
            "`xcrun simctl launch booted com.presenterpal.app.PresenterPal`. It is not an IPA and cannot be "
            "installed on an iPhone."
        )
    return text


class GitLab:
    def __init__(self, token):
        self.token = token

    def request(self, method, path, data=None, missing_ok=False):
        headers = {}
        if isinstance(data, dict):
            headers["Content-Type"] = "application/json"
            data = json.dumps(data).encode()
        elif data is not None:
            headers["Content-Type"] = "application/octet-stream"
        request = Request(PROJECT_API + path, data=data, headers=headers, method=method)
        request.add_unredirected_header("Private-token", self.token)
        try:
            with urlopen(request, timeout=180) as response:
                body = response.read()
                return json.loads(body) if body and response.headers.get_content_type() == "application/json" else None
        except HTTPError as error:
            error.close()
            if missing_ok and error.code == 404:
                return None
            raise RuntimeError(f"GitLab {method} {path} returned HTTP {error.code}") from None
        except URLError:
            raise RuntimeError(f"Could not complete GitLab {method} {path}") from None

    def existing_release(self, tag, sha):
        release = self.request("GET", f"/releases/{tag}", missing_ok=True)
        if release and release["commit"]["id"] != sha:
            raise RuntimeError(f"GitLab release {tag} already points to another commit")
        return release is not None

    def verify_tag(self, tag, sha):
        existing = self.request("GET", f"/repository/tags/{tag}", missing_ok=True)
        if existing and existing["commit"]["id"] != sha:
            raise RuntimeError(f"Git tag {tag} already points to another commit")
        return existing is not None

    def publish(self, tag, sha, package_version, assets):
        links = []
        for asset in assets:
            path = f"/packages/generic/presenter-pal/{package_version}/{asset.name}"
            self.request("PUT", path, asset.read_bytes())
            links.append({"name": asset.name, "url": PROJECT_API + path, "link_type": "package"})

        if not self.verify_tag(tag, sha):
            created = self.request("POST", "/repository/tags", {"tag_name": tag, "ref": sha})
            if created["commit"]["id"] != sha:
                raise RuntimeError(f"GitLab created {tag} at an unexpected commit")
        release = self.request("POST", "/releases", {
            "name": f"Presenter Pal {tag}", "tag_name": tag, "ref": sha,
            "description": release_description(sha, assets),
            "assets": {"links": links},
        })
        if not release or release["tag_name"] != tag or release["commit"]["id"] != sha:
            raise RuntimeError(f"GitLab did not confirm {tag} at the expected commit")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version", type=release_version, help="release version, for example 0.4.1")
    parser.add_argument("--build-only", action="store_true", help="build artifacts without contacting GitLab")
    parser.add_argument("--skip-ios", action="store_true",
                        help="leave out the iOS Simulator build (needs macOS with Xcode otherwise)")
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env",
                        help="token file (defaults to .env at the root of this checkout)")
    args = parser.parse_args()
    version = args.version
    sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    tag = f"v{version}"
    release_url = f"{PROJECT_URL}/-/releases/{tag}"
    gitlab = None
    if not args.build_only:
        gitlab = GitLab(project_token(args.env_file))
        if gitlab.existing_release(tag, sha):
            print(f"Already published: {release_url}")
            return
        gitlab.verify_tag(tag, sha)
        if gitlab.request("GET", f"/repository/commits/{sha}", missing_ok=True) is None:
            raise RuntimeError(f"Push commit {sha[:12]} to {PROJECT_URL} before publishing")

    package_version = f"{version}-{uuid4().hex[:12]}"
    output = ROOT / "build/releases" / package_version
    print(f"Building {tag} from committed source at {sha[:12]}", flush=True)
    assets = build_assets(sha, version, output, include_ios=not args.skip_ios)
    print(f"Artifacts: {output}", flush=True)
    if gitlab:
        gitlab.publish(tag, sha, package_version, assets)
        print(f"Published: {release_url}")


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, subprocess.CalledProcessError, zipfile.BadZipFile) as error:
        sys.exit(f"Release failed: {error}")
