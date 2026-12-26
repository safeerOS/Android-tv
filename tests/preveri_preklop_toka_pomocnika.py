#!/usr/bin/env python3
"""Lastnik 14. 12. 2026: tok racunalnika, ki se v 30 s ni NIKOLI zacel, preklopi na TV; premor ali nalaganje po zacetku ne."""
import pathlib, sys
r = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/os"
t = (r / "GlasbaActivity.kt").read_text()
d = (r / "GlasbaStoritev.kt").read_text()
napake = []
for s in ("MagnetPravila.preklopiNaTv(GlasbaStoritev.trenutna()?.id == pr.id, GlasbaStoritev.steklo(pr.id))",
          'opozoriPredRojem(magnet, zapriPredvajalnik = true) { torrentBrezRacunalnika(sk, naslov, magnet, datoteka, 0L, "tok_ne_tece", samoNaprava = TA_NAPRAVA, naslednji = naslednji,',
          "datoteka = datoteka, naslednji = naslednji,\n                    preklop = preklop, ostali", "GlasbaStoritev.ponastaviSteklo()"):
    if s not in t: napake.append("manjka: " + s)
if "fun deluje()" in d: napake.append("deluje() (trenutni isPlaying) spet obstaja: premor bi sprozil preklop")
if "stekloZa = trenutna()?.id" not in d: napake.append("stekloZa se ne zapise ob prvem predvajanju")
if "fun steklo(id: String)" not in d: napake.append("steklo(id) manjka")
# Lastnik 26. 12. 2026: naprava, ki posilja film, izgine (telefon brez napajanja) - film nadaljuje druga, odpovedane ne prosimo vec.
b = (r.parent / "link/DatotekeStreznik.kt").read_text()
for kje, s in ((d, "if (sredi != null && zacelo) {"), (d, "if (sredi(mestoSredi)) {"), (d, "obZastojuPomocnika = null\n            brezPomoci"),
               (d, "if (zastojFilma.menjaj(zdaj)) pomocnik?.invoke(p.currentPosition)"),
               (t, "GlasbaStoritev.obOdpovediSredi = { mesto -> GlasbaStoritev.izpadPovezave() && zamenjaj(mesto) }"), (t, "if (nedosegljiva >= 3 && GlasbaStoritev.stoji(pr.id) && zamenjaj(mesto, izloci = napaka != \"ni_povezave\"))"),
               (t, "if (izloci) preklop.odpovedali + LinkUpravitelj.fizicnaNaprava(r.id) else preklop.odpovedali, mesto"), (t, "it.id !in NE_ZNA_TORRENTA && preklop.sme(it.id)"),
               (t, ".filter { preklop.sme(it.id) }"), (t, "preklop = preklop, ostali = tek.filter { it.first != magnet })"),
               (b, "budno { si.safeer.tv.os.MagnetMotor.postreziNapravi(")):
    if s not in kje: napake.append("izpad naprave, ki posilja: manjka " + s)
if t.count("if (preklop.mesto > 0L) predajaPolozaj = pr.id to preklop.mesto") != 1 or t.count("zacniTok(pr, ") != 2: napake.append("film po zamenjavi naprave ne nadaljuje na istem mestu")
# Pregled 26. 12. 2026: film v premoru ali zaprt z Nazaj se ob odpovedi naprave ne sme sam odpreti ali zaigrati.
for kje, s in ((d, "if (exo === p && trenutna()?.id == idPon) { p.seekTo(mestoPon); p.prepare() }"),
               (d, "p.playerError != null && odpovedMedPremorom != trenutna()?.id"),
               (d, "if (!vPremoru) p.play()"),
               (t, "if (!GlasbaStoritev.zeliIgrati() && GlasbaStoritev.trenutna()?.id == pr.id) { rok.postDelayed(this, MagnetPravila.ROK_PRVEGA_PREDVAJANJA_MS); return }"),
               (t, "if (!menjava || PredvajanjeActivity.cezVesZaslon) startActivity(Intent(this, PredvajanjeActivity::class.java))"),
               # Pregled 26. 12. 2026 (8): eno iskanje naenkrat, vidno opozorilo, mesto in premor tudi prek debrida, izbira uporabnika ima prednost.
               (t, "zagonToka++   // rok spodaj ne zacne se drugega iskanja\n            GlasbaStoritev.menjavaTece()"),
               (t, "opozoriPredRojem(t.url, zapriPredvajalnik = preklop.poOknu().stariId.isNotEmpty()"),
               (t, "zagon == GlasbaStoritev.zagonov && !PredvajanjeActivity.pripravljaNovo"),
               (t, "menjavaUrl.also { menjavaUrl = Preklop() }"),
               (t, "if (!da && zagon == GlasbaStoritev.zagonov) GlasbaStoritev.opustiMenjavo()"),
               (t, "if (!vOspredju && !(GlasbaStoritev.menjava && PredvajanjeActivity.odprt))"),
               (t, "if (stariId.isEmpty() || !velja()) return\n            if (!PredvajanjeActivity.cezVesZaslon) { GlasbaStoritev.menjavaNiUspela(ctx); return }"),
               (t, "if (zapriPredvajalnik && PredvajanjeActivity.odprt && !PredvajanjeActivity.cezVesZaslon) Toast"),
               (t, "{ preklop.zapriPredOknom(this); kljucNeberljiv(neberljiva, brez) }"),
               (t, "obOknu = { preklop.zapriPredOknom(this@GlasbaActivity) }"),
               (d, "opustiMenjavo()\n            rezerve = emptyList()"),
               (d, "opustiMenjavo()\n            koncajDaljinec()"),
               (t, "if (menjava.mesto > 0L) predajaPolozaj = r.id to menjava.mesto"),
               (t, "if (premor) GlasbaStoritev.zacniVPremoru = true"),
               (t, "if (isFinishing || isDestroyed || tokSt != zagonToka"),
               (d, "obOdpovedi = { menjavaTece(); true }; obOdpovediSredi = { menjavaTece(); true }"),
               (d, "!p.playWhenReady && ponudbaNadaljevanja?.id != enota.id && (rezerve"),
               (t, "GlasbaStoritev.menjavaTece()"),
               (t, "naslednji?.invoke(preklop) == true"),
               (t, 'if (napaka == "ni_povezave") ++brezPovezave else 3'),
               (d, "if (cakajoci == null) {")):
    if s not in kje: napake.append("premor ali menjava: manjka " + s)
premor = d.find("odpovedMedPremorom = enota.id")
if not 0 < premor < d.find('if (naRezervo(p, 0, "napaka'): napake.append("napaka med premorom mora biti obravnavana pred rezervo")
print("\n".join(napake) or "preklop toka pomocnika: v redu")
sys.exit(1 if napake else 0)
