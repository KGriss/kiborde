"""Line cleaning for the raw corpora, and held-out (test) sentence selection."""
from __future__ import annotations

import re
import unicodedata
import zlib

# Fraction of the lines (by CRC32 of the cleaned text) held out of the counting and used as test candidates.
HELDOUT_MODULUS = 500
HELDOUT_RESIDUE = 7

_HTML_TAG = re.compile(r"</?[a-zA-Z][^>]*>")
_ASS_TAG = re.compile(r"\{[^}]*\}")
_BRACKETS = re.compile(r"\[[^\]]*\]|\([^)]*\)")
_LEADING_DASH = re.compile(r"^[\s\-–—_]+")
_SPACES = re.compile(r"\s+")
_URL = re.compile(r"(https?:|www\.|\.com\b|\.fr\b|\.org\b|\.net\b|@\w)", re.IGNORECASE)
_MOJIBAKE = re.compile("[ÃÂ�]|â€|Ã©")
_MUSIC = re.compile("[♪♫♬♩¶#]")
_OCR_FIXES = (
    (re.compile(r"\bI(a|e|es|ui)\b"), r"l\1"),
    (re.compile(r"\biI\b"), "il"),
    (re.compile(r"\bI'(?=[aàâeéèêiîoôuûh])"), "l'"),
)
_REPEAT = re.compile(r"(.)\1\1")
_ELLIPSIS_DOTS = re.compile(r"\.{3,}")

# Function words that are not French words: a line with two distinct ones is assumed to be English.
_EN_MARKERS = frozenset(
    "the you and that this with what your are have for not but was they his her there would "
    "about just know like dont don't i'm it's you're that's i'll can't what's i've we're he's "
    "she's let's of is to in my me do we".split()
)
_EN_STRONG = frozenset(
    "the you and that this with what your are have for not but was they his her there would about "
    "i'm it's you're that's i'll can't what's i've we're he's she's let's don't".split()
)
_FR_ALPHA = re.compile(r"[A-Za-zÀ-ÖØ-öø-ÿŒœÆæ'’\-]+")


def looks_english(text: str) -> bool:
    words = {w.lower() for w in re.findall(r"[A-Za-z'’]+", text)}
    return len(words & _EN_STRONG) >= 2


def clean_subtitle_line(line: str) -> str | None:
    """Cleans one OpenSubtitles line. Returns None if the line must be dropped."""
    s = line.strip()
    if not s:
        return None
    if _MOJIBAKE.search(s) or _MUSIC.search(s):
        return None
    if not s.isascii():
        s = unicodedata.normalize("NFC", s)
    if "<" in s:
        s = _HTML_TAG.sub("", s)
    if "{" in s:
        s = _ASS_TAG.sub("", s)
    if "[" in s or "(" in s:
        s = _BRACKETS.sub(" ", s)
    s = _LEADING_DASH.sub("", s)
    if "I" in s or "iI" in s:
        for rx, rep in _OCR_FIXES:
            s = rx.sub(rep, s)
    s = _SPACES.sub(" ", s).strip()
    return _finish(s, max_len=250)


def clean_written_line(line: str, max_len: int = 500) -> str | None:
    """Cleans a sentence of a written corpus (Leipzig, Tatoeba)."""
    s = line.strip()
    if not s:
        return None
    if _MOJIBAKE.search(s):
        return None
    if not s.isascii():
        s = unicodedata.normalize("NFC", s)
    s = s.lstrip("$¤*•·-–— ")
    s = _SPACES.sub(" ", s).strip()
    return _finish(s, max_len=max_len)


def _finish(s: str, max_len: int) -> str | None:
    if len(s) < 2 or len(s) > max_len:
        return None
    letters = sum(1 for c in s if c.isalpha())
    if letters < 2 or letters < 0.5 * len(s):
        return None
    if _URL.search(s):
        return None
    # Shouted lines (all caps) carry no case information and pollute the proper-noun statistics.
    if letters >= 3 and s.upper() == s:
        return None
    return s


def is_heldout(text: str) -> bool:
    return zlib.crc32(text.encode("utf-8")) % HELDOUT_MODULUS == HELDOUT_RESIDUE


_TEST_BAD = re.compile(r"[0-9@#/\\_*=+<>\[\]{}|~^]")


def is_test_candidate(text: str, min_words: int = 4, max_words: int = 25) -> bool:
    """A clean sentence usable as an autocorrection benchmark: only letters and ordinary punctuation."""
    words = text.split()
    if not (min_words <= len(words) <= max_words):
        return False
    if _TEST_BAD.search(text) or _REPEAT.search(text) or looks_english(text):
        return False
    letters = sum(1 for c in text if c.isalpha())
    if letters < 0.75 * len(text.replace(" ", "")) :
        return False
    if any(not any(c.isalpha() for c in w) for w in words if w not in {"-", "–", "—"}):
        # a "word" without any letter is stray punctuation
        return False
    if text.count('"') % 2 or text.count("«") != text.count("»"):
        return False
    if not text[0].isalpha() and text[0] not in "«\"'¿¡-–—":
        return False
    return True


# Tatoeba is full of a few recurring characters, which would dominate the proper-noun statistics and the
# sentence-start bigrams; sentences mentioning them are not counted.
_TATOEBA_NAMES = re.compile(r"\b(Tom|Mary|Marie|Sami|Layla|Yanni|Rima|Skura|Fadil|Tomás)\b")


def has_tatoeba_recurring_name(text: str) -> bool:
    return _TATOEBA_NAMES.search(text) is not None
