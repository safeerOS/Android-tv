#!/usr/bin/env python3
"""Pregled 9. 12. 2026: vezava popravkov v kodi z Androidom (strukturno; vedenje pravil preizkusajo Kotlin preizkusi)."""
import pathlib, re, sys

KOREN = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv"


def telo(datoteka, zacetek):
    s = (KOREN / datoteka).read_text(encoding="utf-8")
    i = s.index(zacetek)
    k = re.search(r"\n    (?:private |internal )?fun |\n}", s[i + len(zacetek):])
    return s[i:i + len(zacetek) + (k.start() if k else len(s))]


PREVERBE = [
    ("N-L2 zeton ne sledi preusmeritvi", "os/LinkOdjemalec.kt", "private fun zgradi(", [".followRedirects(false)", ".followSslRedirects(false)"]),
    ("P-L3 API trgovin", "os/TrgovineAplikacij.kt", "private fun json(", ["PreusmeritevPravila.sledi", "instanceFollowRedirects = false"]),
    ("D-V2 glava samo prvotnemu gostitelju", "os/SpletniVir.kt", "private fun beri(", ["PreusmeritevPravila.sledi", "instanceFollowRedirects = false", "if (skrivne)"]),
    ("D-V3 stran toka", "os/SpletniVir.kt", "private fun beriHtmlToka(", ["PreusmeritevPravila.sledi", "instanceFollowRedirects = false"]),
    ("D-V1 DTD pred razclenjevalnikom", "os/DlnaPravila.kt", "private fun dokument(", ["require(!imaDtd(xml))"]),
    ("D-V1 meja odgovora zvocnika", "os/Zvocniki.kt", "private fun klic(", ["DlnaPravila.preberiOmejeno"]),
]

napake = 0
for ime, datoteka, zacetek, nizi in PREVERBE:
    try:
        t = telo(datoteka, zacetek)
        manjka = [n for n in nizi if n not in t]
    except ValueError:
        manjka = [zacetek]
    napake += bool(manjka)
    print(("PADLO " if manjka else "OK    ") + ime + (f" (manjka: {manjka})" if manjka else ""))
sys.exit(1 if napake else 0)
