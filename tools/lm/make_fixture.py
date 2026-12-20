"""Builds the tiny parity fixture for NeuralLmTest:
engine/src/test/resources/nlm/tiny.knlm and tiny_expected.txt.

tiny_expected.txt: first line "ids <id> <id> ...", then one line per step
"<step> <V log-softmax values>" computed by PyTorch with the dequantised weights.
Run: tools/lm/.venv/bin/python tools/lm/make_fixture.py
"""

from pathlib import Path

import torch

from export import dequantized_copy, export
from model import SPECIALS, WordLM

WORDS = ("le la les un une des de du et est été garçon qu' je tu il nous vous ils elle "
         "maison chat chien mange boit voiture à où ça français bien déjà noël "
         "oui non peut-être aujourd'hui").split()


def main() -> None:
    vocab = SPECIALS + WORDS
    assert len(vocab) == 40, len(vocab)
    torch.manual_seed(1234)
    model = WordLM(len(vocab), emb=8, hidden=12, layers=2).eval()
    with torch.no_grad():
        for p in model.parameters():  # larger than default init so the test is discriminating
            p.add_(torch.randn_like(p) * 0.3)
    out_dir = Path(__file__).resolve().parents[2] / "engine/src/test/resources/nlm"
    out_dir.mkdir(parents=True, exist_ok=True)
    export(model, vocab, out_dir / "tiny.knlm")

    ref = dequantized_copy(model).eval()
    ids = [1, 3, 4, 13, 14, 2, 20, 30, 0, 39, 7]
    lines = ["ids " + " ".join(map(str, ids))]
    state = None
    with torch.no_grad():
        for step, i in enumerate(ids):
            logits, state = ref(torch.tensor([[i]]), state)
            lp = torch.log_softmax(logits[0, 0].double(), dim=-1)
            lines.append(f"{step} " + " ".join(f"{v:.9g}" for v in lp.tolist()))
    (out_dir / "tiny_expected.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("wrote", out_dir)


if __name__ == "__main__":
    main()
