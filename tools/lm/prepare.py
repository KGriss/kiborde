"""Encodes the tokenised corpus into id streams for the neural language model.

Input: the tokenised training corpora of tools/corpus (build-data/work/<lang>/<source>/tok/*.tok,
one context segment per line, "<s>" first when the segment starts a sentence; held-out benchmark
sentences are already excluded) and the vocabulary build-data/out/<lang>/unigrams.tsv.

Output (build-data/lm/<out>/, <out> = --out or <lang>):
  vocab.txt          one token per line, line k = id k (see model.SPECIALS)
  train.u16 / valid.u16   uint16 id streams; every segment starts with <s> or <c>
  train.msg.i64 / valid.msg.i64   sorted stream offsets where a new message starts (see below)
  prepare.json       counts

Messages: the keyboard keeps the context across commas and sentences of the text being written,
so the network learns across segment boundaries too, but only between segments that really follow
each other. Consecutive lines of the subtitles are lines of the same film (sampled one in three):
a whole file is one message. The other corpora are lists of unrelated sentences: each sentence
(a "<s>" line and its following clause lines) is a message of its own. train.py masks the targets
whose context would reach back into a previous message.

Token mapping mirrors the engine (Vocabulary.resolveToken): exact canonical form, else the lower-case
form ("Je" at a sentence start -> "je"), else <unk>.

Usage: tools/lm/.venv/bin/python tools/lm/prepare.py --lang fr [--vocab 32000] [--out fr-msg]
"""

import argparse
import json
import os
import zlib
from multiprocessing import Pool
from pathlib import Path

import numpy as np

from model import BOS, CLAUSE, SPECIALS, UNK

ROOT = Path(__file__).resolve().parents[2]
DATA = Path(os.environ.get("KIBORDE_BUILD_DATA", ROOT / "build-data"))

_index: dict[str, int] = {}


def _init(index):
    global _index
    _index = index


# Sources whose consecutive lines follow each other (same film): one message per file.
CONTINUOUS_SOURCES = {"opensubtitles"}


def encode_file(path: str) -> tuple[str, np.ndarray, np.ndarray]:
    """Ids of one tokenised file, and the offsets (in the file's ids) where a message starts."""
    out = []
    append = out.append
    index = _index
    continuous = Path(path).parent.parent.name in CONTINUOUS_SOURCES
    messages = [0]
    with open(path, encoding="utf-8") as f:
        for line in f:
            toks = line.split()
            if not toks:
                continue
            if toks[0] == "<s>":
                if not continuous and out:
                    messages.append(len(out))
                append(BOS)
                toks = toks[1:]
            else:
                append(CLAUSE)
            for t in toks:
                i = index.get(t)
                if i is None:
                    i = index.get(t.lower(), UNK)
                append(i)
    return path, np.asarray(out, dtype=np.uint16), np.asarray(messages if out else [], dtype=np.int64)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", default="fr")
    ap.add_argument("--vocab", type=int, default=32000)
    ap.add_argument("--workers", type=int, default=6)
    ap.add_argument("--out", default=None, help="output folder name under build-data/lm (default: the language)")
    ap.add_argument("--valid-every", type=int, default=97, help="1 file in N (by CRC32 of its path) goes to validation")
    args = ap.parse_args()

    words = []
    with open(DATA / "out" / args.lang / "unigrams.tsv", encoding="utf-8") as f:
        for line in f:
            words.append(line.split("\t", 1)[0])
            if len(words) + len(SPECIALS) >= args.vocab:
                break
    vocab = SPECIALS + words
    assert len(vocab) < 65536
    index = {w: i for i, w in enumerate(vocab)}
    out_dir = DATA / "lm" / (args.out or args.lang)
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "vocab.txt").write_text("\n".join(vocab) + "\n", encoding="utf-8")

    files = sorted(str(p) for p in (DATA / "work" / args.lang).glob("*/tok/*.tok"))
    is_valid = {p: zlib.crc32(Path(p).relative_to(DATA).as_posix().encode()) % args.valid_every == 0 for p in files}
    counts = {"train": 0, "valid": 0, "unk": 0, "segments": 0, "train_messages": 0, "valid_messages": 0}
    sinks = {name: open(out_dir / f"{name}.u16.tmp", "wb") for name in ("train", "valid")}
    msg_sinks = {name: open(out_dir / f"{name}.msg.i64.tmp", "wb") for name in ("train", "valid")}
    with Pool(args.workers, initializer=_init, initargs=(index,)) as pool:
        for path, ids, messages in pool.imap_unordered(encode_file, files, chunksize=2):
            name = "valid" if is_valid[path] else "train"
            ids.tofile(sinks[name])
            (messages + counts[name]).astype("<i8").tofile(msg_sinks[name])
            counts[name + "_messages"] += int(messages.size)
            counts[name] += int(ids.size)
            counts["unk"] += int((ids == UNK).sum())
            counts["segments"] += int(((ids == BOS) | (ids == CLAUSE)).sum())
    for name, f in sinks.items():
        f.close()
        msg_sinks[name].close()
        os.replace(out_dir / f"{name}.u16.tmp", out_dir / f"{name}.u16")
        os.replace(out_dir / f"{name}.msg.i64.tmp", out_dir / f"{name}.msg.i64")
    counts["vocab"] = len(vocab)
    counts["files"] = len(files)
    (out_dir / "prepare.json").write_text(json.dumps(counts, indent=1))
    print(json.dumps(counts))


if __name__ == "__main__":
    main()
