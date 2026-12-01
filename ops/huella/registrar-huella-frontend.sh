#!/usr/bin/env bash
set -Eeuo pipefail

AQUI="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RAMA_DATOS="${RAMA_DATOS:-datos/huella}"
ARCHIVO="huella-frontend.csv"
CABECERA="fecha_utc,url,estado_http,solicitudes,bytes_transferidos,gramos_co2e_swd4,gramos_co2e_swd3,navegador,duracion_ms"

TRABAJO="$(mktemp -d)"
trap 'codigo=$?; git worktree remove --force "$TRABAJO/datos" > /dev/null 2>&1 || true; rm -rf "$TRABAJO"; exit "$codigo"' EXIT

set +e
node "$AQUI/medir-huella-frontend.mjs" > "$TRABAJO/medicion.json"
ESTADO_MEDICION=$?
set -e

cat "$TRABAJO/medicion.json"
jq -e . "$TRABAJO/medicion.json" > /dev/null
FILA="$(jq -r '[.fecha_utc,.url,.estado_http,.solicitudes,.bytes_transferidos,.gramos_co2e_swd4,.gramos_co2e_swd3,.navegador,.duracion_ms] | @csv' "$TRABAJO/medicion.json" | tr -d '\r')"

if git ls-remote --exit-code --heads origin "$RAMA_DATOS" > /dev/null 2>&1; then
  git fetch --depth=1 origin "$RAMA_DATOS"
  git worktree add --detach "$TRABAJO/datos" FETCH_HEAD
else
  git worktree add --detach "$TRABAJO/datos" HEAD
  git -C "$TRABAJO/datos" checkout --orphan "$RAMA_DATOS"
  git -C "$TRABAJO/datos" rm -rf --quiet .
fi

cd "$TRABAJO/datos"
[ -f "$ARCHIVO" ] || echo "$CABECERA" > "$ARCHIVO"
echo "$FILA" >> "$ARCHIVO"
git add "$ARCHIVO"
git -c user.name="github-actions[bot]" -c user.email="41898282+github-actions[bot]@users.noreply.github.com" \
  commit --quiet -m "Medición semanal de la huella del front-end $(date -u +%F)"
git push --quiet origin "HEAD:refs/heads/$RAMA_DATOS"

echo "Fila registrada en la rama $RAMA_DATOS ($ARCHIVO)."
exit "$ESTADO_MEDICION"
