import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

from corpus import cleaning as cl  # noqa: E402


class CleaningTest(unittest.TestCase):
    def test_subtitle_dashes_tags_and_brackets(self):
        self.assertEqual("Salut, ça va ?", cl.clean_subtitle_line("- Salut, ça va ?"))
        self.assertEqual("Tu viens ?", cl.clean_subtitle_line("<i>Tu viens ?</i>"))
        self.assertEqual("Entrez.", cl.clean_subtitle_line("[Il frappe] Entrez."))
        self.assertEqual("Oui.", cl.clean_subtitle_line("{\\an8}(rires) Oui."))

    def test_dropped_lines(self):
        for bad in ["♪ La la la ♪", "Voir www.example.com", "TOUT LE MONDE DEHORS", "...", "",
                    "Ã©tait", "12:45:03 --> 12:45:05"]:
            self.assertIsNone(cl.clean_subtitle_line(bad), bad)

    def test_ocr_fixes(self):
        self.assertEqual("Tout ce qui a été dit pendant le procès.",
                         cl.clean_subtitle_line("Tout ce qui a été dit pendant Ie procès."))
        self.assertEqual("Dans la maison, il y a des gens.",
                         cl.clean_subtitle_line("Dans Ia maison, iI y a des gens."))
        self.assertEqual("Il a dit que Ils viennent.", cl.clean_subtitle_line("Il a dit que Ils viennent."))

    def test_written_line(self):
        self.assertEqual("Une phrase.", cl.clean_written_line("$Une phrase."))
        self.assertIsNone(cl.clean_written_line("a"))

    def test_heldout_is_deterministic(self):
        s = "Je ne voulais rien dire devant eux."
        self.assertEqual(cl.is_heldout(s), cl.is_heldout(s))

    def test_test_candidate(self):
        self.assertTrue(cl.is_test_candidate("Je ne voulais rien dire devant eux."))
        self.assertFalse(cl.is_test_candidate("Oui."))  # too short
        self.assertFalse(cl.is_test_candidate("Il est arrivé à 21h25 hier soir."))  # digits
        self.assertFalse(cl.is_test_candidate("I don't know what you are talking about now."))  # English

    def test_english_detection(self):
        self.assertTrue(cl.looks_english("You know what that is"))
        self.assertFalse(cl.looks_english("Tu sais ce que c'est"))



class TatoebaNamesTest(unittest.TestCase):
    def test_recurring_names(self):
        self.assertTrue(cl.has_tatoeba_recurring_name("Tom a dit oui."))
        self.assertFalse(cl.has_tatoeba_recurring_name("Tomate et salade."))


if __name__ == "__main__":
    unittest.main()
