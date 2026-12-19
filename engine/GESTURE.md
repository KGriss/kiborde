# Gesture typing (glide / swipe) decoder

Package `dev.kiborde.engine.gesture`, reached through `SuggestionEngine.decodeGesture`
(`KibordeEngine` delegates to `GestureDecoder`).

## Input

The IME (`KeyboardView`) reports the raw finger trace in keyboard-view pixels, from the touch-down
on a letter key to the lift: every move event (historical samples included), points closer than
2 dp (Manhattan) to the previous one dropped, at most 512 points (halved in place beyond). A trace
is only sent once the finger has visited two keys other than the down key or moved more than
1.5 key widths. The decoder only uses the points; `timesMillis` is ignored.

## Pipeline

All distances are in key widths (`KeyboardGeometry.mostCommonKeyWidth`), y optionally scaled
(`yScale`, 1.0).

1. **Trace**: invalid / duplicate points dropped, resampled to N = 40 points equally spaced along
   its length (`PathMath.resample`), plus its normalised shape (centroid at the origin, larger
   bounding-box side = 1).
2. **Swipeable vocabulary** (`GestureVocabulary`, per dictionary, geometry-independent): the
   100,000 most frequent lower-case forms (all case variants of a form share one trie node; the
   best non-blacklisted one is chosen at decode time), elided forms alone (`j'`) excluded, plus
   **elided combinations**: for each elision (`l' d' j' m' t' s' n' c' qu' jusqu'...`), its 6,000
   most probable successors stored in the bigram model that start with a vowel / h (`j'ai`,
   `c'est`, `l'homme`, `qu'il`...): 125,659 entries for French. User-lexicon words (personal dictionary + learned words) are
   indexed separately and rebuilt when the lexicon changes.
3. **Ideal paths and index** (`GestureKeyboard`, `GestureIndex`, per layout): each form becomes
   the sequence of keys its path goes through: accents use the base key (`é` → e, `ç` → c) unless
   the layout has the accented key (BÉPO), `œ`/`æ` → o-e / a-e, hyphens skipped, repeated keys
   collapsed (`elle` → e-l-e, `bonne` → b-o-n-e). A form with an apostrophe has **two entries** when
   the layout has a `'` key: through it, or skipping it (`aujourd'hui`, `j'ai` can be swiped
   either way; 151,370 index entries for French AZERTY). Single-key paths (`a`, `à`, `y`) are not swipeable. Entries are bucketed by
   (first key, last key) in CSR arrays. Only key indices are stored, so an index is shared by all
   geometries with the same layout (rotation, resize, number row): it is keyed by the ordered
   key chars.
4. **Candidate pruning**: buckets whose first key is within 1.4 of the trace's first point and last
   key within 1.7 of its last point; then the ideal path length I must fit the trace length L
   (0.5·I − 1 ≤ L ≤ 1.8·I + 1), and every inner key must be within 1.5 of the trace, in order
   (greedy subsequence test, O(N + keys)). About 7,500 entries examined and 300 fully scored per
   trace on the benchmark.
5. **Gesture likelihood** (nats) of a candidate, its ideal path (polyline through the key
   centres) resampled to N points:
   `−(30·DTW + 1.5·letters + 12·shape)`, where
   - *DTW*: dynamic time warping between trace and ideal path (squared distances, Sakoe-Chiba
     band of N/4, divided by N): location distance robust to speed / corner-cutting misalignment;
   - *letters*: monotonic alignment of each key centre to its best trace point (first key on the
     first point, last key on the last point), sum of squared distances: the trace must visit
     every letter, in order;
   - *shape*: SHARK2 proportional shape distance between the normalised paths.
   Early abandoning: a candidate stops being scored as soon as its cost exceeds the best one by
   the 16-nat margin.
