#!/usr/bin/env python3
"""Suricode 16. 12. 2026: Pin.tovarna vrne tovarno, ki omeji protokole na TLS 1.2/1.3 (brez popravka pade)."""
import pathlib, sys
s = (pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/os/Pin.kt").read_text(encoding="utf-8")
napake = []
if "return SamoTls12(ctx.socketFactory) to zaupnik" not in s: napake.append("tovarna ne vrne SamoTls12")
if 't.enabledProtocols = v.toTypedArray()' not in s or '"TLSv1.3" || it == "TLSv1.2"' not in s: napake.append("protokoli niso omejeni")
print("\n".join(napake) or "ok")
sys.exit(1 if napake else 0)
