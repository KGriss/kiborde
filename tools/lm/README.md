# Neural language model

A small word-level LSTM that the engine mixes with its n-gram model: it sees the text being written
across commas and sentences (up to 32 tokens, `<c>` and `<s>` included) instead of the last two
words, which helps both corrections and next-word predictions. It is sized for mid-range phones (target: a 2018 Kirin 710 / Cortex-A73).

| | |
| --- | --- |
| Vocabulary | 32,000 most frequent words (97.9 % of running words); other words fall back on the n-grams |
| Architecture | embedding 192 → LSTM 512 (1 layer) → projection 192 → tied output embedding |
| File | `app/src/main/assets/dict/fr.knlm`, int8 weights with one float scale per row (8.3 MB) |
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

`prepare.py --out <name>` and `train.py --dir <name>` (`grammar.py --dir` too) use another folder
under `build-data/lm` (default `fr`). Training uses the tokenised corpora of `tools/corpus`
(benchmark sentences are held out there). Every row of training starts at a segment start (`<s>` or
`<c>`) from a zero LSTM state, as the keyboard runs it, and runs on across the following segments.

Message boundaries: `prepare.py` now also writes where each message starts (`train.msg.i64`): a
whole subtitle file is one conversation, while each sentence of the other corpora (Wikipedia, news,
Tatoeba...) is a message of its own. `train.py --messages` (and `grammar.py train --messages`)
masks the targets past the row's message out of the loss, so that the model never learns across two
unrelated sentences. The shipped model was trained without it (its rows run on into the next,
unrelated sentence); a retrain with it (`build-data/lm/fr-msg`, same size and steps, December 2026)
measured the same or slightly worse (next-word top-3 -0.3 to +0.1 point, grammar fixes 71.9% ->
71.5%), so it was not shipped.
`train.log` reports the validation perplexity and the spread of `log Z`.

The keyboard feeds the network from a segment start, at most 33 ids, as in training; in a long
text a second LSTM state started half a window back takes over when the window is full
(`NeuralContext.kt`), so a word costs one or two LSTM steps.

The binary format (`KNLM` v1) is documented in `export.py` and read by
`engine/.../neural/NeuralLm.kt`; `make_fixture.py` regenerates the parity-test fixture.

## Tuning

`./gradlew :engine:benchmark -Pargs="--modes fr --nlm <file> --set neuralWeight=0.5"` measures the
mixture weight λ (`CorrectionParams.neuralWeight`); `--nlm off` gives the n-gram-only baseline.

## Grammar classifier (`grammar.py`)

The keyboard takes a second look at the previous word once the next one is typed ("il et parti"
-> "est", "je vais mange une" -> "manger"), and at the last word of a sentence or clause once its
punctuation is typed ("elles sont parti." -> "parties"; the next token is then `<s>` / `<c>`).
With `fr.kgrc` this look-alike choice is made by a small classifier on top of the language model:
the LM gives the left context (its features and logits, frozen), a one-hidden-layer head reads the
next word(s), and each look-alike c of the typed word is scored `z·E[c] + b[c] + q·E[c] + cb[c]`
(see the module docstring).

Confusion sets (at most `K` = 12 forms): accents, homophone groups (`HOMOPHONE_GROUPS`, plus
`NEURAL_HOMOPHONE_GROUPS` for the classifier only: "dis" / "dit", "beau" / "bel" / "belle"...),
and ending families on the same stem (`ENDING_FAMILIES`): infinitive / participle ("mangé",
"manger", "mangées"...), number and silent gender ("chose" / "choses", "parti" / "parties", but
not "client" / "cliente"), present ("mange" / "manges" / "mangent"), imperfect / conditional /
future ("allais" / "allait", "mangerai" / "mangerais"), "-s" / "-t" ("sais" / "sait"), "-eau(x)",
"-eu(x)", "-el(le)(s)". Only forms that sound alike are grouped: those are the mistakes people
make. The sets mirror `Reviser.kt`; `ConfusionSetsSyncTest` (`:engine:test`) parses this file and
fails when the two differ.

```bash
PYTORCH_CUDA_ALLOC_CONF=expandable_segments:True .venv/bin/python grammar.py train   # 40k steps, ~20 min on a GTX 1060
.venv/bin/python grammar.py export --out ../../app/src/main/assets/dict/fr.kgrc
```

The file (~0.4 MB) is checked against the network's vocabulary when attached; retrain it after
retraining the LM. The validation log reports, per margin, the share of synthetic mistakes fixed
and of correct words broken, for the classifier and for the LM alone; the margin the keyboard
uses is `RevisionParams.neuralMargin`, tuned with the benchmark's grammar mode (`segment_end`
reports the words followed by `<s>` / `<c>`, whose margin is `neuralEndMargin`; the agreement and
conjugation forms pay `neuralAgreementPenalty`). `--name <name>` trains / exports
`<name>.pt` instead of `grammar.pt`, to compare heads without overwriting the shipped one.
