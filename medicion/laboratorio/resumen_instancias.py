import csv
import gzip
import json
import re
import sys
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

RE_PETICION = re.compile(
    r'^(?P<ts>\S+) \S+:\d+ \[[^\]]+\] \S+ (?P<back>[^/ ]+)/(?P<srv>\S+) [-\d]+/[-\d]+/[-\d]+/[-\d]+/[-\d]+ (?P<st>-?\d+) ')
RE_TRANSICION = re.compile(r'^(?P<ts>\S+) .*Server (?P<back>[^/ ]+)/(?P<srv>\S+) is (?P<estado>DOWN|UP)\b')
RE_ESCUCHA = re.compile(r'^vetsoft-tiempo-real-')
RE_DEL_LABORATORIO = re.compile(r'^(psql|(sin nombre))')
RE_POOL_NOMBRADO = re.compile(r'^sv-')
RE_BLOQUEO_TOMADO = re.compile(r"Locked '([^']+)'")
RE_TAREA_SALTADA = re.compile(r"Not executing '([^']+)'")
TOLERANCIA_S = 1.5


def epoch(ts):
    t = ts.rstrip('Z')
    if '.' in t:
        base, frac = t.split('.', 1)
        t = f'{base}.{frac[:6]}'
    return datetime.fromisoformat(t).replace(tzinfo=timezone.utc).timestamp()


def parsear_peticion(linea):
    m = RE_PETICION.match(linea)
    if not m:
        return None
    return {'t': epoch(m['ts']), 'servidor': m['srv'], 'estado': int(m['st'])}


def parsear_transicion(linea):
    m = RE_TRANSICION.match(linea)
    if not m:
        return None
    return {'t': epoch(m['ts']), 'servidor': m['srv'], 'estado': m['estado']}


def leer_texto(ruta):
    ruta = Path(ruta)
    try:
        if ruta.suffix == '.gz':
            with gzip.open(ruta, 'rt', encoding='utf-8', errors='replace') as f:
                return f.read().splitlines()
        return ruta.read_text(encoding='utf-8', errors='replace').splitlines()
    except OSError:
        return None


def leer_json(ruta):
    try:
        return json.loads(Path(ruta).read_text(encoding='utf-8'))
    except (OSError, ValueError):
        return None


def analizar_balanceador(lineas, t_evento):
    peticiones, transiciones = [], []
    for linea in lineas:
        p = parsear_peticion(linea)
        if p:
            peticiones.append(p)
            continue
        t = parsear_transicion(linea)
        if t:
            transiciones.append(t)
    antes = Counter(p['servidor'] for p in peticiones if t_evento is None or p['t'] < t_evento)
    despues = Counter(p['servidor'] for p in peticiones if t_evento is not None and p['t'] >= t_evento)
    sin_servidor = sum(1 for p in peticiones if p['servidor'] == '<NOSRV>')
    errores_5xx = Counter(p['servidor'] for p in peticiones if p['estado'] >= 500)
    caidas = {}
    subidas = {}
    for t in transiciones:
        if t_evento is None or t['t'] < t_evento - 5:
            continue
        destino = caidas if t['estado'] == 'DOWN' else subidas
        destino.setdefault(t['servidor'], t['t'])
    return {
        'peticiones': len(peticiones),
        'antes': dict(antes),
        'despues': dict(despues),
        'sin_servidor': sin_servidor,
        'errores_5xx': dict(errores_5xx),
        'retirada_s': {k: v - t_evento for k, v in caidas.items()} if t_evento else {},
        'reincorporacion_s': {k: v - t_evento for k, v in subidas.items()} if t_evento else {},
    }


def analizar_intentos(lineas):
    r = defaultdict(lambda: {'ejecuto': 0, 'se_salto': 0})
    for linea in lineas:
        m = RE_BLOQUEO_TOMADO.search(linea)
        if m:
            r[m[1]]['ejecuto'] += 1
            continue
        m = RE_TAREA_SALTADA.search(linea)
        if m:
            r[m[1]]['se_salto'] += 1
    return dict(r)


