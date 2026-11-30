import re
import statistics
import sys
from pathlib import Path

LINEA = re.compile(r'LOGIN_DESGLOSE total=(\d+)/(\d+)((?: \w+=\d+/\d+)*)')
FASE = re.compile(r' (\w+)=(\d+)/(\d+)')
CALENTAMIENTO = 10


def leer(ruta):
    registros = []
    with open(ruta, encoding='utf-8', errors='replace') as f:
        for linea in f:
            m = LINEA.search(linea)
            if not m:
                continue
            fases = {n: (int(w) / 1000, int(c) / 1000) for n, w, c in FASE.findall(m.group(3))}
            registros.append({'total': (int(m.group(1)) / 1000, int(m.group(2)) / 1000), 'fases': fases})
    return registros


def percentil(valores, p):
    v = sorted(valores)
    if not v:
        return None
    k = (len(v) - 1) * p / 100
    i = int(k)
    return v[i] + (v[min(i + 1, len(v) - 1)] - v[i]) * (k - i)


def coma(x, d=1):
    return f'{x:.{d}f}'.replace('.', ',')


def resumir(registros, descartar=CALENTAMIENTO):
    usados = registros[descartar:] if len(registros) > descartar + 5 else registros
    orden = []
    for r in usados:
        for n in r['fases']:
            if n not in orden:
                orden.append(n)
    filas = []
    for n in orden:
        w = [r['fases'][n][0] for r in usados if n in r['fases']]
        c = [r['fases'][n][1] for r in usados if n in r['fases']]
        filas.append({'fase': n, 'n': len(w), 'wall_med': statistics.median(w), 'wall_p95': percentil(w, 95),
                      'cpu_med': statistics.median(c), 'espera_med': statistics.median([a - b for a, b in zip(w, c)])})
    tw = [r['total'][0] for r in usados]
    tc = [r['total'][1] for r in usados]
    total = {'n': len(usados), 'descartados': len(registros) - len(usados), 'wall_med': statistics.median(tw),
             'wall_p95': percentil(tw, 95), 'cpu_med': statistics.median(tc), 'cpu_p95': percentil(tc, 95)}
    return filas, total


def tabla(titulo, registros):
    if not registros:
        return [f'### {titulo}', '', 'Sin líneas LOGIN_DESGLOSE.', '']
    filas, t = resumir(registros)
    L = [f'### {titulo}', '',
         f"{t['n']} inicios de sesión medidos (se descartaron los primeros {t['descartados']} por el calentamiento de la JVM). "
         'Tiempos en milisegundos: «real» es el tiempo transcurrido; «CPU» es el tiempo de CPU del hilo; «espera» es la diferencia '
         '(base de datos, red, bloqueos).', '',
         '| Fase | Real, mediana | Real, p95 | CPU, mediana | Espera, mediana | % del total real |', '|---|---|---|---|---|---|']
    for f in filas:
        L.append(f"| {f['fase']} | {coma(f['wall_med'])} | {coma(f['wall_p95'])} | {coma(f['cpu_med'], 2)} | "
                 f"{coma(f['espera_med'])} | {coma(f['wall_med'] / t['wall_med'] * 100, 0)} % |")
    suma_cpu = sum(f['cpu_med'] for f in filas)
    L += [f"| **Total del servicio** | **{coma(t['wall_med'])}** | **{coma(t['wall_p95'])}** | **{coma(t['cpu_med'], 2)}** | "
          f"**{coma(t['wall_med'] - t['cpu_med'])}** | 100 % |", '',
          f"CPU por inicio de sesión (mediana): {coma(t['cpu_med'], 1)} ms; p95: {coma(t['cpu_p95'], 1)} ms. "
          f"Con una CPU eso permite como máximo unos {coma(1000 / t['cpu_med'], 1)} inicios de sesión por segundo "
          '(sin contar el trabajo de otras peticiones ni el de la recolección de basura, que se llevan el resto).', '']
    return L


def construir(rutas):
    L = ['# Desglose del inicio de sesión', '']
    for ruta in rutas:
        L += tabla(Path(ruta).parent.parent.name if Path(ruta).parent.name == 'logs' else Path(ruta).name, leer(ruta))
    return L


if __name__ == '__main__':
    print('\n'.join(construir(sys.argv[1:])))
