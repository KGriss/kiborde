"""Static configuration: paths, sources, thresholds."""
from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path

CODE_DIR = Path(__file__).resolve().parent.parent
DATA_DIR = CODE_DIR / "data"  # curated word lists (versioned)

# Shared, git-ignored build directory (raw downloads, working files, final outputs).
BUILD_DATA = Path(
    os.environ.get("KIBORDE_BUILD_DATA", str(CODE_DIR.parent.parent / "build-data"))
)
# When this script runs inside a git worktree (.claude/worktrees/<name>/), the shared directory is the
# one of the main checkout; KIBORDE_BUILD_DATA overrides everything.
_parts = CODE_DIR.resolve().parts
if "worktrees" in _parts and ".claude" in _parts and "KIBORDE_BUILD_DATA" not in os.environ:
    BUILD_DATA = Path(*_parts[: _parts.index(".claude")]) / "build-data"

WORK_NAME = "work"  # sub-directory of BUILD_DATA for intermediate files (build.py --sample uses another)
OUT_NAME = "out"


def work_root() -> Path:
    return BUILD_DATA / WORK_NAME


def out_root() -> Path:
    return BUILD_DATA / OUT_NAME


OPUS_MONO = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/{lang}.txt.gz"
LEIPZIG = "https://downloads.wortschatz-leipzig.de/corpora/{name}.tar.gz"
TATOEBA = "https://downloads.tatoeba.org/exports/per_language/{lang3}/{lang3}_sentences.tsv.bz2"
LEXIQUE_URL = "https://www.lexique.org/databases/Lexique383/Lexique383.zip"
SCOWL_URL = "https://downloads.sourceforge.net/project/wordlist/SCOWL/2020.12.07/scowl-2020.12.07.tar.gz"


@dataclass(frozen=True)
class Source:
    name: str
    kind: str  # "conv" (conversational) or "written"
    fmt: str  # "opensubtitles" | "tatoeba" | "leipzig"
    url: str
    weight: int = 1  # integer repeat factor applied to the counts of this source
    keep_every: int = 1  # sampling stride (1 = keep every line)
    extra: dict = field(default_factory=dict, hash=False, compare=False)


@dataclass(frozen=True)
class Language:
    code: str
    lang3: str
    sources: tuple[Source, ...]
    n_test_conv: dict  # source name -> number of test sentences
    n_test_written: dict
    max_bigrams: int
    max_trigrams: int
    min_ngram_count: int = 3


FR = Language(
    code="fr",
    lang3="fra",
    sources=(
        # 106.8M lines in the file: stride 3 keeps ~35.6M lines (~300M tokens).
        Source("opensubtitles", "conv", "opensubtitles", OPUS_MONO.format(lang="fr"), 1, 3),
        Source("tatoeba", "conv", "tatoeba", TATOEBA.format(lang3="fra"), 1, 1),
        Source("leipzig_news", "written", "leipzig", LEIPZIG.format(name="fra_news_2023_1M"), 1, 1),
        Source("leipzig_wikipedia", "written", "leipzig", LEIPZIG.format(name="fra_wikipedia_2021_1M"), 1, 1),
        Source("leipzig_mixed", "written", "leipzig", LEIPZIG.format(name="fra_mixed_2009_1M"), 1, 1),
    ),
    n_test_conv={"opensubtitles": 2400, "tatoeba": 600},
    n_test_written={"leipzig_news": 667, "leipzig_wikipedia": 667, "leipzig_mixed": 666},
    max_bigrams=3_000_000,
    max_trigrams=3_000_000,
)

EN = Language(
    code="en",
    lang3="eng",
    sources=(
        Source("opensubtitles", "conv", "opensubtitles", OPUS_MONO.format(lang="en"), 1, 24),
        Source("tatoeba", "conv", "tatoeba", TATOEBA.format(lang3="eng"), 1, 1),
        Source("leipzig_news", "written", "leipzig", LEIPZIG.format(name="eng_news_2023_1M"), 1, 1),
        Source("leipzig_wikipedia", "written", "leipzig", LEIPZIG.format(name="eng_wikipedia_2016_1M"), 1, 1),
    ),
    n_test_conv={"opensubtitles": 2400, "tatoeba": 600},
    n_test_written={"leipzig_news": 1000, "leipzig_wikipedia": 1000},
    max_bigrams=1_500_000,
    max_trigrams=1_500_000,
)

LANGUAGES = {"fr": FR, "en": EN}

# Vocabulary selection thresholds (non-validated tokens).
MIN_COUNT_UNVALIDATED = 25
NEAR_TYPO_RATIO = 20  # candidate rejected if a validated word at edit distance 1 is this many times more frequent
MIN_COUNT_PER_SOURCE = 5
MIN_SOURCES_UNVALIDATED = 2
EN_MAX_UNSEEN_SIZE = 50  # English: dictionary words of a SCOWL size class above this need corpus evidence
WORKERS = 4
CHUNK_LINES = 200_000
