#!/usr/bin/env bash
# Builds locally and triggers deployment over authenticated gcloud SSH.
set -euo pipefail
deploy_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
backend_dir=$(cd "$deploy_dir/.." && pwd)
source "$deploy_dir/target.env"
command -v gcloud >/dev/null || { echo 'Install/sign in to gcloud first.' >&2; exit 1; }
gcp_flags=(--project="$GCP_PROJECT" --zone="$GCP_ZONE" --quiet)
remote() { gcloud compute ssh "$GCP_INSTANCE" "${gcp_flags[@]}" --command="$1"; }

case ${1:-deploy} in
    deploy)
        [[ $# -le 1 ]] || exit 2
        cd "$backend_dir"
        if [[ -z ${JAVA_HOME:-} && $(uname -s) == Darwin ]]; then
            jdk=$(/usr/libexec/java_home -v 21 2>/dev/null || true)
            if [[ -z $jdk ]]; then
                for candidate in "$HOME"/.gradle/jdks/*/Contents/Home "$HOME"/.gradle/jdks/*/*/Contents/Home; do
                    if [[ -x $candidate/bin/java && -f $candidate/release ]] &&
                       [[ $(<"$candidate/release") == *'JAVA_VERSION="21.'* ]]; then
                        jdk=$candidate
                        break
                    fi
                done
            fi
            [[ -z $jdk ]] || export JAVA_HOME="$jdk"
        fi
        # Avoid incremental compiler cache failures; nothing is compiled on the VM.
        bash ./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false test shadowJar --console=plain
        jar="$backend_dir/build/libs/backend-all.jar"
        [[ -s $jar ]] || { echo 'Expected fat JAR missing.' >&2; exit 1; }
        revision=$(git rev-parse --short=12 HEAD)
        release="$(date -u +%Y%m%dT%H%M%SZ)-$revision"
        git diff --quiet HEAD -- . || release="$release-dirty"
        staging=$(mktemp -d)
        remote_dir=''
        cleanup() {
            rm -rf -- "$staging"
            if [[ -n $remote_dir ]]; then remote "rm -rf -- '$remote_dir'" >/dev/null 2>&1 || true; fi
        }
        trap cleanup EXIT
        cp "$jar" "$staging/app.jar"
        # Ship the settings from the built artifact, even if source files change later.
        unzip -p "$jar" application.yaml >"$staging/application.yaml"
        # Disable macOS metadata/resource-fork members in the release archive.
        COPYFILE_DISABLE=1 tar --format=ustar -czf "$staging/release.tar.gz" -C "$staging" app.jar application.yaml
        digest=$(shasum -a 256 "$staging/release.tar.gz" | awk '{print $1}')
        remote_dir=$(remote 'mktemp -d /tmp/presenter-pal.XXXXXXXXXX')
        [[ $remote_dir =~ ^/tmp/presenter-pal\.[a-zA-Z0-9]+$ ]] || { remote_dir=''; echo 'Unexpected staging path.' >&2; exit 1; }
        gcloud compute scp "$staging/release.tar.gz" "$GCP_INSTANCE:$remote_dir/release.tar.gz" "${gcp_flags[@]}"
        remote "sudo /usr/local/sbin/presenter-pal-release install '$remote_dir/release.tar.gz' '$release' '$digest'"
        curl --fail --silent --show-error --max-time 15 "$PUBLIC_HEALTH_URL"
        echo
        echo "Deployed $release"
        ;;
    rollback)
        [[ $# -le 2 ]] || exit 2
        if [[ -n ${2:-} ]]; then
            [[ $2 =~ ^[0-9]{8}T[0-9]{6}Z-[a-f0-9]{7,40}(-dirty)?$ ]] || exit 2
            remote "sudo /usr/local/sbin/presenter-pal-release rollback '$2'"
        else
            remote 'sudo /usr/local/sbin/presenter-pal-release rollback'
        fi
        ;;
    status)
        remote 'sudo systemctl --no-pager --full status presenter-pal; sudo readlink -f /opt/presenter-pal/current; sudo ls -1 /opt/presenter-pal/releases'
        ;;
    logs)
        remote 'sudo journalctl -u presenter-pal -n 100 --no-pager'
        ;;
    *) echo 'Usage: bash backend/deploy/deploy.sh [deploy|rollback [RELEASE]|status|logs]' >&2; exit 2 ;;
esac
