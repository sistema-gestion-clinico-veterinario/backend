# Huella de carbono semanal del front-end

Cada lunes a las 12:00 UTC el flujo `Huella de carbono del front-end · Semanal` (`.github/workflows/huella-frontend.yml`) abre la página pública de acceso de SoftVet en Chrome, mide los bytes que transfiere y calcula una estimación de CO2e con el modelo abierto Sustainable Web Design (biblioteca `@tgwf/co2`). El resultado se agrega como una fila al archivo `huella-frontend.csv` de la rama `datos/huella`, que se crea sola en la primera ejecución.

## Qué mide

- Primera visita sin caché a `https://systemvetfrontend.vercel.app/clinicaveterinariavargasvet/login`, esperando a que termine la actividad de red y 2 segundos más.
- Número de solicitudes y bytes transferidos por la red (incluye cabeceras y compresión).
- `gramos_co2e_swd4`: estimación con el modelo Sustainable Web Design versión 4 y la intensidad promedio mundial de la red eléctrica, sin descuento por alojamiento verde.
- `gramos_co2e_swd3`: la misma estimación con la versión 3 del modelo. Se conserva para comparar con Ecograder, que el 16 de octubre de 2026 dio 0,21 g para 551,71 KB, igual que esta versión con esos bytes.

## Qué no mide

- No mide el consumo de los servidores (Render, Supabase, Railway) ni de la base de datos. Para el back-end se usa la Green Metrics Tool, por versión.
- No recorre pantallas con sesión iniciada: solo la página pública de acceso.
- Es una estimación a partir del peso de la página, no una lectura eléctrica. La variación entre semanas puede deberse a cambios de la página, de su proveedor o de las solicitudes externas, no solo a una mejora o empeoramiento del código.

## Ejecutarlo a mano

En GitHub, `Actions` > `Huella de carbono del front-end · Semanal` > `Run workflow`. En local, con Chrome instalado:

```bash
npm ci --prefix ops/huella
node ops/huella/medir-huella-frontend.mjs
```

Variables: `URL_MEDIDA` cambia la página medida y `NAVEGADOR_CANAL` el navegador (`chrome` por defecto; `msedge` también sirve).

## Si el sitio no responde

El flujo registra igual una fila con `estado_http` en `ERROR` y termina con error, de modo que GitHub avisa de la falla.

## Seguimiento

La serie se consulta en https://github.com/sistema-gestion-clinico-veterinario/backend/blob/datos/huella/huella-frontend.csv, una vez que corra la primera ejecución.
