# Compute Engine deployment

Presenter Pal runs as a Java 21 fat JAR under `presenter-pal.service` on
`leetcode-friends-backend` (`us-east1-c`, project
`project-368ff2c5-c828-4cb8-939`). Caddy serves these two HTTPS domains:

| Domain | Upstream |
| --- | --- |
| `leetcode-friends.duckdns.org` | `127.0.0.1:5000` (existing Gunicorn app) |
| `presenter-pal.duckdns.org` | `127.0.0.1:8080` (Presenter Pal) |

Only the proxy exposes the applications publicly. Caddy manages certificates,
HTTP-to-HTTPS redirects, and WebSocket upgrades. LeetCode Friends retains its
10 MiB upload limit. Caddy overwrites `X-Real-IP`, and the Presenter Pal production
config accepts it only from a loopback peer for per-client rate limits.

## Update from your Mac

Requirements: `gcloud` signed into an account with VM SSH/sudo access, and a Java
21 JDK available to Gradle. Run from the repository root:

```sh
./backend/deploy/deploy.sh
```

This is the remote trigger: it tests and builds your **current local backend**,
uploads the JAR and bundled `application.yaml` over authenticated SSH, verifies
the archive's SHA-256, creates a versioned release, changes the active symlink,
and restarts only Presenter Pal. A bounded loop checks the local health endpoint.
A failed restart/health check restores the previous release and returns a failure.
The command then checks public HTTPS. Failure of this final network check reports
an error; it does not roll back a backend that passed its local health check.

The VM does not clone/poll Git or compile code. No public deployment endpoint,
cron job, registry, or additional deployment token is needed. You can run the
same script later from an authenticated CI runner if you choose to automate it.
Updates normally need no Caddy reload and do not restart LeetCode Friends.

```sh
./backend/deploy/deploy.sh status
./backend/deploy/deploy.sh logs
./backend/deploy/deploy.sh rollback            # last successful release
./backend/deploy/deploy.sh rollback RELEASE_ID # retained specific release
```

Release IDs include UTC time and Git revision; tracked local edits add `-dirty`.
Deployments are serialized by a VM lock. The latest five releases are retained,
with the current and previous releases always protected from pruning. The first
deployment has no earlier version to restore: failure stops the service.

**Each restart interrupts Presenter Pal sockets and clears its in-memory pairing
state. Devices must pair again.** This is a single-process deployment with brief
downtime during updates. A rollback restores code/config, not session state.

On macOS the command detects an installed Java 21 JDK or an existing
Gradle-provisioned Java 21 JDK under `~/.gradle/jdks/`. You can also set
`JAVA_HOME` explicitly. For this Mac:

```sh
export JAVA_HOME="$HOME/.gradle/jdks/azul_systems__inc_-21-aarch64-os_x.2/zulu21.50.19-ca-jdk21.0.11-macosx_aarch64/Contents/Home"
./backend/deploy/deploy.sh
```

## Configuration and files on the VM

- `target.env`: local non-secret GCP target and public health URL; gcloud's global
  project setting is unchanged.
- `/opt/presenter-pal/releases/RELEASE_ID/`: root-owned JAR and the connection
  settings from that build. The service account can read but cannot modify them.
- `/opt/presenter-pal/current` and `previous`: atomic release symlinks.
- `/etc/presenter-pal/production.yaml`: overrides merged over the release's config;
  binds `127.0.0.1:8080`, enables local proxy trust, and limits Netty thread groups.
- `/etc/presenter-pal/jvm.env`: JVM memory options. Initial heap ceiling is 128 MiB,
  direct memory 32 MiB, and metaspace 96 MiB; systemd caps total service memory at
  320 MiB. These are initial shared-VM limits, not a measured capacity guarantee.
- `/etc/presenter-pal/release.env`: local health URL, attempts, and release retention.
- `/usr/local/sbin/presenter-pal-release`: root-owned activation/rollback command.
- `/etc/systemd/system/presenter-pal.service`: non-root service, restart on failure,
  boot startup, restricted filesystem access, and journald logs.
- `/etc/caddy/Caddyfile`: both domain routes. The template is in this directory.

Connection defaults continue to live in `src/main/resources/application.yaml`.
An update ships those defaults with the JAR; VM overrides remain in
`/etc/presenter-pal/production.yaml`. Changing JVM/production config requires
`sudo systemctl restart presenter-pal`; changing a unit requires
`sudo systemctl daemon-reload` as well. Update matching health/Caddy settings if
you change the port. Never expose port 8080 or enable proxy trust for a public bind.

## First-time setup and proxy recovery

