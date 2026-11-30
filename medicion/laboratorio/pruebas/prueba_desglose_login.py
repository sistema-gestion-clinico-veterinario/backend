import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import desglose_login as d  # noqa: E402


def linea(total, cpu, **fases):
    partes = ' '.join(f'{n}={w}/{c}' for n, (w, c) in fases.items())
    return f'2026-11-29T19:00:00.000Z  INFO 1 --- [exec-1] v.v.util.DesgloseLogin : LOGIN_DESGLOSE total={total}/{cpu} {partes}\n'


class Lectura(unittest.TestCase):

    def test_lee_las_fases_en_microsegundos_y_las_pasa_a_milisegundos(self):
        with tempfile.TemporaryDirectory() as t:
            ruta = Path(t) / 'backend.log'
            ruta.write_text('ruido\n' + linea(500000, 300000, bcrypt=(250000, 249000), menu=(40000, 4000)) + 'otro ruido\n', encoding='utf-8')
            r = d.leer(ruta)
        self.assertEqual(len(r), 1)
        self.assertEqual(r[0]['total'], (500.0, 300.0))
        self.assertEqual(r[0]['fases']['bcrypt'], (250.0, 249.0))
        self.assertEqual(r[0]['fases']['menu'], (40.0, 4.0))

    def test_un_archivo_sin_lineas_no_rompe(self):
        with tempfile.TemporaryDirectory() as t:
            ruta = Path(t) / 'backend.log'
            ruta.write_text('sin nada\n', encoding='utf-8')
            self.assertEqual(d.leer(ruta), [])
        self.assertIn('Sin líneas', '\n'.join(d.tabla('x', [])))


class Resumen(unittest.TestCase):

    def registros(self, n):
        return [{'total': (400.0 + i, 300.0), 'fases': {'bcrypt': (250.0, 249.0), 'menu': (50.0 + i, 5.0)}} for i in range(n)]

    def test_descarta_el_calentamiento_si_hay_suficientes_registros(self):
        filas, total = d.resumir(self.registros(40))
        self.assertEqual(total['n'], 30)
        self.assertEqual(total['descartados'], 10)

    def test_con_pocos_registros_no_descarta_ninguno(self):
        _, total = d.resumir(self.registros(8))
        self.assertEqual((total['n'], total['descartados']), (8, 0))

    def test_la_espera_es_la_diferencia_entre_tiempo_real_y_cpu(self):
        filas, _ = d.resumir(self.registros(40))
        bcrypt = next(f for f in filas if f['fase'] == 'bcrypt')
        self.assertAlmostEqual(bcrypt['wall_med'], 250.0)
        self.assertAlmostEqual(bcrypt['cpu_med'], 249.0)
        self.assertAlmostEqual(bcrypt['espera_med'], 1.0)

    def test_conserva_el_orden_en_que_aparecen_las_fases(self):
        filas, _ = d.resumir(self.registros(40))
        self.assertEqual([f['fase'] for f in filas], ['bcrypt', 'menu'])

    def test_el_informe_estima_los_inicios_de_sesion_por_segundo_con_el_cpu_total(self):
        texto = '\n'.join(d.tabla('prueba', self.registros(40)))
        self.assertIn('| bcrypt | 250,0 |', texto)
        self.assertIn('unos 3,3 inicios de sesión por segundo', texto)

    def test_percentil(self):
        self.assertEqual(d.percentil([1, 2, 3, 4, 5], 50), 3)
        self.assertIsNone(d.percentil([], 95))


if __name__ == '__main__':
    unittest.main(verbosity=2)