def analizar_esperas(ruta, t_evento, umbral_ms=2000, ventana_s=30):
    if t_evento is None:
        return None
    peticiones = lentas = fallidas = 0
    maximo = 0.0
    try:
        with gzip.open(ruta, 'rt', encoding='utf-8', errors='replace', newline='') as f:
            for fila in csv.DictReader(f):
                if fila.get('metric_name') != 'http_req_duration':
                    continue
                try:
                    t, ms = float(fila['timestamp']), float(fila['metric_value'])
                except (KeyError, ValueError):
                    continue
                if t_evento <= t < t_evento + ventana_s:
                    peticiones += 1
                    maximo = max(maximo, ms)
                    if ms >= umbral_ms:
                        lentas += 1
                    estado = fila.get('status', '')
                    if fila.get('error') or estado in ('', '0') or (estado.isdigit() and int(estado) >= 500):
                        fallidas += 1
    except OSError:
        return None
    return {'peticiones': peticiones, 'lentas': lentas, 'fallidas': fallidas, 'maximo_ms': maximo, 'umbral_ms': umbral_ms, 'ventana_s': ventana_s}


def analizar_bloqueos(lineas):
    por_ejecucion = {}
    for linea in lineas:
        partes = linea.split('|')
        if len(partes) < 5:
            continue
        _, nombre, tomado, hasta, quien = partes[:5]
        clave = (nombre, tomado, quien)
        por_ejecucion[clave] = min(hasta, por_ejecucion.get(clave, hasta))
    por_tarea = defaultdict(list)
    for (nombre, tomado, quien), hasta in por_ejecucion.items():
        por_tarea[nombre].append((tomado, hasta, quien))
    resultado = {}
    for nombre, filas in por_tarea.items():
        filas.sort()
        solapes = 0
        for anterior, siguiente in zip(filas, filas[1:]):
            if siguiente[0] < anterior[1]:
                solapes += 1
        resultado[nombre] = {'ejecuciones': len(filas), 'instancias': len({f[2] for f in filas}), 'solapes': solapes}
    return resultado


def analizar_conexiones(lineas):
    por_instante = defaultdict(lambda: {'escucha': 0, 'total': 0, 'laboratorio': 0, 'por_nombre': defaultdict(int)})
    for linea in lineas:
        partes = linea.split('|')
        if len(partes) < 3 or not partes[2].strip().isdigit():
            continue
        instante, nombre, cantidad = partes[0], partes[1], int(partes[2])
        por_instante[instante]['total'] += cantidad
        por_instante[instante]['por_nombre'][nombre] += cantidad
        if RE_ESCUCHA.match(nombre):
            por_instante[instante]['escucha'] += cantidad
        elif RE_DEL_LABORATORIO.match(nombre):
            por_instante[instante]['laboratorio'] += cantidad
    if not por_instante:
        return None
    por_instancia = defaultdict(int)
    for v in por_instante.values():
        for nombre, cantidad in v['por_nombre'].items():
            if RE_POOL_NOMBRADO.match(nombre):
                por_instancia[nombre] = max(por_instancia[nombre], cantidad)
    return {'escucha_max': max(v['escucha'] for v in por_instante.values()),
            'escucha_final': por_instante[max(por_instante)]['escucha'],
            'total_max': max(v['total'] for v in por_instante.values()),
            'laboratorio_max': max(v['laboratorio'] for v in por_instante.values()),
            'aplicacion_max': max(v['total'] - v['laboratorio'] for v in por_instante.values()),
            'pool_por_instancia_max': dict(sorted(por_instancia.items()))}


def a_mib(texto):
    m = re.match(r'^\s*([\d.]+)\s*([KMG]i?B)', texto)
    if not m:
        return None
    valor, unidad = float(m[1]), m[2].lower()
    return valor * {'kib': 1 / 1024, 'kb': 1 / 1024, 'mib': 1, 'mb': 1, 'gib': 1024, 'gb': 1024}[unidad]


def analizar_reposo(lineas, sql):
    cpu, mem = [], []
    for linea in lineas[1:]:
        partes = linea.split(',', 3)
        if len(partes) < 4:
            continue
        try:
            cpu.append(float(partes[2].rstrip('%')))
        except ValueError:
            continue
        m = a_mib(partes[3])
        if m is not None:
            mem.append(m)
    r = {'cpu_media': sum(cpu) / len(cpu) if cpu else None, 'memoria_media_mib': sum(mem) / len(mem) if mem else None}
    if sql:
        try:
            c0, c1, seg, n = (int(x) for x in sql.strip().split('|'))
            r['sql_por_s'] = (c1 - c0) / seg if seg else None
            r['instancias'] = n
        except ValueError:
            pass
    return r