The live protocol check requires Node 22+ and cleans up its temporary pairs:

```sh
node backend/deploy/smoke-test.mjs
```

This check now requires the backend version supporting `slide.next` and
`slide.previous`. It verifies approval gates, both slide commands, isolation between
two pairs, heartbeat, reconnect, offline-desktop errors, unknown-type rejection,
and termination. It also verifies binary WebP delivery, manifest/receipt/ready
messages, cache reuse, and an exact 512 KiB WebSocket message. To run the same check against a local backend instead:

```sh
node backend/deploy/smoke-test.mjs http://127.0.0.1:8080
```

Install Debian's `openjdk-21-jre-headless` and `caddy` packages on the VM. Keep
Caddy stopped/masked while Nginx owns ports 80/443. Upload this directory and run
`sudo ./install-service.sh`; it preserves existing VM configuration and enables
Presenter Pal on boot without starting it before a release exists.

Before switching the proxy, verify the backend locally, save `/etc/nginx` and the
old Caddyfile, install this Caddyfile, and run `sudo caddy validate --config
/etc/caddy/Caddyfile --adapter caddyfile`. Stop Nginx, unmask/start Caddy, and verify
both domains with normal certificate validation and WebSocket clients. If either
route fails, stop Caddy and restart Nginx immediately while investigating.
Only disable Nginx boot startup and the old Certbot timer after HTTPS succeeds;
first check that Certbot is not managing certificates for any other services.

To restore the former proxy on this VM:

```sh
sudo systemctl disable --now caddy
sudo systemctl enable --now nginx
sudo systemctl enable --now certbot.timer
```

`switch-to-caddy.sh` implements this guarded cutover for this VM's single Nginx
site. It validates both upstreams, backs up the proxy configuration under
`/var/backups/presenter-pal-proxy-UTC_TIMESTAMP/`, checks both HTTPS routes, and
restores Nginx if the switch fails. It is run once with sudo from the uploaded
deployment directory.

The Nginx configuration and original certificates are kept for recovery.
Presenter Pal will no longer have a public route until its routing is restored.
Do not run both proxies on ports 80/443 at once.

## Verification on October 7, 2026

The deployment was checked on the shared VM: Java 21/systemd startup, loopback
binding, valid HTTPS for both domains, and the existing Gunicorn processes on
port 5000. Presenter Pal passed 29 backend tests and a public WSS test with two
independent pairs, desktop approval, heartbeat, reconnect, session termination,
and rejection of a credential used for the wrong session. Per-client proxy rate
limits were checked against real Netty sockets and on the deployed VM. LeetCode Friends
passed its HTTPS health check and a Socket.IO/Engine.IO 4 WebSocket handshake.

The remote update command passed build/upload/restart/local-health/public-health
checks. A deliberately invalid JAR failed activation and automatically restored
the healthy release. These are deployment and protocol checks; classroom load
and real extension/mobile integration remain to be measured.

Caddy and Presenter Pal are enabled on boot. Nginx and the sole Certbot timer
are disabled, with recovery files retained under
`/var/backups/presenter-pal-proxy-20261007T164245Z/`. A normal update leaves Caddy
and the existing LeetCode Friends process running.

## Preview transport update on October 20, 2026

Release `20261020T213425Z-91c3f8544635` deployed the 512 KiB WebSocket cap and
`previews.ws.v1` protocol. Build, remote activation, loopback/public health, and
public WSS smoke checks passed. The extension's signed-in Google Slides test then
verified editor preloading, missing-image transfer, cache reuse on duplicate/
reorder/delete/reconnect, and the Present gate against a simulated phone. Phone
application implementation is still pending; see [the contract](../../docs/PREVIEW_PROTOCOL.md).

## Presentation lifecycle update on October 21, 2026

Release `20261021T165233Z-ce427391365d-dirty` deployed the server-derived
`presentation.start`/`presentation.stop` events. The normal deployment completed
local build/tests, checksum-verified upload, activation, loopback health, and public
HTTPS health. The public WSS smoke check verified start immediately followed by
its matching state, stop followed by idle, pair isolation, and reconnect without
replaying lifecycle events, alongside the existing preview/command checks.

The reloaded extension and rebuilt iOS 27 simulator app then paired through the
public service. The saved five-slide CS 346 deck completed the real phone preview
handshake. Starting through the normal Slideshow button changed the mobile header
to `presentation started`; Escape returned it to `presentation not started` while
the phone stayed connected. The newly created blank deck did not expose Google's
save indicator and remained behind the existing save-confirmation gate; no deck
content was changed to work around that condition.
