import io
import json
from email.message import Message
from pathlib import Path
import tempfile
import unittest
import zipfile
from unittest.mock import patch
from urllib.error import HTTPError

import publish


def write_zip(path, names):
    with zipfile.ZipFile(path, "w") as archive:
        for name in names:
            archive.writestr(name, b"x")


class PublishTests(unittest.TestCase):
    def test_project_token_accepts_a_period(self):
        with tempfile.TemporaryDirectory() as directory:
            env_file = Path(directory) / ".env"
            env_file.write_text('GITLAB_PROJECT_ACCESS_TOKEN="glpat-example.suffix"\n')
            self.assertEqual(publish.project_token(env_file), "glpat-example.suffix")

    def test_uploads_all_assets_before_creating_the_tag_and_release(self):
        paths = []
        token = "test-project-token"
        sha = "a" * 40

        def respond(request, timeout):
            self.assertEqual(request.get_header("Private-token"), token)
            self.assertEqual(request.unredirected_hdrs["Private-token"], token)
            path = request.full_url.removeprefix(publish.PROJECT_API)
            paths.append((request.method, path, request.data))
            if request.method == "GET":
                raise HTTPError(request.full_url, 404, "not found", {}, io.BytesIO())
            response = io.BytesIO(json.dumps({"tag_name": "v0.4.1", "commit": {"id": sha}}).encode())
            response.headers = Message()
            response.headers["Content-Type"] = "application/json"
            return response

        names = ["extension.zip", "backend.jar", "SHA256SUMS"]
        with tempfile.TemporaryDirectory() as directory, patch.object(publish, "urlopen", side_effect=respond):
            assets = [Path(directory) / name for name in names]
            for asset in assets:
                asset.write_bytes(asset.name.encode())
            publish.GitLab(token).publish("v0.4.1", sha, "0.4.1-test", assets)

        self.assertEqual([method for method, _, _ in paths], ["PUT", "PUT", "PUT", "GET", "POST", "POST"])
        self.assertEqual(json.loads(paths[-2][2]), {"tag_name": "v0.4.1", "ref": sha})
        release = json.loads(paths[-1][2])
        self.assertEqual(release["ref"], sha)
        for name, upload, link in zip(names, paths, release["assets"]["links"]):
            self.assertEqual(upload[2], name.encode())
            self.assertEqual(link["name"], name)
            self.assertEqual(link["url"], publish.PROJECT_API + upload[1])

    def test_upload_failure_leaves_the_tag_and_release_uncreated(self):
        gitlab = publish.GitLab("test-project-token")
        with tempfile.TemporaryDirectory() as directory, patch.object(gitlab, "request") as request:
            asset = Path(directory) / "extension.zip"
            asset.write_bytes(b"zip")
            request.side_effect = RuntimeError("GitLab upload failed")
            with self.assertRaisesRegex(RuntimeError, "upload failed"):
                gitlab.publish("v0.4.1", "a" * 40, "0.4.1-test", [asset])
            request.assert_called_once_with("PUT", "/packages/generic/presenter-pal/0.4.1-test/extension.zip", b"zip")

    def test_existing_tag_at_another_commit_is_rejected(self):
        gitlab = publish.GitLab("test-project-token")
        with patch.object(gitlab, "request", return_value={"commit": {"id": "other"}}):
            with self.assertRaisesRegex(RuntimeError, "already points to another commit"):
                gitlab.verify_tag("v0.4.1", "a" * 40)


class IosSimulatorTests(unittest.TestCase):
    def package(self, names):
        with tempfile.TemporaryDirectory() as directory:
            app = Path(directory) / "PresenterPal.app"
            destination = Path(directory) / "ios.zip"
            run = lambda command, check: write_zip(destination, names)
            with patch.object(publish.subprocess, "run", side_effect=run) as ditto:
                publish.package_ios_simulator(app, destination)
            return ditto

    def test_packaged_zip_keeps_the_app_folder_and_uses_ditto(self):
        ditto = self.package(["PresenterPal.app/Info.plist", "PresenterPal.app/PresenterPal"])
        self.assertEqual(ditto.call_args.args[0][:5], ["ditto", "-c", "-k", "--norsrc", "--keepParent"])

    def test_zip_without_info_plist_or_with_appledouble_files_is_rejected(self):
        for names in (["PresenterPal.app/PresenterPal"],
                      ["PresenterPal.app/Info.plist", "PresenterPal.app/._PresenterPal"]):
            with self.assertRaisesRegex(RuntimeError, "corrupt or missing Info.plist"):
                self.package(names)

    def test_build_runs_xcodebuild_for_the_simulator_without_signing(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory)
            (source / "mobile/PresenterPal").mkdir(parents=True)
            destination = source / "ios.zip"
            with patch.object(publish.shutil, "which", return_value="/usr/bin/xcodebuild"), \
                    patch.object(publish, "ROOT", source), \
                    patch.object(publish, "package_ios_simulator") as package, \
                    patch.object(publish.subprocess, "run") as run:
                publish.build_ios_simulator(source, destination, "0.4.2", {"ANDROID_HOME": "/sdk"})
            command = run.call_args.args[0]
            self.assertEqual(command[0], "xcodebuild")
            for expected in ("iphonesimulator", "CODE_SIGNING_ALLOWED=NO", "MARKETING_VERSION=0.4.2"):
                self.assertIn(expected, command)
            package.assert_called_once_with(
                source / "ios-build/Build/Products/Debug-iphonesimulator/PresenterPal.app", destination)

    def test_build_needs_xcodebuild_and_an_android_sdk(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory)
            (source / "mobile/PresenterPal").mkdir(parents=True)
            with patch.object(publish.shutil, "which", return_value=None):
                with self.assertRaisesRegex(RuntimeError, "--skip-ios"):
                    publish.build_ios_simulator(source, source / "ios.zip", "0.4.2", {})
                with self.assertRaisesRegex(RuntimeError, "--skip-ios"):
                    publish.build_assets("a" * 40, "0.4.2", source / "out")
            with patch.object(publish.shutil, "which", return_value="/usr/bin/xcodebuild"), \
                    patch.object(publish, "ROOT", source):
                with self.assertRaisesRegex(RuntimeError, "ANDROID_HOME"):
                    publish.build_ios_simulator(source, source / "ios.zip", "0.4.2", {})

    def test_release_description_explains_the_ios_zip_only_when_it_is_attached(self):
        sha = "a" * 40
        plain = publish.release_description(sha, [Path("presenter-pal-extension-0.4.2.zip")])
        self.assertNotIn("simctl", plain)
        full = publish.release_description(sha, [Path("presenter-pal-ios-simulator-0.4.2.zip")])
        self.assertIn("xcrun simctl install booted PresenterPal.app", full)
        self.assertIn("not an IPA", full)
