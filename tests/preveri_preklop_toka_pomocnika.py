#!/usr/bin/env python3
"""Lastnik 14. 12. 2026: tok racunalnika, ki se v 30 s ni NIKOLI zacel, preklopi na TV; premor ali nalaganje po zacetku ne."""
import pathlib, sys
r = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/os"
t = (r / "GlasbaActivity.kt").read_text()
d = (r / "GlasbaStoritev.kt").read_text()
napake = []
for s in ("MagnetPravila.preklopiNaTv(GlasbaStoritev.trenutna()?.id == pr.id, GlasbaStoritev.steklo(pr.id))",
          'opozoriPredRojem(magnet, zapriPredvajalnik = true) { torrentBrezRacunalnika(sk, naslov, magnet, datoteka, 0L, "tok_ne_tece", samoNaprava = TA_NAPRAVA, naslednji = naslednji) }',
          "datoteka = datoteka, naslednji = naslednji)", "GlasbaStoritev.ponastaviSteklo()"):
    if s not in t: napake.append("manjka: " + s)
if "fun deluje()" in d: napake.append("deluje() (trenutni isPlaying) spet obstaja: premor bi sprozil preklop")
if "stekloZa = trenutna()?.id" not in d: napake.append("stekloZa se ne zapise ob prvem predvajanju")
if "fun steklo(id: String)" not in d: napake.append("steklo(id) manjka")
print("\n".join(napake) or "preklop toka pomocnika: v redu")
sys.exit(1 if napake else 0)
