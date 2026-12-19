#!/usr/bin/env bash
# GOU-4526 : LCP labo de l'encart, protocole GOU-3579 (Lighthouse 12.8.2, mobile simulé, 3 passes), témoin (sans
# cookie) et variantes a et b sur la même build locale. Passes entrelacées (passe > page > état) pour répartir la
# charge de l'hôte, relevée avant chaque run. PRESET=desktop pour la passe 1440 (mobile par défaut). BASE : passer par
# br-proxy.mjs (http://127.0.0.1:4102) pour un transfert compressé comme en prod.
# PASSES (3 par défaut) et PAGES_IDX (indices des pages, ex. « 2 3 » pour les guides) restreignent la série.
# Usage : LH=<lighthouse 12.8.2> CHROME_PATH=<chromium> [PRESET=desktop] [BASE=…] lh.sh <sortie>
set -euo pipefail
OUT=${1:?sortie}; B=${BASE:-http://127.0.0.1:4101}; mkdir -p "$OUT"
PAGES=(/blog/quelle-taille-de-tv-choisir-pour-son-salon /blog/quel-volume-de-four-choisir /televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir /televiseurs/tv-60-hz-ou-120-hz-quelle-difference)
for pass in $(seq 1 "${PASSES:-3}"); do for i in ${PAGES_IDX:-${!PAGES[@]}}; do for v in 0 a b; do
  hdr='{}'; [ "$v" != 0 ] && hdr="{\"Cookie\":\"nudger-proto-encart=$v\"}"
  f="$OUT/p$i-$v-$pass.json"
  echo "$(date -u +%H:%M:%S) load $(cut -d' ' -f1-3 /proc/loadavg) p$i $v $pass" >> "$OUT/charge.log"
  "$LH" "$B${PAGES[$i]}" --quiet ${PRESET:+--preset=$PRESET} --only-categories=performance --output=json --output-path="$f" \
    --extra-headers="$hdr" --blocked-url-patterns='*plausible*' --blocked-url-patterns='*hotjar*' --blocked-url-patterns='*/contrib/*' \
    --chrome-flags='--headless=new --no-sandbox' || echo "échec p$i $v $pass" >> "$OUT/charge.log"
done; done; done
