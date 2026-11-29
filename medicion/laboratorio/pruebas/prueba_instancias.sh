#!/bin/bash
set -u
AQUI="$(cd "$(dirname "$0")" && pwd)"
ARNES="$AQUI/../../escritura/carga_escritura.sh"
TMP="$(mktemp -d)"
FALLOS=0
ok() { echo "ok   - $1"; }
mal() { echo "FALLA - $1"; FALLOS=$((FALLOS + 1)); }
igual() { if [ "$2" = "$3" ]; then ok "$1"; else mal "$1 (esperado '$3', obtenido '$2')"; fi; }
contiene() { case "$2" in *"$3"*) ok "$1" ;; *) mal "$1 (no contiene '$3')" ;; esac; }
no_contiene() { case "$2" in *"$3"*) mal "$1 (contiene '$3')" ;; *) ok "$1" ;; esac; }

PUERTO=18080
SAL="$TMP"
. "$AQUI/../imagenes.sh"
. "$AQUI/../instancias.sh"

igual "prefijo kill con 2" "$(prefijo_instancias caos_instancias_kill_n2)" "kill 2"
igual "prefijo term con 2" "$(prefijo_instancias caos_instancias_term_n2)" "term 2"
igual "prefijo kill_volver con 3" "$(prefijo_instancias caos_instancias_kill_volver_n3)" "kill_volver 3"
igual "prefijo sincaida con 2" "$(prefijo_instancias caos_instancias_sincaida_n2)" "sincaida 2"
for invalido in caos_backend_kill caos_instancias_kill_n9 caos_instancias_kill_n1 caos_instancias_otro_n2 caos_instancias_kill_n caos_instancias_kill_nx despues antes; do
  if prefijo_instancias "$invalido" > /dev/null; then mal "prefijo '$invalido' debe rechazarse"; else ok "prefijo '$invalido' se rechaza"; fi
done

igual "la primera instancia conserva el nombre de siempre" "$(nombre_instancia despues 1)" "sv-despues"
igual "la segunda instancia" "$(nombre_instancia despues 2)" "sv-despues-2"
igual "la tercera instancia" "$(nombre_instancia despues 3)" "sv-despues-3"
igual "puerto de la primera instancia" "$(puerto_instancia 1)" "18080"
igual "puerto de la segunda instancia" "$(puerto_instancia 2)" "18082"
igual "puerto de la tercera instancia" "$(puerto_instancia 3)" "18083"

cfg2="$(generar_haproxy_cfg despues 2)"
contiene "balanceador: primera instancia" "$cfg2" "server i1 sv-despues:8080 check"
contiene "balanceador: segunda instancia" "$cfg2" "server i2 sv-despues-2:8080 check"
no_contiene "balanceador con 2 no incluye tercera" "$cfg2" "server i3"
contiene "balanceador comprueba readiness" "$cfg2" "uri /api/v1/actuator/health/readiness"
contiene "balanceador espera 200" "$cfg2" "http-check expect status 200"
contiene "balanceador reintenta en otra instancia" "$cfg2" "option redispatch"
contiene "balanceador registra cada petición" "$cfg2" "option httplog"
contiene "balanceador reparte por turnos" "$cfg2" "balance roundrobin"
contiene "balanceador arranca aunque una instancia aún no resuelva" "$cfg2" "init-addr libc,none"
contiene "la validación del balanceador usa la red de las instancias" "$(cat "$AQUI/../instancias.sh")" 'docker run --rm --network sv-net -v "$cfg:'
no_contiene "balanceador no añade X-Forwarded-For" "$cfg2" "forwardfor"
cfg3="$(generar_haproxy_cfg despues 3)"
contiene "balanceador con 3 incluye la tercera" "$cfg3" "server i3 sv-despues-3:8080 check"

