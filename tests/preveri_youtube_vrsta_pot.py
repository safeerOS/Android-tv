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
preveri("pomocnik: potrjen konec epizode zaslon izve pred koncem storitve", 0 < pk2.find("SprotnaPomoc.pretvorjen = tok.id") < pk2.find("poslusalci.toList().forEach { it() }") < pk2.find("naprejPoKoncu() } else if (obOdpovediToka?.invoke() != true) konec()")
        and re.search(r"poslusalec: \(\) -> Unit = \{ glavna\.post \{ SprotnaPomoc\.pretvorjen\?\.let \{ preveriNaslednjo\(odstej = false\) \}; osvezi\(\)", pa) is not None)
ob2 = g[g.find("override fun onPlayerError(error: PlaybackException) {"):]
preveri("pomocnik: seznam pred preskokom pocaka na pomocnika", 0 < ob2.find("SprotnaPomocPravila.cakajPomoc(") < ob2.find("YoutubeVrstaPravila.naprejPoNapaki("))
preveri("pomocnik: po zavrnitvi vseh pomocnikov gre seznam naprej", pa.count("GlasbaStoritev.brezPomocnika(") == 2
        and 0 < pa.find("GlasbaStoritev.predvajaj(applicationContext, listOf(izvirnik)") < pa.find("GlasbaStoritev.brezPomocnika(izvirnik.id)")
        and re.search(r"fun brezPomocnika\(id: String\) \{[^}]*brezPomoci \+= id[^}]*\.prepare\(\)", g) is not None and "brezPomoci = emptySet()" in pr)
sp = (OS / "SprotnaPomoc.kt").read_text(encoding="utf-8")
zd = sp.find("SprotnaPomocPravila.zdoma(url, si.safeer.tv.link.DatotekeStreznik.NASLOV_BREZ_OMREZJA)")
preveri("pomocnik: naprava zdoma se ustavi in preskoci, preden se tok predvaja",
        0 < zd < sp.find("video.stream_stop", zd) < sp.find("k + 1", zd) < sp.find("GlasbaStoritev.predvajaj(app, listOf(zivi)"))


def telo_z(glava):
    z = s.find("    " + glava); return s[z:s.find("\n    }", z)]


def telo(ime):
    z = s.find("    fun " + ime + "("); return s[z:s.find("\n    }", z)]


preveri("SpletniIgralec: sproscen (unicen) pogled se ne prikaze in ne skrije vec (sesutje po roku strani brez videa, TV 26. 12. 2026)",
        0 < telo("pokazi").find("if (sproscen || mrtev) return") < telo("pokazi").find("pogled.")
        and 0 < telo("skrij").find("if (sproscen) return") < telo("skrij").find("odpni()"))
preveri("ob sprostitvi se pogled odpne prek odpni() (skrij() je takrat ze brez ucinka), tudi pred vrnitvijo v zalogo",
        "odpni()" in s[s.find("override fun handleRelease"):s.find("pogled.destroy()")]
        and re.search(r"odpni\(\)\s+LahkiWebViewPool\.vrni", koda("LahkaStran.kt")) is not None)
pp = sp[sp.find("private fun poskusiPovezan("):sp.find("private fun prosi(")]
preveri("pomocnik: zaseden racunalnik ni dokoncna zavrnitev - cez premor vprasa znova, ce je posnetek se na vrsti",
        0 < pp.find("SprotnaPomocPravila.vprasajZnova(") < pp.find("poskus + 1,") < pp.find("SprotnaPomocPravila.PREMOR_MS")
        and "naZavrnitev(n, ZDOMA)" in sp and "n.id !in zdoma" in pp)
preveri("pomocnik: zamenjano ali opusceno iskanje se ne nadaljuje (vsako novo iskanje razveljavi prejsnje)",
        "fun velja() = st == iskanje.get() && GlasbaStoritev.naMestuVrste(mesto)" in sp and "if (!namera.velja()) { naKonec(Izid.ZAMENJANO); return }" in pp
        and sp.count("if (!namera.velja())") == 4
        and "if (izid == Izid.NIHCE && !namera.velja()) naKonec(Izid.ZAMENJANO)" in pp)
