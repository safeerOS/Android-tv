#!/usr/bin/env python3
"""Neodvisni pregled 13. 12. 2026 (najdba 1): noben proizvodni Keystore ne sme izbrisati kljuca ob vsaki napaki (kljucAliObnovi);
uporabljati je treba kljucObnoviSamoTrajno, ki brise samo ob ZNANO trajni napaki."""
import sys
from pathlib import Path

koren = Path(__file__).resolve().parent.parent / "src/main/kotlin"
napake = []
for p in koren.rglob("*.kt"):
    for st, vrstica in enumerate(p.read_text(encoding="utf-8").splitlines(), 1):
        if "kljucAliObnovi(" in vrstica and "fun <K" not in vrstica and not vrstica.lstrip().startswith(("*", "//", "/*")):
            napake.append(f"{p.relative_to(koren)}:{st}")
if napake:
    print("NAPAKA: kljucAliObnovi v proizvodni kodi: " + ", ".join(napake)); sys.exit(1)
print("preveri_kljuc_obnova: OK")
