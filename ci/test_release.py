import importlib.util
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import urllib.error
import zipfile

spec = importlib.util.spec_from_file_location("release", Path(__file__).with_name("release.py"))
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)


class ReleaseTests(unittest.TestCase):
    def test_numbering_is_stable_and_invalid_numbers_fail(self):
        self.assertEqual(release.release_version({"version": "0.4.0"}, "123"), "0.4.123")
        for number in ("", "0", "-1", "1.2", "abc", "65536"):
            with self.assertRaises(ValueError):
                release.release_version({"version": "0.4.0"}, number)

    def test_extension_has_runtime_files_and_stamped_version(self):
        original = (release.ROOT / "chrome-extension/manifest.json").read_bytes()
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "extension.zip"
            release.package_extension(path, "0.4.123")
            with zipfile.ZipFile(path) as archive:
                names = archive.namelist()
                self.assertEqual(json.loads(archive.read("manifest.json"))["version"], "0.4.123")
                self.assertIn("scripts/connection.js", names)
                self.assertFalse(any("node_modules" in name or "test" in name or name.endswith(".mjs") for name in names))
        self.assertEqual((release.ROOT / "chrome-extension/manifest.json").read_bytes(), original)

    @patch.dict(os.environ, {"CI_PIPELINE_IID": "123", "CI_COMMIT_SHA": "abc"})
    def test_publish_only_uses_the_build_artifact_and_rejects_bad_checksums(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest = root / "chrome-extension/manifest.json"
            manifest.parent.mkdir()
            manifest.write_text('{"version": "0.4.0"}')
            extension = root / "build/releases/0.4.123/presenter-pal-extension-0.4.123.zip"
            extension.parent.mkdir(parents=True)
            extension.write_bytes(b"built zip")
            checksums = extension.with_name("SHA256SUMS")
            checksums.write_text("bad checksum\n")

            with (
                patch.object(release, "ROOT", root),
                patch.object(sys, "argv", ["release.py", "--publish-only"]),
                patch.object(release, "GitLab") as gitlab,
                patch.object(release, "run") as build,
            ):
                api = gitlab.return_value
                api.existing_release.return_value = False
                with self.assertRaisesRegex(RuntimeError, "does not match SHA256SUMS"):
                    release.main()
                api.publish.assert_not_called()

                checksums.write_text(release.checksum_line(extension))
                release.main()
                build.assert_not_called()
                api.publish.assert_called_once_with("0.4.123", "abc", (extension, checksums))
                api.prune.assert_called_once_with("v0.4.123")

    @patch.dict(os.environ, {
        "CI_API_V4_URL": "https://gitlab.invalid/api/v4", "CI_PROJECT_ID": "42",
        "CI_JOB_TOKEN": "test-token", "CI_JOB_ID": "99", "CI_COMMIT_REF_NAME": "main",
        "CI_PIPELINE_URL": "https://gitlab.invalid/pipelines/123",
    })
    def test_uploads_precede_release_and_retry_checks_commit(self):
        calls = []

        def respond(request, timeout):
            calls.append(request)
            body = {"commit": {"id": "abc"}} if request.method == "GET" else {}
            response = io.BytesIO(json.dumps(body).encode())
            response.headers = {"Content-Type": "application/json"}
            return response

        with tempfile.TemporaryDirectory() as directory, patch.object(release.urllib.request, "urlopen", side_effect=respond):
            assets = [Path(directory) / name for name in ("extension.zip", "SHA256SUMS")]
            for path in assets:
                path.write_bytes(b"asset")
            api = release.GitLab()
            api.publish("0.4.123", "abc", assets)
            self.assertEqual([r.method for r in calls], ["PUT", "PUT", "POST"])
            payload = json.loads(calls[-1].data)
            self.assertEqual(payload["ref"], "abc")
            self.assertEqual(payload["tag_name"], "v0.4.123")
            self.assertEqual(len(payload["assets"]["links"]), 2)
            self.assertNotIn("iOS", payload["description"])
            self.assertIn("/0.4.123.99/extension.zip", payload["assets"]["links"][0]["url"])
            self.assertTrue(all(r.get_header("Job-token") == "test-token" for r in calls))
            self.assertTrue(api.existing_release("v0.4.123", "abc"))
            with self.assertRaises(RuntimeError):
                api.existing_release("v0.4.123", "different-commit")

    @patch.dict(os.environ, {"CI_API_V4_URL": "https://gitlab.invalid/api/v4", "CI_PROJECT_ID": "42", "CI_JOB_TOKEN": "secret"})
    def test_delete_accepts_empty_json_response(self):
        response = io.BytesIO(b"")
        response.headers = {"Content-Type": "application/json"}
        with patch.object(release.urllib.request, "urlopen", return_value=response):
            self.assertIsNone(release.GitLab().request("DELETE", "/packages/1"))

    @patch.dict(os.environ, {"CI_API_V4_URL": "https://gitlab.invalid/api/v4", "CI_PROJECT_ID": "42", "CI_JOB_TOKEN": "secret"})
    def test_missing_release_and_api_failure(self):
        api = release.GitLab()
        for status in (404, 403):
            error = urllib.error.HTTPError(api.base, status, "failure", {}, None)
            with patch.object(release.urllib.request, "urlopen", side_effect=error):
                if status == 404:
                    self.assertFalse(api.existing_release("v0.4.123", "abc"))
                else:
                    with self.assertRaisesRegex(RuntimeError, "HTTP 403"):
                        api.existing_release("v0.4.123", "abc")


@patch.dict(os.environ, {
    "CI_API_V4_URL": "https://gitlab.invalid/api/v4", "CI_PROJECT_ID": "42",
    "CI_JOB_TOKEN": "test-token",
})
class RetentionTests(unittest.TestCase):
    def managed(self, api, iid, job):
        version = f"0.4.{iid}"
        return {
            "name": f"Presenter Pal v{version}", "tag_name": f"v{version}",
            "assets": {"links": [
                {"url": f"{api.base}/packages/generic/presenter-pal/{version}.{job}/{name}"}
                for name in (f"presenter-pal-extension-{version}.zip", "SHA256SUMS")
            ]},
        }

    def package(self, iid, job):
        return {"id": job, "name": "presenter-pal", "package_type": "generic", "version": f"0.4.{iid}.{job}"}

    def test_keeps_highest_pipeline_and_cleans_old_releases_and_orphans(self):
        api = release.GitLab()
        unrelated = {"id": 444, "name": "presenter-pal-other", "package_type": "generic", "version": "0.4.1.444"}
        manual = {"id": 555, "name": "presenter-pal", "package_type": "generic", "version": "manual"}
        foreign_type = {"id": 666, "name": "presenter-pal", "package_type": "npm", "version": "0.4.1.666"}
        with patch.object(api, "list_all", side_effect=[
            [self.managed(api, 9, 90), self.managed(api, 10, 100), {"tag_name": "manual"}],
            [self.package(9, 90), self.package(10, 100), self.package(11, 110), unrelated, manual, foreign_type],
        ]), patch.object(api, "request") as request:
            # Even when pipeline 9 runs after 10, 10 is kept. Orphan upload 11
            # has no successful release, so it must not displace 10.
            api.prune("v0.4.9")
        self.assertEqual(request.call_args_list, [
            unittest.mock.call("DELETE", "/releases/v0.4.9", missing_ok=True),
            unittest.mock.call("DELETE", "/packages/90", missing_ok=True),
            unittest.mock.call("DELETE", "/packages/110", missing_ok=True),
        ])

    def test_retry_of_latest_cleans_duplicate_uploads(self):
        api = release.GitLab()
        with patch.object(api, "list_all", side_effect=[
            [self.managed(api, 10, 100)], [self.package(10, 100), self.package(10, 101)],
        ]), patch.object(api, "request") as request:
            api.prune("v0.4.10")
        request.assert_called_once_with("DELETE", "/packages/101", missing_ok=True)

    def test_refuses_deletion_when_published_release_or_retained_package_is_missing(self):
        for release_missing in (True, False):
            api = release.GitLab()
            pages = [[], []] if release_missing else [[self.managed(api, 10, 100)], []]
            with patch.object(api, "list_all", side_effect=pages), patch.object(api, "request") as request:
                with self.assertRaises(RuntimeError):
                    api.prune("v0.4.10")
                request.assert_not_called()

    def test_release_failure_stops_package_deletion(self):
        api = release.GitLab()
        with patch.object(api, "list_all", side_effect=[
            [self.managed(api, 9, 90), self.managed(api, 10, 100)],
            [self.package(9, 90), self.package(10, 100)],
        ]), patch.object(api, "request", side_effect=RuntimeError("HTTP 403")) as request:
            with self.assertRaises(RuntimeError):
                api.prune("v0.4.10")
        request.assert_called_once_with("DELETE", "/releases/v0.4.9", missing_ok=True)

    def test_pagination_reads_all_pages_before_cleanup(self):
        api = release.GitLab()
        with patch.object(api, "request", side_effect=[[{}] * 100, [{"id": 101}]]) as request:
            self.assertEqual(len(api.list_all("/packages?package_type=generic")), 101)
        self.assertEqual(request.call_args_list, [
            unittest.mock.call("GET", "/packages?package_type=generic&per_page=100&page=1"),
            unittest.mock.call("GET", "/packages?package_type=generic&per_page=100&page=2"),
        ])

    def test_similar_manual_releases_are_not_managed(self):
        api = release.GitLab()
        item = self.managed(api, 10, 100)
        item["assets"]["links"][0]["url"] = "https://elsewhere.invalid/extension.zip"
        self.assertIsNone(api.managed_release(item))
        item = self.managed(api, 10, 100)
        item["name"] = "Manual release"
        self.assertIsNone(api.managed_release(item))


if __name__ == "__main__":
    unittest.main()