preveri("pomocnik: brez zaslona predvajanja se pozen tok ne zacne sam, iskanje pocaka na vrnitev",
        "if (izid == Izid.NIHCE && namera.brezZaslona()) naKonec(Izid.ODSEL)" in pp
        and 0 < pp.find("if (namera.brezZaslona()) { naKonec(Izid.ODSEL); return }") < pp.find("if (!link.povezan)")
        and sp.find("private fun prosi(") < sp.find("if (namera.brezZaslona()) {\n") < sp.find("GlasbaStoritev.predvajaj(app, listOf(zivi)"))
preveri("zvocna sled z daljincem: v »Vec moznosti« in na tipki za zvok (gumb v vrsti je samo za dotik)",
        re.search(r"if \(!dotik && ZvocneSledi\.imaIzbiro\(.*?\)\) dejanje\(getString\(R\.string\.os_mediji_zvocna_sled\).*?izberiZvocnoSled\(\)", pa, re.S) is not None
        and "KEYCODE_MEDIA_AUDIO_TRACK -> { izberiZvocnoSled(); return true }" in pa)
prv = sp[sp.find("fun previj("):sp.find("private fun koPovezan(")]
prs = sp[sp.find("private fun prosi("):]
preveri("pomocnik: rezervno iskanje po previjanju obdrzi isto namero (zaslon in vrstni red), zastarelo se ne nadaljuje",
        prv.count("isci(app, link, t.izvirnik") == 2 and "poskusi(app" not in prv and prv.count("Namera(") == 1
        and 0 < prv.find("koPovezan(link") < prv.find("if (!namera.velja()) { naKonec(Izid.ZAMENJANO); return@koPovezan }") < prv.find("isci(app"))
preveri("pomocnik: klic, ki ne isce, tekocega iskanja ne razveljavi",
        0 < sp.find("Pomocnika ne iscem: krajevni") < sp.find("Namera(mesto))", sp.find("Pomocnika ne iscem: krajevni")))
preveri("pomocnik: brez zaslona toka niti ne narocimo; okence na Domu steje kot zaslon, odgovor na glavni niti",
        0 < prs.find("if (namera.brezZaslona()) { naKonec(Izid.ODSEL); return }") < prs.find("\"video.stream\"")
        and "&& !GlasbaActivity.okenceNaDomu()" in sp and re.search(r"\"video\.stream\", p, 30_000, LinkOdjemalec\.Odgovor \{ izid, napaka -> glavna\.post \{", prs) is not None)
preveri("pomocnik: po neuspehu se izvirnik brez zaslona ne zacne sam, ob vrnitvi vprasa znova",
        re.search(r"if \(izid != SprotnaPomocPravila\.Izid\.NIHCE\) \{\s*izvirnikSprotnega = izvirnik[^}]*?return@runOnUiThread\s*\}.*?GlasbaStoritev\.predvajaj\(applicationContext, listOf\(izvirnik\)", ob, re.S) is not None)
spr = telo_z("override fun handleRelease")
preveri("mrtev pogled se odpne in unici, tudi ce ga ni mogoce vec ustaviti",
        "if (mrtev) { odpni(); return }" in telo("skrij") and "if (!mrtev) try { pogled.stopLoading()" in spr and "try { pogled.destroy() }" in spr)
preveri("ubita stran med pavzo: obvestilo pove pravi vzrok (pomnilnik), ne »ni toka«",
        "if (zapisi) NedelujoceSkladbe.opis(this, NedelujocePravila.NI_TOKA) else getString(R.string.os_moc_r_malo_pomnilnika)" in g)
ga = koda("GlasbaActivity.kt")
def telo_p(glava):
    z = pa.find("    " + glava); return pa[z:pa.find("\n    }", z)] if z >= 0 else ""
vr = pa[pa.find("private fun nadaljujIskanje("):pa.find("/** Skladba, za katero smo ze")]
preveri("pomocnik: prekinjeno iskanje ob vrnitvi na zaslon stece znova", "nadaljujIskanje()\n    }" in pa[pa.find("override fun onStart()"):pa.find("private var oknoNadaljevanja")]
        and "SprotnaPomocPravila.obVrnitvi(" in vr and "obNapaki(it, null)" in vr and "preveriSledi(p.currentTracks)" in vr and "ciljSprotnega = cilj; glavna.post(previjZdaj)" in vr
        and 'Izid.ODSEL -> { sprotnoPreverjeno = ""; preveriSled = true }' in po)
