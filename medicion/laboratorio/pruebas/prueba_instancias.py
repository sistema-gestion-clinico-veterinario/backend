import csv
import gzip
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import resumen_instancias as ri  # noqa: E402

T0 = '2026-11-28T21:10:00'


def peticion(segundo, servidor, estado=200, backend='instancias'):
    return (f'{T0[:-2]}{segundo:02d}.100000000Z 172.18.0.7:40000 [28/Nov/2026:21:10:{segundo:02d}.098] entrada {backend}/{servidor} '
            f'0/0/0/12/12 {estado} 345 - - ---- 3/3/0/0/0 0/0 "GET /api/v1/panel HTTP/1.1"')


def transicion(segundo, servidor, estado):
    motivo = 'reason: Layer4 timeout, check duration: 2001ms' if estado == 'DOWN' else 'reason: Layer7 check passed, code: 200, check duration: 12ms'
    return (f'{T0[:-2]}{segundo:02d}.500000000Z [WARNING]  (8) : Server instancias/{servidor} is {estado}, {motivo}. '
            f'1 active and 0 backup servers left. 0 sessions active, 0 requeued, 0 remaining in queue.')


def epoch_de(segundo):
    return ri.epoch(f'{T0[:-2]}{segundo:02d}.000000000Z')


class Analisis(unittest.TestCase):

    def test_una_peticion_se_lee_con_servidor_y_estado(self):
        p = ri.parsear_peticion(peticion(5, 'i2', 503))
        self.assertEqual(p['servidor'], 'i2')
        self.assertEqual(p['estado'], 503)
        self.assertAlmostEqual(p['t'], epoch_de(5) + 0.1, places=3)

    def test_una_peticion_sin_servidor_disponible(self):
        p = ri.parsear_peticion(peticion(5, '<NOSRV>', 503))
        self.assertEqual(p['servidor'], '<NOSRV>')

    def test_lineas_ajenas_se_ignoran(self):
        self.assertIsNone(ri.parsear_peticion('texto cualquiera'))
        self.assertIsNone(ri.parsear_transicion(peticion(1, 'i1')))
        self.assertIsNone(ri.parsear_transicion('2026-11-28T21:10:01.000000000Z [NOTICE] (1) : New worker (8) forked'))

    def test_una_transicion_se_lee(self):
        t = ri.parsear_transicion(transicion(7, 'i2', 'DOWN'))
        self.assertEqual((t['servidor'], t['estado']), ('i2', 'DOWN'))

    def test_balanceador_reparte_antes_y_solo_a_la_sobreviviente_despues(self):
        lineas = [peticion(1, 'i1'), peticion(2, 'i2'), peticion(3, 'i1'), peticion(4, 'i2'),
                  peticion(10, 'i1'), peticion(11, 'i1'), peticion(12, 'i1', 502),
                  transicion(14, 'i2', 'DOWN'), transicion(40, 'i2', 'UP')]
        r = ri.analizar_balanceador(lineas, epoch_de(8))
        self.assertEqual(r['antes'], {'i1': 2, 'i2': 2})
        self.assertEqual(r['despues'], {'i1': 3})
        self.assertEqual(r['errores_5xx'], {'i1': 1})
        self.assertAlmostEqual(r['retirada_s']['i2'], 6.5, places=2)
        self.assertAlmostEqual(r['reincorporacion_s']['i2'], 32.5, places=2)

    def test_las_transiciones_del_arranque_no_cuentan_como_retirada(self):
        lineas = [transicion(0, 'i1', 'UP'), transicion(0, 'i2', 'UP'), peticion(3, 'i1')]
        r = ri.analizar_balanceador(lineas, epoch_de(8))
        self.assertEqual(r['retirada_s'], {})
        self.assertEqual(r['reincorporacion_s'], {})

    def test_peticiones_sin_servidor_se_cuentan(self):
        r = ri.analizar_balanceador([peticion(9, '<NOSRV>', 503), peticion(10, '<NOSRV>', 503), peticion(11, 'i1')], epoch_de(8))
        self.assertEqual(r['sin_servidor'], 2)