definir_env_multi kill
igual "kill solo activa el tiempo real distribuido" "${ENV_MULTI[*]}" "-e REALTIME_DISTRIBUIDO=true"
definir_env_multi sincaida
contiene "sincaida activa el tiempo real distribuido" "${ENV_MULTI[*]}" "REALTIME_DISTRIBUIDO=true"
contiene "sincaida fuerza la tarea de recordatorios" "${ENV_MULTI[*]}" "REMINDERS_CRON=0 * * * * *"
contiene "sincaida fuerza la purga de cuentas" "${ENV_MULTI[*]}" "APP_ACCOUNT_CLOSURE_PURGE_CRON=0 * * * * *"
contiene "sincaida fuerza la revisión de autorizaciones" "${ENV_MULTI[*]}" "APP_PET_AUTHORIZATION_REVIEW_CRON=0 * * * * *"
contiene "sincaida fuerza el cierre de vínculos" "${ENV_MULTI[*]}" "APP_PET_LINK_EXPIRATION_CRON=0 * * * * *"
contiene "sincaida registra los bloqueos de ShedLock" "${ENV_MULTI[*]}" "LOGGING_LEVEL_NET_JAVACRUMBS_SHEDLOCK=DEBUG"
igual "sincaida: 6 variables (12 argumentos)" "${#ENV_MULTI[@]}" "12"

mkdir -p "$TMP/codigo/src/test/resources/keys"
printf -- '-----BEGIN PRIVATE KEY-----\r\nAAAA\r\nBBBB\r\n-----END PRIVATE KEY-----\r\n' > "$TMP/codigo/src/test/resources/keys/e2e_private_key.pem"
printf -- '-----BEGIN PUBLIC KEY-----\nCCCC\n-----END PUBLIC KEY-----\n' > "$TMP/codigo/src/test/resources/keys/e2e_public_key.pem"
preparar_llaves_inline "$TMP/codigo" && ok "las llaves se preparan" || mal "las llaves se preparan"
igual "llave privada en una línea con \\n literales" "$JWT_PRIVADA_LAB" '-----BEGIN PRIVATE KEY-----\nAAAA\nBBBB\n-----END PRIVATE KEY-----\n'
igual "llave pública en una línea con \\n literales" "$JWT_PUBLICA_LAB" '-----BEGIN PUBLIC KEY-----\nCCCC\n-----END PUBLIC KEY-----\n'
case "$JWT_PRIVADA_LAB" in *$'\n'*|*$'\r'*) mal "la llave privada no debe contener saltos reales" ;; *) ok "la llave privada no contiene saltos reales" ;; esac
preparar_llaves_inline "$TMP/no_existe" && mal "sin llaves debe fallar" || ok "sin llaves falla"

contiene "iniciar_backend admite otro nombre de contenedor" "$(cat "$ARNES")" '${NOMBRE_CONTENEDOR:-sv-$v}'
contiene "iniciar_backend admite otro puerto" "$(cat "$ARNES")" '${PUERTO_HOST:-$PUERTO}'
contiene "iniciar_backend conserva las llaves por archivo por defecto" "$(cat "$ARNES")" '${JWT_PRIVADA_LAB:-file:/app/keys/private_key.pem}'
contiene "k6 entra por el balanceador cuando hay varias instancias" "$(cat "$ARNES")" 'BASE_URL="$url_k6"'
contiene "el reposo también se mide con una sola instancia" "$(cat "$ARNES")" 'reposo_instancias "$v" 1 "$etiqueta"'
contiene "el modo de instancias es opcional" "$(cat "$ARNES")" '[ "$MODO_INSTANCIAS" = 1 ] && inst="$(prefijo_instancias "$prefijo")"'

cuerpo_salud="$(sed -n '/^esperar_salud() {/,/^}/p' "$ARNES")"
contiene "esperar_salud usa el puerto por defecto" "$cuerpo_salud" 'p="${1:-$PUERTO}"'

echo
if [ "$FALLOS" -eq 0 ]; then echo "todas las comprobaciones pasaron"; else echo "$FALLOS comprobaciones fallaron"; exit 1; fi