def f1(x, d=1):
    return 'sin datos' if x is None else f'{x:.{d}f}'.replace('.', ',')


def etiquetas(niv):
    nombres = {p.name[len('caos_'):-len('.json')] for p in niv.glob('caos_caos_instancias_*.json')}
    nombres |= {p.name[len('caos_'):-len('.json')] for p in niv.glob('caos_caos_backend_kill_*.json')}
    return sorted(nombres)


def registros_de_instancias(logs, etiqueta):
    resultado = [('i1', logs / f'backend_carga_{etiqueta}.log')]
    for ruta in sorted(logs.glob(f'backend_carga_{etiqueta}_i*.log')):
        m = re.search(r'_i(\d+)\.log$', ruta.name)
        if m:
            resultado.append(('i' + m.group(1), ruta))
    return resultado


def construir(raiz):
    niv = raiz / 'niveles'
    logs = raiz / 'logs'
    filas = []
    for etiqueta in etiquetas(niv):
        caos = leer_json(niv / f'caos_{etiqueta}.json') or {}
        t_evento = caos.get('t_evento')
        lb = leer_texto(logs / f'haproxy_{etiqueta}.log.gz') or leer_texto(logs / f'haproxy_{etiqueta}.log')
        bloqueos = leer_texto(niv / f'bloqueos_{etiqueta}.csv')
        conexiones = leer_texto(niv / f'conexiones_{etiqueta}.csv')
        reposo = leer_texto(niv / f'reposo_{etiqueta}.csv')
        reposo_sql = leer_texto(niv / f'reposo_sql_{etiqueta}.txt')
        estados = [leer_json(p) for p in sorted(niv.glob(f'instancia_estado_{etiqueta}_i*.json'))]
        intentos = {}
        for nombre, ruta in registros_de_instancias(logs, etiqueta):
            texto = leer_texto(ruta)
            if texto:
                intentos[nombre] = analizar_intentos(texto)
        filas.append({
            'etiqueta': etiqueta,
            'evento': caos.get('evento'),
            'instancias': caos.get('instancias') or 1,
            'esperas': analizar_esperas(niv / f'k6_{etiqueta}.csv.gz', t_evento),
            'intentos': intentos,
            't_victima_ok_s': (caos['t_victima_ok'] - caos['t_victima_arrancada']) if caos.get('t_victima_ok') and caos.get('t_victima_arrancada') else None,
            'balanceador': analizar_balanceador(lb, t_evento) if lb else None,
            'bloqueos': analizar_bloqueos(bloqueos) if bloqueos else None,
            'conexiones': analizar_conexiones(conexiones) if conexiones else None,
            'reposo': analizar_reposo(reposo, reposo_sql[0] if reposo_sql else '') if reposo else None,
            'estados': [e for e in estados if e],
        })
    return filas


