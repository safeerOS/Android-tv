package si.safeer.tv.os

private var napak = 0

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) =
    if (pricakovano == dobljeno) println("  ok  $opis") else { napak++; println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno") }

/** Naloga 113: seznam YouTube na Safeer TV - prva pot Media3, spletna stran je rezerva z rokom ([YoutubeVrstaPravila]). */
fun main() {
    println("Preizkus poti posnetkov YouTube v vrsti (naloga 113)")
    val P = YoutubeVrstaPravila
    // (a) posnetek zalozbe (vgradnja zavrnjena) ne gre vec na stran: Media3 ne potrebuje vgradnje.
    preveriEnako("YouTube na tej napravi: Media3", YoutubeVrstaPravila.Pot.MEDIA3, P.pot(jeYoutube = true, naZvocniku = false, znanoNe = false))
    preveriEnako("YouTube na zvocniku: obstojeca pot zvocnika", YoutubeVrstaPravila.Pot.SPLETNA_STRAN, P.pot(jeYoutube = true, naZvocniku = true, znanoNe = false))
    preveriEnako("YouTube, nedavno brez toka (DRM): spletna stran", YoutubeVrstaPravila.Pot.SPLETNA_STRAN, P.pot(jeYoutube = true, naZvocniku = false, znanoNe = true))
    preveriEnako("ni YouTube: spletna stran", YoutubeVrstaPravila.Pot.SPLETNA_STRAN, P.pot(jeYoutube = false, naZvocniku = false, znanoNe = false))
    // (b) logcat 27. 10. 2026: stran m.youtube.com obvisi (state=6, position=0) - po roku je zastoj, ne vecno nalaganje.
    preveriEnako("15 s brez zacetka: zastoj", true, P.zastoj(15_000L, 0L, pripravljeno = false, zelja = true))
    preveriEnako("2 min brez zacetka: zastoj", true, P.zastoj(120_000L, 0L, pripravljeno = false, zelja = true))
    preveriEnako("pred rokom: se cakamo", false, P.zastoj(14_999L, 0L, pripravljeno = false, zelja = true))
    preveriEnako("ze igra: ni zastoj", false, P.zastoj(60_000L, 3_000L, pripravljeno = true, zelja = true))
    preveriEnako("pripravljeno na 0 (oglas, zacetek): ni zastoj", false, P.zastoj(60_000L, 0L, pripravljeno = true, zelja = true))
    preveriEnako("uporabnik je ustavil: ni zastoj", false, P.zastoj(60_000L, 0L, pripravljeno = false, zelja = false))
    preveriEnako("zastoj, naslednja obstaja: naprej", true, P.naprejPoZastoju(0, imaNaslednjo = true))
    preveriEnako("zastoj, zadnja v vrsti: obstane z obvestilom", false, P.naprejPoZastoju(0, imaNaslednjo = false))
    preveriEnako("tretji zastoj zapored: obstane", false, P.naprejPoZastoju(3, imaNaslednjo = true))
    // Cetrti slepi pregled 5. 11. 2026 (N-E): predvajalnik v okvirju drugega izvora (CDN) igra, a ne javi polozaja.
    val zdaj = 1_000_000L
    preveriEnako("N-E: okvir drugega izvora igra (pred 1 s): ni zastoja", false,
        P.zastoj(40_000L, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = P.nepreverjenoIgra(zdaj - 1_000L, zdaj)))
    preveriEnako("N-E: znak okvirja zastarel (3 s): pravi zastoj", true,
        P.zastoj(60_000L, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = P.nepreverjenoIgra(zdaj - 3_000L, zdaj)))
    preveriEnako("N-E: nic ne igra (znaka ni bilo): pravi zastoj", true,
        P.zastoj(60_000L, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = P.nepreverjenoIgra(0L, zdaj)))
    preveriEnako("N-E: znak iz prihodnosti (ura) ne velja", false, P.nepreverjenoIgra(zdaj + 10L, zdaj))
    // Peti slepi pregled 5. 11. 2026 (N4): oglas v okvirju igra 2 min (znak vsako sekundo), skladba ne zacne - po meji zastoj.
    val prviZastoj = (0L..120_000L step 1_000L).firstOrNull {
        P.zastoj(it, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = P.nepreverjenoIgra(zdaj - 500L, zdaj))
    }
    preveriEnako("N4: oglas igra 2 min: zastoj ob ROK_ZASTOJA_MS + NEPREVERJENO_PODALJSEK_MS (45 s), ne nikoli",
        YoutubeVrstaPravila.ROK_ZASTOJA_MS + YoutubeVrstaPravila.NEPREVERJENO_PODALJSEK_MS, prviZastoj)
    preveriEnako("N4: znak pred mejo (30 s) se preklice zastoj", false,
        P.zastoj(30_000L, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = true))
    // Odlocitev vodje 5. 11. 2026 (N4): skladbe, ki igra, ne preskocimo. Simulacija tika vsako sekundo (porocilo okvirja vsako s).
    fun prviZastojOb(sekund: Int, d: Double, tTece: Boolean): Long? {
        val sl = YoutubeVrstaPravila.NepreverjenoSledenje()
        for (s in 0..sekund) {
            val ms = s * 1_000L
            sl.znak(if (tTece) 1.0 + s else 7.0, d, 1_000_000.0 + ms, 5_000_000L + ms)
            if (P.zastoj(ms, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = sl.igra(5_000_000L + ms),
                    nepreverjenoDolgo = sl.dolgIgra(5_000_000L + ms), trajanjeDolgo = sl.trajanjeDolgo(), tekMs = sl.tekMs())) return ms
        }
        return null
    }
    preveriEnako("N4: CDN skladba d=200 s igra 3 min: ni preskoka", null, prviZastojOb(180, 200.0, tTece = true))
    // Lastnik 11. 12. 2026 (TV): glasba se je vsako skladbo po ~45 s ustavila in zacela znova (zapis »vgradni predvajalnik brez
    // polozaja v 15 s, polna stran« ob skladbi, ki je igrala). Okvir, ki enakomerno steje cas, igra - ne glede na javljeno trajanje.
    preveriEnako("11. 12.: okvir z enakomernim casom (d=30 s) igra 2 min: ni ponovnega nalaganja", null, prviZastojOb(120, 30.0, tTece = true))
    // Pregled 2.1.241 (S1): okvir, ki enakomerno steje cas, brez javljenega dolgega trajanja (oglas, zanka, promocijski video)
    // ne sme zadrzati zastoja za vedno - meja NEPREVERJENO_ZGORNJA_MS (10 min). Dolg posnetek (d >= 90 s) ostane brez meje.
    preveriEnako("S1: d=30 s, cas tece 15 min: zastoj ob zgornji meji", YoutubeVrstaPravila.NEPREVERJENO_ZGORNJA_MS - 1_000L, prviZastojOb(900, 30.0, tTece = true))
    preveriEnako("S1: d=0, cas tece 15 min: zastoj ob zgornji meji", YoutubeVrstaPravila.NEPREVERJENO_ZGORNJA_MS - 1_000L, prviZastojOb(900, 0.0, tTece = true))
    preveriEnako("S1: d=200 s, cas tece 15 min: ni preskoka (dolg posnetek)", null, prviZastojOb(900, 200.0, tTece = true))
    preveriEnako("S1: d=30 s, cas tece 9 min: se ni zastoja", null, prviZastojOb(540, 30.0, tTece = true))
    // Lastnik 13. 12. 2026 (TV, seznam YouTube): ista pesem sredi predvajanja zacne od zacetka ~vsakih 94 min. Seznam igra v isti strani
    // (okvir ne javi d >= 90 s); meja 10 min se je stela od NALAGANJA STRANI, ne od zacetka tekoce skladbe, zato je zastoj sprozila ob igrajoci skladbi.
    fun prviZastojSeznam(sekund: Int, dolzinaSkladbe: Int): Long? {
        val sl = YoutubeVrstaPravila.NepreverjenoSledenje()
        for (s in 0..sekund) {
            val ms = s * 1_000L
            sl.znak(1.0 + (s % dolzinaSkladbe), 0.0, 1_000_000.0 + ms, 5_000_000L + ms)
            if (P.zastoj(ms, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = sl.igra(5_000_000L + ms),
                    nepreverjenoDolgo = sl.dolgIgra(5_000_000L + ms), trajanjeDolgo = sl.trajanjeDolgo(), tekMs = sl.tekMs())) return ms
        }
        return null
    }
    preveriEnako("13. 12.: seznam, skladbe po 4 min v isti strani, 2 uri: ni ponovnega nalaganja", null, prviZastojSeznam(7_200, 240))
    // 13. 12. 2026: okvir z neenakomernimi porocili (cas porocila 0,3 s / 1,7 s), a t zares napreduje: skladba igra, zastoj ob 45 s ni.
    fun prviZastojNeenakomerno(sekund: Int, tTece: Boolean): Long? {
        val sl = YoutubeVrstaPravila.NepreverjenoSledenje()
        var cas = 1_000_000.0
        for (s in 0..sekund) {
            val ms = s * 1_000L
            cas += if (s % 2 == 0) 300.0 else 1_700.0
            sl.znak(if (tTece) 1.0 + s else 7.0, 0.0, cas, 5_000_000L + ms)
            if (P.zastoj(ms, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = sl.igra(5_000_000L + ms),
                    nepreverjenoDolgo = sl.dolgIgra(5_000_000L + ms), trajanjeDolgo = sl.trajanjeDolgo(), tekMs = sl.tekMs())) return ms
        }
        return null
    }
    preveriEnako("13. 12.: neenakomerna porocila, t napreduje 2 min: ni ponovnega nalaganja", null, prviZastojNeenakomerno(120, tTece = true))
    preveriEnako("13. 12.: neenakomerna porocila, t stoji (zamrznjen oglas): zastoj pri 45 s", 45_000L, prviZastojNeenakomerno(120, tTece = false))
    // Neodvisni pregled 13. 12. 2026 (najdba 9): oglas ali promocijski posnetek v zanki (t se vsakih 30 s vrne na 0, cas tece enakomerno)
    // ne sme zadrzati zastoja za vedno; skladbe po 4 min v seznamu (zgoraj) ostanejo brez ponovnega nalaganja.
    fun prviZastojZanka(sekund: Int, dolzinaZanke: Int): Long? {
        val sl = YoutubeVrstaPravila.NepreverjenoSledenje()
        for (s in 0..sekund) {
            val ms = s * 1_000L
            sl.znak(1.0 + (s % dolzinaZanke), 0.0, 1_000_000.0 + ms, 5_000_000L + ms)
            if (P.zastoj(ms, 0L, pripravljeno = false, zelja = true, nepreverjenoIgra = sl.igra(5_000_000L + ms),
                    nepreverjenoDolgo = sl.dolgIgra(5_000_000L + ms), trajanjeDolgo = sl.trajanjeDolgo(), tekMs = sl.tekMs())) return ms
        }
        return null
    }
    check(prviZastojZanka(1_800, 30) != null) { "zanka po 30 s: zastoj mora priti, ne nikoli" }
    check(prviZastojZanka(1_800, 30)!! <= 600_000L) { "zanka po 30 s: zastoj najkasneje ob 10 min" }
    preveriEnako("N4: d=200 s, t stoji: zastoj pri 45 s", 45_000L, prviZastojOb(120, 200.0, tTece = false))
    preveriEnako("11. 12.: okvir z enakomernim casom brez trajanja (d=0) igra 2 min: ni ponovnega nalaganja", null, prviZastojOb(120, 0.0, tTece = true))
    // Isto porocilo dvakrat (tik pred novim porocilom) ne podre stetja; skok t (preskok v posnetku) ga podre.
    val sl = YoutubeVrstaPravila.NepreverjenoSledenje()
    for (s in 0..3) { sl.znak(1.0 + s, 200.0, 1_000.0 + s * 1_000, 10_000L + s * 1_000); sl.znak(1.0 + s, 200.0, 1_000.0 + s * 1_000, 10_500L + s * 1_000) }
    preveriEnako("N4: podvojeno porocilo: se vedno dolg posnetek", true, sl.dolgIgra(14_000L))
    sl.znak(150.0, 200.0, 5_000.0, 14_200L)
    preveriEnako("N4: skok t za 146 s v 1 s: ni enakomerno", false, sl.dolgIgra(14_300L))
    preveriEnako("N4: znak zastarel (3 s): ne igra", false, sl.igra(17_300L))
    // Pravi zastoj se vedno preskoci z mejo (brez zanke): najvec NAJVEC_ZAPOREDNIH_ZASTOJEV zapored.
    preveriEnako("N-E: pravi zastoji: naprej 3-krat, nato obstane", listOf(true, true, true, false),
        (0..3).map { P.naprejPoZastoju(it, imaNaslednjo = true) })
    // Lastnik 27. 10.: posnetek YouTube s police/iskanja ne sme iti mimo vrste na spletno stran (Naprej, konec skladbe)
    preveriEnako("glasba YouTube s police: vrsta", true, P.kotVrsta(jeYoutube = true, video = false))
    preveriEnako("video YouTube: ostane na strani", false, P.kotVrsta(jeYoutube = true, video = true))
    preveriEnako("ni YouTube: dosedanja pot", false, P.kotVrsta(jeYoutube = false, video = false))
    preveriEnako("posamezna glasba YouTube: najprej Media3", true, P.posameznoPrekMedia3(true, dovoliPrevzem = true))
    preveriEnako("rezerva po napaki Media3: stran, brez zanke", false, P.posameznoPrekMedia3(true, dovoliPrevzem = false))
    preveriEnako("posamezen video: neposredni tok (HLS), stran je rezerva", true, P.posameznoPrekMedia3(true, dovoliPrevzem = true))
    // Lastnik 27. 10. 13:48: tok zavrnjen (403) pri vsaki skladbi - preskakovanje brez zvoka in brez konca
    preveriEnako("403 glasba YouTube: spletna stran", true, P.tokZavrnjen(403, jeYoutube = true))
    preveriEnako("410 glasba YouTube: spletna stran", true, P.tokZavrnjen(410, jeYoutube = true))
    // Lastnik 21. 12. 2026: »izpustimo neglasbeni del«. Uvod in konec skladbe iz baze SponsorBlock.
    preveriEnako("uvod in odjava", listOf(0L to 4013L, 222313L to 252241L), P.preskoki(listOf(0.0 to 4.013, 222.313 to 252.241), 252241L))
    preveriEnako("prekrivanje se zdruzi", listOf(1000L to 9000L), P.preskoki(listOf(5.0 to 9.0, 1.0 to 6.0), 100000L))
    preveriEnako("konec cez dolzino posnetka", listOf(90000L to 100000L), P.preskoki(listOf(90.0 to 130.0), 100000L))
    preveriEnako("zacetek za koncem posnetka: nic", emptyList<Any>(), P.preskoki(listOf(120.0 to 130.0), 100000L))
    preveriEnako("ves posnetek oznacen: nic se ne preskoci", emptyList<Any>(), P.preskoki(listOf(0.0 to 99.9), 100000L))
    preveriEnako("neznana dolzina: nic", emptyList<Any>(), P.preskoki(listOf(0.0 to 4.0), 0L))
    preveriEnako("404: ne (druga napaka)", false, P.tokZavrnjen(404, jeYoutube = true))
    preveriEnako("403 ni YouTube: ne", false, P.tokZavrnjen(403, jeYoutube = false))
    preveriEnako("zavrnjen samo neposredni naslov: se HLS", false, P.obeZavrnjeni(hls = false, neposredni = true, video = false))
    preveriEnako("glasba, zavrnjen samo HLS: se neposredni naslov", false, P.obeZavrnjeni(hls = true, neposredni = false, video = false))
    preveriEnako("video ima samo HLS: po zavrnitvi stran", true, P.obeZavrnjeni(hls = true, neposredni = false, video = true))
    preveriEnako("HLS: neberljiv seznam ali dekodirnik -> stran", listOf(true, true), listOf(3002, 4001).map { P.hlsNeGre(it, bilHls = true) })
    preveriEnako("HLS: izpad povezave ni razlog za stran (ponovitev)", listOf(false, false), listOf(2001, 2004).map { P.hlsNeGre(it, bilHls = true) })
    preveriEnako("neposredni tok: dosedanja pot", false, P.hlsNeGre(3003, bilHls = false))
    preveriEnako("zavrnjeno oboje: stran, brez zanke", true, P.obeZavrnjeni(hls = true, neposredni = true, video = false))
    // Zunanji pregled 3. 11. 2026: film iz vrste ne gre v Media3 kot zvok (itag 140/251), 403 odpre stran vedno.
    preveriEnako("video YouTube iz vrste: neposredni tok s sliko (HLS)", YoutubeVrstaPravila.Pot.MEDIA3, P.pot(jeYoutube = true, naZvocniku = false, znanoNe = false))
    preveriEnako("403 pri posnetku YouTube: spletna stran", true, P.tokZavrnjen(403, jeYoutube = true))
    // Lastnik 21. 12. 2026 (TV): vgrajeni predvajalnik se je sredi skladbe ustavil sam (44 s, 46 s), polna stran je skladbo
    // odigrala do konca - polna stran je prva, vgrajeni predvajalnik je rezerva, nato samo zvok.
    preveriEnako("polna stran obstane: rezerva je vgrajeni predvajalnik", true, P.poZastojuVgradna(vgradnaPoskusena = false, imaVgradno = true))
    preveriEnako("vgrajeni je ze poskusen: brez zanke", false, P.poZastojuVgradna(vgradnaPoskusena = true, imaVgradno = true))
    preveriEnako("stran brez vgrajenega predvajalnika: naprej", false, P.poZastojuVgradna(vgradnaPoskusena = false, imaVgradno = false))
    preveriEnako("strani ne gresta: samo zvok", true, P.rezervaZvok(smeKotZvok = true, znanoNe = false, zePoskusena = false))
    preveriEnako("zvok je ze poskusen: brez zanke", false, P.rezervaZvok(smeKotZvok = true, znanoNe = false, zePoskusena = true))
    preveriEnako("film ne gre kot zvok", false, P.rezervaZvok(smeKotZvok = false, znanoNe = false, zePoskusena = false))
    preveriEnako("znano, da toka ni: naprej", false, P.rezervaZvok(smeKotZvok = true, znanoNe = true, zePoskusena = false))
    fun izginotje(vararg porocila: Pair<Long, Long>, zelja: Boolean = true) = YoutubeVrstaPravila.Izginotje().apply {
        porocila.forEach { (zdaj, t) -> porocilo(t, zelja, zdaj) } }
    izginotje(1_000L to 5_000L, 2_000L to 0L).let {
        preveriEnako("izginil 2 s: se ne", false, it.velja(4_000L, zvokIgra = false))
        preveriEnako("medij je sredi skladbe izginil 3 s: ukrepaj", true, it.velja(5_000L, zvokIgra = false))
        preveriEnako("stanje je izginilo, zvok pa igra: ne", false, it.velja(60_000L, zvokIgra = true))
        it.novDokument(); it.porocilo(0L, true, 6_000L)
        preveriEnako("nova stran se se nalaga: poln rok, ne 3 s", false, it.velja(14_000L, zvokIgra = false))
        preveriEnako("zadnje mesto ostane po menjavi strani", 5_000L, it.zadnjeMesto)
        it.porocilo(6_000L, true, 15_000L); it.porocilo(0L, true, 16_000L)
        preveriEnako("tudi rezerva se je ustavila", true, it.velja(19_000L, zvokIgra = false))
    }
    preveriEnako("nikoli ni igral: velja obicajni rok", false, izginotje(1_000L to 0L).velja(60_000L, zvokIgra = false))
    preveriEnako("medij je spet tu: ne", false, izginotje(1_000L to 5_000L, 2_000L to 0L, 3_000L to 6_000L).velja(60_000L, zvokIgra = false))
    izginotje(1_000L to 5_000L, 2_000L to 0L).let {
        it.porocilo(0L, false, 3_000L); it.porocilo(0L, true, 90_000L)
        preveriEnako("po dolgi pavzi: rok tece znova", false, it.velja(91_000L, zvokIgra = false))
    }
    preveriEnako("rezerva po zavrnjenem toku: mesto zvoka, ne 0", 120, P.nadaljujSek(zadnjeMestoMs = 0L, zvokMs = 0L, cakajoceMs = 120_000L))
    preveriEnako("nadaljuj od javljenega mesta, ne od vsote zvoka", 46, P.nadaljujSek(zadnjeMestoMs = 46_400L, zvokMs = 90_000L))
    preveriEnako("mesto ni znano: vsota zvoka", 44, P.nadaljujSek(zadnjeMestoMs = 0L, zvokMs = 44_700L))
    preveriEnako("stran v ozadju stoji: premor", true, P.ozadjeStoji(zelja = true, igralObOdhodu = true, polozajObOdhodu = 61_000, polozajZdaj = 61_000, odOdhodaMs = 6_000))
    preveriEnako("stran v ozadju igra: naprej", false, P.ozadjeStoji(zelja = true, igralObOdhodu = true, polozajObOdhodu = 61_000, polozajZdaj = 66_500, odOdhodaMs = 6_000))
    preveriEnako("se nalaga ob odhodu: ni premora", false, P.ozadjeStoji(zelja = true, igralObOdhodu = false, polozajObOdhodu = 0, polozajZdaj = 0, odOdhodaMs = 9_000))
    preveriEnako("pred rokom: se ne", false, P.ozadjeStoji(zelja = true, igralObOdhodu = true, polozajObOdhodu = 61_000, polozajZdaj = 61_000, odOdhodaMs = 2_000))
    preveriEnako("uporabnik je dal pavzo: nic", false, P.ozadjeStoji(zelja = false, igralObOdhodu = true, polozajObOdhodu = 61_000, polozajZdaj = 61_000, odOdhodaMs = 6_000))
    preveriEnako("prva napaka, naslednja obstaja: naprej", true, P.naprejPoNapaki(0, imaNaslednjo = true, zeliIgrati = true))
    preveriEnako("tretja napaka zapored: obstane", false, P.naprejPoNapaki(3, imaNaslednjo = true, zeliIgrati = true))
    preveriEnako("uporabnik je ustavil: ne naprej", false, P.naprejPoNapaki(0, imaNaslednjo = true, zeliIgrati = false))
    preveriEnako("brez naslednje: ne", false, P.naprejPoNapaki(0, imaNaslednjo = false, zeliIgrati = true))
    // Pregled TV 242, popravki B (glasba »od zacetka«): 403 sredi skladbe ohrani polozaj, ponovitev pred preskokom, znak zavrnitve.
    preveriEnako("403 sredi skladbe: polozaj ostane", 73_000L, P.mestoZaStran(trenutnoMs = 73_000, zacetekPoskusaMs = 0))
    preveriEnako("403: poskus z zacetnim mestom, predvajalnik se ni napredoval", 40_000L, P.mestoZaStran(trenutnoMs = 0, zacetekPoskusaMs = 40_000))
    preveriEnako("403 ob zacetku: od zacetka (null)", null, P.mestoZaStran(trenutnoMs = 0, zacetekPoskusaMs = 0))
    preveriEnako("neznan polozaj (TIME_UNSET): od zacetka (null)", null, P.mestoZaStran(trenutnoMs = -9_223_372_036_854_775_807L + 1, zacetekPoskusaMs = 0))
    preveriEnako("izpad omrezja sredi skladbe: ponovitev na mestu", true, P.ponoviNaMestu(zacelo = true, zeliIgrati = true, koda = 2002, mestoMs = 90_000, zdajMs = 100_000, zadnjaMs = 0))
    preveriEnako("ponovitev: uporabnik je dal pavzo, ne", false, P.ponoviNaMestu(zacelo = true, zeliIgrati = false, koda = 2002, mestoMs = 90_000, zdajMs = 100_000, zadnjaMs = 0))
    preveriEnako("ponovitev: skladba sploh ni zacela, ne", false, P.ponoviNaMestu(zacelo = false, zeliIgrati = true, koda = 2002, mestoMs = 90_000, zdajMs = 100_000, zadnjaMs = 0))
    preveriEnako("ponovitev: koda dekodiranja, ne", false, P.ponoviNaMestu(zacelo = true, zeliIgrati = true, koda = 4003, mestoMs = 90_000, zdajMs = 100_000, zadnjaMs = 0))
    preveriEnako("ponovitev: manj kot 5 s, ne", false, P.ponoviNaMestu(zacelo = true, zeliIgrati = true, koda = 2002, mestoMs = 4_000, zdajMs = 100_000, zadnjaMs = 0))
    preveriEnako("ponovitev: pred kratkim ze bila, ne", false, P.ponoviNaMestu(zacelo = true, zeliIgrati = true, koda = 2002, mestoMs = 90_000, zdajMs = 100_000, zadnjaMs = 90_000))
    preveriEnako("ena zavrnitev: ne velja za druge posnetke", false, P.zavrnitevZaVse("a", 1_000L, "a", 2_000L))
    preveriEnako("prva zavrnitev sploh: ne velja za vse", false, P.zavrnitevZaVse(null, 0L, "a", 2_000L))
    preveriEnako("drug posnetek zavrnjen v 30 min: velja za vse", true, P.zavrnitevZaVse("a", 1_000L, "b", 600_000L))
    preveriEnako("drug posnetek po 30 min: ne velja za vse", false, P.zavrnitevZaVse("a", 1_000L, "b", 1_000L + P.ZAVRNJEN_VELJA_MS))
    // Lastnik 13. 12. 2026: stevec zavrnitev se po uspesnem predvajanju ponastavi (ZnakZavrnitve).
    run {
        val z = ZnakZavrnitve(); val T = P.ZAVRNJEN_VELJA_MS
        z.zavrni("a", 1_000)
        preveriEnako("ena zavrnitev: druga skladba ni na strani", false, z.velja("b", 2_000))
        preveriEnako("ena zavrnitev: ista skladba na strani", true, z.velja("a", 2_000))
        z.zavrni("b", 3_000)
        preveriEnako("druga zavrnitev drugega posnetka: vse na strani", true, z.velja("c", 4_000))
        preveriEnako("po 30 min znak poteče", false, z.velja("c", 3_000 + T))
        val y = ZnakZavrnitve()
        y.zavrni("a", 1_000); y.uspeh(); y.zavrni("b", 3_000)
        preveriEnako("uspeh vmes: stevec ponastavljen, druga skladba ni na strani", false, y.velja("c", 4_000))
        preveriEnako("uspeh vmes: zavrnjena skladba ostane na strani", true, y.velja("b", 4_000))
        val x = ZnakZavrnitve()
        x.zavrni("a", 1_000); x.zavrni("b", 2_000); x.uspeh()
        preveriEnako("uspeh po dveh zavrnitvah: vse spet v Media3", false, x.velja("c", 3_000))
    }
    // 13. 12. 2026 (TV, 16:52): skladba igra, okvir pa se ni javil - sistem javlja aktiven zvok: brez ponovnega nalaganja (zacetek od zacetka).
    preveriEnako("15 s, zvok igra, brez porocila: ni zastoja", false, P.zastoj(15_000L, 0L, pripravljeno = false, zelja = true, zvokIgra = true))
    preveriEnako("44 s, zvok igra: se vedno odlog", false, P.zastoj(44_999L, 0L, pripravljeno = false, zelja = true, zvokIgra = true))
    preveriEnako("45 s, zvok igra, se brez porocila: odlog je mejen, zastoj", true, P.zastoj(45_000L, 0L, pripravljeno = false, zelja = true, zvokIgra = true))
    preveriEnako("15 s, zvok NE igra: zastoj kot prej", true, P.zastoj(15_000L, 0L, pripravljeno = false, zelja = true, zvokIgra = false))
    preveriEnako("zvok igra, a uporabnik je na pavzi: brez zastoja", false, P.zastoj(60_000L, 0L, pripravljeno = false, zelja = false, zvokIgra = true))
    // 13. 12. 2026: ponovno nalaganje polne strani nadaljuje tam, kjer je zvok ze igral (ne od zacetka).
    preveriEnako("brez zvoka: od zacetka", 0, P.nadaljujOdSek(0L))
    preveriEnako("zvok 45,5 s: od 45 s", 45, P.nadaljujOdSek(45_500L))
    preveriEnako("zvok manj kot 5 s: od zacetka", 0, P.nadaljujOdSek(4_999L))
    preveriEnako("negativno (napaka): od zacetka", 0, P.nadaljujOdSek(-7L))
    preveriEnako("meja 4 h", 14400, P.nadaljujOdSek(30L * 3600_000L))
    println(if (napak == 0) "VSE OK" else "NAPAK: $napak")
    if (napak > 0) kotlin.system.exitProcess(1)
}
