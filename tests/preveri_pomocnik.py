#!/usr/bin/env python3
"""Pretvarjanje na drugi napravi (preverba opomb 27. 12. 2026): odpoved pomocnika sredi posnetka zamenja pomocnika,
pomocnik pa dobi jezik sledi, ki igra. Android razredov JVM preizkusi ne prevedejo, zato preverimo vezave v viru."""
import pathlib, sys

os_dir = pathlib.Path(__file__).resolve().parents[1] / "src/main/kotlin/si/safeer/tv/os"
storitev = (os_dir / "GlasbaStoritev.kt").read_text(encoding="utf-8")
zaslon = (os_dir / "PredvajanjeActivity.kt").read_text(encoding="utf-8")
konec = storitev.split("SprotnaPomoc.vprasajKonec(", 1)[-1].split("SprotnaPomocPravila.PoToku.CAKAJ", 1)[0][:900]
napake = []
if "obOdpovediToka?.invoke()" not in konec:
    napake.append("odpoved pomocnika sredi posnetka samo ustavi predvajanje")
for k in ("GlasbaStoritev.obOdpovediToka = ", "GlasbaStoritev.obOdpovediToka = null", "private fun zamenjajPomocnika("):
    if k not in zaslon:
        napake.append("zaslon predvajanja: manjka " + k)
if "SprotnaPomocPravila.jeziki(" not in zaslon:
    napake.append("pomocnik ne dobi jezika sledi, ki igra")
link = os_dir.parent / "link"
if 'startsWith("rmnet")' not in (link / "DatotekeStreznik.kt").read_text(encoding="utf-8"):
    napake.append("mobilni vmesnik velja za domace omrezje")
pretok = (link / "Pretok.kt").read_text(encoding="utf-8")
if "krajevniNaslov() == null" not in pretok.split("val t = Tok(", 1)[0]:
    napake.append("telefon brez domacega omrezja zacne pretvorbo")
if "odpovedToka()" not in zaslon.split("private fun nadaljujIskanje()", 1)[-1][:1500]:
    napake.append("po vrnitvi na zaslon se menjava pomocnika ne nadaljuje")
if "Player.STATE_ENDED && odpovedToka()" not in zaslon:
    napake.append("ponovna menjava pomocnika ni omejena na koncan tok")
if napake:
    sys.exit("NAPAKA pomocnik: " + ", ".join(napake))
print("preveri_pomocnik: OK")
