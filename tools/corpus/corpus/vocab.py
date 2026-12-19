"""Stage 2: vocabulary selection, case canonicalisation and flags.

Input: surface-form unigram counters of every source (stage 1) + the reference lexicon.
Output: a list of ``Entry`` (canonical word, weighted count, flags) and the case-resolution table used
by the n-gram stage to map every surface token to a vocabulary word.

Flags: L validated by the reference lexicon (or by a structural rule: elided forms, inverted
pronouns "est-ce", "vas-y"); P capitalised canonical form (proper noun, acronym, brand);
X vulgar/offensive; S slang / SMS / anglicism / frequent corpus token absent from the lexicon.
"""
from __future__ import annotations

import re
from collections import defaultdict
from dataclasses import dataclass

from . import config as C
from .lexicon import ELISION_TOKENS, Lexicon, strip_accents
from .tokenizer import ELISIONS

_ELISION_PREFIXES = sorted(ELISIONS, key=len, reverse=True)

# French pronouns/adverbs that follow a verb after a hyphen ("est-ce", "vas-y", "dis-le-moi", "a-t-il").
_FR_CLITICS = frozenset(
    "ce il elle on ils elles je tu nous vous moi toi lui leur le la les y en là ci même mêmes "
    "t t'en t'y m'en m'y s'en".split()
)
_REPEAT3 = re.compile(r"(.)\1\1")
_ROMAN = re.compile(r"[ivx]+(e|es|ème|èmes)?")
_HAS_ACCENT = re.compile(r"[^\x00-\x7f]")


@dataclass
class Entry:
    word: str
    count: int
    flags: str
    key: str


@dataclass
class CaseEntry:
    """Case resolution of one lower-case key: the lower form, the capital form (``None`` if not in the
    vocabulary) and the form used for sentence-initial capitalised tokens."""
    lower: str | None
    cap: str | None
    initial: str


@dataclass
class VocabResult:
    entries: list[Entry]
    cases: dict[str, CaseEntry]
    rejected: dict[str, list[tuple[str, int]]]
    total_tokens: int


class Rules:
    """Language specific validation rules."""

    def __init__(self, lang: C.Language, lex: Lexicon, english_sizes: dict[str, int] | None = None):
        self.lang = lang
        self.lex = lex
        self.single_letters = {"a", "à", "y", "ô"} if lang.code == "fr" else {"a", "i"}
        self.charset = (
            re.compile(r"[a-zàâäçéèêëîïôöùûüÿœæ]+(-[a-zàâäçéèêëîïôöùûüÿœæ]+)*")
            if lang.code == "fr" else re.compile(r"[a-z]+(-[a-z]+)*")
        )
        # English words, used to reject English text that leaks into the French corpora.
        self.english_sizes = english_sizes or {}
        self.apostrophe_free: set[str] = set()

    def validated(self, key: str) -> bool:
        if key in self.lex.forms:
            return True
        if self.lang.code == "fr":
            if key in ELISION_TOKENS:
                return True
            return self._french_inversion(key)
        return self._english_contraction(key)

    def _french_inversion(self, key: str) -> bool:
        """est-ce, vas-y, a-t-il, dis-le-moi, ce jour-là ... : validated base form + clitics."""
        if "-" not in key:
            return False
        parts = key.split("-")
        if not all(p in _FR_CLITICS for p in parts[1:] if p):
            return False
        base = parts[0]
        return (base in self.lex.forms and base not in self.single_letters) or base in {"a", "y", "à"}

    def _english_contraction(self, key: str) -> bool:
        if "'" not in key:
            return False
        for suf in ("n't", "'s", "'re", "'ve", "'ll", "'d", "'m"):
            if key.endswith(suf):
                stem = key[: -len(suf)]
                if suf == "n't":
                    return stem in self.lex.forms or stem in {"ca", "wo", "sha", "ai"}
                return stem in self.lex.forms or stem in {"i", "he", "she", "it", "we", "you", "they", "that",
                                                         "there", "here", "what", "who", "let", "where", "how"}
        return key in {"y'all", "o'clock", "ma'am", "ne'er", "e'er"}

    def part_validated(self, part: str) -> bool:
        return part in self.lex.forms or part in ELISION_TOKENS


