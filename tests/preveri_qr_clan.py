#!/usr/bin/env python3
"""Lastnik 28./29. 12. 2026: telefon brez zetona huba, ki kaze kodo (Link Mesh), potrdi prijavo s QR s podpisom clana kroga.
Aktivnosti se prevede sele v CI, zato tu preverimo vezavo: brez zetona, potrdilo samo od clana, podpisan videni odtis."""
import sys
from pathlib import Path
koren = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent
s = (koren / "src/main/kotlin/si/safeer/tv/link/QrPrijavaActivity.kt").read_text(encoding="utf-8")
napake = []
def del_(zacetek):
    i = s.find(zacetek)
    if i < 0:
        napake.append("manjka: " + zacetek); return ""
    j = s.find("\n    private fun ", i + len(zacetek))
    return s[i:j if j > 0 else len(s)]
podpis = del_("private fun klicSPodpisom")
if "x-safeer-token" in podpis:
    napake.append("klic s podpisom poslje zeton")
for nujno in ("HubTls.odjemalec(koda.odtis, null, kljuci)", "podatkiQr(videni,", "instanceFollowRedirects = false",
              "https://${koda.naslov}"):
    if nujno not in podpis:
        napake.append("klic s podpisom brez: " + nujno)
onc = del_("override fun onCreate")
if "if (!smeClan(koda))" not in onc:
    napake.append("onCreate zavrne clana kroga brez zetona")
if "klicSPodpisom(pot, koda)" not in del_("private fun klic("):
    napake.append("klic ne preide na podpis")
if 'b("kodaOd")' not in del_("private fun vprasaj("):
    napake.append("vprasanje ne pove, cigava je koda")
if napake:
    print("QR CLAN:", "; ".join(napake)); sys.exit(1)
print("QR CLAN: OK")
