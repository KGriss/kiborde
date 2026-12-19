#!/usr/bin/env python3
"""Kiborde corpus pipeline: downloads open corpora and builds unigram / bigram / trigram files.

    python3 tools/corpus/build.py --lang fr

See tools/corpus/README.md. Restartable: finished steps are skipped (use --force* to redo them).
"""
from __future__ import annotations

import argparse
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from corpus import config as C  # noqa: E402
from corpus import lexicon, stage_ngrams, stage_output, stage_tokenize, stage_vocab  # noqa: E402


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--lang", choices=sorted(C.LANGUAGES), required=True)
    ap.add_argument("--limit-lines", type=int, default=None,
                    help="read at most N raw lines per source (quick test run; uses work-sample/ and out-sample/)")
    ap.add_argument("--subs-keep-every", type=int, default=None,
                    help="OpenSubtitles sampling stride (default: 3 for fr, 24 for en)")
    ap.add_argument("--force", action="store_true", help="rebuild vocabulary, n-grams and outputs")
    ap.add_argument("--force-tokenize", action="store_true", help="also redo the tokenisation of every source")
    ap.add_argument("--workers", type=int, default=C.WORKERS)
    args = ap.parse_args(argv)

    lang = C.LANGUAGES[args.lang]
    if args.subs_keep_every:
        lang = C.Language(**{**lang.__dict__, "sources": tuple(
            C.Source(**{**s.__dict__, "keep_every": args.subs_keep_every}) if s.fmt == "opensubtitles" else s
            for s in lang.sources)})
    C.WORKERS = args.workers
    if args.limit_lines:
        C.WORK_NAME, C.OUT_NAME = "work-sample", "out-sample"
    out_dir = C.out_root() / lang.code
    if (out_dir / "DONE").exists() and not (args.force or args.force_tokenize):
        print(f"[build] {out_dir}/DONE exists: nothing to do (use --force to rebuild)")
        return 0

    timings: dict[str, float] = {}
    t0 = time.time()
    for src in lang.sources:
        t = time.time()
        stage_tokenize.run(lang, src, limit_lines=args.limit_lines, force=args.force_tokenize)
        timings[f"tokenize_{src.name}"] = round(time.time() - t, 1)

    t = time.time()
    lex = lexicon.load_lexicon(lang)
    print(f"[build] lexicon {lex.name}: {len(lex.forms):,} forms", flush=True)
    vocab = stage_vocab.run(lang, lex)
    timings["vocabulary"] = round(time.time() - t, 1)
    print(f"[build] vocabulary: {len(vocab.entries):,} entries", flush=True)

    t = time.time()
    word_ids = {"<s>": 0}
    id_words = ["<s>"]
    for e in vocab.entries:
        word_ids[e.word] = len(id_words)
        id_words.append(e.word)
    bigrams, trigrams, ng_stats = stage_ngrams.run(
        lang, vocab.cases, word_ids, id_words,
        [stage_tokenize.work_dir(lang, s) for s in lang.sources], [s.weight for s in lang.sources],
        out_dir, lang.max_bigrams, lang.max_trigrams, lang.min_ngram_count)
    timings["ngrams"] = round(time.time() - t, 1)
    timings["total_before_output"] = round(time.time() - t0, 1)

    stats = stage_output.write_all(lang, vocab, bigrams, trigrams, ng_stats, timings, out_dir)
    print(f"[build] done: {out_dir}", flush=True)
    print(f"[build] vocabulary {stats['vocabulary']['entries']:,}; bigrams {stats['bigrams']['lines']:,}; "
          f"trigrams {stats['trigrams']['lines']:,}; test coverage {stats['test_sentences']['coverage']['percent']}%")
    return 0


if __name__ == "__main__":
    sys.exit(main())
