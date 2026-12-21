#!/usr/bin/env python3
"""Pocasen vir filma (21. 12. 2026): predvajalnik mora spremljati cakanje in preklopiti na rezervni tok."""
import pathlib, re, sys
O = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/os"
g = re.sub(r"(?m)//.*$", "", (O / "GlasbaStoritev.kt").read_text(encoding="utf-8"))
a = (O / "GlasbaActivity.kt").read_text(encoding="utf-8")
p = g[g.index("private fun preveriZastojFilma("):] if "private fun preveriZastojFilma(" in g else ""
p = p[:p.find("\n    }\n")]
pogoji = {
    "cakanje med filmom se spremlja": "STATE_BUFFERING -> if (zacelo && trenutna()?.video == true && !enaVZivo)" in g,
    "premor in prenos v zivo ne menjata vira": "!p.playWhenReady" in p and "enaVZivo" in p,
    "samo video z rezervo": ".video" in p and "ZastojFilma.rezerva(" in p,
    "nova vsebina in previjanje zacneta znova": "preskoki.clear(); zastojFilma.pocisti()" in g and "zastojFilma.previjanje()" in g,
    "po previjanju nazaj rezerva ne skoci na staro mesto": g.count("if (zacelo) p.currentPosition else maxOf(p.currentPosition, zacetekPoskusa)") == 1
        and "val mestoSredi = p.currentPosition" in g,
    "zaradi pocasnosti najvec ena menjava na film": "|| menjanoPocasen) return" in p and "menjanoPocasen = menjano\n" in g and "menjanoPocasen = false\n" in g,
    "pocasni tok ostane zadnja rezerva": "rezerve = rezerve + (enota to " in p,
    "torrent prek pomocnika se ne menja": "SprotnaPomoc.jeSprotniTok(enota)" in p,
    "ena sama straza": "removeCallbacksAndMessages(zastojFilma)" in p,
    "napaka in zastoj gresta po isti poti na rezervo": g.count("naRezervo(") == 3,
    "izbira toka bere stavnico tudi iz imena datoteke": a.count("TokIzbira.sStavnico(") == 3,
}
for opis, velja in pogoji.items(): print(("  OK   " if velja else "  NAPAKA ") + opis)
sys.exit(0 if all(pogoji.values()) else 1)
