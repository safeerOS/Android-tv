#!/usr/bin/env python3
"""Neodvisni pregled 9. 12. 2026 (Android-tv 37399ccc): strukturne preverbe popravkov. Brez popravka pade."""
import pathlib
import sys

KOREN = pathlib.Path(__file__).resolve().parent.parent
SRC = KOREN / "src/main/kotlin/si/safeer/tv"
napak = 0


def preveri(opis, pogoj):
    global napak
    print(("  OK   " if pogoj else "FAIL   ") + opis)
    napak += 0 if pogoj else 1


dostop = (SRC / "cast/Dostop.kt").read_text(encoding="utf-8")
app = (SRC / "SafeerAplikacija.kt").read_text(encoding="utf-8")
# A-H1: TV zrcali telefonsko zascito pred ponarejenim starim »dodano«.
preveri("A-H1: Dostop vklopi znaniObvezni", "DostopShramba.znaniObvezni = true" in dostop)
preveri("A-H1: Dostop.zapomniZnane zapise znane kljuce", "fun zapomniZnane(" in dostop and 'KLJUC_ZNANI = "znani_ob_uvedbi"' in dostop)
i = app.find("Dostop.zapomniZnane(this)")
preveri("A-H1: zapomniZnane je prvi klic v Application.onCreate (pred super in Linkom)", 0 <= i < app.find("super.onCreate()"))

dat = (SRC / "link/DatotekeStreznik.kt").read_text(encoding="utf-8")
j = dat.find("private fun zetonVelja(")
telo = dat[j:dat.find("\n    }\n", j)]
# A-H2: tokova brez deljenja po odvzemu dostopa ne odpirata novih tokov.
preveri("A-H2: zetonVelja preveri dostop tudi brez zahtevaDeljenje", "if (ctx != null && !zahtevaDeljenje)" in telo and "Zmoznost.PREDVAJALNIK" in telo)

print("PREGLED TV 0912: OK" if not napak else f"PREGLED TV 0912: {napak} napak")
sys.exit(1 if napak else 0)
