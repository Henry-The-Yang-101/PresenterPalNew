#!/usr/bin/env bash
# One-time VM setup after installing openjdk-21-jre-headless and caddy.
set -euo pipefail
[[ $EUID == 0 ]] || { echo 'Run with sudo.' >&2; exit 1; }
deploy_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
getent passwd presenter-pal >/dev/null || useradd --system --user-group --home-dir /opt/presenter-pal --shell /usr/sbin/nologin presenter-pal
install -d -o root -g presenter-pal -m 0750 /opt/presenter-pal /opt/presenter-pal/releases /etc/presenter-pal
# Preserve operator changes when re-running setup.
for config in production.yaml jvm.env release.env; do
    [[ -e /etc/presenter-pal/$config ]] || install -o root -g presenter-pal -m 0640 "$deploy_dir/$config" "/etc/presenter-pal/$config"
done
install -o root -g root -m 0644 "$deploy_dir/presenter-pal.service" /etc/systemd/system/presenter-pal.service
install -o root -g root -m 0755 "$deploy_dir/activate-release.sh" /usr/local/sbin/presenter-pal-release
systemctl daemon-reload
systemd-analyze verify /etc/systemd/system/presenter-pal.service
# Enable on boot; the first release starts it after the JAR has been uploaded.
systemctl enable presenter-pal.service