preveri("pomocnik: seznam gre naprej samo, ce pomagati ne more nihce", "Izid.NIHCE -> GlasbaStoritev.brezPomocnika(sk.id)" in po)
preveri("pomocnik: Usenet - odhod med pripravo ne zacne iskanja drugega vira, nova izbira ali Nazaj iskanje preklice",
        "Izid.ODSEL -> PredvajanjeActivity.obVrnitviVPripravo" in ga and "izid == SprotnaPomocPravila.Izid.ZAMENJANO) return@runOnUiThread" in ga
        and all("SprotnaPomoc.preklici()" in ga[ga.find(f):][:900] for f in ("private fun zacniPripravo(", "fun prekliciPriprave()")))
us = ga[ga.find("private fun usenetPrekPomocnika("):][:3200]
preveri("pomocnik: prekinjena priprava filma A se po izbiri filma B ne nadaljuje", 0 < us.find("val izbira = SprotnaPomoc.izbira") < us.find("obVrnitviVPripravo")
        and "if (!isFinishing && !isDestroyed && izbira == SprotnaPomoc.izbira) usenetPrekPomocnika(" in us and "fun preklici() { izbira++; iskanje.incrementAndGet(); tecePrevijanje = 0 }" in sp
        and "prekinjenaPriprava = null" in pa[pa.find("override fun onNewIntent"):][:1500])
zs = pa[pa.find("override fun onStart()"):pa.find("private var oknoNadaljevanja")]
preveri("pomocnik: nadaljevana priprava dobi svoj cas", 0 < zs.find("if (prekinjenaPriprava != null) casOdprtjaMs = android.os.SystemClock.uptimeMillis()") < zs.find("osvezi()"))
preveri("pomocnik: slabo sled in prekinjeno previjanje nadaljuje tudi nov zaslon", "private var preveriSled = true" in pa and "SprotnaPomoc.vzemiPrekinjenCilj()" in vr
        and "if (izid == Izid.ODSEL) prekinjenCilj = t to cilj" in prv)
ust = pa[pa.find("override fun onStop()"):][:4500]
preveri("pomocnik: skok tik pred odhodom z zaslona se ne izvede v ozadju, ob vrnitvi pa ne izgubi",
        0 < ust.find("val vOkence =") < ust.find("odloziPrevijanje(vOkence)") and "glavna.removeCallbacks(previjZdaj)" in telo_p("private fun odloziPrevijanje")
        and "if (!skokCaka) return" in telo_p("private fun odloziPrevijanje") and "fun odloziPrevijanje(ciljMs: Long) { iskanje.incrementAndGet(); prekinjenCilj =" in sp
        and "if (vOkence) previjZdaj.run() else SprotnaPomoc.odloziPrevijanje(ciljSprotnega)" in telo_p("private fun odloziPrevijanje")
        and "private val zaslon = PredvajanjeActivity.odprt || GlasbaActivity.okenceNaDomu()" in sp)
preveri("pomocnik: ustavljen video na novem zaslonu vprasa pomocnika sele ob predvajanju",
        "Vrnitev.SLED -> if (p?.playWhenReady == true) { preveriSled = false; preveriSledi(p.currentTracks) }" in vr
        and "if (playWhenReady && preveriSled) { preveriSled = false; GlasbaStoritev.predvajalnik?.let { preveriSledi(it.currentTracks) } }" in pa)
preveri("dotik: namig za daljinec se na telefonu in tablici ne pokaze", "namig.visibility = View.VISIBLE" not in pa
        and pa.count("namig.visibility = if (dotik) View.GONE else View.VISIBLE") == 2)
pz = telo_p("private fun prilagodiZaslonu")
preveri("dotik: na ozkem telefonu se gumba Nazaj in Predvajaj na napravi ne prekrivata",
        "nazaj.getChildAt(1).visibility = if (pokoncno && ozek) View.GONE else View.VISIBLE" in pz and "z.maxWidth = dp(sirinaDp - 96)" in pz)
