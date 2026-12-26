#!/usr/bin/env python3
"""Tekma torrentov na pomocniku (lastnik 16. 12. 2026): eno soglasje o roju za vse tri, poraznike se pospravi, tuj prenos se ne brise."""
import pathlib, sys
r = pathlib.Path(__file__).resolve().parent.parent
t = (r / "src/main/kotlin/si/safeer/tv/os/GlasbaActivity.kt").read_text()
napake = []
for s in ("opozoriPredRojem(t.url, zapriPredvajalnik = preklop.poOknu().stariId.isNotEmpty(), skupina = if (tekma) tekmeci.map { it.first } else emptyList())",
          "naslednji = if (tekma) null else naslednji",   # rezerve so ze v tekmi: noben torrent se ne poskusi dvakrat
          "MagnetActivity.potrjenP2p.containsAll(hashi)", "MagnetActivity.potrjenP2p.addAll(hashi)",
          "zmaga.compareAndSet(false, true)", "pospraviPoraznike(r, tek.map { it.first }, magnet, prejSeznam.get())",
          't.has("id") && MagnetPravila.poraznikZaBrisanje(',
          "if (prej == null) return", "if (h in prej || h in ZMAGOVALCI_TEKEM) continue",   # tujega in prej obstojecega ne brisemo
          "pospraviPoraznike(r, tek.map { it.first }, null, prejSeznam.get())",          # pospravi tudi ob neuspehu vseh treh
          "postDelayed({ krog() }, 150_000)", ".filter { (MagnetMotor.hash(it.url) ?: btih(it.url)) != null }"):
    if s not in t: napake.append("manjka: " + s)
for jezik in ("values", "values-en", "values-sl", "values-de", "values-es", "values-fr", "values-it"):
    if 'name="magnet_p2p_opis_vec"' not in (r / "res" / jezik / "magnet_strings.xml").read_text():
        napake.append("manjka besedilo soglasja za vec torrentov: " + jezik)
print("\n".join(napake) or "tekma torrentov: v redu")
sys.exit(1 if napake else 0)
