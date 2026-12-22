"""Downloads and streaming of the raw sources."""
from __future__ import annotations

import bz2
import io
import subprocess
import tarfile
import zipfile
from pathlib import Path
from typing import Iterator

from . import config as C


def curl(url: str, dest: Path) -> Path:
    """Downloads ``url`` to ``dest`` (resumable, atomic)."""
    if dest.exists():
        return dest
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_suffix(dest.suffix + ".part")
    print(f"[download] {url} -> {dest}", flush=True)
    subprocess.run(["curl", "-fL", "--retry", "5", "--retry-delay", "5", "-C", "-", "-o", str(tmp), url],
                   check=True)
    tmp.rename(dest)
    return dest


def raw_dir(lang: C.Language) -> Path:
    return C.BUILD_DATA / "raw" / lang.code


def stream_gz_lines(url: str) -> Iterator[bytes]:
    """Streams a remote .gz text file line by line without storing it (curl | gzip -dc)."""
    cmd = f"set -o pipefail; curl -sfL --retry 5 --retry-delay 5 '{url}' | gzip -dc"
    proc = subprocess.Popen(["bash", "-c", cmd], stdout=subprocess.PIPE, bufsize=1 << 20)
    assert proc.stdout is not None
    finished = False
    try:
        yield from proc.stdout
        finished = True
    finally:
        proc.stdout.close()
        status = proc.wait()
        # A reader that stops early closes the pipe: only a stream read to its end must have succeeded.
        if finished and status != 0:
            raise RuntimeError(f"download interrupted: {url}")


def iter_leipzig_sentences(tar_path: Path) -> Iterator[str]:
    """Yields the sentences of a Leipzig corpus archive (``*-sentences.txt``: ``id<TAB>sentence``)."""
    with tarfile.open(tar_path, "r:gz") as tf:
        for member in tf:
            if member.name.endswith("-sentences.txt"):
                f = tf.extractfile(member)
                assert f is not None
                for raw in io.TextIOWrapper(f, encoding="utf-8", errors="replace", newline="\n"):
                    parts = raw.rstrip("\n").split("\t", 1)
                    if len(parts) == 2:
                        yield parts[1]
                return
    raise RuntimeError(f"no sentences file in {tar_path}")


def iter_tatoeba_sentences(bz2_path: Path) -> Iterator[str]:
    """Yields the sentences of a Tatoeba per-language export (``id<TAB>lang<TAB>text``)."""
    with bz2.open(bz2_path, "rt", encoding="utf-8", errors="replace", newline="\n") as f:
        for raw in f:
            parts = raw.rstrip("\n").split("\t", 2)
            if len(parts) == 3:
                yield parts[2]


def lexique_path() -> Path:
    """Downloads Lexique 3.83 and returns the path of the extracted TSV."""
    d = C.BUILD_DATA / "raw" / "fr" / "lexique"
    tsv = d / "Lexique383.tsv"
    if tsv.exists():
        return tsv
    zpath = curl(C.LEXIQUE_URL, C.BUILD_DATA / "raw" / "fr" / "Lexique383.zip")
    d.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(zpath) as z:
        for name in z.namelist():
            if name.endswith("Lexique383.tsv") and "__MACOSX" not in name:
                tsv.write_bytes(z.read(name))
            elif name.endswith(("CC.BY.SA.txt", "README-Lexique.txt")) and "__MACOSX" not in name:
                (d / Path(name).name).write_bytes(z.read(name))
    return tsv


def ensure_source(lang: C.Language, src: C.Source) -> Path | None:
    """Downloads the source if it is a regular file (OpenSubtitles is streamed instead)."""
    if src.fmt == "opensubtitles":
        return None
    suffix = ".tar.gz" if src.fmt == "leipzig" else ".tsv.bz2"
    return curl(src.url, raw_dir(lang) / f"{src.name}{suffix}")


def iter_source_lines(lang: C.Language, src: C.Source) -> Iterator[str]:
    """Yields raw text lines of a source (already sampled with ``src.keep_every``)."""
    if src.fmt == "opensubtitles":
        for i, raw in enumerate(stream_gz_lines(src.url)):
            if i % src.keep_every == 0:
                yield raw.decode("utf-8", errors="replace").rstrip("\n")
        return
    path = ensure_source(lang, src)
    assert path is not None
    it = iter_leipzig_sentences(path) if src.fmt == "leipzig" else iter_tatoeba_sentences(path)
    for i, line in enumerate(it):
        if i % src.keep_every == 0:
            yield line
