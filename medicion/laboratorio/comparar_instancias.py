import json
import re
import statistics
import sys
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import resumen_instancias as ri  # noqa: E402

UMBRAL_ERRORES_30S_PCT = 5.0
UMBRAL_RECUPERACION_S = 10.0

NOMBRES = {
    'caos_backend_kill': 'Control: 1 instancia, caída abrupta (SIGKILL) y arranque',
    'caos_instancias_kill_n2': '2 instancias: caída abrupta de una (SIGKILL)',
    'caos_instancias_term_n2': '2 instancias: apagado ordenado de una (SIGTERM)',
    'caos_instancias_kill_volver_n2': '2 instancias: caída abrupta de una y regreso',
    'caos_instancias_kill_n3': '3 instancias: caída abrupta de una (SIGKILL)',
    'caos_instancias_sincaida_n2': '2 instancias sin caída (tareas programadas)',
}
CON_CRITERIO = ('caos_instancias_kill_n2', 'caos_instancias_term_n2', 'caos_instancias_kill_volver_n2', 'caos_instancias_kill_n3')
ORDEN = list(NOMBRES)


def mediana_rango(valores, decimales=1):
    v = [x for x in valores if x is not None]
    if not v:
        return 'sin datos'
    texto = lambda x: f'{x:.{decimales}f}'.replace('.', ',')
    if len(v) == 1:
        return texto(v[0])
    return f'{texto(statistics.median(v))} [{texto(min(v))}–{texto(max(v))}]'


def repeticion_de(nombre):
    m = re.search(r'-r(\d+)$', nombre)
    return int(m.group(1)) if m else 1


def procesador(carpeta):
    try:
        for linea in (carpeta / 'entorno.txt').read_text(encoding='utf-8', errors='replace').splitlines():
            if linea.startswith('procesador:'):
                return linea.split(':', 1)[1].split(';')[0].strip()
    except OSError:
        pass
    return 'desconocido'


def cargar(raiz):
    registros, maquinas = [], {}
    for carpeta in sorted(Path(raiz).glob('instancias-*')):
        if not carpeta.is_dir() or not re.match(r'instancias-(caida|correccion|humo)', carpeta.name):
            continue
        rep = repeticion_de(carpeta.name)
        maquinas.setdefault(rep, set()).add(procesador(carpeta))
        caos = ri.leer_json(carpeta / 'RESUMEN_FASE3G_CAOS.json') or []
        inst = {f['etiqueta']: f for f in (ri.leer_json(carpeta / 'RESUMEN_INSTANCIAS.json') or [])}
        for c in caos:
            registros.append({'pref': c['pref'], 'rep': rep, 'caos': c, 'inst': inst.get(f"{c['pref']}_{c['nivel']}")})
    return registros, maquinas


def metricas(r):
    c, i = r['caos'], r['inst'] or {}
    esperas = i.get('esperas') or {}
    lb = i.get('balanceador') or {}
    retirada = list((lb.get('retirada_s') or {}).values())
    n30 = esperas.get('peticiones')
    return {
        'fallidas_30': esperas.get('fallidas'),
        'peticiones_30': n30,
        'fallidas_30_pct': (esperas['fallidas'] / n30 * 100) if esperas.get('fallidas') is not None and n30 else None,
        'lentas': esperas.get('lentas'),
        'maximo_ms': esperas.get('maximo_ms'),
        'retirada_s': min(retirada) if retirada else None,
        'recuperacion_s': c.get('recuperacion_s'),
        'sesiones': c.get('sesiones_perdidas'),
        'datos': c.get('datos'),
        'escrituras_fallidas': c.get('escrituras_fallidas'),
        'fallos_90': c.get('fallos_90'),
        'arranque_s': i.get('t_victima_ok_s'),
    }


def veredicto(m):
    if m['datos'] != 'CONSISTENTES' or (m['sesiones'] or 0) > 0:
        return 'no cumple'
    pct = m['fallidas_30_pct']
    recuperacion = m['recuperacion_s']
    if pct is None or recuperacion is None:
        return 'sin datos'
    if pct < UMBRAL_ERRORES_30S_PCT and recuperacion < UMBRAL_RECUPERACION_S:
        return 'cumple'
    return 'parcial'


