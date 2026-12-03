#!/usr/bin/env python3
"""Builds app/src/main/assets/verses.json for "verse of the day".

The Quran text and translations are copied verbatim from the quran-json package
(https://github.com/risan/quran-json, v3.1.2), which takes:
  - Arabic (Uthmani script) from The Noble Qur'an Encyclopedia (quranenc.com)
  - English by Saheeh International, from tanzil.net
  - Urdu by Abul A'la Maududi, from tanzil.net
Nothing is typed, edited or generated: only the references in curated_verses.txt are chosen by hand.

Usage: python3 tools/build_verses.py [path/to/quran-json/package]
Without a path, the package tarball is downloaded from the npm registry.
"""
import io, json, os, sys, tarfile, urllib.request

VERSION = "3.1.2"
TARBALL = f"https://registry.npmjs.org/quran-json/-/quran-json-{VERSION}.tgz"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def load(package_dir, name):
    if package_dir:
        with open(os.path.join(package_dir, "dist", name), encoding="utf-8") as f:
            return json.load(f)
    return json.load(load.tar.extractfile(f"package/dist/{name}"))


def main():
    package_dir = sys.argv[1] if len(sys.argv) > 1 else None
    if not package_dir:
        data = urllib.request.urlopen(TARBALL, timeout=120).read()
        load.tar = tarfile.open(fileobj=io.BytesIO(data))
    en, ur = load(package_dir, "quran_en.json"), load(package_dir, "quran_ur.json")

    verses = []
    with open(os.path.join(ROOT, "tools", "curated_verses.txt"), encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            surah, ayahs = line.split(":")
            first, last = (int(x) for x in (ayahs.split("-") + [ayahs])[:2])
            ch_en, ch_ur = en[int(surah) - 1], ur[int(surah) - 1]
            assert ch_en["id"] == int(surah) and 1 <= first <= last <= ch_en["total_verses"], line
            sel_en = ch_en["verses"][first - 1:last]
            sel_ur = ch_ur["verses"][first - 1:last]
            assert [v["id"] for v in sel_en] == list(range(first, last + 1)), line
            assert [v["text"] for v in sel_en] == [v["text"] for v in sel_ur], line
            verses.append({
                "surah": int(surah),
                "first": first,
                "last": last,
                "surahArabic": ch_en["name"],
                "surahName": ch_en["transliteration"],
                "arabic": [v["text"] for v in sel_en],
                "english": [v["translation"] for v in sel_en],
                "urdu": [v["translation"] for v in sel_ur],
            })

    out = {
        "source": f"quran-json {VERSION} (CC BY-SA 4.0)",
        "arabic": "Uthmani text, The Noble Qur'an Encyclopedia (quranenc.com)",
        "english": "Saheeh International, via tanzil.net",
        "urdu": "Abul A'la Maududi, via tanzil.net",
        "verses": verses,
    }
    path = os.path.join(ROOT, "app", "src", "main", "assets", "verses.json")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
    print(f"wrote {len(verses)} verses to {path}")


if __name__ == "__main__":
    main()
