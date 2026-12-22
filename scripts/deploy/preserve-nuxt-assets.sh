#!/usr/bin/env bash
# Copy the Nuxt chunks of previous bundles into the bundle about to be published (frontend-ci.yml, releaseDeployProd.yml).
# With --ssh, the script streams itself to the deploy host over SSH stdin and runs there: nothing is installed on it.
set -euo pipefail

usage() {
  cat >&2 <<'USAGE'
Usage: preserve-nuxt-assets.sh [--ssh] [--max-age-days N] STAGING_BUNDLE SOURCE_BUNDLE...

Copies missing files from each source bundle's .output/public/_nuxt directory
into the staging bundle, with their dates. Existing staging files are never
overwritten, so the current build and its builds/latest.json stay authoritative.

  --ssh             Run on the deploy host. Requires DEPLOY_SSH_HOST,
                    DEPLOY_SSH_USER and DEPLOY_SSH_KEY.
  --max-age-days N  Leave out the source files modified N days ago or more.
                    Without it, every file is copied. Nothing is ever deleted.
USAGE
  exit 2
}

over_ssh=false
age_filter=()
remote_options=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --ssh)
      over_ssh=true
      shift
      ;;
    --max-age-days)
      [[ "${2:-}" =~ ^[1-9][0-9]*$ ]] || usage
      age_filter=(-mtime "-$2")
      remote_options=(--max-age-days "$2")
      shift 2
      ;;
    -*) usage ;;
    *) break ;;
  esac
done
[[ $# -ge 2 ]] || usage

if [[ "${over_ssh}" == true ]]; then
  : "${DEPLOY_SSH_HOST:?DEPLOY_SSH_HOST is required}"
  : "${DEPLOY_SSH_USER:?DEPLOY_SSH_USER is required}"
  : "${DEPLOY_SSH_KEY:?DEPLOY_SSH_KEY is required}"
  umask 077
  work="$(mktemp -d)"
  trap 'rm -rf "${work}"' EXIT
  printf '%s\n' "${DEPLOY_SSH_KEY}" > "${work}/id"
  printf -v remote_command '%q ' bash -s -- "${remote_options[@]}" "$@"
  ssh -i "${work}/id" \
    -o BatchMode=yes \
    -o StrictHostKeyChecking=accept-new \
    -o UserKnownHostsFile="${work}/known_hosts" \
    "${DEPLOY_SSH_USER}@${DEPLOY_SSH_HOST}" "${remote_command}" < "${BASH_SOURCE[0]}"
  exit
fi

staging_nuxt="${1%/}/.output/public/_nuxt"
shift
mkdir -p "${staging_nuxt}"

copied=0
for source_bundle in "$@"; do
  source_nuxt="${source_bundle%/}/.output/public/_nuxt"
  if [[ ! -d "${source_nuxt}" ]]; then
    echo "Skipping missing Nuxt asset source: ${source_nuxt}"
    continue
  fi

  # One rsync for the whole list: a process per file took minutes on beta's 48,000 files (GOU-4867).
  source_copied="$(find "${source_nuxt}/" -type f "${age_filter[@]}" -printf '%P\0' \
    | rsync -a --ignore-existing --no-implied-dirs --from0 --files-from=- --out-format='%n' \
      "${source_nuxt}/" "${staging_nuxt}/" | wc -l)"
  copied=$((copied + source_copied))
done

echo "Preserved ${copied} missing Nuxt asset file(s) in ${staging_nuxt}"
