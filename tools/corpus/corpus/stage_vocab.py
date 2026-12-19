"""Glue for stage 2: loads the stage-1 counters and the curated lists, runs the vocabulary selection."""
from __future__ import annotations

from . import config as C
from . import stage_tokenize
from .lexicon import Lexicon, load_scowl_sizes, load_wordlist, scowl_path
from .vocab import Rules, VocabResult, build_vocab


def curated_lists(lang: C.Language) -> dict:
    d = C.DATA_DIR / lang.code
    vulgar = load_wordlist(d / "vulgar.txt")
    return {
        "slang": [w.lower() for w in load_wordlist(d / "slang.txt")],
        "proper": load_wordlist(d / "proper.txt"),
        "blocklist": [w.lower() for w in load_wordlist(d / "blocklist.txt")],
        "vulgar_words": [w for w in vulgar if not w.startswith("lemma:")],
        "vulgar_lemmas": [w[len("lemma:"):] for w in vulgar if w.startswith("lemma:")],
    }


def run(lang: C.Language, lex: Lexicon) -> VocabResult:
    sources = []
    for src in lang.sources:
        all_c, init_c = stage_tokenize.load_unigrams(stage_tokenize.work_dir(lang, src))
        sources.append((src, all_c, init_c))
    sizes = load_scowl_sizes(scowl_path()) if lang.code == "fr" else None
    rules = Rules(lang, lex, sizes)
    return build_vocab(lang, rules, sources, curated_lists(lang))
