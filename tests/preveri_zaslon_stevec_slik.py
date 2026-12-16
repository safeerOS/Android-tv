#!/usr/bin/env python3
"""Stevec slik v dekoderju steje samo rezine (16. 12. 2026): z AUD/SEI je rasel brez konca in pravilo zastoja je veljalo vedno."""
import pathlib, sys
k = (pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/os/ZaslonOdjemalec.kt").read_text(encoding="utf-8")
napake = []
if "if (zastavice == 0 && vsebujePrvoRezino(vir, od, do_)) slikNoter++" not in k: napake.append("slikNoter ne steje prve rezine slike")
if "if (zastavice == 0) slikNoter++" in k: napake.append("slikNoter se steje vse enote")
for n in napake: print("NAPAKA", n)
print("stevec slik: v redu" if not napake else "PADLO")
sys.exit(1 if napake else 0)
