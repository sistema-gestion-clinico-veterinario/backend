import { chromium } from "playwright-core";
import { co2 } from "@tgwf/co2";

const URL_MEDIDA = process.env.URL_MEDIDA
  ?? "https://systemvetfrontend.vercel.app/clinicaveterinariavargasvet/login";
const CANAL = process.env.NAVEGADOR_CANAL ?? "chrome";
const ESPERA_FINAL_MS = 2000;

const resultado = {
  fecha_utc: new Date().toISOString(),
  url: URL_MEDIDA,
  estado_http: "ERROR",
  solicitudes: 0,
  bytes_transferidos: 0,
  gramos_co2e_swd4: "",
  gramos_co2e_swd3: "",
  navegador: "",
  duracion_ms: 0,
};

let navegador;
try {
  navegador = await chromium.launch({ channel: CANAL });
  resultado.navegador = `${CANAL} ${navegador.version()}`;
  const contexto = await navegador.newContext({ viewport: { width: 1366, height: 768 } });
  const pagina = await contexto.newPage();
  const cdp = await contexto.newCDPSession(pagina);
  await cdp.send("Network.enable");

  const urlsPorSolicitud = new Map();
  let bytes = 0;
  let solicitudes = 0;
  cdp.on("Network.requestWillBeSent", (e) => urlsPorSolicitud.set(e.requestId, e.request.url));
  cdp.on("Network.loadingFinished", (e) => {
    const url = urlsPorSolicitud.get(e.requestId) ?? "";
    if (url.startsWith("data:") || url.startsWith("blob:")) return;
    solicitudes += 1;
    bytes += e.encodedDataLength;
  });

  const inicio = Date.now();
  const respuesta = await pagina.goto(URL_MEDIDA, { waitUntil: "networkidle", timeout: 60_000 });
  await pagina.waitForTimeout(ESPERA_FINAL_MS);

  resultado.duracion_ms = Date.now() - inicio;
  resultado.estado_http = String(respuesta?.status() ?? "ERROR");
  resultado.solicitudes = solicitudes;
  resultado.bytes_transferidos = Math.round(bytes);
  if (bytes > 0) {
    resultado.gramos_co2e_swd4 = new co2({ model: "swd", version: 4 }).perByte(bytes, false).toFixed(4);
    resultado.gramos_co2e_swd3 = new co2({ model: "swd", version: 3 }).perByte(bytes, false).toFixed(4);
  }
} catch (error) {
  resultado.error = String(error?.message ?? error).slice(0, 200);
} finally {
  await navegador?.close();
}

console.log(JSON.stringify(resultado));
process.exit(resultado.estado_http === "200" && resultado.bytes_transferidos > 0 ? 0 : 1);
