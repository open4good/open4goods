#!/usr/bin/env bash
# Measures how long a contributor needs to launch Nudger locally by following the README
# section "Running Locally (Offline Mode)": fresh clone -> build -> front-api answers ->
# frontend answers. Each step is timed; the first failing step is named in the report.
#
# Usage: scripts/dev/measure-local-launch.sh [--repo URL|PATH] [--ref BRANCH|TAG] [--out DIR]
#
# Environment:
#   API_PORT       front-api port (default 8082, README value)
#   FRONT_PORT     Nuxt dev port (default 3000, README value)
#   API_TIMEOUT    seconds to wait for the first HTTP answer of the API (default 600)
#   FRONT_TIMEOUT  seconds to wait for the first HTTP answer of the frontend (default 900)
#   SKIP_TESTS     "true" (default) adds -DskipTests to mvn install
#
# On the shared build host, use ports 4100-4109 (API_PORT=4100 FRONT_PORT=4101).
# Outputs: <out>/local-launch-timing.json, <out>/local-launch-timing.md, <out>/logs/*.log.
# Exit code: 0 when every step succeeds, 1 when a step fails (named in failed_step), 2 on usage error.

set -euo pipefail

REPO="https://github.com/open4good/open4goods.git"
REF="main"
OUT_DIR="./local-launch-report"
API_PORT="${API_PORT:-8082}"
FRONT_PORT="${FRONT_PORT:-3000}"
API_TIMEOUT="${API_TIMEOUT:-600}"
FRONT_TIMEOUT="${FRONT_TIMEOUT:-900}"
SKIP_TESTS="${SKIP_TESTS:-true}"

usage() {
    sed -n '2,17p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --repo) REPO="${2:?--repo needs a value}"; shift 2 ;;
        --ref) REF="${2:?--ref needs a value}"; shift 2 ;;
        --out) OUT_DIR="${2:?--out needs a value}"; shift 2 ;;
        -h | --help) usage; exit 0 ;;
        *) echo "Unknown argument: $1" >&2; usage >&2; exit 2 ;;
    esac
done

# A local path is cloned through file:// so that --depth 1 is honoured.
if [[ -d "${REPO}" ]]; then
    REPO="file://$(cd "${REPO}" && pwd)"
fi

mkdir -p "${OUT_DIR}/logs"
OUT_DIR="$(cd "${OUT_DIR}" && pwd)"
LOG_DIR="${OUT_DIR}/logs"
WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/nudger-local-launch.XXXXXX")"
CLONE_DIR="${WORK_DIR}/open4goods"
API_URL_PROBED="http://127.0.0.1:${API_PORT}/actuator/health"
FRONT_URL_PROBED="http://127.0.0.1:${FRONT_PORT}/"

API_PID=""
FRONT_PID=""
STEPS=()        # "name|status|seconds|detail"
FAILED_STEP=""
SHA=""
NOTES=()
START_DATE="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
START_EPOCH="$(date +%s)"

# Stops a process group started with setsid, then waits for it.
stop_group() {
    local pid="$1"
    [[ -n "${pid}" ]] || return 0
    if kill -0 "${pid}" 2>/dev/null; then
        kill -TERM -- "-${pid}" 2>/dev/null || true
        for _ in $(seq 1 20); do
            kill -0 "${pid}" 2>/dev/null || break
            sleep 1
        done
        kill -KILL -- "-${pid}" 2>/dev/null || true
    fi
    wait "${pid}" 2>/dev/null || true
}

