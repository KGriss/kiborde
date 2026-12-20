"""Trains the word-level LSTM language model on the id streams of prepare.py.

Self-normalisation: the loss adds alpha * mean(log Z)^2 (Z = softmax normaliser), so that log Z stays
close to 0 and the keyboard can use the raw logits as log-probabilities without scanning the whole
vocabulary for every word (the costly part on a phone). The log reports the mean and spread of log Z.

Each training row is a window of T+1 ids that starts at a segment start (<s> or <c>) with a zero
LSTM state, as the keyboard runs the model: it feeds the text being written from a zero state,
starting at the oldest segment start that fits in the window, and keeps the context across commas
and sentences (<c> and <s> in the middle of a row). With --messages, targets whose context reaches
back into a previous, unrelated message (prepare.py's <name>.msg.i64) are left out of the loss.

Usage:
  tools/lm/.venv/bin/python tools/lm/train.py --lang fr --steps 70000 [--dir fr-msg --messages] [--emb 192 --hidden 512 --layers 1]
Reads build-data/lm/<dir>/ (default <lang>). Resumes from <dir>/<name>.pt when it exists. Writes <name>.pt (checkpoint) and
<name>.log (validation perplexity).
"""

import argparse
import json
import math
import os
import time
from pathlib import Path

import numpy as np
import torch
import torch.nn.functional as F

from model import BOS, CLAUSE, UNK, WordLM

ROOT = Path(__file__).resolve().parents[2]
DATA = Path(os.environ.get("KIBORDE_BUILD_DATA", ROOT / "build-data"))


def segment_starts(ids: np.ndarray, window: int) -> np.ndarray:
    starts = np.flatnonzero((ids == BOS) | (ids == CLAUSE)).astype(np.int64)
    return starts[starts + window <= ids.size]


def load_messages(path: Path, n: int) -> np.ndarray | None:
    """Sorted message-start offsets (+ a sentinel at the stream end), or None when absent."""
    if not path.exists():
        return None
    return np.append(np.fromfile(path, dtype="<i8"), n)


def batch_rows(ids: np.ndarray, starts: np.ndarray, rng: np.random.Generator, b: int, window: int, device,
               messages: np.ndarray | None = None):
    """(rows [b, window] of ids, mask [b, window - 1] of the targets to learn, or None)."""
    s = starts[rng.integers(0, starts.size, b)]
    rows = ids[s[:, None] + np.arange(window)[None, :]].astype(np.int64)
    x = torch.from_numpy(rows).to(device, non_blocking=True)
    if messages is None:
        return x, None
    # Target j (id s + j + 1) is learned only when it is still in the row's first message.
    nxt = messages[np.searchsorted(messages, s, side="right")]
    mask = (s[:, None] + np.arange(1, window)[None, :]) < nxt[:, None]
    return x, torch.from_numpy(mask).to(device, non_blocking=True)


def batch(ids: np.ndarray, starts: np.ndarray, rng: np.random.Generator, b: int, window: int, device) -> torch.Tensor:
    return batch_rows(ids, starts, rng, b, window, device)[0]


