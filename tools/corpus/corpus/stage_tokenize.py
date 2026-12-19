"""Stage 1: cleans and tokenises one source; counts surface-form unigrams.

Outputs, in ``<build-data>/work/<lang>/<source>/``:
  tok/NNNNN.tok   one token run (segment) per line, tokens separated by one space ("<s>" first if the
                  run starts a sentence). Held-out sentences are excluded.
  uni.tsv         surface_token <TAB> count <TAB> count_sentence_initial
  test_candidates.txt   held-out clean sentences usable as benchmark sentences
  stats.json, DONE
"""
from __future__ import annotations

import json
import multiprocessing as mp
import time
from collections import Counter
from itertools import islice
from pathlib import Path

from . import config as C
from . import cleaning, download
from .tokenizer import SENTENCE_START, segments

_STATE: dict = {}


def work_dir(lang: C.Language, src: C.Source) -> Path:
    return C.work_root() / lang.code / src.name


def _process_chunk(args):
    idx, lines, out_dir, fmt = args
    clean = cleaning.clean_subtitle_line if fmt == "opensubtitles" else cleaning.clean_written_line
    tatoeba = fmt == "tatoeba"
    all_c: Counter = Counter()
    init_c: Counter = Counter()
    n_clean = n_held = n_tok = 0
    tests: list[str] = []
    out = []
    for line in lines:
        s = clean(line)
        if s is None:
            continue
        if tatoeba and cleaning.has_tatoeba_recurring_name(s):
            continue
        if cleaning.is_heldout(s):
            n_held += 1
            if cleaning.is_test_candidate(s):
                tests.append(s)
            continue
        n_clean += 1
        init_toks = []
        for seg in segments(s):
            if seg[0] == SENTENCE_START:
                if len(seg) < 2:
                    continue
                init_toks.append(seg[1])
                toks = seg[1:]
            else:
                toks = seg
            all_c.update(toks)
            n_tok += len(toks)
            out.append(" ".join(seg))
        init_c.update(init_toks)
    path = Path(out_dir) / f"{idx:05d}.tok"
    tmp = path.with_suffix(".tmp")
    tmp.write_text("\n".join(out) + ("\n" if out else ""), encoding="utf-8")
    tmp.rename(path)
    return len(lines), n_clean, n_held, n_tok, all_c, init_c, tests


def _chunks(it, size):
    it = iter(it)
    while True:
        chunk = list(islice(it, size))
        if not chunk:
            return
        yield chunk


def run(lang: C.Language, src: C.Source, limit_lines: int | None = None, force: bool = False) -> Path:
    wd = work_dir(lang, src)
    if (wd / "DONE").exists() and not force:
        print(f"[tokenize] {lang.code}/{src.name}: already done", flush=True)
        return wd
    t0 = time.time()
    if wd.exists():
        for p in (wd / "tok").glob("*") if (wd / "tok").exists() else []:
            p.unlink()
    (wd / "tok").mkdir(parents=True, exist_ok=True)
    lines = download.iter_source_lines(lang, src)
    if limit_lines:
        lines = islice(lines, limit_lines)
    all_c: Counter = Counter()
    init_c: Counter = Counter()
    tests: list[str] = []
    n_in = n_clean = n_held = n_tok = 0
    jobs = ((i, c, str(wd / "tok"), src.fmt) for i, c in enumerate(_chunks(lines, C.CHUNK_LINES)))
    with mp.Pool(C.WORKERS) as pool:
        for r in pool.imap(_process_chunk, jobs):
            a, b, c, d, ac, ic, t = r
            n_in += a
            n_clean += b
            n_held += c
            n_tok += d
            all_c.update(ac)
            init_c.update(ic)
            tests.extend(t)
            print(f"[tokenize] {lang.code}/{src.name}: {n_in:,} lines, {n_tok:,} tokens, "
                  f"{len(all_c):,} types, {time.time() - t0:.0f}s", flush=True)
            if len(all_c) > 12_000_000:  # safety valve: drop singletons
                for k in [k for k, v in all_c.items() if v == 1]:
                    del all_c[k]
    tmp = wd / "uni.tsv.tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        for tok, n in all_c.most_common():
            f.write(f"{tok}\t{n}\t{init_c.get(tok, 0)}\n")
    tmp.rename(wd / "uni.tsv")
    (wd / "test_candidates.txt").write_text("\n".join(tests) + "\n", encoding="utf-8")
    stats = {
        "source": src.name, "kind": src.kind, "weight": src.weight, "keep_every": src.keep_every,
        "lines_read": n_in, "lines_kept": n_clean, "lines_heldout": n_held, "tokens": n_tok,
        "types": len(all_c), "test_candidates": len(tests), "seconds": round(time.time() - t0, 1),
    }
    (wd / "stats.json").write_text(json.dumps(stats, indent=1), encoding="utf-8")
    (wd / "DONE").write_text("ok\n")
    print(f"[tokenize] {lang.code}/{src.name}: done {stats}", flush=True)
    return wd


def load_unigrams(wd: Path):
    """Returns (all_counts, init_counts) dicts of a source."""
    all_c, init_c = {}, {}
    with open(wd / "uni.tsv", encoding="utf-8") as f:
        for line in f:
            t, n, i = line.rstrip("\n").split("\t")
            all_c[t] = int(n)
            if i != "0":
                init_c[t] = int(i)
    return all_c, init_c
