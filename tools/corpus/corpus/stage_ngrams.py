"""Stage 3: bigram / trigram counting restricted to the vocabulary.

Map phase: every worker reads token-run files (stage 1), maps each token to a vocabulary id
(0 = "<s>"), and appends the packed n-gram keys to one of ``P`` partition files (hash partitioning), so
that all the occurrences of an n-gram end up in the same partition.
Reduce phase: each partition is counted exactly in memory (``Counter`` of packed ints), filtered
(count >= min) and written back. The final selection keeps the most frequent n-grams.

Packing: id < 2**20; bigram = id1 << 20 | id2; trigram = id1 << 40 | id2 << 20 | id3.
Context is broken by any out-of-vocabulary token (no n-gram spans it).
"""
from __future__ import annotations

import multiprocessing as mp
import os
import shutil
import time
from array import array
from collections import Counter
from pathlib import Path

from . import config as C
from .tokenizer import SENTENCE_START
from .vocab import CaseEntry

P = 128
_G: dict = {}


def build_resolver(cases: dict[str, CaseEntry], word_ids: dict[str, int]):
    """Returns (mid, init, slow): dicts surface -> id for non-initial / sentence-initial positions, and the
    ``cases`` table keyed by lower-case key for the slow path."""
    mid: dict[str, int] = {}
    init: dict[str, int] = {}
    table: dict[str, tuple[int, int, int]] = {}
    for k, ce in cases.items():
        lid = word_ids[ce.lower] if ce.lower is not None else -1
        cid = word_ids[ce.cap] if ce.cap is not None else -1
        iid = word_ids[ce.initial]
        table[k] = (lid, cid, iid)
        base = lid if lid >= 0 else cid
        mid[k] = base
        init[k] = base
        if k:
            title = k[0].upper() + k[1:]
            mid.setdefault(title, cid if cid >= 0 else lid)
            init.setdefault(title, iid)
        if ce.cap is not None:
            mid[ce.cap] = cid
            init[ce.cap] = cid
    return mid, init, table


def _resolve_slow(tok: str, initial: bool, table) -> int:
    k = tok.lower()
    e = table.get(k)
    if e is None:
        return -1
    lid, cid, iid = e
    if tok == k:
        return lid if lid >= 0 else cid
    if initial:
        return iid
    return cid if cid >= 0 else lid


def _init_worker(mid, init, table, out_dir):
    _G["mid"], _G["init"], _G["table"], _G["out"] = mid, init, table, out_dir
    wid = mp.current_process()._identity[0]
    _G["bi"] = [open(os.path.join(out_dir, f"bi_{p:03d}_w{wid}.bin"), "ab") for p in range(P)]
    _G["tri"] = [open(os.path.join(out_dir, f"tri_{p:03d}_w{wid}.bin"), "ab") for p in range(P)]


def _map_file(args):
    path, repeat = args
    mid, init, table = _G["mid"], _G["init"], _G["table"]
    bi_bufs = [array("Q") for _ in range(P)]
    tri_bufs = [array("Q") for _ in range(P)]
    n_bi = n_tri = n_tok = 0
    with open(path, encoding="utf-8") as f:
        for line in f:
            toks = line.split()
            if not toks:
                continue
            ids = []
            i0 = 0
            if toks[0] == SENTENCE_START:
                ids.append(0)
                i0 = 1
                first_initial = True
            else:
                first_initial = False
            for j in range(i0, len(toks)):
                t = toks[j]
                if j == i0 and first_initial:
                    r = init.get(t)
                    if r is None:
                        r = _resolve_slow(t, True, table)
                else:
                    r = mid.get(t)
                    if r is None:
                        r = _resolve_slow(t, False, table)
                ids.append(r)
            n_tok += len(ids)
            # maximal runs of in-vocabulary ids: n-grams never span an out-of-vocabulary token
            run_start = 0
            L = len(ids)
            for i in range(L + 1):
                if i == L or ids[i] < 0:
                    for m in range(run_start + 1, i):
                        a = ids[m - 1]
                        b = ids[m]
                        bk = a << 20 | b
                        bi_bufs[(a * 31 + b) & 127].append(bk)
                        n_bi += 1
                        if m + 1 < i:
                            c = ids[m + 1]
                            tri_bufs[(a * 31 + b * 17 + c) & 127].append(bk << 20 | c)
                            n_tri += 1
                    run_start = i + 1
    for p in range(P):
        for _ in range(repeat):
            if bi_bufs[p]:
                bi_bufs[p].tofile(_G["bi"][p])
            if tri_bufs[p]:
                tri_bufs[p].tofile(_G["tri"][p])
    for fh in _G["bi"] + _G["tri"]:
        fh.flush()
    return n_tok, n_bi * repeat, n_tri * repeat


