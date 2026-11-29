#!/bin/bash
# Funciones del modo de varias instancias del laboratorio. Las carga carga_escritura.sh;
# sin una variante caos_instancias_<evento>_n<N> no se usa ninguna.

PUERTO_LB="${PUERTO_LB:-18090}"
MODO_INSTANCIAS="${MODO_INSTANCIAS:-0}"
ENV_MULTI=()

nombre_instancia() {
  if [ "$2" -eq 1 ]; then echo "sv-$1"; else echo "sv-$1-$2"; fi
}

puerto_instancia() {
  if [ "$1" -eq 1 ]; then echo "$PUERTO"; else echo $((PUERTO + $1)); fi
}

prefijo_instancias() {
  local resto n evento
  case "$1" in
    caos_instancias_*_n[0-9]*) ;;
    *) return 1 ;;
  esac
  resto="${1#caos_instancias_}"
  n="${resto##*_n}"
  evento="${resto%_n*}"
  case "$n" in ''|*[!0-9]*) return 1 ;; esac
  [ "$n" -ge 2 ] && [ "$n" -le 5 ] || return 1
  case "$evento" in kill|term|kill_volver|sincaida) ;; *) return 1 ;; esac
  echo "$evento $n"
}

generar_haproxy_cfg() {
  local v="$1" n="$2" i
  cat <<'EOF'
global
    log stdout format raw local0
    maxconn 4096

defaults
    mode http
    log global
    option httplog
    option dontlognull
    option redispatch
    retries 2
    timeout connect 3s
    timeout client 60s
    timeout server 60s
    timeout check 2s

frontend entrada
    bind *:8080
    default_backend instancias

backend instancias
    balance roundrobin
    option httpchk
    http-check send meth GET uri /api/v1/actuator/health/readiness ver HTTP/1.1 hdr Host lb.local
    http-check expect status 200
    default-server inter 2s fall 2 rise 2 init-addr libc,none
EOF
  for i in $(seq 1 "$n"); do
    echo "    server i$i $(nombre_instancia "$v" "$i"):8080 check"
  done
}

preparar_llaves_inline() {
  local dir="$1" priv pub
  priv="$dir/src/test/resources/keys/e2e_private_key.pem"
  pub="$dir/src/test/resources/keys/e2e_public_key.pem"
  [ -f "$priv" ] && [ -f "$pub" ] || return 1
  JWT_PRIVADA_LAB="$(tr -d '\r' < "$priv" | awk 'NF { printf "%s\\n", $0 }')"
  JWT_PUBLICA_LAB="$(tr -d '\r' < "$pub" | awk 'NF { printf "%s\\n", $0 }')"
}

definir_env_multi() {
  local evento="$1"
  ENV_MULTI=(-e REALTIME_DISTRIBUIDO=true)
  if [ "$evento" = "sincaida" ]; then
    ENV_MULTI+=(
      -e "REMINDERS_CRON=0 * * * * *"
      -e "APP_ACCOUNT_CLOSURE_PURGE_CRON=0 * * * * *"
      -e "APP_PET_AUTHORIZATION_REVIEW_CRON=0 * * * * *"
      -e "APP_PET_LINK_EXPIRATION_CRON=0 * * * * *"
      -e LOGGING_LEVEL_NET_JAVACRUMBS_SHEDLOCK=DEBUG
    )
  fi
}

levantar_instancias_extra() {
  local v="$1" n="$2" i
  for i in $(seq 2 "$n"); do
    NOMBRE_CONTENEDOR="$(nombre_instancia "$v" "$i")" PUERTO_HOST="$(puerto_instancia "$i")" \
      iniciar_backend "$v" none "$CPUS" "$MEMORIA" ""
  done
  for i in $(seq 2 "$n"); do
    esperar_salud "$(puerto_instancia "$i")" > /dev/null \
      || { docker logs "$(nombre_instancia "$v" "$i")" 2>&1 | tail -60 | tee -a "$SAL/logs/orquestador.log"; fallo "la instancia $i no arrancó"; }
  done
}

