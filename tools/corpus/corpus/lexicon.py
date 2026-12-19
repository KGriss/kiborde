"""Reference lexicons (spelling validation) and curated word lists."""
from __future__ import annotations

import csv
import re
import tarfile
import unicodedata
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path

from . import config as C
from . import download
from .tokenizer import ELISIONS, SENTENCE_START, segments, split_elisions

FR_WORD_RE = re.compile(r"[a-zàâäçéèêëîïôöùûüÿœæ]+(['\-][a-zàâäçéèêëîïôöùûüÿœæ]+)*'?")
EN_WORD_RE = re.compile(r"[a-z]+(['\-][a-z]+)*")

ELISION_TOKENS = frozenset(e + "'" for e in ELISIONS)


def strip_accents(s: str) -> str:
    s = s.replace("œ", "oe").replace("æ", "ae")
    return "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c) != "Mn")


@dataclass
class Lexicon:
    """Valid word forms (lower case) with a frequency per million words (0 if unknown)."""
    forms: dict[str, float]
    lemmas: dict[str, set[str]] = field(default_factory=dict)  # form -> lemmas (French only)
    sizes: dict[str, int] = field(default_factory=dict)  # SCOWL size class (English only; 10 = most common)
    name: str = ""

    def __contains__(self, w: str) -> bool:
        return w in self.forms


def load_lexique(path: Path) -> Lexicon:
    forms: dict[str, float] = defaultdict(float)
    lemmas: dict[str, set[str]] = defaultdict(set)
    with open(path, encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f, delimiter="\t"):
            w = unicodedata.normalize("NFC", row["ortho"]).lower()
            f_mix = 0.7 * float(row["freqfilms2"] or 0) + 0.3 * float(row["freqlivres"] or 0)
            if FR_WORD_RE.fullmatch(w) and split_elisions(w) == [w]:
                forms[w] += f_mix
                lemmas[w].add(unicodedata.normalize("NFC", row["lemme"]).lower())
                continue
            # Multi-word entries ("tandis que", "a priori") and entries that the tokenizer splits
            # ("d'abord", "c'est-à-dire"): their tokens are valid words ("tandis", "emblée", "est-à-dire").
            for seg in segments(w):
                for t in seg:
                    if t != SENTENCE_START and FR_WORD_RE.fullmatch(t) and (len(t) > 1 or t in "aày"):
                        forms[t] += f_mix * 0.5
    forms = {w: f for w, f in forms.items() if f > 0}
    return Lexicon(forms, {w: lemmas[w] for w in forms}, "Lexique 3.83")


def load_scowl_sizes(tar_path: Path, max_size: int = 70) -> dict[str, int]:
    """SCOWL (Spell Checker Oriented Word Lists): lower-case words -> smallest size class (10 = most common)."""
    sizes: dict[str, int] = {}
    # words common to all dialects + American, British and Canadian spellings, and contractions
    wanted = re.compile(r"final/(?:english|american|british|canadian)-(?:words|contractions)\.(\d+)$")
    with tarfile.open(tar_path, "r:gz") as tf:
        for m in tf:
            mm = wanted.search(m.name)
            if not mm or int(mm.group(1)) > max_size:
                continue
            size = int(mm.group(1))
            is_contraction = "contractions" in m.name
            f = tf.extractfile(m)
            assert f is not None
            for raw in f.read().decode("utf-8", errors="replace").splitlines():
                w = unicodedata.normalize("NFC", raw.strip()).replace("\u2019", "'")
                if is_contraction:
                    w = w.lower()
                if w and w == w.lower() and EN_WORD_RE.fullmatch(w):
                    sizes[w] = min(size, sizes.get(w, 999))
    return sizes


def scowl_path() -> Path:
    return download.curl(C.SCOWL_URL, C.BUILD_DATA / "raw" / "en" / "scowl-2020.12.07.tar.gz")


def load_scowl(tar_path: Path, max_size: int = 70) -> Lexicon:
    sizes = load_scowl_sizes(tar_path, max_size)
    return Lexicon({w: 0.0 for w in sizes}, {}, sizes=sizes, name=f"SCOWL 2020.12.07 (size <= {max_size})")


def load_wordlist(path: Path) -> list[str]:
    """Reads a curated list: one entry per line, '#' comments."""
    if not path.exists():
        return []
    out = []
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            out.append(unicodedata.normalize("NFC", line))
    return out


def load_lexicon(lang: C.Language) -> Lexicon:
    if lang.code == "fr":
        return load_lexique(download.lexique_path())
    return load_scowl(scowl_path())
