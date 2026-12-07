# VetSoft · API (back-end)

API REST del sistema de gestión clínica veterinaria. Es un servicio Spring Boot que expone la API bajo `/api/v1`, usa PostgreSQL como base de datos y se autentica con JWT firmados con RS256 entregados en cookies `HttpOnly`.

| Componente | Versión |
|---|---|
| Java | 21 |
| Spring Boot | 3.4.2 |
| Maven | wrapper incluido (`mvnw`), no hace falta instalarlo |
| PostgreSQL | 16 o superior (las pruebas de integración continua usan 17) |
| Migraciones | Flyway, línea base `103`, migraciones `V104` en adelante |

El front-end vive en otro repositorio (`frontend`) y tiene su propia guía.

## Índice

1. [Requisitos previos](#1-requisitos-previos)
2. [Obtener el código](#2-obtener-el-código)
3. [Crear la base de datos](#3-crear-la-base-de-datos)
4. [Generar las claves JWT](#4-generar-las-claves-jwt)
5. [Variables de entorno](#5-variables-de-entorno)
6. [Compilar](#6-compilar)
7. [Crear el esquema y arrancar la API](#7-crear-el-esquema-y-arrancar-la-api)
8. [Crear el primer administrador y verificar el acceso](#8-crear-el-primer-administrador-y-verificar-el-acceso)
9. [Pruebas](#9-pruebas)
10. [Despliegue](#10-despliegue)
11. [Solución de problemas](#11-solución-de-problemas)
12. [Documentación relacionada](#12-documentación-relacionada)

Los comandos se dan para **bash** (Linux, macOS, Git Bash) y para **PowerShell** (Windows). Se ejecutan desde la raíz de este repositorio, salvo que se indique otra cosa.

## 1. Requisitos previos

| Herramienta | Para qué | Cómo comprobarla |
|---|---|---|
| JDK 21 (Temurin recomendado) | compilar y ejecutar | `java -version` |
| PostgreSQL 16 o superior, con la extensión `pg_trgm` (viene en el paquete `contrib`) | base de datos | `psql --version` |
| OpenSSL | generar las claves JWT | `openssl version` |
| Git | obtener el código | `git --version` |
| Conexión a Internet la primera vez | `mvnw` descarga Maven y las dependencias | |
| Docker (opcional) | solo para el despliegue con contenedor | `docker --version` |

Servicios externos. Ninguno es necesario para levantar la API en local, pero la función correspondiente no opera sin ellos:

| Servicio | Función que depende de él |
|---|---|
| Servidor SMTP (el proyecto usa Brevo) | verificación de cuenta, recuperación de contraseña, avisos |
| Supabase Storage | archivos clínicos, radiografías, logos |
| Google Cloud (OAuth) | «Continuar con Google» |
| Mercado Pago | cobros en línea |
| Microservicio de IA | análisis de radiografías, laboratorio y diagnóstico |

## 2. Obtener el código

```bash
git clone https://github.com/sistema-gestion-clinico-veterinario/backend.git
cd backend
```

## 3. Crear la base de datos

Con un usuario administrador de PostgreSQL, cree un rol y una base de datos dedicados. La aplicación **no** necesita ser superusuario: basta con que sea dueña de la base, porque PostgreSQL 13 o superior permite al dueño crear la extensión `pg_trgm` (la migración `V138` la crea).

```sql
CREATE ROLE vargasvet LOGIN PASSWORD '<contraseña-de-la-base>';
CREATE DATABASE vargasvet OWNER vargasvet;
```

Por ejemplo, con `psql`:

```bash
psql -h localhost -U postgres -c "CREATE ROLE vargasvet LOGIN PASSWORD '<contraseña-de-la-base>';" -c "CREATE DATABASE vargasvet OWNER vargasvet;"
```

Compruebe el acceso con el rol de la aplicación. Debe responder `1`:

```bash
psql -h localhost -U vargasvet -d vargasvet -tAc "SELECT 1"
```

## 4. Generar las claves JWT

La API firma los tokens con un par de claves RSA. La clave privada debe estar en formato **PKCS#8** y la pública en **X.509** (ambas en PEM), que es lo que produce este comando. Las claves **no se guardan en el repositorio**.

La API las busca por defecto en `~/.vargasvet/keys/`, así que si las deja allí no necesita configurar nada más.

bash:

```bash
mkdir -p ~/.vargasvet/keys
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out ~/.vargasvet/keys/private_key.pem
openssl rsa -pubout -in ~/.vargasvet/keys/private_key.pem -out ~/.vargasvet/keys/public_key.pem
```

PowerShell:

```powershell
New-Item -ItemType Directory -Force "$HOME\.vargasvet\keys" | Out-Null
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$HOME\.vargasvet\keys\private_key.pem"
openssl rsa -pubout -in "$HOME\.vargasvet\keys\private_key.pem" -out "$HOME\.vargasvet\keys\public_key.pem"
```

Para usar otra ubicación, defina `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY` con una URL de recurso, por ejemplo `file:/etc/secrets/private_key.pem`.

## 5. Variables de entorno

La configuración se lee de variables de entorno (`src/main/resources/application.properties`). **No hay archivo `.env`**: se definen en el entorno del proceso o en el panel del servicio de despliegue.

### 5.1 Conjunto mínimo para desarrollo local

**Sin valor por defecto**: si falta alguna de `DATABASE_URL`, `DB_USERNAME`, `DB_PASSWORD`, `SUPABASE_URL` o `SUPABASE_SERVICE_ROLE_KEY`, la API no arranca. Las de Supabase pueden ser valores de relleno si no va a usar archivos. Las de correo no son obligatorias para arrancar, pero sin ellas no se envía ningún correo.

| Variable | Valor para local |
|---|---|
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/vargasvet` |
| `DB_USERNAME` | `vargasvet` |
| `DB_PASSWORD` | la contraseña del paso 3 |
| `MAIL_USERNAME` | usuario SMTP, o `no-usar` (opcional) |
| `MAIL_PASSWORD` | clave SMTP, o `no-usar` (opcional) |
| `SUPABASE_URL` | URL del proyecto Supabase, o `http://localhost:9` |
| `SUPABASE_SERVICE_ROLE_KEY` | clave de servicio, o `no-usar` |

Además, para trabajar en `http://localhost` conviene definir:

| Variable | Valor | Motivo |
|---|---|---|
| `DB_SSL_MODE` | `disable` | el valor por defecto es `require` y una base local sin SSL lo rechaza |
| `COOKIE_SECURE` | `false` | las cookies seguras no viajan por `http` |
| `MANAGEMENT_HEALTH_MAIL_ENABLED` | `false` | sin SMTP real, `/actuator/health` respondería `DOWN` por el indicador de correo |

bash:

```bash
export DATABASE_URL=jdbc:postgresql://localhost:5432/vargasvet
export DB_USERNAME=vargasvet
export DB_PASSWORD='<contraseña-de-la-base>'
export DB_SSL_MODE=disable
export MAIL_USERNAME=no-usar MAIL_PASSWORD=no-usar
export SUPABASE_URL=http://localhost:9 SUPABASE_SERVICE_ROLE_KEY=no-usar
export COOKIE_SECURE=false
export MANAGEMENT_HEALTH_MAIL_ENABLED=false
```

PowerShell:

```powershell
$env:DATABASE_URL = 'jdbc:postgresql://localhost:5432/vargasvet'
$env:DB_USERNAME = 'vargasvet'
$env:DB_PASSWORD = '<contraseña-de-la-base>'
$env:DB_SSL_MODE = 'disable'
$env:MAIL_USERNAME = 'no-usar'; $env:MAIL_PASSWORD = 'no-usar'
$env:SUPABASE_URL = 'http://localhost:9'; $env:SUPABASE_SERVICE_ROLE_KEY = 'no-usar'
$env:COOKIE_SECURE = 'false'
$env:MANAGEMENT_HEALTH_MAIL_ENABLED = 'false'
```

Las variables solo viven en esa terminal: use la misma terminal para los pasos 6 a 8.

### 5.2 Referencia completa

**Base de datos**

| Variable | Defecto | Descripción |
|---|---|---|
| `DATABASE_URL` | — | URL JDBC de PostgreSQL |
| `DB_USERNAME`, `DB_PASSWORD` | — | credenciales del rol de la aplicación |
| `DB_SSL_MODE` | `require` | modo SSL del driver (`disable` en local) |
| `DB_POOL_MAX_SIZE` | `10` | tamaño máximo del pool por instancia |
| `DB_POOL_MIN_IDLE` | `2` | conexiones ociosas mínimas |
| `DB_POOL_CONNECTION_TIMEOUT_MS` | `30000` | espera máxima por una conexión |
| `DB_APPLICATION_NAME` | `vetsoft-api` | nombre con el que cada instancia se identifica en `pg_stat_activity` |
| `JPA_DDL_AUTO` | `validate` | `update` solo para crear el esquema inicial (paso 7); después `validate` |
| `FLYWAY_ENABLED` | `false` | aplica las migraciones al arrancar |
| `JPA_OPEN_IN_VIEW` | `false` | mantener en `false` |

**Seguridad y sesión**

| Variable | Defecto | Descripción |
|---|---|---|
| `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY` | `file:${user.home}/.vargasvet/keys/…` | claves del paso 4 |
| `JWT_ISSUER`, `JWT_AUDIENCE` | `systemvet-api`, `systemvet-web` | emisor y audiencia de los tokens |
| `JWT_IDLE_TIMEOUT_SECONDS` | `1800` | cierre de sesión por inactividad |
| `COOKIE_SECURE` | `true` | cookies solo por HTTPS |
| `COOKIE_SAME_SITE` | `Lax` | `Lax`, `Strict` o `None` (`None` exige `COOKIE_SECURE=true`) |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:4200`, `http://127.0.0.1:4200` y el front de producción | orígenes permitidos, separados por coma. Toda petición que cambia datos exige una cabecera `Origin` de esta lista |
| `TRUSTED_PROXY_COUNT` | `1` | proxies de confianza delante de la API (para la IP real) |
| `BCRYPT_STRENGTH` | `12` | coste de bcrypt |
| `SETUP_ENABLED`, `SETUP_TOKEN` | `false`, vacío | habilitan el alta del primer administrador (paso 8); deshabilitar después |
| `OAUTH_STATE_KEY` | vacío | clave del estado OAuth cuando se usa Google |
| `RATE_LIMIT_LOGIN_PER_MINUTE` y otras `RATE_LIMIT_*` | ver `application.properties` | límites de peticiones |
| `ACCOUNT_LOCKOUT_MAX_FAILED_ATTEMPTS`, `ACCOUNT_LOCKOUT_MINUTES` | `5`, `30` | bloqueo de cuenta por intentos fallidos |
| `BACKUP_REPORT_TOKEN` | vacío | token con el que el flujo de respaldos reporta su resultado |
| `SOFTVET_DESCARGAS_UMBRAL`, `SOFTVET_DESCARGAS_VENTANA_MINUTOS` | `30`, `60` | alerta al administrador cuando una persona alcanza ese número de descargas en esos minutos |

**Correo, archivos e integraciones**

| Variable | Defecto | Descripción |
|---|---|---|
| `MAIL_HOST`, `MAIL_PORT` | `smtp-relay.brevo.com`, `2525` | servidor SMTP |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | vacío | credenciales SMTP |
| `MAIL_FROM` | ver `application.properties` | remitente |
| `MANAGEMENT_HEALTH_MAIL_ENABLED` | `true` | incluir el correo en `/actuator/health` |
| `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` | — | almacenamiento de archivos |
| `SUPABASE_BUCKET` | `vargasvet` | bucket |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI` | vacío | inicio de sesión con Google |
| `MERCADOPAGO_ACCESS_TOKEN`, `MERCADOPAGO_PUBLIC_KEY` | vacío | cobros en línea |
| `IA_RADIOGRAFIA_URL`, `IA_LABORATORIO_URL`, `IA_DIAGNOSTICO_URL` | `http://localhost:8001` | microservicio de IA |
| `APP_URL` | `http://localhost:4200` | URL pública del front-end (enlaces de los correos) |

**Operación**

| Variable | Defecto | Descripción |
|---|---|---|
| `SERVER_PORT` | `8080` | puerto HTTP (la variable `PORT` no tiene efecto) |
| `SWAGGER_ENABLED` | `false` | documentación OpenAPI en `/api/v1/swagger-ui.html` |
| `REMINDERS_CRON` | `0 0 8 * * *` | hora de los recordatorios preventivos (zona `America/Lima`) |
| `REALTIME_DISTRIBUIDO` | `false` | `true` cuando hay más de una instancia (usa `LISTEN/NOTIFY` de PostgreSQL) |
| `SHUTDOWN_TIMEOUT` | `30s` | espera al apagar |
| `JAVA_OPTS` | solo en el contenedor | opciones de la JVM; ver el `Dockerfile` |

## 6. Compilar

Genera `target/vargasvet-0.0.1-SNAPSHOT.jar` sin ejecutar las pruebas (para ejecutarlas, vea el paso 9):

bash:

```bash
./mvnw -B -DskipTests package
```

PowerShell:

```powershell
.\mvnw.cmd -B -DskipTests package
```

## 7. Crear el esquema y arrancar la API

Una base nueva se prepara en tres pasadas, igual que lo reproduce `FlywayConEsquemaExistenteTest`. No es posible usar solo Flyway: sus migraciones parten de la versión `103` y asumen que el esquema ya existe, porque el sistema nació de las entidades JPA y recibió encima los parches de `src/main/resources/db/historico` (que Flyway no ejecuta).

> Haga esto **una sola vez**, sobre una base vacía. En una base que ya tiene datos, salte directamente a la pasada 3.

**Pasada 1 · tablas desde las entidades.** Arranque la API con `JPA_DDL_AUTO=update` y Flyway apagado. Cuando la verificación de disponibilidad responda `UP` (30 a 60 segundos), detenga la API con `Ctrl+C`.

bash:

```bash
JPA_DDL_AUTO=update FLYWAY_ENABLED=false java -jar target/vargasvet-0.0.1-SNAPSHOT.jar
# en otra terminal, hasta que responda {"status":"UP"}:
curl -s http://localhost:8080/api/v1/actuator/health/readiness
```

PowerShell:

```powershell
$env:JPA_DDL_AUTO = 'update'; $env:FLYWAY_ENABLED = 'false'
java -jar target\vargasvet-0.0.1-SNAPSHOT.jar
# en otra terminal, hasta que responda {"status":"UP"}:
curl.exe -s http://localhost:8080/api/v1/actuator/health/readiness
```

**Pasada 2 · parches históricos.** Aplican disparadores, funciones e índices que las entidades no definen. Los scripts se ejecutan en orden numérico. **Es normal que muchos escriban `ERROR … ya existe`**: son sentencias que las entidades ya cubrieron y se omiten. Los mensajes se guardan en `target/historico.log`.

bash:

```bash
export PGPASSWORD='<contraseña-de-la-base>'
for f in $(ls src/main/resources/db/historico/V*.sql | sort -V); do
  psql -q -h localhost -U vargasvet -d vargasvet -f "$f" 2>> target/historico.log
done
```

PowerShell:

```powershell
$env:PGPASSWORD = '<contraseña-de-la-base>'
Get-ChildItem src\main\resources\db\historico -Filter 'V*.sql' |
  Sort-Object { [int]($_.Name -replace '^V(\d+)__.*', '$1') } |
  ForEach-Object { psql -q -h localhost -U vargasvet -d vargasvet -f $_.FullName *>> target\historico.log }
```

**Pasada 3 · migraciones y arranque normal.** Con `FLYWAY_ENABLED=true`, Flyway toma la versión `103` como línea base y aplica `V104` en adelante; luego Hibernate valida que el esquema coincida con las entidades. El primer arranque también crea los roles del sistema, las ventanas y las vistas del menú (`DataInitializer`, repetible sin duplicar).

bash:

```bash
JPA_DDL_AUTO=validate FLYWAY_ENABLED=true java -jar target/vargasvet-0.0.1-SNAPSHOT.jar
```

PowerShell:

```powershell
$env:JPA_DDL_AUTO = 'validate'; $env:FLYWAY_ENABLED = 'true'
java -jar target\vargasvet-0.0.1-SNAPSHOT.jar
```

Debe verse `Successfully applied … migrations to schema "public"` y `Started VargasvetApplication`. **Desde ahora use siempre esta forma de arranque** (`validate` + Flyway activo): las migraciones nuevas se aplican solas.

## 8. Crear el primer administrador y verificar el acceso

La base queda sin usuarios. El primer administrador de la plataforma se crea una única vez con el endpoint de arranque, protegido por un token que usted inventa. Reinicie la API con `SETUP_ENABLED=true` y `SETUP_TOKEN` (mínimo 24 caracteres aleatorios) además de las variables anteriores, y ejecute:

bash:

```bash
curl -s -X POST http://localhost:8080/api/v1/setup/first-admin \
  -H 'Content-Type: application/json' -H "X-Setup-Token: $SETUP_TOKEN" \
  -d '{"email":"admin@ejemplo.test","username":"admin","password":"<clave-de-12-o-más-caracteres>","nombre":"Administrador","apellido":"Plataforma"}'
```

PowerShell:

```powershell
Invoke-RestMethod -Method Post http://localhost:8080/api/v1/setup/first-admin `
  -Headers @{ 'X-Setup-Token' = $env:SETUP_TOKEN } -ContentType 'application/json' `
  -Body '{"email":"admin@ejemplo.test","username":"admin","password":"<clave-de-12-o-más-caracteres>","nombre":"Administrador","apellido":"Plataforma"}'
```

Responde `201` con el usuario creado. Si ya existe algún usuario responde `403`. La contraseña debe tener entre 12 y 72 caracteres y cumplir la política de contraseñas. **Después reinicie la API con `SETUP_ENABLED=false`.**

### Verificación

1. **Proceso vivo y base alcanzable.** Ambas deben responder `{"status":"UP"}`:

   ```bash
   curl -s http://localhost:8080/api/v1/actuator/health/liveness
   curl -s http://localhost:8080/api/v1/actuator/health/readiness
   ```

   `readiness` incluye la base de datos. `/actuator/health` a secas también incluye el SMTP: con credenciales de relleno responde `DOWN` salvo que `MANAGEMENT_HEALTH_MAIL_ENABLED=false`.

2. **Migraciones aplicadas.** La última versión debe ser la `148` o mayor, con `success = t`:

   ```bash
   psql -h localhost -U vargasvet -d vargasvet -tAc "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1"
   ```

3. **Inicio de sesión del administrador.** Debe responder `200` y entregar la cookie `access_token`. La cabecera `Origin` es obligatoria y debe estar en `CORS_ALLOWED_ORIGINS`:

   ```bash
   curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost:8080/api/v1/auth/admin-login \
     -H 'Origin: http://localhost:4200' -H 'Content-Type: application/json' \
     -d '{"username":"admin","password":"<clave-de-12-o-más-caracteres>"}'
   ```

   ```powershell
   (Invoke-WebRequest -Method Post http://localhost:8080/api/v1/auth/admin-login -UseBasicParsing `
     -Headers @{ Origin = 'http://localhost:4200' } -ContentType 'application/json' `
     -Body '{"username":"admin","password":"<clave-de-12-o-más-caracteres>"}').StatusCode
   ```

Con esto la instalación está completa. Para usar la aplicación completa, levante el front-end según su propia guía.

## 9. Pruebas

La suite unitaria y de integración ligera **no necesita PostgreSQL ni servicios externos**: usa H2 en memoria con el esquema generado por Hibernate y las claves de `src/test/resources/keys`.

bash:

```bash
./mvnw -B test
```

PowerShell:

```powershell
.\mvnw.cmd -B test
```

Tarda unos 4 minutos y termina con `BUILD SUCCESS` (1817 pruebas; unas 25 se omiten porque requieren PostgreSQL, ver abajo).

`./mvnw verify` hace lo mismo y además empaqueta el JAR, que es lo que ejecuta la integración continua.

### Pruebas con PostgreSQL real

Las pruebas de migraciones (`FlywayConEsquemaExistenteTest`) y otras de concurrencia necesitan una base PostgreSQL **desechable**: **vacían el esquema `public`** de la base que se les indica, por lo que solo aceptan un servidor local cuyo nombre contenga `prueba`, `test` o `flyway`. Sin `FLYWAY_TEST_URL` se omiten; con `CI=true` fallan para que no queden sin ejecutarse sin que nadie lo note.

```bash
psql -h localhost -U postgres -c "CREATE DATABASE prueba_flyway;"
export FLYWAY_TEST_URL=jdbc:postgresql://localhost:5432/prueba_flyway
export FLYWAY_TEST_USER=postgres FLYWAY_TEST_PASSWORD='<contraseña>'
./mvnw -B test
```

Otros recursos de prueba: `tests/README.md` (carga con k6), `selenium-e2e/`, `docs/testing/PLAN_PRUEBAS.md`.

### Integración continua

`.github/workflows/backend-ci.yml` ejecuta `mvn clean verify` con un PostgreSQL 17 desechable en cada `push` y `pull request` hacia `main`, y verifica el respaldo y la restauración.

## 10. Despliegue

### Antes de desplegar

- La rama `main` es la que se despliega. Todo cambio entra por `pull request` y debe pasar la integración continua.
- Cada arranque con `FLYWAY_ENABLED=true` aplica las migraciones pendientes. **Nunca edite una migración que ya se aplicó en algún ambiente**: Flyway valida la suma de verificación y la API dejaría de arrancar. Un cambio se hace con una migración nueva (`V<n+1>__descripcion.sql`), idempotente (`IF NOT EXISTS`).
- Pruebe cada migración nueva sobre una base preparada como en el paso 7 antes de fusionarla (`FlywayConEsquemaExistenteTest` lo automatiza).

### Variables de producción

Además de las del paso 5, en producción deben quedar así:

| Variable | Valor |
|---|---|
| `JPA_DDL_AUTO` | `validate` |
| `FLYWAY_ENABLED` | `true` |
| `DB_SSL_MODE` | `require` |
| `COOKIE_SECURE` | `true` |
| `SETUP_ENABLED` | `false` |
| `SWAGGER_ENABLED` | `false` |
| `CORS_ALLOWED_ORIGINS` | solo el origen del front-end |
| `APP_URL` | URL pública del front-end |
| `TRUSTED_PROXY_COUNT` | número de proxies delante de la API |
| `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY` | `file:/etc/secrets/…` (archivos secretos del proveedor) |

Las contraseñas y claves se guardan en el gestor de secretos del proveedor, nunca en el repositorio, que es público.

### Contenedor

El `Dockerfile` compila en una etapa con Maven y Temurin 21 y ejecuta en una imagen JRE 21 con un usuario sin privilegios. Por defecto ejecuta las pruebas al construir; `EJECUTAR_PRUEBAS=false` las omite.

```bash
docker build -t vetsoft-api .
docker build --build-arg EJECUTAR_PRUEBAS=false -t vetsoft-api .
```

```bash
docker run --rm -p 8080:8080 \
  -e DATABASE_URL=jdbc:postgresql://<host>:5432/<base> -e DB_USERNAME=<usuario> -e DB_PASSWORD=<contraseña> \
  -e MAIL_USERNAME=<usuario-smtp> -e MAIL_PASSWORD=<clave-smtp> \
  -e SUPABASE_URL=<url> -e SUPABASE_SERVICE_ROLE_KEY=<clave> \
  -e FLYWAY_ENABLED=true -e CORS_ALLOWED_ORIGINS=<origen-del-front> -e APP_URL=<url-del-front> \
  -v /ruta/a/claves:/etc/secrets:ro \
  -e JWT_PRIVATE_KEY=file:/etc/secrets/private_key.pem -e JWT_PUBLIC_KEY=file:/etc/secrets/public_key.pem \
  vetsoft-api
```

La imagen fija la memoria de la JVM con `JAVA_OPTS` (`-Xmx192m` y límites de Metaspace y caché de código pensados para instancias de 512 MB). Para una instancia con más memoria, defina su propio `JAVA_OPTS`. Si la API se detiene con `OutOfMemoryError: Metaspace`, suba `-XX:MaxMetaspaceSize` a `256m`, valor que se usa en Render.

### Render (despliegue actual)

El servicio se crea como **Web Service** de tipo Docker apuntando a este repositorio y la rama `main`. En **Environment** se definen las variables de la tabla anterior y las del paso 5; en **Secret Files** se suben `private_key.pem` y `public_key.pem` (Render los monta en `/etc/secrets/`). El `Dockerfile` ya trae la comprobación de salud. Recomendado: usar `/api/v1/actuator/health/readiness` como ruta de salud del servicio.

### Base de datos en producción

La base la aloja Supabase (PostgreSQL). Use la cadena de conexión del *pooler* en `DATABASE_URL` con el usuario y la contraseña de ese proyecto y deje `DB_SSL_MODE=require`. Con varias instancias, el total de conexiones es `N × (DB_POOL_MAX_SIZE + 1)`: dimensione el pool con ese límite.

### Respaldos

Hay un respaldo diario cifrado y un procedimiento de restauración documentados en [`ops/backup/README.md`](ops/backup/README.md).

## 11. Solución de problemas

| Síntoma | Causa y solución |
|---|---|
| La API no arranca con `Could not resolve placeholder 'X'` | Falta una variable obligatoria del paso 5.1 (por ejemplo `SUPABASE_URL`). |
| `The server does not support SSL` (o «Este servidor no soporta SSL») al conectar | Base local sin SSL: defina `DB_SSL_MODE=disable`. |
| `Unable to start embedded Tomcat` por el puerto | Otro proceso usa el 8080: ciérrelo o defina `SERVER_PORT`. |
| `Script V107__… failed` (o error similar de una migración) al aplicar Flyway | Se omitió la pasada 2 del paso 7: faltan los disparadores del histórico. Recree la base y repita los pasos 3 y 7. |
| `no existe la relación «security_rate_limits»` al iniciar sesión | Se arrancó sin Flyway. La tabla la crea una migración: ejecute la pasada 3. |
| `Origen de solicitud no permitido` (403) | La petición no trae `Origin` o no está en `CORS_ALLOWED_ORIGINS`. Con `curl`, añada `-H 'Origin: http://localhost:4200'`. |
| `/actuator/health` responde `DOWN` o tarda | El indicador de correo no logra autenticarse con el SMTP. Use `/actuator/health/readiness` o defina `MANAGEMENT_HEALTH_MAIL_ENABLED=false`. |
| `/setup/first-admin` responde `404` | `SETUP_ENABLED` no es `true`, `SETUP_TOKEN` está vacío o el encabezado `X-Setup-Token` no coincide. |
| `/setup/first-admin` responde `403` | Ya existe un usuario; el alta inicial solo se hace una vez. |
| `Las cookies SameSite=None requieren COOKIE_SECURE=true` | Combinación de cookies no válida; use `COOKIE_SAME_SITE=Lax` en local. |

## 12. Documentación relacionada

- [`ops/backup/README.md`](ops/backup/README.md): respaldos, cifrado y restauración.
- [`docs/testing/PLAN_PRUEBAS.md`](docs/testing/PLAN_PRUEBAS.md): plan de pruebas.
- [`docs/privacidad/`](docs/privacidad/PROCEDIMIENTO_DERECHOS_Y_CONSENTIMIENTO_VETERINARIO.md): derechos de datos personales y consentimiento.
- [`docs/reportes/`](docs/reportes/ESPECIFICACION_REPORTES_ESTADISTICOS.md): especificación de reportes.
- [`tests/README.md`](tests/README.md): pruebas de carga.

## Licencia

MIT. Ver [`LICENSE`](LICENSE).
