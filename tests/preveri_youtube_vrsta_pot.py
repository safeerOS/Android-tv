#!/usr/bin/env python3
"""Naloga 113: odlocitve, ki jih YoutubeVrstaPravilaTest dokaze na cistih funkcijah, morajo klicati tudi pravi razredi
(GlasbaStoritev, SpletniIgralec - Android, brez JVM preizkusa). Brez popravka pade: enota spletnega vira gre naravnost na
spletno stran in stran nima roka."""
import pathlib
import re
import sys

OS = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/os"
napak = 0


def preveri(opis, pogoj):
    global napak
    print(("  OK   " if pogoj else "  NAPAKA ") + opis)
    napak += 0 if pogoj else 1


def koda(ime):
    t = (OS / ime).read_text(encoding="utf-8")
    t = re.sub(r"/\*.*?\*/", "", t, flags=re.S)
    return re.sub(r"(?m)//.*$", "", t)


g = koda("GlasbaStoritev.kt")
s = koda("SpletniIgralec.kt")
preveri("vrsta: enota spletnega vira gre skozi zacniEnoto", re.search(r"SpletniVir\.jeEnota\(sk\)\s*->\s*\{\s*zacniEnoto\(", g) is not None)
preveri("zacniEnoto vprasa YoutubeVrstaPravila.pot", "YoutubeVrstaPravila.pot(" in g)
preveri("zacniEnoto razresi tok YoutubeZvok in ga da Media3 (nalozi)", re.search(r"YoutubeZvok\.razresi\(.*?nalozi\(listOf\(sk\.copy\(zvok = tok\.url", g, re.S) is not None)
preveri("brez toka: rezerva je spletna stran", re.search(r"if \(tok == null\) \{ zacniSplet\(", g) is not None)
preveri("GlasbaStoritev nastavi obZastoju", "s.obZastoju = {" in g)
preveri("zastoj: naprej po YoutubeVrstaPravila.naprejPoZastoju", "YoutubeVrstaPravila.naprejPoZastoju(" in g)
preveri("SpletniIgralec: tik preveri zastoj", re.search(r"private val tik = object : Runnable \{.*?preveriZastoj\(\)", s, re.S) is not None)
preveri("SpletniIgralec: zastoj po YoutubeVrstaPravila.zastoj", "YoutubeVrstaPravila.zastoj(" in s)
preveri("SpletniIgralec: rok tece od nalaganja polne strani", s.count("nalozenoOd = SystemClock.uptimeMillis()") >= 2)
# Zunanji pregled 3. 11. 2026: pravila morajo klicati pravi razredi.
mp = koda("MiniPredvajalnik.kt")
pk = koda("PokrajinaActivity.kt")
pool = koda("LahkiWebViewPool.kt")
preveri("dock: besedila niso cilj fokusa (drsnik dosegljiv)", re.search(r"val besedila = LinearLayout\(a\)\.apply \{[^}]*isFocusable = false", mp) is not None)
preveri("dock: klik na naslovu (svoj cilj)", re.search(r"val naslovni = LinearLayout\(a\)\.apply \{.*?isFocusable = true.*?klikNaslova", mp, re.S) is not None)
preveri("dock: osvezi znova zazene samodejno skrivanje", "MiniPredvajalnikPravila.znovaSkrivanje(" in mp)
preveri("dom: tipka Predvajaj po tipkaNaDomu", "MiniPredvajalnikPravila.tipkaNaDomu(" in pk and "MiniPredvajalnik.odpriCelZaslon(this)" in pk)
preveri("zacniEnoto poda video v pot", "YoutubeVrstaPravila.pot(YoutubeZvok.jeYoutube(sk), sk.video," in g)
preveri("polni pogon: pool pred njim unici prost pogled", re.search(r"fun zacniPolniSplet\(.*?LahkiWebViewPool\.predPolnimPogonom\(\).*?SpletniIgralec\(this, sk\)", g, re.S) is not None)
preveri("nativno predvajanje: pogled ostane samo za LahkaStran", "obNativnemPredvajanju(spletni is LahkaStran)" in g)
preveri("pool: obNativnem po LahkiPoolPravila (tudi najet pogled)", "LahkiPoolPravila.obdrziObNativnem(" in pool and "izrisovalnikPoPredvajanju = true; return" not in pool)
preveri("pool: med polnim pogonom ne najema", "LahkiPoolPravila.smeNajeti(" in pool)
preveri("SpletniIgralec: po unicenju koncaj izrisovalnik", "LahkiWebViewPool.poUnicenju(" in s)
i = s.find("if (samodejnoNalozi) {")
zagon = s[i:s.find("private fun preveriVgradno", i)]
preveri("SpletniIgralec: skladba se zacne na polni strani", "pogled.loadUrl(sk.povezava)" in zagon and "loadDataWithBaseURL" not in zagon)
preveri("SpletniIgralec: zastoj polne strani odpre vgrajeni predvajalnik", "YoutubeVrstaPravila.poZastojuVgradna(" in s)
preveri("SpletniIgralec: napaka vgrajenega ne vrne na polno stran (zanka)", re.search(r"private fun preveriVgradno\(\) \{(?:(?!loadUrl).)*?javiZastoj\(\)(?:(?!loadUrl).)*?override fun getState", s, re.S) is not None)
preveri("SpletniIgralec: medij, ki sredi skladbe izgine", "izginotje.velja(" in s and "izginotje.porocilo(" in s)
preveri("SpletniIgralec: nova stran ponastavi izginotje", re.search(r"izginotje\.novDokument\(\).*?pogled\.loadDataWithBaseURL", s, re.S) is not None)
preveri("SpletniIgralec: izginotje samo pri YouTubu in ne ob koncu skladbe", "vgradna != null && koncano == 0 && izginotje.velja(" in s)
preveri("rezerva zvok: nadaljuje na mestu po 403 in ga porabi", "cakajoce" in g and "zacetekSpleta = null" in g[g.find("private fun zastojSpletneStrani("):g.find("private fun naZvocnikVVrsti")])
preveri("rezerva zvok: ko stran igra, je spet na voljo", re.search(r"if \(isPlaying\) \{ NedelujoceSkladbe\.pozabi\([^\n]*zvokPoskusen = \"\"", g) is not None)
i = g.find("private fun zastojSpletneStrani(")
z = g[i:g.find("private fun naZvocnikVVrsti", i)]
preveri("rezerva zvok: igra po uporabnikovi zelji, ne po stanju ustavljene strani", "val igraj = s.zeliIgrati" in z)
preveri("zastoj strani: samo zvok pred oznako NI_TOKA in preskokom", 0 <= z.find("YoutubeVrstaPravila.rezervaZvok(") < z.find("NedelujoceSkladbe.zapomni("))
preveri("SpletniIgralec: uradni ukaz IFrame API", "event:'command'" in s and "enablejsapi=1" in (OS / "SpletniIgralec.kt").read_text(encoding="utf-8"))
preveri("SpletniIgralec: straza ozadja", "YoutubeVrstaPravila.ozadjeStoji(" in s)
# Neodvisni pregled 4. 11. 2026
sr = (OS / "SpletniIgralec.kt").read_text(encoding="utf-8")
preveri("SpletniIgralec: ukaz IFrame samo gostitelju YouTube", "new URL(x.src).hostname" in sr and "src*=" not in sr)
i = pool.find("fun obNativnemPredvajanju")
blok = pool[i:pool.find("koncajIzrisovalnik(\"nativno predvajanje\")", i)]
preveri("pool: odvzem pred unicenjem", 0 <= blok.find("klic?.invoke()") < blok.find("unicuj(w, \"nativno predvajanje\")"))
# Pregled TV 242, popravki B (glasba »od zacetka«): pravila morajo klicati pravi razredi (GlasbaStoritev, YoutubeZvok).
yz = koda("YoutubeZvok.kt")
i403 = g.find("YoutubeZvok.tokZavrnjen(vVrsti)")
preveri("403: mesto se nastavi pred zacniSplet", 0 <= i403 < g.find("zacetekSpleta = YoutubeVrstaPravila.mestoZaStran(", i403) < g.find("zacniSplet(vVrsti.copy", i403))
preveri("izpad povezave: ponovitev na mestu pred preskokom", 0 <= g.find("YoutubeVrstaPravila.ponoviNaMestu(") < g.find("YoutubeVrstaPravila.naprejPoNapaki("))
preveri("znak zavrnitve: znanoNe bere zavrnitev vseh in te skladbe", "znak.velja(" in yz and "znak.zavrni(" in yz)
preveri("uspesno predvajanje ponastavi stevec zavrnitev", "znak.uspeh()" in yz and re.search(r"if \(isPlaying\) \{ zacelo = true; trenutna\(\)\?\.let \{ YoutubeZvok\.tokUspel\(it\)", g) is not None)
print("VSE OK" if napak == 0 else f"NAPAK: {napak}")
sys.exit(1 if napak else 0)
