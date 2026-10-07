#!/usr/bin/env bash
# Installed root-owned at /usr/local/sbin/presenter-pal-release on the VM.
set -euo pipefail
[[ $EUID == 0 ]] || { echo 'Run with sudo.' >&2; exit 1; }
base=/opt/presenter-pal
source /etc/presenter-pal/release.env
[[ $HEALTH_ATTEMPTS =~ ^[1-9][0-9]*$ && $RELEASES_TO_KEEP =~ ^[1-9][0-9]*$ ]] || exit 2
exec 9>/run/lock/presenter-pal-release.lock
flock -n 9 || { echo 'Another deployment is active.' >&2; exit 1; }

health_check() {
    local attempt body
    for ((attempt=0; attempt<HEALTH_ATTEMPTS; attempt++)); do
        body=$(curl --fail --silent --max-time 2 "$HEALTH_URL") || body=''
        if [[ $body == 'Presenter Pal Backend is Running!' ]] && systemctl is-active --quiet presenter-pal; then
            return 0
        fi
        sleep 1
    done
    return 1
}

point_to() {
    ln -sfn "$1" "$base/current.next"
    mv -Tf "$base/current.next" "$base/current"
}

activate() {
    local target=$1 old
    old=''
    [[ ! -L $base/current ]] || old=$(readlink -f "$base/current" || true)
    [[ $target != "$old" ]] || { echo "Already active: ${target##*/}"; return; }
    [[ -f $target/app.jar && -f $target/application.yaml ]] || { echo 'Release is incomplete.' >&2; exit 1; }
    point_to "$target"
    systemctl reset-failed presenter-pal
    if systemctl restart presenter-pal && health_check; then
        if [[ -n $old && -d $old ]]; then
            ln -sfn "$old" "$base/previous.next"
            mv -Tf "$base/previous.next" "$base/previous"
        fi
        echo "Active release: ${target##*/}"
    else
        echo 'Health check failed; restoring the previous release.' >&2
        journalctl -u presenter-pal -n 25 --no-pager >&2
        if [[ -n $old && -d $old ]]; then
            point_to "$old"
            systemctl reset-failed presenter-pal
            systemctl restart presenter-pal
            health_check || { echo 'Rollback health check also failed; inspect the service.' >&2; exit 1; }
            echo "Restored release: ${old##*/}" >&2
        else
            systemctl stop presenter-pal
            rm -f "$base/current"
        fi
        return 1
    fi
}

prune() {
    local count=0 release current previous
    current=$(readlink -f "$base/current" || true)
    previous=$(readlink -f "$base/previous" || true)
    while IFS= read -r release; do
        count=$((count + 1))
        if ((count > RELEASES_TO_KEEP)) && [[ $release != "$current" && $release != "$previous" ]]; then
            rm -rf -- "$release"
        fi
    done < <(find "$base/releases" -mindepth 1 -maxdepth 1 -type d | sort -r)
}

case ${1:-} in
    install)
        [[ $# == 4 ]] || exit 2
        bundle=$2; release=$3; digest=$4
        [[ $release =~ ^[0-9]{8}T[0-9]{6}Z-[a-f0-9]{7,40}(-dirty)?$ && $digest =~ ^[a-f0-9]{64}$ ]] || exit 2
        [[ -f $bundle ]] || exit 2
        echo "$digest  $bundle" | sha256sum --check --status
        # Require exactly two ordinary files: no paths, symlinks, or extra members.
        [[ $(tar -tzf "$bundle" | sort) == $'app.jar\napplication.yaml' ]] || exit 2
        [[ $(tar -tvzf "$bundle" | cut -c1 | sort -u) == '-' ]] || exit 2
        target=$base/releases/$release
        [[ ! -e $target ]] || { echo 'Release already exists; use rollback to activate it.' >&2; exit 1; }
        install -d -o root -g presenter-pal -m 0750 "$target"
        tar -xzf "$bundle" --no-same-owner --no-same-permissions -C "$target"
        chown root:presenter-pal "$target/app.jar" "$target/application.yaml"
        chmod 0640 "$target/app.jar" "$target/application.yaml"
        activate "$target"
        prune
        ;;
    rollback)
        [[ $# -le 2 ]] || exit 2
        if [[ -n ${2:-} ]]; then
            [[ $2 =~ ^[0-9]{8}T[0-9]{6}Z-[a-f0-9]{7,40}(-dirty)?$ ]] || exit 2
            target=$base/releases/$2
        else
            target=$(readlink -f "$base/previous" || true)
        fi
        [[ -n $target && -d $target ]] || { echo 'No previous release available.' >&2; exit 1; }
        activate "$target"
        ;;
    *) echo 'Usage: presenter-pal-release install BUNDLE RELEASE SHA256 | rollback [RELEASE]' >&2; exit 2 ;;
esac