6. **Language model**: survivors within 16 nats of the best gesture score get
   `+ 1.0 · ln P(word | previous tokens)` from the n-gram model (elided combinations:
   `P(elision | ctx) · P(word | last, elision)`), user history boost included, −3 for vulgar words,
   blacklisted words dropped. Previous tokens follow the `SuggestionRequest` convention (an elision
   typed before the gesture, `qu'`, is context).
7. **Result**: best total scores first, deduplicated by text, canonical case (`Paris`, `SNCF`)
   then `CapsMode` (`J'ai`, `BONJOUR`), kind `CORRECTION`, `autoCorrection = null` (the IME inserts
   `suggestions[0]` itself), `typedWordIsValid = true`.

Indices are built lazily, but `KibordeEngine` starts building the vocabularies and the AZERTY
index on a low-priority daemon thread at creation (`GestureDecoder.prepareAsync`), so the first
gesture does not pay for it (a decode that needs them earlier waits for, or takes over, the build).
Build cost on the desktop JVM: ≈ 200 ms cold for the 100k-word French vocabulary + index, ≈ 60 ms
for an index alone (layout switch).

## Benchmark

`GestureSimulator` synthesises human-like traces on the AZERTY phone geometry
(`StandardLayouts.azertyPhone()`: 1080 px wide, 108 × 160 px keys, `'` key after `n`):

- each key aimed at with a Gaussian offset, σ key widths horizontally and 1.2·σ vertically (like
  the tap benchmark), 1.1·σ for the last key, plus a per-gesture drift (σ 0.08);
- a smooth curve that cuts every corner (quadratic Bézier starting 0.25–0.95 key width before the
  aim point), variable speed (slower near the keys, 6–12 key widths / s), sampled at 120 Hz with a
  0.025 key-width jitter, then filtered like `KeyboardView.addGesturePoint` (2 dp, density 2.75);
- repeated letters swiped once, accents on the base key, hyphens skipped, apostrophes through the
  `'` key 30 % of the time;
- traces the IME would not treat as a gesture (e.g. `ou`: adjacent keys) and single-key words are
  skipped ("skipped" column).

Sets: the 3,000 most frequent words of `build-data/out/fr/unigrams.tsv` (elided forms excluded,
no context), and every word of the first 1,000 held-out sentences of
`build-data/out/fr/test_sentences.txt` with its real context (≈ 10,100 gestures; a leading elision
is swiped together with its word half of the time, `j'ai`, otherwise typed and used as context;
sentence starts use `CapsMode.FIRST_LETTER`). A suggestion matches if equal ignoring case (and the
accent of a capital, `Egypte` / `Égypte`). "oov": targets the decoder cannot produce (not among the
swipeable words: mostly names and rare words). Latency: one `decode` call, after a JIT warm-up, on
the desktop JVM (single thread).

```
# French dictionary (dictgen defaults: 146k words, 2M bigrams, 1.5M trigrams), AZERTY, N = 40
top-3000 words, no ctx σ=0.25  n= 2997 | top1 85.19% top3 97.13% top10 99.70% | lat mean 1.55 p95 4.26 max 13.5 ms
sentences, context σ=0.25      n=10143 | top1 93.84% top3 97.97% top10 98.60% | lat mean 1.24 p95 3.84 max 13.0 ms
sentences, no ctx σ=0.25       n=10143 | top1 88.40% top3 96.93% top10 98.49%

top-3000 words, no ctx σ=0.30  n= 2996 | top1 82.58% top3 95.79% top10 99.20% | lat mean 1.62 p95 4.55 max 17.1 ms
sentences, context σ=0.30      n=10095 | top1 92.20% top3 97.15% top10 98.26% | lat mean 1.28 p95 4.05 max 11.4 ms
sentences, no ctx σ=0.30       n=10095 | top1 85.67% top3 95.10% top10 97.85%

top-3000 words, no ctx σ=0.35  n= 2997 | top1 76.41% top3 91.93% top10 97.16% | lat mean 1.62 p95 4.56 max 14.4 ms
sentences, context σ=0.35      n=10128 | top1 89.25% top3 95.48% top10 97.24% | lat mean 1.29 p95 4.05 max 14.3 ms
sentences, no ctx σ=0.35       n=10128 | top1 81.22% top3 92.73% top10 96.63%

# French on the QWERTY phone layout (no ' key in the default geometry), σ=0.30
top-3000 words, no ctx         n= 2995 | top1 82.57% top3 96.06% top10 99.33% | lat mean 1.67 p95 4.76 max 11.5 ms
sentences, context             n=10095 | top1 91.71% top3 97.13% top10 98.18% | lat mean 1.26 p95 3.99 max 15.4 ms

# Worst cases
random letter strings (2-30 letters, long zig-zags): lat mean 0.26 p95 1.03 max 3.4 ms
first gesture on a new KibordeEngine: 1.5 ms after the background warm-up (≈ 60-100 ms if built lazily)
```

