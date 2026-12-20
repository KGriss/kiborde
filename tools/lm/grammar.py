"""Retroactive grammar classifier: trains and exports the small head the keyboard uses to take a
second look at the previous word once the next one is typed ("je vais mange une" -> "manger",
"il et parti" -> "est", "a la maison" -> "à").

The typed word m defines a confusion set S(m) = {m} + its look-alikes, generated exactly as the
keyboard's Reviser does (accents, French homophone groups, verb endings on the same stem; see
`candidates`). For each candidate c in S(m) the classifier scores

    score(c) = z . E[c] + out_bias[c]          (the frozen neural LM's logit of c given the left context)
             + q . E[c] + cand_bias[c]         (the head: what the right context adds)

where z is the LM's output feature after the words before m, E the LM's (tied) embedding, and
q = W2 relu(W1 [z, E[n1], E[n2] * has_n2, has_n2] + b1) + b2 reads the next word(s) n1 (n2).
The head never sees m itself; the keyboard replaces m by c only when score(c) - score(m) exceeds
a margin, which encodes the prior that the typed word is usually right.

Training: random windows of the corpus are run through the frozen LM (the int8 weights the phone
uses); every word occurrence t with a non-trivial confusion set gives an example where the typed
word is t itself (half the time) or a look-alike m with t in S(m), the label being t.

    .venv/bin/python grammar.py train            # build-data/lm/fr/grammar.pt (+ .log)
    .venv/bin/python grammar.py export --out ../../app/src/main/assets/dict/fr.kgrc

--dir <name> reads the LM (nlm.pt), its vocabulary and id streams from build-data/lm/<name>
(default fr) and writes grammar.pt there. With --messages, examples whose context reaches into a
previous, unrelated message are skipped, as in train.py --messages.
"""

import argparse
import json
import math
import struct
import time
import zlib
from pathlib import Path

import os

import numpy as np
import torch
from torch import nn

from export import _np, _q8_bytes, dequantized_copy, load_checkpoint
from model import BOS, CLAUSE
from train import batch_rows, load_messages, segment_starts

ROOT = Path(__file__).resolve().parents[2]
LM_ROOT = Path(os.environ.get("KIBORDE_BUILD_DATA", ROOT / "build-data")) / "lm"
DATA = LM_ROOT / "fr"
MAGIC = b"KGRC"
VERSION = 1
K = 10  # max confusion-set size (the typed word included)

# --- Confusion sets: mirror of engine/.../correction/Reviser.kt (keep in sync) -------------------
ACCENTS = {b: alts for b, alts in {
    "a": "aàâä", "c": "cç", "e": "eéèêë", "i": "iîï", "o": "oôö", "u": "uùûü", "y": "yÿ",
}.items()}
BASE = {ch: b for b, alts in ACCENTS.items() for ch in alts}
HOMOPHONE_GROUPS = [
    ["et", "est"], ["son", "sont"], ["on", "ont"], ["ce", "se"], ["ces", "ses"], ["mais", "mes"],
    ["peu", "peut", "peux"], ["sa", "ça"], ["leur", "leurs"], ["cet", "cette"],
    ["tout", "tous", "toute", "toutes"], ["quel", "quelle", "quels", "quelles"], ["près", "prêt"],
    ["voir", "voire"], ["quand", "quant"],
]
# Verb-ending family: a word ending in one of these is confused with the same stem + any other
# (infinitive, past participle and its agreements, "-ez", present "-e"); longest endings first.
ENDING_FAMILY = ["ées", "és", "ée", "er", "ez", "é", "e"]
MIN_STEM, MAX_ACCENT_LENGTH, MAX_VARIANTS = 3, 20, 8


def accent_key(w: str) -> str:
    return "".join(BASE.get(c, c) for c in w)


