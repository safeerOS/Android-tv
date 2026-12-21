#!/usr/bin/env python3
"""Link na TV (21. 12. 2026): branje z omrezja ne sme cakati dekoderja - TV je nehal brati, racunalnik je po 5 s koncal sejo."""
import pathlib, re, sys
k = (pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/os/ZaslonOdjemalec.kt").read_text(encoding="utf-8")
k = re.sub(r"(?m)//.*$", "", re.sub(r"/\*.*?\*/", "", k, flags=re.S))
branje = k[k.index("while (tece) {\n            podatkovni.readFully(glava)"):k.index("val prejOstanek = ostanek.size")]
pogoji = {
    "bralna nit celo sliko samo odda v vrsto": "vrsta.dodaj(" in branje and "posljiNal(" not in branje and "dequeueInputBuffer" not in branje,
    "izguba zahteva kljucno sliko": re.search(r"if \(!vrsta\.dodaj\(.*?zahtevajKljucni\(ZaslonKljucniOkvir\.Razlog\.IZGUBA_PAKETA\)", branje, re.S) is not None,
    "napaka dekoderja konca sejo": "napakaVnosa.get()?.let { throw it }" in branje and "val napakaVnosa = java.util.concurrent.atomic.AtomicReference<Throwable>()" in k,
    "konec seje zapre vrsto in pocaka nit": re.search(r"finally \{\s*vnosTece = false\s*vrsta\.zapri\(\).*?\.join\(", k, re.S) is not None,
    "konec seje ustavi cakanje na vhod dekoderja pred join": re.search(r"finally \{\s*vnosTece = false.*?\.join\(", k, re.S) is not None and "ZaslonVhod.cakaj({ tece && vnosTece }" in k,
    "napaka sredi praznjenja vrne izhodne medpomnilnike": re.search(r"private fun izprazni\(.*?finally \{.*?releaseOutputBuffer\(", k, re.S) is not None,
    "izris ob sunku po ZaslonVhod.izpusti": "ZaslonVhod.izpusti(" in k and "releaseOutputBuffer(i, false)" in k,
}
for opis, velja in pogoji.items(): print(("  OK   " if velja else "  NAPAKA ") + opis)
sys.exit(0 if all(pogoji.values()) else 1)
