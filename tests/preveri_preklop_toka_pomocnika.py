#!/usr/bin/env python3
"""Tok racunalnika (»pripravljen«), ki ne zacne teci, ne konca z napako: po roku predvaja TV sam (lastnik 14. 12. 2026)."""
import pathlib, sys
r = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/os"
t = (r / "GlasbaActivity.kt").read_text()
napake = []
for s in ("MagnetPravila.preklopiNaTv(GlasbaStoritev.trenutna()?.id == pr.id, GlasbaStoritev.deluje())",
          'torrentBrezRacunalnika(sk, naslov, magnet, datoteka, 0L, "tok_ne_tece", samoNaprava = TA_NAPRAVA)',
          "datoteka = datoteka)"):
    if s not in t: napake.append("manjka: " + s)
if "fun deluje()" not in (r / "GlasbaStoritev.kt").read_text(): napake.append("GlasbaStoritev.deluje manjka")
print("\n".join(napake) or "preklop toka pomocnika: v redu")
sys.exit(1 if napake else 0)
