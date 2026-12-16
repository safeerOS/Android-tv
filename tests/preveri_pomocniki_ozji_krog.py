#!/usr/bin/env python3
"""Pomocniki za torrent iz medijskega centra so samo naprave ozjega kroga (lastnik 16. 12. 2026)."""
import pathlib, re, sys
t = pathlib.Path(__file__).resolve().parent.parent.joinpath("src/main/kotlin/si/safeer/tv/os/GlasbaActivity.kt").read_text()
napake = []
for ime in ("napraveZaTorrent", "racunalnikiZaPomoc"):
    m = re.search(r"private fun %s\(\)[^\n]*\n(.*?)\n    }?\n" % ime, t, re.S)
    telo = t[t.index("private fun %s()" % ime):][:900]
    if "OzjiKrog.samoKrog(this" not in telo:
        napake.append("%s ne filtrira po ozjem krogu" % ime)
print("\n".join(napake) or "pomocniki torrenta: samo ozji krog, v redu")
sys.exit(1 if napake else 0)
