#!/usr/bin/env python3
"""Conversational benchmark sets, sampled from the held-out subtitle lines.

    python3 tools/corpus/conversation_bench.py --lang fr

Input: ``build-data/work/<lang>/opensubtitles/test_candidates.txt``, the subtitle lines held out of
every count and of the neural model's training (CRC32 rule of ``cleaning.is_heldout``), and the
general benchmark ``build-data/out/<lang>/test_sentences.txt`` (excluded here, so the sets are
disjoint). A line is one subtitle: often several sentences and commas, like a short message.

Output (``build-data/bench/<lang>/``):
  conversation.txt   --n lines (default 3000), the conversational benchmark of ``:engine:benchmark``
  messages.txt       --messages short messages of 2 to 3 consecutive subtitle sentences (see below)
  user_pool.txt      every other usable line, for the simulated-user benchmark (repeated phrases)
  bench.json         counts and the overlap check

The held-out lines are single sentences (the subtitles are split into sentences upstream), so they
cannot show what the context of a previous sentence brings. messages.txt fills that gap with runs
of consecutive lines (one in three of the film, as sampled upstream) of the subtitle files that
the neural model keeps for validation (tools/lm/prepare.py, never trained on), rebuilt as text
(a clause break becomes ", ", a sentence ends with "."). Caveat: those files were counted in the
n-gram tables (counts are thresholded, so one occurrence weighs little).

Overlap check: every token run (``segments``) of at least --min-overlap-words words of a chosen line
is looked up among the token runs of all the training corpora (``work/<lang>/*/tok/*.tok``); lines
with a match (the same sentence typed in another film, a near-duplicate) are dropped.
"""
from __future__ import annotations

import argparse
import json
import random
import sys
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from corpus import config as C  # noqa: E402
from corpus.stage_output import is_correctly_spelled  # noqa: E402
from corpus.tokenizer import SENTENCE_START, segments  # noqa: E402


def runs(line: str, min_words: int) -> list[str]:
    """Token runs of a line as they appear in the .tok files, the long enough ones only."""
    out = []
    for seg in segments(line):
        words = [t for t in seg if t != SENTENCE_START]
        if len(words) >= min_words:
            out.append(" ".join(seg))
    return out


# A run that ends with one of these was cut by a number or an unknown token ("que 6 mois"), not by
# a comma: such messages would not be typed that way.
DANGLING = set("le la les l' de d' du des un une à au aux que qu' en et ou pour par sur sous dans avec sans "
               "ce cet cette ces mon ma mes ton ta tes son sa ses notre nos votre vos leur leurs "
               "je j' tu il elle on nous vous ils elles me m' te t' se s' ne n' y c' très plus".split())


def tok_text(run: list[str]) -> str:
    """Text of a token run: elisions glued to the next word."""
    out = ""
    for t in run:
        out += t if (not out or out.endswith("'")) else " " + t
    return out


def validation_messages(work: Path, data: Path, valid_every: int, rnd: random.Random, known: set[str]) -> list[str]:
    """Messages of 2-3 consecutive sentences from the neural model's validation subtitle files."""
    files = [p for p in sorted((work / "opensubtitles" / "tok").glob("*.tok"))
             if zlib.crc32(p.relative_to(data).as_posix().encode()) % valid_every == 0]
    messages = []
    for path in files:
        sentences: list[list[list[str]]] = []
        for line in path.read_text(encoding="utf-8").split("\n"):
            toks = line.split()
            if not toks:
                continue
            if toks[0] == SENTENCE_START:
                sentences.append([toks[1:]])
            elif sentences:
                sentences[-1].append(toks)
        i = 0
        while i + 1 < len(sentences):
            k = rnd.choice((2, 2, 3))
            group = sentences[i:i + k]
            i += k
            text = " ".join(", ".join(tok_text(r) for r in sent) + "." for sent in group)
            words = text.split()
            if len(group) < 2 or not 6 <= len(words) <= 40 or not text[0].isupper():
                continue
            if any(len([t for r in sent for t in r]) < 2 for sent in group):
                continue
            if any(r[-1].lower() in DANGLING for sent in group for r in sent):
                continue
            if is_correctly_spelled(text, known):
                messages.append(text)
    return messages


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--lang", default="fr")
    ap.add_argument("--n", type=int, default=3000)
    ap.add_argument("--seed", type=int, default=20261220)
    ap.add_argument("--messages", type=int, default=1000)
    ap.add_argument("--valid-every", type=int, default=97, help="same as tools/lm/prepare.py")
    ap.add_argument("--min-overlap-words", type=int, default=4)
    args = ap.parse_args(argv)

    work = C.work_root() / args.lang
    out_dir = C.BUILD_DATA / "bench" / args.lang
    known = set()
    with open(C.out_root() / args.lang / "unigrams.tsv", encoding="utf-8") as f:
        for line in f:
            known.add(line.split("\t", 1)[0].lower())
    general = set((C.out_root() / args.lang / "test_sentences.txt").read_text(encoding="utf-8").split("\n"))
    lines = (work / "opensubtitles" / "test_candidates.txt").read_text(encoding="utf-8").split("\n")
    pool = sorted({l for l in lines if l and l not in general and is_correctly_spelled(l, known)})

    rnd = random.Random(args.seed)
    msg_pool = validation_messages(work, C.BUILD_DATA, args.valid_every, rnd, known)

    # Overlap with the training corpora (the validation files excepted: they are the source).
    wanted: dict[str, list[str]] = {}
    for l in pool + msg_pool:
        for r in runs(l, args.min_overlap_words):
            wanted.setdefault(r, []).append(l)
    overlapping: set[str] = set()
    scanned = 0
    for tok in sorted(work.glob("*/tok/*.tok")):
        if zlib.crc32(tok.relative_to(C.BUILD_DATA).as_posix().encode()) % args.valid_every == 0:
            continue
        with open(tok, encoding="utf-8") as f:
            for line in f:
                scanned += 1
                hit = wanted.get(line.rstrip("\n"))
                if hit:
                    overlapping.update(hit)
    clean = [l for l in pool if l not in overlapping]
    msg_clean = [m for m in msg_pool if m not in overlapping and runs(m, args.min_overlap_words)]
    rnd.shuffle(clean)
    rnd.shuffle(msg_clean)
    messages = msg_clean[: args.messages]
    chosen, rest = clean[: args.n], clean[args.n:]

    def multi(l):
        return sum(1 for s in segments(l) if s[0] == SENTENCE_START) > 1

    def clauses(l):
        return any(s[0] != SENTENCE_START for s in segments(l))

    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "conversation.txt").write_text("\n".join(chosen) + "\n", encoding="utf-8")
    (out_dir / "messages.txt").write_text("\n".join(messages) + "\n", encoding="utf-8")
    (out_dir / "user_pool.txt").write_text("\n".join(rest) + "\n", encoding="utf-8")
    stats = {
        "candidates": len(lines), "usable": len(pool), "overlapping_training": len(pool) - len(clean),
        "training_runs_scanned": scanned, "min_overlap_words": args.min_overlap_words,
        "conversation": len(chosen), "conversation_multi_sentence": sum(map(multi, chosen)),
        "conversation_with_clause_break": sum(map(clauses, chosen)), "user_pool": len(rest),
        "message_candidates": len(msg_pool), "messages_overlapping_training": len(msg_pool) - len(msg_clean),
        "messages": len(messages),
    }
    (out_dir / "bench.json").write_text(json.dumps(stats, indent=1), encoding="utf-8")
    print(json.dumps(stats))
    return 0


if __name__ == "__main__":
    sys.exit(main())
