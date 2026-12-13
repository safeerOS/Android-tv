package si.safeer.tv.os

private var napak = 0

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) =
    if (pricakovano == dobljeno) println("  ok  $opis") else { napak++; println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno") }

/** Naloga 118: mini predvajalnik kot dock ob robu domacega zaslona ([MiniPredvajalnikPravila]). */
fun main() {
    // Lastnik 18. 11. 2026: pilule mini predvajalnika z daljincem ni mogoce doseci (izmerjeno na TV z adb).
    val F = MiniPredvajalnikPravila.CiljFokusa.values().associateBy { it.name }
    check(MiniPredvajalnikPravila.izberiFokus(odprt = false, gumbVidenInFokusiran = false, pilulaVidnaInFokusirana = true) == F["PILULA"]) { "zaprt dock: pilula" }
    check(MiniPredvajalnikPravila.izberiFokus(odprt = true, gumbVidenInFokusiran = true, pilulaVidnaInFokusirana = false) == F["GUMB"]) { "odprt dock: gumb Predvajaj" }
    check(MiniPredvajalnikPravila.izberiFokus(odprt = true, gumbVidenInFokusiran = false, pilulaVidnaInFokusirana = true) == F["PILULA"]) {
        "stanje odprto, a kartica skrita: rezerva je vidna pilula (prej NIC in pilula nedosegljiva)" }
    check(MiniPredvajalnikPravila.izberiFokus(odprt = false, gumbVidenInFokusiran = false, pilulaVidnaInFokusirana = false) == F["NIC"]) { "nic vidnega: nic" }
    // Lastnik 9. 11. 2026 (posnetek TV): X na SmartTube ni zaprl predvajanja - seja na premoru je ostala v malem predvajalniku.
    check(!MiniPredvajalnikPravila.prikaziTujo("org.smarttube.stable", false, "org.smarttube.stable")) { "ustavljena z X: skrita" }
    check(MiniPredvajalnikPravila.prikaziTujo("org.smarttube.stable", true, "org.smarttube.stable")) { "spet igra: prikazana" }
    check(MiniPredvajalnikPravila.prikaziTujo("com.spotify.tv", false, "org.smarttube.stable")) { "druga aplikacija na premoru: prikazana" }
    // Lastnik 27. 10. 2026: stikali samodejnega nadaljevanja v predvajalniku.
    run {
        val P = MiniPredvajalnikPravila
        val enako = { opis: String, pricakovano: Any?, dobljeno: Any? ->
            if (pricakovano != dobljeno) { println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno"); kotlin.system.exitProcess(1) }
            else println("  ok  $opis")
        }
        enako("privzeto: naslednja skladba", P.PO_KONCU_NASLEDNJA, P.poKoncuSkladbe(naslednja = true, album = true, imaNaslednjo = true))
        enako("privzeto: po zadnji skladbi naprej (mix)", P.PO_KONCU_MIX, P.poKoncuSkladbe(naslednja = true, album = true, imaNaslednjo = false))
        enako("naslednja izklopljena: konec po trenutni", P.PO_KONCU_KONEC, P.poKoncuSkladbe(naslednja = false, album = true, imaNaslednjo = true))
        enako("album izklopljen: po zadnji skladbi konec", P.PO_KONCU_KONEC, P.poKoncuSkladbe(naslednja = true, album = false, imaNaslednjo = false))
        enako("album izklopljen: skladbe albuma se vedno naprej", P.PO_KONCU_NASLEDNJA, P.poKoncuSkladbe(naslednja = true, album = false, imaNaslednjo = true))
    }

    // Lastnik in vodja 27. 10. 2026 (TV beta 14): Nadaljuj pri filmu, dock nad spodnjo vrstico.
    run {
        val P = MiniPredvajalnikPravila
        val enako = { opis: String, pricakovano: Any?, dobljeno: Any? ->
            if (pricakovano != dobljeno) { println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno"); kotlin.system.exitProcess(1) }
            else println("  ok  $opis")
        }
        enako("film na pavzi: Predvajaj odpre celozaslonski predvajalnik", P.ODPRI_PREDVAJALNIK, P.dejanjePredvajaj(video = true, igra = false))
        enako("film igra: Pavza ostane pavza", P.PREKLOPI_ZVOK, P.dejanjePredvajaj(video = true, igra = true))
        enako("glasba na pavzi: preklopi kot doslej", P.PREKLOPI_ZVOK, P.dejanjePredvajaj(video = false, igra = false))
        enako("klik na naslov filma: predvajalnik", P.ODPRI_PREDVAJALNIK, P.klikNaslova(true))
        enako("klik na naslov glasbe: Medijski center", P.ODPRI_MEDIJE, P.klikNaslova(false))
        enako("dock spodaj: nad spodnjo vrstico", 120, P.dodatniRob(P.PRIVZETO, spodaj = 120))
        enako("dock zgoraj: brez odmika", 0, P.dodatniRob(P.ZGORAJ, spodaj = 120))
        enako("dock levo: samo levi odmik", 0, P.dodatniRob(P.LEVO, spodaj = 120))
        enako("negativen odmik ni mogoc", 0, P.dodatniRob(P.PRIVZETO, spodaj = -5))
    }

    println("Preizkus mini predvajalnika (dock)")

    preveriEnako("privzeto spodaj", "spodaj", MiniPredvajalnikPravila.mesto(null))
    preveriEnako("shranjeno levo", "levo", MiniPredvajalnikPravila.mesto("levo"))
    preveriEnako("velike crke in presledki", "desno", MiniPredvajalnikPravila.mesto(" DESNO "))
    preveriEnako("neznana vrednost: privzeto", "spodaj", MiniPredvajalnikPravila.mesto("sredina"))
    preveriEnako("v seznamu ni dock", false, MiniPredvajalnikPravila.jeDock("seznam"))
    preveriEnako("zgoraj je dock", true, MiniPredvajalnikPravila.jeDock("zgoraj"))
    preveriEnako("levo pokoncen", true, MiniPredvajalnikPravila.pokoncen("levo"))
    preveriEnako("desno pokoncen", true, MiniPredvajalnikPravila.pokoncen("desno"))
    preveriEnako("spodaj vodoraven", false, MiniPredvajalnikPravila.pokoncen("spodaj"))

    preveriEnako("skladba tu: viden", true, MiniPredvajalnikPravila.viden(imaSkladbo = true, oddaljenoKajIgra = false))
    preveriEnako("igra na drugi napravi: viden", true, MiniPredvajalnikPravila.viden(imaSkladbo = false, oddaljenoKajIgra = true))
    preveriEnako("nic ne igra: ni ga", false, MiniPredvajalnikPravila.viden(imaSkladbo = false, oddaljenoKajIgra = false))

    val prag = 24f
    preveriEnako("spodaj: poteg gor odpre", MiniPredvajalnikPravila.ODPRI, MiniPredvajalnikPravila.poPotegu("spodaj", 3f, -80f, prag))
    preveriEnako("spodaj: poteg dol zapre", MiniPredvajalnikPravila.ZAPRI, MiniPredvajalnikPravila.poPotegu("spodaj", 0f, 60f, prag))
    preveriEnako("zgoraj: poteg dol odpre", MiniPredvajalnikPravila.ODPRI, MiniPredvajalnikPravila.poPotegu("zgoraj", 0f, 60f, prag))
    preveriEnako("zgoraj: poteg gor zapre", MiniPredvajalnikPravila.ZAPRI, MiniPredvajalnikPravila.poPotegu("zgoraj", 0f, -60f, prag))
    preveriEnako("levo: poteg desno odpre", MiniPredvajalnikPravila.ODPRI, MiniPredvajalnikPravila.poPotegu("levo", 70f, 5f, prag))
    preveriEnako("levo: poteg levo zapre", MiniPredvajalnikPravila.ZAPRI, MiniPredvajalnikPravila.poPotegu("levo", -70f, 5f, prag))
    preveriEnako("desno: poteg levo odpre", MiniPredvajalnikPravila.ODPRI, MiniPredvajalnikPravila.poPotegu("desno", -70f, 0f, prag))
    preveriEnako("desno: poteg desno zapre", MiniPredvajalnikPravila.ZAPRI, MiniPredvajalnikPravila.poPotegu("desno", 70f, 0f, prag))
    preveriEnako("kratek poteg: nic", MiniPredvajalnikPravila.NIC, MiniPredvajalnikPravila.poPotegu("spodaj", 0f, -10f, prag))
    preveriEnako("poteg vzdolz roba: nic", MiniPredvajalnikPravila.NIC, MiniPredvajalnikPravila.poPotegu("spodaj", 120f, -40f, prag))
    preveriEnako("v seznamu: potegi nic", MiniPredvajalnikPravila.NIC, MiniPredvajalnikPravila.poPotegu("seznam", 0f, -200f, prag))

    preveriEnako("odprt brez dotika 8 s: skrij", true, MiniPredvajalnikPravila.samodejnoSkrij(true, false, 1_000L, 9_000L))
    preveriEnako("odprt, nedaven dotik: ostane", false, MiniPredvajalnikPravila.samodejnoSkrij(true, false, 5_000L, 9_000L))
    preveriEnako("fokus daljinca: ostane", false, MiniPredvajalnikPravila.samodejnoSkrij(true, true, 0L, 60_000L))
    preveriEnako("ze skrit: nic", false, MiniPredvajalnikPravila.samodejnoSkrij(false, false, 0L, 60_000L))

    // Pregled C4: dock se ne gradi ob vsaki osvezitvi
    preveriEnako("se ni zgrajen: zgradi", true, MiniPredvajalnikPravila.zgradiZnova(null, "spodaj", false))
    preveriEnako("isto mesto, na zaslonu: samo osvezi", false, MiniPredvajalnikPravila.zgradiZnova("spodaj", "spodaj", true))
    preveriEnako("novo mesto: zgradi", true, MiniPredvajalnikPravila.zgradiZnova("spodaj", "levo", true))
    preveriEnako("ni vec na zaslonu: zgradi", true, MiniPredvajalnikPravila.zgradiZnova("spodaj", "spodaj", false))
    preveriEnako("neznano shranjeno = privzeto: samo osvezi", false, MiniPredvajalnikPravila.zgradiZnova("spodaj", "sredina", true))

    // Lastnik 27. 10.: drsnik casa in zvocnik v docku
    preveriEnako("skladba s trajanjem: drsnik", true, MiniPredvajalnikPravila.drsnik(180_000L, radio = false, oddaljeno = false))
    preveriEnako("radio: brez drsnika", false, MiniPredvajalnikPravila.drsnik(180_000L, radio = true, oddaljeno = false))
    preveriEnako("brez trajanja (nalaga): brez drsnika", false, MiniPredvajalnikPravila.drsnik(0L, radio = false, oddaljeno = false))
    preveriEnako("druga naprava: brez drsnika", false, MiniPredvajalnikPravila.drsnik(180_000L, radio = false, oddaljeno = true))
    preveriEnako("skladba tu: gumb zvocnik", true, MiniPredvajalnikPravila.gumbZvocnik(imaSkladbo = true, oddaljeno = false))
    preveriEnako("druga naprava: brez gumba zvocnik", false, MiniPredvajalnikPravila.gumbZvocnik(imaSkladbo = true, oddaljeno = true))
    preveriEnako("polovica skladbe = 500", 500, MiniPredvajalnikPravila.korakDrsnika(90_000L, 180_000L))
    preveriEnako("cez konec = 1000", 1000, MiniPredvajalnikPravila.korakDrsnika(999_000L, 180_000L))
    preveriEnako("brez trajanja = 0", 0, MiniPredvajalnikPravila.korakDrsnika(5_000L, 0L))
    preveriEnako("korak 250 = cetrtina", 45_000L, MiniPredvajalnikPravila.casIzDrsnika(250, 180_000L))
    preveriEnako("korak cez meje", 180_000L, MiniPredvajalnikPravila.casIzDrsnika(5000, 180_000L))

    // Obvestilo kot medijski predvajalnik (zaklenjen zaslon, hitre nastavitve)
    val O = ObvestiloPredvajanjaPravila
    preveriEnako("skladba z naslednjo", listOf(O.NAZAJ, O.PREKLOPI, O.NAPREJ, O.NA_NAPRAVI, O.USTAVI), O.dejanja(imaNaslednjo = true, radio = false))
    preveriEnako("zadnja skladba: Nazaj ostane", listOf(O.NAZAJ, O.PREKLOPI, O.NA_NAPRAVI, O.USTAVI), O.dejanja(imaNaslednjo = false, radio = false))
    preveriEnako("radio: tudi na napravi", listOf(O.PREKLOPI, O.NA_NAPRAVI, O.USTAVI), O.dejanja(imaNaslednjo = true, radio = true))
    preveriEnako("strnjeno: nazaj, preklopi, naprej", listOf(0, 1, 2), O.strnjeno(O.dejanja(true, false)).toList())
    preveriEnako("strnjeno brez Ustavi", listOf(0, 1), O.strnjeno(O.dejanja(false, false)).toList())
    preveriEnako("strnjeno radio", listOf(0), O.strnjeno(O.dejanja(true, true)).toList())

    // Lastnik 27. 10.: »Predvajaj na napravi« - zvocniki v omrezju, naprave Linka, nazadnje Bluetooth (sistem)
    val N = PredvajajNaNapraviPravila
    // C4: prazen seznam, ker se tok YouTube razresuje, ni »ni v omrezju«
    check(N.cakaTok(zaZvocnik = false, jeYoutube = true, znanoNe = false)) { "YouTube brez toka: pripravljam" }
    check(!N.cakaTok(false, true, true) && !N.cakaTok(true, true, false) && !N.cakaTok(false, false, false)) { "znano ne / pripravljen / ni YouTube: ni pripravljam" }
    preveriEnako("zvocnika in naprava, sistem zadnji",
        listOf(N.ZVOCNIK to 0, N.ZVOCNIK to 1, N.NAPRAVA to 0, N.SISTEM to 0), N.izbire(2, 1))
    preveriEnako("v omrezju nic: isci znova, nato Bluetooth/sistem", listOf(N.ISCI_ZNOVA to 0, N.SISTEM to 0), N.izbire(0, 0))
    preveriEnako("samo naprave Linka: isci znova pred njimi", listOf(N.ISCI_ZNOVA to 0, N.NAPRAVA to 0, N.SISTEM to 0), N.izbire(0, 1))

    println("\n== naloga 42 B: glasnost v docku ==")
    preveriEnako("gumbi: tisje in glasneje med zvocnikom in skrij", listOf("prejsnja", "predvajaj", "naslednja", "zvocnik", "tisje", "glasneje", "skrij"),
        MiniPredvajalnikPravila.GUMBI)
    preveriEnako("igra tu: glasnost te naprave", MiniPredvajalnikPravila.GLASNOST_TU, MiniPredvajalnikPravila.ciljGlasnosti(false, false))
    preveriEnako("igra na zvocniku: zvocnik", MiniPredvajalnikPravila.GLASNOST_ZVOCNIK, MiniPredvajalnikPravila.ciljGlasnosti(false, true))
    preveriEnako("upravlja drugo napravo: tista naprava", MiniPredvajalnikPravila.GLASNOST_DRUGA, MiniPredvajalnikPravila.ciljGlasnosti(true, false))
    preveriEnako("druga naprava ima prednost pred zvocnikom", MiniPredvajalnikPravila.GLASNOST_DRUGA, MiniPredvajalnikPravila.ciljGlasnosti(true, true))
    preveriEnako("korak druge naprave", 5, MiniPredvajalnikPravila.KORAK_DRUGA)

    // Zunanji pregled 3. 11. 2026: tipka Predvajaj na domu pri videu odpre cel zaslon; dock se po vrnitvi spet skrije.
    run {
        val P = MiniPredvajalnikPravila
        check(P.tipkaNaDomu(P.TIPKA_PLAY, video = true, igra = false, naZvocniku = false, zaslonOdprt = false) == P.ODPRI_PREDVAJALNIK) { "play pri filmu na pavzi" }
        check(P.tipkaNaDomu(P.TIPKA_PREKLOPI, video = true, igra = false, naZvocniku = false, zaslonOdprt = false) == P.ODPRI_PREDVAJALNIK) { "play/pavza pri filmu na pavzi" }
        check(P.tipkaNaDomu(P.TIPKA_PREKLOPI, video = true, igra = true, naZvocniku = false, zaslonOdprt = false) == P.PREKLOPI_ZVOK) { "film igra: pavza" }
        check(P.tipkaNaDomu(P.TIPKA_PLAY, video = false, igra = false, naZvocniku = false, zaslonOdprt = false) == P.PREKLOPI_ZVOK) { "glasba kot doslej" }
        check(P.tipkaNaDomu(P.TIPKA_PLAY, video = true, igra = false, naZvocniku = false, zaslonOdprt = true) == P.PREKLOPI_ZVOK) { "zaslon ze odprt" }
        check(P.znovaSkrivanje(odprt = true, viden = true, casovnikTece = false)) { "po vrnitvi na dom" }
        check(!P.znovaSkrivanje(odprt = true, viden = true, casovnikTece = true)) { "casovnik ze tece" }
        check(!P.znovaSkrivanje(odprt = false, viden = true, casovnikTece = false)) { "skrit dock" }
        println("  ok  tipka Predvajaj na domu in samodejno skrivanje po vrnitvi")
    }

    // Lastnik 28. 10. 2026: gumb »Zatemni zaslon« samo za zvok na tej napravi
    check(MiniPredvajalnikPravila.gumbZatemni(true, false, false))
    check(!MiniPredvajalnikPravila.gumbZatemni(true, true, false)) { "video" }
    check(MiniPredvajalnikPravila.gumbZatemni(true, true, false, true)) { "YouTube posnetek (glasba): zatemnitev dovoljena" }
    check(!MiniPredvajalnikPravila.gumbZatemni(true, true, true, true)) { "YouTube na drugi napravi: ne" }
    check(!MiniPredvajalnikPravila.gumbZatemni(true, false, true)) { "druga naprava" }
    check(!MiniPredvajalnikPravila.gumbZatemni(false, false, false)) { "nic ne igra" }

    println("\n== Del A: sodobna kartica na Domu ==")
    val P = MiniPredvajalnikPravila
    preveriEnako("prikazMc: Dom, ni podstrani", P.KARTICA, P.prikazMc(naDomu = true, imaSkladbo = true, podstranOdprta = false))
    preveriEnako("prikazMc: Dom, podstran", P.ZNAK, P.prikazMc(naDomu = true, imaSkladbo = true, podstranOdprta = true))
    preveriEnako("prikazMc: drug zavihek", P.ZNAK, P.prikazMc(naDomu = false, imaSkladbo = true, podstranOdprta = false))
    preveriEnako("prikazMc: nic nalozeno", P.MC_NIC, P.prikazMc(naDomu = true, imaSkladbo = false, podstranOdprta = false))

    preveriEnako("casNapredka: z urami", "1:16:05 / 2:10:00", P.casNapredka(4565000L, 7800000L))
    preveriEnako("casNapredka: brez ur", "3:05 / 4:12", P.casNapredka(185000L, 252000L))
    preveriEnako("casNapredka: radio/tok v zivo", "", P.casNapredka(10000L, 0L))

    preveriEnako("gumbiKartice: glasba", listOf("prejsnja", "predvajaj", "naslednja"), P.gumbiKartice(video = false, radio = false))
    preveriEnako("gumbiKartice: video", listOf("predvajaj"), P.gumbiKartice(video = true, radio = false))
    preveriEnako("gumbiKartice: radio", listOf("predvajaj"), P.gumbiKartice(video = false, radio = true))

    // Tocka 28 (7. 11. 2026): DOL z dna vsebine na dock.
    preveriEnako("dolNaDock: dno vsebine, dock viden", true, P.dolNaDock(false, true, false))
    preveriEnako("dolNaDock: vsebina ima se spodaj", false, P.dolNaDock(true, true, false))
    preveriEnako("dolNaDock: dock skrit ali nefokusabilen", false, P.dolNaDock(false, false, false))
    preveriEnako("dolNaDock: dock ze ima fokus", false, P.dolNaDock(false, true, true))

    // Naloga #38 (lastnik 6. 11. 04:25, 8. 11. 02:58): kartica na Domu ves cas - igra, Nadaljuj ali nic.
    preveriEnako("stanjeKartice: igra na Domu -> KARTICA", P.KARTICA, P.stanjeKartice(naDomu = true, podstranOdprta = false, imaSkladbo = true, imaNadaljevanje = true))
    preveriEnako("stanjeKartice: nic ne igra, nedokoncano obstaja -> NADALJUJ", P.NADALJUJ, P.stanjeKartice(true, false, false, true))
    preveriEnako("stanjeKartice: nic ne igra, nic nedokoncanega -> nic", P.MC_NIC, P.stanjeKartice(true, false, false, false))
    preveriEnako("stanjeKartice: podstran odprta -> nic (znak)", P.MC_NIC, P.stanjeKartice(true, true, true, true))
    preveriEnako("stanjeKartice: drug razdelek -> nic (znak)", P.MC_NIC, P.stanjeKartice(false, false, true, true))
    preveriEnako("jeNedokoncano: 40 % filma", true, P.jeNedokoncano(true, 40_000L, 100_000L))
    preveriEnako("jeNedokoncano: komaj zacet (1 %) ne", false, P.jeNedokoncano(true, 1_000L, 100_000L))
    preveriEnako("jeNedokoncano: odgledan (96 %) ne", false, P.jeNedokoncano(true, 96_000L, 100_000L))
    preveriEnako("jeNedokoncano: glasba ne", false, P.jeNedokoncano(false, 40_000L, 100_000L))
    preveriEnako("jeNedokoncano: brez trajanja ne", false, P.jeNedokoncano(true, 40_000L, 0L))
    preveriEnako("videoVOkencu: Dom, kartica vidna, video -> da", true, P.videoVOkencu(true, false, true, true))
    preveriEnako("videoVOkencu: podstran -> ne", false, P.videoVOkencu(true, true, true, true))
    preveriEnako("videoVOkencu: kartica skrita -> ne", false, P.videoVOkencu(true, false, false, true))
    preveriEnako("videoVOkencu: glasba -> ne", false, P.videoVOkencu(true, false, true, false))
    preveriEnako("pokaziKajIgra: samo nazadnje -> ne", false, P.pokaziKajIgra(listOf(false, false)))
    preveriEnako("pokaziKajIgra: ena igra -> da", true, P.pokaziKajIgra(listOf(false, true)))
    preveriEnako("pokaziKajIgra: brez naprav -> ne", false, P.pokaziKajIgra(emptyList()))

    // Lastnik 8. 11. 2026 06:17 (Kinema): pas na Domu nikoli prazen - nic ne igra in ni nedokoncanega -> izbor dneva.
    preveriEnako("pas: nic, izbor -> IZBOR", MiniPredvajalnikPravila.IZBOR, MiniPredvajalnikPravila.stanjeKartice(true, false, false, false, imaIzbor = true))
    preveriEnako("pas: nadaljevanje ima prednost pred izborom", MiniPredvajalnikPravila.NADALJUJ, MiniPredvajalnikPravila.stanjeKartice(true, false, false, true, imaIzbor = true))
    preveriEnako("pas: igra ima prednost", MiniPredvajalnikPravila.KARTICA, MiniPredvajalnikPravila.stanjeKartice(true, false, true, true, imaIzbor = true))
    preveriEnako("pas: zunaj Doma ga ni", MiniPredvajalnikPravila.MC_NIC, MiniPredvajalnikPravila.stanjeKartice(false, false, false, false, imaIzbor = true))
    val ids = listOf("tt3", "tt1", "tt2")
    preveriEnako("izbor dneva: dan 0 -> najmanjsi id", 1, MiniPredvajalnikPravila.izborDneva(ids, 0))
    preveriEnako("izbor dneva: dan 1 -> naslednji", 2, MiniPredvajalnikPravila.izborDneva(ids, 1))
    preveriEnako("izbor dneva: dan 3 -> spet prvi", 1, MiniPredvajalnikPravila.izborDneva(ids, 3))
    preveriEnako("izbor dneva: vrstni red vrstic ne vpliva", "tt1", listOf("tt2", "tt1", "tt3").let { it[MiniPredvajalnikPravila.izborDneva(it, 0)] })
    preveriEnako("izbor dneva: prazno -> -1", -1, MiniPredvajalnikPravila.izborDneva(emptyList(), 5))
    preveriEnako("krajevni dan: 23:30 UTC v Ljubljani (+1 h) je ze naslednji dan", 1L, MiniPredvajalnikPravila.krajevniDan(86_400_000L - 1_800_000L, 3_600_000))

    // CodeRabbit 8. 11. 2026: okence Doma samo, ko je Dom MC zagnan (cilj vrnitve); z Datotekami vmes je ustavljen.
    preveriEnako("okenceNaDomu: Dom zagnan s kartico -> da", true, MiniPredvajalnikPravila.okenceNaDomu(true, false, true, false, true))
    preveriEnako("okenceNaDomu: Dom ustavljen (Datoteke vmes) -> ne", false, MiniPredvajalnikPravila.okenceNaDomu(false, false, true, false, true))
    preveriEnako("okenceNaDomu: Dom koncuje -> ne", false, MiniPredvajalnikPravila.okenceNaDomu(true, true, true, false, true))
    preveriEnako("okenceNaDomu: drug razdelek -> ne", false, MiniPredvajalnikPravila.okenceNaDomu(true, false, false, false, true))
    preveriEnako("okenceNaDomu: podstran odprta -> ne", false, MiniPredvajalnikPravila.okenceNaDomu(true, false, true, true, true))
    preveriEnako("okenceNaDomu: brez kartice -> ne", false, MiniPredvajalnikPravila.okenceNaDomu(true, false, true, false, false))
    preveriEnako("okenceNaDomu: predvajalnik brez povrsine (splet) -> ne", false, MiniPredvajalnikPravila.okenceNaDomu(true, false, true, false, true, povrsinaMozna = false))
    // Slepi pregled 8. 11. 2026 (1, 4): okence ne pripne, ko je zaslon predvajanja odprt ali predvajalnik ne zna povrsine.
    preveriEnako("okenceSmePripeti: zaslon zaprt, povrsina mozna -> da", true, MiniPredvajalnikPravila.okenceSmePripeti(false, true))
    preveriEnako("okenceSmePripeti: zaslon odprt -> ne", false, MiniPredvajalnikPravila.okenceSmePripeti(true, true))
    preveriEnako("okenceSmePripeti: splet brez povrsine -> ne", false, MiniPredvajalnikPravila.okenceSmePripeti(false, false))
    preveriEnako("pas: video v okencu -> ostane v pasu", false, MiniPredvajalnikPravila.predvajajNaCelZaslon(true, false, true, true))
    preveriEnako("pas: okence brez povrsine -> cel zaslon", true, MiniPredvajalnikPravila.predvajajNaCelZaslon(true, false, true, false))
    preveriEnako("pas: video ni v okencu -> cel zaslon", true, MiniPredvajalnikPravila.predvajajNaCelZaslon(true, false, false, true))
    preveriEnako("pas: video igra -> premor v pasu", false, MiniPredvajalnikPravila.predvajajNaCelZaslon(true, true, false, false))
    preveriEnako("pas: zvok -> v pasu", false, MiniPredvajalnikPravila.predvajajNaCelZaslon(false, false, false, false))
    preveriEnako("pas TV: ustavljen video -> cel zaslon", true, MiniPredvajalnikPravila.predvajajVPasuNaCelZaslonTv(true, true, false))
    preveriEnako("pas TV: video igra -> premor v pasu", false, MiniPredvajalnikPravila.predvajajVPasuNaCelZaslonTv(true, true, true))
    preveriEnako("pas TV: zvok -> v pasu", false, MiniPredvajalnikPravila.predvajajVPasuNaCelZaslonTv(true, false, false))
    preveriEnako("pas telefon: ustavljen video -> v pasu", false, MiniPredvajalnikPravila.predvajajVPasuNaCelZaslonTv(false, true, false))
    // Slepi pregled (2): skrito okence z videom -> pavza, razen ce sliko prevzame zaslon, menjava konfiguracije ali YouTube zvok.
    preveriEnako("pavzaObSkritju: video tece, nic drugega -> pavza", true, MiniPredvajalnikPravila.pavzaObSkritjuOkenca(true, true, false, false, false))
    preveriEnako("pavzaObSkritju: zaslon predvajanja odprt -> ne", false, MiniPredvajalnikPravila.pavzaObSkritjuOkenca(true, true, true, false, false))
    preveriEnako("pavzaObSkritju: menjava konfiguracije -> ne", false, MiniPredvajalnikPravila.pavzaObSkritjuOkenca(true, true, false, true, false))
    preveriEnako("pavzaObSkritju: YouTube zvok -> ne", false, MiniPredvajalnikPravila.pavzaObSkritjuOkenca(true, true, false, false, true))
    preveriEnako("pavzaObSkritju: glasba -> ne", false, MiniPredvajalnikPravila.pavzaObSkritjuOkenca(false, true, false, false, false))
    preveriEnako("pavzaObSkritju: video ze na pavzi -> ne", false, MiniPredvajalnikPravila.pavzaObSkritjuOkenca(true, false, false, false, false))

    // Lastnik 8. 11. 2026 06:30: mali predvajalnik kaze in upravlja tudi glasbo drugih aplikacij (SmartTube).
    preveriEnako("dock: SmartTube igra, nase na premoru -> tuje", MiniPredvajalnikPravila.VIR_TUJE, MiniPredvajalnikPravila.virDocka(true, false, false, true, true))
    preveriEnako("dock: nase igra -> nase", MiniPredvajalnikPravila.VIR_NASE, MiniPredvajalnikPravila.virDocka(true, true, false, true, true))
    preveriEnako("dock: samo tuje na premoru -> tuje", MiniPredvajalnikPravila.VIR_TUJE, MiniPredvajalnikPravila.virDocka(false, false, false, true, false))
    preveriEnako("dock: nase na premoru, tuje na premoru -> nase", MiniPredvajalnikPravila.VIR_NASE, MiniPredvajalnikPravila.virDocka(true, false, false, true, false))
    preveriEnako("dock: druga naprava pred tujim premorom", MiniPredvajalnikPravila.VIR_ODDALJENO, MiniPredvajalnikPravila.virDocka(false, false, true, true, false))
    preveriEnako("dock: nic -> nic", MiniPredvajalnikPravila.VIR_NIC, MiniPredvajalnikPravila.virDocka(false, false, false, false, false))
    preveriEnako("tuja seja: prva, ki igra", 1, MiniPredvajalnikPravila.izberiTujo(listOf(2, 3, 2)))
    preveriEnako("tuja seja: medpomnjenje steje kot igra", 0, MiniPredvajalnikPravila.izberiTujo(listOf(6, 2)))
    preveriEnako("tuja seja: brez igre prva na premoru", 1, MiniPredvajalnikPravila.izberiTujo(listOf(1, 2)))
    preveriEnako("tuja seja: ustavljene ne", -1, MiniPredvajalnikPravila.izberiTujo(listOf(0, 1)))
    preveriEnako("tuja za prikaz: brez naslova ne", false, MiniPredvajalnikPravila.tujaZaPrikaz("", 3))
    preveriEnako("tuja brez naslova: ime aplikacije", "SmartTube", MiniPredvajalnikPravila.naslovTuje("", "SmartTube"))
    preveriEnako("tuja z naslovom: naslov", "Pesem", MiniPredvajalnikPravila.naslovTuje("Pesem", "SmartTube"))
    preveriEnako("brez naslova in imena: ni prikaza", false, MiniPredvajalnikPravila.tujaZaPrikaz(MiniPredvajalnikPravila.naslovTuje("", ""), 3))
    preveriEnako("tuja za prikaz: ustavljena ne", false, MiniPredvajalnikPravila.tujaZaPrikaz("Pesem", 1))
    preveriEnako("tuja za prikaz: premor da", true, MiniPredvajalnikPravila.tujaZaPrikaz("Pesem", 2))
    // Slepi pregled 8. 11. 2026: preskok na naslednjo skladbo, povezovanje in previjanje so »igra«.
    for (st in listOf(4, 5, 8, 9, 10, 11)) preveriEnako("tuja igra: stanje $st", true, MiniPredvajalnikPravila.tujaIgra(st))
    preveriEnako("tuja igra: premor ne", false, MiniPredvajalnikPravila.tujaIgra(2))
    preveriEnako("tuja seja: med skladbama (10) ima prednost pred premorom", 1, MiniPredvajalnikPravila.izberiTujo(listOf(2, 10)))
    val zd = 100_000_000L
    preveriEnako("zascitena: igra", true, MiniPredvajalnikPravila.tujaZascitena(true, 0L, zd))
    preveriEnako("zascitena: premor iz docka pred 2 min", true, MiniPredvajalnikPravila.tujaZascitena(false, zd - 120_000L, zd))
    preveriEnako("zascitena: premor iz docka pred 11 min ne", false, MiniPredvajalnikPravila.tujaZascitena(false, zd - 660_000L, zd))
    preveriEnako("zascitena: premor ob Domov (ne iz docka) ne", false, MiniPredvajalnikPravila.tujaZascitena(false, 0L, zd))

    // Lastnik 11. 11. 2026: Luna v malem predvajalniku je vrnila v Medijski center. Vzrok (izmerjeno na TV): Predvajanje brez taskAffinity
    // + NEW_TASK -> sistem je prinesel v ospredje staro nalogo Glasbe (affinity si.safeer.os) in zaslona ni zagnal.
    run {
        val koren = listOf(".", "..").map { java.io.File(it) }.firstOrNull { java.io.File(it, "AndroidManifest.xml").exists() }
        if (koren == null) { napak++; println("  NAPAKA  manifest ni najden (zazeni iz korena projekta)") } else {
            val manifest = java.io.File(koren, "AndroidManifest.xml").readText()
            val oznaka = { ime: String -> Regex("<activity android:name=\"si\\.safeer\\.tv\\.os\\.$ime\"[^>]*>").find(manifest)?.value ?: "" }
            val afiniteta = { ime: String -> Regex("android:taskAffinity=\"([^\"]*)\"").find(oznaka(ime))?.groupValues?.get(1) }
            preveriEnako("Predvajanje ima isto nalogo kot Glasba", afiniteta("GlasbaActivity"), afiniteta("PredvajanjeActivity"))
            val vir = java.io.File(koren, "src/main/kotlin/si/safeer/tv/os/MiniPredvajalnik.kt").readText()
            val zatemni = vir.substringAfter("private fun zatemni()").substringBefore("\n    }\n")
            preveriEnako("zatemni() ne uporablja NEW_TASK", false, zatemni.contains("FLAG_ACTIVITY_NEW_TASK"))
        }
    }

    run {
        val P = MiniPredvajalnikPravila
        preveriEnako("nadaljuj s pasu: video igra -> cel zaslon", true, P.celZaslonPoNadaljuj(1000L, 5000L, true, true, false))
        preveriEnako("nadaljuj s pasu: se ne igra -> pocakaj", false, P.celZaslonPoNadaljuj(1000L, 5000L, true, false, false))
        preveriEnako("nadaljuj s pasu: ni video (glasba) -> ostane v pasu", false, P.celZaslonPoNadaljuj(1000L, 5000L, false, true, false))
        preveriEnako("nadaljuj s pasu: zaslon ze odprt -> ne odpiraj znova", false, P.celZaslonPoNadaljuj(1000L, 5000L, true, true, true))
        preveriEnako("nadaljuj s pasu: ni zahteve (0) -> ne", false, P.celZaslonPoNadaljuj(0L, 5000L, true, true, false))
        preveriEnako("nadaljuj s pasu: po roku ne odpre", false, P.celZaslonPoNadaljuj(1000L, 1000L + P.CELOZASLONSKO_ROK_MS + 1, true, true, false))
        preveriEnako("nadaljuj s pasu: tocno ob roku se odpre", true, P.celZaslonPoNadaljuj(1000L, 1000L + P.CELOZASLONSKO_ROK_MS, true, true, false))
    }

    // C26: zapis casa napredka ne sme odvisiti od jezika naprave (arabske/perzijske stevke).
    run {
        val prej = java.util.Locale.getDefault()
        try {
            for (jezik in listOf("ar-EG", "fa-IR")) {
                java.util.Locale.setDefault(java.util.Locale.forLanguageTag(jezik))
                preveriEnako("casNapredka brez ur ($jezik)", "1:05 / 3:20", MiniPredvajalnikPravila.casNapredka(65_000, 200_000))
                preveriEnako("casNapredka z urami ($jezik)", "1:01:05 / 2:03:20", MiniPredvajalnikPravila.casNapredka(3_665_000, 7_400_000))
            }
        } finally { java.util.Locale.setDefault(prej) }
    }

    if (napak == 0) println("MiniPredvajalnikPravilaTest: OK") else { println("Napak: $napak"); System.exit(1) }
}
