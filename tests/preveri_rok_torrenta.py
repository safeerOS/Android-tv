#!/usr/bin/env python3
"""Dolgi rok branja torrenta velja samo za skladbo z lokalnim tokom torrenta, ne za vso vrsto (CodeRabbit, 14. 12. 2026)."""
import pathlib, sys
t = pathlib.Path(__file__).resolve().parent.parent.joinpath("src/main/kotlin/si/safeer/tv/os/GlasbaStoritev.kt").read_text()
napake = []
if "seznam.any { MagnetPravila.jeLokalniTorrentTok" in t:
    napake.append("rok branja torrenta se spet dolocil za vso vrsto (seznam.any)")
if "if (MagnetPravila.jeLokalniTorrentTok(sk.zvok)) return tovarnaTorrent" not in t:
    napake.append("tovarnaZa ne izbere tovarnaTorrent po skladbi")
if t.count("ROK_BRANJA_TORRENTA_MS") != 1:
    napake.append("ROK_BRANJA_TORRENTA_MS mora biti uporabljen natanko enkrat (tovarnaTorrent)")
print("\n".join(napake) or "rok torrenta po skladbi: v redu")
sys.exit(1 if napake else 0)
