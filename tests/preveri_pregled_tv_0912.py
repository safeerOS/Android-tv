#!/usr/bin/env python3
"""Neodvisni pregled 9. 12. 2026 (Android-tv 37399ccc): strukturne preverbe popravkov. Brez popravka pade."""
import pathlib
import sys

KOREN = pathlib.Path(__file__).resolve().parent.parent
SRC = KOREN / "src/main/kotlin/si/safeer/tv"
napak = 0


def preveri(opis, pogoj):
    global napak
    print(("  OK   " if pogoj else "FAIL   ") + opis)
    napak += 0 if pogoj else 1


dostop = (SRC / "cast/Dostop.kt").read_text(encoding="utf-8")
app = (SRC / "SafeerAplikacija.kt").read_text(encoding="utf-8")
# A-H1: TV zrcali telefonsko zascito pred ponarejenim starim »dodano«.
preveri("A-H1: Dostop vklopi znaniObvezni", "DostopShramba.znaniObvezni = true" in dostop)
preveri("A-H1: Dostop.zapomniZnane zapise znane kljuce", "fun zapomniZnane(" in dostop and 'KLJUC_ZNANI = "znani_ob_uvedbi"' in dostop)
i = app.find("Dostop.zapomniZnane(this)")
preveri("A-H1: zapomniZnane je prvi klic v Application.onCreate (pred super in Linkom)", 0 <= i < app.find("super.onCreate()"))

dat = (SRC / "link/DatotekeStreznik.kt").read_text(encoding="utf-8")
j = dat.find("private fun zetonVelja(")
telo = dat[j:dat.find("\n    }\n", j)]
# A-H2: tokova brez deljenja po odvzemu dostopa ne odpirata novih tokov.
preveri("A-H2: zetonVelja preveri dostop tudi brez zahtevaDeljenje", "if (ctx != null && !zahtevaDeljenje)" in telo and "Zmoznost.PREDVAJALNIK" in telo)

nam = (SRC / "os/NamestiApk.kt").read_text(encoding="utf-8")
preveri("P-H1: pogovor namestitve pokaze podpisnika APK", "podpisniki.firstOrNull()" in nam and "R.string.apk_podpisnik" in nam)
preveri("P-H1: pogovor namestitve zavrne tujega podpisnika in ponarejen Safeer", "NamestitevPravila.zavrnitev(" in nam)
for d in ("values", "values-en", "values-sl", "values-de", "values-es", "values-fr", "values-it"):
    sd = (KOREN / "res" / d / "os_strings.xml").read_text(encoding="utf-8")
    preveri(f"P-H1: besedili zavrnitve v {d}", 'name="apk_drug_podpisnik"' in sd and 'name="apk_ni_safeer"' in sd)
preveri("P-H1: podpis APK se bere v niti prenosa, enkrat", nam.count("rodovnikApk(") == 1 and "NamestitevSeja.rodovnikApk(a, cilj)" in nam)
preveri("P-M3: pogovor opozori pri nizji razlicici", "jeZnizanje(a, f, paket)" in nam and "R.string.apk_znizanje" in nam)
for d in ("values", "values-en", "values-sl", "values-de", "values-es", "values-fr", "values-it"):
    sd = (KOREN / "res" / d / "os_strings.xml").read_text(encoding="utf-8")
    preveri(f"P-H1: besedila apk_podpisnik/apk_znizanje v {d}", 'name="apk_podpisnik"' in sd and 'name="apk_znizanje"' in sd)

hub = (SRC / "cast/HubUsmerjevalnik.kt").read_text(encoding="utf-8")
http = (SRC / "cast/HubHttp.kt").read_text(encoding="utf-8")
# N-H1: zeton prek golega HTTP (spletna vrata) je kratkozivec, se ne shrani in odgovor nima kroga.
preveri("N-H1: spletni zetoni imajo rok", "SPLETNI_ZETON_VELJA_MS" in hub and "spletniRok[zeton] = ura() + SPLETNI_ZETON_VELJA_MS" in hub)
preveri("N-H1: spletni zeton se ne shrani", "if (zeton in spletniRok) continue" in hub)
preveri("N-H1: potekel zeton ne velja (jeVeljavenZeton in napravaZeZetona)", hub.count("spletniNeVelja(znani)") == 2)
preveri("N-H1: odgovoriSplet oznaci zahtevo", "izSpleta.set(true)" in hub)
preveri("N-H1: join po spletu vrne brez kroga", "val splet = izSpleta.get()" in http and "if (!splet) {" in http)

pravila = (SRC / "os/NamestitevPravila.kt").read_text(encoding="utf-8")
komplet = (SRC / "os/KompletNamestitev.kt").read_text(encoding="utf-8")
preveri("P-M1: posodobitev z neznanim podpisom se zavrne", "if (podpis != Podpis.NAS) null else VIR_DRUGO" in pravila)
preveri("P-M2: komplet zavrne nizjo razlicico", "NamestiApk.jeZnizanje(a, cilj, paket)" in komplet)

preveri("A-M2: odvzem datotek pozabi izrecno poslane", "pozabiIzrecno(ctx, id)" in dostop and "fun pozabiIzrecno(" in dat)

preveri("A-M1: objaviKrog zapre povezave umaknjenih", "zapriUmaknjene()" in hub and "umaknjena iz kroga" in hub)

zn = (SRC / "os/ZasebniNaslovi.kt").read_text(encoding="utf-8") if (SRC / "os/ZasebniNaslovi.kt").exists() else ""
pre = (SRC / "os/PreusmeritevPravila.kt").read_text(encoding="utf-8")
import glob
dash = pathlib.Path(glob.glob(str(SRC / "**/DashVarnostPravila.kt"), recursive=True)[0]).read_text(encoding="utf-8")
preveri("V-M1: DASH https na zasebni naslov samo z istega gostitelja", "ZasebniNaslovi.jeZasebenGostitelj(n.gostitelj)" in dash)
preveri("V-M2: preusmeritev javno -> zasebno se zavrne", "ZasebniNaslovi.jeZasebenGostitelj(cilj.host)" in pre and "fun jeZasebenGostitelj(" in zn)

print("PREGLED TV 0912: OK" if not napak else f"PREGLED TV 0912: {napak} napak")
sys.exit(1 if napak else 0)
