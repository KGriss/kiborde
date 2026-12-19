"""Python port of ``dev.kiborde.engine.text.Tokenizer`` (Kotlin).

ANY change to the Kotlin tokenizer must be mirrored here (and the other way round): the n-gram
statistics produced by this pipeline must be computed with exactly the same tokenisation as the
one the IME uses at typing time.

Rules (see the Kotlin file for the reference):
  * The typographic apostrophes (U+2019, U+02BC, U+2018) are normalised to ``'``.
  * A word token is a maximal run of letters/digits with internal ``'`` and ``-``. Tokens that
    contain a digit break the context (no n-gram spans them). Leading/trailing ``'``/``-`` are trimmed.
  * Elisions are split: l' d' j' m' t' s' n' c' qu' jusqu' lorsqu' puisqu' quoiqu'.
  * Sentence terminators ``. ! ? …`` and line breaks start a new sentence (``<s>``).
  * Any other (non-space) character breaks the context without starting a sentence.

Character classes follow the JVM semantics used by Kotlin on UTF-16 code units: only BMP characters
can be letters/digits (supplementary-plane characters are therefore "other" characters).
"""
from __future__ import annotations

import re
import unicodedata
from functools import lru_cache

SENTENCE_START = "<s>"

ELISIONS = frozenset(
    ["l", "d", "j", "m", "t", "s", "n", "c", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu"]
)

_TERMINATORS = ".!?…\n\r"


def _ranges(pred) -> str:
    """Builds a regex character-class body from a predicate over BMP code points (no surrogates)."""
    out = []
    start = None
    for cp in range(0x10000):
        ok = (not (0xD800 <= cp <= 0xDFFF)) and pred(chr(cp))
        if ok and start is None:
            start = cp
        elif not ok and start is not None:
            out.append((start, cp - 1))
            start = None
    if start is not None:
        out.append((start, 0xFFFF))
    return "".join(
        re.escape(chr(a)) if a == b else f"{re.escape(chr(a))}-{re.escape(chr(b))}" for a, b in out
    )


def _is_letter(c: str) -> bool:
    return unicodedata.category(c)[0] == "L"


def _is_digit(c: str) -> bool:
    return unicodedata.category(c) == "Nd"


def _is_kotlin_whitespace(c: str) -> bool:
    # Kotlin (JVM): Character.isWhitespace(c) || Character.isSpaceChar(c)
    return c in "\t\n\u000b\f\r\u001c\u001d\u001e\u001f" or unicodedata.category(c) in ("Zs", "Zl", "Zp")


_LETTERS = _ranges(_is_letter)
_DIGITS = _ranges(_is_digit)
_SPACES = _ranges(lambda c: _is_kotlin_whitespace(c) and c not in _TERMINATORS)

_SCAN = re.compile(
    rf"([{_LETTERS}{_DIGITS}][{_LETTERS}{_DIGITS}'\-]*)|([.!?…\n\r])|([{_SPACES}]+)|(.)",
    re.DOTALL,
)
_HAS_DIGIT = re.compile(f"[{_DIGITS}]")
_APOS_TABLE = {0x2019: "'", 0x02BC: "'", 0x2018: "'"}


def normalize_apostrophes(s: str) -> str:
    return s.translate(_APOS_TABLE)


def is_elision_prefix(word: str) -> bool:
    return word.lower() in ELISIONS


@lru_cache(maxsize=1 << 18)
def _split_elisions_cached(token: str) -> tuple[str, ...]:
    token = token.lstrip("'-").rstrip("-")
    if not token:
        return ()
    out: list[str] = []
    rest = token
    while True:
        idx = rest.find("'")
        if idx <= 0 or idx == len(rest) - 1:
            break
        head = rest[:idx]
        if head.lower() not in ELISIONS:
            break
        out.append(rest[: idx + 1])
        rest = rest[idx + 1 :].lstrip("'-")
        if not rest:
            break
    if rest.endswith("'"):
        # Trailing apostrophe: kept only for an elision typed just before the cursor ("qu'").
        core = rest.rstrip("'").rstrip("-")
        if core:
            out.append(core + "'" if core.lower() in ELISIONS else core)
    elif rest:
        out.append(rest)
    return tuple(out)


def split_elisions(raw_token: str) -> list[str]:
    """Splits one raw word token (letters, ' and -) into tokens, separating elisions."""
    return list(_split_elisions_cached(normalize_apostrophes(raw_token)))


def segments(text: str) -> list[list[str]]:
    """Tokenises a text into runs of word tokens without context break.

    A run starts with ``<s>`` if it begins a sentence.
    """
    s = normalize_apostrophes(text)
    result: list[list[str]] = []
    current: list[str] = [SENTENCE_START]
    has_digit = _HAS_DIGIT.search
    split = _split_elisions_cached
    for m in _SCAN.finditer(s):
        g = m.lastindex
        if g == 1:
            raw = m.group(1)
            if has_digit(raw):
                if any(t != SENTENCE_START for t in current):
                    result.append(current)
                current = []
            else:
                current.extend(split(raw))
        elif g == 3:
            continue
        else:
            sentence_end = g == 2
            if any(t != SENTENCE_START for t in current):
                result.append(current)
            current = [SENTENCE_START] if sentence_end else []
    if any(t != SENTENCE_START for t in current):
        result.append(current)
    return result
