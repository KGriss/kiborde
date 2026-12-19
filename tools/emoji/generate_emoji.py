#!/usr/bin/env python3
"""Génère app/src/main/assets/emoji/emoji.tsv pour Kiborde.

Sources (voir README.md) :
  - Unicode emoji-test.txt (ordre CLDR, groupes, statut fully-qualified)
  - CLDR annotations/fr.xml + annotationsDerived/fr.xml (noms et mots-clés français)
  - overrides_fr.tsv (mots-clés d'argot de messagerie ajoutés à la main)

Format de sortie (CONTRAT, lu aussi par le moteur de texte) :
  emoji<TAB>groupe<TAB>skinToneSupport(0|1)<TAB>nom_fr<TAB>mots-clés_fr (séparés par |)
Aucun emoji avec modificateur de teinte de peau n'est écrit : ils sont construits à l'exécution.

Usage : python3 tools/emoji/generate_emoji.py [--refresh]
"""
import re
import sys
import unicodedata
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
CACHE = HERE / ".cache"
OUT = ROOT / "app" / "src" / "main" / "assets" / "emoji" / "emoji.tsv"
BASES_OUT = OUT.with_name("modifier_bases.txt")

EMOJI_TEST_URL = "https://unicode.org/Public/emoji/latest/emoji-test.txt"
CLDR_BASE = "https://raw.githubusercontent.com/unicode-org/cldr/main/common"
SOURCES = {
    "emoji-test.txt": EMOJI_TEST_URL,
    "annotations-fr.xml": f"{CLDR_BASE}/annotations/fr.xml",
    "annotationsDerived-fr.xml": f"{CLDR_BASE}/annotationsDerived/fr.xml",
}

GROUPS = {
    "Smileys & Emotion": "smileys",
    "People & Body": "people",
    "Animals & Nature": "animals",
    "Food & Drink": "food",
    "Travel & Places": "travel",
    "Activities": "activities",
    "Objects": "objects",
    "Symbols": "symbols",
    "Flags": "flags",
}

FE0F = "️"
ZWJ = "‍"
# Mots vides français ignorés quand on éclate un nom en mots-clés (le nom complet reste cherchable).
STOPWORDS = {
    "le", "la", "les", "l", "de", "du", "des", "d", "un", "une", "au", "aux", "avec", "sans", "en",
    "et", "ou", "se", "sur", "sous", "dans", "par", "pour", "a", "à", "qui", "que", "son", "sa", "ses",
}
TONES = {chr(c) for c in range(0x1F3FB, 0x1F400)}


def fetch(name: str, refresh: bool) -> Path:
    CACHE.mkdir(exist_ok=True)
    path = CACHE / name
    if refresh or not path.exists():
        print(f"téléchargement {SOURCES[name]}", file=sys.stderr)
        with urllib.request.urlopen(SOURCES[name], timeout=60) as r:
            path.write_bytes(r.read())
    return path


def key(emoji: str) -> str:
    """Clé de recherche : sans U+FE0F (comme les cp de CLDR)."""
    return emoji.replace(FE0F, "")


def strip_tones(s: str) -> str:
    return "".join(c for c in s if c not in TONES)


def fold(text: str) -> str:
    """Minuscules, apostrophe droite, sans accents (œ -> oe)."""
    t = text.lower().replace("’", "'").replace("œ", "oe").replace("æ", "ae")
    t = unicodedata.normalize("NFD", t)
    return "".join(c for c in t if not unicodedata.combining(c))


def norm_kw(text: str) -> str:
    return " ".join(text.lower().replace("’", "'").split())


def parse_emoji_test(path: Path):
    entries = []  # (emoji, group, english_name)
    group = None
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("# group:"):
            group = line.split(":", 1)[1].strip()
            continue
        if not line or line.startswith("#"):
            continue
        m = re.match(r"^([0-9A-F ]+?)\s*;\s*([a-z-]+)\s*#\s*(\S+)\s+E[\d.]+\s+(.*)$", line)
        if not m:
            continue
        cps, status, emoji, name = m.groups()
        if status != "fully-qualified" or group not in GROUPS:
            continue
        entries.append((emoji, GROUPS[group], name))
    return entries


