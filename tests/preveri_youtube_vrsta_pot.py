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
# 26. 12. 2026: jezik posnetka - pravila mora klicati tudi storitev in prosnja pomocniku.
n = g[g.find("private fun nalozi("):]
preveri("sled: rocna izbira se pri drugem posnetku pozabi", re.search(r"if \(!YoutubeZvokPravila\.izbiraSlediVelja\(posnetekSledi, posnetek\)\) \{\s*p\.trackSelectionParameters = ZvocneSledi\.brezIzbireYoutube\(p\.trackSelectionParameters\)\s*\}", n) is not None)
preveri("sled: posnetek YouTube nima zelje po anglescini", "if (YoutubeZvok.jeYoutube(prva)) emptyList() else TokIzbira.jezikiSledi(" in n)
pa = koda("PredvajanjeActivity.kt")
po = pa[pa.find("private fun prosiZaSprotniTok("):]
preveri("sled: pomocnik dobi jezik posnetka pred prosnjo", re.search(r"if \(YoutubeZvok\.jeYoutube\(sk\)\) oblika\.put\(\"audio_langs\".*?SprotnaPomoc\.poskusi\(", po, re.S) is not None)
preveri("sled: odpoved toka pomocnika ne odpre strani, ampak naslednjega pomocnika", "SpletniVir.jeEnota(sk) && !SprotnaPomoc.jeSprotniTok(sk) && sk.zvok.isNotBlank()" in pa)
sp = koda("SprotnaPomoc.kt")
ob = pa[pa.find("override fun onPlayerError("):pa.find("private var sprotnoPreverjeno")]
zv = g[g.find("private fun zapustiVrsto("):]
preveri("pomocnik: tok posnetka iz vrste vrste ne konca", re.search(r"zapustiVrsto\(idToka: String\) \{\s*val id = SprotnaPomocPravila\.izvirniId\(idToka\)", zv) is not None)
preveri("pomocnik: odpoved toka ob odprtem zaslonu ne preskoci posnetka", "val resiZaslon = enota != null && SprotnaPomoc.jeSprotniTok(enota) && PredvajanjeActivity.odprt" in g
        and "val vrstaNaprej = !resiZaslon && vrstaImaNaslednjo()" in g and "} else if (vrstaNaprej) {" in g)
pk2 = g[g.find("private fun poKoncu()"):g.find("private var nalagaMix")]
preveri("pomocnik: prekinjen tok (previjanje) ni konec posnetka", 0 < pk2.find("SprotnaPomocPravila.poToku(SprotnaPomoc.previja, ") < pk2.find("zacniElement(") and "SprotnaPomoc.previja || trenutna()" in pk2)
pr = g[g.find("fun predvajaj(ctx: Context, seznam: List<Jamendo.Skladba>"):g.find("fun osveziKartico")]
preveri("pomocnik: seznam iz mape pocaka in se obnovi", "SprotnaPomocPravila.seznam(seznam[0].id, seznam.size, o?.id, trenutna()?.id, vrsta.size)" in pr and "o.indeks, streznik)" in pr)
preveri("pomocnik: seznam iz mape ne prezivi ustavitve ali druge vrste", len(re.findall(r"odlozen = null", g)) == 4)
preveri("pomocnik: Naprej, Nazaj, konec in napaka poznajo odlozeni seznam", len(re.findall(r"odlozenNa\((?:s|this|this@GlasbaStoritev), -?1\)", g)) == 4)
preveri("pomocnik: druga datoteka seznama razveljavi pozen tok", re.search(r"onMediaItemTransition\([^)]*\) \{[^}]*?vrsta\.size > 1 && [^\n]*zetonVrste\+\+", g) is not None)
pt = g[g.find("fun prejsnjaTu()"):g.find("fun prejsnjaTu()") + 2200]
preveri("pomocnik: Nazaj steje mesto v posnetku, ne v toku", "SprotnaPomoc.tokZa(it) }?.zamikMs" in pt and "SprotnaPomoc.previj(s, 0L" in pt and "if (zamik + (p?.currentPosition ?: 0L) > 5000)" in pt)
preveri("pomocnik: ponavljaj vse gre po seznamu naprej", re.search(r"MEDIA_ITEM_TRANSITION_REASON_REPEAT && [^\n]*REPEAT_MODE_ALL && !SprotnaPomoc\.previja", g) is not None and "(o.indeks + 1) % o.seznam.size" in g)
zv = g[g.find("private fun zapustiVrsto"):g.find("private fun zapustiVrsto") + 500]
preveri("pomocnik: drug posamezen film zavrze pozen tok", re.search(r"spletnaVrsta\.isEmpty\(\)\) \{ if \(id != [^\n]*zetonVrste\+\+", zv) is not None
        and "trenutna()?.id?.let(SprotnaPomocPravila::izvirniId) == id" in g)