levantar_balanceador() {
  local v="$1" n="$2" etiqueta="$3" cfg i
  cfg="$SAL/haproxy_${etiqueta}.cfg"
  generar_haproxy_cfg "$v" "$n" > "$cfg"
  docker run --rm --network sv-net -v "$cfg:/usr/local/etc/haproxy/haproxy.cfg:ro" "$IMG_HAPROXY" haproxy -c -f /usr/local/etc/haproxy/haproxy.cfg > "$SAL/logs/haproxy_validacion_${etiqueta}.log" 2>&1 \
    || { cat "$SAL/logs/haproxy_validacion_${etiqueta}.log" | tee -a "$SAL/logs/orquestador.log"; fallo "la configuración del balanceador no es válida"; }
  docker rm -f sv-lb > /dev/null 2>&1 || true
  docker run -d --name sv-lb --network sv-net -p "127.0.0.1:$PUERTO_LB:8080" -v "$cfg:/usr/local/etc/haproxy/haproxy.cfg:ro" "$IMG_HAPROXY" > /dev/null \
    || fallo "no se pudo levantar el balanceador"
  for i in $(seq 1 60); do
    curl -fsS --max-time 2 "http://127.0.0.1:$PUERTO_LB/api/v1/actuator/health" > /dev/null 2>&1 && return 0
    sleep 1
  done
  docker logs sv-lb 2>&1 | tail -30 | tee -a "$SAL/logs/orquestador.log"
  fallo "el balanceador no responde"
}

muestrear_bloqueos() {
  local v="$1" archivo="$2" previo="" actual linea
  : > "$archivo"
  while true; do
    actual="$(docker exec sv-pg psql -U postgres -d "$v" -tAF'|' -c "SELECT name, locked_at, lock_until, locked_by FROM shedlock ORDER BY name" 2> /dev/null)"
    if [ -n "$actual" ] && [ "$actual" != "$previo" ]; then
      while IFS= read -r linea; do
        [ -n "$linea" ] && echo "$(date +%s.%N)|$linea" >> "$archivo"
      done <<< "$actual"
      previo="$actual"
    fi
    sleep 1
  done
}

muestrear_conexiones() {
  local v="$1" archivo="$2" instante linea
  : > "$archivo"
  while true; do
    instante="$(date +%s)"
    docker exec sv-pg psql -U postgres -d "$v" -tAF'|' -c "SELECT coalesce(nullif(application_name, ''), '(sin nombre)'), count(*) FROM pg_stat_activity WHERE datname = '$v' GROUP BY 1 ORDER BY 1" 2> /dev/null \
      | while IFS= read -r linea; do [ -n "$linea" ] && echo "$instante|$linea" >> "$archivo"; done
    sleep 5
  done
}

esperar_ok_en() {
  local url="$1" tope="${2:-300}" i
  for i in $(seq 1 $((tope * 2))); do
    if curl -fsS --max-time 2 "$url" > /dev/null 2>&1; then date +%s.%N; return 0; fi
    sleep 0.5
  done
  return 1
}