def parse_annotations(path: Path):
    """cp(key) -> (tts, [keywords])"""
    kws, tts = {}, {}
    root = ET.parse(path).getroot()
    for a in root.iter("annotation"):
        cp = a.get("cp")
        text = (a.text or "").strip()
        if a.get("type") == "tts":
            tts[cp] = text
        else:
            kws[cp] = [norm_kw(k) for k in text.split("|") if k.strip()]
    return kws, tts


def load_overrides():
    out = {}
    for line in (HERE / "overrides_fr.tsv").read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        emoji, kws = line.split("\t", 1)
        out[key(emoji)] = [norm_kw(k) for k in kws.split("|") if k.strip()]
    return out


def main():
    refresh = "--refresh" in sys.argv
    entries = parse_emoji_test(fetch("emoji-test.txt", refresh))
    kw_a, tts_a = parse_annotations(fetch("annotations-fr.xml", refresh))
    kw_d, tts_d = parse_annotations(fetch("annotationsDerived-fr.xml", refresh))
    overrides = load_overrides()

    # Emoji dont une variante avec teinte existe dans le fichier -> skinToneSupport = 1
    toned_bases = set()
    modifier_bases = set()  # points de code qui reçoivent une teinte (Emoji_Modifier_Base effectivement utilisés)
    for emoji, _, _ in entries:
        if any(c in TONES for c in emoji):
            toned_bases.add(key(strip_tones(emoji)))
            for i, c in enumerate(emoji):
                if c in TONES and i > 0:
                    modifier_bases.add(ord(emoji[i - 1]))

    lines, missing, used_overrides = [], 0, set()
    for emoji, group, en_name in entries:
        if any(c in TONES for c in emoji):
            continue
        k = key(emoji)
        # CLDR retire parfois aussi U+FE0F dans les séquences ZWJ : on essaie plusieurs formes.
        candidates = [k, emoji, emoji.replace(FE0F + ZWJ, ZWJ)]
        name = kws = None
        for c in candidates:
            if name is None:
                name = tts_a.get(c) or tts_d.get(c)
            if kws is None:
                kws = kw_a.get(c) or kw_d.get(c)
        if name is None:
            missing += 1
            name = en_name
        name = name.replace("’", "'")
        # Les mots-clés manuels viennent EN PREMIER : le classement de la recherche favorise les
        # mots-clés placés tôt (ex. « mdr » -> 😂 avant 😄).
        words = list(overrides.get(k, []))
        words.extend(kws or [])
        # Mots du nom (et nom complet).
        name_l = norm_kw(name)
        words.append(name_l)
        words.extend(w for w in re.findall(r"[^\W_]+(?:'[^\W_]+)*", name_l) if w not in STOPWORDS)
        if k in overrides:
            used_overrides.add(k)
        # Dédoublonnage + variantes sans accent.
        seen, final = set(), []
        for w in words:
            w = w.strip()
            if not w or "\t" in w or "|" in w:
                continue
            for variant in (w, fold(w)):
                if variant not in seen:
                    seen.add(variant)
                    final.append(variant)
        tone = 1 if k in toned_bases else 0
        lines.append("\t".join([emoji, group, str(tone), name, "|".join(final)]))

    unused = [o for o in overrides if o not in used_overrides]
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    BASES_OUT.write_text("".join(f"{cp:X}\n" for cp in sorted(modifier_bases)), encoding="utf-8")
    print(f"{len(lines)} emoji écrits dans {OUT} ({OUT.stat().st_size // 1024} Kio)", file=sys.stderr)
    print(f"noms français manquants (repli anglais) : {missing}", file=sys.stderr)
    if unused:
        print(f"overrides sans emoji correspondant ({len(unused)}) : {' '.join(unused)}", file=sys.stderr)


if __name__ == "__main__":
    main()