preveri("pomocnik: previjanje brez zaslona starega toka ne ustavi", 0 < prv.find("if (namera.brezZaslona()) { naKonec(Izid.ODSEL); return@koPovezan }") < prv.find("video.stream_stop"))
preveri("pomocnik: ponovljena prosnja uporabi trenutno mesto posnetka", 0 < prs.find("val pozicijaMs = pozicija()") < prs.find("\"seek_ms\", pozicijaMs"))
obn = pa[pa.find("private fun obNapaki("):pa.find("private var sprotnoPreverjeno")]
preveri("pomocnik: napaka toka, ki ga je ustavilo previjanje, ne zacne iskanja od starega mesta",
        0 < obn.find("if (t != null && SprotnaPomoc.previja) return") < obn.find("zamenjajPomocnika(t, izvirnik, ciljMs)") and "playerError?.let { a.obNapaki(it, ciljMs) }" in pa and "PredvajanjeActivity.poNeuspelemPrevijanju(cilj)" in prv)
preveri("mrtvega (se ne unicenega) pogleda igralec ne klice vec",
        "mrtev = true" in telo_z("private fun javiSmrtStrani") and "if (sproscen || mrtev) return" in telo("pokazi")
        and "if (kino || sproscen || mrtev || a.isFinishing) return" in s and "&& !mrtev) pogled.setRendererPriorityPolicy" in telo_z("protected fun odpni")
        and "if (sproscen || mrtev) return" in s[s.find("private val tik = object"):][:160] and "if (sproscen || mrtev) return" in telo_z("private fun ukazJs"))
smrt = s[s.find("naSmrtIzrisovalnika = "):][:120]
preveri("SpletniIgralec: ubit izrisovalnik strani prevzame igralec (sicer ga pogled sam unici, igralec pa ostane v rabi)",
        "if (!sproscen) javiSmrtStrani()" in smrt)
zs = g[g.find("private fun zastojSpletneStrani("):g.find("ustaviPredvajanje()", g.find("private fun zastojSpletneStrani("))]
preveri("ubit izrisovalnik gre po poti zastoja, posnetka pa ne zapise med nedelujoce",
        "s.obSmrtiStrani = { zastojSpletneStrani(s, sk, zapisi = false) }" in g and "if (zapisi) NedelujoceSkladbe.zapomni(" in zs
        and "zastojSpletneStrani(s, sk, zapisi); return@post" in zs)
cak = ob2[ob2.find("SprotnaPomocPravila.cakajPomoc(") - 200:ob2.find("YoutubeVrstaPravila.naprejPoNapaki(")]
veja3 = pa[pa.find("SprotnaPomoc.jeNapakaDekodiranja(error)"):pa.find("prosiZaSprotniTok(sk, SprotnaPomoc.oblikaIzNapake(error))")]
preveri("pomocnik: spletni posnetek (zaslon zanj odpre stran) na pomocnika ne caka", "!SpletniVir.jeEnota(enota)" in cak)
preveri("pomocnik: ponovno zagnana datoteka v seznamu vprasa znova, tekocega iskanja ne podvoji",
        "cakaPomoc = enota.id" in cak and "GlasbaStoritev.cakaPomoc == sk.id && isceZa != (sk.id to GlasbaStoritev.mestoVrste(sk.id))" in veja3)
preveri("pomocnik: Naprej in Nazaj med iskanjem - novo mesto vrste vprasa znova, staro iskanje ne velja",
        "isceZa = kljuc" in pa and "if (isceZa === kljuc) isceZa = null" in pa and "mesto = mesto)" in pa)
preveri("pomocnik: napaka preskocene datoteke se ne pripise naslednji", "sk.id == GlasbaStoritev.napakaPri" in veja3
        and 0 < ob2.find("napakaPri = ") < ob2.find("seekToNextMediaItem"))
preveri("pomocnik: vrnitev na izvirnik na istem mestu", 0 < pa.find("GlasbaStoritev.zacetnoMesto = izvirnik.id to pozicija") < pa.find("GlasbaStoritev.predvajaj(applicationContext, listOf(izvirnik)"))
preveri("pomocnik: pozen tok ne prekine drugega posnetka", re.search(r"if \(!namera\.velja\(\)\) \{\s*link\.ukaz\(n\.id, \"video\.stream_stop\".*?return@post\s*\}.*?GlasbaStoritev\.predvajaj\(", sp, re.S) is not None)
preveri("pomocnik: mesto vrste zajeto ob zacetku iskanja, ne ob prosnji", "mestoVrste(" not in sp[sp.find("private fun prosi("):] and "mesto: Int? = GlasbaStoritev.mestoVrste(sk.id)" in sp[sp.find("fun poskusi("):sp.find("private fun poskusiPovezan(")]
        and 0 < sp.find("val mesto = GlasbaStoritev.mestoVrste(t.izvirnik.id)") < sp.find("koPovezan(link, 4_000)", sp.find("fun previj(")))