About 1.2 % of the sentence gestures are out of vocabulary (names: `Belmadi`, `Boneca`); the
remaining top-1 errors are mostly same-path or near-path pairs that context does not resolve
(`la`/`là`, `ses`/`des`, `sur`/`sûr`, `tueurs`/`tireurs`) and large aiming errors (a key hit one
row off). Without context the top-3,000 words are bounded by such pairs (`ou`/`où`, `mes`/`les`).

Tuning notes (σ = 0.30, sentences with context, top-1 / top-3): the initial pruning radii
(1.05 / 1.35 / 1.2) lost 4 % of the targets before scoring (88.3 / 93.8); 1.4 / 1.7 / 1.5 recovers
them (90.1 / 96.2) for ~3× the work; wider radii add < 0.2 %. Location weight 12 → 30: 91.7 / 96.6.
Vocabulary 60k → 100k words (3k → 6k successors per elision): 92.3 / 97.4 (146k: +0.1 %, +40 %
latency). LM weight 0.85–1.15, letter weight 1–2, shape weight 0–15, N 32–56, DTW band 0.15–0.4,
`yScale` 0.85: all within ±0.3 % (plateau).

### Running it

```
# quick subset (part of the default test run; skipped without the dictionary / build-data):
./gradlew :engine:test --tests 'dev.kiborde.engine.gesture.GestureBenchmarkTest'
# full run (3,000 words + 1,000 sentences), report in engine/build/gesture-benchmark.txt:
KIBORDE_GESTURE_BENCH=full ./gradlew :engine:test --tests 'dev.kiborde.engine.gesture.GestureBenchmarkTest'
# all options: main() of GestureBenchmark.kt, from engine/ with the test classpath:
#   --words 3000 --sentences 1000 --sigma "0.25;0.30;0.35" --layout qwerty --set lmWeight=0.9,...
#   --explain 1 (why pruned targets were pruned) --out report.txt
```

`GestureDiagnostics.kt` (`main(word...)`, `-Dtries=N -Dset=k=v,...`) explains the failing traces of
given words (pruning distances, score components).

## Known limitations

- Evaluated on synthetic traces only: real traces (hesitations, loops, hooks at the lift,
  systematic per-user offsets) should be collected from the IME to re-tune the weights and radii.
- Timestamps are unused (pauses near letters are a strong cue that a future version could use).
- Single-key words (`a`, `à`, `y`) cannot be swiped, and adjacent-key words such as `ou`, `re`
  never trigger a gesture in `KeyboardView` (they become a slide-tap).
- Only the 100k most frequent forms (+ elided combinations stored in the bigram model + user
  words) are swipeable: rare dictionary words the user has typed are not added back.
- Multi-word gestures, and gestures continuing after a space, are not supported.
- `GestureDecoder` keeps per-dictionary vocabularies (≈ 3.3 MB for French) and one index per
  layout (≈ 2.6 MB); indices are rebuilt on a layout switch (≈ 60 ms desktop, several times that on
  a phone).
