import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import comparar_instancias as ci  # noqa: E402


def escenario(carpeta, pref, *, fallidas=0, peticiones=170, recuperacion=0, sesiones=0, datos='CONSISTENTES', lentas=5, maximo=3000,
              retirada=5.0, solapes=0, instancias=2, reposo=None, intentos=None):
    etiqueta = f'{pref}_100'
    caos = {'pref': pref, 'nivel': 100, 'datos': datos, 'escrituras_ok': 900, 'escrituras_fallidas': 0, 'recuperacion_s': recuperacion,
            'sesiones_perdidas': sesiones, 'fallos_90': fallidas, 'peticiones_90': 500, 'backend_s': 0.2}
    inst = {'etiqueta': etiqueta, 'instancias': instancias,
            'esperas': {'peticiones': peticiones, 'fallidas': fallidas, 'lentas': lentas, 'maximo_ms': maximo},
            'balanceador': {'retirada_s': {'i2': retirada}, 'reincorporacion_s': {}}, 't_victima_ok_s': 33.0,
            'bloqueos': {'purga-cuentas-cerradas': {'ejecuciones': 2, 'instancias': 2, 'solapes': solapes}} if pref.endswith('sincaida_n2') else None,
            'intentos': intentos or {}, 'reposo': reposo, 'conexiones': None, 'estados': []}
    return caos, inst


def artefacto(raiz, nombre, escenarios, procesador='Procesador de prueba'):
    d = Path(raiz) / nombre
    d.mkdir(parents=True)
    (d / 'entorno.txt').write_text(f'procesador: {procesador}; hilos por núcleo: 2\n', encoding='utf-8')
    (d / 'RESUMEN_FASE3G_CAOS.json').write_text(json.dumps([c for c, _ in escenarios]), encoding='utf-8')
    (d / 'RESUMEN_INSTANCIAS.json').write_text(json.dumps([i for _, i in escenarios]), encoding='utf-8')


class Formato(unittest.TestCase):

    def test_mediana_y_rango(self):
        self.assertEqual(ci.mediana_rango([1, 3, 2]), '2,0 [1,0–3,0]')
        self.assertEqual(ci.mediana_rango([4.25], 2), '4,25')
        self.assertEqual(ci.mediana_rango([None, None]), 'sin datos')
        self.assertEqual(ci.mediana_rango([None, 2, 4], 0), '3 [2–4]')

    def test_repeticion_del_nombre_del_artefacto(self):
        self.assertEqual(ci.repeticion_de('instancias-caida-r4'), 4)
        self.assertEqual(ci.repeticion_de('instancias-humo'), 1)


class Veredicto(unittest.TestCase):

    def m(self, **kw):
        base = {'fallidas_30_pct': 0.0, 'recuperacion_s': 0, 'sesiones': 0, 'datos': 'CONSISTENTES'}
        base.update(kw)
        return base

    def test_cumple(self):
        self.assertEqual(ci.veredicto(self.m()), 'cumple')

    def test_parcial_por_errores_o_por_recuperacion_lenta(self):
        self.assertEqual(ci.veredicto(self.m(fallidas_30_pct=5.0)), 'parcial')
        self.assertEqual(ci.veredicto(self.m(fallidas_30_pct=4.99)), 'cumple')
        self.assertEqual(ci.veredicto(self.m(recuperacion_s=10)), 'parcial')
        self.assertEqual(ci.veredicto(self.m(recuperacion_s=None)), 'sin datos')

    def test_no_cumple_si_se_pierden_sesiones_o_datos(self):
        self.assertEqual(ci.veredicto(self.m(sesiones=1)), 'no cumple')
        self.assertEqual(ci.veredicto(self.m(datos='INCONSISTENTES')), 'no cumple')
        self.assertEqual(ci.veredicto(self.m(datos='INCONSISTENTES', fallidas_30_pct=None)), 'no cumple')

    def test_sin_porcentaje_no_se_adivina(self):
        self.assertEqual(ci.veredicto(self.m(fallidas_30_pct=None)), 'sin datos')


