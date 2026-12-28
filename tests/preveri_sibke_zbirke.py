#!/usr/bin/env python3
"""Sibka ali socasna zbirka lahko edini vnos izgubi med stetjem in branjem (cistilec pomnilnika, druga nit).

Kotlinov toList() pri velikosti 1 klice iterator().next() brez hasNext(): 26. 12. 2026 se je Medijski center zato sesul
(NoSuchElementException v GlasbaActivity.uskladiSlike). Enako sorted*, take, toSet in first. Prepis z .map { it } (tudi filter, for, minBy) vsakic vprasa hasNext() in je varen.
"""
import pathlib
import re
import sys

KOREN = pathlib.Path(__file__).resolve().parent.parent / "src/main"
POLJE = re.compile(r"\b(?:val|var)\s+(\w+)[^\n=]*=[^\n]*(?:WeakHashMap|ConcurrentHashMap|newKeySet|CopyOnWriteArraySet)\b")
NEVARNO = r"\b%s(?:\.(?:entries|keys|values))?\s*\.(?:toList|toSet|toMap|toMutable\w+|first|last|single|random|elementAt|take|reversed|sorted\w*|iterator\(\)\.next)\b"


def najdi(besedilo):
    koda = re.sub(r"/\*.*?\*/", lambda m: "\n" * m[0].count("\n"), besedilo, flags=re.S)
    koda = re.sub(r"(?m)(^|\s)//.*$", r"\1", koda)
    return [(koda.count("\n", 0, m.start()) + 1, m[0]) for ime in set(POLJE.findall(koda)) for m in re.finditer(NEVARNO % ime, koda)]


assert najdi("private val s = java.util.WeakHashMap<A, B>()\nfor (x in s.entries.toList()) {}"), "preverba ne najde znane napake"
assert najdi("private val s = java.util.WeakHashMap<A, B>()\n// opomba\ns.entries.toList()")[0][0] == 3, "komentar premakne vrstice"
assert not najdi("private val s = java.util.WeakHashMap<A, B>()\nfor (x in s.entries.map { it.key to it.value }) {}")

datoteke = [p for p in KOREN.rglob("*.kt") if re.search("WeakHashMap|ConcurrentHashMap|newKeySet|CopyOnWriteArraySet", p.read_text(encoding="utf-8"))]
assert datoteke, "ni nobene datoteke s sibko zbirko: preverba ne meri nicesar"
napake = [f"{p.relative_to(KOREN)}:{v}: {k}" for p in datoteke for v, k in najdi(p.read_text(encoding="utf-8"))]
for n in napake:
    print("  NAPAKA sibka zbirka:", n)
print("NAPAK: %d" % len(napake) if napake else "VSE OK")
sys.exit(1 if napake else 0)