@torch.no_grad()
def evaluate(model, ids, starts, window, device, rows=2048, b=64, messages=None):
    """Cross-entropy (nats) over all targets and over word targets only (not <unk> / start tokens)."""
    model.eval()
    rng = np.random.default_rng(1234)  # same rows every time
    tot = tot_w = tot_sn = 0.0
    n = n_w = 0
    zs = []
    for _ in range(rows // b):
        x, mask = batch_rows(ids, starts, rng, b, window, device, messages)
        logits, _ = model(x[:, :-1])
        y = x[:, 1:]
        flat = logits.reshape(-1, logits.size(-1))
        keep = mask.reshape(-1) if mask is not None else torch.ones(flat.size(0), dtype=torch.bool, device=flat.device)
        flat, yk = flat[keep], y.reshape(-1)[keep]
        log_z = torch.logsumexp(flat, dim=-1)
        nll = log_z - flat.gather(1, yk.reshape(-1, 1)).squeeze(1)
        zs.append(log_z.cpu())
        tot_sn += (-flat.gather(1, yk.reshape(-1, 1)).squeeze(1)).sum().item()  # -raw logit = CE without normaliser
        word = (yk > CLAUSE)
        tot += nll.sum().item(); n += nll.numel()
        tot_w += nll[word].sum().item(); n_w += int(word.sum().item())
    model.train()
    z = torch.cat(zs)
    return tot / n, tot_w / n_w, tot_sn / n, z.mean().item(), z.std().item()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", default="fr")
    ap.add_argument("--name", default="nlm")
    ap.add_argument("--dir", default=None, help="data folder under build-data/lm (default: the language)")
    ap.add_argument("--messages", action="store_true",
                    help="mask the targets past the row's message (prepare.py's .msg.i64 files)")
    ap.add_argument("--emb", type=int, default=192)
    ap.add_argument("--hidden", type=int, default=512)
    ap.add_argument("--layers", type=int, default=1)
    ap.add_argument("--dropout", type=float, default=0.05)
    ap.add_argument("--window", type=int, default=33, help="ids per row (T + 1)")
    ap.add_argument("--batch", type=int, default=96)
    ap.add_argument("--steps", type=int, default=60000)
    ap.add_argument("--lr", type=float, default=2e-3)
    ap.add_argument("--warmup", type=int, default=1000)
    ap.add_argument("--eval-every", type=int, default=2000)
    ap.add_argument("--seed", type=int, default=0)
    ap.add_argument("--selfnorm", type=float, default=0.1, help="weight of the mean (log Z)^2 penalty")
    args = ap.parse_args()

    d = DATA / "lm" / (args.dir or args.lang)
    vocab = (d / "vocab.txt").read_text(encoding="utf-8").splitlines()
    train_ids = np.memmap(d / "train.u16", dtype=np.uint16, mode="r")
    valid_ids = np.fromfile(d / "valid.u16", dtype=np.uint16)
    train_msg = load_messages(d / "train.msg.i64", train_ids.size) if args.messages else None
    valid_msg = load_messages(d / "valid.msg.i64", valid_ids.size) if args.messages else None
    train_starts = segment_starts(train_ids, args.window)
    valid_starts = segment_starts(valid_ids, args.window)
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")

    model = WordLM(len(vocab), args.emb, args.hidden, args.layers, args.dropout).to(device)
    opt = torch.optim.Adam(model.parameters(), lr=args.lr)
    ckpt_path, log_path = d / f"{args.name}.pt", d / f"{args.name}.log"
    step = 0
    if ckpt_path.exists():
        ck = torch.load(ckpt_path, map_location=device)
        model.load_state_dict(ck["state_dict"]); opt.load_state_dict(ck["opt"]); step = ck["step"]
        print(f"resumed at step {step}")

    def lr_at(s):
        if s < args.warmup:
            return args.lr * (s + 1) / args.warmup
        p = (s - args.warmup) / max(1, args.steps - args.warmup)
        return args.lr * (0.05 + 0.95 * 0.5 * (1 + math.cos(math.pi * min(1.0, p))))

    def save():
        tmp = ckpt_path.with_suffix(".tmp")
        torch.save({"config": model.config(), "state_dict": model.state_dict(), "opt": opt.state_dict(),
                    "step": step, "args": vars(args)}, tmp)
        os.replace(tmp, ckpt_path)

    rng = np.random.default_rng(args.seed + step)
    t0, tokens, running = time.time(), 0, 0.0
    model.train()
    while step < args.steps:
        for g in opt.param_groups:
            g["lr"] = lr_at(step)
        x, mask = batch_rows(train_ids, train_starts, rng, args.batch, args.window, device, train_msg)
        logits, _ = model(x[:, :-1])
        flat = logits.reshape(-1, logits.size(-1))
        del logits
        # One log-normaliser for both terms (a second V-wide tensor does not fit in 3 GB).
        log_z = torch.logsumexp(flat, dim=-1)
        target = flat.gather(1, x[:, 1:].reshape(-1, 1)).squeeze(1)
        if mask is None:
            ce = (log_z - target).mean()
            loss = ce + args.selfnorm * (log_z ** 2).mean()
        else:
            w = mask.reshape(-1).float()
            denom = w.sum().clamp(min=1.0)
            ce = ((log_z - target) * w).sum() / denom
            loss = ce + args.selfnorm * ((log_z ** 2) * w).sum() / denom
        opt.zero_grad(set_to_none=True)
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        opt.step()
        step += 1
        tokens += x[:, 1:].numel() if mask is None else int(mask.sum().item())
        running = 0.98 * running + 0.02 * ce.item() if step > 1 else ce.item()
        if step % 200 == 0:
            el = time.time() - t0
            print(f"step {step} loss {running:.3f} lr {lr_at(step):.2e} {tokens / el:,.0f} tok/s", flush=True)
        if step % args.eval_every == 0 or step == args.steps:
            ce, ce_w, ce_sn, z_mean, z_std = evaluate(model, valid_ids, valid_starts, args.window, device, messages=valid_msg)
            rec = {"step": step, "valid_ce": round(ce, 4), "valid_ppl": round(math.exp(ce), 2),
                   "selfnorm_ce": round(ce_sn, 4), "logz_mean": round(z_mean, 3), "logz_std": round(z_std, 3),
                   "word_ppl": round(math.exp(ce_w), 2), "train_loss": round(running, 4), "elapsed_s": round(time.time() - t0)}
            print(json.dumps(rec), flush=True)
            with open(log_path, "a") as f:
                f.write(json.dumps(rec) + "\n")
            save()
    save()


if __name__ == "__main__":
    main()
