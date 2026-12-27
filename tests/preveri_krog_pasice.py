#!/usr/bin/env python3
"""Lastnik 27. 12. 2026: vprasanje Dovoli / Zavrni je tudi v brskalniku in na domacem zaslonu tablice."""
import pathlib, sys
J = pathlib.Path(__file__).resolve().parent.parent / "src"
def b(p): return (J / p).read_text(encoding="utf-8")
M = b("main/kotlin/si/safeer/tv/MainActivity.kt")
ZAHTEVE = [(p, b(p), n) for p in ("main/kotlin/si/safeer/tv/os/OsActivity.kt", "main/kotlin/si/safeer/tv/MainActivity.kt",
    "tablica/kotlin/si/safeer/tv/tablica/DomovTabletActivity.kt") for n in ("KrogPasice.pripni(this)", "KrogPasice.odpni(this)")]
ZAHTEVE += [("SafeerAplikacija", b("main/kotlin/si/safeer/tv/SafeerAplikacija.kt"), '"brskalnik")) si.safeer.tv.os.KrogVrnitev.zacni()'),
    ("tipke daljinca", M, "PredajaObvestilo.imaFokus()) return super.dispatchKeyEvent(event)"),
    ("takojsnja potrditev", b("main/kotlin/si/safeer/tv/os/KrogVrnitev.kt"), "CastReceiverService.instance?.posljiSporocilo(")]
napake = [f"{kje}: manjka {n}" for kje, s, n in ZAHTEVE if n not in s]
print("\n".join(napake) or "preveri_krog_pasice: OK")
sys.exit(1 if napake else 0)
