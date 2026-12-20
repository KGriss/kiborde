# Neural language model

A small word-level LSTM that the engine mixes with its n-gram model: it sees the whole current
segment (up to 24 words) instead of the last two, which helps both corrections and next-word
predictions. It is sized for mid-range phones (target: a 2018 Kirin 710 / Cortex-A73).

| | |
| --- | --- |
| Vocabulary | 32,000 most frequent words (97.9 % of running words); other words fall back on the n-grams |
| Architecture | embedding 192 → LSTM 512 (1 layer) → projection 192 → tied output embedding |
| File | `app/src/main/assets/dict/fr.knlm`, int8 weights with one float scale per row (~7 MB) |
| Cost per word | one LSTM step (~1.4 M multiply-adds); each candidate scored costs a 192-wide dot product |

The model is trained **self-normalised** (the loss adds `0.1 · (log Z)²`), so the engine uses raw
logits as log-probabilities and never scans the whole vocabulary per word, which would cost ~4× the
LSTM step. The network's own predictions are searched among the 4,000 most frequent words.

## Pipeline

```
uv venv --python 3.12 tools/lm/.venv
VIRTUAL_ENV=tools/lm/.venv uv pip install -r tools/lm/requirements.txt \
    --index-url https://download.pytorch.org/whl/cu124 --extra-index-url https://pypi.org/simple

cd tools/lm
.venv/bin/python prepare.py --lang fr                 # ~30 s: id streams from build-data/work/fr/*/tok
PYTORCH_CUDA_ALLOC_CONF=expandable_segments:True \
  .venv/bin/python train.py --lang fr --steps 80000   # ~2.5 h on a GTX 1060 3 GB; resumable
.venv/bin/python export.py --checkpoint ../../build-data/lm/fr/nlm.pt \
    --vocab ../../build-data/lm/fr/vocab.txt --out ../../app/src/main/assets/dict/fr.knlm
```

Training uses the tokenised corpora of `tools/corpus` (benchmark sentences are held out there).
Every row of training starts at a segment start (`<s>` or `<c>`) from a zero LSTM state, as the
keyboard runs it. `train.log` reports the validation perplexity and the spread of `log Z`.

The binary format (`KNLM` v1) is documented in `export.py` and read by
`engine/.../neural/NeuralLm.kt`; `make_fixture.py` regenerates the parity-test fixture.

## Tuning

`./gradlew :engine:benchmark -Pargs="--modes fr --nlm <file> --set neuralWeight=0.5"` measures the
mixture weight λ (`CorrectionParams.neuralWeight`); `--nlm off` gives the n-gram-only baseline.

## Grammar classifier (`grammar.py`)

The keyboard takes a second look at the previous word once the next one is typed ("il et parti"
-> "est", "je vais mange une" -> "manger"). With `fr.kgrc` this look-alike choice is made by a
small classifier on top of the language model: the LM gives the left context (its features and
logits, frozen), a one-hidden-layer head reads the next word(s), and each look-alike c of the
typed word is scored `z·E[c] + b[c] + q·E[c] + cb[c]` (see the module docstring). The confusion
sets mirror `Reviser.kt`: keep the two in sync.

```bash
PYTORCH_CUDA_ALLOC_CONF=expandable_segments:True .venv/bin/python grammar.py train   # ~15 min on a GTX 1060
.venv/bin/python grammar.py export --out ../../app/src/main/assets/dict/fr.kgrc
```

The file (~0.4 MB) is checked against the network's vocabulary when attached; retrain it after
retraining the LM. The validation log reports, per margin, the share of synthetic mistakes fixed
and of correct words broken, for the classifier and for the LM alone; the margin the keyboard
uses is `RevisionParams.neuralMargin`, tuned with the benchmark's grammar mode.
