# Corpus pipeline (word frequencies and n-grams)

Python 3.13, **standard library only**. Downloads open corpora and produces the TSV files that the Kotlin
tool (`tools/dictgen`) compiles into the binary dictionaries of the keyboard.

```
python3 tools/corpus/build.py --lang fr        # ~25 min on 4 cores (first run, includes downloads)
python3 tools/corpus/build.py --lang en
python3 tools/corpus/build.py --lang fr --limit-lines 300000   # quick smoke test (work-sample/, out-sample/)
python3 -I -m unittest discover -s tools/corpus/tests          # unit tests
```

Then the binary dictionaries (absolute paths: Gradle runs the tool in `tools/dictgen`):

```bash
./gradlew :tools:dictgen:run --args="--lang fr --min-word-count 1 \
    --in $PWD/build-data/out/fr --out $PWD/app/src/main/assets/dict/fr.kdict"
./gradlew :tools:dictgen:run --args="--lang en --min-word-count 1 --max-bigrams 1000000 --max-trigrams 800000 \
    --in $PWD/build-data/out/en --out $PWD/app/src/main/assets/dict/en.kdict"
```

Options of `build.py`: `--force` (rebuild vocabulary, n-grams and outputs, keep the tokenised corpora),
`--force-tokenize` (redo everything), `--subs-keep-every N` (OpenSubtitles sampling stride), `--workers N`.
The pipeline is restartable: every finished step leaves a `DONE` marker and is skipped on the next run.

All data lives in the shared, git-ignored directory `build-data/` of the main checkout
(override with `KIBORDE_BUILD_DATA`):

| Path | Content |
| --- | --- |
| `build-data/raw/<lang>/` | downloaded archives (Lexique, Tatoeba, Leipzig, SCOWL) |
| `build-data/work/<lang>/<source>/` | tokenised corpus (`tok/*.tok`), surface unigram counts, test candidates |
| `build-data/out/<lang>/` | **final outputs** + `DONE` marker (written atomically) |

## Outputs (`build-data/out/<lang>/`)

UTF-8, TAB separated, no header, sorted by count (descending).

| File | Format |
| --- | --- |
| `unigrams.tsv` | `word <TAB> count <TAB> flags` |
| `bigrams.tsv` | `w1 <TAB> w2 <TAB> count` (`w1` may be `<s>`) |
| `trigrams.tsv` | `w1 <TAB> w2 <TAB> w3 <TAB> count` (`w1` may be `<s>`) |
| `test_sentences.txt` | 5000 held-out sentences, one per line (autocorrection benchmark) |
| `stats.json` | sentences/tokens per source, vocabulary sizes, test coverage, timings |

**Flags** (concatenated letters, `-` when empty): `L` validated by the reference lexicon (or by a structural
rule: elided forms `j'`, inverted pronouns `est-ce`/`vas-y`/`a-t-il`); `P` capitalised canonical form (proper
noun, acronym, brand); `X` vulgar / offensive (included, only flagged); `S` slang, SMS, anglicism or frequent
corpus word absent from the lexicon.

**Words** are in canonical case: lower case unless the word is predominantly capitalised when *not* at the
start of a sentence (`Paris`, `Marie`, `SNCF`, `iPhone`). Both forms are kept when both are genuinely common
(`Pierre`/`pierre`: each at least 30 non-initial occurrences and 8 % of the usage). Counts of case variants
are merged. Elided tokens (`j'`, `l'`, `qu'`...) are unigrams of their own.

**N-grams** only contain vocabulary words (canonical case). Any out-of-vocabulary token (including the
excluded misspellings) breaks the context: no n-gram spans it. Bigrams: count >= 3, at most ~3M lines
(fr) / ~1.5M (en); trigrams: count >= 3 and at most the same number of lines, the count threshold is raised
if needed (`stats.json` gives the actual thresholds). Counting is exact (no sketch).

## Tokenisation

`corpus/tokenizer.py` is an exact port of `engine/.../text/Tokenizer.kt` (apostrophe normalisation, words
with internal `'`/`-`, elision splitting, `<s>` after `. ! ? …` and line breaks, other punctuation and tokens
with digits break the context). `tests/test_tokenizer.py` mirrors `TokenizerTest.kt` and fuzzes the port
against a literal character-by-character translation of the Kotlin state machine. **Any change of the Kotlin
tokenizer must be mirrored here.** Corpora are NFC-normalised before tokenisation.

## Sources