class Comparacion(unittest.TestCase):

    def test_resume_varias_repeticiones_y_cuenta_los_veredictos(self):
        with tempfile.TemporaryDirectory() as d:
            artefacto(d, 'instancias-caida-r1', [escenario(d, 'caos_instancias_kill_n2', fallidas=0, lentas=7, retirada=4.0,
                                                          reposo={'cpu_media': 1.0, 'memoria_media_mib': 400.0, 'sql_por_s': 1.5, 'instancias': 2})], 'AMD')
            artefacto(d, 'instancias-caida-r2', [escenario(d, 'caos_instancias_kill_n2', fallidas=20, lentas=11, retirada=6.0)], 'Intel')
            artefacto(d, 'instancias-caida-r3', [escenario(d, 'caos_instancias_kill_n2', sesiones=2, lentas=3, retirada=5.0)], 'AMD')
            lineas, _ = ci.construir(Path(d))
            texto = '\n'.join(lineas)
        self.assertIn('| 2 instancias: caída abrupta de una (SIGKILL) | 3 |', texto)
        self.assertIn('| 2 instancias: caída abrupta de una (SIGKILL) | 1 | 1 | 1 | 0 | sí |', texto)
        self.assertIn('| 7 [3–11] |', texto)
        self.assertIn('5,0 [4,0–6,0]', texto)
        self.assertIn('| 1 | AMD |', texto)
        self.assertIn('| 2 | Intel |', texto)

    def test_solo_los_escenarios_con_criterio_aparecen_en_la_tabla_de_veredictos(self):
        with tempfile.TemporaryDirectory() as d:
            artefacto(d, 'instancias-caida-r1', [escenario(d, 'caos_backend_kill', instancias=1, fallidas=170, recuperacion=30)])
            lineas, _ = ci.construir(Path(d))
            texto = '\n'.join(lineas)
        self.assertIn('Control: 1 instancia', texto)
        tabla = texto.split('## Criterios')[1].split('## Tareas')[0]
        self.assertNotIn('Control', tabla)

    def test_tareas_cuentan_los_solapes_y_los_intentos(self):
        intentos = {'i1': {'purga-cuentas-cerradas': {'ejecuto': 2, 'se_salto': 9}}, 'i2': {'purga-cuentas-cerradas': {'ejecuto': 0, 'se_salto': 11}}}
        with tempfile.TemporaryDirectory() as d:
            artefacto(d, 'instancias-correccion-r1', [escenario(d, 'caos_instancias_sincaida_n2', solapes=0, intentos=intentos)])
            artefacto(d, 'instancias-correccion-r2', [escenario(d, 'caos_instancias_sincaida_n2', solapes=1)])
            texto = '\n'.join(ci.construir(Path(d))[0])
        self.assertIn('| 1 | purga-cuentas-cerradas | 2 | 2 | 0 | 2 / 9 | 0 / 11 |', texto)
        self.assertIn('| 2 | purga-cuentas-cerradas | 2 | 2 | 1 | sin datos | sin datos |', texto)
        self.assertIn('Bloqueos solapados en total: **1**', texto)

    def test_costo_en_reposo_se_agrupa_por_cantidad_de_instancias(self):
        with tempfile.TemporaryDirectory() as d:
            artefacto(d, 'instancias-caida-r1', [
                escenario(d, 'caos_backend_kill', instancias=1, reposo={'cpu_media': 0.5, 'memoria_media_mib': 380.0, 'sql_por_s': 0.9, 'instancias': 1}),
                escenario(d, 'caos_instancias_kill_n2', reposo={'cpu_media': 1.0, 'memoria_media_mib': 400.0, 'sql_por_s': 1.8, 'instancias': 2}),
                escenario(d, 'caos_instancias_kill_n3', instancias=3, reposo={'cpu_media': 1.2, 'memoria_media_mib': 405.0, 'sql_por_s': 2.7, 'instancias': 3})])
            texto = '\n'.join(ci.construir(Path(d))[0])
        tabla = texto.split('## Costo en reposo')[1]
        self.assertIn('| 1 | 1 | 0,50 | 380 | 0,90 |', tabla)
        self.assertIn('| 2 | 1 | 1,00 | 400 | 1,80 |', tabla)
        self.assertIn('| 3 | 1 | 1,20 | 405 | 2,70 |', tabla)

    def test_sin_artefactos_el_informe_se_genera_vacio(self):
        with tempfile.TemporaryDirectory() as d:
            lineas, por_escenario = ci.construir(Path(d))
        self.assertEqual(dict(por_escenario), {})
        self.assertTrue(lineas)

    def test_un_artefacto_sin_resumenes_no_rompe(self):
        with tempfile.TemporaryDirectory() as d:
            (Path(d) / 'instancias-caida-r1').mkdir()
            lineas, por_escenario = ci.construir(Path(d))
        self.assertEqual(dict(por_escenario), {})


if __name__ == '__main__':
    unittest.main(verbosity=2)
