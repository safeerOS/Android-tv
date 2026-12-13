#!/usr/bin/env python3
"""Neodvisni pregled 13. 12. 2026: povezave, ki jih enotni preizkusi ne dosezejo (koda Androida). Brez njih se napake vrnejo tiho."""
import sys
from pathlib import Path

k = Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv"
pogoji = [
    ("os/LahkiWebViewPool.kt", "piskotkiPred.clear()", "posnetek piskotkov se ob unicenju pogleda pobrise (1)"),
    ("MainActivity.kt", "tabManager.pocistiZavihke(tudiPodatke)", "ciscenje zgodovine zadene tudi odprte zavihke (2a)"),
    ("os/TorBox.kt", "TorBoxFilter.pozabiVse()", "zamenjava/pozaba kljuca TorBox izprazni zapise filtra (3b)"),
    ("os/TorBox.kt", "DebridPravila.kosiZaPreverbo(hashi)", "checkcached v kosih po 100 (3c)"),
]
napake = [o for d, n, o in pogoji if n not in (k / d).read_text(encoding="utf-8")]
if "pozabiVse()" not in (k / "os/TorBox.kt").read_text(encoding="utf-8").split("fun pozabiKljuc")[1][:200]:
    napake.append("pozabiKljuc ne izprazni zapisov filtra (3b)")
if napake:
    print("NAPAKA: " + "; ".join(napake)); sys.exit(1)
print("preveri_pregled_svetovalca: OK")
