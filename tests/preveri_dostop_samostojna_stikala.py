#!/usr/bin/env python3
"""Lastnik 16. 12. 2026: stiri stikala v oknu »Kaj sme <naprava>« so samostojna - datotek in zaslona ne siljamo ob drugih zmoznostih."""
import pathlib, sys
r = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv"
napake = []
for f in ("os/NapraveActivity.kt", "cast/DostopShramba.kt", "cast/DostopPravila.kt"):
    if "DostopPravila.ozjiKrog(" in (r / f).read_text() or "fun ozjiKrog(dano" in (r / f).read_text():
        napake.append(f + ": spet sili datoteke in zaslon (ozjiKrog)")
n = (r / "os/NapraveActivity.kt").read_text()
if "izbrano[i] = da }" not in n: napake.append("stikalo se ne nastavi samo")
if "setItemChecked(j, mora)" in n: napake.append("okno spet samo prekljukava stikala")
zz = (r / "link/ZaupanjeZaslona.kt").read_text()
if "vKrogu(ctx, id) && imaZaslon(ctx, id)" not in zz: napake.append("Vedno dovoli velja tudi brez ZASLON")
if "ZASLON in z   // brez ZASLON zaupanje ne ostane" not in zz: napake.append("pocisti ne brise zaupanja ob odvzemu ZASLON")
print("\n".join(napake) or "stikala dostopa: samostojna, v redu")
sys.exit(1 if napake else 0)