class Bloqueos(unittest.TestCase):

    def test_ejecuciones_sin_solape_aunque_las_tomen_instancias_distintas(self):
        filas = ['1|purga|2026-11-28 21:00:01|2026-11-28 21:05:01|aaa',
                 '2|purga|2026-11-28 21:06:01|2026-11-28 21:11:01|bbb',
                 '3|purga|2026-11-28 21:12:01|2026-11-28 21:17:01|aaa']
        r = ri.analizar_bloqueos(filas)['purga']
        self.assertEqual((r['ejecuciones'], r['instancias'], r['solapes']), (3, 2, 0))

    def test_dos_instancias_con_el_mismo_ciclo_se_detectan_como_solape(self):
        filas = ['1|purga|2026-11-28 21:00:01|2026-11-28 21:05:01|aaa',
                 '2|purga|2026-11-28 21:02:01|2026-11-28 21:07:01|bbb']
        self.assertEqual(ri.analizar_bloqueos(filas)['purga']['solapes'], 1)

    def test_la_misma_ejecucion_vista_dos_veces_cuenta_una_y_usa_el_vencimiento_final(self):
        filas = ['1|purga|2026-11-28 21:00:01|2026-11-28 21:30:01|aaa',
                 '2|purga|2026-11-28 21:00:01|2026-11-28 21:05:01|aaa',
                 '3|purga|2026-11-28 21:06:01|2026-11-28 21:11:01|bbb']
        r = ri.analizar_bloqueos(filas)['purga']
        self.assertEqual((r['ejecuciones'], r['solapes']), (2, 0))

    def test_lineas_incompletas_se_ignoran(self):
        self.assertEqual(ri.analizar_bloqueos(['1|purga|2026']), {})


class Intentos(unittest.TestCase):

    def test_cuenta_las_veces_que_cada_instancia_tomo_el_bloqueo_o_se_salto_la_tarea(self):
        lineas = [
            "2026-11-28T22:00:00.000Z DEBUG 1 --- [vargasvet] [scheduling-1] n.j.s.c.DefaultLockingTaskExecutor : Locked 'purga-cuentas-cerradas', lock will be held at most until 2026-11-28T22:30:00Z",
            "2026-11-28T22:00:00.100Z DEBUG 1 --- [vargasvet] [scheduling-1] n.j.s.c.DefaultLockingTaskExecutor : Task finished, lock 'purga-cuentas-cerradas' released",
            "2026-11-28T22:01:00.000Z DEBUG 1 --- [vargasvet] [scheduling-1] n.j.s.c.DefaultLockingTaskExecutor : Not executing 'purga-cuentas-cerradas'. It's locked.",
            "2026-11-28T22:02:00.000Z DEBUG 1 --- [vargasvet] [scheduling-1] n.j.s.c.DefaultLockingTaskExecutor : Not executing 'purga-cuentas-cerradas'. It's locked.",
            "2026-11-28T22:02:00.000Z DEBUG 1 --- [vargasvet] [scheduling-1] n.j.s.c.DefaultLockingTaskExecutor : Not executing 'cierre-vinculos-vencidos'. It's locked.",
            "texto ajeno",
        ]
        r = ri.analizar_intentos(lineas)
        self.assertEqual(r['purga-cuentas-cerradas'], {'ejecuto': 1, 'se_salto': 2})
        self.assertEqual(r['cierre-vinculos-vencidos'], {'ejecuto': 0, 'se_salto': 1})

    def test_un_bloqueo_ya_tomado_por_la_misma_tarea_no_cuenta_como_ejecucion(self):
        r = ri.analizar_intentos(["DEBUG ... : Already locked 'purga-cuentas-cerradas'"])
        self.assertEqual(r, {})

    def test_sin_lineas(self):
        self.assertEqual(ri.analizar_intentos([]), {})


class Esperas(unittest.TestCase):

    def csv_k6(self, d, filas):
        ruta = Path(d) / 'k6.csv.gz'
        with gzip.open(ruta, 'wt', encoding='utf-8', newline='') as f:
            w = csv.writer(f)
            w.writerow(['metric_name', 'timestamp', 'metric_value', 'status', 'error'])
            for fila in filas:
                t, ms = fila[0], fila[1]
                estado = fila[2] if len(fila) > 2 else 200
                error = fila[3] if len(fila) > 3 else ''
                w.writerow(['http_req_duration', t, ms, estado, error])
            w.writerow(['http_reqs', 100, 1, 200, ''])
        return ruta

    def test_cuenta_las_esperas_largas_solo_en_la_ventana_posterior_al_evento(self):
        with tempfile.TemporaryDirectory() as d:
            ruta = self.csv_k6(d, [(95, 3000), (101, 20), (102, 3010), (105, 3050), (110, 40), (129, 2500), (131, 3000)])
            r = ri.analizar_esperas(ruta, 100)
        self.assertEqual(r['peticiones'], 5)
        self.assertEqual(r['lentas'], 3)
        self.assertEqual(r['maximo_ms'], 3050)

    def test_cuenta_las_peticiones_fallidas_por_estado_sin_respuesta_o_error(self):
        with tempfile.TemporaryDirectory() as d:
            ruta = self.csv_k6(d, [(101, 20, 200), (102, 5, 503), (103, 5, 0), (104, 5, '', 'dial'), (105, 5, 401), (106, 5, 500), (140, 5, 503)])
            r = ri.analizar_esperas(ruta, 100)
        self.assertEqual((r['peticiones'], r['fallidas']), (6, 4))

    def test_sin_archivo_o_sin_evento(self):
        self.assertIsNone(ri.analizar_esperas('/no/existe.csv.gz', 100))
        with tempfile.TemporaryDirectory() as d:
            self.assertIsNone(ri.analizar_esperas(self.csv_k6(d, [(1, 1)]), None))