preveri("pomocnik: prekinjen tok ne zacne naslednje epizode", "SprotnaPomocPravila.posnetekKoncan(SprotnaPomoc.previja, polozaj, trajanje, SprotnaPomoc.pretvorjen == it.id)" in pa
        and "SprotnaPomoc.pretvorjen = tok.id" in pk2)
preveri("pomocnik: potrjen konec epizode zaslon izve pred koncem storitve", 0 < pk2.find("SprotnaPomoc.pretvorjen = tok.id") < pk2.find("poslusalci.toList().forEach { it() }") < pk2.find("naprejPoKoncu() } else konec()")
        and re.search(r"poslusalec: \(\) -> Unit = \{ glavna\.post \{ SprotnaPomoc\.pretvorjen\?\.let \{ preveriNaslednjo\(odstej = false\) \}; osvezi\(\)", pa) is not None)
ob2 = g[g.find("override fun onPlayerError(error: PlaybackException) {"):]
preveri("pomocnik: seznam pred preskokom pocaka na pomocnika", 0 < ob2.find("SprotnaPomocPravila.cakajPomoc(") < ob2.find("YoutubeVrstaPravila.naprejPoNapaki("))
preveri("pomocnik: po zavrnitvi vseh pomocnikov gre seznam naprej", pa.count("GlasbaStoritev.brezPomocnika(") == 2
        and 0 < pa.find("GlasbaStoritev.predvajaj(this@PredvajanjeActivity, listOf(izvirnik)") < pa.find("GlasbaStoritev.brezPomocnika(izvirnik.id)")
        and re.search(r"fun brezPomocnika\(id: String\) \{[^}]*brezPomoci \+= id[^}]*\.prepare\(\)", g) is not None and "brezPomoci = emptySet()" in pr)
sp = (OS / "SprotnaPomoc.kt").read_text(encoding="utf-8")
zd = sp.find("SprotnaPomocPravila.zdoma(url, si.safeer.tv.link.DatotekeStreznik.NASLOV_BREZ_OMREZJA)")
preveri("pomocnik: naprava zdoma se ustavi in preskoci, preden se tok predvaja",
        0 < zd < sp.find("video.stream_stop", zd) < sp.find("k + 1", zd) < sp.find("GlasbaStoritev.predvajaj(app, listOf(zivi)"))
cak = ob2[ob2.find("SprotnaPomocPravila.cakajPomoc(") - 200:ob2.find("YoutubeVrstaPravila.naprejPoNapaki(")]
veja3 = pa[pa.find("SprotnaPomoc.jeNapakaDekodiranja(error)"):pa.find("prosiZaSprotniTok(sk, SprotnaPomoc.oblikaIzNapake(error))")]
preveri("pomocnik: spletni posnetek (zaslon zanj odpre stran) na pomocnika ne caka", "!SpletniVir.jeEnota(enota)" in cak)
preveri("pomocnik: ponovno zagnana datoteka v seznamu vprasa znova, tekocega iskanja ne podvoji",
        "cakaPomoc = enota.id" in cak and "GlasbaStoritev.cakaPomoc == sk.id && isceZa != (sk.id to GlasbaStoritev.mestoVrste(sk.id))" in veja3)
