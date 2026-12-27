#!/usr/bin/env python3
"""Pregleda 27. 12. 2026: odjava naprave ne pusti zetonov, dovoljenj ali nove povezave; vprasanja na TV se ne da zgubiti."""
import pathlib, re, sys
J = pathlib.Path(__file__).resolve().parent.parent / "src" / "main" / "kotlin" / "si" / "safeer" / "tv"
def b(p): return (J / p).read_text(encoding="utf-8")
N, L, M, P, V = (b(p) for p in ("cast/KrogNaprave.kt", "link/LinkMost.kt", "MainActivity.kt", "os/PredajaObvestilo.kt", "os/KrogVrnitev.kt"))
seznam = re.search(r"KLJUCI_ODJAVE = listOf\((.*?)\)", N, re.S).group(1)
prejsnji = ["prejsnji_hub_url", "prejsnji_control_token", "prejsnji_hub_fp", "prejsnji_hub_ticket_path"]
napake = [f"odjava ne pobrise {k}" for k in prejsnji if f'"{k}"' not in seznam]
for kje, s, n in (("dovoljenja", N, "DostopShramba.pozabiVse(app)"), ("sredisce ostane ugasnjeno", N, "ustavi(app, zapomni = true)"),
    ("oddaljeno sredisce izve", L, "val oddaljeno = "), ("oddaljeno sredisce izve", N, "HubPairing.odidi(it.first, it.second, it.third, umiki"),
    ("izid oddaljenega sredisca se ne zavrze", N, "(zeton.isBlank() || hub.isBlank()) && oddaljeno != null"),
    ("zeton ostane pri svojem srediscu", N, "HubPairing.odidi(glavno.first, glavno.second, glavno.third, umiki, gotovo)"),
    ("identiteta po odjavi", L.split("KrogNaprave.pozabiNapravo(dejavnost", 1)[-1], "Identiteta.pozabi(dejavnost)"),
    ("fokus vprasanja", M, "PredajaObvestilo.fokusiraj()) return true"), ("fokus vprasanja", P, "fun fokusiraj()"),
    ("kdo predlaga", V, "idIzKljuca(k.kljuc).take(8)")):
    if n not in s: napake.append(f"{kje}: manjka {n}")
print("\n".join(napake) or "preveri_odjava: OK")
sys.exit(1 if napake else 0)