preveri("pomocnik: neuspelo previjanje koncanega toka se konca", "if (zadnje) tecePrevijanje = 0" in sp and "if (zadnje && izid == Izid.NIHCE) { GlasbaStoritev.poNeuspelemPrevijanju();" in sp and "fun poNeuspelemPrevijanju()" in g)
preveri("pomocnik: pozna vrnitev na izvirnik ne prekine drugega posnetka", 0 < ob.find("if (izid == SprotnaPomocPravila.Izid.ZAMENJANO || !GlasbaStoritev.naMestuVrste(mesto)) return@runOnUiThread") < ob.find("GlasbaStoritev.predvajaj("))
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
# WP28 S 26. 12. 2026: Naprej med cakanjem na pomocnika je datoteko izbral, nalozil pa je ni (predvajalnik po napaki ostane IDLE).
def telo(ime, do):
    return g[g.index(f"fun {ime}("):g.index(do, g.index(f"fun {ime}("))]
preveri("Naprej in Prejsnja po napaki datoteko nalozita",
        re.search(r"it\.seekToNextMediaItem\(\); poIzbiriVVrsti\(\)", telo("naslednjaTu", "fun prejsnja()")) is not None
        and re.search(r"it\.seekToPreviousMediaItem\(\); poIzbiriVVrsti\(\)", telo("prejsnjaTu", "fun mestoVVrsti")) is not None
        and "p?.seekTo(0); if (p?.playerError != null) poIzbiriVVrsti()" in telo("prejsnjaTu", "fun mestoVVrsti")
        and "playerError != null" in g[g.find("private fun poIzbiriVVrsti("):][:700])
pa_zivo = koda("PredvajanjeActivity.kt")
preveri("pomocnik: tok filma ni v zivo (drsnik, previjanje, naslednja epizoda)",
        "posnetek = tok != null && (tok.usenet != null || tok.trajanjeMs > 0))" in g and "OsPravila.prikazVZivo(" not in pa_zivo
        and pa_zivo.count("p.isCurrentMediaItemLive && SprotnaPomoc.tokZa(sk) == null || Stremio.jeVZivo(sk)") == 2)
preveri("pomocnik: seja sistema, mini predvajalnik in daljinec poznajo zamik in trajanje izvirnika",
        "zamikMs" in telo("polozajMs", "fun trajanjeMs()") and "trajanjeMs?.takeIf" in telo("trajanjeMs", "private fun zbudiPredvajalnik")
        and "PredvajanjeActivity.skociVToku(ms)) s.skociVToku(ms)" in telo("skoci", "fun zvocnikImaNadaljevanje")
        and re.search(r"previjTok = Runnable \{[^\n]*== tokTu\(\)\?\.izvirnik\?\.id\b[^\n]*SprotnaPomoc\.previj\(", g) is not None)
preveri("rocna izbira zacne steti napake znova", "zaporedneNapake = 0" in g[g.find("private fun poIzbiriVVrsti("):][:900])
preveri("pomocnik: molk vseh naprav ni zavrnitev", "if (!odgovor) molk = true" in pp and "molk = poskus > 0; koncaj(Izid.NIHCE)" in pp and "namera.mesto, molk)" in pp)
preveri("rocno izbrana datoteka pomocnike vprasa znova", "poIzbiriVVrsti()" in telo("predvajajIzVrste", "fun naZvocnik(")
        and "PredvajanjeActivity.rocnaIzbira(id)" in g and re.search(r"fun rocnaIzbira\(.*?isceZa == .*?sprotnoPreverjeno = \"\".*?preveriSledi\(", koda("PredvajanjeActivity.kt"), re.S) is not None
        and "brezPomoci -= " in g[g.find("private fun poIzbiriVVrsti("):][:700])
print("VSE OK" if napak == 0 else f"NAPAK: {napak}")
sys.exit(1 if napak else 0)
