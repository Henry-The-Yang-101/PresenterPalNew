# GitLab CI

| Branch push changes | Jobs and outputs |
| --- | --- |
| `chrome-extension/` or `ci/` | Run the Python and extension tests, then build a ZIP and checksums. Publish those same files as a GitLab release. |
| `backend/` | Run the Java 21 Gradle tests and build `backend-all.jar`, the fat JAR used by the deployment script. GitLab shows the JUnit results in the pipeline’s Tests tab. |
| `.gitlab-ci.yml` | Run both builds and the extension release job. |

Download the ZIP and JAR from their build jobs under **Build → Pipelines**. Both
job artifacts have a one-week expiry, subject to GitLab keeping artifacts from
the latest successful pipeline for each branch. Production deployment is a
separate step documented in [the backend deployment guide](../backend/deploy/README.md).

Use **Build → Pipelines → New pipeline** and select a branch to run both builds
and verify a new runner. This runs the two build jobs only. On the first push
of a new branch, GitLab considers all path filters matched.

## Automatic extension releases

Every release contains:

- `presenter-pal-extension-<version>.zip`, with `manifest.json` at its root and no tests, Node dependencies or verification tools.
- `SHA256SUMS` for the ZIP.

The release tag is `v<extension-major>.<extension-minor>.<CI_PIPELINE_IID>`.
For example, manifest version `0.4.0` and project pipeline number 123 produce
`v0.4.123`. The pipeline number is unique within this project; gaps are expected.
The packaged manifest gets this version without changing source files. Retries
reuse the release number and resume cleanup for an already published release.

The release job checks the ZIP against its checksum, uploads both files to the
GitLab Generic Package Registry, then creates the release and tag
at the exact commit SHA. Downloads have persistent registry URLs rather than
expiring job-artifact links. Extract the ZIP, open `chrome://extensions`, enable
Developer mode, then use **Load unpacked** to select the extracted directory.

`CI_JOB_TOKEN` handles publishing; no personal access token is needed. The package
registry must be enabled, and the triggering user needs permission to create
releases/tags and delete releases/packages. A cleanup permission failure fails the
job rather than silently accumulating old files. Protected `v*` tags must permit that user. Upload failures prevent
release creation and leave the last successful release available.

## Keep only the latest release

After publishing, the same serialized job keeps the automated release with the
highest project pipeline number and its referenced package, then deletes older
automated releases and their packages. It also removes duplicate/partial package
uploads from previous failed attempts. All pages are fetched before deletion;
cleanup refuses to run if the published release or retained package is missing.
An older queued pipeline cannot delete a newer successful release. A retry of an
already published release resumes cleanup without uploading another copy.

Cleanup is scoped to Presenter Pal releases whose versioned ZIP/checksum links
point into this project's `presenter-pal` Generic Package Registry, and packages
with exactly that name and the workflow's numeric version format. Unrelated
releases and packages are preserved. Old Git tags remain as lightweight source
references: deleting their release/package removes the stored build files. GitLab
may reclaim physical storage asynchronously. Historical binaries committed under
`releases/` are separate Git history; this job does not rewrite that history.


## Set up the project runner

On November 11, 2026, the project had no assigned project or group runner and
its sole instance runner was stale. The previous `release` job waited for
`presenterpal-owned-extension` and timed out before starting. The new jobs use
`presenterpal-owned-ci` so they can be enabled without starting any queued jobs
from the old configuration.

1. Use an owned Linux host or VM with Docker Engine running. Keep the runner on
   a separate machine or VM from the production backend. Node, Python, and the
   Java 21 JDK come from the job images.
2. In [Settings → CI/CD → Runners](https://git.uwaterloo.ca/h74yang/cs346project/-/runners),
   create a project runner tagged `presenterpal-owned-ci`. Clear **Run untagged**,
   lock it to this project, and leave **Protected** off so feature branches can
   run. Use the runner authentication token shown by GitLab during registration.
3. Install GitLab Runner from its official distribution on that host. Run
   `sudo gitlab-runner register --url https://git.uwaterloo.ca`, enter the token
   at the prompt, choose `docker`, and use `node:22-bookworm-slim` as the fallback
   image. The jobs select their own images. Keep the Docker executor unprivileged
   and leave the host Docker socket out of job volumes. Start the runner service
   and confirm GitLab shows it online with the new tag.
4. Push the workflow and start a pipeline from the GitLab UI to verify both
   builds. Download the ZIP and `SHA256SUMS`, then run `sha256sum -c SHA256SUMS`
   in the extracted artifact directory on Linux or `shasum -a 256 -c SHA256SUMS`
   on macOS. A later qualifying push also exercises publication. Check **Deploy →
   Releases** and confirm the package links work for a project member.

See [runner setup](https://docs.gitlab.com/runner/register/),
[Generic Packages](https://docs.gitlab.com/user/packages/generic_packages/), and
[Release API authentication](https://docs.gitlab.com/api/releases/#authentication).

## Local verification

```sh
python3 -m unittest discover -s ci -p 'test_*.py'
python3 ci/release.py --build-only --pipeline-iid 123
```

The second command runs the same tests and packaging without any GitLab calls.
Outputs go under `build/releases/0.4.123/`, which Git ignores. Historical hand-built
packages remain under `releases/`; CI does not commit generated binaries to Git.
