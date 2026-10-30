#!/usr/bin/env python3
"""Package the extension, then publish with GitLab's job token."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import urllib.error
import urllib.parse
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def run(*args, cwd=ROOT):
    subprocess.run(args, cwd=cwd, check=True)


def release_version(manifest, pipeline_iid):
    if not re.fullmatch(r"[1-9][0-9]*", pipeline_iid):
        raise ValueError("CI_PIPELINE_IID must be a positive integer")
    major, minor, *_ = manifest["version"].split(".")
    if any(int(part) > 65535 for part in (major, minor, pipeline_iid)):
        raise ValueError("Chrome version components must be at most 65535; start a new release numbering scheme")
    return f"{major}.{minor}.{pipeline_iid}"


def package_extension(destination, version):
    source = ROOT / "chrome-extension"
    manifest = json.loads((source / "manifest.json").read_text())
    manifest["version"] = version
    # Allow only runtime files. Excludes tests, tools, dependencies and local files.
    with zipfile.ZipFile(destination, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("manifest.json", json.dumps(manifest, indent=2) + "\n")
        for directory, suffix in (("scripts", ".js"), ("styles", ".css")):
            for path in sorted((source / directory).rglob(f"*{suffix}")):
                archive.write(path, path.relative_to(source))
    with zipfile.ZipFile(destination) as archive:
        if archive.testzip():
            raise RuntimeError("Corrupt extension archive")
        paths = [manifest["background"]["service_worker"]]
        for script in manifest["content_scripts"]:
            paths.extend(script.get("js", []) + script.get("css", []))
        for resources in manifest["web_accessible_resources"]:
            paths.extend(resources["resources"])
        if any(path not in archive.namelist() for path in paths):
            raise RuntimeError("A manifest resource is missing from the extension ZIP")


class GitLab:
    def __init__(self):
        self.base = f'{os.environ["CI_API_V4_URL"]}/projects/{os.environ["CI_PROJECT_ID"]}'
        self.token = os.environ["CI_JOB_TOKEN"]

    def request(self, method, path, data=None, missing_ok=False):
        headers = {"JOB-TOKEN": self.token}
        if isinstance(data, dict):
            headers["Content-Type"] = "application/json"
            data = json.dumps(data).encode()
        elif data is not None:
            headers["Content-Type"] = "application/octet-stream"
        request = urllib.request.Request(self.base + path, data, headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=180) as response:
                result = response.read()
                return json.loads(result) if "application/json" in response.headers.get("Content-Type", "") else result
        except urllib.error.HTTPError as error:
            if missing_ok and error.code == 404:
                return None
            # Never print credentials, response bodies or request headers.
            raise RuntimeError(f"GitLab {method} {path}: HTTP {error.code}") from None

    def existing_release(self, tag, sha):
        release = self.request("GET", f"/releases/{urllib.parse.quote(tag, safe='')}", missing_ok=True)
        if release is not None:
            if release["commit"]["id"] != sha:
                raise RuntimeError(f"Refusing to reuse {tag} for another commit")
            print(f"Release {tag} already exists for this commit; nothing to publish.")
            return True
        return False

    def publish(self, version, sha, assets):
        tag = f"v{version}"
        # A retry gets its own upload paths, avoiding duplicate-package settings and
        # partially uploaded files from an earlier failed job.
        package = f"/packages/generic/presenter-pal/{version}.{os.environ['CI_JOB_ID']}"
        links = []
        for asset in assets:
            path = f"{package}/{asset.name}"
            self.request("PUT", path, asset.read_bytes())
            links.append({"name": asset.name, "url": self.base + path, "link_type": "package"})
        self.request("POST", "/releases", {
            "name": f"Presenter Pal {tag}", "tag_name": tag, "ref": sha,
            "description": (
                f"Built from `{sha}` on branch `{os.environ['CI_COMMIT_REF_NAME']}`.\n\n"
                "Extract the extension ZIP and select its directory with Chrome's Load unpacked.\n\n"
                f"[Pipeline]({os.environ['CI_PIPELINE_URL']}). Checksums are included."
            ), "assets": {"links": links},
        })
        print(f"Published {tag}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--build-only", action="store_true", help="Build locally without publishing")
    parser.add_argument("--pipeline-iid", help="Local build number (with --build-only)")
    args = parser.parse_args()
    manifest = json.loads((ROOT / "chrome-extension/manifest.json").read_text())
    version = release_version(manifest, args.pipeline_iid or os.environ["CI_PIPELINE_IID"])
    api = None if args.build_only else GitLab()
    sha = os.environ.get("CI_COMMIT_SHA") or subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    if api and api.existing_release(f"v{version}", sha):
        return
    for command in ("node", "npm"):
        if not shutil.which(command):
            raise RuntimeError(f"Required tool missing: {command}")
    output = ROOT / "build/releases" / version
    output.mkdir(parents=True, exist_ok=True)
    run("npm", "ci", cwd=ROOT / "chrome-extension")
    run("npm", "test", cwd=ROOT / "chrome-extension")
    extension = output / f"presenter-pal-extension-{version}.zip"
    package_extension(extension, version)
    checksums = output / "SHA256SUMS"
    checksums.write_text("".join(f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n" for p in (extension,)))
    print(f"Built {version} in {output}")
    if api:
        api.publish(version, sha, (extension, checksums))


if __name__ == "__main__":
    main()
