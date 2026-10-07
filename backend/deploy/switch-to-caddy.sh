#!/usr/bin/env bash
# One-time migration for this VM's single Nginx site. Retains Nginx for recovery.
set -Eeuo pipefail
[[ $EUID == 0 ]] || { echo 'Run with sudo.' >&2; exit 1; }
deploy_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
[[ $(systemctl is-active nginx) == active ]] || { echo 'Expected Nginx to be active.' >&2; exit 1; }
[[ $(find /etc/nginx/sites-enabled -mindepth 1 -maxdepth 1 | wc -l) == 1 ]] || { echo 'Review other Nginx sites before migration.' >&2; exit 1; }
[[ -e /etc/nginx/sites-enabled/leetcodefriends ]] || exit 1
[[ $(find /etc/letsencrypt/renewal -maxdepth 1 -name '*.conf' | wc -l) == 1 ]] || { echo 'Review other Certbot certificates before migration.' >&2; exit 1; }
curl --fail --silent --max-time 5 http://127.0.0.1:5000/ >/dev/null
curl --fail --silent --max-time 5 http://127.0.0.1:8080/ >/dev/null
nginx -t
backup="/var/backups/presenter-pal-proxy-$(date -u +%Y%m%dT%H%M%SZ)"
install -d -m 0700 "$backup"
cp -a /etc/nginx "$backup/nginx"
cp -a /etc/caddy/Caddyfile "$backup/Caddyfile"
systemctl is-enabled nginx >"$backup/nginx.enabled" || true
systemctl is-enabled certbot.timer >"$backup/certbot.enabled" || true
switched=false
recover() {
    trap - ERR
    if $switched; then
        systemctl disable --now caddy || true
        systemctl enable --now nginx
        systemctl enable --now certbot.timer
    fi
    cp -a "$backup/Caddyfile" /etc/caddy/Caddyfile
    echo "Proxy migration failed; Nginx restored. Backup: $backup" >&2
    exit 1
}
trap recover ERR
install -o root -g caddy -m 0644 "$deploy_dir/Caddyfile" /etc/caddy/Caddyfile
caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
systemctl unmask --runtime caddy.service
switched=true
systemctl stop nginx
systemctl start caddy
healthy=false
for ((attempt=0; attempt<30; attempt++)); do
    if curl --fail --silent --max-time 3 https://leetcode-friends.duckdns.org/ >/dev/null &&
       [[ $(curl --fail --silent --max-time 3 https://presenter-pal.duckdns.org/ || true) == 'Presenter Pal Backend is Running!' ]]; then
        healthy=true
        break
    fi
    sleep 1
done
$healthy || { echo 'HTTPS checks failed.' >&2; false; }
systemctl enable caddy
systemctl disable nginx
systemctl disable --now certbot.timer
trap - ERR
echo "Both HTTPS routes healthy. Caddy enabled; Nginx and Certbot retained but disabled. Backup: $backup"
