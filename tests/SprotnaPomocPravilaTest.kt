package si.safeer.tv.os

private var napak = 0

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) =
    if (pricakovano == dobljeno) println("  ok  $opis") else { napak++; println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno") }

/** Vodja 5. 11. 2026: pomocnik je dobil nadomestek SkrivniDodatki namesto pravega naslova (in to vsaka naprava). */
fun main() {
    println("Preizkus vira za pomocnika sprotne pretvorbe")
    val P = SprotnaPomocPravila
    val nadomestek = "https://webtor.io/safeer-skrito-" + SkrivnostiPravila.odtis("https://webtor.io/x?token=t")
    val pravi = "https://webtor.io/x?token=t"
    val dejanski = { n: String -> if (n == nadomestek) pravi else n }
    preveriEnako("nadomestek: ozji krog dobi PRAVI naslov", pravi, P.naslov(nadomestek, true, dejanski))
    preveriEnako("nadomestek: naprava zunaj ozjega kroga nic", null, P.naslov(nadomestek, false, dejanski))
    preveriEnako("nadomestek, ki ga ni mogoce razresiti: nic (ne lazen naslov)", null, P.naslov(nadomestek, true) { it })
    preveriEnako("navaden vir: nespremenjen vsem", "https://cdn.example/f.mkv", P.naslov("https://cdn.example/f.mkv", false, dejanski))
    preveriEnako("skrivnost: nadomestek", true, P.nosiSkrivnost(nadomestek, false))
    preveriEnako("skrivnost: glave toka", true, P.nosiSkrivnost("https://cdn.example/f.mkv", true))
    preveriEnako("skrivnost: navaden vir brez glav", false, P.nosiSkrivnost("https://cdn.example/f.mkv", false))
    preveriEnako("sme: skrivnost samo ozji krog", listOf(true, false, true, true),
        listOf(P.sme(true, true), P.sme(true, false), P.sme(false, false), P.sme(false, true)))
    preveriEnako("glave: ozji krog", mapOf("X-Api-Key" to "k"), P.glave(mapOf("X-Api-Key" to "k"), true))
    preveriEnako("glave: zunaj ozjega kroga nic", emptyMap<String, String>(), P.glave(mapOf("X-Api-Key" to "k"), false))

    // Pregled 6. 11. 2026 (H1): vir na napravi v Linku - fp+token streznika datotek je nosilni zeton te naprave.
    val naNapravi = "https://192.168.1.20:8443/d/abc"
    preveriEnako("H1: streznik datotek je skrivnost", true, P.nosiSkrivnost(naNapravi, false, imaStreznik = true))
    preveriEnako("H1: streznik -> pomocnik zunaj ozjega kroga ne", false, P.sme(P.nosiSkrivnost(naNapravi, false, imaStreznik = true), false))
    preveriEnako("H1: streznik -> ozji krog da", true, P.sme(P.nosiSkrivnost(naNapravi, false, imaStreznik = true), true))
    // H2: surov naslov z zetonom (brez nadomestka) - samo ozji krog, tudi ce ga kdo poda mimo izbire kandidatov.
    for (surov in listOf("https://webtor.io/token/eyJhbGciOiJIUzI1NiJ9abcdefghij1234567890/stremio/manifest.json",
            "https://torrentio.strem.fun/realdebrid=Q2xE9f8kLmN0pR5sT7uVwXyZ1234/stream/movie/tt1.json",
            "https://cdn.example/f.mkv?token=Q2xE9f8kLmN0pR5sT7uVwXyZ1234")) {
        preveriEnako("H2: surov skrivni naslov je skrivnost: $surov", true, P.nosiSkrivnost(surov, false))
        preveriEnako("H2: surov skrivni naslov zunaj ozjega kroga nic", null, P.naslov(surov, false, dejanski))
        preveriEnako("H2: surov skrivni naslov ozji krog dobi", surov, P.naslov(surov, true, dejanski))
    }
    // 26. 12. 2026: posnetek iz vrste prek pomocnika.
    preveriEnako("tok je isti posnetek", "splet:a", P.izvirniId("splet:a#live"))
    preveriEnako("navaden id ostane", "splet:a", P.izvirniId("splet:a"))
    preveriEnako("tok, ustavljen sredi posnetka, ni konec", false, P.tokKoncan(60_000, 300_000))
    preveriEnako("tok pri koncu posnetka je konec", true, P.tokKoncan(298_000, 300_000))
    preveriEnako("neznano trajanje: konec", true, P.tokKoncan(60_000, 0))
    // 26. 12. 2026: konec toka - stanje x dogodek. Trajanje vira je lahko napacno, zato o koncu odloci pomocnik.
    val N = SprotnaPomocPravila.PoToku.NAPREJ; val K = SprotnaPomocPravila.PoToku.KONEC; val C = SprotnaPomocPravila.PoToku.CAKAJ; val V = SprotnaPomocPravila.PoToku.VPRASAJ
    // 26. 12. 2026: oba testna telefona sta brez dekodirnika DTS in TrueHD; film s TrueHD je kljub temu najprej dobil telefon.
    for (m in listOf("audio/true-hd", "audio/vnd.dts", "audio/vnd.dts.hd", "audio/vnd.dts.hd;profile=lbr", "audio/vnd.dts.uhd;profile=p2")) {
        preveriEnako("$m: telefon sele za racunalnikom", 1L, P.ocenaZvoka(1_008_192_008L, m, false))
        preveriEnako("$m: racunalnik s ffmpeg", 4_096_004L, P.ocenaZvoka(4_096_004L, m, true))
    }
    preveriEnako("video ali navaden zvok: ocena ostane", listOf(9L, 9L, 9L), listOf("video/avc", "audio/eac3", "").map { P.ocenaZvoka(9L, it, false) })
    preveriEnako("kdor ne more, tudi zdaj ne more", 0L, P.ocenaZvoka(0L, "audio/true-hd", false))
    // 26. 12. 2026 (izmerjeno na TV): telefon na mobilnih podatkih datoteke doma ne doseze - TV je nanj cakal 16 s.
    preveriEnako("telefon zdoma", true, P.zdoma("https://192.0.2.1:39011/live/abc", "192.0.2.1"))
    preveriEnako("telefon doma", false, P.zdoma("https://192.168.0.21:39011/live/192.0.2.1", "192.0.2.1"))
    preveriEnako("neveljaven naslov", false, P.zdoma("https://[", "192.0.2.1"))
    // 26. 12. 2026 (izmerjeno na TV): seznam je datoteko, ki je TV ne zna, preskocil, preden je pomocnik sploh dobil prosnjo.
    preveriEnako("seznam: pred preskokom vprasaj pomocnika", true, P.cakajPomoc(true, true, false, true, false))
    preveriEnako("seznam: nihce ne more pomagati -> naprej", false, P.cakajPomoc(true, true, false, true, true))
    preveriEnako("seznam: brez zaslona predvajanja -> naprej", false, P.cakajPomoc(true, false, false, true, false))
    preveriEnako("seznam: napaka povezave -> naprej", false, P.cakajPomoc(true, true, false, false, false))
    preveriEnako("seznam: tok pomocnika resuje zaslon", false, P.cakajPomoc(true, true, true, true, false))
    preveriEnako("zadnja ali edina: obicajna pot", false, P.cakajPomoc(false, true, false, true, false))
    // Kartica naslednje epizode in njen samodejni zacetek: samo, ko je posnetek res koncan.
    preveriEnako("epizoda: konec toka med previjanjem ni konec", false, P.posnetekKoncan(true, 2_590_000L, 2_600_000L, true))
    preveriEnako("epizoda: prekinjen tok sredi epizode ni konec", false, P.posnetekKoncan(false, 1_200_000L, 2_600_000L, false))
    preveriEnako("epizoda: pomocnik potrdi, da je pretvoril vse", true, P.posnetekKoncan(false, 1_200_000L, 2_600_000L, true))
    preveriEnako("epizoda: konec pri koncu", true, P.posnetekKoncan(false, 2_595_000L, 2_600_000L, false))
    for ((opis, pric, dob) in listOf(
        Triple("previjanje sredi", C, P.poToku(true, 60_000, 300_000)),
        Triple("previjanje pri koncu", C, P.poToku(true, 299_000, 300_000)),
        Triple("previjanje, trajanje neznano", C, P.poToku(true, 60_000, 0)),
        Triple("pri koncu", N, P.poToku(false, 299_000, 300_000)),
        Triple("trajanje neznano", N, P.poToku(false, 60_000, 0)),
        Triple("pred koncem: vprasaj", V, P.poToku(false, 60_000, 300_000))))
        preveriEnako("konec toka: $opis", pric, dob)
    for ((opis, pric, dob) in listOf(
        Triple("pretvorjen do konca (trajanje vira je napacno)", N, P.poOdgovoru(true, "")),
        Triple("pomocnik javi napako", K, P.poOdgovoru(true, "napaka")),
        Triple("se pretvarja (obstal)", K, P.poOdgovoru(false, "")),
        Triple("ni odgovora ali toka", K, P.poOdgovoru(null, ""))))
        preveriEnako("odgovor pomocnika: $opis", pric, dob)
    preveriEnako("jezik, ki igra, gre prvi", listOf("it", "sl", "en"), P.jeziki("it", listOf("sl", "en")))
    preveriEnako("brez znanega jezika ostane obicajni red", listOf("en"), P.jeziki("und", listOf("en")))
    preveriEnako("brez podvajanja", listOf("en"), P.jeziki("en", listOf("en")))
    // Seznam datotek iz mape, dokler eno od njih predvaja pomocnik.
    val S = SprotnaPomocPravila.Seznam.ODLOZI; val O = SprotnaPomocPravila.Seznam.OHRANI; val B = SprotnaPomocPravila.Seznam.OBNOVI; val X = SprotnaPomocPravila.Seznam.POCISTI
    for ((opis, pric, dob) in listOf(
        Triple("pomocnik prevzame datoteko iz seznama", S, P.seznam("b#live", 1, null, "b", 3)),
        Triple("nov tok iste datoteke (previjanje)", O, P.seznam("b#live", 1, "b", "b#live", 1)),
        Triple("vrnitev na izvirnik", B, P.seznam("b", 1, "b", "b#live", 1)),
        Triple("drug posamezen posnetek", X, P.seznam("x", 1, "b", "b#live", 1)),
        Triple("nov seznam", X, P.seznam("b", 3, "b", "b#live", 1)),
        Triple("pomocnik za posamezen film", X, P.seznam("f#live", 1, null, "f", 1)),
        Triple("pomocnik za drug posnetek kot igra", X, P.seznam("x#live", 1, null, "b", 3))))
        preveriEnako("seznam: $opis", pric, dob)
    // Zaseden pomocnik: pocakamo in vprasamo znova, a ne v nedogled in ne, ce nihce ni samo zacasno zaseden.
    for ((opis, pric, dob) in listOf(
        Triple("prevec obremenjen je zacasno", true, P.zacasnoZaseden("preobremenjen")),
        Triple("malo pomnilnika je zacasno", true, P.zacasnoZaseden("malo_pomnilnika")),
        Triple("baterija ni zacasna", false, P.zacasnoZaseden("baterija")),
        Triple("brez razloga ni zacasno", false, P.zacasnoZaseden("")),
        Triple("zaseden: vprasaj znova", true, P.vprasajZnova(true, 0, 7)),
        Triple("zadnji poskus", false, P.vprasajZnova(true, P.NAJVEC_POSKUSOV, 7)),
        Triple("nihce ni zaseden", false, P.vprasajZnova(false, 0, 7)),
        Triple("posnetek ni v vrsti: pozen tok bi zacel sam", false, P.vprasajZnova(true, 0, null)),
        Triple("molk vseh naprav (mrtva povezava): vprasaj znova", true, P.vprasajZnova(false, 0, 7, molk = true)),
        Triple("molk po novi povezavi: naprav res ni", false, P.vprasajZnova(false, P.NAJVEC_MOLKOV, 7, molk = true)),
        Triple("zaseden ima prednost pred molkom", true, P.vprasajZnova(true, P.NAJVEC_MOLKOV, 7, molk = true)),
        Triple("cakanje skupaj najvec minuta", true, P.NAJVEC_POSKUSOV * P.PREMOR_MS <= 60_000L)))
        preveriEnako("zasedenost: $opis", pric, dob)
    // Vrnitev na zaslon predvajanja: stece natanko to, kar je odhod prekinil.
    for ((opis, pric, dob) in listOf(
        Triple("nic prekinjenega", SprotnaPomocPravila.Vrnitev.NIC, P.obVrnitvi(false, false, false, false, false)),
        Triple("priprava Usenet", SprotnaPomocPravila.Vrnitev.PRIPRAVA, P.obVrnitvi(true, false, true, true, true)),
        Triple("previjanje pred napako starega toka", SprotnaPomocPravila.Vrnitev.PREVIJANJE, P.obVrnitvi(false, true, false, true, false)),
        Triple("iskanje se tece: ne podvoji", SprotnaPomocPravila.Vrnitev.NIC, P.obVrnitvi(false, false, true, true, true)),
        Triple("predvajalnik stoji z napako", SprotnaPomocPravila.Vrnitev.NAPAKA, P.obVrnitvi(false, false, false, true, true)),
        Triple("slaba sled brez napake", SprotnaPomocPravila.Vrnitev.SLED, P.obVrnitvi(false, false, false, false, true))))
        preveriEnako("vrnitev: $opis", pric, dob)
    if (napak > 0) { println("NAPAK: $napak"); kotlin.system.exitProcess(1) }
    println("Vse v redu.")
}
