# Automatic GitLab releases

`.gitlab-ci.yml` creates a release after a branch push that changes the extension,
iOS app, shared Kotlin code, mobile Gradle configuration, or this CI workflow.
It runs on every branch, not just `main`. Backend-only and Android-only pushes do
not build releases. Merge-request, schedule, manual, and tag pipelines are excluded;
the automatically created release tag cannot trigger a loop. GitLab treats the
first push of a new branch as changed, so it also gets an initial release.

Every release contains both current builds from the same commit:

- `presenter-pal-extension-<version>.zip`, with `manifest.json` at its root and no tests, Node dependencies or verification tools.
- `presenter-pal-ios-simulator-<version>.zip`, containing an unsigned Debug `PresenterPal.app` for an Apple Silicon iOS Simulator.
- `SHA256SUMS` for both ZIPs.

The release tag is `v<extension-major>.<extension-minor>.<CI_PIPELINE_IID>`.
For example, manifest version `0.4.0` and project pipeline number 123 produce
`v0.4.123`. The pipeline number is unique within this project; gaps are expected.
The packaged extension and iOS app are stamped with this version without changing
source files. The iOS build number is the pipeline number. Retries reuse the same
release number and skip an already published release for that commit.

The job runs extension regression tests and shared iOS tests before building.
It uploads assets to the GitLab Generic Package Registry, then creates the release
and tag at the exact commit SHA. Assets have persistent registry URLs rather than
expiring job-artifact links. `CI_JOB_TOKEN` handles both operations, so no personal
access token or signing secrets are needed. Publication needs the package registry
enabled and the triggering user's permission to create releases/tags. Protected
`v*` tags must permit that user. Upload failures prevent release creation; a failed
job may leave partial packages, which can be removed in the Package Registry UI.
Retried jobs use separate upload paths to avoid collisions with partial packages.

## Runner setup (required once)

There is no runner registration or authentication token stored in this repository.
The pipeline alone cannot provision a Mac. A project Maintainer must register an
**existing owned Apple Silicon Mac** as a **project runner**, using the shell
executor. This Mac needs Xcode with an iOS simulator SDK/runtime, accepted Xcode
licenses, Java 21, Python 3, Node 22+ and npm. The workflow was built locally using
Xcode 27.0. Run Xcode once to complete its first-launch setup.

1. Open [Settings → CI/CD → Runners](https://git.uwaterloo.ca/h74yang/cs346project/-/settings/ci_cd). Create a project runner with tag `presenterpal-owned-macos-arm64`, disable **Run untagged jobs**, and lock it to this project. Only trusted project members should be able to push branches because shell jobs run project code on the Mac. To restrict releases to protected branches instead, protect the runner and restrict the workflow's branch rule accordingly.
2. Install GitLab Runner from its official distribution, then run `gitlab-runner register --url https://git.uwaterloo.ca` on that Mac. Supply the runner token interactively and choose `shell`. Do not put the token in a commit or job log. Configure the runner shell as `bash` and its concurrency as 1.
3. Start the runner in the Mac's logged-in user session using `gitlab-runner run` (or the official macOS launch-agent setup). Ensure that session's PATH contains Node, npm and Python; the script locates Java 21 through `/usr/libexec/java_home`.
4. Enable the project's Package Registry if disabled. Push this workflow plus a qualifying change and check **Build → Pipelines**, then **Deploy → Releases**. Download both ZIPs and check `shasum -a 256 -c SHA256SUMS` in their directory. Private-project downloads require GitLab sign-in.

## Cost controls

The **only** runner tag requested is `presenterpal-owned-macos-arm64`. Assign it
only to the owned project runner above. With no matching runner, the job stays
pending; it has no shared/hosted runner fallback and does not provision cloud
machines or purchase compute minutes. A project runner avoids GitLab instance
runner compute-minute accounting. The owned Mac must be awake and online to run.
There is a 45-minute job timeout and releases are serialized to limit resource use.

There are no duplicated CI artifact uploads: release files are stored only in the
campus GitLab Package Registry. This still uses server storage and the Mac's
power/network; campus registry quotas, retention and any institutional charges
are controlled by Waterloo, not this YAML. Do not attach a paid hosted runner to
this tag. Review old packages periodically rather than buying additional storage.

See [GitLab runner scopes](https://docs.gitlab.com/ci/runners/runners_scope/),
[macOS runner installation](https://docs.gitlab.com/runner/install/osx/),
[Generic Packages](https://docs.gitlab.com/user/packages/generic_packages/), and
[Release API authentication](https://docs.gitlab.com/api/releases/#authentication).

## Local verification

```sh
python3 -m unittest discover -s ci -p 'test_*.py'
python3 ci/release.py --build-only --pipeline-iid 123
```

The second command runs the same tests/build/packaging without any GitLab calls.
Outputs go under `build/releases/0.4.123/`, which Git ignores. Historical hand-built
packages remain under `releases/`; CI does not commit generated binaries to Git.