cleanup() {
    stop_group "${FRONT_PID}"
    stop_group "${API_PID}"
    rm -rf "${WORK_DIR}"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

port_in_use() {
    (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null
}

# Prints the HTTP status code of the first answer, or nothing while nobody answers.
http_code() {
    local code
    code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 30 "$1" 2>/dev/null || true)"
    [[ "${code}" =~ ^[1-5][0-9][0-9]$ ]] && echo "${code}"
    return 0
}

# Waits until URL answers with any HTTP code; fails early when the process dies.
wait_http() {
    local url="$1" pid="$2" timeout="$3" deadline code
    deadline=$(( $(date +%s) + timeout ))
    while (( $(date +%s) < deadline )); do
        code="$(http_code "${url}")"
        if [[ -n "${code}" ]]; then
            STEP_DETAIL="HTTP ${code} on ${url}"
            return 0
        fi
        if ! kill -0 "${pid}" 2>/dev/null; then
            STEP_DETAIL="process exited before answering on ${url}"
            return 1
        fi
        sleep 2
    done
    STEP_DETAIL="no HTTP answer on ${url} after ${timeout}s"
    return 1
}

# run_step NAME FUNCTION: times FUNCTION, records the result and stops at the first failure.
run_step() {
    local name="$1" fn="$2" t0 t1 status
    STEP_DETAIL=""
    echo "==> ${name}" >&2
    t0="$(date +%s)"
    if "${fn}" >"${LOG_DIR}/${name}.log" 2>&1; then status="ok"; else status="failed"; fi
    t1="$(date +%s)"
    if [[ "${status}" == "failed" && -z "${STEP_DETAIL}" ]]; then
        STEP_DETAIL="$(tail -n 1 "${LOG_DIR}/${name}.log" | tr -d '"\\|' | cut -c1-200)"
    fi
    STEPS+=("${name}|${status}|$(( t1 - t0 ))|${STEP_DETAIL//|/ }")
    echo "    ${status} in $(( t1 - t0 ))s ${STEP_DETAIL}" >&2
    if [[ "${status}" == "failed" ]]; then
        FAILED_STEP="${name}"
        write_report
        echo "Step '${name}' failed, see ${LOG_DIR}/${name}.log" >&2
        exit 1
    fi
}

step_clone() {
    git clone --depth 1 --branch "${REF}" "${REPO}" "${CLONE_DIR}" &&
        SHA="$(git -C "${CLONE_DIR}" rev-parse HEAD)"
}

step_prereqs() {
    local ok=true
    bash "${CLONE_DIR}/scripts/dev-doctor.sh" || true
    for cmd in git java mvn node pnpm curl; do
        command -v "${cmd}" >/dev/null 2>&1 || { echo "missing: ${cmd}"; STEP_DETAIL="missing ${cmd}"; ok=false; }
    done
    local max_map
    max_map="$(cat /proc/sys/vm/max_map_count 2>/dev/null || echo unknown)"
    echo "vm.max_map_count=${max_map}"
    if [[ "${max_map}" != "unknown" && "${max_map}" -lt 262144 ]]; then
        NOTES+=("vm.max_map_count=${max_map} < 262144 (warning only: offline mode does not use Elasticsearch)")
    fi
    for port in "${API_PORT}" "${FRONT_PORT}"; do
        if port_in_use "${port}"; then
            echo "port ${port} already in use"
            STEP_DETAIL="port ${port} already in use"
            ok=false
        fi
    done
    [[ "${ok}" == "true" ]]
}

step_build() {
    local args=(-q install)
    [[ "${SKIP_TESTS}" == "true" ]] && args+=(-DskipTests)
    (cd "${CLONE_DIR}" && mvn "${args[@]}")
}

step_api() {
    if port_in_use "${API_PORT}"; then STEP_DETAIL="port ${API_PORT} already in use"; return 1; fi
    # README: mvn spring-boot:run -pl front-api (local is the default profile).
    cd "${CLONE_DIR}"
    SERVER_PORT="${API_PORT}" setsid mvn -q spring-boot:run -pl front-api \
        -Dspring-boot.run.profiles=local >"${LOG_DIR}/api-process.log" 2>&1 &
    API_PID=$!
    wait_http "${API_URL_PROBED}" "${API_PID}" "${API_TIMEOUT}"
}

step_frontend_install() {
    (cd "${CLONE_DIR}/frontend" && pnpm install)
}

step_frontend() {
    if port_in_use "${FRONT_PORT}"; then STEP_DETAIL="port ${FRONT_PORT} already in use"; return 1; fi
    # README "Frontend environment variables": passed through the environment instead of a .env file.
    cd "${CLONE_DIR}/frontend"
    API_URL="http://127.0.0.1:${API_PORT}" TOKEN_COOKIE_NAME=access_token REFRESH_COOKIE_NAME=refresh_token \
        PORT="${FRONT_PORT}" HOST=127.0.0.1 setsid pnpm dev >"${LOG_DIR}/frontend-process.log" 2>&1 &
    FRONT_PID=$!
    wait_http "${FRONT_URL_PROBED}" "${FRONT_PID}" "${FRONT_TIMEOUT}"
}

json_escape() {
    local s="$1"
    s="${s//\\/\\\\}"
    s="${s//\"/\\\"}"
    printf '%s' "${s}" | tr -d '\000-\037'
}

write_report() {
    local total=$(( $(date +%s) - START_EPOCH )) json="${OUT_DIR}/local-launch-timing.json" md="${OUT_DIR}/local-launch-timing.md"
    local entry name status seconds detail sep="" title
    {
        printf '{\n  "date": "%s",\n  "repo": "%s",\n  "ref": "%s",\n  "sha": "%s",\n' \
            "${START_DATE}" "$(json_escape "${REPO}")" "$(json_escape "${REF}")" "${SHA}"
        printf '  "skip_tests": %s,\n  "api_url_probed": "%s",\n  "front_url_probed": "%s",\n' \
            "${SKIP_TESTS}" "${API_URL_PROBED}" "${FRONT_URL_PROBED}"
        printf '  "total_seconds": %s,\n  "failed_step": %s,\n  "steps": [' \
            "${total}" "$([[ -n "${FAILED_STEP}" ]] && printf '"%s"' "${FAILED_STEP}" || printf 'null')"
        for entry in "${STEPS[@]}"; do
            IFS='|' read -r name status seconds detail <<<"${entry}"
            printf '%s\n    {"step": "%s", "status": "%s", "seconds": %s, "detail": "%s"}' \
                "${sep}" "${name}" "${status}" "${seconds}" "$(json_escape "${detail}")"
            sep=","
        done
        printf '\n  ],\n  "notes": ['
        sep=""
        for entry in "${NOTES[@]+"${NOTES[@]}"}"; do
            printf '%s"%s"' "${sep}" "$(json_escape "${entry}")"
            sep=", "
        done
        printf ']\n}\n'
    } >"${json}"

    if [[ -n "${FAILED_STEP}" ]]; then
        title="Local launch: failed at step \`${FAILED_STEP}\`"
    else
        title="Local launch: OK in ${total}s"
    fi
    {
        printf '## %s\n\n' "${title}"
        # shellcheck disable=SC2016  # backticks are Markdown, not command substitution
        printf 'Ref `%s` (`%s`), %s. Probes: API `%s`, frontend `%s`. Tests skipped: %s.\n\n' \
            "${REF}" "${SHA:-unknown}" "${START_DATE}" "${API_URL_PROBED}" "${FRONT_URL_PROBED}" "${SKIP_TESTS}"
        printf '| Step | Status | Seconds | Detail |\n|---|---|---:|---|\n'
        for entry in "${STEPS[@]}"; do
            IFS='|' read -r name status seconds detail <<<"${entry}"
            printf '| %s | %s | %s | %s |\n' "${name}" "${status}" "${seconds}" "${detail}"
        done
        printf '| **total** | | **%s** | |\n' "${total}"
        for entry in "${NOTES[@]+"${NOTES[@]}"}"; do
            printf '\n- %s' "${entry}"
        done
        printf '\n'
    } >"${md}"
}

run_step clone step_clone
run_step prereqs step_prereqs
run_step build step_build
run_step api step_api
run_step frontend-install step_frontend_install
run_step frontend step_frontend
write_report
cat "${OUT_DIR}/local-launch-timing.md" >&2