class Conexiones(unittest.TestCase):

    def test_cuenta_las_conexiones_de_escucha_por_instante(self):
        filas = ['100|PostgreSQL JDBC Driver|9', '100|vetsoft-tiempo-real-aaaa1111|1', '100|vetsoft-tiempo-real-bbbb2222|1',
                 '105|PostgreSQL JDBC Driver|12', '105|vetsoft-tiempo-real-aaaa1111|1']
        r = ri.analizar_conexiones(filas)
        self.assertEqual((r['escucha_max'], r['escucha_final'], r['total_max']), (2, 1, 13))

    def test_separa_las_conexiones_del_laboratorio_de_las_de_las_instancias(self):
        filas = ['100|sv-despues|10', '100|sv-despues-2|10', '100|vetsoft-tiempo-real-aaaa1111|1', '100|vetsoft-tiempo-real-bbbb2222|1',
                 '100|psql|2', '105|sv-despues|10', '105|sv-despues-2|9', '105|vetsoft-tiempo-real-aaaa1111|1', '105|(sin nombre)|1']
        r = ri.analizar_conexiones(filas)
        self.assertEqual((r['total_max'], r['laboratorio_max'], r['aplicacion_max']), (24, 2, 22))
        self.assertEqual(r['pool_por_instancia_max'], {'sv-despues': 10, 'sv-despues-2': 10})

    def test_sin_nombre_de_pool_las_cuenta_como_instancias_y_no_como_laboratorio(self):
        r = ri.analizar_conexiones(['100|PostgreSQL JDBC Driver|20', '100|psql|1'])
        self.assertEqual((r['aplicacion_max'], r['laboratorio_max'], r['pool_por_instancia_max']), (20, 1, {}))

    def test_sin_datos(self):
        self.assertIsNone(ri.analizar_conexiones([]))
        self.assertIsNone(ri.analizar_conexiones(['100|x|no-numero']))


class Reposo(unittest.TestCase):

    def test_memoria_y_cpu_medias(self):
        lineas = ['instante,instancia,cpu,memoria', '1,1,2.00%,300MiB / 512MiB', '2,1,4.00%,310MiB / 512MiB', '3,2,3.00%,1.5GiB / 2GiB']
        r = ri.analizar_reposo(lineas, '100|160|30|2')
        self.assertAlmostEqual(r['cpu_media'], 3.0)
        self.assertAlmostEqual(r['memoria_media_mib'], (300 + 310 + 1536) / 3)
        self.assertAlmostEqual(r['sql_por_s'], 2.0)
        self.assertEqual(r['instancias'], 2)

    def test_sin_lecturas(self):
        r = ri.analizar_reposo(['instante,instancia,cpu,memoria'], '')
        self.assertIsNone(r['cpu_media'])

    def test_unidades(self):
        self.assertAlmostEqual(ri.a_mib('512KiB / 1GiB'), 0.5)
        self.assertIsNone(ri.a_mib('sin formato'))


