# front-api cache metrics, read on the prod host (GOU-3699)

This runbook reads the byte budget of each front-api Caffeine cache in
production: `cache.weighted.size`, `cache.max.weight` and
`cache.oversized.rejections`, exposed by `CacheConfig` since GOU-3644, and
`cache.weigher.fallbacks`, since GOU-4626. It runs on the prod host as root
(Ops, `server_exec` of the `Remote ops: nudger-prod` connection) and only
reads.

## Access: the Actuator monitor identity

front-api listens on `*:8086` without a separate `management.server.port`.
`/actuator/**` requires the `ACTUATOR_ADMIN` role (`WebSecurityConfig`), held
only by the local monitor identity `o4g.actuator.monitor.*`
(`ActuatorMonitorCredentials`, GOU-1393), which Spring Boot Admin also uses.
A request without that identity gets a 401 on the loopback; from outside,
Caddy answers 404 before any authentication (see the counter-proof below).

- The username is not secret: it is `o4g.actuator.monitor.username` in
  `/opt/open4goods/config/prod/front-api/application-active.yml`.
- The password comes from `O4G_SBA_PASSWORD`, rendered into the config tree
  file `/etc/open4goods/secrets/front-api/o4g.actuator.monitor.password`
  (root, 0600; see [Service secrets](prod-service-secrets.md)).

No new secret and no code change are needed. The command below:

- never prints the identity: no `echo`, no `set -x`, and the password is not
  a command argument, so it does not show in `ps` or in the `server_exec`
  journal;
- writes `user = "<name>:<password>"` into a `curl -K` file created by
  `mktemp` under `umask 077` (mode 0600) and deleted on exit;
- calls the loopback only (`127.0.0.1:8086`);
- uses no `${...}` expansion: `server_exec` runs the command in a systemd unit
  (`ops-<id>`), which expands `${...}` itself before the shell sees it.

## Command

Run it as is through `server_exec` on `nudger-prod`, with a `reason` such as
"read-only: front-api cache metrics through the local Actuator".

```sh
set +x; umask 077
yml=/opt/open4goods/config/prod/front-api/application-active.yml
pwf=/etc/open4goods/secrets/front-api/o4g.actuator.monitor.password
base=http://127.0.0.1:8086/actuator/metrics
cfg=$(mktemp) || exit 1
trap 'rm -f "$cfg"' EXIT
user=$(awk '/^ *actuator:/{a=1;next} a&&/^ *monitor:/{m=1;next} m&&/^ *username:/{v=$2;gsub(/["\047]/,"",v);print v;exit}' "$yml")
[ -n "$user" ] && [ -s "$pwf" ] || { echo "monitor identity missing" >&2; exit 2; }
{ printf 'user = "%s:' "$user"; sed 's/[\\"]/\\&/g' "$pwf" | tr -d '\n'; printf '"\n'; } > "$cfg"
unset user
get() { curl -sS -f -K "$cfg" "$base/$1"; }
val() { get "$1?tag=cache:$2" 2>/dev/null | jq -r '.measurements[0].value // empty | floor'; }
caches=$(get cache.weighted.size | jq -r '.availableTags[]|select(.tag=="cache")|.values[]' | sort)
[ -n "$caches" ] || { echo "actuator refused or unreachable" >&2; exit 3; }
echo "front-api caches, $(hostname) $(date -Is)"
printf '%-28s %14s %14s %6s %10s %10s\n' cache weighted_size max_weight used oversized fallbacks
for c in $caches; do
  w=$(val cache.weighted.size "$c"); x=$(val cache.max.weight "$c"); r=$(val cache.oversized.rejections "$c")
  f=$(val cache.weigher.fallbacks "$c")
  [ -n "$r" ] || r=-
  [ -n "$f" ] || f=-
  printf '%-28s %14s %14s %5.1f%% %10s %10s\n' "$c" "$w" "$x" "$(awk -v w="$w" -v x="$x" 'BEGIN{print (x>0?100*w/x:0)}')" "$r" "$f"
done
```

The cache list comes from the `availableTags` of
`/actuator/metrics/cache.weighted.size`, so a new cache shows up without
editing the command. Exit codes: 2, identity missing (render it with
`serviceSecrets.yml`, see [Service secrets](prod-service-secrets.md); do not
create it by hand); 3, 401 or front-api down (`systemctl status
nudger-jvm@front-api`).

Output on 2026-12-05 (sizes in bytes), before the `fallbacks` column:

```text
front-api caches, NUDGER-PROD 2026-12-05T16:48:51+01:00
cache                         weighted_size     max_weight   used  oversized
FOREVER_LOCAL_CACHE                  149898      134217728   0.1%          0
ONE_DAY_LOCAL_CACHE                       0      268435456   0.0%          0
ONE_HOUR_LOCAL_CACHE               16512768      268435456   6.2%          0
ONE_MINUTE_LOCAL_CACHE                    0       33554432   0.0%          0
```

## Reading the values

- `weighted_size` is what `CacheValueWeigher` estimates, not the retained heap.
  It stays at or under `max_weight`: Caffeine evicts on the writing thread
  (`executor(Runnable::run)`, GOU-3644). A value above the budget for more
  than one read means the eviction no longer holds: compare with a class
  histogram (`jvmdiag`, skill `jvm-diagnostics`).
- `oversized` counts values measured, then refused because they weigh more than
  1/16 of the budget (`BoundedCaffeineCache`). A counter that grows means those
  responses are never cached: look at which endpoint produces them before
  raising the budget.
- `fallbacks` (`cache.weigher.fallbacks`) counts values the weigher could not
  measure. Expected: 0. Any increase over 10 minutes is a defect to report to
  the CTO, with the value class given by the warning `Weigher could not size`
  in the front-api log (one per class and per start).
- A refused value is in one counter only, and their sum is the number of values
  answered without being cached. Neither threatens the heap: the byte budget
  holds, the cost is a recomputation per request. `fallbacks` growing with
  `weighted_size` near 0 means an empty cache: expect more load on
  Elasticsearch. Before GOU-4626, an unmeasurable value was cached for 4 KB,
  which filled the heap on 2026-12-19 (GOU-4619) while `weighted_size` stayed
  under the budget.
- Budgets and TTLs are `front.cache.*` (`CacheProperties`), set per
  environment in `application-active.yml` (open4goods-config).

## Counter-proof: no access from outside

From any host outside nudger-prod, without credentials:

```sh
curl -s -o /dev/null -w '%{http_code}\n' https://front-api.nudger.fr/actuator/metrics
curl -s -o /dev/null -w '%{http_code}\n' https://nudger.fr/actuator/metrics
curl -sS -o /dev/null --connect-timeout 8 http://136.243.46.60:8086/actuator/metrics
```

Expected, as on 2026-12-05 after GOU-3705: `404`, `404`, then `Failed to
connect ... Timeout was reached` (ufw opens only 22, 80, 443 and 9200).

Caddy proxies the `front-api.nudger.fr` site to `127.0.0.1:8086` but answers
404 itself on `/actuator*` (`open4good/fleet`,
`roles/caddy/templates/nudger-prod.Caddyfile.j2`, GOU-3705): the Actuator is
reachable only on the host, behind the Spring Basic authentication. Spring
Boot Admin is not affected: it reads `http://NUDGER-PROD:8086/actuator`
directly, without Caddy.
