#!/usr/bin/env python3
"""Suricode 13. 12. 2026: vsak vnos Dependabota ima cooldown (default-days >= 7), da se sveze objavljen paket ne predlaga takoj."""
import re
import sys
from pathlib import Path

d = Path(__file__).resolve().parent.parent / ".github/dependabot.yml"
t = d.read_text(encoding="utf-8")
vnosi = re.findall(r"^  - package-ecosystem:", t, re.M)
napak = []
if not vnosi:
    napak.append("ni vnosov package-ecosystem")
bloki = re.split(r"(?m)^  - package-ecosystem:", t)[1:]
for b in bloki:
    m = re.search(r"cooldown:\s*\n\s+default-days:\s*(\d+)", b)
    ime = b.splitlines()[0].strip()
    if not m or int(m.group(1)) < 7:
        napak.append(f"{ime}: manjka cooldown z default-days >= 7")
if napak:
    print("NAPAKA: " + "; ".join(napak))
    sys.exit(1)
print(f"preveri_dependabot: OK ({len(bloki)} vnos)")
