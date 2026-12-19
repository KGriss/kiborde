import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

from corpus import config as C  # noqa: E402
from corpus.lexicon import Lexicon, strip_accents  # noqa: E402
from corpus.vocab import Rules, build_vocab, edit1_neighbours  # noqa: E402


def make(counts_by_source, forms, curated=None, english=None):
    """counts_by_source: list of dict surface -> (count, initial_count)."""
    lex = Lexicon({w: 1.0 for w in forms}, {w: set() for w in forms})
    rules = Rules(C.FR, lex, english)
    sources = []
    for src, counts in zip(C.FR.sources, counts_by_source):
        sources.append((src, {t: c for t, (c, _) in counts.items()}, {t: i for t, (_, i) in counts.items() if i}))
    for src in C.FR.sources[len(counts_by_source):]:
        sources.append((src, {}, {}))
    cur = {"slang": [], "proper": [], "blocklist": [], "vulgar_words": [], "vulgar_lemmas": []}
    cur.update(curated or {})
    return build_vocab(C.FR, rules, sources, cur)


class VocabTest(unittest.TestCase):
    def words(self, res):
        return {e.word: e for e in res.entries}

    def test_accent_stripped_and_missing_apostrophe_are_excluded(self):
        big = {"très": (5000, 100), "tres": (900, 5), "ai": (9000, 50), "jai": (800, 10), "est": (9000, 10),
               "cest": (700, 10), "ça": (5000, 10), "ca": (2000, 10)}
        res = make([big, dict(big)], ["très", "ai", "est", "ça"])
        w = self.words(res)
        for bad in ("tres", "jai", "cest", "ca"):
            self.assertNotIn(bad, w)
        for good in ("très", "ai", "est", "ça"):
            self.assertIn(good, w)

    def test_lexique_forms_kept_without_corpus_and_flagged(self):
        res = make([{}, {}], ["abîmassent", "con"], {"vulgar_words": ["con"]})
        w = self.words(res)
        self.assertEqual("L", w["abîmassent"].flags)
        self.assertEqual("LX", w["con"].flags)

    def test_proper_noun_case_canonicalisation(self):
        # "Paris" is predominantly capitalised mid-sentence; "le" is lower-case with capital sentence starts
        counts = {"Paris": (1000, 100), "paris": (5, 0), "Le": (900, 900), "le": (9000, 0)}
        res = make([counts, dict(counts)], ["paris", "le"])
        w = self.words(res)
        self.assertEqual("LP", w["Paris"].flags)
        self.assertNotIn("paris", w)
        self.assertIn("le", w)
        self.assertNotIn("Le", w)

    def test_new_frequent_word_needs_two_sources(self):
        one = {"zorglub": (500, 0)}
        res = make([one, {}, {}], ["très"])
        self.assertNotIn("zorglub", self.words(res))
        res = make([one, {"zorglub": (60, 0)}, {}], ["très"])
        self.assertIn("zorglub", self.words(res))

    def test_slang_whitelist(self):
        res = make([{}, {}], [], {"slang": ["mdr"]})
        self.assertEqual("S", self.words(res)["mdr"].flags)

    def test_elision_tokens_are_validated(self):
        res = make([{"j'": (100, 10), "qu'": (100, 5)}, {}], [])
        w = self.words(res)
        self.assertEqual("L", w["j'"].flags)
        self.assertIn("qu'", w)

    def test_edit1_neighbours(self):
        n = set(edit1_neighbours("chat", "abcdefghijklmnopqrstuvwxyz"))
        self.assertIn("chats", n)
        self.assertIn("cat", n)
        self.assertIn("chta", n)
        self.assertIn("chut", n)

    def test_strip_accents(self):
        self.assertEqual("coeur", strip_accents("cœur"))
        self.assertEqual("etre", strip_accents("être"))


if __name__ == "__main__":
    unittest.main()
