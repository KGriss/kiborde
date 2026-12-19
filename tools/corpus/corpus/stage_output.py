"""Stage 4: writes the final files (atomically) and the statistics."""
from __future__ import annotations

import json
import os
import random
import shutil
import time
from pathlib import Path

from . import config as C
from . import stage_tokenize
from .tokenizer import SENTENCE_START, segments
from .vocab import VocabResult


def is_correctly_spelled(sentence: str, known_keys: set[str]) -> bool:
    """Heuristic used to keep misspelled sentences (OCR / typos of the subtitles) out of the benchmark:
    every token must be in the vocabulary, except capitalised tokens in a non-initial position (names)."""
    for seg in segments(sentence):
        initial = seg[0] == SENTENCE_START
        for i, t in enumerate(seg):
            if t == SENTENCE_START:
                continue
            if t.lower() in known_keys:
                continue
            if i > (1 if initial else 0) and t[:1].isupper() and len(t) > 1:
                continue
            return False
    return True


def select_test_sentences(lang: C.Language, known_keys: set[str], seed: int = 20240607) -> tuple[list[str], dict]:
    """Samples the benchmark sentences from the held-out candidates of every source."""
    rnd = random.Random(seed)
    quotas = {**lang.n_test_conv, **lang.n_test_written}
    pools: dict[str, list[str]] = {}
    for src in lang.sources:
        path = stage_tokenize.work_dir(lang, src) / "test_candidates.txt"
        lines = [l for l in path.read_text(encoding="utf-8").split("\n") if l]
        # sorted for determinism, deduplicated, spelling-checked
        pools[src.name] = sorted({l for l in lines if is_correctly_spelled(l, known_keys)})
    chosen: list[str] = []
    seen: set[str] = set()
    per_source: dict[str, int] = {}
    deficit = 0
    for name, quota in quotas.items():
        pool = pools.get(name, [])
        rnd.shuffle(pool)
        take = [s for s in pool if s not in seen][:quota]
        deficit += quota - len(take)
        per_source[name] = len(take)
        chosen += take
        seen.update(take)
    if deficit:  # a source has too few candidates: complete with the others
        rest = [s for n in quotas for s in pools.get(n, []) if s not in seen]
        rnd.shuffle(rest)
        extra = rest[:deficit]
        chosen += extra
        seen.update(extra)
    rnd.shuffle(chosen)
    return chosen, per_source


def coverage(sentences: list[str], known_keys: set[str]) -> dict:
    tokens = hits = 0
    for s in sentences:
        for seg in segments(s):
            for t in seg:
                if t == SENTENCE_START:
                    continue
                tokens += 1
                if t.lower() in known_keys:
                    hits += 1
    return {"tokens": tokens, "in_vocabulary": hits, "percent": round(100.0 * hits / max(tokens, 1), 3)}


def write_all(lang: C.Language, vocab: VocabResult, bigrams, trigrams, ngram_stats: dict,
              timings: dict, out_dir: Path) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    tmp = out_dir / f".tmp-{os.getpid()}"
    if tmp.exists():
        shutil.rmtree(tmp)
    tmp.mkdir()

    with open(tmp / "unigrams.tsv", "w", encoding="utf-8", newline="\n") as f:
        for e in vocab.entries:
            f.write(f"{e.word}\t{e.count}\t{e.flags or '-'}\n")
    with open(tmp / "bigrams.tsv", "w", encoding="utf-8", newline="\n") as f:
        for n, (a, b) in bigrams:
            f.write(f"{a}\t{b}\t{n}\n")
    with open(tmp / "trigrams.tsv", "w", encoding="utf-8", newline="\n") as f:
        for n, (a, b, c) in trigrams:
            f.write(f"{a}\t{b}\t{c}\t{n}\n")
    known_keys = set(vocab.cases)
    tests, per_source = select_test_sentences(lang, known_keys)
    with open(tmp / "test_sentences.txt", "w", encoding="utf-8", newline="\n") as f:
        for s in tests:
            f.write(s + "\n")

    flag_counts: dict[str, int] = {}
    for e in vocab.entries:
        for ch in (e.flags or "-"):
            flag_counts[ch] = flag_counts.get(ch, 0) + 1
    src_stats = {}
    for src in lang.sources:
        p = stage_tokenize.work_dir(lang, src) / "stats.json"
        src_stats[src.name] = json.loads(p.read_text())
    stats = {
        "language": lang.code,
        "sources": src_stats,
        "weighted_tokens": vocab.total_tokens,
        "vocabulary": {"entries": len(vocab.entries), "by_flag": flag_counts,
                       "with_corpus_support": sum(1 for e in vocab.entries if e.count > 1)},
        "rejected_candidates": {k: len(v) for k, v in vocab.rejected.items()},
        "bigrams": {"lines": len(bigrams), "min_count": bigrams[-1][0] if bigrams else None,
                    "max_count": bigrams[0][0] if bigrams else None},
        "trigrams": {"lines": len(trigrams), "min_count": trigrams[-1][0] if trigrams else None,
                     "max_count": trigrams[0][0] if trigrams else None},
        "ngram_counting": ngram_stats,
        "test_sentences": {"lines": len(tests), "per_source": per_source,
                           "coverage": coverage(tests, known_keys)},
        "timings_seconds": timings,
        "generated_at": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
    }
    (tmp / "stats.json").write_text(json.dumps(stats, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")

    for name in ("unigrams.tsv", "bigrams.tsv", "trigrams.tsv", "test_sentences.txt", "stats.json"):
        os.replace(tmp / name, out_dir / name)
    shutil.rmtree(tmp, ignore_errors=True)
    (out_dir / "DONE").write_text(time.strftime("%Y-%m-%dT%H:%M:%S%z") + "\n")
    return stats
