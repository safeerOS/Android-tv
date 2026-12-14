#!/usr/bin/env python3
"""Drsnik spodaj obreze na svojo mejo (preliv jo zakrije): ostra crta pod prelivom v Domu in Videu (lastnik 14. 12. 2026)."""
import pathlib, sys
t = pathlib.Path(__file__).resolve().parent.parent.joinpath("src/main/kotlin/si/safeer/tv/os/GlasbaActivity.kt").read_text()
napake = []
if "override fun dispatchDraw(canvas: android.graphics.Canvas)" not in t: napake.append("drsnik ne obreze spodnjega roba (dispatchDraw)")
if "scrollY + height).toFloat())" not in t: napake.append("spodnja meja obreza ni meja drsnika")
if "drsnik.clipChildren = razdelek != DOMOV" in t: napake.append("stari nedelujoci poskus (clipChildren po razdelku) je se v kodi")
print("\n".join(napake) or "rob kartic spodaj: v redu")
sys.exit(1 if napake else 0)