def candidates(vocab: list[str]):
    """S(m) for every id m (a list of id lists, m first)."""
    ids = {w: i for i, w in enumerate(vocab)}
    by_key: dict[str, list[int]] = {}
    for i, w in enumerate(vocab):
        if i > CLAUSE and w == w.lower() and len(w) <= MAX_ACCENT_LENGTH:
            by_key.setdefault(accent_key(w), []).append(i)
    homo = {}
    for g in HOMOPHONE_GROUPS:
        for a in g:
            homo.setdefault(a, [])
            homo[a] += [b for b in g if b != a and b not in homo[a]]

    def endings(w):
        for end in ENDING_FAMILY:
            if w.endswith(end) and len(w) - len(end) >= MIN_STEM:
                stem = w[: len(w) - len(end)]
                return [stem + t for t in ENDING_FAMILY if t != end]
        return []

    sets = []
    for i, w in enumerate(vocab):
        if i <= CLAUSE or w != w.lower() or not any(ch.isalpha() for ch in w):
            sets.append([i]); continue
        s = [i] + [j for j in by_key.get(accent_key(w), []) if j != i][:MAX_VARIANTS]
        for c in homo.get(w, []) + endings(w):
            j = ids.get(c)
            if j is not None and j not in s:
                s.append(j)
        sets.append(s[:K])
    return sets


def lower_ids(vocab):
    """Id of each word's lower-case form (itself when absent), for capitalised segment starts."""
    ids = {w: i for i, w in enumerate(vocab)}
    return np.array([ids.get(w.lower(), i) for i, w in enumerate(vocab)], dtype=np.int64)


def tables(vocab, device):
    """cand[V, K] (-1 padded), inv[V, J]: typed forms m whose set contains t (m != t)."""
    sets = candidates(vocab)
    V = len(vocab)
    cand = np.full((V, K), -1, dtype=np.int64)
    inv_lists = [[] for _ in range(V)]
    for m, s in enumerate(sets):
        cand[m, : len(s)] = s
        for t in s[1:]:
            inv_lists[t].append(m)
    J = max(1, max(len(x) for x in inv_lists))
    inv = np.full((V, J), -1, dtype=np.int64)
    for t, r in enumerate(inv_lists):
        inv[t, : len(r)] = r
    size = (cand >= 0).sum(-1)
    n_inv = (inv >= 0).sum(-1)
    # A position is useful when the set seen by at least one typed form has a choice.
    useful = (size > 1) | (n_inv > 0)
    t = lambda a: torch.from_numpy(a).to(device)
    return t(cand), t(inv), t(n_inv), t(useful), t(lower_ids(vocab))


class Head(nn.Module):
    def __init__(self, emb: int, hidden: int, vocab: int):
        super().__init__()
        self.emb, self.hidden = emb, hidden
        self.l1 = nn.Linear(3 * emb + 1, hidden)
        self.l2 = nn.Linear(hidden, emb)
        self.cand_bias = nn.Parameter(torch.zeros(vocab))
        nn.init.zeros_(self.l2.weight); nn.init.zeros_(self.l2.bias)

    def query(self, z, e1, e2, has2):
        h = torch.relu(self.l1(torch.cat([z, e1, e2 * has2, has2], -1)))
        return self.l2(h)


def examples(lm, x, tabs, rng_t, p_keep=0.5, p_n2=0.5, mask=None):
    """Frozen-LM features and confusion sets for the useful positions of windows x[B, T]
    (mask[B, T - 1]: targets x[:, 1:] still in the row's first message, or None)."""
    cand, inv, n_inv, useful, lower = tabs
    with torch.no_grad():
        z, _ = lm.features(x)
    B, T = x.shape
    i = torch.arange(1, T - 1, device=x.device)
    t, prev, n1 = x[:, i], x[:, i - 1], x[:, i + 1]
    # A capitalised word at a segment start stands for its lower-case form (the keyboard
    # lower-cases the word it revises and restores the case).
    t = torch.where(prev <= CLAUSE, lower[t], t)
    ok = (t > CLAUSE) & (n1 > CLAUSE) & useful[t]
    if mask is not None:
        ok &= mask[:, i - 1] & mask[:, i]  # the word and the next one in the first message
    b, k = ok.nonzero(as_tuple=True)
    pos = i[k]
    t = t[b, k]
    n1 = x[b, pos + 1]
    n2 = torch.where(pos + 2 < T, x[b, (pos + 2).clamp(max=T - 1)], torch.zeros_like(n1))
    if mask is not None:  # the second next word only within the message
        n2 = torch.where(mask[b, (pos + 1).clamp(max=T - 2)], n2, torch.zeros_like(n1))
    has2 = ((n2 > CLAUSE) & (torch.rand(n1.shape, device=x.device, generator=rng_t) < p_n2)).float()
    # Typed form: t itself, or a look-alike whose confusion set contains t.
    cnt = n_inv[t]
    pick = (torch.rand(t.shape, device=x.device, generator=rng_t) * cnt.clamp(min=1)).long()
    other = inv[t, pick.clamp(max=inv.size(-1) - 1)]
    keep = (torch.rand(t.shape, device=x.device, generator=rng_t) < p_keep) | (cnt == 0)
    m = torch.where(keep, t, other)
    S = cand[m]                                       # [N, K]
    valid = S >= 0
    label = (S == t[:, None]).float().argmax(-1)
    choice = valid.sum(-1) > 1
    sel = choice & (S.gather(1, label[:, None]).squeeze(1) == t)
    zl = z[b, pos - 1]
    return zl[sel], n1[sel], n2[sel], has2[sel, None], S[sel], valid[sel], label[sel], (m == t)[sel]


