#!/usr/bin/env bash
set -euo pipefail

ROOT="$(pwd)"
FIXTURE_DIR="$(mktemp -d)"
server_pid=
trap '[[ -z "${server_pid}" ]] || kill "${server_pid}" >/dev/null 2>&1 || true; rm -rf "${FIXTURE_DIR}"' EXIT

mkdir -p "${FIXTURE_DIR}/staging/.output/public/_nuxt/builds"
mkdir -p "${FIXTURE_DIR}/current/.output/public/_nuxt/builds"
mkdir -p "${FIXTURE_DIR}/previous/.output/public/_nuxt"

printf 'current chunk\n' > "${FIXTURE_DIR}/staging/.output/public/_nuxt/current.js"
printf 'current latest\n' > "${FIXTURE_DIR}/staging/.output/public/_nuxt/builds/latest.json"
printf 'old chunk\n' > "${FIXTURE_DIR}/current/.output/public/_nuxt/old.js"
printf 'old latest\n' > "${FIXTURE_DIR}/current/.output/public/_nuxt/builds/latest.json"
printf 'older chunk\n' > "${FIXTURE_DIR}/previous/.output/public/_nuxt/older.css"

# A chunk of the current build that also exists, older and different, in the live bundle.
printf 'stale chunk\n' > "${FIXTURE_DIR}/current/.output/public/_nuxt/current.js"
mkdir -p "${FIXTURE_DIR}/current/.output/public/_nuxt/builds/meta"
printf 'old meta\n' > "${FIXTURE_DIR}/current/.output/public/_nuxt/builds/meta/old.json"
printf 'expired chunk\n' > "${FIXTURE_DIR}/current/.output/public/_nuxt/expired.js"
touch -d '13 days ago' "${FIXTURE_DIR}/current/.output/public/_nuxt/old.js"
touch -d '15 days ago' "${FIXTURE_DIR}/current/.output/public/_nuxt/expired.js"
# The live bundle is a symlink to the active blue/green directory.
mv "${FIXTURE_DIR}/current" "${FIXTURE_DIR}/current-blue"
ln -s current-blue "${FIXTURE_DIR}/current"
cp -a "${FIXTURE_DIR}/staging" "${FIXTURE_DIR}/staging-beta"
mkdir "${FIXTURE_DIR}/bin"

# assert_content <file under _nuxt of a staging bundle> <expected content>
assert_content() {
  local file="${FIXTURE_DIR}/$1"
  [[ -f "${file}" ]] || { echo "$1 is missing"; exit 1; }
  [[ "$(cat "${file}")" == "$2" ]] || { echo "$1 was overwritten"; exit 1; }
}

assert_preserved() {
  local nuxt="$1/.output/public/_nuxt" source="${FIXTURE_DIR}/current/.output/public/_nuxt"
  assert_content "${nuxt}/current.js" 'current chunk'
  assert_content "${nuxt}/builds/latest.json" 'current latest'
  assert_content "${nuxt}/old.js" 'old chunk'
  assert_content "${nuxt}/builds/meta/old.json" 'old meta'
  assert_content "${nuxt}/older.css" 'older chunk'
  [[ "$(stat -c %Y "${FIXTURE_DIR}/${nuxt}/old.js")" == "$(stat -c %Y "${source}/old.js")" ]] \
    || { echo "$1: the date of old.js was not kept"; exit 1; }
}

# Production: no retention, every previous file is kept.
"${ROOT}/scripts/deploy/preserve-nuxt-assets.sh" \
  "${FIXTURE_DIR}/staging" "${FIXTURE_DIR}/current" "${FIXTURE_DIR}/previous" "${FIXTURE_DIR}/absent"
assert_preserved staging
assert_content staging/.output/public/_nuxt/expired.js 'expired chunk'

# Beta: 14 days of retention, through --ssh. The fake ssh runs the remote command as sshd does, script on stdin.
cat > "${FIXTURE_DIR}/bin/ssh" <<'SH'
#!/usr/bin/env bash
exec sh -c "${!#}"
SH
chmod +x "${FIXTURE_DIR}/bin/ssh"
PATH="${FIXTURE_DIR}/bin:${PATH}" DEPLOY_SSH_HOST=host DEPLOY_SSH_USER=user DEPLOY_SSH_KEY=key \
  "${ROOT}/scripts/deploy/preserve-nuxt-assets.sh" --ssh --max-age-days 14 \
  "${FIXTURE_DIR}/staging-beta" "${FIXTURE_DIR}/current" "${FIXTURE_DIR}/previous"
assert_preserved staging-beta
if [[ -e "${FIXTURE_DIR}/staging-beta/.output/public/_nuxt/expired.js" ]]; then
  echo "expired chunk copied despite --max-age-days 14"
  exit 1
fi
[[ -f "${FIXTURE_DIR}/current/.output/public/_nuxt/expired.js" ]] || { echo "a source file was deleted"; exit 1; }

mkdir -p "${FIXTURE_DIR}/web/_nuxt"
cat > "${FIXTURE_DIR}/web/index.html" <<'HTML'
<!doctype html>
<html>
  <head><link rel="stylesheet" href="/_nuxt/app.css"></head>
  <body><script type="module" src="/_nuxt/app.js"></script></body>
</html>
HTML
printf 'body{}\n' > "${FIXTURE_DIR}/web/_nuxt/app.css"
printf 'console.log("ok")\n' > "${FIXTURE_DIR}/web/_nuxt/app.js"

# Port 0: the system picks a free one, read from the first line of the log.
python3 -u -m http.server 0 --bind 127.0.0.1 --directory "${FIXTURE_DIR}/web" >"${FIXTURE_DIR}/server.log" 2>&1 &
server_pid=$!
PORT=
for _ in {1..50}; do
  PORT="$(sed -n 's/^Serving HTTP on .* port \([0-9]*\).*/\1/p' "${FIXTURE_DIR}/server.log")"
  [[ -z "${PORT}" ]] || break
  sleep 0.1
done
[[ -n "${PORT}" ]] || { echo "asset test server did not start"; exit 1; }

"${ROOT}/scripts/sweep-nuxt-assets.py" --base-url "http://127.0.0.1:${PORT}" --url / --json >"${FIXTURE_DIR}/ok.json"
grep -q '"classification": "ok"' "${FIXTURE_DIR}/ok.json" || { echo "asset sweep did not pass"; exit 1; }

rm "${FIXTURE_DIR}/web/_nuxt/app.js"
if "${ROOT}/scripts/sweep-nuxt-assets.py" --base-url "http://127.0.0.1:${PORT}" --url / --json >"${FIXTURE_DIR}/fail.json"; then
  echo "asset sweep should fail when an asset is missing"
  exit 1
fi
grep -q 'frontend_asset_failure' "${FIXTURE_DIR}/fail.json" || { echo "missing frontend_asset_failure classification"; exit 1; }

echo "frontend asset hardening tests passed"