evento_instancias() {
  local v="$1" etiqueta="$2" evento="$3" n="$4" espera="$5"
  local victima puerto_victima t_inicio t_evento t_apagada="" t_ok_balanceador="" t_victima_arrancada="" t_victima_ok=""
  victima="$(nombre_instancia "$v" 2)"
  puerto_victima="$(puerto_instancia 2)"
  t_inicio="$(date +%s.%N)"
  sleep "$espera"
  t_evento="$(date +%s.%N)"
  case "$evento" in
    kill|kill_volver)
      docker kill "$victima" > /dev/null 2>&1
      t_apagada="$(date +%s.%N)" ;;
    term)
      docker stop -t "${TIEMPO_APAGADO_S:-30}" "$victima" > /dev/null 2>&1
      t_apagada="$(date +%s.%N)" ;;
  esac
  if [ "$evento" != "sincaida" ]; then
    t_ok_balanceador="$(esperar_ok_en "http://127.0.0.1:$PUERTO_LB/api/v1/actuator/health" 120)" || t_ok_balanceador=""
  fi
  if [ "$evento" = "kill_volver" ]; then
    sleep "${VOLVER_TRAS_S:-60}"
    docker start "$victima" > /dev/null 2>&1
    t_victima_arrancada="$(date +%s.%N)"
    t_victima_ok="$(esperar_ok_en "http://127.0.0.1:$puerto_victima/api/v1/actuator/health/readiness" 180)" || t_victima_ok=""
  fi
  jq -n --arg evento "instancias_$evento" --argjson n "$n" --arg victima "$victima" \
    --arg inicio "$t_inicio" --arg evento_t "$t_evento" --arg apagada "$t_apagada" --arg ok_lb "$t_ok_balanceador" \
    --arg arrancada "$t_victima_arrancada" --arg victima_ok "$t_victima_ok" \
    '{secuencia_antes:"", secuencia_despues:"", evento:$evento, instancias:$n, victima:$victima,
      t_inicio_k6:($inicio|tonumber), t_evento:($evento_t|tonumber), t_bd_listo:null,
      t_backend_ok:(if $ok_lb=="" then null else ($ok_lb|tonumber) end),
      t_apagada:(if $apagada=="" then null else ($apagada|tonumber) end),
      t_victima_arrancada:(if $arrancada=="" then null else ($arrancada|tonumber) end),
      t_victima_ok:(if $victima_ok=="" then null else ($victima_ok|tonumber) end)}' \
    > "$SAL/niveles/caos_${etiqueta}.json"
}

recoger_instancias() {
  local v="$1" n="$2" etiqueta="$3" i nombre estado
  docker logs -t sv-lb > "$SAL/logs/haproxy_${etiqueta}.log" 2>&1 || true
  gzip -f "$SAL/logs/haproxy_${etiqueta}.log" 2> /dev/null || true
  for i in $(seq 2 "$n"); do
    nombre="$(nombre_instancia "$v" "$i")"
    docker logs "$nombre" > "$SAL/logs/backend_carga_${etiqueta}_i$i.log" 2>&1 || true
    estado="$(docker inspect "$nombre" --format '{{.State.OOMKilled}}|{{.RestartCount}}|{{.State.Running}}|{{.State.ExitCode}}' 2> /dev/null || echo 'desconocido|0|false|-1')"
    jq -n --arg nombre "$nombre" --argjson instancia "$i" --arg estado "$estado" \
      '($estado|split("|")) as $e | {nombre:$nombre, instancia:$instancia, oom:$e[0], reinicios:$e[1], corriendo:$e[2], codigo_salida:$e[3]}' \
      > "$SAL/niveles/instancia_estado_${etiqueta}_i$i.json" 2> /dev/null || true
    docker rm -f "$nombre" > /dev/null 2>&1 || true
  done
  docker rm -f sv-lb > /dev/null 2>&1 || true
}

reposo_instancias() {
  local v="$1" n="$2" etiqueta="$3" i nombre lectura fin calls0 calls1
  local archivo="$SAL/niveles/reposo_${etiqueta}.csv"
  echo "instante,instancia,cpu,memoria" > "$archivo"
  calls0="$(docker exec sv-pg psql -U postgres -d "$v" -tAc "SELECT coalesce(sum(calls), 0) FROM pg_stat_statements" 2> /dev/null | tr -d '[:space:]')"
  fin=$(( $(date +%s) + ${REPOSO_S:-30} ))
  while [ "$(date +%s)" -lt "$fin" ]; do
    for i in $(seq 1 "$n"); do
      nombre="$(nombre_instancia "$v" "$i")"
      lectura="$(docker stats --no-stream --format '{{.CPUPerc}},{{.MemUsage}}' "$nombre" 2> /dev/null || true)"
      [ -n "$lectura" ] && echo "$(date +%s),$i,$lectura" >> "$archivo"
    done
    sleep 3
  done
  calls1="$(docker exec sv-pg psql -U postgres -d "$v" -tAc "SELECT coalesce(sum(calls), 0) FROM pg_stat_statements" 2> /dev/null | tr -d '[:space:]')"
  echo "${calls0:-0}|${calls1:-0}|${REPOSO_S:-30}|$n" > "$SAL/niveles/reposo_sql_${etiqueta}.txt"
}