_ALPHABET_FR = "abcdefghijklmnopqrstuvwxyzàâäçéèêëîïôöùûüÿœæ"
_ALPHABET_EN = "abcdefghijklmnopqrstuvwxyz"


def edit1_neighbours(w: str, alphabet: str):
    """All strings at Damerau-Levenshtein distance 1 from ``w``."""
    n = len(w)
    for i in range(n):
        yield w[:i] + w[i + 1:]
        if i + 1 < n:
            yield w[:i] + w[i + 1] + w[i] + w[i + 2:]
        for c in alphabet:
            if c != w[i]:
                yield w[:i] + c + w[i + 1:]
    for i in range(n + 1):
        for c in alphabet:
            yield w[:i] + c + w[i:]


_EN_PRONOUN_STEMS = frozenset(
    "i you he she it we they that there here what who let where how when why".split())
_EN_NT_STEMS = frozenset(
    "do does did is are was were have has had ca could would should must need might wo sha ai".split())


def _english_missing_apostrophe(k: str, forms) -> bool:
    """dont, didnt, thats, youre, ive ...: a contraction typed without its apostrophe."""
    for suf in ("nt",):
        if k.endswith(suf) and k[: -len(suf)] in _EN_NT_STEMS:
            return True
    for suf in ("s", "re", "ve", "ll", "d", "m"):
        if k.endswith(suf) and k[: -len(suf)] in _EN_PRONOUN_STEMS:
            return True
    return False


def _fix_ligatures(forms: dict[str, float], lemmas: dict, counts: dict[str, int]) -> int:
    """Lexique spells "cœur" as "coeur": switch to the ligature spelling when the corpus uses it."""
    n = 0
    for w in [w for w in forms if "oe" in w]:
        lig = w.replace("oe", "œ")
        if counts.get(lig, 0) > counts.get(w, 0):
            forms[lig] = forms.pop(w)
            if w in lemmas:
                lemmas[lig] = lemmas.pop(w)
            n += 1
    return n


