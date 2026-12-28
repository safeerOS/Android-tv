#!/usr/bin/env python3
"""Suricode 16. 12. 2026: Pin.tovarna vrne tovarno, ki omeji protokole na TLS 1.2/1.3 (brez popravka pade)."""
import pathlib, sys
koren = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv"
beri = lambda p: (koren / p).read_text(encoding="utf-8") if (koren / p).exists() else ""
napake = []
if "return SamoTls(ctx.socketFactory) to zaupnik" not in beri("os/Pin.kt"): napake.append("Pin.tovarna ne vrne SamoTls")
# 28. 12. 2026: HubTls.odjemalec je vracal golo tovarno (HttpsURLConnection do sredisca brez omejitve protokolov).
if "return SamoTls(ctx.socketFactory) to z" + chr(10) not in beri("cast/HubTls.kt"): napake.append("HubTls.odjemalec ne vrne SamoTls")
s = beri("cast/SamoTls.kt")
if 't.enabledProtocols = v.toTypedArray()' not in s or '"TLSv1.3" || it == "TLSv1.2"' not in s: napake.append("protokoli niso omejeni")
print("\n".join(napake) or "ok")
sys.exit(1 if napake else 0)
