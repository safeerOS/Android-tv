#!/usr/bin/env python3
"""Zunaj Doma drsnik obreze otroke na svoje meje: ostra crta pod spodnjim prelivom (lastnik 14. 12. 2026)."""
import pathlib, sys
t = pathlib.Path(__file__).resolve().parent.parent.joinpath("src/main/kotlin/si/safeer/tv/os/GlasbaActivity.kt").read_text()
ok = "drsnik.clipChildren = razdelek != DOMOV" in t
print("rob kartic spodaj: v redu" if ok else "drsnik.clipChildren ni vezan na razdelek (ostra crta pod prelivom)")
sys.exit(0 if ok else 1)