def construir(raiz):
    registros, maquinas = cargar(raiz)
    por_escenario = defaultdict(list)
    for r in registros:
        por_escenario[r['pref']].append((r, metricas(r)))
    L = ['# Comparación del laboratorio de continuidad con varias instancias', '']
    L += ['## Máquinas por repetición', '', '| Repetición | Procesador |', '|---|---|']
    for rep in sorted(maquinas):
        L.append(f"| {rep} | {', '.join(sorted(maquinas[rep]))} |")
    L += ['', '## Caída de una instancia: mediana [mínimo–máximo] entre repeticiones', '',
          '| Escenario | Repeticiones | Fallidas en 30 s (%) | Peticiones con 2 s o más | Espera máxima (ms) | Retirada del balanceador (s) | Hasta recuperar (s) | Sesiones perdidas | Escrituras fallidas | Arranque hasta listo (s) |',
          '|---|---|---|---|---|---|---|---|---|---|']
    for pref in ORDEN:
        filas = por_escenario.get(pref)
        if not filas or pref == 'caos_instancias_sincaida_n2':
            continue
        ms = [m for _, m in filas]
        L.append(f"| {NOMBRES[pref]} | {len(ms)} | {mediana_rango([m['fallidas_30_pct'] for m in ms], 2)} | {mediana_rango([m['lentas'] for m in ms], 0)} | "
                 f"{mediana_rango([m['maximo_ms'] for m in ms], 0)} | {mediana_rango([m['retirada_s'] for m in ms])} | {mediana_rango([m['recuperacion_s'] for m in ms], 0)} | "
                 f"{mediana_rango([m['sesiones'] for m in ms], 0)} | {mediana_rango([m['escrituras_fallidas'] for m in ms], 0)} | {mediana_rango([m['arranque_s'] for m in ms])} |")
    L += ['', f'## Criterios (fijados antes de ver los datos): errores en los 30 s siguientes menores a {UMBRAL_ERRORES_30S_PCT:g} %, recuperación en menos de {UMBRAL_RECUPERACION_S:g} s, 0 sesiones perdidas y datos consistentes', '',
          '| Escenario | Cumple | Parcial | No cumple | Sin datos | Datos consistentes en todas |', '|---|---|---|---|---|---|']
    for pref in CON_CRITERIO:
        filas = por_escenario.get(pref)
        if not filas:
            continue
        cuenta = defaultdict(int)
        for _, m in filas:
            cuenta[veredicto(m)] += 1
        consistentes = all(m['datos'] == 'CONSISTENTES' for _, m in filas)
        L.append(f"| {NOMBRES[pref]} | {cuenta['cumple']} | {cuenta['parcial']} | {cuenta['no cumple']} | {cuenta['sin datos']} | {'sí' if consistentes else 'NO'} |")
    L += ['', '## Tareas programadas con 2 instancias', '',
          '| Repetición | Tarea | Ejecuciones | Instancias que la ejecutaron | Bloqueos solapados | Intentos de i1 (ejecutó / se saltó) | Intentos de i2 (ejecutó / se saltó) |', '|---|---|---|---|---|---|---|']
    solapes_total = 0
    for r, _ in sorted(por_escenario.get('caos_instancias_sincaida_n2', []), key=lambda x: x[0]['rep']):
        i = r['inst'] or {}
        for tarea, b in sorted((i.get('bloqueos') or {}).items()):
            solapes_total += b['solapes']
            intentos = i.get('intentos') or {}
            celda = lambda inst: (lambda t: f"{t['ejecuto']} / {t['se_salto']}" if t else 'sin datos')((intentos.get(inst) or {}).get(tarea))
            L.append(f"| {r['rep']} | {tarea} | {b['ejecuciones']} | {b['instancias']} | {b['solapes']} | {celda('i1')} | {celda('i2')} |")
    L += ['', f'Bloqueos solapados en total: **{solapes_total}** (debe ser 0).', '']
    L += ['## Costo en reposo por cantidad de instancias (antes de la carga)', '', '| Instancias | Mediciones | CPU media por instancia (%) | Memoria media por instancia (MiB) | Sentencias SQL por segundo (total) |', '|---|---|---|---|---|']
    por_n = defaultdict(list)
    for filas in por_escenario.values():
        for r, _ in filas:
            rp = (r['inst'] or {}).get('reposo')
            if rp:
                por_n[(r['inst'] or {}).get('instancias') or 1].append(rp)
    for n in sorted(por_n):
        rps = por_n[n]
        L.append(f"| {n} | {len(rps)} | {mediana_rango([x['cpu_media'] for x in rps], 2)} | {mediana_rango([x['memoria_media_mib'] for x in rps], 0)} | {mediana_rango([x.get('sql_por_s') for x in rps], 2)} |")
    L += ['', 'El costo en reposo de 2 o 3 instancias incluye las comprobaciones de salud del balanceador (cada 2 s por instancia); el control de una instancia no tiene balanceador, así que la diferencia no es solo el costo de la instancia extra.']
    L += ['', '> Cada escenario se mide en varias máquinas de GitHub; las diferencias entre máquinas son parte del resultado, no ruido que se promedie a ciegas. El balanceador es HAProxy con espera de conexión de 3 s: las esperas largas dependen de esa elección. Laboratorio, no Render ni Supabase.', '']
    return L, por_escenario


if __name__ == '__main__':
    raiz = Path(sys.argv[1])
    salida = Path(sys.argv[2]) if len(sys.argv) > 2 else raiz / 'comparacion'
    salida.mkdir(parents=True, exist_ok=True)
    lineas, por_escenario = construir(raiz)
    (salida / 'COMPARACION_INSTANCIAS.md').write_text('\n'.join(lineas) + '\n', encoding='utf-8')
    detalle = [{'escenario': p, 'repeticion': r['rep'], **m, 'veredicto': veredicto(m) if p in CON_CRITERIO else 'no aplica'}
               for p, filas in por_escenario.items() for r, m in sorted(filas, key=lambda x: x[0]['rep'])]
    (salida / 'comparacion_instancias.json').write_text(json.dumps(detalle, indent=1, ensure_ascii=False, default=str), encoding='utf-8')
    print('\n'.join(lineas))