preveri("pomocnik: Naprej in Nazaj med iskanjem - novo mesto vrste vprasa znova, staro iskanje ne velja",
        "isceZa = kljuc" in pa and "if (isceZa == kljuc) isceZa = null" in pa and "mesto = mesto)" in pa)
preveri("pomocnik: napaka preskocene datoteke se ne pripise naslednji", "sk.id == GlasbaStoritev.napakaPri" in veja3
        and 0 < ob2.find("napakaPri = ") < ob2.find("seekToNextMediaItem"))
preveri("pomocnik: vrnitev na izvirnik na istem mestu", 0 < pa.find("GlasbaStoritev.zacetnoMesto = izvirnik.id to pozicija") < pa.find("GlasbaStoritev.predvajaj(this@PredvajanjeActivity, listOf(izvirnik)"))
preveri("pomocnik: pozen tok ne prekine drugega posnetka", re.search(r"if \(!GlasbaStoritev\.naMestuVrste\(mesto\)\) \{\s*link\.ukaz\(n\.id, \"video\.stream_stop\".*?return@Odgovor\s*\}.*?GlasbaStoritev\.predvajaj\(", sp, re.S) is not None)
preveri("pomocnik: mesto vrste zajeto ob zacetku iskanja, ne ob prosnji", "mestoVrste(" not in sp[sp.find("private fun prosi("):] and "mesto: Int? = GlasbaStoritev.mestoVrste(sk.id)" in sp[sp.find("fun poskusi("):sp.find("private fun poskusiPovezan(")]
        and 0 < sp.find("val mesto = GlasbaStoritev.mestoVrste(t.izvirnik.id)") < sp.find("koPovezan(link, 4_000)", sp.find("fun previj(")))