def _reduce_partition(args):
    kind, p, out_dir, min_count = args
    c: Counter = Counter()
    for fn in sorted(Path(out_dir).glob(f"{kind}_{p:03d}_w*.bin")):
        a = array("Q")
        a.frombytes(fn.read_bytes())
        c.update(a)
    out = array("Q")
    hist: Counter = Counter()
    for key, n in c.items():
        if n >= min_count:
            out.append(key)
            out.append(n)
            hist[n] += 1
    with open(Path(out_dir) / f"{kind}_{p:03d}.red", "wb") as f:
        out.tofile(f)
    return kind, p, hist, len(c)


def run(lang: C.Language, cases, word_ids, id_words, source_dirs, weights, out_dir: Path,
        max_bigrams: int, max_trigrams: int, min_count: int):
    """Returns (bigram_rows, trigram_rows, stats); rows are (count, words tuple) sorted by count desc."""
    t0 = time.time()
    tmp = C.work_root() / lang.code / "ngrams"
    if tmp.exists():
        shutil.rmtree(tmp)
    tmp.mkdir(parents=True)
    mid, init, table = build_resolver(cases, word_ids)
    files = []
    for wd, w in zip(source_dirs, weights):
        for fn in sorted((wd / "tok").glob("*.tok")):
            files.append((str(fn), w))
    print(f"[ngrams] map: {len(files)} files, {P} partitions", flush=True)
    tot = [0, 0, 0]
    with mp.Pool(C.WORKERS, initializer=_init_worker, initargs=(mid, init, table, str(tmp))) as pool:
        for i, (a, b, c) in enumerate(pool.imap_unordered(_map_file, files)):
            tot[0] += a
            tot[1] += b
            tot[2] += c
            if i % 20 == 0:
                print(f"[ngrams] map {i + 1}/{len(files)} {time.time() - t0:.0f}s", flush=True)
    print(f"[ngrams] map done in {time.time() - t0:.0f}s: {tot[0]:,} ids, {tot[1]:,} bigram, {tot[2]:,} trigram "
          f"occurrences", flush=True)
    jobs = [(k, p, str(tmp), min_count) for k in ("bi", "tri") for p in range(P)]
    hists = {"bi": Counter(), "tri": Counter()}
    distinct = {"bi": 0, "tri": 0}
    with mp.Pool(C.WORKERS) as pool:
        for kind, p, hist, nd in pool.imap_unordered(_reduce_partition, jobs):
            hists[kind].update(hist)
            distinct[kind] += nd
            for fn in tmp.glob(f"{kind}_{p:03d}_w*.bin"):
                fn.unlink()
    print(f"[ngrams] reduce done in {time.time() - t0:.0f}s; distinct bi={distinct['bi']:,} tri={distinct['tri']:,}",
          flush=True)

    def threshold(hist: Counter, limit: int) -> int:
        cum = 0
        t = None
        for n in sorted(hist, reverse=True):
            if cum + hist[n] > limit:
                break
            cum += hist[n]
            t = n
        return t if t is not None else max(hist) if hist else min_count

    results = {}
    for kind, limit, nwords in (("bi", max_bigrams, 2), ("tri", max_trigrams, 3)):
        thr = threshold(hists[kind], limit)
        rows = []
        mask = (1 << 20) - 1
        for p in range(P):
            a = array("Q")
            with open(tmp / f"{kind}_{p:03d}.red", "rb") as f:
                a.frombytes(f.read())
            for i in range(0, len(a), 2):
                n = a[i + 1]
                if n >= thr:
                    key = a[i]
                    if nwords == 2:
                        w = (id_words[key >> 20], id_words[key & mask])
                    else:
                        w = (id_words[key >> 40], id_words[(key >> 20) & mask], id_words[key & mask])
                    rows.append((n, w))
        rows.sort(key=lambda r: (-r[0], r[1]))
        results[kind] = (rows, thr)
        print(f"[ngrams] {kind}: threshold {thr}, {len(rows):,} rows", flush=True)
    shutil.rmtree(tmp, ignore_errors=True)
    stats = {
        "id_tokens": tot[0], "bigram_occurrences": tot[1], "trigram_occurrences": tot[2],
        "distinct_bigrams": distinct["bi"], "distinct_trigrams": distinct["tri"],
        "bigram_count_threshold": results["bi"][1], "trigram_count_threshold": results["tri"][1],
        "seconds": round(time.time() - t0, 1),
    }
    return results["bi"][0], results["tri"][0], stats