class Informe(unittest.TestCase):

    def armar(self, raiz, etiqueta, con_lb=True):
        niv, logs = raiz / 'niveles', raiz / 'logs'
        niv.mkdir(parents=True, exist_ok=True)
        logs.mkdir(parents=True, exist_ok=True)
        (niv / f'caos_{etiqueta}.json').write_text(json.dumps({
            'evento': 'instancias_kill_volver', 'instancias': 2, 't_evento': epoch_de(8), 't_victima_arrancada': epoch_de(30), 't_victima_ok': epoch_de(52)}), encoding='utf-8')
        if con_lb:
            (logs / f'haproxy_{etiqueta}.log').write_text('\n'.join(
                [peticion(1, 'i1'), peticion(2, 'i2'), peticion(10, 'i1'), transicion(14, 'i2', 'DOWN'), transicion(56, 'i2', 'UP')]) + '\n', encoding='utf-8')
        (niv / f'bloqueos_{etiqueta}.csv').write_text('1|purga-cuentas-cerradas|2026-11-28 21:00:01|2026-11-28 21:05:01|aaa\n', encoding='utf-8')
        (niv / f'conexiones_{etiqueta}.csv').write_text('100|vetsoft-tiempo-real-aaaa1111|1\n100|vetsoft-tiempo-real-bbbb2222|1\n', encoding='utf-8')
        (niv / f'reposo_{etiqueta}.csv').write_text('instante,instancia,cpu,memoria\n1,1,2.00%,300MiB / 512MiB\n', encoding='utf-8')
        (niv / f'reposo_sql_{etiqueta}.txt').write_text('10|40|30|2\n', encoding='utf-8')
        (logs / f'backend_carga_{etiqueta}.log').write_text("DEBUG : Locked 'purga-cuentas-cerradas', lock will be held at most until x\n", encoding='utf-8')
        (logs / f'backend_carga_{etiqueta}_i2.log').write_text("DEBUG : Not executing 'purga-cuentas-cerradas'. It's locked.\n", encoding='utf-8')
        with gzip.open(niv / f'k6_{etiqueta}.csv.gz', 'wt', encoding='utf-8', newline='') as f:
            f.write('metric_name,timestamp,metric_value,status\n')
            f.write(f'http_req_duration,{int(epoch_de(9))},3012,200\n')
        (niv / f'instancia_estado_{etiqueta}_i2.json').write_text(json.dumps(
            {'nombre': 'sv-despues-2', 'instancia': 2, 'oom': 'false', 'reinicios': '0', 'corriendo': 'true', 'codigo_salida': '0'}), encoding='utf-8')

    def test_el_informe_resume_cada_seccion(self):
        with tempfile.TemporaryDirectory() as d:
            raiz = Path(d)
            self.armar(raiz, 'caos_instancias_kill_volver_n2_100')
            texto = '\n'.join(ri.a_markdown(ri.construir(raiz)))
        self.assertIn('caos_instancias_kill_volver_n2_100', texto)
        self.assertIn('i2: 6,5', texto)
        self.assertIn('22,0', texto)
        self.assertIn('purga-cuentas-cerradas', texto)
        self.assertIn('| 2 | 2 | 2 |', texto)
        self.assertIn('1,00', texto)
        self.assertIn('Esperas largas', texto)
        self.assertIn('| 1 | 0 | 1 | 3012 |', texto)
        self.assertIn('| caos_instancias_kill_volver_n2_100 | purga-cuentas-cerradas | i1 | 1 | 0 |', texto)
        self.assertIn('| caos_instancias_kill_volver_n2_100 | purga-cuentas-cerradas | i2 | 0 | 1 |', texto)

    def test_el_control_de_una_sola_instancia_entra_en_el_informe(self):
        with tempfile.TemporaryDirectory() as d:
            raiz = Path(d)
            niv = raiz / 'niveles'
            niv.mkdir(parents=True)
            (niv / 'caos_caos_backend_kill_100.json').write_text(json.dumps({'evento': 'backend_kill', 't_evento': epoch_de(8)}), encoding='utf-8')
            (niv / 'reposo_caos_backend_kill_100.csv').write_text('instante,instancia,cpu,memoria\n1,1,1.50%,380MiB / 512MiB\n', encoding='utf-8')
            filas = ri.construir(raiz)
            texto = '\n'.join(ri.a_markdown(filas))
        self.assertEqual([f['etiqueta'] for f in filas], ['caos_backend_kill_100'])
        self.assertEqual(filas[0]['instancias'], 1)
        self.assertIn('1,50', texto)

    def test_sin_registro_del_balanceador_no_falla(self):
        with tempfile.TemporaryDirectory() as d:
            raiz = Path(d)
            self.armar(raiz, 'caos_instancias_kill_n2_100', con_lb=False)
            texto = '\n'.join(ri.a_markdown(ri.construir(raiz)))
        self.assertIn('sin datos', texto)

    def test_sin_escenarios_el_informe_se_genera_vacio(self):
        with tempfile.TemporaryDirectory() as d:
            (Path(d) / 'niveles').mkdir()
            self.assertEqual(ri.construir(Path(d)), [])
            self.assertTrue(ri.a_markdown([]))


if __name__ == '__main__':
    unittest.main(verbosity=2)
