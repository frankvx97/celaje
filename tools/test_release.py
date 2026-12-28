"""Pruebas de release.py:  python3 tools/test_release.py"""
import unittest

from release import next_version, title


class ReleaseTest(unittest.TestCase):
    def test_first_release_uses_the_base(self):
        self.assertEqual(next_version("0.5.0", []), (0, 5, 0))

    def test_every_merge_moves_forward(self):
        self.assertEqual(next_version("0.5.0", ["v0.5.0"]), (0, 5, 1))
        self.assertEqual(next_version("0.5.0", ["v0.5.9", "v0.5.10", "v0.5.2"]), (0, 5, 11))

    def test_a_raised_base_wins(self):
        self.assertEqual(next_version("0.6.0", ["v0.5.7"]), (0, 6, 0))

    def test_other_tags_are_ignored(self):
        self.assertEqual(next_version("0.5.0", ["vieja", "v1"]), (0, 5, 0))

    def test_titles(self):
        self.assertEqual(title("Merge pull request #3 from a/b", "\nNuevo icono\n\nDetalle"), "Nuevo icono")
        self.assertEqual(title("Nuevo icono (#12)", ""), "Nuevo icono")
        self.assertIsNone(title("Merge branch 'main' into x", ""))


if __name__ == "__main__":
    unittest.main()
