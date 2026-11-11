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


def checksum_line(extension):
    return f"{hashlib.sha256(extension.read_bytes()).hexdigest()}  {extension.name}\n"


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
                if not result:
                    return None
                return json.loads(result) if "application/json" in response.headers.get("Content-Type", "") else result
        except urllib.error.HTTPError as error:
            status = error.code
            error.close()
            if missing_ok and status == 404:
                return None
            # Never print credentials, response bodies or request headers.
            raise RuntimeError(f"GitLab {method} {path}: HTTP {status}") from None

    def existing_release(self, tag, sha):
        release = self.request("GET", f"/releases/{urllib.parse.quote(tag, safe='')}", missing_ok=True)
        if release is not None:
            if release["commit"]["id"] != sha:
                raise RuntimeError(f"Refusing to reuse {tag} for another commit")
            print(f"Release {tag} already exists for this commit; resuming retention cleanup.")
            return True
        return False

    def list_all(self, path):
        # Snapshot every page before deleting, so pagination cannot skip records.
        records = []
        separator = "&" if "?" in path else "?"
        page = 1
        while True:
            batch = self.request("GET", f"{path}{separator}per_page=100&page={page}")
            if not isinstance(batch, list):
                raise RuntimeError("Expected a GitLab list response")
            records.extend(batch)
            if len(batch) < 100:
                return records
            page += 1

    def managed_release(self, item):
        tag = item.get("tag_name", "")
        match = re.fullmatch(r"v([0-9]+\.[0-9]+\.([0-9]+))", tag)
        if not match or item.get("name") != f"Presenter Pal {tag}":
            return None
        version, pipeline = match.groups()
        prefix = self.base + "/packages/generic/presenter-pal/"
        packages = set()
        files = set()
        for link in item.get("assets", {}).get("links", []):
            url = link.get("url", "")
            if not url.startswith(prefix):
                return None
            parts = url[len(prefix):].split("/")
            if len(parts) != 2 or not re.fullmatch(re.escape(version) + r"\.[0-9]+", parts[0]):
                return None
            packages.add(parts[0])
            files.add(parts[1])
        if len(packages) != 1 or not {f"presenter-pal-extension-{version}.zip", "SHA256SUMS"} <= files:
            return None
        return int(pipeline), next(iter(packages)), tag

    def prune(self, published_tag):
        releases = [managed for item in self.list_all("/releases")
                    if (managed := self.managed_release(item)) is not None]
        if not any(item[2] == published_tag for item in releases):
            raise RuntimeError("Published release not found; refusing cleanup")
        # Pipeline IID, not completion time, determines latest. An older queued
        # pipeline or retry must never remove a newer successful release.
        latest = max(releases, key=lambda item: (item[0], int(item[1].split(".")[-1])))
        packages = self.list_all("/packages?package_type=generic&package_name=presenter-pal")
        owned = [item for item in packages
                 if item.get("name") == "presenter-pal" and item.get("package_type") == "generic"
                 and re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+", item.get("version", ""))]
        if not any(item["version"] == latest[1] for item in owned):
            raise RuntimeError("Latest release package not found; refusing cleanup")
        for _, _, tag in releases:
            if tag != latest[2]:
                self.request("DELETE", f"/releases/{urllib.parse.quote(tag, safe='')}", missing_ok=True)
        for item in owned:
            if item["version"] != latest[1]:
                self.request("DELETE", f"/packages/{item['id']}", missing_ok=True)
        print(f"Retention complete: keeping {latest[2]} and package {latest[1]}")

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
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--build-only", action="store_true", help="Build without publishing")
    mode.add_argument("--publish-only", action="store_true", help="Publish the ZIP built by this pipeline")
    parser.add_argument("--pipeline-iid", help="Local build number (with --build-only)")
    args = parser.parse_args()
    manifest = json.loads((ROOT / "chrome-extension/manifest.json").read_text())
    version = release_version(manifest, args.pipeline_iid or os.environ["CI_PIPELINE_IID"])
    api = None if args.build_only else GitLab()
    if api:
        sha = os.environ.get("CI_COMMIT_SHA") or subprocess.check_output(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True
        ).strip()
        if api.existing_release(f"v{version}", sha):
            api.prune(f"v{version}")
            return
    output = ROOT / "build/releases" / version
    extension = output / f"presenter-pal-extension-{version}.zip"
    checksums = output / "SHA256SUMS"
    if args.publish_only:
        if not extension.is_file() or not checksums.is_file():
            raise RuntimeError("Expected extension ZIP and SHA256SUMS from extension_zip")
        if checksums.read_text() != checksum_line(extension):
            raise RuntimeError("Extension ZIP does not match SHA256SUMS")
    else:
        for command in ("node", "npm"):
            if not shutil.which(command):
                raise RuntimeError(f"Required tool missing: {command}")
        output.mkdir(parents=True, exist_ok=True)
        run("npm", "ci", cwd=ROOT / "chrome-extension")
        run("npm", "test", cwd=ROOT / "chrome-extension")
        package_extension(extension, version)
        checksums.write_text(checksum_line(extension))
        print(f"Built {version} in {output}")
    if api:
        api.publish(version, sha, (extension, checksums))
        api.prune(f"v{version}")


if __name__ == "__main__":
    main()
