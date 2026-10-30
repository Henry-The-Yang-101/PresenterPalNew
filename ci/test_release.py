import importlib.util
import io
import json
import os
from pathlib import Path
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


if __name__ == "__main__":
    unittest.main()
