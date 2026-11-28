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


class Conexiones(unittest.TestCase):

    def test_cuenta_las_conexiones_de_escucha_por_instante(self):
        filas = ['100|PostgreSQL JDBC Driver|9', '100|vetsoft-tiempo-real-aaaa1111|1', '100|vetsoft-tiempo-real-bbbb2222|1',
                 '105|PostgreSQL JDBC Driver|12', '105|vetsoft-tiempo-real-aaaa1111|1']
        r = ri.analizar_conexiones(filas)
        self.assertEqual((r['escucha_max'], r['escucha_final'], r['total_max']), (2, 1, 13))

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
        (niv / f'estado_instancia_{etiqueta}_i2.json').write_text(json.dumps(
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