def scores(lm, head, zl, n1, n2, has2, S, valid):
    E = lm.emb.weight
    Sc = S.clamp(min=0)
    ES = E[Sc]                                        # [N, K, E]
    base = (ES @ zl[:, :, None]).squeeze(-1) + lm.out_bias[Sc]
    q = head.query(zl, E[n1], E[n2], has2)
    s = base + (ES @ q[:, :, None]).squeeze(-1) + head.cand_bias[Sc]
    return s.masked_fill(~valid, -1e9), base.masked_fill(~valid, -1e9)


def margins_report(s, label, kept, margins=(0.0, 1.0, 2.0, 3.0, 4.0)):
    """Fix / break rates when the typed word (index 0) is replaced by the best other candidate
    whenever it wins by more than the margin."""
    own = s[:, 0]
    others = s.clone(); others[:, 0] = -1e9
    best, arg = others.max(-1)
    out = {}
    for mg in margins:
        repl = best - own > mg
        final = torch.where(repl, arg, torch.zeros_like(arg))
        right = final == label
        mis = ~kept
        out[mg] = (right[mis].float().mean().item() * 100, (~right[kept]).float().mean().item() * 100)
    return out


def train(args):
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    global DATA
    DATA = LM_ROOT / args.dir
    vocab = (DATA / "vocab.txt").read_text(encoding="utf-8").split("\n")
    if vocab[-1] == "":
        vocab.pop()
    lm = dequantized_copy(load_checkpoint(DATA / "nlm.pt")).to(device).eval()
    for p in lm.parameters():
        p.requires_grad_(False)
    tabs = tables(vocab, device)
    head = Head(lm.emb_dim, args.hidden, lm.vocab).to(device)
    opt = torch.optim.Adam(head.parameters(), lr=args.lr)
    train_ids = np.memmap(DATA / "train.u16", dtype=np.uint16, mode="r")
    valid_ids = np.fromfile(DATA / "valid.u16", dtype=np.uint16)
    window = args.window
    tr_starts, va_starts = segment_starts(train_ids, window), segment_starts(valid_ids, window)
    tr_msg = load_messages(DATA / "train.msg.i64", train_ids.size) if args.messages else None
    va_msg = load_messages(DATA / "valid.msg.i64", valid_ids.size) if args.messages else None
    rng = np.random.default_rng(args.seed)
    g = torch.Generator(device=device); g.manual_seed(args.seed)
    log = open(DATA / "grammar.log", "a")

    def lr_at(s):
        w = min(1.0, (s + 1) / 500)
        return args.lr * w * (0.05 + 0.95 * 0.5 * (1 + math.cos(math.pi * min(1.0, s / args.steps))))

    @torch.no_grad()
    def evaluate():
        head.eval()
        vr = np.random.default_rng(99); vg = torch.Generator(device=device); vg.manual_seed(99)
        parts = []
        for _ in range(40):
            x, mask = batch_rows(valid_ids, va_starts, vr, args.batch, window, device, va_msg)
            zl, n1, n2, has2, S, valid, label, kept = examples(lm, x, tabs, vg, p_n2=0.0, mask=mask)
            s, base = scores(lm, head, zl, n1, n2, has2, S, valid)
            parts.append((s, base, label, kept))
        head.train()
        s = torch.cat([p[0] for p in parts]); base = torch.cat([p[1] for p in parts])
        label = torch.cat([p[2] for p in parts]); kept = torch.cat([p[3] for p in parts])
        ce = nn.functional.cross_entropy(s, label).item()
        return ce, margins_report(s, label, kept), margins_report(base, label, kept), s.size(0)

    t0 = time.time()
    for step in range(args.steps):
        for pg in opt.param_groups:
            pg["lr"] = lr_at(step)
        x, mask = batch_rows(train_ids, tr_starts, rng, args.batch, window, device, tr_msg)
        zl, n1, n2, has2, S, valid, label, _ = examples(lm, x, tabs, g, mask=mask)
        s, _ = scores(lm, head, zl, n1, n2, has2, S, valid)
        loss = nn.functional.cross_entropy(s, label)
        opt.zero_grad(set_to_none=True)
        loss.backward()
        opt.step()
        if step % 200 == 0:
            print(f"step {step} loss {loss.item():.4f} n {s.size(0)} {time.time() - t0:.0f}s", flush=True)
        if (step + 1) % args.eval_every == 0 or step + 1 == args.steps:
            ce, rep, base_rep, n = evaluate()
            rec = {"step": step + 1, "valid_ce": round(ce, 4), "n": n,
                   "fix_break": {str(k): [round(a, 2), round(b, 3)] for k, (a, b) in rep.items()},
                   "lm_only": {str(k): [round(a, 2), round(b, 3)] for k, (a, b) in base_rep.items()}}
            print(json.dumps(rec), flush=True)
            log.write(json.dumps(rec) + "\n"); log.flush()
            torch.save({"hidden": args.hidden, "state_dict": head.state_dict()}, DATA / "grammar.pt")


