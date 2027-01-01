#!/usr/bin/env python3
"""Génère app/src/main/assets/emoji/emoji.tsv pour Kiborde.

Sources (voir README.md) :
  - Unicode emoji-test.txt (ordre CLDR, groupes, statut fully-qualified)
  - CLDR annotations/fr.xml + annotationsDerived/fr.xml (noms et mots-clés français)
  - CLDR annotations/en.xml + annotationsDerived/en.xml (noms et mots-clés anglais)
  - overrides_fr.tsv (mots-clés d'argot de messagerie ajoutés à la main)

Format de sortie (CONTRAT, lu aussi par le moteur de texte) :
  emoji<TAB>groupe<TAB>skinToneSupport(0|1)<TAB>nom_fr<TAB>mots-clés_fr<TAB>mots-clés_en (séparés par |)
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
    "annotations-en.xml": f"{CLDR_BASE}/annotations/en.xml",
    "annotationsDerived-en.xml": f"{CLDR_BASE}/annotationsDerived/en.xml",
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
STOPWORDS_EN = {"a", "an", "the", "of", "with", "without", "and", "or", "in", "on", "at", "to", "for", "from", "by", "no", "not"}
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


def keywords(words, name, stopwords):
    """Mots-clés, puis nom complet et mots du nom ; dédoublonnés, chacun suivi de sa version sans accent."""
    name = norm_kw(name)
    words = [*words, name, *(w for w in re.findall(r"[^\W_]+(?:'[^\W_]+)*", name) if w not in stopwords)]
    final = {}
    for w in words:
        w = w.strip()
        if w and "\t" not in w and "|" not in w:
            final[w] = final[fold(w)] = None
    return list(final)


def lookup(cps, *tables):
    """Première entrée de [tables] pour l'une des formes [cps] d'un emoji."""
    return next((t[c] for c in cps for t in tables if t.get(c)), None)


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
    en_kw_a, en_tts_a = parse_annotations(fetch("annotations-en.xml", refresh))
    en_kw_d, en_tts_d = parse_annotations(fetch("annotationsDerived-en.xml", refresh))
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
        name = lookup(candidates, tts_a, tts_d)
        if name is None:
            missing += 1
            name = en_name
        name = name.replace("’", "'")
        # Les mots-clés manuels viennent EN PREMIER : le classement de la recherche favorise les
        # mots-clés placés tôt (ex. « mdr » -> 😂 avant 😄).
        french = keywords([*overrides.get(k, []), *(lookup(candidates, kw_a, kw_d) or [])], name, STOPWORDS)
        # Ceux de CLDR sont par ordre alphabétique : le nom passe devant, c'est le meilleur.
        name_en = lookup(candidates, en_tts_a, en_tts_d) or en_name
        english = keywords([name_en.lower(), *(lookup(candidates, en_kw_a, en_kw_d) or [])], name_en, STOPWORDS_EN)
        if k in overrides:
            used_overrides.add(k)
        tone = 1 if k in toned_bases else 0
        lines.append("\t".join([emoji, group, str(tone), name, "|".join(french), "|".join(english)]))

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