def build_vocab(lang: C.Language, rules: Rules, sources, curated: dict) -> VocabResult:
    """``sources``: list of (Source, all_counts, init_counts). ``curated``: dict of word lists."""
    lex = rules.lex
    forms = lex.forms
    S = len(sources)
    weights = [s.weight for s, _, _ in sources]
    slang = set(curated["slang"])
    vulgar_words = set(curated["vulgar_words"])
    vulgar_lemmas = set(curated["vulgar_lemmas"])
    proper = {w.lower(): w for w in curated["proper"]}
    blocklist = set(curated["blocklist"])
    en_all = rules.english_sizes  # SCOWL word -> size class (10 = most common English words)

    # --- sweep 1: per-key, per-source raw counts
    keyc: dict[str, list[int]] = {}
    total_tokens = 0
    for si, (src, all_c, _) in enumerate(sources):
        total_tokens += src.weight * sum(all_c.values())
        for tok, n in all_c.items():
            k = tok.lower()
            if n < 3 and k not in forms:
                continue
            lst = keyc.get(k)
            if lst is None:
                lst = keyc[k] = [0] * S
            lst[si] += n
    if lang.code == "fr":
        fixed = _fix_ligatures(forms, lex.lemmas, {k: sum(v) for k, v in keyc.items() if "œ" in k or "oe" in k})
        print(f"[vocab] ligature spelling adopted for {fixed} Lexique forms", flush=True)
    rules.apostrophe_free = {w.replace("'", "") for w in forms if "'" in w and len(w) > 3}
    # every lexicon form and curated word is a candidate even if the corpus never contains it
    for k in list(forms) + sorted(ELISION_TOKENS if lang.code == "fr" else []) + sorted(slang | set(proper)):
        if k not in keyc:
            keyc[k] = [0] * S
    W = {k: sum(w * r for w, r in zip(weights, lst)) for k, lst in keyc.items()}

    # --- candidates
    accepted: dict[str, str] = {}  # key -> "L" validated / "S" curated slang / "N" new from corpus
    pending: list[str] = []
    rejected: dict[str, list[tuple[str, int]]] = defaultdict(list)

    def reject(why: str, k: str) -> None:
        rejected[why].append((k, W[k]))

    for k, lst in keyc.items():
        if k in blocklist:
            reject("blocklist", k)
            continue
        if len(k) == 1 and k not in rules.single_letters:
            continue
        if rules.validated(k):
            # English: SCOWL has no frequencies, so rare dictionary words are kept only if seen in the corpus
            if lang.code == "en" and sum(lst) < 2 and lex.sizes.get(k, 99) > C.EN_MAX_UNSEEN_SIZE:
                continue
            accepted[k] = "L"
            continue
        if k in slang:
            accepted[k] = "S"
            continue
        if k in proper:
            accepted[k] = "N"
            continue
        n_src = sum(1 for r in lst if r >= C.MIN_COUNT_PER_SOURCE)
        if W[k] < C.MIN_COUNT_UNVALIDATED or n_src < C.MIN_SOURCES_UNVALIDATED:
            continue
        if len(k) <= 2:
            reject("too-short", k)
        elif not rules.charset.fullmatch(k):
            reject("charset", k)
        elif _REPEAT3.search(k) or _ROMAN.fullmatch(k):
            reject("repeat/roman", k)
        else:
            pending.append(k)

    # --- sweep 2: surface variants of all candidates
    cand = set(accepted) | set(pending)
    var_all: dict[str, int] = defaultdict(int)
    var_init: dict[str, int] = defaultdict(int)
    variants: dict[str, set[str]] = defaultdict(set)
    for (src, all_c, init_c) in sources:
        w = src.weight
        for tok, n in all_c.items():
            k = tok.lower()
            if k in cand:
                var_all[tok] += w * n
                variants[k].add(tok)
        for tok, n in init_c.items():
            if tok.lower() in cand:
                var_init[tok] += w * n

    # --- case decision
    def decide_case(k: str):
        vs = variants.get(k, set())
        lc_all = var_all.get(k, 0)
        lc_init = var_init.get(k, 0)
        lc_non = lc_all - lc_init
        non_lower = [v for v in vs if v != k]
        cap_all = sum(var_all[v] for v in non_lower)
        cap_init = sum(var_init.get(v, 0) for v in non_lower)
        cap_non = cap_all - cap_init
        top_cap = None
        if non_lower:
            top_cap = max(non_lower, key=lambda v: (var_all[v] - var_init.get(v, 0), var_all[v]))
        total_non = lc_non + cap_non
        r = cap_non / total_non if total_non > 0 else 0.0
        if k in proper:
            top_cap = proper[k]
            mode = "cap" if r >= 0.5 or lc_non < 30 else "both"
            if proper[k].lower() == proper[k] or rules.validated(k) and lc_non >= max(30, 0.3 * total_non):
                mode = "both" if proper[k] != k else "lower"
        elif k in slang or top_cap is None or (total_non < 5):
            mode = "lower"
        else:
            both = min(lc_non, cap_non) >= max(30, 0.08 * total_non)
            top_upper = len(top_cap) > 1 and top_cap == top_cap.upper()
            if both and not top_upper:
                mode = "both"
            elif r >= 0.5 and cap_non >= 5 and not (top_upper and lc_non >= 0.5 * cap_non):
                mode = "cap"
            else:
                mode = "lower"
        return mode, top_cap, (lc_all, lc_init, lc_non, cap_all, cap_init, cap_non, r)

    case_info = {k: decide_case(k) for k in cand}

    # --- typo checks on new (non validated) candidates
    strip_index: dict[str, str] = {}
    for w in forms:
        if "'" in w:
            continue
        s = strip_accents(w)
        cur = strip_index.get(s)
        if cur is None or W.get(w, 0) > W.get(cur, 0):
            strip_index[s] = w

    for k in pending:
        mode, top_cap, st = case_info[k]
        r = st[6]
        is_name = mode == "cap"
        v = strip_index.get(strip_accents(k))
        if v is not None and v != k and W.get(v, 0) >= 0.05 * W[k] and not (
                is_name and r >= 0.9 and W[k] > 2 * W.get(v, 0)):
            reject("accent-stripped", k)
            continue
        if not is_name and lang.code in ("fr", "en"):
            miss = False
            if lang.code == "fr":
                for p in _ELISION_PREFIXES:
                    if k.startswith(p) and len(k) - len(p) >= 2:
                        rest = k[len(p):]
                        if rest in forms and rest not in rules.single_letters:
                            miss = True
                            break
            else:
                miss = _english_missing_apostrophe(k, forms)
            if miss or k in rules.apostrophe_free:
                reject("missing-apostrophe", k)
                continue
        parts = k.split("-")
        if lang.code == "en":  # co-founder, self-defense, sci-fi: only the last part has to be a known word
            hyphen_ok = rules.part_validated(parts[-1]) or parts[-1] in slang
        else:
            hyphen_ok = all(rules.part_validated(p) or p in slang for p in parts)
        if "-" in k and not is_name and not hyphen_ok:
            reject("hyphen-part-unknown", k)
            continue
        if en_all:
            # very common English words are rejected even when capitalised ("You", "Little", "King")
            if (en_all.get(k, 99) <= 10) if is_name else (k in en_all):
                reject("english-word", k)
                continue
        if not is_name:
            # a rare near-duplicate of a much more frequent validated word is a typo ("mourrir")
            alpha = _ALPHABET_FR if lang.code == "fr" else _ALPHABET_EN
            near = next((v for v in edit1_neighbours(k, alpha)
                         if v != k and v in forms and W.get(v, 0) >= C.NEAR_TYPO_RATIO * W[k]), None)
            if near is not None:
                reject("near-typo", k)
                continue
        accepted[k] = "N"
    # accent-less variants of another accepted new word (Francois / François)
    groups: dict[str, list[str]] = defaultdict(list)
    for k, why in accepted.items():
        if why != "L":
            groups[strip_accents(k)].append(k)
    for s, ks in groups.items():
        if len(ks) < 2:
            continue
        accented = [k for k in ks if _HAS_ACCENT.search(k)]
        plain = [k for k in ks if not _HAS_ACCENT.search(k)]
        for p in plain:
            if any(W[a] >= 0.3 * W[p] for a in accented):
                del accepted[p]
                reject("accent-stripped", p)

    # --- build entries
    entries: list[Entry] = []
    cases: dict[str, CaseEntry] = {}
    N_w = max(total_tokens, 1)
    for k, why in accepted.items():
        mode, top_cap, st = case_info[k]
        lc_all, lc_init, lc_non, cap_all, cap_init, cap_non, r = st
        total_non = lc_non + cap_non
        forms_kept: dict[str, int] = {}
        if mode == "both":
            cap_share = cap_non / total_non if total_non else 0.5
            forms_kept[k] = lc_all + int(round(cap_init * (1 - cap_share)))
            forms_kept[top_cap] = cap_non + int(round(cap_init * cap_share))
            cases[k] = CaseEntry(k, top_cap, top_cap if cap_share >= 0.5 else k)
        elif mode == "cap":
            forms_kept[top_cap] = lc_all + cap_all
            cases[k] = CaseEntry(None, top_cap, top_cap)
        else:
            forms_kept[k] = lc_all + cap_all
            cases[k] = CaseEntry(k, None, k)
        f_lex = forms.get(k, 0.0)
        pseudo = max(1, int(round(f_lex * N_w / 1e6 * 0.05))) if why == "L" else 0
        floor = 200 if (k in slang or k in proper) and why != "L" else 0
        for word, cnt in forms_kept.items():
            cnt = max(cnt, pseudo, floor, 1)
            flags = ""
            if why == "L":
                flags += "L"
            if any(ch.isupper() for ch in word):
                flags += "P"
            if k in vulgar_words or (why == "L" and (lex.lemmas.get(k, set()) & vulgar_lemmas)):
                flags += "X"
            if why == "S" or (why == "N" and not any(ch.isupper() for ch in word)):
                flags += "S"
            entries.append(Entry(word, cnt, flags, k))
    entries.sort(key=lambda e: (-e.count, e.word))
    return VocabResult(entries, cases, dict(rejected), total_tokens)