def a_markdown(filas):
    L = ['# Laboratorio de continuidad con varias instancias: detalle', '']
    L += ['## Balanceador', '',
          '| Escenario | Peticiones | Reparto antes del evento | Reparto después | Sin servidor disponible | 5xx por servidor | Retirada del balanceador (s) | Reincorporación (s) | Arranque hasta listo (s) |',
          '|---|---|---|---|---|---|---|---|---|']
    for f in filas:
        b = f['balanceador']
        if not b:
            L.append(f"| {f['etiqueta']} | sin datos | | | | | | | |")
            continue
        fmt = lambda d: ', '.join(f'{k}: {v}' for k, v in sorted(d.items())) or 'ninguno'
        L.append(f"| {f['etiqueta']} | {b['peticiones']} | {fmt(b['antes'])} | {fmt(b['despues'])} | {b['sin_servidor']} | {fmt(b['errores_5xx'])} | "
                 f"{', '.join(f'{k}: {f1(v)}' for k, v in sorted(b['retirada_s'].items())) or 'ninguna'} | "
                 f"{', '.join(f'{k}: {f1(v)}' for k, v in sorted(b['reincorporacion_s'].items())) or 'ninguna'} | {f1(f['t_victima_ok_s'])} |")
    L += ['', '## Esperas largas tras el evento', '',
          '| Escenario | Peticiones en los 30 s siguientes | Fallidas | Con 2 s o más de espera | Espera máxima (ms) |', '|---|---|---|---|---|']
    for f in filas:
        e = f['esperas']
        if e:
            L.append(f"| {f['etiqueta']} | {e['peticiones']} | {e['fallidas']} | {e['lentas']} | {f1(e['maximo_ms'], 0)} |")
    L += ['', '## Tareas programadas (tabla `shedlock`)', '',
          '| Escenario | Tarea | Ejecuciones | Instancias que la ejecutaron | Bloqueos tomados antes de vencer el anterior |', '|---|---|---|---|---|']
    for f in filas:
        for nombre, r in sorted((f['bloqueos'] or {}).items()):
            L.append(f"| {f['etiqueta']} | {nombre} | {r['ejecuciones']} | {r['instancias']} | {r['solapes']} |")
    L += ['', '## Coordinación de las tareas: intentos de cada instancia (registro de ShedLock)', '',
          '| Escenario | Tarea | Instancia | Tomó el bloqueo y la ejecutó | Se saltó la tarea (otra tenía el bloqueo) |', '|---|---|---|---|---|']
    for f in filas:
        for instancia, tareas in sorted(f['intentos'].items()):
            for tarea, r in sorted(tareas.items()):
                L.append(f"| {f['etiqueta']} | {tarea} | {instancia} | {r['ejecuto']} | {r['se_salto']} |")
    L += ['', '## Conexiones a la base', '',
          'Las conexiones de las instancias se separan de las del propio laboratorio (el muestreo con psql). Si el pool lleva nombre, se cuenta por instancia.', '',
          '| Escenario | Instancias | Conexiones de escucha, máximo | Conexiones de escucha al final | Conexiones totales, máximo | De ellas, del laboratorio (psql) | De las instancias, máximo | Pool por instancia, máximo |', '|---|---|---|---|---|---|---|---|']
    for f in filas:
        c = f['conexiones']
        if c:
            pool = ', '.join(f'{n}: {k}' for n, k in c['pool_por_instancia_max'].items()) or 'sin nombre (controlador por defecto)'
            L.append(f"| {f['etiqueta']} | {f['instancias']} | {c['escucha_max']} | {c['escucha_final']} | {c['total_max']} | {c['laboratorio_max']} | {c['aplicacion_max']} | {pool} |")
    L += ['', '## Costo en reposo (antes de la carga)', '',
          '| Escenario | Instancias | CPU media por instancia (%) | Memoria media por instancia (MiB) | Sentencias SQL por segundo |', '|---|---|---|---|---|']
    for f in filas:
        r = f['reposo']
        if r:
            L.append(f"| {f['etiqueta']} | {r.get('instancias', f['instancias'])} | {f1(r['cpu_media'], 2)} | {f1(r['memoria_media_mib'], 0)} | {f1(r.get('sql_por_s'), 2)} |")
    L += ['', '## Estado de las instancias adicionales al terminar', '',
          '| Escenario | Instancia | En ejecución | Código de salida | Reinicios | OOM |', '|---|---|---|---|---|---|']
    for f in filas:
        for e in f['estados']:
            L.append(f"| {f['etiqueta']} | {e['instancia']} | {e['corriendo']} | {e['codigo_salida']} | {e['reinicios']} | {e['oom']} |")
    L += ['', '> «Esperas largas»: peticiones que tardaron 2 s o más en los 30 s siguientes al evento. Con una caída abrupta, el balanceador sigue enviando peticiones a la instancia muerta hasta detectarla; con el tiempo de conexión configurado, esas peticiones esperan y luego se reenvían a otra instancia (no fallan, pero tardan).',
          '', '> Las tareas se fuerzan a correr cada minuto; cada una conserva su bloqueo entre 5 y 10 minutos. «Bloqueos tomados antes de vencer el anterior» debe ser 0: si no, dos instancias ejecutaron la misma tarea a la vez.', '']
    return L


if __name__ == '__main__':
    raiz = Path(sys.argv[1])
    filas = construir(raiz)
    texto = a_markdown(filas)
    (raiz / 'RESUMEN_INSTANCIAS.md').write_text('\n'.join(texto) + '\n', encoding='utf-8')
    (raiz / 'RESUMEN_INSTANCIAS.json').write_text(json.dumps(filas, indent=1, ensure_ascii=False, default=str), encoding='utf-8')
    print('\n'.join(texto))