preveri("pomocnik: neuspelo previjanje koncanega toka se konca", "if (!uspeh && !previja) GlasbaStoritev.poNeuspelemPrevijanju()" in sp and "fun poNeuspelemPrevijanju()" in g)
preveri("pomocnik: pozna vrnitev na izvirnik ne prekine drugega posnetka", 0 < ob.find("if (!GlasbaStoritev.naMestuVrste(mesto)) return@runOnUiThread") < ob.find("GlasbaStoritev.predvajaj("))
preveri("pomocnik: rocno izbrana sled ostane po vrnitvi na izvirnik", "if (prva == null || !SprotnaPomoc.jeSprotniTok(prva)) posnetekSledi = posnetek" in n)
preveri("pomocnik: nov zaslon pozna izvirnik iz toka", "izvirnikSprotnega != null || (it.usenet == null && !isceDrugega)" in ob)
iz = koda("IzbiraZvocneSledi.kt")
preveri("sled: izbirnik predvajalnika dobi izvirnik", re.search(r"super\.selectAudioTrack\([^)]*zIzvirnikom\(mappedTrackInfo, params\)\)", iz) is not None)
zs = koda("ZvocneSledi.kt")
preveri("sled: pozabi se samo sled YouTube, ne filmska", "p.overrides.keys.filter { YoutubeZvokPravila.jeImeSledi(" in zs)
preveri("sled: izbira pri posnetku ohrani filmsko", "brezIzbireYoutube(p).buildUpon().addOverride(izbrana)" in zs and "p.trackSelectionParameters = zIzbiro(p.trackSelectionParameters," in zs)
preveri("sled: meni kaze vsako sled enkrat", "ZvokPravila.vrsticeSledi(" in zs)
preveri("sled: jezik iz oblike preglasi filmskega", 0 < sp.find('p.put("audio_langs"') < sp.find("for (kljuc in oblika.keys()) p.put("))
preveri("vrsta: enota spletnega vira gre skozi zacniEnoto", re.search(r"SpletniVir\.jeEnota\(sk\)\s*->\s*\{\s*zacniEnoto\(", g) is not None)
preveri("zacniEnoto vprasa YoutubeVrstaPravila.pot", "YoutubeVrstaPravila.pot(" in g)
preveri("zacniEnoto razresi vir YoutubeZvok in ga da Media3 (nalozi)", re.search(r"YoutubeZvok\.razresiDoma\(.*?nalozi\(listOf\(sk\.copy\(zvok = vir\.url", g, re.S) is not None)
preveri("video po HLS ohrani sliko, rezerva po zastoju strani je samo zvok", "igrajYoutube(sk, vir, sk.video)" in g and "igrajYoutube(sk, vir, false)" in g)
preveri("brez toka: rezerva je spletna stran", re.search(r"if \(vir == null\) \{ [^}]*naStran\(", g) is not None)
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
i403 = g.find("YoutubeZvok.tokZavrnjen(vVrsti, bilHls)")
hls403 = g.find("if (!YoutubeZvok.znanoNeDoma(vVrsti))", i403)
preveri("403 neposrednega naslova: HLS na istem mestu pred spletno stranjo", 0 <= i403 < hls403 < g.find("zacniSplet(vVrsti.copy", i403) and "zacetnoMesto =" in g[i403:g.find("zacniSplet(vVrsti.copy", i403)])
preveri("zavrnjen HLS se v razresiDoma ne ponovi (zanka)", re.search(r"fun razresiDoma\(.*?hls\?\.takeIf \{ !znakHls\.velja\(", yz, re.S) is not None)
preveri("zvocnik brez toka vedno znova vprasa (zapis samo s HLS mu ne pomaga)", "izidZa(id, zaZvocnik = true)" in yz and "z.tok != null || (!zaZvocnik && z.hls != null)" in yz)
ze = g[g.index("private fun zacniEnoto("):g.index("private fun jeHls(")]
preveri("prehod na stran pocisti mesto za Media3 (ne zacne sredi ob naslednji izbiri)", ze.count("naStran()") == 3 and "zacetnoMesto = null" in ze)
preveri("neberljiv HLS: stran na istem mestu", "YoutubeVrstaPravila.hlsNeGre(" in g)
preveri("zaslon predvajanja pri YouTubu pocaka na koncno napako storitve", re.search(r"override fun onPlayerError\(.*?jeYoutube\(sk\) \|\| GlasbaStoritev\.koncnaNapaka", koda("PredvajanjeActivity.kt"), re.S) is not None)
preveri("zavrnitev HLS je locena od zavrnitve neposrednega naslova", "znakHls.velja(" in koda("YoutubeZvok.kt"))
preveri("403: mesto se nastavi pred zacniSplet", 0 <= i403 < g.find("zacetekSpleta = YoutubeVrstaPravila.mestoZaStran(", i403) < g.find("zacniSplet(vVrsti.copy", i403))
preveri("izpad povezave: ponovitev na mestu pred preskokom", 0 <= g.find("YoutubeVrstaPravila.ponoviNaMestu(") < g.find("YoutubeVrstaPravila.naprejPoNapaki("))
preveri("znak zavrnitve: znanoNe bere zavrnitev vseh in te skladbe", "znak.velja(" in yz and "(if (hls) znakHls else znak).zavrni(" in yz)
preveri("zavrnjen neposredni naslov se v razresiDoma ne ponovi (zanka)", re.search(r"fun razresiDoma\(.*?takeIf \{ !slika && !znak\.velja\(", yz, re.S) is not None)
preveri("uspesno predvajanje ponastavi stevec zavrnitev", "(if (hls) znakHls else znak).uspeh()" in yz and re.search(r"if \(isPlaying\) \{ zacelo = true; trenutna\(\)\?\.let \{ YoutubeZvok\.tokUspel\(it, jeHls\(it\)\)", g) is not None)
print("VSE OK" if napak == 0 else f"NAPAK: {napak}")
sys.exit(1 if napak else 0)
