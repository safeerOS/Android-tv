#!/usr/bin/env python3
"""Drsnik spodaj obreze na svojo mejo (preliv jo zakrije): ostra crta pod prelivom v Domu in Videu (lastnik 14. 12. 2026)."""
import pathlib, sys
t = pathlib.Path(__file__).resolve().parent.parent.joinpath("src/main/kotlin/si/safeer/tv/os/GlasbaActivity.kt").read_text()
napake = []
if "override fun dispatchDraw(canvas: android.graphics.Canvas)" not in t: napake.append("drsnik ne obreze spodnjega roba (dispatchDraw)")
if "scrollY + height).toFloat())" not in t: napake.append("spodnja meja obreza ni meja drsnika")
if "drsnik.clipChildren = razdelek != DOMOV" in t: napake.append("stari nedelujoci poskus (clipChildren po razdelku) je se v kodi")
if "val vrh = if (scrollY <= 0) scrollY - 10_000f else (scrollY - if (isInTouchMode) 0 else dp(8)).toFloat()" not in t or "clipRect(scrollX - 10_000f, vrh," not in t:
    napake.append("med drsenjem se vsebina rise cez naslov strani (26. 12. 2026)")
if "if (isInTouchMode && t == zadnje && top < drsnik.scrollY) return false" not in t:
    napake.append("iskalno polje po potegu s prstom vrne seznam na vrh (26. 12. 2026)")
print("\n".join(napake) or "rob kartic spodaj: v redu")
sys.exit(1 if napake else 0)
