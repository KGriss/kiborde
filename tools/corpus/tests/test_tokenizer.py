"""Mirrors engine/src/test/kotlin/dev/kiborde/engine/text/TokenizerTest.kt, plus a fuzz test against a
literal (character by character) port of the Kotlin ``segments`` state machine."""
import os
import random
import sys
import unicodedata
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

from corpus import tokenizer as T  # noqa: E402


def _k_is_letter(c):
    return len(c.encode("utf-16-le")) == 2 and unicodedata.category(c)[0] == "L"


def _k_is_digit(c):
    return len(c.encode("utf-16-le")) == 2 and unicodedata.category(c) == "Nd"


def reference_segments(text):
    """Literal port of Tokenizer.segments (operating on UTF-16 code units, as Kotlin does)."""
    s = T.normalize_apostrophes(text)
    units = [chr(int.from_bytes(b, "little")) for b in
             (s.encode("utf-16-le")[i:i + 2] for i in range(0, len(s.encode("utf-16-le")), 2))]

    def is_letter(u):
        return not (0xD800 <= ord(u) <= 0xDFFF) and unicodedata.category(u)[0] == "L"

    def is_digit(u):
        return not (0xD800 <= ord(u) <= 0xDFFF) and unicodedata.category(u) == "Nd"

    def is_ws(u):
        return u in "\t\n\u000b\f\r\u001c\u001d\u001e\u001f" or (
            not (0xD800 <= ord(u) <= 0xDFFF) and unicodedata.category(u) in ("Zs", "Zl", "Zp"))

    segs = []
    cur = [T.SENTENCE_START]

    def flush(sentence_end):
        nonlocal cur
        if any(t != T.SENTENCE_START for t in cur):
            segs.append(cur)
        cur = []
        if sentence_end:
            cur.append(T.SENTENCE_START)

    i = 0
    while i < len(units):
        c = units[i]
        if is_letter(c) or is_digit(c):
            start = i
            while i < len(units) and (is_letter(units[i]) or is_digit(units[i]) or units[i] in "'-"):
                i += 1
            raw = "".join(units[start:i])
            if any(is_digit(u) for u in raw):
                flush(False)
            else:
                cur.extend(T.split_elisions(raw))
            continue
        elif c in ".!?…\n\r":
            flush(True)
        elif is_ws(c):
            pass
        else:
            flush(False)
        i += 1
    flush(False)
    return segs


class TokenizerTest(unittest.TestCase):
    def test_splits_elisions(self):
        self.assertEqual(["j'", "ai"], T.split_elisions("j'ai"))
        self.assertEqual(["qu'", "il"], T.split_elisions("qu’il"))
        self.assertEqual(["jusqu'", "à"], T.split_elisions("jusqu'à"))
        self.assertEqual(["L'", "homme"], T.split_elisions("L'homme"))
        self.assertEqual(["jusqu'", "aujourd'hui"], T.split_elisions("jusqu'aujourd'hui"))

    def test_keeps_lexicalised_words(self):
        self.assertEqual(["aujourd'hui"], T.split_elisions("aujourd'hui"))
        self.assertEqual(["quelqu'un"], T.split_elisions("quelqu'un"))
        self.assertEqual(["peut-être"], T.split_elisions("peut-être"))
        self.assertEqual(["c'", "est-à-dire"], T.split_elisions("c'est-à-dire"))

    def test_trailing_apostrophe(self):
        self.assertEqual(["qu'"], T.split_elisions("qu'"))
        self.assertEqual(["aujourd"], T.split_elisions("aujourd'"))
        self.assertEqual(["les"], T.split_elisions("les'"))

    def test_segments(self):
        segs = T.segments("Salut, ça va ? Moi j'ai 3 chats et toi.")
        self.assertEqual(
            [["<s>", "Salut"], ["ça", "va"], ["<s>", "Moi", "j'", "ai"], ["chats", "et", "toi"]],
            segs,
        )

    def test_english_contractions_stay_whole(self):
        self.assertEqual([["<s>", "I", "don't", "know", "it's", "fine"]],
                         T.segments("I don't know it's fine"))

    def test_newline_starts_sentence(self):
        self.assertEqual([["<s>", "Oui"], ["<s>", "Non"]], T.segments("Oui\nNon"))

    def test_ellipsis_and_other_punctuation(self):
        self.assertEqual([["<s>", "Je"], ["<s>", "euh"]], T.segments("Je… euh"))
        self.assertEqual([["<s>", "Je"], ["veux"]], T.segments("Je « veux »"))
        self.assertEqual([], T.segments("   ...  ! "))

    def test_digit_tokens_break_context(self):
        self.assertEqual([["<s>", "il"], ["a"], ["ans"]], T.segments("il 3e a 12 ans"))

    def test_fuzz_against_reference_port(self):
        rnd = random.Random(1234)
        alphabet = list("abcdeéèàçABCQuqu’'‘ʼ-_ .,!?…\n\t  ()«»\"0123é9½²😀𝐀ÿœŒ–—/@#")
        words = ["j'ai", "qu’il", "jusqu'à", "aujourd'hui", "L'homme", "c'est-à-dire", "l'", "-x-", "'a'",
                 "don't", "peut-être", "jusqu'", "ab12", "3chats"]
        for _ in range(3000):
            n = rnd.randint(0, 25)
            parts = []
            for _ in range(n):
                parts.append(rnd.choice(words) if rnd.random() < 0.3 else rnd.choice(alphabet))
            text = "".join(parts)
            self.assertEqual(reference_segments(text), T.segments(text), repr(text))


if __name__ == "__main__":
    unittest.main()