def vocab_crc(vocab: list[str]) -> int:
    return zlib.crc32("\n".join(vocab).encode("utf-8")) & 0xFFFFFFFF


def export(args):
    global DATA
    DATA = LM_ROOT / args.dir
    vocab = (DATA / "vocab.txt").read_text(encoding="utf-8").split("\n")
    if vocab[-1] == "":
        vocab.pop()
    lm = load_checkpoint(DATA / "nlm.pt")
    ckpt = torch.load(DATA / "grammar.pt", map_location="cpu")
    head = Head(lm.emb_dim, ckpt["hidden"], lm.vocab)
    head.load_state_dict(ckpt["state_dict"])
    out = bytearray(MAGIC)
    out += struct.pack("<iiiiI", VERSION, lm.vocab, lm.emb_dim, head.hidden, vocab_crc(vocab))
    out += _q8_bytes(_np(head.l1.weight)) + _np(head.l1.bias).astype("<f4").tobytes()
    out += _q8_bytes(_np(head.l2.weight)) + _np(head.l2.bias).astype("<f4").tobytes()
    out += _np(head.cand_bias).astype("<f4").tobytes()
    Path(args.out).write_bytes(bytes(out))
    print(f"wrote {args.out} ({len(out)} bytes), vocab crc {vocab_crc(vocab):08x}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    t = sub.add_parser("train")
    t.add_argument("--dir", default="fr", help="folder under build-data/lm")
    t.add_argument("--messages", action="store_true", help="skip examples across message boundaries (as train.py --messages)")
    t.add_argument("--steps", type=int, default=20000)
    t.add_argument("--batch", type=int, default=256)
    t.add_argument("--window", type=int, default=33)
    t.add_argument("--hidden", type=int, default=384)
    t.add_argument("--lr", type=float, default=1e-3)
    t.add_argument("--eval-every", type=int, default=2000)
    t.add_argument("--seed", type=int, default=7)
    e = sub.add_parser("export")
    e.add_argument("--dir", default="fr", help="folder under build-data/lm")
    e.add_argument("--out", required=True)
    args = ap.parse_args()
    train(args) if args.cmd == "train" else export(args)


if __name__ == "__main__":
    main()
