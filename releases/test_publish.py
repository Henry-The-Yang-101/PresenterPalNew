import io
import json
from email.message import Message
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

import publish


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
