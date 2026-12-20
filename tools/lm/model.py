"""Word-level LSTM language model shared by training (train.py) and export (export.py).

Architecture (kept deliberately simple so that the on-device Kotlin runtime stays small):
  token id -> embedding (E) -> L stacked LSTM layers (hidden H) -> linear projection H -> E
  -> logits = projection . embedding^T + output bias      (output embedding tied to the input one)

Special ids: 0 = <unk>, 1 = <s> (sentence start), 2 = <c> (segment start that is not a sentence
start: after a comma, a number, or an unknown start of text). Words start at id 3.
"""

import torch
from torch import nn

UNK, BOS, CLAUSE = 0, 1, 2
SPECIALS = ["<unk>", "<s>", "<c>"]


class WordLM(nn.Module):
    def __init__(self, vocab: int, emb: int = 192, hidden: int = 512, layers: int = 1, dropout: float = 0.0):
        super().__init__()
        self.vocab, self.emb_dim, self.hidden, self.layers = vocab, emb, hidden, layers
        self.emb = nn.Embedding(vocab, emb)
        self.lstm = nn.LSTM(emb, hidden, num_layers=layers, batch_first=True, dropout=dropout if layers > 1 else 0.0)
        self.proj = nn.Linear(hidden, emb)
        self.out_bias = nn.Parameter(torch.zeros(vocab))
        self.drop = nn.Dropout(dropout)
        nn.init.normal_(self.emb.weight, std=0.05)

    def config(self) -> dict:
        return {"vocab": self.vocab, "emb": self.emb_dim, "hidden": self.hidden, "layers": self.layers}

    def features(self, x: torch.Tensor, state=None):
        """x: (B, T) token ids -> (B, T, E) output features, new LSTM state."""
        h, state = self.lstm(self.drop(self.emb(x)), state)
        return self.proj(self.drop(h)), state

    def logits(self, z: torch.Tensor) -> torch.Tensor:
        return z @ self.emb.weight.t() + self.out_bias

    def forward(self, x: torch.Tensor, state=None):
        z, state = self.features(x, state)
        return self.logits(z), state
