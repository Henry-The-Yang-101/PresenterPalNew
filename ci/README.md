# Automatic extension releases

`.gitlab-ci.yml` creates a release after a branch push that changes the Chrome
extension or CI workflow. Mobile and backend changes do not trigger releases.
It runs on every branch, not just `main`. Merge-request, schedule, manual, and tag
pipelines are excluded; the release tag cannot trigger a loop. GitLab treats the
first push of a new branch as changed, so it also gets an initial release.

Every release contains:

- `presenter-pal-extension-<version>.zip`, with `manifest.json` at its root and no tests, Node dependencies or verification tools.
- `SHA256SUMS` for the ZIP.

The release tag is `v<extension-major>.<extension-minor>.<CI_PIPELINE_IID>`.
For example, manifest version `0.4.0` and project pipeline number 123 produce
`v0.4.123`. The pipeline number is unique within this project; gaps are expected.
The packaged manifest gets this version without changing source files. Retries
reuse the release number and resume cleanup for an already published release.

The job runs extension regression tests before packaging. It uploads the ZIP and
checksums to the GitLab Generic Package Registry, then creates the release and tag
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


## Runner setup and cost controls

The job requests only `presenterpal-owned-extension`. Assign this tag to an
**existing owned Linux or Mac project runner**, using the shell executor with
Python 3, Node 22+, npm and Git installed. There are no iOS, Xcode, Java or Apple
Silicon requirements. The runner must be online when jobs run.

1. Open [Settings → CI/CD → Runners](https://git.uwaterloo.ca/h74yang/cs346project/-/settings/ci_cd). Create a project runner tagged `presenterpal-owned-extension`, disable **Run untagged jobs**, and lock it to this project. Only trusted members should be able to push branches because shell jobs execute repository code on the runner.
2. Install GitLab Runner from its official distribution, run `gitlab-runner register --url https://git.uwaterloo.ca`, enter the runner token interactively, and choose `shell`. Keep tokens out of commits/logs. Configure concurrency as 1 and start the runner using `gitlab-runner run` or the platform service setup.
3. Enable the Package Registry if disabled. Push the workflow and check **Build → Pipelines**, then **Deploy → Releases**. Download the ZIP and checksum file into one directory and verify with `sha256sum -c SHA256SUMS` on Linux or `shasum -a 256 -c SHA256SUMS` on macOS. Project access is required for authenticated downloads.

With no matching owned runner, jobs stay pending. This configuration does not
provision cloud machines, buy compute minutes, or request paid hosted runners.
Do not assign this tag to a paid runner. The job has a 10-minute timeout and
releases are serialized. Files are uploaded only to the campus Package Registry,
without duplicated CI artifacts; successful releases automatically prune old packages. The owned
machine still uses power/network, and campus storage quotas and policies apply.

When checked on October 30, 2026, this project had no assigned project runner and
its sole instance runner was stale (last contact in August 2020). Removing the
iOS build therefore does not, by itself, supply an available runner.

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
