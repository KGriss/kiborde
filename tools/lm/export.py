"""Exports a trained WordLM to the compact "KNLM" binary read by the Kotlin runtime
(engine/.../neural/NeuralLm.kt).

Usage: python export.py --checkpoint ckpt.pt --vocab vocab.txt --out fr.knlm

Layout (little-endian, version 1):
  "KNLM", int32 version, int32 V, E, H, L
  vocabulary: per id, uint16 byte length + UTF-8 bytes
  Q8 matrix (rows x cols) = float32 scale[rows] + int8 data[rows*cols], row-major;
      scale = max|row| / 127 (1.0 for an all-zero row), q = round(w / scale) in [-127, 127]
  embedding (Q8 V x E), out_bias float32[V]
  per layer: W_ih (Q8 4H x in), W_hh (Q8 4H x H), bias float32[4H] = b_ih + b_hh
  proj (Q8 E x H), proj bias float32[E]
"""

import argparse
import struct
from pathlib import Path

import numpy as np
import torch

from model import WordLM

MAGIC = b"KNLM"
VERSION = 1


def quantize_q8(w: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Row-wise symmetric int8 quantisation. Returns (scale float32[rows], q int8[rows, cols])."""
    w = np.asarray(w, dtype=np.float32)
    scale = np.abs(w).max(axis=1) / 127.0
    scale = np.where(scale == 0, 1.0, scale).astype(np.float32)
    q = np.clip(np.rint(w / scale[:, None]), -127, 127).astype(np.int8)
    return scale, q


def dequantize_q8(w: np.ndarray) -> np.ndarray:
    """What the runtime effectively sees for a matrix: quantise then rescale (float32)."""
    scale, q = quantize_q8(w)
    return q.astype(np.float32) * scale[:, None]


def _np(t: torch.Tensor) -> np.ndarray:
    return t.detach().cpu().numpy().astype(np.float32)


def _q8_bytes(w: np.ndarray) -> bytes:
    scale, q = quantize_q8(w)
    return scale.astype("<f4").tobytes() + q.tobytes()


def export(model: WordLM, vocab_list: list[str], path) -> None:
    """Writes `model` and its vocabulary (index = token id) to `path` in KNLM v1 format."""
    if len(vocab_list) != model.vocab:
        raise ValueError(f"vocab has {len(vocab_list)} entries but the model expects {model.vocab}")
    out = bytearray()
    out += MAGIC
    out += struct.pack("<iiiii", VERSION, model.vocab, model.emb_dim, model.hidden, model.layers)
    for tok in vocab_list:
        b = tok.encode("utf-8")
        if len(b) > 0xFFFF:
            raise ValueError(f"token too long: {tok[:20]!r}")
        out += struct.pack("<H", len(b)) + b
    out += _q8_bytes(_np(model.emb.weight))
    out += _np(model.out_bias).astype("<f4").tobytes()
    for l in range(model.layers):
        out += _q8_bytes(_np(getattr(model.lstm, f"weight_ih_l{l}")))
        out += _q8_bytes(_np(getattr(model.lstm, f"weight_hh_l{l}")))
        bias = _np(getattr(model.lstm, f"bias_ih_l{l}")) + _np(getattr(model.lstm, f"bias_hh_l{l}"))
        out += bias.astype("<f4").tobytes()
    out += _q8_bytes(_np(model.proj.weight))
    out += _np(model.proj.bias).astype("<f4").tobytes()
    Path(path).write_bytes(bytes(out))


def dequantized_copy(model: WordLM) -> WordLM:
    """A copy of `model` whose weights are exactly those the exported file encodes."""
    import copy

    m = copy.deepcopy(model)
    with torch.no_grad():
        m.emb.weight.copy_(torch.from_numpy(dequantize_q8(_np(model.emb.weight))))
        m.proj.weight.copy_(torch.from_numpy(dequantize_q8(_np(model.proj.weight))))
        for l in range(model.layers):
            for name in (f"weight_ih_l{l}", f"weight_hh_l{l}"):
                getattr(m.lstm, name).copy_(torch.from_numpy(dequantize_q8(_np(getattr(model.lstm, name)))))
            # The file stores b_ih + b_hh; fold it into b_ih so the copy matches exactly.
            getattr(m.lstm, f"bias_ih_l{l}").copy_(
                getattr(model.lstm, f"bias_ih_l{l}") + getattr(model.lstm, f"bias_hh_l{l}"))
            getattr(m.lstm, f"bias_hh_l{l}").zero_()
    return m


def load_checkpoint(path) -> WordLM:
    ckpt = torch.load(path, map_location="cpu")
    cfg = ckpt["config"]
    model = WordLM(cfg["vocab"], cfg["emb"], cfg["hidden"], cfg["layers"])
    model.load_state_dict(ckpt["state_dict"])
    return model.eval()


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--checkpoint", required=True)
    ap.add_argument("--vocab", required=True, help="one token per line, line k = id k")
    ap.add_argument("--out", required=True)
    args = ap.parse_args()
    vocab = Path(args.vocab).read_text(encoding="utf-8").split("\n")
    if vocab and vocab[-1] == "":
        vocab.pop()
    export(load_checkpoint(args.checkpoint), vocab, args.out)
    print(f"wrote {args.out} ({Path(args.out).stat().st_size} bytes)")


if __name__ == "__main__":
    main()