| Source | Language | URL | License | Use |
| --- | --- | --- | --- | --- |
| Lexique 3.83 (New, Pallier et al.) | fr | https://www.lexique.org/databases/Lexique383/Lexique383.zip | CC BY-SA 4.0 | spelling reference (141k form entries, film/book frequencies) |
| OpenSubtitles 2018 monolingual (OPUS; Lison & Tiedemann 2016) | fr, en | https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/{fr,en}.txt.gz (streamed, never stored) | OPUS terms: freely usable for research, subtitles belong to their authors; see https://opus.nlpl.eu/OpenSubtitles-v2018.php | conversational text |
| Tatoeba sentences | fr, en | https://downloads.tatoeba.org/exports/per_language/{fra,eng}/{fra,eng}_sentences.tsv.bz2 | CC BY 2.0 FR | clean everyday sentences |
| Leipzig Corpora Collection (Goldhahn, Eckart, Quasthoff 2012) | fr | `fra_news_2023_1M`, `fra_wikipedia_2021_1M`, `fra_mixed_2009_1M` at https://downloads.wortschatz-leipzig.de/corpora/ | CC BY 4.0 (Wikipedia part: CC BY-SA) | written language |
| Leipzig Corpora Collection | en | `eng_news_2023_1M`, `eng_wikipedia_2016_1M` | CC BY 4.0 | written language |
| SCOWL 2020.12.07 (Kevin Atkinson) | en (fr: English-word filter) | https://downloads.sourceforge.net/project/wordlist/SCOWL/2020.12.07/scowl-2020.12.07.tar.gz | permissive (MIT-like, see SCOWL README) | English spelling reference |

Attributions required by these licenses are listed in the root `NOTICE.md`. The dictionaries derived from
Lexique (CC BY-SA 4.0) and from the Wikipedia/Leipzig material remain subject to the share-alike terms.

## Pipeline

1. **Download / stream** (`download.py`). OpenSubtitles is piped through `curl | gzip -dc` and sampled with a
   stride (fr: every 3rd line of 106.8 M -> 35.6 M lines, ~208 M tokens; en: every 24th line of 441 M -> 18.4 M lines).
2. **Cleaning** (`cleaning.py`): NFC, HTML/ASS tags, `[...]` and `(...)` sound descriptions, leading
   dialogue dashes, OCR fixes (`Ie`->`le`, `Ia`, `iI`->`il`, `I'`->`l'`), lines with music symbols, URLs,
   mojibake, all-caps lines, too long / mostly non-letter lines are dropped.
   Held-out sentences: every cleaned line whose CRC32 modulo 500 equals 7 is **excluded from all counts** and
   becomes a test candidate if it is clean (4-25 words, no digits, >= 75 % letters, not English, balanced
   quotes). This also removes every duplicate of a test sentence from the counts.
3. **Tokenisation + surface unigram counts** (`stage_tokenize.py`, 4 workers, chunks of 200k lines). Output:
   token runs (`<s> Je vais à la plage`), surface counts with the sentence-initial counts.
4. **Vocabulary** (`vocab.py`, `stage_vocab.py`):
   * every Lexique form with frequency > 0 is kept (the tokens of multi-word Lexique entries too: `tandis`,
     `emblée`), with a small pseudo-count (`max(corpus, 5 % of Lexique's frequency scaled to the corpus size)`);
     single letters other than `a à y ô` are dropped, Lexique's `coeur` spelling is replaced by `cœur` when the
     corpus uses the ligature;
   * a non-validated token enters only if (weighted count >= 25, >= 5 occurrences in >= 2 sources) **or** it is in
     `data/<lang>/slang.txt` / `proper.txt`, and it is rejected when it is: shorter than 3 letters, outside the
     language alphabet (e.g. `y'a`, `don't`), has 3 identical letters in a row, a roman numeral, an unknown
     hyphenated compound, an **accent-stripped degraded spelling of a validated word** (`tres`, `deja`, `ca`,
     `etait`, `coeur`...), a **missing-apostrophe form** (`jai`, `cest`, `quil`, `aujourdhui`), an English word
     (SCOWL; very common English words even capitalised), within one edit of a validated word that is >= 20x more
     frequent (`mourrir`, `apparement`), or in `data/<lang>/blocklist.txt`. Names (predominantly capitalised
     words) are exempt from the accent / apostrophe checks when they clearly dominate their validated look-alike
     (`Peter` vs `péter`);
   * case canonicalisation as described above; `X` flags come from `data/<lang>/vulgar.txt` (exact words and
     Lexique lemmas).
5. **N-grams** (`stage_ngrams.py`): map phase (4 workers) resolves each token to a vocabulary id and appends
   packed 64-bit keys to 128 hash partitions on disk; reduce phase counts each partition exactly in memory and
   keeps count >= 3; the most frequent n-grams are selected with a global count histogram. Peak memory ~2 GB.
6. **Outputs** (`stage_output.py`): test sentences (spelling-checked against the vocabulary, quotas: 60 %
   conversational / 40 % written), statistics, atomic replacement of the files, `DONE` marker.

Source weights: the conversational sources dominate (OpenSubtitles ~75 % of the tokens, Tatoeba counted once),
the three written corpora (~22 %) guarantee the coverage of written vocabulary and names.

## Known limitations

* OpenSubtitles contains translation noise, OCR errors and some English/untranslated lines; the filters above
  remove most of them but not all (rare misspellings below the frequency thresholds are simply ignored).
* The corpora contain no real SMS/chat text: `S` coverage (`mdr`, `ptdr`, `tkt`, ...) relies on the curated
  list `data/fr/slang.txt` (those words get a floor count of 200).
* Informal spoken spellings (`y'a`, `p'tit`, `t'as`-like forms that the tokenizer does not split) are not in the
  vocabulary.
* Names that are very common English words (`Will`, `King`, `Park`) are rejected from the French vocabulary.
* Capitalised-word statistics are biased by subtitles (capital letters after a line break inside a sentence).
