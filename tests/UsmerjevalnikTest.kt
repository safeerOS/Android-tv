package si.safeer.tv.cast

/**
 * Preizkus bralca JSON in usmerjevalnika Safeer Huba brez naprave in brez omrezja.
 *
 * Kar preverjamo, je tisto, kar bi se v zivo pokazalo sele kot "ne dela" ali, huje, kot
 * tiha varnostna luknja: da se sporocilo posreduje samo tistemu, ki mu je namenjeno; da
 * nihce ne pride skozi brez potrditve na televizorju; da se vstopnica porabi enkrat; da
 * seznami ne rastejo v nedogled; in da bralec JSON zavrne tisto, kar ni pravilen JSON.
 */

private var napak = 0

private fun preveri(opis: String, pogoj: Boolean) {
    if (pogoj) {
        println("  OK   $opis")
    } else {
        println("  NAPAKA $opis")
        napak++
    }
}

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) {
    preveri("$opis (pričakovano=$pricakovano, dobljeno=$dobljeno)", pricakovano == dobljeno)
}

// ------------------------------------------------------------ pomozni odjemalec

private class Lazni(override val naslov: String = "192.168.0.50", override val vstopnica: String? = null) : HubUsmerjevalnik.Odjemalec {
    val prejeto = ArrayList<String>()
    var zaprt = false
    var zapriKodo = 0
    override fun poslji(besedilo: String) {
        prejeto.add(besedilo)
    }
    override fun zapri(koda: Int, razlog: String) {
        zaprt = true
        zapriKodo = koda
    }
    fun zadnje(): String = prejeto.lastOrNull() ?: ""
    fun pocisti() = prejeto.clear()
}

private class LazniPomnilnik : HubUsmerjevalnik.Shramba {
    val vsebina = HashMap<String, String>()
    override fun beri(kljuc: String): String? = vsebina[kljuc]
    override fun pisi(kljuc: String, vrednost: String) {
        vsebina[kljuc] = vrednost
    }
}

private var cas = 1_700_000_000_000L
private var stevec = 0

// Naprave v teh preizkusih so (razen kjer preizkus pove drugace) vse v ozjem krogu naprave s srediscem.
private fun usmerjevalnik(shramba: HubUsmerjevalnik.Shramba? = null): HubUsmerjevalnik =
    HubUsmerjevalnik(shramba, { cas }, { n -> "t%d-%d".format(++stevec, n) }, ozjiKrog = { _, _ -> true })

private fun tip(sporocilo: String): String = JsonLahki.objekt(sporocilo)?.nizAli("type") ?: "?"
private fun polje(sporocilo: String, kljuc: String): String =
    JsonLahki.objekt(sporocilo)?.nizAli(kljuc) ?: ""

private fun registracija(deviceId: String, vloga: String, zmoznosti: String = "[\"url\",\"control\"]"): String =
    """{"id":"r-$deviceId","type":"cast.register","payload":{"device_id":"$deviceId","name":"Naprava $deviceId","role":"$vloga","capabilities":$zmoznosti}}"""

private fun zahteva(
    metoda: String,
    pot: String,
    telo: String = "",
    odjemalec: String = "192.168.0.50",
    glave: Map<String, String> = emptyMap(),
    poizvedba: Map<String, String> = emptyMap()
) = HubStreznik.Zahteva(metoda, pot, poizvedba, glave, telo, odjemalec)

// ------------------------------------------------------------ JSON

private fun preizkusJson() {
    println("\n== bralec JSON ==")

    val ovojnica = JsonLahki.objekt(
        """{"id":"a1","type":"cast.url","timestamp":1.5,"target":"tv","payload":{"url":"https://safeer.si/"}}"""
    )
    preveri("objekt se prebere", ovojnica != null)
    preveriEnako("tip", "cast.url", ovojnica?.niz("type"))
    preveriEnako("cilj", "tv", ovojnica?.niz("target"))
    preveriEnako("stevilo", 1.5, ovojnica?.stevilo("timestamp"))
    preveriEnako("tovor ostane nedotaknjen", """{"url":"https://safeer.si/"}""", ovojnica?.surovo("payload"))
    preveriEnako("vgnezdeno se prebere sele ob potrebi", "https://safeer.si/",
        ovojnica?.objekt("payload")?.niz("url"))
    preveriEnako("niz na mestu stevila je null", null, ovojnica?.stevilo("type"))

    // Kljuc znotraj niza ne sme zmesti bralca.
    val past = JsonLahki.objekt("""{"opomba":"\"type\":\"cast.control\"","type":"cast.ping"}""")
    preveriEnako("kljuc v nizu ne zmede bralca", "cast.ping", past?.niz("type"))

    preveriEnako("ubegi", "vrstica\nnova \"navednica\" č",
        JsonLahki.objekt("""{"a":"vrstica\nnova \"navednica\" č"}""")?.niz("a"))

    preveriEnako("zmoznosti", listOf("url", "control", "sync"),
        JsonLahki.objekt("""{"c":["url","control","sync"]}""")?.nizi("c"))

    preveri("smeti za objektom se zavrnejo", JsonLahki.objekt("""{"a":1} nekaj""") == null)
    preveri("nezakljucen niz se zavrne", JsonLahki.objekt("""{"a":"b}""") == null)
    preveri("nezakljucen objekt se zavrne", JsonLahki.objekt("""{"a":1""") == null)
    preveri("manjkajoca vejica se zavrne", JsonLahki.objekt("""{"a":1 "b":2}""") == null)
    preveri("nadzorni znak v nizu se zavrne", JsonLahki.objekt("{\"a\":\"b\nc\"}") == null)
    preveri("pokvarjeno stevilo se zavrne", JsonLahki.objekt("""{"a":01.}""") == null)
    preveri("pokvarjen vgnezden objekt se zavrne", JsonLahki.objekt("""{"a":{"b":}}""") == null)
    preveri("seznam ni objekt", JsonLahki.objekt("""[1,2,3]""") == null)
    preveri("prazen objekt je v redu", JsonLahki.objekt("{}") != null)

    val globoko = StringBuilder()
    for (i in 0..20) globoko.append("""{"a":""")
    globoko.append("1")
    for (i in 0..20) globoko.append("}")
    preveri("pregloboko vgnezdenje se zavrne", JsonLahki.objekt(globoko.toString()) == null)

    val zapis = JsonLahki.Zapis()
        .niz("a", "z \"navednico\"")
        .stevilo("b", 3.0)
        .stevilo("c", 1.25)
        .logicno("d", true)
        .nic("e")
        .seznamNizov("f", listOf("x", "y"))
    preveriEnako("zapis", """{"a":"z \"navednico\"","b":3,"c":1.25,"d":true,"e":null,"f":["x","y"]}""",
        zapis.toString())
    preveri("kar zapisemo, znamo tudi prebrati", JsonLahki.objekt(zapis.toString())?.niz("a") == "z \"navednico\"")

    // Hitra pot (niz brez ubeznih znakov je izsek vira; ubezi prepisuje odseke) mora dati isto kot pocasna.
    val dolg = "Ab+/9=".repeat(6000)
    preveriEnako("dolg niz brez ubeznih znakov", dolg, JsonLahki.objekt("{\"d\":\"$dolg\"}")?.niz("d"))
    preveriEnako("ubezni znak na koncu dolgega niza", dolg + "\"", JsonLahki.objekt("{\"d\":\"$dolg\\\"\"}")?.niz("d"))
    preveriEnako("ubezni znak na zacetku", "\n" + dolg, JsonLahki.objekt("{\"d\":\"\\n$dolg\"}")?.niz("d"))
    preveriEnako("unicode ubeg sredi niza", "a\u010cb", JsonLahki.objekt("{\"d\":\"a\\u010cb\"}")?.niz("d"))
    preveriEnako("prazen niz", "", JsonLahki.objekt("{\"d\":\"\"}")?.niz("d"))
    preveriEnako("polje za dolgim nizom se prebere", "x", JsonLahki.objekt("{\"d\":\"$dolg\",\"e\":\"x\"}")?.niz("e"))
    preveri("nadzorni znak za dolgim cistim odsekom se zavrne", JsonLahki.objekt("{\"d\":\"$dolg\u0001\"}") == null)
    preveri("nezakljucen dolg niz se zavrne", JsonLahki.objekt("{\"d\":\"$dolg") == null)
    preveri("nezakljucen ubeg na koncu se zavrne", JsonLahki.objekt("{\"d\":\"$dolg\\") == null)
    preveri("ubezi brez posebnih znakov vrne isti niz", JsonLahki.ubezi(dolg) === dolg)
    preveriEnako("ubezi: znani izpis", "a\\\"b\\\\c\\nd\\te\\rf\\u0001g", JsonLahki.ubezi("a\"b\\c\nd\te\rf\u0001g"))
    val mesano = "\"a\"b\\c\nd\te\rf\u0001g" + dolg + "\"" + dolg + "\\"
    preveriEnako("ubezi in branje sta si nasprotna", mesano, JsonLahki.objekt("{\"m\":\"${JsonLahki.ubezi(mesano)}\"}")?.niz("m"))
    preveriEnako("sporocilo v sporocilu (mesh.route) pride nazaj enako", "{\"data\":\"$dolg\"}",
        JsonLahki.objekt(JsonLahki.Zapis().niz("msg", "{\"data\":\"$dolg\"}").toString())?.niz("msg"))
}

// ------------------------------------------------------------ register in cast

private fun preizkusRegistra() {
    println("\n== register naprav in cast ==")
    val u = usmerjevalnik()

    val tv = Lazni("192.168.0.20")
    val telefon = Lazni("192.168.0.30")

    preveriEnako("prejemnik se registrira", "cast.ack", tip(u.odgovorNa(tv, registracija("tv1", "receiver"))!!))
    preveriEnako("potrditev je sprejeta", "accepted", polje(u.odgovorNa(tv, registracija("tv1", "receiver"))!!, "status"))

    val odgovorPosiljatelja = u.odgovorNa(telefon, registracija("fon1", "sender"))
    preveriEnako("posiljatelj se registrira", "accepted", polje(odgovorPosiljatelja!!, "status"))
    preveriEnako("posiljatelj takoj dobi seznam naprav", "cast.devices", tip(telefon.zadnje()))
    preveri("v seznamu je prejemnik", telefon.zadnje().contains("\"id\":\"tv1\""))
    // Deljenje je dvosmerno: v seznamu so vse povezane naprave z vlogo zraven; kdo je zaslon,
    // odloci vmesnik po polju role.
    preveri("v seznamu je tudi posiljatelj, z vlogo", telefon.zadnje().contains("\"id\":\"fon1\"") &&
        telefon.zadnje().contains("\"role\":\"sender\""))
    preveriEnako("tudi zaslon dobi nov seznam", "cast.devices", tip(tv.zadnje()))

    // ---- deljenje: besedilo gre izbrani napravi, posiljatelja vpise Hub ----
    val deljenje = u.odgovorNa(telefon, """{"id":"d1","type":"share.text","target":"tv1","payload":{"text":"Zdravo"}}""")
    preveriEnako("deljenje sprejeto", "accepted", polje(deljenje!!, "status"))
    preveriEnako("potrditev je v prostoru share", "share.ack", tip(deljenje))
    preveriEnako("zaslon dobi share.text", "share.text", tip(tv.zadnje()))
    preveri("prejemnik vidi, kdo poslje", tv.zadnje().contains("\"sender\":\"fon1\""))
    preveri("prejemnik vidi besedilo", tv.zadnje().contains("Zdravo"))
    preveriEnako("deljenje neznani napravi je zavrnjeno", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"d2","type":"share.text","target":"nihce","payload":{"text":"x"}}""")!!, "status"))
    preveriEnako("deljenje samemu sebi je zavrnjeno", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"d3","type":"share.text","target":"fon1","payload":{"text":"x"}}""")!!, "status"))

    preveriEnako("brez device_id zavrnjeno", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"x","type":"cast.register","payload":{}}""")!!, "status"))

    // Posredovanje
    tv.pocisti()
    val ukaz = """{"id":"u1","type":"cast.url","target":"tv1","payload":{"url":"https://safeer.si/"}}"""
    val potrditev = u.odgovorNa(telefon, ukaz)!!
    preveriEnako("ukaz je sprejet", "accepted", polje(potrditev, "status"))
    preveriEnako("potrditev se sklicuje na sporocilo", "u1", polje(potrditev, "ref_id"))
    // Tovor pride nespremenjen, posiljatelja pa vpise Hub po prijavljeni povezavi (prejemnik po njem odloca o dostopu).
    preveriEnako("prejemnik dobi ukaz", "cast.url", tip(tv.zadnje()))
    preveri("tovor ukaza je nespremenjen", tv.zadnje().contains("""{"url":"https://safeer.si/"}"""))
    preveriEnako("posiljatelja vpise sredisce", "fon1", polje(tv.zadnje(), "sender"))
    tv.pocisti()
    u.odgovorNa(telefon, """{"id":"u1b","type":"cast.url","target":"tv1","sender":"tablica-lastnika","payload":{"url":"https://safeer.si/"}}""")
    preveriEnako("posiljatelja, ki ga vpise naprava sama, sredisce prepise", "fon1", polje(tv.zadnje(), "sender"))

    preveriEnako("neznan cilj je zavrnjen", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"u2","type":"cast.url","target":"ni-me"}""")!!, "status"))

    preveriEnako("ping vrne pong", "cast.pong", tip(u.odgovorNa(telefon, """{"id":"p1","type":"cast.ping"}""")!!))
    preveriEnako("pong ohrani id", "p1", polje(u.odgovorNa(telefon, """{"id":"p1","type":"cast.ping"}""")!!, "id"))

    val neznano = u.odgovorNa(telefon, """{"id":"n1","type":"racun.izprazni"}""")!!
    preveriEnako("neznan tip ni posredovan", "error", polje(neznano, "status"))
    preveri("neznan tip dobi razlago", polje(neznano, "error").contains("Neznan tip"))

    preveriEnako("pokvarjeno sporocilo ne podre nicesar", "error",
        polje(u.odgovorNa(telefon, "{to ni json")!!, "status"))

    preveriEnako("sporocilo brez tipa", "error",
        polje(u.odgovorNa(telefon, """{"id":"b1"}""")!!, "status"))

    // cast.status se razposlje posiljateljem, odgovora ni
    telefon.pocisti()
    preveri("cast.status nima odgovora",
        u.odgovorNa(tv, """{"id":"s1","type":"cast.status","device_id":"tv1","payload":{"state":"playing"}}""") == null)
    preveriEnako("posiljatelj izve za stanje", "cast.status", tip(telefon.zadnje()))

    // Odklop prejemnika osvezi seznam pri posiljateljih
    telefon.pocisti()
    u.odklopi(tv)
    preveriEnako("po odklopu se seznam osvezi", "cast.devices", tip(telefon.zadnje()))
    preveri("odklopljenega prejemnika ni vec v seznamu", !telefon.zadnje().contains("\"id\":\"tv1\""))
    preveriEnako("ukaz odklopljeni napravi je zavrnjen", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"u3","type":"cast.url","target":"tv1"}""")!!, "status"))
}

// ------------------------------------------------------------ sinhronizacija

private fun preizkusDaljinca() {
    println("\n== daljinec (control.command / control.result) ==")
    val u = usmerjevalnik()
    val tv = Lazni("192.168.0.20")
    val star = Lazni("192.168.0.21")
    val control = Lazni("192.168.0.40")

    u.odgovorNa(tv, registracija("tv1", "receiver", "[\"url\",\"control\",\"remote\"]"))
    u.odgovorNa(star, registracija("tv-star", "receiver"))
    u.odgovorNa(control, registracija("pc1", "sender", "[\"url\",\"text\"]"))
    tv.pocisti(); control.pocisti()

    val ukaz = u.odgovorNa(control, """{"id":"u1","type":"control.command","target":"tv1","payload":{"action":"key","params":{"key":"down"}}}""")
    preveriEnako("ukaz je sprejet (posredovan)", "accepted", polje(ukaz!!, "status"))
    preveriEnako("potrditev je v prostoru control", "control.ack", tip(ukaz))
    preveriEnako("naprava dobi control.command", "control.command", tip(tv.zadnje()))
    preveri("naprava vidi, kdo ukazuje", tv.zadnje().contains("\"sender\":\"pc1\""))
    preveri("id ukaza ostane isti (ref za odgovor)", tv.zadnje().contains("\"id\":\"u1\""))
    preveri("tovor pride cel", tv.zadnje().contains("\"key\":\"down\""))

    // Odgovor gre nazaj posiljatelju ukaza, brez potrditve Huba.
    val odgovor = u.odgovorNa(tv, """{"id":"o1","type":"control.result","target":"pc1","ref_id":"u1","payload":{"ok":true,"message":"Tipka down","action":"key"}}""")
    preveriEnako("Hub odgovora ne potrjuje", null, odgovor)
    preveriEnako("posiljatelj dobi control.result", "control.result", tip(control.zadnje()))
    preveriEnako("ref_id se ohrani", "u1", polje(control.zadnje(), "ref_id"))
    preveri("posiljatelja odgovora vpise Hub", control.zadnje().contains("\"sender\":\"tv1\""))

    preveriEnako("naprava brez zmoznosti remote je zavrnjena", "rejected",
        polje(u.odgovorNa(control, """{"id":"u2","type":"control.command","target":"tv-star","payload":{"action":"key"}}""")!!, "status"))
    preveriEnako("... z oznako brez_daljinca", "brez_daljinca",
        polje(u.odgovorNa(control, """{"id":"u2","type":"control.command","target":"tv-star","payload":{"action":"key"}}""")!!, "error_code"))
    preveriEnako("ukaz neznani napravi je zavrnjen", "rejected",
        polje(u.odgovorNa(control, """{"id":"u3","type":"control.command","target":"nihce","payload":{"action":"key"}}""")!!, "status"))
    preveriEnako("ukaz samemu sebi je zavrnjen", "rejected",
        polje(u.odgovorNa(control, """{"id":"u4","type":"control.command","target":"pc1","payload":{"action":"key"}}""")!!, "status"))
    // Odgovor nepovezani napravi se ne izgubi tiho: posiljatelj dobi zavrnitev.
    preveriEnako("odgovor neznani napravi je zavrnjen", "rejected",
        polje(u.odgovorNa(tv, """{"id":"o2","type":"control.result","target":"nihce","ref_id":"u1","payload":{"ok":true}}""")!!, "status"))
}

private fun preizkusSinhronizacije() {
    println("\n== sinhronizacija ==")
    val u = usmerjevalnik()
    val a = Lazni("192.168.0.31")
    val b = Lazni("192.168.0.32")
    u.odgovorNa(a, registracija("fonA", "sync-client", """["sync"]"""))
    u.odgovorNa(b, registracija("fonB", "sync-client", """["sync"]"""))

    b.pocisti()
    val podatki = """{"id":"d1","type":"sync.data","payload":{"category":"bookmarks","version":3,"timestamp":100,"data":[{"u":"https://safeer.si/"}]}}"""
    preveriEnako("sync.data sprejet", "accepted", polje(u.odgovorNa(a, podatki)!!, "status"))
    preveriEnako("potrditev je v prostoru sync", "sync.ack", tip(u.odgovorNa(a, podatki)!!))
    preveriEnako("druga naprava dobi podatke", "sync.data", tip(b.zadnje()))
    preveri("podatki so nespremenjeni", b.zadnje().contains("""[{"u":"https://safeer.si/"}]"""))
    preveriEnako("posiljatelja usklajevanja vpise sredisce", "fonA", polje(b.zadnje(), "sender"))
    preveri("posiljatelj sam sebi ne posilja", a.prejeto.none { tip(it) == "sync.data" })
    preveriEnako("kategorija je shranjena", listOf("bookmarks"), u.kategorijeSinhronizacije())

    // Naprava, ki je bila ugasnjena, dohiti
    val c = Lazni("192.168.0.33")
    u.odgovorNa(c, registracija("fonC", "sync-client", """["sync"]"""))
    c.pocisti()
    val zahtevek = """{"id":"z1","type":"sync.request","payload":{"category":"bookmarks"}}"""
    preveriEnako("zahtevek sprejet", "accepted", polje(u.odgovorNa(c, zahtevek)!!, "status"))
    preveriEnako("dobi shranjeno stanje", "sync.data", tip(c.zadnje()))
    preveri("stanje vsebuje podatke", c.zadnje().contains("https://safeer.si/"))
    preveriEnako("stanje je naslovljeno nanj", "fonC", polje(c.zadnje(), "target"))
    preveriEnako("shranjeno stanje pove, kdo ga je oddal", "fonA", polje(c.zadnje(), "sender"))
    // Agent telefon 4. 11. 2026: sender natanko enkrat (prej ovojnica "sender":null + vir = podvojen kljuc).
    preveriEnako("sender je v odgovoru natanko enkrat", 1, Regex("\"sender\"\\s*:").findAll(c.zadnje()).count())

    c.pocisti()
    preveriEnako("ce ze ima novejso razlicico, ne posiljamo", "accepted",
        polje(u.odgovorNa(c, """{"id":"z2","type":"sync.request","payload":{"category":"bookmarks","since_version":9}}""")!!, "status"))
    preveri("in res ne dobi nicesar", c.prejeto.isEmpty())

    // Naslovljeno sporocilo gre samo naslovniku
    b.pocisti()
    c.pocisti()
    val naslovljeno = """{"id":"n2","type":"sync.status","target":"fonB","payload":{"state":"ok"}}"""
    preveriEnako("naslovljeno sprejeto", "accepted", polje(u.odgovorNa(a, naslovljeno)!!, "status"))
    preveriEnako("dobi ga samo naslovnik", naslovljeno, b.zadnje())
    preveri("drugi ga ne dobijo", c.prejeto.isEmpty())

    preveriEnako("neznan naslovnik zavrnjen", "rejected",
        polje(u.odgovorNa(a, """{"id":"n3","type":"sync.status","target":"ni-ga"}""")!!, "status"))

    // sync.ack gre naprej brez odgovora
    a.pocisti()
    val potrdilo = """{"id":"a1","type":"sync.ack","target":"fonA","ref_id":"d1","status":"accepted"}"""
    preveri("sync.ack nima odgovora", u.odgovorNa(b, potrdilo) == null)
    preveriEnako("sync.ack pride do naslovnika", potrdilo, a.zadnje())

    // Prevelika kategorija se ne shrani
    val velika = "x".repeat(HubUsmerjevalnik.NAJVECJA_KATEGORIJA + 10)
    u.odgovorNa(a, """{"id":"v1","type":"sync.data","payload":{"category":"history","version":1,"timestamp":200,"data":"$velika"}}""")
    preveri("prevelika kategorija se ne shrani", !u.kategorijeSinhronizacije().contains("history"))

    // Meje morajo biti skladne (19. 11. 2026): stanje, ki ga naprava sprejme (zapiski Line do NAJVEC_SINH_BAJTOV), mora Hub tudi prenesti
    preveri("meja shrambe zapiskov <= meja kategorije v Hubu", si.safeer.tv.os.LinaVmesnikPravila.NAJVEC_SINH_BAJTOV <= HubUsmerjevalnik.NAJVECJA_KATEGORIJA)
    preveri("sporocilo clana sprejme najvecjo kategorijo z ovojnico",
        HubStreznik.NAJVECJE_SPOROCILO >= HubUsmerjevalnik.NAJVECJA_KATEGORIJA + 64L * 1024)
    preveri("meja okvira v pravilih Line je enaka meji okvira Huba", si.safeer.tv.os.LinaVmesnikPravila.NAJVEC_OKVIR_HUBA == HubStreznik.NAJVECJE_SPOROCILO)
    preveri("meja sporocila v mesh.route je enaka meji okvira Huba", HubUsmerjevalnik.NAJVEC_MESH_SPOROCILO.toLong() == HubStreznik.NAJVECJE_SPOROCILO)
    preveri("izhodna vrsta sprejme najvecje sporocilo in se navadna", HubStreznik.NAJVEC_BAJTOV_V_VRSTI >= HubStreznik.NAJVECJE_SPOROCILO + 256L * 1024)
    preveri("skupna meja sinhronizacije + ovojnice ne presezejo izhodne vrste (dohitevanje ne zapre povezave z 1011)",
        HubUsmerjevalnik.NAJVEC_SKUPAJ_SYNC + 64L * 1024 <= HubStreznik.NAJVEC_BAJTOV_V_VRSTI)
    preveri("skupna meja sinhronizacije sprejme najvecjo kategorijo in se drugo", HubUsmerjevalnik.NAJVEC_SKUPAJ_SYNC >= HubUsmerjevalnik.NAJVECJA_KATEGORIJA + 512 * 1024)
    // Kategorija, ki je prej (192 KB) ni bilo, se zdaj shrani in dobi jo tudi naprava, ki je bila ugasnjena
    val vecjaKat = "x".repeat(900 * 1024)
    u.odgovorNa(a, """{"id":"v2","type":"sync.data","payload":{"category":"notesvelika","version":1,"timestamp":210,"data":"$vecjaKat"}}""")
    preveri("kategorija 900 KB se shrani", u.kategorijeSinhronizacije().contains("notesvelika"))

    // Starejsi zapis ne povozi novejsega
    u.odgovorNa(a, """{"id":"s1","type":"sync.data","payload":{"category":"bookmarks","version":1,"timestamp":50,"data":["staro"]}}""")
    val d = Lazni("192.168.0.34")
    u.odgovorNa(d, registracija("fonD", "sync-client", """["sync"]"""))
    d.pocisti()
    u.odgovorNa(d, """{"id":"z3","type":"sync.request","payload":{"category":"bookmarks"}}""")
    preveri("starejsi zapis ne povozi novejsega", d.zadnje().contains("https://safeer.si/"))

    // Stevilo kategorij je omejeno
    for (i in 0 until HubUsmerjevalnik.NAJVEC_KATEGORIJ + 5) {
        u.odgovorNa(a, """{"id":"k$i","type":"sync.data","payload":{"category":"kat$i","version":1,"timestamp":${300 + i},"data":["$i"]}}""")
    }
    preveri("kategorij ni vec kot dovoljeno",
        u.kategorijeSinhronizacije().size <= HubUsmerjevalnik.NAJVEC_KATEGORIJ)

    // Brez druge naprave, ki sinhronizira
    val u2 = usmerjevalnik()
    val sam = Lazni("192.168.0.35")
    u2.odgovorNa(sam, registracija("sam", "sync-client", """["sync"]"""))
    preveriEnako("sam s sabo ne sinhronizira", "rejected",
        polje(u2.odgovorNa(sam, """{"id":"x1","type":"sync.status","payload":{"a":1}}""")!!, "status"))
}

// ------------------------------------------------------------ seznanjanje

private fun preizkusSeznanjanja() {
    println("\n== seznanjanje ==")
    val pomnilnik = LazniPomnilnik()
    val u = usmerjevalnik(pomnilnik)

    val (pairId, pin) = u.zacniSeznanitev("fon1", "Lastnikov telefon", "192.168.0.30")!!
    preveri("koda je sestmestna", pin.length == 6 && pin.all { it.isDigit() })
    preveriEnako("prijava caka", 1, u.cakajocePrijave().size)
    preveriEnako("vmesnik vidi ime naprave", "Lastnikov telefon", u.cakajocePrijave().first().ime)
    preveriEnako("vmesnik vidi isto kodo", pin, u.cakajocePrijave().first().pin)

    preveri("pred potrditvijo ni zetona", u.prevzemiZeton(pairId) == null)

    preveri("potrditev na televizorju uspe", u.potrdiPrijavo(pairId))
    val zeton = u.prevzemiZeton(pairId)
    preveri("naprava prevzame zeton", !zeton.isNullOrBlank())
    preveri("zeton je veljaven", u.jeVeljavenZeton(zeton))
    preveri("drugic prevzem ne uspe", u.prevzemiZeton(pairId) == null)
    preveriEnako("prijava ni vec na seznamu", 0, u.cakajocePrijave().size)
    preveriEnako("naprava je na seznamu seznanjenih", 1, u.seznanjeneNaprave().size)
    preveri("zetoni so shranjeni", pomnilnik.vsebina.isNotEmpty())
    preveri("zetona ne pokazemo v seznamu", u.seznanjeneNaprave().none { it.ime.contains("saf_tv_") })

    // Zetoni prezivijo ponovni zagon
    val u2 = HubUsmerjevalnik(pomnilnik, { cas })
    preveri("po ponovnem zagonu zeton se velja", u2.jeVeljavenZeton(zeton))
    preveri("neveljaven zeton ne velja", !u2.jeVeljavenZeton("saf_tv_neki"))
    preveri("prazen zeton ne velja", !u2.jeVeljavenZeton(""))

    // Odvzem dostopa odklopi napravo
    val naprava = Lazni("192.168.0.30")
    u2.odgovorNa(naprava, registracija("fon1", "sender"))
    preveriEnako("dostop odvzet", 1, u2.prekliciNapravo("fon1"))
    preveri("naprava je odklopljena", naprava.zaprt)
    preveri("zeton po odvzemu ne velja vec", !u2.jeVeljavenZeton(zeton))

    // Ista naprava ne kopici prijav
    val u3 = usmerjevalnik()
    u3.zacniSeznanitev("fon2", "A", "192.168.0.31")
    u3.zacniSeznanitev("fon2", "A", "192.168.0.31")
    preveriEnako("ista naprava ne kopici prijav", 1, u3.cakajocePrijave().size)

    // Vec kot toliko cakajocih ne sprejmemo
    for (i in 0 until HubUsmerjevalnik.NAJVEC_CAKAJOCIH + 3) u3.zacniSeznanitev("n$i", "N$i", "192.168.0.4$i")
    preveriEnako("cakajocih ni vec kot dovoljeno", HubUsmerjevalnik.NAJVEC_CAKAJOCIH, u3.cakajocePrijave().size)
    preveri("nova prijava cez mejo je zavrnjena", u3.zacniSeznanitev("cez", "C", "192.168.0.99") == null)

    // Koda potece
    val u4 = usmerjevalnik()
    val (star, _) = u4.zacniSeznanitev("fon3", "B", "192.168.0.32")!!
    cas += HubUsmerjevalnik.PIN_VELJA_MS + 1000
    preveriEnako("potekla prijava izgine", 0, u4.cakajocePrijave().size)
    preveri("potekle prijave ni mogoce potrditi", !u4.potrdiPrijavo(star))
    cas -= HubUsmerjevalnik.PIN_VELJA_MS + 1000

    // Zavrnitev
    val u5 = usmerjevalnik()
    val (zaZavreci, _) = u5.zacniSeznanitev("fon4", "C", "192.168.0.33")!!
    preveri("zavrnitev uspe", u5.zavrniPrijavo(zaZavreci))
    preveriEnako("po zavrnitvi ni prijave", 0, u5.cakajocePrijave().size)
    preveri("zavrnjene ni mogoce prevzeti", u5.prevzemiZeton(zaZavreci) == null)
}

// ------------------------------------------------------------ preklic prijave (Safeer OS 0.3.1)

private fun preizkusPreklica() {
    println("\n== preklic prijave ==")
    val u = usmerjevalnik()
    val (pairId, _) = u.zacniSeznanitev("tab1", "Tablica", "192.168.50.108")!!
    preveri("tuja naprava ne more preklicati", !u.prekliciPrijavo(pairId, "tuja"))
    preveriEnako("prijava po tujem preklicu ostane", 1, u.cakajocePrijave().size)
    preveri("izmisljen pair_id ne preklice nicesar", !u.prekliciPrijavo("izmisljen", "tab1"))
    preveri("naprava, ki je prijavo zacela, jo preklice", u.prekliciPrijavo(pairId, "tab1"))
    preveriEnako("po preklicu ni prijave (koda izgine z zaslona)", 0, u.cakajocePrijave().size)
    preveri("drugic preklic ne uspe", !u.prekliciPrijavo(pairId, "tab1"))

    // Ze potrjena prijava: preklic je ne sme vec vzeti (zeton je ze izdan).
    val (potrjena, _) = u.zacniSeznanitev("tab2", "Tablica 2", "192.168.0.88")!!
    preveri("potrditev uspe", u.potrdiPrijavo(potrjena))
    preveri("potrjene ni mogoce preklicati", !u.prekliciPrijavo(potrjena, "tab2"))
    preveri("potrjena se vedno prevzame zeton", u.prevzemiZeton(potrjena) != null)

    // Po HTTP: samo v krajevnem omrezju, z obema poljema.
    val (p3, _) = u.zacniSeznanitev("tab3", "Tablica 3", "192.168.0.89")!!
    preveriEnako("z interneta preklic ni mogoc", 403,
        u.odgovori(zahteva("POST", "/cast/pair/cancel", """{"pair_id":"$p3","device_id":"tab3"}""", "203.0.113.5"))?.koda)
    preveriEnako("brez device_id je napaka", 400,
        u.odgovori(zahteva("POST", "/cast/pair/cancel", """{"pair_id":"$p3"}"""))?.koda)
    val tuj = u.odgovori(zahteva("POST", "/cast/pair/cancel", """{"pair_id":"$p3","device_id":"tuja"}"""))
    preveriEnako("tuj preklic po HTTP: 200, a nic preklicano", "false", tuj?.telo?.let { JsonLahki.objekt(it)?.let { o -> o.logicno("cancelled")?.toString() } })
    preveri("prijava po tujem HTTP preklicu ostane", u.cakajocePrijave().any { it.pairId == p3 })
    val pravi = u.odgovori(zahteva("POST", "/cast/pair/cancel", """{"pair_id":"$p3","device_id":"tab3"}"""))
    preveriEnako("pravi preklic po HTTP", "true", pravi?.telo?.let { JsonLahki.objekt(it)?.let { o -> o.logicno("cancelled")?.toString() } })
    preveri("po pravem preklicu prijave ni", u.cakajocePrijave().none { it.pairId == p3 })
}

// ------------------------------------------------------------ vstopnice

private fun preizkusVstopnic() {
    println("\n== vstopnice ==")
    val u = usmerjevalnik()
    val vstopnica = u.izdajVstopnico()
    preveri("vstopnica velja enkrat", u.porabiVstopnico(vstopnica))
    preveri("drugic ne velja", !u.porabiVstopnico(vstopnica))
    preveri("izmisljena ne velja", !u.porabiVstopnico("kar-tako"))
    preveri("prazna ne velja", !u.porabiVstopnico(""))

    val potekla = u.izdajVstopnico()
    cas += HubUsmerjevalnik.VSTOPNICA_VELJA_MS + 1000
    preveri("potekla ne velja", !u.porabiVstopnico(potekla))
    cas -= HubUsmerjevalnik.VSTOPNICA_VELJA_MS + 1000

    // Na napravo najvec NAJVEC_NA_NAPRAVO najnovejsih; vstopnic drugih naprav nova nikoli ne izrine (prej skupaj 8).
    val prva = u.izdajVstopnico("tel-a")
    val tuja = u.izdajVstopnico("tel-b")
    for (i in 0 until HubUsmerjevalnik.NAJVEC_NA_NAPRAVO + 2) u.izdajVstopnico("tel-a")
    preveri("najstarejsa iste naprave pade ven, ko jih ima prevec", !u.porabiVstopnico(prva))
    preveri("vstopnica druge naprave ostane", u.porabiVstopnico(tuja))
    val mnogo = (0 until 300).map { u.izdajVstopnico("clan-$it") }
    preveri("300 naprav hkrati: vse vstopnice veljajo (ni skupne meje)", mnogo.all { u.porabiVstopnico(it) })

    // Nadgradnja v WebSocket
    val nova = u.izdajVstopnico()
    preveriEnako("brez vstopnice ni nadgradnje", "neveljavna ali potekla vstopnica",
        u.preveriVstopnico(zahteva("GET", "/cast/ws")))
    preveriEnako("z interneta ni nadgradnje", "samo v krajevnem omrežju",
        u.preveriVstopnico(zahteva("GET", "/cast/ws", odjemalec = "8.8.8.8", poizvedba = mapOf("ticket" to nova))))
    preveriEnako("napacna pot", "neznana pot", u.preveriVstopnico(zahteva("GET", "/link/ws")))
    preveri("z vstopnico iz omrezja gre",
        u.preveriVstopnico(zahteva("GET", "/cast/ws", poizvedba = mapOf("ticket" to nova))) == null)
}

// ------------------------------------------------------------ seznanitev prek releja (pregled TV 242, F1)

private fun preizkusSeznanitveBrezReleja() {
    println("\n== seznanitev prek releja ==")
    val u = usmerjevalnik()
    val rele = "127.0.0.2"   // HubUsmerjevalnik.VIR_RELE: izvorni naslov kanalov releja
    for (pot in listOf("/cast/pair/start", "/cast/pair/spake", "/cast/pair/finish", "/cast/pair/qr/start", "/cast/pair/qr/join", "/cast/pair/qr/odprto")) {
        val o = u.odgovori(zahteva("POST", pot, """{"device_id":"fon9","name":"Rele"}""", rele))
        preveriEnako("$pot prek releja je zavrnjena", 403, o?.koda)
        preveriEnako("$pot prek releja: koda napake", "samo_ob_napravi", polje(o?.telo ?: "", "code"))
    }
    // Lastna naprava (127.0.0.1) in omrezje doma: seznanitev dela kot prej.
    preveriEnako("lastna zanka: seznanitev dela", 200,
        u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"fon8","name":"Lokalno"}""", "127.0.0.1"))?.koda)
    preveriEnako("domace omrezje: seznanitev dela", 200,
        u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"fon7","name":"Doma"}"""))?.koda)
    // Poti, ki jih clan kroga morda klice od drugod, relej NE zavrne z oznako (odlocitev lastnika).
    val info = u.odgovori(zahteva("POST", "/cast/pair/qr/info", "{}", rele))
    preveri("qr/info prek releja ni zavrnjena zaradi oznake", polje(info?.telo ?: "", "code") != "samo_ob_napravi")
    // Oznaka releja ne spremeni ostalih odlocitev po izvoru: se vedno krajevni naslov.
    preveri("oznaka releja je se vedno krajevni naslov", HubUsmerjevalnik.jeKrajevni(rele))
}

// ------------------------------------------------------------ HTTP

private fun preizkusHttp() {
    println("\n== koncne tocke ==")
    val u = usmerjevalnik()

    val zunaj = u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"x","name":"X"}""", "203.0.113.5"))
    preveriEnako("z interneta se ni mogoce prijaviti", 403, zunaj?.koda)

    preveriEnako("brez device_id je napaka", 400,
        u.odgovori(zahteva("POST", "/cast/pair/start", """{"name":"X"}"""))?.koda)

    val prijava = u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"fon1","name":"Telefon"}"""))
    preveriEnako("prijava uspe", 200, prijava?.koda)
    val pairId = polje(prijava!!.telo, "pair_id")
    // Kodo pokaze gostitelj; naprava, ki se prikljucuje, je ne sme dobiti.
    preveriEnako("odgovor NE vsebuje kode", "", polje(prijava.telo, "pin"))
    preveriEnako("odgovor pove nacin", HubUsmerjevalnik.NACIN_SPAKE2, polje(prijava.telo, "nacin"))
    preveriEnako("odgovor pove identiteto huba", HubUsmerjevalnik.IDENTITETA_HUBA, polje(prijava.telo, "hub_id"))
    val pin = u.cakajocePrijave().first().pin
    preveri("gostitelj ima sestmestno kodo", pin.length == 6)
    preveri("nova naprava ne potrebuje potrditve na gostitelju", !u.cakajocePrijave().first().potrebujePotrditev)

    // Stari poti sta zaprti: koda ne sme potovati po omrezju, potrditev brez vezave na potrdilo ne velja.
    preveriEnako("stari verify je 410", 410,
        u.odgovori(zahteva("POST", "/cast/pair/verify", """{"pair_id":"$pairId","pin":"$pin"}"""))?.koda)
    preveriEnako("stari claim je 410", 410,
        u.odgovori(zahteva("POST", "/cast/pair/claim", """{"pair_id":"$pairId"}"""))?.koda)
    preveri("po starih poteh prijava ostane nedotaknjena", u.cakajocePrijave().any { it.pairId == pairId })
    // Zunanji pregled 3. 11. 2026: preimenovani stari poti sta se vedno dajali zeton (claim brez kode).
    for (stara in listOf("/cast/pair/verify-staro-onemogoceno", "/cast/pair/claim-staro-onemogoceno", "/cast/pair/neznana")) {
        val o = u.odgovori(zahteva("POST", stara, """{"pair_id":"$pairId","pin":"$pin"}"""))
        preveri("stare poti ne dajo zetona: $stara", o == null || !(o.telo.contains("saf_tv_") || polje(o.telo, "token").isNotEmpty()))
    }
    preveri("stari claim ne oznaci naprave za Potrdi", u.cakajocePrijave().none { it.pairId == pairId && it.potrebujePotrditev })

    // ---- SPAKE2: koda ostane na obeh zaslonih, po omrezju gredo tocke ----
    fun seznaniSpake(pair: String, naprava: String, koda: String, odtis: String = u.lastniOdtis): Pair<Int, String> {
        val o = Spake2.odjemalec(koda, naprava, HubUsmerjevalnik.IDENTITETA_HUBA, odtis.toByteArray(), pair.toByteArray())
        val k1 = u.odgovori(zahteva("POST", "/cast/pair/spake",
            """{"pair_id":"$pair","device_id":"$naprava","pb":"${HubUsmerjevalnik.bajteVHex(o.sporocilo())}"}"""))
        if (k1?.koda != 200) return (k1?.koda ?: 0) to k1?.telo.orEmpty()
        val pa = HubUsmerjevalnik.hexVBajte(polje(k1.telo, "pa"))!!
        val ca = HubUsmerjevalnik.hexVBajte(polje(k1.telo, "ca"))!!
        val cb = o.zakljuci(pa)
        // Posten odjemalec bi ob neujemanju cA odnehal; tu igramo tudi ugibalca, ki poslje cb
        // vseeno - Hub mora tak poskus steti in ga zavrniti.
        preveri("hubova potrditev se ujema natanko takrat, ko je koda prava in odtis isti",
            o.preveri(ca) == (koda == u.cakajocePrijave().firstOrNull { it.pairId == pair }?.pin && odtis == u.lastniOdtis))
        val k2 = u.odgovori(zahteva("POST", "/cast/pair/finish",
            """{"pair_id":"$pair","device_id":"$naprava","cb":"${HubUsmerjevalnik.bajteVHex(cb)}"}"""))
        return (k2?.koda ?: 0) to k2?.telo.orEmpty()
    }

    preveriEnako("spake z interneta je 403", 403,
        u.odgovori(zahteva("POST", "/cast/pair/spake", """{"pair_id":"$pairId","device_id":"fon1","pb":"04"}""", "203.0.113.5"))?.koda)
    preveriEnako("spake brez pb je 400", 400,
        u.odgovori(zahteva("POST", "/cast/pair/spake", """{"pair_id":"$pairId","device_id":"fon1"}"""))?.koda)
    preveriEnako("spake z neveljavno tocko je 400", 400,
        u.odgovori(zahteva("POST", "/cast/pair/spake", """{"pair_id":"$pairId","device_id":"fon1","pb":"${"04" + "00".repeat(64)}"}"""))?.koda)
    preveriEnako("finish pred spake je 409", 409,
        u.odgovori(zahteva("POST", "/cast/pair/finish", """{"pair_id":"$pairId","device_id":"fon1","cb":"00"}"""))?.koda)
    preveriEnako("tuja naprava z istim pair_id je 404", 404,
        u.odgovori(zahteva("POST", "/cast/pair/spake", """{"pair_id":"$pairId","device_id":"vsiljivec","pb":"04"}"""))?.koda)

    val (napacnaKoda, _) = seznaniSpake(pairId, "fon1", "000000")
    preveriEnako("napacna koda je 401", 401, napacnaKoda)
    preveri("po napacni kodi prijava se zivi", u.cakajocePrijave().any { it.pairId == pairId })

    // Napadalec v sredini: naprava je videla drugo potrdilo TLS -> potrditvi se ne ujemata, ceprav je koda prava.
    u.lastniOdtis = "aa".repeat(32)
    val (mitm, _) = seznaniSpake(pairId, "fon1", pin, odtis = "bb".repeat(32))
    preveriEnako("prava koda z napacnim odtisom potrdila je 401 (clovek v sredini)", 401, mitm)

    val (uspeh, teloUspeha) = seznaniSpake(pairId, "fon1", pin)
    preveriEnako("pravilna koda in pravi odtis izdata zeton", 200, uspeh)
    val zeton = polje(teloUspeha, "token")
    preveri("zeton ima prepoznavno predpono", zeton.startsWith("saf_tv_"))
    preveri("zeton velja", u.jeVeljavenZeton(zeton))
    preveri("uspesne prijave ni vec med cakajocimi", u.cakajocePrijave().none { it.pairId == pairId })
    preveriEnako("prijava po uspehu izgine (404)", 404, seznaniSpake(pairId, "fon1", pin).first)

    // Dolzino zetona merimo na pravi nakljucnosti, ne na laznem generatorju iz preizkusa.
    val pravi = HubUsmerjevalnik(null, { cas })
    val (praviPair, praviPin) = pravi.zacniSeznanitev("fon9", "Pravi", "192.168.0.60")!!
    val o9 = Spake2.odjemalec(praviPin, "fon9", HubUsmerjevalnik.IDENTITETA_HUBA, ByteArray(0), praviPair.toByteArray())
    val i9 = pravi.spakeKorak1(praviPair, "fon9", o9.sporocilo())
    val praviZeton = pravi.spakeKorak2(praviPair, "fon9", o9.zakljuci(i9.pa!!)).zeton.orEmpty()
    preveri("pravi zeton je dovolj dolg", praviZeton.length >= 48)

    // ---- meja poskusov: ugibanje nima smisla ----
    val p3 = u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"fon3","name":"Ugibalec"}"""))
    val pair3 = polje(p3!!.telo, "pair_id")
    for (i in 1 until HubUsmerjevalnik.NAJVEC_POSKUSOV) {
        preveriEnako("zgresen poskus $i je 401", 401, seznaniSpake(pair3, "fon3", "11111$i").first)
    }
    preveriEnako("zadnji dovoljeni zgreseni poskus konca prijavo (429)", 429, seznaniSpake(pair3, "fon3", "999999").first)
    preveri("prijava ugibalca je odstranjena", u.cakajocePrijave().none { it.pairId == pair3 })
    preveriEnako("po tem je vsak poskus 404", 404, seznaniSpake(pair3, "fon3", "999999").first)

    // Tudi samo zacenjanje krogov brez zakljucka je omejeno (sondiranje).
    val p4 = u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"fon4","name":"Sonda"}"""))
    val pair4 = polje(p4!!.telo, "pair_id")
    val sonda = Spake2.odjemalec("123456", "fon4", HubUsmerjevalnik.IDENTITETA_HUBA, ByteArray(0), pair4.toByteArray())
    var zadnja = 0
    for (i in 1..HubUsmerjevalnik.NAJVEC_POSKUSOV + 1) {
        zadnja = u.odgovori(zahteva("POST", "/cast/pair/spake",
            """{"pair_id":"$pair4","device_id":"fon4","pb":"${HubUsmerjevalnik.bajteVHex(sonda.sporocilo())}"}"""))?.koda ?: 0
    }
    preveriEnako("preveč zacetih krogov konca prijavo (429)", 429, zadnja)

    preveriEnako("brez zetona ni vstopnice", 401, u.odgovori(zahteva("POST", "/cast/ticket"))?.koda)
    val vstopnica = u.odgovori(zahteva("POST", "/cast/ticket", glave = mapOf("x-safeer-token" to zeton)))
    preveriEnako("z zetonom je vstopnica", 200, vstopnica?.koda)
    preveri("vstopnica takoj deluje", u.porabiVstopnico(polje(vstopnica!!.telo, "ticket")))

    preveriEnako("seznam naprav zahteva zeton", 401, u.odgovori(zahteva("GET", "/cast/devices"))?.koda)
    preveriEnako("s zetonom je seznam", 200,
        u.odgovori(zahteva("GET", "/cast/devices", glave = mapOf("x-safeer-token" to zeton)))?.koda)

    val stanje = u.odgovori(zahteva("GET", "/cast/health", glave = mapOf("x-safeer-token" to zeton)))
    preveriEnako("stanje je na voljo", 200, stanje?.koda)
    preveriEnako("razlicica protokola je ista kot na racunalniku", "0.2", polje(stanje!!.telo, "protocol"))

    preveri("neznana pot ni odgovorjena", u.odgovori(zahteva("GET", "/cast/skrivnost")) == null)
    // Naprava, ki isce Hub, prav po tem loci Safeer Hub od tujega streznika na istih vratih.
    preveriEnako("znana pot z napacnim glagolom vrne 405", 405,
        u.odgovori(zahteva("GET", "/cast/ticket"))?.koda)
    preveriEnako("tudi prijava z GET vrne 405", 405,
        u.odgovori(zahteva("GET", "/cast/pair/start"))?.koda)
    preveri("potrjevanje ni dosegljivo po omrezju",
        u.odgovori(zahteva("POST", "/cast/pair/approve", """{"pair_id":"$pairId"}""")) == null)
    preveri("cakajocih prijav ni mogoce prebrati po omrezju",
        u.odgovori(zahteva("GET", "/cast/pair/pending")) == null)
    preveri("odvzem dostopa ni dosegljiv po omrezju",
        u.odgovori(zahteva("POST", "/cast/devices/revoke", """{"device_id":"fon1"}""")) == null)

    // Prevec prijav -> 429
    for (i in 0 until HubUsmerjevalnik.NAJVEC_CAKAJOCIH + 2) {
        u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"m$i","name":"M$i"}"""))
    }
    preveriEnako("prevec prijav dobi 429", 429,
        u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"zadnji","name":"Z"}"""))?.koda)
}

// ------------------------------------------------------------ meje

private fun preizkusMeja() {
    println("\n== meje pomnilnika ==")
    val u = usmerjevalnik()
    val odjemalci = ArrayList<Lazni>()
    for (i in 0 until 200) {
        val o = Lazni("192.168.0.${100 + i % 100}")
        odjemalci.add(o)
        u.odgovorNa(o, registracija("n$i", "receiver"))
    }
    // Clanov ne omejuje stevilka (prej 32 naprav): odlocajo viri naprave (ViriNaprave).
    preveriEnako("200 naprav je povezanih", 200, u.steviloNaprav())
    ViriNaprave.ponastavi()
    ViriNaprave.preizkus = { _, _ -> ViriNaprave.POMNILNIK }
    try {
        u.imeTeNaprave = { "Televizor" }
        val nova = Lazni("192.168.0.250")
        u.obdelaj(nova, registracija("nova-brez-virov", "receiver"))
        preveriEnako("brez virov: odgovor pove, katera naprava nima virov", "Televizor", polje(nova.zadnje(), "name"))
        preveriEnako("brez virov: telo 503 nosi kodo in ime", "Televizor", ViriNaprave.zavrnitevIzOdgovora(u.odgovorBrezVirov()))
        preveriEnako("brez virov: nova naprava je zavrnjena s kodo", ViriNaprave.KODA, polje(nova.zadnje(), "error_code"))
        preveri("brez virov: besedilo pove razlog", polje(nova.zadnje(), "error").contains("virov"))
        preveri("brez virov: povezava se po odgovoru zapre (1013)", nova.zaprt && nova.zapriKodo == 1013)
        preveriEnako("brez virov: stanje virov pove razlog", ViriNaprave.POMNILNIK, ViriNaprave.stanje()?.first)
        val znana = Lazni("192.168.0.100")
        u.obdelaj(znana, registracija("n0", "receiver"))
        preveriEnako("brez virov: znana naprava se vrne", "accepted", polje(znana.zadnje(), "status"))
        preveri("znana ostane odprta", !znana.zaprt)
        preveriEnako("stevilo naprav je enako", 200, u.steviloNaprav())
        // Seje: na napravo najvec NAJVEC_NA_NAPRAVO, sej drugih naprav nova ne izrine (prej skupaj 64).
        u.krog.dodaj(KrogZaupanja.Clan("clan-a", b64(parKljucev().public.encoded), "A", "phone", KrogZaupanja.zdaj(), "x"))
        val sejaA = u.izdajSejo("clan-a")
        repeat(100) { u.izdajSejo("drugi-$it") }
        preveri("seja naprave ostane po 100 sejah drugih naprav", u.jeVeljavenZeton(sejaA))
        repeat(HubUsmerjevalnik.NAJVEC_NA_NAPRAVO) { u.izdajSejo("clan-a") }
        preveri("najstarejsa seja iste naprave izpade nad NAJVEC_NA_NAPRAVO", !u.jeVeljavenZeton(sejaA))
    } finally {
        ViriNaprave.preizkus = null
        ViriNaprave.ponastavi()
    }

    val dolgoIme = "I".repeat(200)
    val u2 = usmerjevalnik()
    val o = Lazni()
    u2.odgovorNa(o, """{"id":"d1","type":"cast.register","payload":{"device_id":"dolg","name":"$dolgoIme"}}""")
    val ime = JsonLahki.objekt("{\"n\":${u2.povezaniPrejemniki().substringAfter("\"name\":").substringBefore(",")}}")
        ?.niz("n").orEmpty()
    preveri("ime je porezano", ime.length <= HubUsmerjevalnik.NAJVEC_IMENA)

    preveri("krajevni naslov je prepoznan", HubUsmerjevalnik.jeKrajevni("192.168.0.5"))
    preveri("10.x je krajevni", HubUsmerjevalnik.jeKrajevni("10.0.0.7"))
    preveri("172.16.x je krajevni", HubUsmerjevalnik.jeKrajevni("172.16.4.4"))
    preveri("localhost je krajevni", HubUsmerjevalnik.jeKrajevni("127.0.0.1"))
    preveri("javni naslov ni krajevni", !HubUsmerjevalnik.jeKrajevni("8.8.8.8"))
    preveri("prazen naslov ni krajevni", !HubUsmerjevalnik.jeKrajevni(""))
    preveri("ime gostitelja ni naslov", !HubUsmerjevalnik.jeKrajevni("zlonamerno.example.com"))
}

private fun preizkusDeljenjaPoHttp() {
    println("\n== deljenje po HTTP: besedilo, zaslon, datoteka ==")
    val shramba = LazniPomnilnik()
    val u = usmerjevalnik(shramba)
    val mapaPrenosov = java.nio.file.Files.createTempDirectory("safeer-prenosi").toFile()
    val mapaZacasna = java.nio.file.Files.createTempDirectory("safeer-zacasno").toFile()
    val tokovi = HubTokovi(
        mapaPrenosov = { mapaPrenosov },
        mapaZacasna = { mapaZacasna },
        jeVeljavenZeton = { u.jeVeljavenZeton(it) },
        lastniId = { "tv-gostitelj" }
    )
    u.tokovi = tokovi
    val zetonTv = u.zagotoviLastniZeton("tv-gostitelj", "Safeer TV")
    val zetonTablice = u.zagotoviLastniZeton("tablica", "Tablica")
    val zetonPc = u.zagotoviLastniZeton("pc", "Racunalnik")
    val glaveTablice = mapOf("x-safeer-token" to zetonTablice)
    val glavePc = mapOf("x-safeer-token" to zetonPc)

    val tv = Lazni("192.168.0.20")
    val tablica = Lazni("192.168.0.31")
    val pc = Lazni("192.168.0.40")
    val fon = Lazni("192.168.0.41")
    u.odgovorNa(tv, registracija("tv-gostitelj", "receiver"))
    u.odgovorNa(tablica, registracija("tablica", "sender"))
    u.odgovorNa(pc, registracija("pc", "sender"))
    u.odgovorNa(fon, registracija("fon2", "sender"))
    tv.pocisti(); tablica.pocisti(); pc.pocisti(); fon.pocisti()

    // ---- identiteta: posiljatelj je lastnik zetona, ne tisto, kar pise v telesu ----
    preveriEnako("zeton pripada napravi", "tablica", u.napravaZeZetona(zetonTablice))
    preveri("neznan zeton nima naprave", u.napravaZeZetona("saf_tv_x") == null && u.napravaZeZetona(null) == null)

    // ---- besedilo ----
    preveriEnako("besedilo brez zetona je 401", 401,
        u.odgovori(zahteva("POST", "/cast/share/text", """{"target":"tv-gostitelj","text":"Zdravo"}"""))?.koda)
    preveriEnako("besedilo z zetonom gre skozi", 200,
        u.odgovori(zahteva("POST", "/cast/share/text", """{"device_id":"pc","target":"tv-gostitelj","text":"Zdravo TV"}""", glave = glaveTablice))?.koda)
    preveriEnako("cilj dobi share.text", "share.text", tip(tv.zadnje()))
    preveri("posiljatelj je lastnik zetona, ne device_id iz telesa", tv.zadnje().contains("\"sender\":\"tablica\"") && tv.zadnje().contains("Zdravo TV"))
    preveriEnako("prazno besedilo je 400", 400,
        u.odgovori(zahteva("POST", "/cast/share/text", """{"target":"tv-gostitelj","text":"  "}""", glave = glaveTablice))?.koda)
    preveriEnako("besedilo nepovezani napravi je 404", 404,
        u.odgovori(zahteva("POST", "/cast/share/text", """{"target":"nihce","text":"x"}""", glave = glaveTablice))?.koda)
    preveriEnako("besedilo samemu sebi je 400", 400,
        u.odgovori(zahteva("POST", "/cast/share/text", """{"target":"tablica","text":"x"}""", glave = glaveTablice))?.koda)

    // ---- zaslon: Hub sam pove cilju, kje gleda, in kdaj je konec ----
    tv.pocisti()
    preveriEnako("zaslon brez cilja je 400", 400,
        u.odgovori(zahteva("POST", "/cast/share/screen/start", """{}""", glave = glaveTablice))?.koda)
    preveriEnako("zaslon nepovezanemu cilju je 404", 404,
        u.odgovori(zahteva("POST", "/cast/share/screen/start", """{"target":"nihce"}""", glave = glaveTablice))?.koda)
    val zacetek = u.odgovori(zahteva("POST", "/cast/share/screen/start", """{"target":"tv-gostitelj"}""", glave = glaveTablice))
    preveriEnako("zacetek deljenja je 200", 200, zacetek?.koda)
    val idZaslona = polje(zacetek!!.telo, "id")
    val potGledanja = polje(zacetek.telo, "view_path")
    preveri("odgovor ima push_path in view_path", polje(zacetek.telo, "push_path").startsWith("/cast/screen/") && potGledanja.contains("/view?k="))
    preveriEnako("cilj dobi share.screen", "share.screen", tip(tv.zadnje()))
    preveri("cilj dobi action start in pot gledalca", tv.zadnje().contains("\"action\":\"start\"") && tv.zadnje().contains(potGledanja))
    preveri("deljenje tece", tokovi.zaslonTece(idZaslona))

    // ---- ena naprava naenkrat: dokler tablica deli s televizorjem, racunalnik caka ----
    println("\n== ena naprava deli naenkrat ==")
    preveriEnako("televizor je zaseden za tablico", "tablica", u.zasedenOd("tv-gostitelj"))
    val zaseden = u.odgovori(zahteva("POST", "/cast/share/screen/start", """{"target":"tv-gostitelj"}""", glave = glavePc))
    preveriEnako("racunalnik ne more deliti zaslona s televizorjem (409)", 409, zaseden?.koda)
    preveri("odgovor pove, kdo deli", zaseden!!.telo.contains("\"busy_by\":\"tablica\"") && zaseden.telo.contains("naprava_zasedena"))
    preveriEnako("racunalnik ne more poslati besedila televizorju (409)", 409,
        u.odgovori(zahteva("POST", "/cast/share/text", """{"target":"tv-gostitelj","text":"x"}""", glave = glavePc))?.koda)
    preveriEnako("tudi po WebSocketu je zavrnjeno", "naprava_zasedena",
        polje(u.odgovorNa(pc, """{"id":"w1","type":"share.text","target":"tv-gostitelj","payload":{"text":"x"}}""")!!, "error_code"))
    preveriEnako("tablica sama lahko televizorju se vedno poslje besedilo", 200,
        u.odgovori(zahteva("POST", "/cast/share/text", """{"target":"tv-gostitelj","text":"se jaz"}""", glave = glaveTablice))?.koda)
    val naTelefon = u.odgovori(zahteva("POST", "/cast/share/screen/start", """{"target":"fon2"}""", glave = glavePc))
    preveriEnako("racunalnik pa lahko medtem deli zaslon s telefonom", 200, naTelefon?.koda)
    preveri("seznam naprav pove, da je televizor zaseden", u.povezaniPrejemniki().contains("\"busy_by\":\"tablica\"") &&
        u.povezaniPrejemniki().contains("\"busy_by_name\":\"Naprava tablica\""))
    // Zunanji pregled 3. 11. 2026: tuje deljenje ustavi samo posiljatelj ali cilj.
    preveriEnako("racunalnik ne ustavi deljenja tablice (403)", 403,
        u.odgovori(zahteva("POST", "/cast/share/screen/stop", """{"id":"$idZaslona"}""", glave = glavePc))?.koda)
    preveri("deljenje tablice tece naprej", tokovi.zaslonTece(idZaslona))
    tv.pocisti()
    preveriEnako("konec deljenja je 200", 200,
        u.odgovori(zahteva("POST", "/cast/share/screen/stop", """{"id":"$idZaslona"}""", glave = glaveTablice))?.koda)
    preveri("cilj dobi share.screen stop", tv.prejeto.any { tip(it) == "share.screen" && it.contains("\"action\":\"stop\"") })
    preveri("po sprostitvi dobijo vsi nov seznam naprav", tip(tv.zadnje()) == "cast.devices" && !tv.zadnje().contains("busy_by\":\"tablica"))
    preveri("deljenje ne tece vec", !tokovi.zaslonTece(idZaslona))
    preveri("televizor je spet prost", u.zasedenOd("tv-gostitelj") == null)
    val zdajPc = u.odgovori(zahteva("POST", "/cast/share/screen/start", """{"target":"tv-gostitelj"}""", glave = glavePc))
    preveriEnako("zdaj lahko racunalnik deli s televizorjem", 200, zdajPc?.koda)
    u.odgovori(zahteva("POST", "/cast/share/screen/stop", """{"id":"${polje(zdajPc!!.telo, "id")}"}""", glave = glavePc))
    u.odgovori(zahteva("POST", "/cast/share/screen/stop", """{"id":"${polje(naTelefon!!.telo, "id")}"}""", glave = glavePc))
    tv.pocisti()
    u.odgovori(zahteva("POST", "/cast/share/screen/stop", """{"id":"$idZaslona"}""", glave = glaveTablice))
    preveri("ponovni stop ne poslje nicesar", tv.zadnje().isEmpty())

    // ---- datoteka: ko je na Hubu cela, Hub pove cilju; med prenosom je cilj zaseden ----
    println("\n== datoteka prek Huba ==")
    preveri("prenos zasede cilj", tokovi.zasediCilj?.invoke("fon2", "tablica") == null && u.zasedenOd("fon2") == "tablica")
    preveri("drugi posiljatelj med prenosom ne more", tokovi.zasediCilj?.invoke("fon2", "pc") == "tablica")
    tokovi.sprostiCilj?.invoke("fon2", "tablica")
    preveri("po prenosu je cilj prost", u.zasedenOd("fon2") == null)
    fon.pocisti()
    val datoteka = HubTokovi.Datoteka("abc", "slika.jpg", 1234L, java.io.File(mapaZacasna, "x-slika.jpg"), "kljuc1",
        "fon2", "tablica", false, cas, "deadbeef")
    tokovi.naDatoteko?.invoke(datoteka)
    preveriEnako("cilj dobi share.file", "share.file", tip(fon.zadnje()))
    preveri("share.file nosi ime, pot prevzema, odtis in posiljatelja",
        fon.zadnje().contains("\"name\":\"slika.jpg\"") && fon.zadnje().contains("/cast/file/abc?k=kljuc1") &&
            fon.zadnje().contains("\"sender\":\"tablica\"") && fon.zadnje().contains("\"for_host\":false") &&
            fon.zadnje().contains("\"sha256\":\"deadbeef\""))
    preveri("tokovi vedo, kdo je povezan", tokovi.jeCiljPovezan?.invoke("tablica") == true && tokovi.jeCiljPovezan?.invoke("nihce") == false)
    preveri("tokovi poznajo lastnika zetona", tokovi.napravaZeZetona?.invoke(zetonPc) == "pc")

    // ---- imena naprav: uporabnik jih poimenuje, Hub si jih zapomni za vse ----
    println("\n== poimenovanje naprav ==")
    preveriEnako("preimenovanje brez zetona je 401", 401,
        u.odgovori(zahteva("POST", "/cast/devices/rename", """{"device_id":"tv-gostitelj","name":"Dnevna soba"}"""))?.koda)
    preveriEnako("preimenovanje z zetonom je 200", 200,
        u.odgovori(zahteva("POST", "/cast/devices/rename", """{"device_id":"tv-gostitelj","name":"  Dnevna <soba>  "}""", glave = glaveTablice))?.koda)
    preveriEnako("ime je ocisceno in shranjeno", "Dnevna soba", u.imeNaprave("tv-gostitelj"))
    preveri("seznam naprav kaze novo ime, staro ostane kot own_name",
        u.povezaniPrejemniki().contains("\"name\":\"Dnevna soba\"") && u.povezaniPrejemniki().contains("\"own_name\":\"Naprava tv-gostitelj\""))
    preveriEnako("vsi povezani dobijo nov seznam", "cast.devices", tip(pc.zadnje()))
    preveri("tudi seznam seznanjenih kaze vzdevek", u.seznanjeneNaprave().any { it.deviceId == "tv-gostitelj" && it.ime == "Dnevna soba" })
    tv.pocisti()
    u.odgovori(zahteva("POST", "/cast/share/text", """{"target":"tv-gostitelj","text":"hej"}""", glave = glavePc))
    u.odgovori(zahteva("POST", "/cast/devices/rename", """{"device_id":"pc","name":"Lastnikov racunalnik"}""", glave = glavePc))
    tv.pocisti()
    u.odgovori(zahteva("POST", "/cast/share/text", """{"target":"tv-gostitelj","text":"hej"}""", glave = glavePc))
    preveri("prejemnik vidi vzdevek posiljatelja", tv.zadnje().contains("\"sender_name\":\"Lastnikov racunalnik\""))
    val u2 = usmerjevalnik(shramba)
    preveriEnako("vzdevki prezivijo ponovni zagon Huba", "Lastnikov racunalnik", u2.imeNaprave("pc"))
    u.odgovori(zahteva("POST", "/cast/devices/rename", """{"device_id":"pc","name":""}""", glave = glavePc))
    preveriEnako("prazno ime vzdevek odstrani", "Naprava pc", u.imeNaprave("pc"))
    val neznana = u.odgovori(zahteva("POST", "/cast/devices/rename", """{"device_id":"ni-je","name":"X"}""", glave = glavePc))
    preveri("neznane naprave ne preimenuje", neznana?.koda == 404 && neznana.telo.contains("naprava_ni_v_krogu") && u.imeNaprave("ni-je") != "X")

    // Ko cilj odide, deljenje zaslona naj se konca brez napake.
    val zacetek2 = u.odgovori(zahteva("POST", "/cast/share/screen/start", """{"target":"tv-gostitelj"}""", glave = glaveTablice))
    val id2 = polje(zacetek2!!.telo, "id")
    u.odklopi(tv)
    tokovi.koncajZaslon(id2)
    preveri("konec po odhodu cilja ne vrze napake", !tokovi.zaslonTece(id2) && u.zasedenOd("tv-gostitelj") == null)

    mapaPrenosov.deleteRecursively(); mapaZacasna.deleteRecursively()
}


// ------------------------------------------------------------ sorodna naprava (Safeer Control ob seznanjenem brskalniku)

private fun preizkusSorodnika() {
    println("- sorodna naprava")
    val u = usmerjevalnik()
    val zeton = u.zagotoviLastniZeton("pc-primer", "Safeer (primer)")
    fun sorodnik(telo: String, glave: Map<String, String> = mapOf("x-safeer-token" to zeton), od: String = "192.168.0.50") =
        u.odgovori(zahteva("POST", "/cast/pair/sibling", telo, od, glave))
    preveriEnako("brez zetona je 401", 401, sorodnik("""{"device_id":"pc-primer-control","name":"Control"}""", emptyMap())?.koda)
    preveriEnako("z interneta je 403", 403, sorodnik("""{"device_id":"pc-primer-control"}""", od = "203.0.113.5")?.koda)
    preveriEnako("tuja naprava ni sorodnik", 403, sorodnik("""{"device_id":"fon-tuja"}""")?.koda)
    preveriEnako("ista naprava ni sorodnik", 403, sorodnik("""{"device_id":"pc-primer"}""")?.koda)
    preveriEnako("brez device_id je 400", 400, sorodnik("""{"name":"Control"}""")?.koda)
    val ok = sorodnik("""{"device_id":"pc-primer-control","name":"Safeer Control (primer)"}""")
    preveriEnako("sorodnik dobi zeton", 200, ok?.koda)
    val nov = polje(ok?.telo.orEmpty(), "token")
    preveri("nov zeton je drug in veljaven", nov.isNotEmpty() && nov != zeton && u.jeVeljavenZeton(nov))
    preveriEnako("nov zeton pripada sorodniku", "pc-primer-control", u.napravaZeZetona(nov))
    preveriEnako("odtis Huba je zraven", u.lastniOdtis, polje(ok?.telo.orEmpty(), "fp"))
    preveri("sorodnik je med seznanjenimi", u.seznanjeneNaprave().any { it.deviceId == "pc-primer-control" })
    val ponovno = sorodnik("""{"device_id":"pc-primer-control","name":"Safeer Control (primer)"}""")
    preveri("ponovna zahteva zamenja zeton, naprava ostane ena",
        ponovno?.koda == 200 && u.seznanjeneNaprave().count { it.deviceId == "pc-primer-control" } == 1 && !u.jeVeljavenZeton(nov))
    preveriEnako("GET na to pot je 405", 405, u.odgovori(zahteva("GET", "/cast/pair/sibling"))?.koda)
    // Zunanji pregled 3. 11. 2026: naprava »n« ne sme dobiti zetona za obstojeco »n-<16 hex>«.
    val zrtev = u.zagotoviLastniZeton("n-abcdef0123456789", "TV zrtev")
    val napadalec = u.zagotoviLastniZeton("n", "napadalec")
    val prevzem = sorodnik("""{"device_id":"n-abcdef0123456789","name":"x"}""", mapOf("x-safeer-token" to napadalec))
    preveriEnako("sorodnik z id-jem iz kljuca je 403", 403, prevzem?.koda)
    preveri("zeton zrtve ostane veljaven", u.jeVeljavenZeton(zrtev))
    preveri("pripona os je sorodnik", HubUsmerjevalnik.jePriponaSorodnika("os") && HubUsmerjevalnik.jePriponaSorodnika("control"))
    preveri("pripona v obliki kljuca ni sorodnik", !HubUsmerjevalnik.jePriponaSorodnika("abcdef0123456789"))
    preveri("ULA je krajevno omrezje", HubUsmerjevalnik.jeKrajevni("fd00::1") && HubUsmerjevalnik.jeKrajevni("fc00::1"))
    preveri("javni IPv6 ni krajevni", !HubUsmerjevalnik.jeKrajevni("2001:db8::1"))
    preveri("CGNAT ni krajevni", !HubUsmerjevalnik.jeKrajevni("100.64.0.1"))
}

// ------------------------------------------------------------ krog zaupanja

/** CodeRabbit 2.1.250: vabila umaknjene naprave, koda vabila v potrdiSKodo, neveljaven kljuc, odjava med zapisom. */
private fun preizkusCodeRabbit250() {
    println("- CodeRabbit 2.1.250")
    val hub = parKljucev(); val m = parKljucev(); val n = parKljucev()
    val hubKljuc = b64(hub.public.encoded); val mKljuc = b64(m.public.encoded); val nKljuc = b64(n.public.encoded)
    val hubId = KrogZaupanja.idIzKljuca(hubKljuc); val mId = KrogZaupanja.idIzKljuca(mKljuc); val nId = KrogZaupanja.idIzKljuca(nKljuc)
    fun sredisce() = usmerjevalnik(LazniPomnilnik()).also { u -> u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv"); u.krog.lastniKljuc = hubKljuc; u.krog.podpisnik = { podpisi(hub, it) } }

    // tv4: naprava brez kljuca vabi, nato ji uporabnik odvzame dostop.
    val u = sredisce()
    u.vpisiZeton("saf_tv_brez", HubUsmerjevalnik.SeznanjenaNaprava("fon-brez", "B", 1.0)); u.shraniZetone()
    val p = u.ustvariPridruzitev("fon-brez")
    u.odstraniNapravo("fon-brez")
    preveri("vabilo odstranjene naprave ne velja vec", u.pridruzi(p.id, p.skrivnost, nId, "N", nKljuc, dokaz = dokaz(u, p.id, nId, nKljuc)).first == null && !u.krog.jeClan(nId))

    // Koda zaslona, ki jo je dobila naprava s polnim dostopom, ob njeni odstranitvi ne velja vec.
    val z = sredisce()
    z.vpisiZeton("saf_tv_poln", HubUsmerjevalnik.SeznanjenaNaprava(mId, "M", 1.0)); z.shraniZetone()
    z.krog.dodaj(KrogZaupanja.Clan(mId, mKljuc, "M", "tv", 1.0, hubId))
    z.sosedJamci = { it == mId }
    val zaslon = z.zagotoviPridruzitev(null)
    val dana = z.zagotoviPridruzitev(mId)
    preveri("naprava s polnim dostopom dobi kodo zaslona", dana.id == zaslon.id)
    z.ustvariPridruzitev(mId)
    preveri("zaslon obdrzi svojo kodo, ko clan medtem vabi", z.zagotoviPridruzitev(null).id == zaslon.id)
    z.odstraniNapravo(mId)
    preveri("koda, ki jo ima odstranjena naprava, ne velja vec", z.pridruzi(dana.id, dana.skrivnost, nId, "N", nKljuc, dokaz = dokaz(z, dana.id, nId, nKljuc)).first == null)

    // Linux 28. 12.: naprava z id iz kljuca, ki je ni v krogu, ob odstranitvi dobi nagrobnik in ga prevzamejo tudi drugi.
    val o = sredisce()
    o.vpisiZeton("saf_tv_tujec", HubUsmerjevalnik.SeznanjenaNaprava(nId, "N", 1.0)); o.shraniZetone()
    o.odstraniNapravo(nId)
    preveri("odstranjena naprava brez vnosa v krogu dobi nagrobnik", o.krog.jeOdstranjena(nId))
    // Drugo sredisce s SVOJIM kljucem, ki prvemu zaupa poln dostop.
    val dKljuc = b64(parKljucev().public.encoded)
    val drugi = usmerjevalnik(LazniPomnilnik()).also { u -> u.vpisiLastniKljuc(KrogZaupanja.idIzKljuca(dKljuc), "TV2", dKljuc, "tv"); u.krog.lastniKljuc = dKljuc }
    drugi.krog.dodaj(KrogZaupanja.Clan(hubId, hubKljuc, "TV", "tv", 1.0, hubId))
    drugi.sosedJamci = { it == hubId }
    drugi.krog.zdruzi(o.krog.json(), preveriPodpise = true, porok = { it == hubId })
    preveri("nagrobnik prevzame tudi drugo sredisce", drugi.krog.jeUmaknjen(nId))
    o.vpisiZeton("saf_tv_staro", HubUsmerjevalnik.SeznanjenaNaprava("staro-ime", "S", 1.0)); o.shraniZetone()
    o.odstraniNapravo("staro-ime")
    preveri("star id brez vnosa ostane brez nagrobnika", !o.krog.jeUmaknjen("staro-ime"))

    // Ista naprava ima v krogu se drugo ime: tudi to dobi svoj umik.
    val q = sredisce()
    q.krog.dodaj(KrogZaupanja.Clan("n-control", nKljuc, "N2", "linux", 1.0, hubId))
    q.vpisiZeton("saf_tv_glavni", HubUsmerjevalnik.SeznanjenaNaprava(nId, "N", 1.0)); q.shraniZetone()
    q.odstraniNapravo(nId)
    preveri("drugo ime iste naprave dobi svoj umik", "\"n-control\"" in q.krog.json().substringAfter("\"umiki\""))
    // Brez podpisa nagrobnika ne zapisemo (sicer bi preprecil poznejsega podpisanega), lastnega kljuca nikoli.
    val r = sredisce(); r.krog.podpisnik = { "" }
    preveri("nepodpisan nagrobnik se ne zapise", !r.krog.umakniNeznano(nId, hubId))
    preveri("lastni kljuc nikoli ne dobi nagrobnika", !sredisce().krog.umakniNeznano("$hubId-control", hubId))

    // Ukaz trust.remove z druge naprave (lastnik 27./28. 12. 2026): samo polni dostop, tudi za nedosegljivo.
    val t = sredisce()
    t.vpisiZeton("saf_tv_cilj", HubUsmerjevalnik.SeznanjenaNaprava(nId, "N", 1.0)); t.shraniZetone()
    t.krog.dodaj(KrogZaupanja.Clan(mId, mKljuc, "M", "phone", 1.0, hubId))
    t.sosedJamci = { it == "poln" }
    val poln = Lazni(); val navaden = Lazni(); val neprijavljen = Lazni()
    t.obdelaj(poln, registracija("poln", "sender")); t.obdelaj(navaden, registracija("navaden", "sender"))
    var st = 0
    fun odstrani(o: Lazni, cilj: String): String {
        val ref = "rm-${++st}"
        o.pocisti(); t.obdelaj(o, """{"id":"$ref","type":"trust.remove","payload":{"device_id":"$cilj"}}""")
        val a = o.prejeto.firstOrNull { "\"trust.ack\"" in it && "\"$ref\"" in it } ?: return "brez odgovora"
        return Regex("\"error_code\":\"([a-z_]+)\"").find(a)?.groupValues?.get(1) ?: if ("\"accepted\"" in a && "\"removed\":\"$cilj\"" in a) "ok" else a
    }
    preveriEnako("odstrani: neprijavljen", "ni_prijavljena", odstrani(neprijavljen, nId))
    preveriEnako("odstrani: brez polnega dostopa", "ni_dostopa", odstrani(navaden, nId))
    preveri("odstrani: zavrnitev nicesar ne odstrani", !t.krog.jeUmaknjen(nId))
    preveriEnako("odstrani: srediscne naprave ne", "sredisce", odstrani(poln, hubId))
    preveriEnako("odstrani: sredisce tudi pod drugo pripono ne", "sredisce", odstrani(poln, "$hubId-control"))
    // Sredisce, katerega lastni id ima pripono: varuje jedro kljuca.
    val s2 = usmerjevalnik(LazniPomnilnik()).also { u -> u.vpisiLastniKljuc("$hubId-control", "TV", hubKljuc, "tv"); u.krog.lastniKljuc = hubKljuc; u.krog.podpisnik = { podpisi(hub, it) } }
    preveriEnako("odstrani: sredisce s pripono se ne odstrani", "sredisce", s2.odstraniNaZahtevo(null, hubId))
    preveriEnako("odstrani: sredisce s pripono, druga pripona", "sredisce", s2.odstraniNaZahtevo(null, "$hubId-web"))
    preveriEnako("odstrani: sebe ne", "ta_naprava", odstrani(poln, "poln"))
    preveriEnako("odstrani: neznane ni", "ni_znana", odstrani(poln, "ni-take"))
    preveriEnako("odstrani: seznanjena naprava", "ok", odstrani(poln, nId))
    preveri("odstrani: nagrobnik je v krogu", t.krog.jeUmaknjen(nId))
    preveriEnako("odstrani: nedosegljiv clan brez zetona", "ok", odstrani(poln, mId))
    preveri("odstrani: clan ni vec v krogu", !t.krog.jeClan(mId))

    // Naprava, ki prosi, umik zapise tudi v SVOJ krog in ga podpise sama (sicer bi naprava na seznamu ostala).
    val mk = usmerjevalnik(LazniPomnilnik()).also { u -> u.vpisiLastniKljuc(mId, "M", mKljuc, "phone"); u.krog.lastniKljuc = mKljuc; u.krog.podpisnik = { podpisi(m, it) } }.krog
    mk.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "phone", 1.0, mId))
    mk.dodaj(KrogZaupanja.Clan("n-control", nKljuc, "N2", "linux", 1.0, mId))
    mk.umakniNapravo(nId, mId)
    preveri("odjemalec: vsa imena naprave so umaknjena", !mk.jeClan(nId) && !mk.jeClan("n-control") && mk.jeUmaknjen(nId))
    preveri("odjemalec: sebe ne umakne", mk.umakniNapravo(mId, mId).isEmpty() && mk.jeClan(mId))

    // tv5: clan vabi, nova naprava zacne, clana odstranijo drugje, koda vabila ne da zetona.
    val v = sredisce()
    v.krog.dodaj(KrogZaupanja.Clan(mId, mKljuc, "M", "phone", 1.0, hubId))
    v.vpisiZeton("saf_tv_clan", HubUsmerjevalnik.SeznanjenaNaprava(mId, "M", 1.0)); v.shraniZetone()
    val koda = v.ustvariPridruzitev(mId).pin
    val (pid, pin) = v.zacniSeznanitev("nova-naprava", "N", "192.168.0.60")!!
    preveri("prijava uporabi kodo vabila", pin == koda)
    v.krog.umakni(mId, hubId)
    preveri("koda umaknjenega clana ne da zetona", v.potrdiSKodo(pid, pin).zeton == null)

    // tv2
    preveri("neveljaven kljuc je zavrnjen brez izjeme", runCatching { !v.krog.dodaj(KrogZaupanja.Clan("x", "!!ni-base64!!", "X", "tv", 1.0, hubId)) }.getOrDefault(false))

    // tel2: odjava pocaka na zapis v teku in ga pobrise; zapis po odjavi ne tece in ne pobrise novega.
    val k = KrogZaupanja(); val stara = k.oznakaOdjave; var shranjeno = ""
    val vZapisu = java.util.concurrent.CountDownLatch(1); val naprej = java.util.concurrent.CountDownLatch(1)
    val pisec = Thread { k.zaOznako(stara) { vZapisu.countDown(); naprej.await(); shranjeno = "star" } }.also { it.start() }
    vZapisu.await()
    val odjava = Thread { k.pozabi { shranjeno = "" } }.also { it.start(); it.join(300) }
    preveri("odjava pocaka na zapis v teku", odjava.isAlive)
    naprej.countDown(); pisec.join(); odjava.join()
    preveri("odjava pobrise zapisano", shranjeno == "")
    preveri("nova seznanitev se zapise", k.zaOznako(k.oznakaOdjave) { shranjeno = "nov" })
    preveri("zapozneli pisec ne zapise in ne pobrise", !k.zaOznako(stara) { shranjeno = "star" } && shranjeno == "nov")
}

/** Lastnik 28. 12. 2026 (»Prej«): prijavo s QR lahko potrdi tudi clan kroga brez zetona tega sredisca, s podpisom. */
private fun preizkusQrSPodpisom() {
    println("\nPrijava s QR: potrditev s podpisom clana kroga")
    // Isti bajti kot na Linuxu (skupni vektor).
    val primeri = org.json.JSONObject(java.io.File("tests/skupni-primeri/link-qr-podpis.json").readText()).getJSONArray("primeri")
    for (i in 0 until primeri.length()) primeri.getJSONObject(i).let {
        preveriEnako("skupni vektor $i", it.getString("podatki"), String(HubUsmerjevalnik.podatkiQr(it.getString("odtis"),
            it.getString("nonce"), it.getString("device_id"), it.getString("dejanje"), it.getString("qr_id")), Charsets.UTF_8))
    }
    val hub = parKljucev(); val hubKljuc = b64(hub.public.encoded); val hubId = KrogZaupanja.idIzKljuca(hubKljuc)
    val tel = parKljucev(); val telKljuc = b64(tel.public.encoded); val telId = KrogZaupanja.idIzKljuca(telKljuc)
    val stari = parKljucev(); val stariKljuc = b64(stari.public.encoded); val stariId = KrogZaupanja.idIzKljuca(stariKljuc)
    val u = usmerjevalnik(LazniPomnilnik())
    u.krog.lastniKljuc = hubKljuc
    u.krog.podpisnik = { podatki -> podpisi(hub, podatki) }
    u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    u.krog.dodaj(KrogZaupanja.Clan(telId, telKljuc, "Fon", "phone", 50.0, hubId))
    u.krog.dodaj(KrogZaupanja.Clan(stariId, stariKljuc, "Stari", "phone", 50.0, hubId))
    val gost = parKljucev(); val gostKljuc = b64(gost.public.encoded); val gostId = KrogZaupanja.idIzKljuca(gostKljuc)
    u.krog.dodaj(KrogZaupanja.Clan(gostId, gostKljuc, "Gost", "phone", 50.0, "n-nekdo-drug"))
    // Poln dostop ima samo tel (seznanjen tu); zahteve same zetona ne nosijo.
    u.vpisiZeton("saf_tv_fon", HubUsmerjevalnik.SeznanjenaNaprava(telId, "Fon", 1.0))
    fun post(pot: String, telo: String) = u.odgovori(zahteva("POST", pot, telo))
    val skrivnost = "skrivnost-qr-0123456789abcdef"
    val odtisSkrivnosti = java.security.MessageDigest.getInstance("SHA-256").digest(skrivnost.toByteArray()).joinToString("") { "%02x".format(it) }
    var zadnjaNova = ""
    var zadnjiKljuc = ""
    fun zacni(): String {
        val nov = parKljucev(); val k = b64(nov.public.encoded); val id = KrogZaupanja.idIzKljuca(k)
        zadnjaNova = id
        zadnjiKljuc = k
        return polje(post("/cast/pair/qr/start", """{"device_id":"$id","name":"X","platform":"linux","secret_sha256":"$odtisSkrivnosti","poll_secret":"prevzem-0123456789abcdef0123456789","pubkey":"$k","proof":"${dokaz(u, odtisSkrivnosti, id, k)}"}""")?.telo.orEmpty(), "qr_id")
    }
    fun izziv(id: String) = polje(post("/cast/auth/challenge", """{"device_id":"$id"}""")?.telo.orEmpty(), "nonce")
    fun klic(pot: String, qrId: String, id: String, par: java.security.KeyPair, nonce: String, podpisanaPot: String = pot, podpisanQr: String = qrId) =
        post("/cast/pair/qr/$pot", """{"qr_id":"$qrId","secret":"$skrivnost","device_id":"$id","nonce":"$nonce","signature":"${podpisi(par,
            HubUsmerjevalnik.podatkiQr(u.lastniOdtis, nonce, id, podpisanaPot, podpisanQr))}"}""")?.koda

    val qr = zacni()
    preveri("qr prijava je odprta", qr.isNotEmpty())
    preveriEnako("clan s podpisom vidi, kdo se prijavlja", 200, klic("info", qr, telId, tel, izziv(telId)))
    val n = izziv(telId)
    klic("info", qr, telId, tel, n)
    preveriEnako("isti izziv dvakrat ne velja", 401, klic("info", qr, telId, tel, n))
    preveriEnako("podpis za info ne potrdi prijave", 401, klic("approve", qr, telId, tel, izziv(telId), podpisanaPot = "info"))
    preveriEnako("podpis za drugo kodo ne velja", 401, klic("approve", qr, telId, tel, izziv(telId), podpisanQr = "0123456789abcdef"))
    preveriEnako("tuj kljuc z id-jem clana ne velja", 401, klic("approve", qr, telId, stari, izziv(telId)))
    // Izziv dobi se kot clan, umik pride vmes: zavrniti ga mora preverba clana, ne preverba izziva.
    val nStari = izziv(stariId)
    u.krog.umakni(stariId, hubId)
    preveriEnako("umaknjen clan ne potrdi", 401, klic("approve", qr, stariId, stari, nStari))
    preveriEnako("clan brez polnega dostopa vidi, kdo se prijavlja", 200, klic("info", qr, gostId, gost, izziv(gostId)))
    // Lastnik 29. 12. 2026: dovoli vsaka naprava iz kroga; brez polnega dostopa nova naprava ostane omejena.
    val qrGost = zacni()
    preveriEnako("clan brez polnega dostopa dovoli omejeno napravo", 200, klic("approve", qrGost, gostId, gost, izziv(gostId)))
    val zetonNove = polje(post("/cast/pair/qr/status", """{"qr_id":"$qrGost","device_id":"$zadnjaNova","poll_secret":"prevzem-0123456789abcdef0123456789"}""")?.telo.orEmpty(), "token")
    preveriEnako("nova naprava se vpise v krog", 200,
        u.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"$zadnjiKljuc"}""", glave = mapOf("x-safeer-token" to zetonNove)))?.koda)
    preveri("nova naprava brez polnega dostopa odobritelja ni porok in nima podpisa sredisca",
        !u.jePorok(zadnjaNova) && u.krog.jeClan(zadnjaNova) && u.krog.vnosZPodpisom(zadnjaNova)?.second != true)
    preveriEnako("nevidni znak v qr_id ne gre", 401, klic("info", qr + "\u200B", telId, tel, izziv(telId)))
    val nSest = izziv(telId)
    preveriEnako("6-mestna koda brez zetona ne gre s podpisom", 401, post("/cast/pair/qr/approve", """{"qr_id":"","secret":"123456","device_id":"$telId","nonce":"$nSest","signature":"${podpisi(tel, HubUsmerjevalnik.podatkiQr(u.lastniOdtis, nSest, telId, "approve", ""))}"}""")?.koda)
    preveriEnako("clan s podpisom potrdi prijavo", 200, klic("approve", qr, telId, tel, izziv(telId)))
    preveri("potrditev s podpisom ne naredi poroka iz odobritelja", !u.jePorok(gostId))
}

private fun parKljucev(): java.security.KeyPair =
    java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        .also { PARI[b64(it.public.encoded)] = it }

private val PARI = HashMap<String, java.security.KeyPair>()

/** Dokaz posesti kljuca, kot ga poslje naprava ob seznanitvi (HubPairing.dokazKljuca). */
private fun dokaz(u: HubUsmerjevalnik, vezava: String, id: String, kljuc: String): String =
    PARI[kljuc]?.let { podpisi(it, u.podatkiDokaza(vezava, id)) }.orEmpty()

private fun b64(b: ByteArray): String = java.util.Base64.getEncoder().encodeToString(b)

private fun podpisi(par: java.security.KeyPair, podatki: ByteArray): String {
    val s = java.security.Signature.getInstance("SHA256withECDSA")
    s.initSign(par.private); s.update(podatki)
    return b64(s.sign())
}

private fun preizkusKroga() {
    println("\nKrog zaupanja")
    val shramba = LazniPomnilnik()
    val u = usmerjevalnik(shramba)
    u.lastniOdtis = "ABCDEF0123"
    val hub = parKljucev()
    u.vpisiLastniKljuc("tv-hub", "Dnevna soba", b64(hub.public.encoded), "tv")
    preveriEnako("hub je prvi clan kroga", 1, u.krog.stevilo())
    preveri("krog je v trajni shrambi", shramba.vsebina.containsKey(KrogZaupanja.KLJUC_SHRAMBE))

    // Prehod: naprava s starim zetonom vpise svoj kljuc - brez nove kode.
    val zeton = u.zagotoviLastniZeton("tel-1", "Telefon")
    val tel = parKljucev()
    val brez = u.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"${b64(tel.public.encoded)}"}"""))
    preveriEnako("vpis brez zetona je 401", 401, brez?.koda)
    val vpis = u.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"${b64(tel.public.encoded)}","name":"Moj telefon","platform":"phone"}""",
        glave = mapOf("x-safeer-token" to zeton)))
    preveriEnako("vpis z zetonom uspe", 200, vpis?.koda)
    preveriEnako("vpisana je naprava zetona, ne tista iz telesa", "tel-1", polje(vpis?.telo.orEmpty(), "device_id"))
    preveriEnako("krog ima dva clana", 2, u.krog.stevilo())
    preveriEnako("ime iz vpisa", "Moj telefon", u.krog.clan("tel-1")?.ime)
    val slab = u.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"bm9uc2Vuc2U="}""", glave = mapOf("x-safeer-token" to zeton)))
    preveriEnako("neveljaven kljuc je 400", 400, slab?.koda)

    // Prijava s podpisom: izziv -> podpis -> vstopnica.
    val neznan = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tuja"}"""))
    preveriEnako("izziv za napravo zunaj kroga je 401", 401, neznan?.koda)
    val izziv = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tel-1"}"""))
    preveriEnako("izziv za clana uspe", 200, izziv?.koda)
    val nonce = polje(izziv?.telo.orEmpty(), "nonce")
    preveri("izziv ima nonce", nonce.isNotBlank())
    preveriEnako("izziv nosi odtis huba", "ABCDEF0123", polje(izziv?.telo.orEmpty(), "fp"))
    val napacen = u.odgovori(zahteva("POST", "/cast/auth/ticket",
        """{"device_id":"tel-1","nonce":"$nonce","signature":"${podpisi(parKljucev(), u.podatkiZaPodpis("tel-1", nonce))}"}"""))
    preveriEnako("podpis z drugim kljucem je 401", 401, napacen?.koda)
    val izziv2 = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tel-1"}"""))
    val nonce2 = polje(izziv2?.telo.orEmpty(), "nonce")
    preveri("porabljen izziv ne velja vec", nonce2 != nonce)
    val pravi = u.odgovori(zahteva("POST", "/cast/auth/ticket",
        """{"device_id":"tel-1","nonce":"$nonce2","signature":"${podpisi(tel, u.podatkiZaPodpis("tel-1", nonce2))}"}"""))
    preveriEnako("pravi podpis da vstopnico", 200, pravi?.koda)
    val vstopnica = polje(pravi?.telo.orEmpty(), "ticket")
    preveri("vstopnica je uporabna za WebSocket", u.porabiVstopnico(vstopnica))
    // Vstopnica je vezana na napravo, ki ji je bila izdana: prijava pod tujim id ne velja.
    preveriEnako("vstopnica s podpisom je vezana na napravo", "tel-1", u.napravaVstopnice(vstopnica))
    val tujec = Lazni(vstopnica = vstopnica)
    u.obdelaj(tujec, registracija("tuja-naprava", "sender"))
    preveri("prijava pod tujim id z vezano vstopnico je zavrnjena", polje(tujec.zadnje(), "error_code") == "napacen_device_id")
    val pravi2 = Lazni(vstopnica = vstopnica)
    u.obdelaj(pravi2, registracija("tel-1", "sender"))
    preveriEnako("prijava pod svojim id uspe", "accepted", polje(pravi2.zadnje(), "status"))
    preveriEnako("po prijavi vezava odpade", null, u.napravaVstopnice(vstopnica))
    // Pregled 13. 11. 2026 (A): ista povezava se ne more znova prijaviti pod id druge naprave.
    u.obdelaj(pravi2, registracija("tuja-naprava", "sender"))
    preveri("druga prijava na isti povezavi pod tujim id je zavrnjena", polje(pravi2.zadnje(), "error_code") == "napacen_device_id")
    preveri("tuja naprava ni izrinjena ali prevzeta", u.register.najdi("tuja-naprava") == null)
    // Vstopnica z zetonom je vezana na lastnika zetona.
    val zZetonom = u.odgovori(zahteva("POST", "/cast/ticket", "", glave = mapOf("x-safeer-token" to zeton)))
    val vstopnicaZ = polje(zZetonom?.telo.orEmpty(), "ticket")
    preveri("vstopnica z zetonom je porabljiva", u.porabiVstopnico(vstopnicaZ))
    preveriEnako("vstopnica z zetonom je vezana na lastnika zetona", "tel-1", u.napravaVstopnice(vstopnicaZ))
    // Povezava brez vstopnice (preizkusi, stari tok) se prijavi po starem.
    val brezVstopnice = Lazni()
    u.obdelaj(brezVstopnice, registracija("tel-9", "sender"))
    preveriEnako("prijava brez vezane vstopnice gre po starem", "accepted", polje(brezVstopnice.zadnje(), "status"))
    preveri("odgovor prinese krog", JsonLahki.objekt(pravi?.telo.orEmpty())?.objekt("ring")?.objekt("clani")?.ima("tel-1") == true)
    // Alias: ista naprava (isti kljuc) vpise se svoj drugi id - dokaz je podpis za znani id.
    val izzivA = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tel-1"}"""))
    val nonceA = polje(izzivA?.telo.orEmpty(), "nonce")
    val aliasTuj = u.odgovori(zahteva("POST", "/cast/trust/alias",
        """{"device_id":"tel-1","nonce":"$nonceA","signature":"${podpisi(parKljucev(), u.podatkiZaPodpis("tel-1", nonceA))}","alias":"tel-1-os"}"""))
    preveriEnako("alias s tujim podpisom je 401", 401, aliasTuj?.koda)
    val izzivB = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tel-1"}"""))
    val nonceB = polje(izzivB?.telo.orEmpty(), "nonce")
    val aliasOk = u.odgovori(zahteva("POST", "/cast/trust/alias",
        """{"device_id":"tel-1","nonce":"$nonceB","signature":"${podpisi(tel, u.podatkiZaPodpis("tel-1", nonceB))}","alias":"tel-1-os","name":"Telefon OS"}"""))
    preveriEnako("alias s pravim podpisom uspe", 200, aliasOk?.koda)
    preveriEnako("alias ima isti kljuc", b64(tel.public.encoded), u.krog.clan("tel-1-os")?.kljuc)
    // Ime pripada napravi (kljucu), ne id-ju: alias podeduje ime, da je naprava na vseh hubih ista.
    preveriEnako("alias podeduje ime naprave", "Moj telefon", u.krog.clan("tel-1-os")?.ime)
    val izzivC = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tel-1-os"}"""))
    preveriEnako("alias dobi izziv", 200, izzivC?.koda)
    val izzivD = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tel-1"}"""))
    val nonceD = polje(izzivD?.telo.orEmpty(), "nonce")
    val aliasZaseden = u.odgovori(zahteva("POST", "/cast/trust/alias",
        """{"device_id":"tel-1","nonce":"$nonceD","signature":"${podpisi(tel, u.podatkiZaPodpis("tel-1", nonceD))}","alias":"tv-hub"}"""))
    preveriEnako("alias na id z drugim kljucem je 409", 409, aliasZaseden?.koda)
    val znova = u.odgovori(zahteva("POST", "/cast/auth/ticket",
        """{"device_id":"tel-1","nonce":"$nonce2","signature":"${podpisi(tel, u.podatkiZaPodpis("tel-1", nonce2))}"}"""))
    preveriEnako("isti izziv drugic ne velja", 401, znova?.koda)
    val tujOdtis = "safeer-link-auth\nffff\n$nonce2\ntel-1".toByteArray()
    preveri("podpis je vezan na odtis huba", !u.krog.preveriPodpis("tel-1", u.podatkiZaPodpis("tel-1", nonce2), podpisi(tel, tujOdtis)))

    // Ob prijavi po WebSocketu dobi naprava krog; ob spremembi kroga ga dobijo vsi.
    val o = Lazni()
    u.obdelaj(o, registracija("tel-1", "sender"))
    preveri("naprava ob prijavi dobi trust.update", o.prejeto.any { tip(it) == "trust.update" })
    o.pocisti()
    u.krog.umakni("tuja-naprava", "tv-hub")   // umik neznane naprave nicesar ne spremeni
    preveri("umik neznane naprave ne razposilja", o.prejeto.none { tip(it) == "trust.update" })
    u.krog.umakni("tel-1", "tv-hub")
    preveri("umik clana gre vsem", o.prejeto.any { tip(it) == "trust.update" })
    preveriEnako("umaknjeni ni vec clan", false, u.krog.jeClan("tel-1"))
    preveri("umaknjeni je umaknjen", u.krog.jeUmaknjen("tel-1"))
    preveri("neznana naprava ni umaknjena", !u.krog.jeUmaknjen("tuja-naprava") && !u.krog.jeUmaknjen(""))
    preveri("hub sam ni umaknjen", !u.krog.jeUmaknjen("tv-hub"))
    preveriEnako("umaknjeni ne dobi izziva", 401, u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tel-1"}"""))?.koda)

    // Zdruzevanje je deterministicno in umik prezivi zdruzitev s starim krogom.
    val star = KrogZaupanja()
    star.zdruzi(u.krog.json())
    val drug = KrogZaupanja()
    drug.dodaj(KrogZaupanja.Clan("tel-1", b64(tel.public.encoded), "Telefon", "phone", 1.0, "tv-hub"))
    drug.zdruzi(star.json())
    preveriEnako("star vnos ne ozivi umaknjene naprave", false, drug.jeClan("tel-1"))
    val vrnjen = KrogZaupanja.Clan("tel-1", b64(tel.public.encoded), "Telefon", "phone", KrogZaupanja.zdaj() + 10, "tv-hub")
    drug.dodaj(vrnjen)
    preveriEnako("ponovna seznanitev (novejsi vnos) napravo vrne", true, drug.jeClan("tel-1"))
    star.zdruzi(drug.json())
    preveriEnako("vrnitev preide tudi v drugi krog", true, star.jeClan("tel-1"))
    preveriEnako("oba kroga sta enaka", star.json(), drug.json())
    preveri("pokvarjen zapis kroga ne spremeni nicesar", !star.zdruzi("{\"clani\":{\"x\":{\"kljuc\":\"???\"}}}"))
    preveriEnako("id iz kljuca je stabilen", KrogZaupanja.idIzKljuca(b64(tel.public.encoded)), KrogZaupanja.idIzKljuca(b64(tel.public.encoded)))
    preveri("id iz kljuca ima predpono n- in 16 znakov", KrogZaupanja.idIzKljuca(b64(tel.public.encoded)).matches(Regex("n-[0-9a-f]{16}")))
}

// ------------------------------------------------------------ hub brez podpisnika (napaka do 2.1.142)

/** Pregled 26. 12. 2026: clanstvo v krogu ne sme prerasti v vnos s podpisom tega huba (podpis = porok za polni dostop drugje). */
private fun preizkusPodpisaSamoSeznanjenih() {
    println("\nPodpis huba dobi samo naprava, ki jo je hub seznanil")
    val hub = parKljucev()
    val hubKljuc = b64(hub.public.encoded)
    val hubId = KrogZaupanja.idIzKljuca(hubKljuc)
    fun vnos(id: String, kljuc: String, dodal: String) = JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis().surovo(id,
        JsonLahki.Zapis().niz("kljuc", kljuc).niz("ime", "Naprava").niz("platforma", "phone").stevilo("dodano", 50.0).niz("dodal", dodal)
            .toString()).toString()).toString()

    // 1. Sejni zeton (prijava s podpisom) ni seznanitev: vpis z njim vnosa ne spremeni in ga hub ne podpise.
    val u = usmerjevalnik(LazniPomnilnik())
    u.krog.lastniKljuc = hubKljuc
    u.krog.podpisnik = { podatki -> podpisi(hub, podatki) }
    u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    val clan = parKljucev()
    val clanKljuc = b64(clan.public.encoded)
    val clanId = KrogZaupanja.idIzKljuca(clanKljuc)
    u.krog.zdruzi(vnos(clanId, clanKljuc, "n-nekdo-drug"), varujUmike = true)
    val nonce = polje(u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"$clanId"}"""))?.telo.orEmpty(), "nonce")
    val prijava = u.odgovori(zahteva("POST", "/cast/auth/ticket",
        """{"device_id":"$clanId","nonce":"$nonce","signature":"${podpisi(clan, u.podatkiZaPodpis(clanId, nonce))}"}"""))
    val seja = mapOf("x-safeer-token" to polje(prijava?.telo.orEmpty(), "session_token"))
    preveriEnako("clan se prijavi s podpisom", 200, prijava?.koda)
    preveriEnako("vpis istega kljuca s sejo vrne krog kot doslej", 200,
        u.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"$clanKljuc"}""", glave = seja))?.koda)
    preveriEnako("seja ne da vnosa s podpisom huba", false, u.krog.vnosZPodpisom(clanId)?.second)
    preveriEnako("seja ne zamenja kljuca clana", 401,
        u.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"${b64(parKljucev().public.encoded)}"}""", glave = seja))?.koda)
    preveriEnako("kljuc clana je ostal", clanKljuc, u.krog.clan(clanId)?.kljuc)

    // 2. Prejet vnos brez podpisa, pripisan temu hubu, se ob naslednjem zagonu ne podpise.
    val shramba = LazniPomnilnik()
    fun zagon() = KrogZaupanja(shramba).apply { lastniKljuc = hubKljuc; podpisnik = { podatki -> podpisi(hub, podatki) } }
    val prvi = zagon()
    prvi.dodaj(KrogZaupanja.Clan(hubId, hubKljuc, "TV", "tv", 40.0, hubId))
    prvi.podpisiLastne()
    prvi.zdruzi(vnos(clanId, clanKljuc, hubId), varujUmike = true)
    preveriEnako("v isti seji ne podpisemo prejetega vnosa", false, prvi.podpisiLastne())
    val drugi = zagon()
    preveriEnako("po ponovnem zagonu ne podpisemo prejetega vnosa", false, drugi.podpisiLastne())
    preveriEnako("prejeti vnos nima poroka", false, drugi.vnosZPodpisom(clanId)?.second)

    // 3. Nova namestitev: krog pride od drugod, preden ta naprava prvic postane sredisce.
    val nova = LazniPomnilnik()
    val odjemalec = KrogZaupanja(nova).apply { lastniKljuc = hubKljuc; podpisnik = { podatki -> podpisi(hub, podatki) } }
    odjemalec.zdruzi(vnos(clanId, clanKljuc, hubId), varujUmike = true)
    odjemalec.podpisiLastne()
    preveriEnako("prva izvolitev ne podpise prejetega vnosa", false, odjemalec.vnosZPodpisom(clanId)?.second)

    // Nadgradnja: stari vnos s starim id-jem te naprave se podpise enkrat, poznejsi s takim id-jem ne vec.
    val stara = LazniPomnilnik()
    stara.pisi(KrogZaupanja.KLJUC_SHRAMBE, JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis()
        .surovo("tv-stari", JsonLahki.Zapis().niz("kljuc", hubKljuc).niz("ime", "TV").niz("platforma", "tv").stevilo("dodano", 1.0).niz("dodal", "tv-stari").toString())
        .surovo(clanId, JsonLahki.Zapis().niz("kljuc", clanKljuc).niz("ime", "Fon").niz("platforma", "phone").stevilo("dodano", 2.0).niz("dodal", "tv-stari").toString())
        .toString()).toString())
    val nadgrajen = KrogZaupanja(stara).apply { lastniKljuc = hubKljuc; podpisnik = { podatki -> podpisi(hub, podatki) } }
    preveriEnako("ob nadgradnji se stari vnosi podpisejo", true, nadgrajen.podpisiLastne() && nadgrajen.vnosZPodpisom(clanId)?.second == true)
    val tretji = b64(parKljucev().public.encoded); val tretjiId = KrogZaupanja.idIzKljuca(tretji)
    nadgrajen.zdruzi(vnos(tretjiId, tretji, "tv-se-nepoznan"), varujUmike = true)
    nadgrajen.zdruzi(vnos("tv-se-nepoznan", hubKljuc, "tv-se-nepoznan"), varujUmike = true)
    nadgrajen.podpisiLastne()
    preveriEnako("podtaknjen stari id te naprave ne prinese podpisa", false, nadgrajen.vnosZPodpisom(tretjiId)?.second)

    // 4. Kljuc ob vpisu odpove: nas vnos dobi podpis pozneje.
    var dela = false
    val mucen = KrogZaupanja(LazniPomnilnik()).apply { lastniKljuc = hubKljuc; podpisnik = { podatki -> if (dela) podpisi(hub, podatki) else null } }
    mucen.dodaj(KrogZaupanja.Clan(hubId, hubKljuc, "TV", "tv", 40.0, hubId))
    mucen.podpisiLastne()
    mucen.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "Fon", "phone", 50.0, hubId))
    dela = true
    preveriEnako("nas vnos brez podpisa se podpise pozneje", true, mucen.podpisiLastne() && mucen.vnosZPodpisom(clanId)?.second == true)
}

/**
 * Pregled 26. 12. 2026: clan, ki se je le prijavil s podpisom, po nobeni poti ne dobi vnosa s podpisom sredisca, tujega id-ja ali
 * tujega kljuca. Napravo sme sicer dodati; porok zanjo je samo naprava, seznanjena tu ali s polnim dostopom ([sosedJamci]).
 */
private fun preizkusPorokaNovihNaprav() {
    println("\nClan s sejo ne dobi podpisa sredisca po nobeni poti")
    val hub = parKljucev(); val hubKljuc = b64(hub.public.encoded); val hubId = KrogZaupanja.idIzKljuca(hubKljuc)
    val clan = parKljucev(); val clanKljuc = b64(clan.public.encoded); val clanId = KrogZaupanja.idIzKljuca(clanKljuc)
    val zrtevKljuc = b64(parKljucev().public.encoded); val zrtevId = KrogZaupanja.idIzKljuca(zrtevKljuc)
    val nov = b64(parKljucev().public.encoded); val novId = KrogZaupanja.idIzKljuca(nov)
    val u = usmerjevalnik(LazniPomnilnik())
    u.krog.lastniKljuc = hubKljuc
    u.krog.podpisnik = { podatki -> podpisi(hub, podatki) }
    u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    u.krog.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "Clan", "phone", 50.0, "n-nekdo-drug"))
    u.krog.dodaj(KrogZaupanja.Clan(zrtevId, zrtevKljuc, "Prenosnik", "linux", 50.0, "n-nekdo-drug"))
    fun post(pot: String, telo: String, zeton: String? = null) =
        u.odgovori(zahteva("POST", pot, telo, glave = if (zeton == null) emptyMap() else mapOf("x-safeer-token" to zeton)))
    fun podpisan(id: String) = u.krog.vnosZPodpisom(id)?.second == true
    fun seja() = u.izdajSejo(clanId)
    fun zetonIz(o: HubStreznik.Odgovor?) = polje(o?.telo.orEmpty(), "token")
    fun qr(id: String, dovoli: String, kljuc: String = ""): HubStreznik.Odgovor? {
        val skrivnost = "skrivnost-$id-0123456789abcdef"
        val odtis = java.security.MessageDigest.getInstance("SHA-256").digest(skrivnost.toByteArray()).joinToString("") { "%02x".format(it) }
        val prevzem = "prevzem-0123456789abcdef0123456789"
        val qrId = polje(post("/cast/pair/qr/start", """{"device_id":"$id","name":"X","platform":"linux","secret_sha256":"$odtis","poll_secret":"$prevzem","pubkey":"$kljuc","proof":"${dokaz(u, odtis, id, kljuc)}"}""")?.telo.orEmpty(), "qr_id")
        preveri("qr prijava za $id je odprta", qrId.isNotEmpty())
        val d = post("/cast/pair/qr/approve", """{"qr_id":"$qrId","secret":"$skrivnost"}""", dovoli)
        if (d?.koda == 200) preveriEnako("ponovljena potrditev $id uspe", 200, post("/cast/pair/qr/approve", """{"qr_id":"$qrId","secret":"$skrivnost"}""", dovoli)?.koda)
        return if (d?.koda != 200) d else post("/cast/pair/qr/status", """{"qr_id":"$qrId","device_id":"$id","poll_secret":"$prevzem"}""")
    }
    fun vabilo(z: String) = post("/cast/pair/qr/invite", "{}", z)?.telo.orEmpty().let { polje(it, "qr_id") to polje(it, "secret") }
    fun pridruzi(v: Pair<String, String>, id: String, kljuc: String, podpis: String = dokaz(u, v.first, id, kljuc)) =
        post("/cast/pair/qr/join", """{"qr_id":"${v.first}","secret":"${v.second}","device_id":"$id","name":"X","pubkey":"$kljuc","platform":"linux","proof":"$podpis"}""")

    // Clan pozna javni kljuc naprave, ki je tu se ni: brez njenega zasebnega kljuca si njenega id-ja ne more vzeti vnaprej.
    val pozna = b64(parKljucev().public.encoded); val poznaId = KrogZaupanja.idIzKljuca(pozna)
    preveri("povabilo clana brez dokaza kljuca ne da zetona", zetonIz(pridruzi(vabilo(seja()), poznaId, pozna, "")).isEmpty())
    preveri("tudi brez kljuca ne", zetonIz(pridruzi(vabilo(seja()), "$poznaId-os", "", "")).isEmpty())
    preveri("tudi pod izmisljenim id-jem ne", zetonIz(pridruzi(vabilo(seja()), "lazna", pozna, "")).isEmpty())
    val v0 = vabilo(seja())
    preveri("podpis drugega kljuca ni dokaz", zetonIz(pridruzi(v0, poznaId, pozna, dokaz(u, v0.first, poznaId, nov))).isEmpty())
    preveri("dokaz za drugo povabilo ne velja", zetonIz(pridruzi(vabilo(seja()), poznaId, pozna, dokaz(u, v0.first, poznaId, pozna))).isEmpty())
    preveriEnako("dovoljenje clana s sejo brez dokaza zavrnjeno", 409, qr("$poznaId-os", seja())?.koda)
    preveri("naprava brez kljuca se na povabilo clana ne pridruzi", zetonIz(pridruzi(vabilo(seja()), "lazna", "", "")).isEmpty())
    preveri("naprave, ki je ni bilo, ni v krogu", !u.krog.jeClan(poznaId) && !u.krog.jeClan("lazna"))
    // Zeton, ki ga je clan brez poroka dal pred to razlicico (naprava brez kljuca), ostane; kljuc vpise samo z dokazom.
    u.vpisiZeton("saf_tv_brez", HubUsmerjevalnik.SeznanjenaNaprava("prejsnja", "P", 1.0, brezPoroka = true))
    preveriEnako("tujega kljuca pozneje ne vpise", 409, post("/cast/trust/enroll", """{"pubkey":"$pozna"}""", "saf_tv_brez")?.koda)
    val svoj = b64(parKljucev().public.encoded)
    preveriEnako("svoj kljuc z dokazom pozneje vpise", 200,
        post("/cast/trust/enroll", """{"pubkey":"$svoj","proof":"${dokaz(u, "saf_tv_brez", "prejsnja", svoj)}"}""", "saf_tv_brez")?.koda)
    preveriEnako("na zaslonu sredisca starejsa naprava dokaza ne potrebuje", 200,
        u.ustvariPridruzitev().let { pridruzi(it.id to it.skrivnost, KrogZaupanja.idIzKljuca(b64(parKljucev().public.encoded)) , "", "") }?.koda)

    // Sorodnik.
    val sorodnik = zetonIz(post("/cast/pair/sibling", """{"device_id":"$clanId-os","name":"X"}""", seja()))
    preveri("sorodnik dobi zeton", sorodnik.isNotEmpty())
    post("/cast/trust/enroll", """{"pubkey":"$clanKljuc"}""", sorodnik)
    preveri("sorodnik clana s sejo nima podpisa sredisca", !podpisan("$clanId-os") && !podpisan(clanId))
    preveri("sorodnik ne vpise drugega kljuca", post("/cast/trust/enroll", """{"pubkey":"$nov"}""", sorodnik)?.koda == 409)

    // Povabilo in pridruzitev.
    preveriEnako("povabljena naprava se pridruzi", 200, pridruzi(vabilo(seja()), novId, nov)?.koda)
    preveri("povabljena naprava je clan brez podpisa sredisca", u.krog.jeClan(novId) && !podpisan(novId))
    preveri("povabilo s sejo ne da zetona za id drugega clana", zetonIz(pridruzi(vabilo(seja()), zrtevId, zrtevKljuc)).isEmpty())
    val ptuj = b64(parKljucev().public.encoded)
    pridruzi(vabilo(seja()), "gost-1", zrtevKljuc)
    preveri("tuj kljuc pod novim id-jem ne pride v krog", !u.krog.jeClan("gost-1"))
    pridruzi(vabilo(seja()), KrogZaupanja.idIzKljuca(ptuj), nov)
    preveri("id iz drugega kljuca ne pride v krog", !u.krog.jeClan(KrogZaupanja.idIzKljuca(ptuj)))

    preveriEnako("id iz kljuca drugega clana zavrnjen", 409, pridruzi(vabilo(seja()), "$zrtevId-os", zrtevKljuc)?.koda)
    // Tuj javni kljuc (tudi v drugem zapisu base64) pod izmisljenim id-jem: naprava ne dobi nicesar, kar ima lastnik kljuca.
    u.vpisiZeton("saf_tv_zrtev", HubUsmerjevalnik.SeznanjenaNaprava(zrtevId, "Prenosnik", 1.0))
    val drugiZapis = zrtevKljuc.trimEnd('=')
    preveri("preizkus ima drug zapis istega kljuca", drugiZapis != zrtevKljuc && KrogZaupanja.idIzKljuca(drugiZapis) == zrtevId)
    for (k in listOf(zrtevKljuc, drugiZapis)) for (id in listOf("n", "$zrtevId-!", "vsiljivec").map { if (k == zrtevKljuc) it else it + "!" }) {
        val z = zetonIz(pridruzi(vabilo(seja()), id, k))
        preveri("naprava $id s tujim kljucem se ne seznani", z.isEmpty())
        preveri("kljuc drugega clana pod id-jem $id ne pride v krog", !u.krog.jeClan(id) && !u.jePorok(id))
    }
    val umaknjenKljuc = b64(parKljucev().public.encoded); val umaknjenId = KrogZaupanja.idIzKljuca(umaknjenKljuc)
    u.krog.dodaj(KrogZaupanja.Clan(umaknjenId, umaknjenKljuc, "Stari", "phone", 50.0, hubId)); u.krog.umakni(umaknjenId, hubId)
    for (id in listOf("zz", umaknjenId, "$umaknjenId-os")) {
        pridruzi(vabilo(seja()), id, umaknjenKljuc)
        preveri("povabilo clana ne vrne umaknjenega kljuca ($id)", u.krog.clani().none { it.kljuc == umaknjenKljuc })
    }

    // Alias z jedrom sredisca in nato »dodal« pod tem id-jem.
    fun alias(id: String, novi: String): Int? {
        val izziv = polje(post("/cast/auth/challenge", """{"device_id":"$id"}""")?.telo.orEmpty(), "nonce")
        return post("/cast/trust/alias", """{"device_id":"$id","nonce":"$izziv","signature":"${podpisi(clan, u.podatkiZaPodpis(id, izziv))}","alias":"$novi"}""")?.koda
    }
    preveriEnako("alias z jedrom sredisca zavrnjen", 409, alias(clanId, "$hubId-x"))
    preveriEnako("alias iz svojega kljuca velja", 200, alias(clanId, "$clanId-x"))
    alias("$hubId-x", clanId)
    // Star id z zetonom seznanitve, a brez kljuca: clan ga ne prevzame (alias, povabilo) in s tem ne postane porok.
    u.vpisiZeton("saf_tv_fon_y", HubUsmerjevalnik.SeznanjenaNaprava("fon-y", "Star fon", 1.0))
    preveriEnako("alias na seznanjen star id zavrnjen", 409, alias(clanId, "fon-y"))
    preveriEnako("povabilo clana seznanjenega id-ja ne prevzame", 409, pridruzi(vabilo(seja()), "fon-y", b64(parKljucev().public.encoded))?.koda)
    preveriEnako("zeton starega fona ostane", "fon-y", u.napravaZeZetona("saf_tv_fon_y"))
    preveriEnako("naprava brez kljuca je porok s svojim zetonom", true, u.jePorok("fon-y"))
    val fonY = b64(parKljucev().public.encoded)
    preveriEnako("vpise svoj kljuc", 200, post("/cast/trust/enroll", """{"pubkey":"$fonY"}""", "saf_tv_fon_y")?.koda)
    preveri("in ostane porok pod starim id-jem in id-jem iz kljuca", u.jePorok("fon-y") && u.jePorok(KrogZaupanja.idIzKljuca(fonY)) && podpisan("fon-y"))
    u.krog.umakni("fon-y", hubId)
    preveriEnako("alias na umaknjen star id zavrnjen", 409, alias(clanId, "fon-y"))
    preveriEnako("umaknjena naprava ni porok", false, u.jePorok("fon-y"))
    preveri("clan po aliasu nima podpisa sredisca", !podpisan(clanId) && !podpisan("$clanId-x"))

    // Koda brez povabila: clan brez poroka je na omrezju ne vidi, porok jo, kodo za id clana samo naprava s polnim dostopom.
    val vidi = Lazni(); val porok = Lazni(); val poln = Lazni()
    val porokovZeton = u.zagotoviLastniZeton("n-00000000000000aa", "Porok"); val polnId = "n-00000000000000bb"
    u.sosedJamci = { it == polnId }
    for ((o, id) in listOf(vidi to clanId, porok to "n-00000000000000aa", poln to polnId)) u.obdelaj(o, registracija(id, "sender"))
    u.zacniSeznanitev("$clanId-nov", "X", "192.168.0.73"); u.razposljiKode()
    fun kod(o: Lazni) = o.prejeto.count { it.contains("\"pair.code\"") }
    preveriEnako("kodo za id clana vidi samo naprava s polnim dostopom", "0 0 1", "${kod(vidi)} ${kod(porok)} ${kod(poln)}")
    u.zacniSeznanitev("n-00000000000000cc", "X", "192.168.0.74"); u.razposljiKode()
    preveriEnako("kodo nove naprave vidita poroka, clan s sejo ne", "0 1 2", "${kod(vidi)} ${kod(porok)} ${kod(poln)}")
    // Seznanjena naprava brez kljuca ni v krogu: s kodo zanjo bi porok pod njen id vpisal svoj kljuc.
    u.vpisiZeton("saf_tv_sx", HubUsmerjevalnik.SeznanjenaNaprava("star-x", "X", 1.0))
    u.zacniSeznanitev("star-x", "StaraX", "192.168.0.75"); u.razposljiKode()
    val potem = "${kod(vidi)} ${kod(porok)} ${kod(poln)}"
    preveri("kode za seznanjeno napravo porok ne vidi ($potem)", porok.prejeto.none { "pair.code" in it && "StaraX" in it } && poln.prejeto.any { "pair.code" in it && "StaraX" in it })
    preveri("porok ima zeton", porokovZeton.isNotEmpty())
    u.sosedJamci = { false }

    fun vtipkaj(id: String, vnos: String, kljuc: String = "", zDokazom: Boolean = true): Int {
        val (prijavaId, _) = u.zacniSeznanitev(id, "Fon", "192.168.0.72")!!
        for (poskus in 1..2) {
            val s = Spake2.odjemalec(vnos, id, HubUsmerjevalnik.IDENTITETA_HUBA, u.lastniOdtis.toByteArray(), prijavaId.toByteArray())
            val k1 = u.spakeKorak1(prijavaId, id, s.sporocilo())
            val cb = s.zakljuci(k1.pa ?: return 0)
            if (s.preveri(k1.ca!!)) return if (u.spakeKorak2(prijavaId, id, cb, kljuc, dokaz = if (zDokazom) dokaz(u, prijavaId, id, kljuc) else "").zeton != null) poskus else 0
        }
        return 0
    }
    // Povabilo s sejo in vnos 6-mestne kode.
    preveriEnako("koda clana brez dokaza kljuca ne da zetona", 0, vtipkaj(poznaId, polje(post("/cast/pair/qr/invite", "{}", seja())?.telo.orEmpty(), "pin"), pozna, zDokazom = false))
    val koda = polje(post("/cast/pair/qr/invite", "{}", seja())?.telo.orEmpty(), "pin")
    val fonKljuc = b64(parKljucev().public.encoded); val fonId = KrogZaupanja.idIzKljuca(fonKljuc)
    preveriEnako("koda povabila velja za novo napravo, za kodo zaslona", 2, vtipkaj(fonId, koda, fonKljuc))
    preveri("naprava s kodo povabila je clan brez podpisa sredisca", u.krog.jeClan(fonId) && !podpisan(fonId))
    preveri("koda povabila s sejo ne velja za id drugega clana", u.zacniSeznanitev(zrtevId, "X", "192.168.0.71")?.second != koda)
    val lastna = u.zagotoviPridruzitev()
    preveri("zaslon sredisca ne prevzame kode povabila s sejo", lastna.pin != koda && u.aktivniPin() == lastna.pin)
    u.prekliciPridruzitev(lastna.id)

    // Odprti sta obe kodi: zaslon sredisca (porok) in clan. Vsaka velja, starejsa ali novejsa najkasneje ob drugem vnosu.
    val zaslon = u.zagotoviPridruzitev().pin
    val clanova = polje(post("/cast/pair/qr/invite", "{}", seja())?.telo.orEmpty(), "pin")
    preveriEnako("koda na zaslonu sredisca velja prvic tudi ob poznejsem povabilu clana", 1, vtipkaj("fon-zaslon", zaslon))
    preveriEnako("naprava s kodo zaslona je porok", true, u.jePorok("fon-zaslon"))
    u.zagotoviPridruzitev()
    val clanovKljuc = b64(parKljucev().public.encoded); val clanovId = KrogZaupanja.idIzKljuca(clanovKljuc)
    preveriEnako("koda clana velja ob drugem vnosu", 2, vtipkaj(clanovId, clanova, clanovKljuc))
    preveriEnako("naprava s kodo clana ni porok", false, u.jePorok(clanovId))
    // Odprto je samo povabilo clana: zaslon kaze svojo kodo in naprava z zaslona dobi podpis sredisca.
    while (u.aktivniPin() != null) u.prekliciPridruzitev(u.zagotoviPridruzitev().id)
    val samoClan = polje(post("/cast/pair/qr/invite", "{}", seja())?.telo.orEmpty(), "pin")
    u.zacniSeznanitev("fon-z", "Fon", "192.168.0.72")
    preveri("zaslon ne kaze kode clana", u.cakajocePrijave().last().pin != samoClan)
    val (pid, naZaslonu) = u.zacniSeznanitev("fon-z", "Fon", "192.168.0.72")!!
    var krogov = 0; var seKod: Int; var uspel = false
    do {
        krogov++
        val s = Spake2.odjemalec(naZaslonu, "fon-z", HubUsmerjevalnik.IDENTITETA_HUBA, u.lastniOdtis.toByteArray(), pid.toByteArray())
        val o = post("/cast/pair/spake", """{"pair_id":"$pid","device_id":"fon-z","pb":"${HubUsmerjevalnik.bajteVHex(s.sporocilo())}"}""")
        val cb = s.zakljuci(HubUsmerjevalnik.hexVBajte(polje(o?.telo.orEmpty(), "pa"))!!)
        seKod = JsonLahki.objekt(o?.telo.orEmpty())?.stevilo("se_kod")?.toInt() ?: 0
        if (s.preveri(HubUsmerjevalnik.hexVBajte(polje(o?.telo.orEmpty(), "ca"))!!)) uspel = u.spakeKorak2(pid, "fon-z", cb).zeton != null
    } while (!uspel && seKod > 0)
    preveri("isti vnos preveri vse odprte kode ($krogov)", uspel && krogov == 1 && u.jePorok("fon-z"))
    preveriEnako("tudi koda clana velja, za kodo zaslona", 2, b64(parKljucev().public.encoded).let { vtipkaj(KrogZaupanja.idIzKljuca(it), samoClan, it) })
    // Dve povabili iste vrste (zaslon in naprava s polnim dostopom): veljata obe.
    val prvaKoda = u.ustvariPridruzitev().pin; val drugaKoda = u.ustvariPridruzitev().pin
    preveri("starejsa od dveh kod velja", vtipkaj("fon-q", prvaKoda) > 0)
    preveri("novejsa od dveh kod velja", vtipkaj("fon-r", drugaKoda) > 0)
    // Pravica se preveri ob izdaji: id, ki se med clanovo prijavo seznani drugje, ni vec prost.
    val tretjaKoda = polje(post("/cast/pair/qr/invite", "{}", seja())?.telo.orEmpty(), "pin")
    val xKljuc = b64(parKljucev().public.encoded); val xId = KrogZaupanja.idIzKljuca(xKljuc)
    val (xPrijava, _) = u.zacniSeznanitev(xId, "X", "192.168.0.76")!!
    val zZaslona = u.ustvariPridruzitev()
    val xZeton = zetonIz(post("/cast/pair/qr/join", """{"qr_id":"${zZaslona.id}","secret":"${zZaslona.skrivnost}","device_id":"$xId","name":"X","pubkey":"$xKljuc"}"""))
    val xs = Spake2.odjemalec(tretjaKoda, xId, HubUsmerjevalnik.IDENTITETA_HUBA, u.lastniOdtis.toByteArray(), xPrijava.toByteArray())
    u.spakeKorak1(xPrijava, xId, xs.sporocilo())   // prva je koda zaslona
    val xk = u.spakeKorak1(xPrijava, xId, xs.sporocilo()); val xcb = xs.zakljuci(xk.pa!!)
    preveri("clanova prijava id-ja, seznanjenega vmes, ne prevzame", xs.preveri(xk.ca!!) && u.spakeKorak2(xPrijava, xId, xcb).zeton == null &&
        u.napravaZeZetona(xZeton) == xId)

    // Sorodnik: clan s samo sejo ne prevzame seznanjenega starega id-ja, ki se zacne z njegovim aliasom.
    u.vpisiZeton("saf_tv_stara", HubUsmerjevalnik.SeznanjenaNaprava("tablica-stara", "Stara", 1.0))
    preveriEnako("prost star alias velja", 200, alias(clanId, "tablica"))
    val zAlias = polje(post("/cast/auth/challenge", """{"device_id":"tablica"}""")?.telo.orEmpty(), "nonce")
    val sejaAlias = polje(post("/cast/auth/ticket", """{"device_id":"tablica","nonce":"$zAlias","signature":"${podpisi(clan, u.podatkiZaPodpis("tablica", zAlias))}"}""")?.telo.orEmpty(), "session_token")
    preveriEnako("sorodnik ne prevzame tujega id-ja", 409, post("/cast/pair/sibling", """{"device_id":"tablica-stara"}""", sejaAlias)?.koda)
    preveriEnako("zeton stare tablice ostane", "tablica-stara", u.napravaZeZetona("saf_tv_stara"))

    // Vticnica, ki ji novejse vstopnice izrinejo vezavo, se ne prijavi kot druga naprava.
    val prvaVstopnica = u.izdajVstopnico(clanId, podpis = true); u.porabiVstopnico(prvaVstopnica)
    repeat(40) { u.porabiVstopnico(u.izdajVstopnico(clanId, podpis = true)) }
    val lazni = Lazni(vstopnica = prvaVstopnica)
    u.obdelaj(lazni, registracija(hubId, "sender"))
    preveri("brez vezane vstopnice ni prijave kot sredisce", lazni.prejeto.any { it.contains("rejected") } && lazni.prejeto.none { it.contains("accepted") })

    // Prava koda povabila, ki za id clana zetona ne sme dati: razlog, ne »napacna koda«.
    val tujaKoda = polje(post("/cast/pair/qr/invite", "{}", seja())?.telo.orEmpty(), "pin")
    val (tid, _) = u.zacniSeznanitev(zrtevId, "X", "192.168.0.75")!!
    val ts = Spake2.odjemalec(tujaKoda, zrtevId, HubUsmerjevalnik.IDENTITETA_HUBA, u.lastniOdtis.toByteArray(), tid.toByteArray())
    u.spakeKorak1(tid, zrtevId, ts.sporocilo())   // prva je koda zaslona
    val tk = u.spakeKorak1(tid, zrtevId, ts.sporocilo()); val tcb = ts.zakljuci(tk.pa!!)
    preveri("koda povabila brez pravice pove razlog", ts.preveri(tk.ca!!) && u.spakeKorak2(tid, zrtevId, tcb).let { it.zeton == null && it.napaka == "id_zaseden" })

    // Ugibanje kode z zaslona: clan svojo kodo pozna, zato mu njegov uspesni krog ne vrne poskusov; zapora se vseeno sprozi.
    for (prostId in listOf(true, false)) {
        val g = usmerjevalnik(LazniPomnilnik())
        g.krog.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, clanId))
        g.krog.dodaj(KrogZaupanja.Clan(zrtevId, zrtevKljuc, "Z", "linux", 1.0, zrtevId))
        var ugibanj = 0
        while (ugibanj < 60 && !g.varovalka.zaprto()) {
            g.zagotoviPridruzitev()
            val svoja = g.ustvariPridruzitev(clanId).pin
            val id = if (prostId) "ugib-$ugibanj" else zrtevId
            val (pid, _) = g.zacniSeznanitev(id, "X", "192.168.0.95") ?: break
            for (vnos in listOf("000000", svoja)) {
                val s = Spake2.odjemalec(vnos, id, HubUsmerjevalnik.IDENTITETA_HUBA, g.lastniOdtis.toByteArray(), pid.toByteArray())
                val k = g.spakeKorak1(pid, id, s.sporocilo())
                val cb = s.zakljuci(k.pa ?: break)
                if (s.preveri(k.ca!!)) g.spakeKorak2(pid, id, cb)
            }
            ugibanj++
        }
        preveri("ugibanje ob svoji kodi sprozi zaporo (prost id $prostId, $ugibanj)", g.varovalka.zaprto() && ugibanj < 30)
    }

    // Povabila: clan ne izrine kode zaslona, koda zaslona je prva, umaknjena naprava ne vabi vec.
    val pv = usmerjevalnik(LazniPomnilnik())
    for (id in listOf(clanId, "$clanId-os", "$clanId-tv")) pv.krog.dodaj(KrogZaupanja.Clan(id, clanKljuc, "M", "phone", 1.0, clanId))
    pv.krog.dodaj(KrogZaupanja.Clan(zrtevId, zrtevKljuc, "Z", "linux", 1.0, zrtevId))
    val kodaZaslona = pv.ustvariPridruzitev().pin
    repeat(20) { pv.ustvariPridruzitev(clanId) }
    preveriEnako("povabila clana ne izrinejo kode zaslona", kodaZaslona, pv.aktivniPin())
    val pv2 = usmerjevalnik(LazniPomnilnik())
    for (id in listOf(clanId, "$clanId-os", "$clanId-tv")) { pv2.krog.dodaj(KrogZaupanja.Clan(id, clanKljuc, "M", "phone", 1.0, clanId)); pv2.ustvariPridruzitev(id) }
    val (redPid, redPin) = pv2.zacniSeznanitev("fon-red", "F", "192.168.0.78")!!
    val redKrog = (1..3).firstOrNull {
        val s = Spake2.odjemalec(redPin, "fon-red", HubUsmerjevalnik.IDENTITETA_HUBA, pv2.lastniOdtis.toByteArray(), redPid.toByteArray())
        val k = pv2.spakeKorak1(redPid, "fon-red", s.sporocilo()); s.zakljuci(k.pa!!); s.preveri(k.ca!!)
    }
    preveriEnako("koda zaslona je prva", 1, redKrog)
    pv.sosedJamci = { it == zrtevId }
    val polna = pv.ustvariPridruzitev(zrtevId)
    preveri("naprava s polnim dostopom vabi kot zaslon", pv.aktivniPin() == polna.pin && pv.jePorok(zrtevId))
    pv.krog.umakni(zrtevId, clanId)
    preveriEnako("povabilo umaknjene naprave ne velja", "id_zaseden", pv.pridruzi(polna.id, polna.skrivnost, "fon-po-umiku", "F").second)
    preveri("umaknjena naprava ni porok", !pv.jePorok(zrtevId))

    // Clan sme umaknjeno napravo vrniti v krog, njenih pravic pa ne: zeton izpred umika ne velja vec, tudi po ponovnem zagonu.
    val vracila = LazniPomnilnik()
    val vr = usmerjevalnik(vracila)
    vr.krog.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, clanId))
    vr.krog.dodaj(KrogZaupanja.Clan(zrtevId, zrtevKljuc, "W", "linux", 1.0, zrtevId))
    vr.vpisiZeton("saf_tv_w", HubUsmerjevalnik.SeznanjenaNaprava(zrtevId, "W", 1.0)); vr.vpisiZeton("saf_tv_wos", HubUsmerjevalnik.SeznanjenaNaprava("$zrtevId-os", "W", 1.0)); vr.shraniZetone()
    preveri("pred umikom je naprava porok", vr.jePorok(zrtevId) && vr.jeVeljavenZeton("saf_tv_wos"))
    vr.krog.umakni(zrtevId, "n-tv")
    val vrnitev = KrogZaupanja().also { k ->
        k.lastniKljuc = clanKljuc; k.podpisnik = { podatki -> podpisi(clan, podatki) }
        k.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, clanId))
        k.dodaj(KrogZaupanja.Clan(zrtevId, zrtevKljuc, "W", "linux", KrogZaupanja.zdaj() + 1.0, clanId))
    }.json()
    vr.krog.zdruzi(vrnitev, preveriPodpise = true)
    preveri("clan brez polnega dostopa umaknjene naprave ne vrne", !vr.krog.jeClan(zrtevId))
    vr.krog.zdruzi(vrnitev, preveriPodpise = true, porok = { it == clanId })
    for ((kdaj, h) in listOf("po vrnitvi" to vr, "po zagonu" to usmerjevalnik(vracila))) {
        preveri("$kdaj: naprava je clan, njen stari zeton ne velja", h.krog.jeClan(zrtevId) && !h.jeVeljavenZeton("saf_tv_w") && !h.jeVeljavenZeton("saf_tv_wos") &&
            h.napravaZeZetona("saf_tv_w") == null && h.zetonSeznanitve("saf_tv_w") == null)
        preveri("$kdaj: ni porok in ne zaseda id-ja", !h.jePorok(zrtevId) && !h.jeZaseden(zrtevId))
    }
    val novZeton = vr.zagotoviLastniZeton(zrtevId, "W")
    preveri("po vrnitvi izdan zeton velja", novZeton != "saf_tv_w" && vr.jeVeljavenZeton(novZeton) && vr.jePorok(zrtevId))

    // Pregled 26. 12. 2026 (7): sredisce je bilo ob umiku ugasnjeno in vidi samo koncni krog - naprava je ze vrnjena.
    val drugod = KrogZaupanja().also { k ->
        k.lastniKljuc = clanKljuc; k.podpisnik = { podatki -> podpisi(clan, podatki) }
        k.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, clanId))
        k.dodaj(KrogZaupanja.Clan(zrtevId, zrtevKljuc, "W", "linux", 1.0, zrtevId))
    }
    val predUmikom = drugod.json()
    fun ugasnjeno(shramba: LazniPomnilnik) = usmerjevalnik(shramba).also { h ->
        h.krog.zdruzi(predUmikom)
        h.vpisiZeton("saf_tv_u", HubUsmerjevalnik.SeznanjenaNaprava(zrtevId, "W", 1.0)); h.vpisiZeton("saf_tv_uos", HubUsmerjevalnik.SeznanjenaNaprava("$zrtevId-os", "W", 1.0)); h.shraniZetone()
    }
    fun mrtev(h: HubUsmerjevalnik) = h.krog.jeClan(zrtevId) && !h.jeVeljavenZeton("saf_tv_u") && !h.jeVeljavenZeton("saf_tv_uos") && !h.jePorok(zrtevId)
    val brezUmika = LazniPomnilnik(); val hBrez = ugasnjeno(brezUmika)
    drugod.dodaj(KrogZaupanja.Clan(zrtevId, zrtevKljuc, "W", "linux", 2.0, clanId))
    hBrez.krog.zdruzi(drugod.json(), preveriPodpise = true, porok = { it == clanId })
    preveri("nov vpis brez umika zetona ne razveljavi", hBrez.jeVeljavenZeton("saf_tv_u") && hBrez.jeVeljavenZeton("saf_tv_uos"))
    drugod.umakni(zrtevId, clanId)
    val samoUmik = drugod.json()
    drugod.dodaj(KrogZaupanja.Clan(zrtevId, zrtevKljuc, "W", "linux", KrogZaupanja.zdaj() + 1.0, clanId))
    val koncni = drugod.json()
    val s1 = LazniPomnilnik(); val h1 = ugasnjeno(s1)
    h1.krog.zdruzi(koncni, preveriPodpise = true, porok = { it == clanId })
    preveri("koncni krog z ze vrnjeno napravo: stari zeton ne velja", mrtev(h1))
    preveri("tudi po ponovnem zagonu ne", mrtev(usmerjevalnik(s1)))
    val h2 = ugasnjeno(LazniPomnilnik())
    h2.krog.zdruzi(koncni, varujUmike = true, porok = { it == clanId })
    preveri("isto po prijavi na sredisce", mrtev(h2))
    // Starejsa naprava vmes zapisa o preteklem umiku ne prenese; umik pride pozneje po drugi poti.
    val h3 = ugasnjeno(LazniPomnilnik())
    h3.krog.zdruzi(koncni.replace(Regex(""","umikiPrej":.*}$"""), "}"), preveriPodpise = true, porok = { it == clanId })
    h3.krog.zdruzi(samoUmik, preveriPodpise = true, porok = { it == clanId })
    preveri("umik, ki pride za vrnitvijo, zeton razveljavi, naprava pa ostane clan", mrtev(h3))
    val izdan = h1.zagotoviLastniZeton(zrtevId, "W")
    h1.krog.zdruzi(koncni, preveriPodpise = true, porok = { it == clanId }); h1.krog.zdruzi(samoUmik, preveriPodpise = true, porok = { it == clanId })
    preveri("isti umik ne steje dvakrat", h1.jeVeljavenZeton(izdan))

    // Pregled 26. 12. 2026 (7): koda, ki jo je porabila druga naprava ali jo je zaslon preklical, v odprti prijavi ne velja vec.
    for (preklic in listOf(false, true)) {
        val ko = usmerjevalnik(LazniPomnilnik()); val odprto = ko.ustvariPridruzitev()
        fun vnos(id: String, prijavaId: String): String? {
            val sp = Spake2.odjemalec(odprto.pin, id, HubUsmerjevalnik.IDENTITETA_HUBA, ko.lastniOdtis.toByteArray(), prijavaId.toByteArray())
            val k = ko.spakeKorak1(prijavaId, id, sp.sporocilo()); return ko.spakeKorak2(prijavaId, id, sp.zakljuci(k.pa ?: return null)).zeton
        }
        val (prva, _) = ko.zacniSeznanitev("fon-1", "A", "192.168.0.81")!!; val (druga, _) = ko.zacniSeznanitev("fon-2", "B", "192.168.0.82")!!
        val vTeku = Spake2.odjemalec(odprto.pin, "fon-2", HubUsmerjevalnik.IDENTITETA_HUBA, ko.lastniOdtis.toByteArray(), druga.toByteArray())
        val kTeku = ko.spakeKorak1(druga, "fon-2", vTeku.sporocilo())
        if (preklic) ko.prekliciPridruzitev(odprto.id) else preveri("prva naprava kodo porabi", vnos("fon-1", prva) != null)
        val kaj = if (preklic) "preklicana" else "porabljena"
        preveri("$kaj koda v zaceti prijavi ne da zetona", ko.spakeKorak2(druga, "fon-2", vTeku.zakljuci(kTeku.pa!!)).zeton == null)
        val nova = usmerjevalnik(LazniPomnilnik()); preveri("koda z zaslona brez povabila velja", nova.zacniSeznanitev("fon-3", "C", "192.168.0.83") != null)
        preveri("$kaj koda ne velja niti v prvem koraku", vnos("fon-2", druga) == null)
    }

    // Pregled 26. 12. 2026 (7): star id brez kljuca in zetona, ki mu je uporabnik tu nekaj odprl, ni prost.
    val dl = usmerjevalnik(LazniPomnilnik()); dl.krog.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, clanId))
    dl.imaDostop = { it == "star-fon" }
    val vabiClan = dl.ustvariPridruzitev(clanId)
    preveriEnako("id z delnim dostopom ni prost za povabilo clana", "id_zaseden", dl.pridruzi(vabiClan.id, vabiClan.skrivnost, "star-fon", "F").second)
    // Zeton za star id brez kljuca bi pozneje veljal za pravo napravo s tem id-jem (pregled Linuxa 26. 12. 2026): clan brez poroka ga ne da.
    val vabiStar = dl.ustvariPridruzitev(clanId); val tujKljuc = parKljucev().let { b64(it.public.encoded) }
    preveriEnako("clan brez poroka ne doda starega id-ja brez kljuca", "id_zaseden", dl.pridruzi(vabiStar.id, vabiStar.skrivnost, "tv-1", "F").second)
    val vabiStar2 = dl.ustvariPridruzitev(clanId)
    preveriEnako("niti z dokazanim kljucem", "id_zaseden", dl.pridruzi(vabiStar2.id, vabiStar2.skrivnost, "tv-1", "F", tujKljuc, dokaz = dokaz(dl, vabiStar2.id, "tv-1", tujKljuc)).second)
    // Spletni gost z odprtim dostopom: clan z vabilom ne dobi zetona zanj, ceprav seja gosta ze potece.
    dl.imaDostop = { it == "web-aabbccddeeff0011" }; val vabiGost = dl.ustvariPridruzitev(clanId)
    preveriEnako("spletni gost z dostopom ni prost za povabilo clana", "id_zaseden", dl.pridruzi(vabiGost.id, vabiGost.skrivnost, "web-aabbccddeeff0011", "B", splet = true).second)
    // Zavrnjena pridruzitev povabila ne porabi in zaslonu ne javi »povezano«.
    preveri("zavrnjena naprava ne porabi povabila", vabiStar.id in dl.pridruzitve && vabiStar.id !in dl.pridruzeni)
    dl.imaDostop = { false }
    val vabiSplet = dl.ustvariPridruzitev(clanId)
    preveri("spletnega gosta doda", dl.pridruzi(vabiSplet.id, vabiSplet.skrivnost, "web-0011223344556677", "B", splet = true).first != null)
    // Sorodnik starega id-ja: naprava »tv« ne prevzame naprave »tv-dnevna«, ki ji je uporabnik odprl dostop.
    dl.vpisiZeton("saf_tv_tv", HubUsmerjevalnik.SeznanjenaNaprava("tv", "T", 1.0)); dl.vpisiZeton("saf_tv_dn", HubUsmerjevalnik.SeznanjenaNaprava("tv-dnevna", "D", 1.0))
    fun sorodnik(id: String) = dl.odgovori(zahteva("POST", "/cast/pair/sibling", """{"device_id":"$id","name":"S"}""", glave = mapOf("x-safeer-token" to "saf_tv_tv")))?.koda
    dl.imaDostop = { it == "tv-dnevna" }
    preveriEnako("sorodnik ne prevzame id-ja z dostopom", 409, sorodnik("tv-dnevna"))
    preveri("in njegov zeton ostane", dl.jeVeljavenZeton("saf_tv_dn"))
    dl.imaDostop = { false }
    preveriEnako("sorodnik ne prevzame samostojno seznanjene naprave", 409, sorodnik("tv-dnevna"))
    preveri("tudi brez dostopa njen zeton ostane", dl.jeVeljavenZeton("saf_tv_dn"))
    dl.imaDostop = { it == "tv-dnevna" }
    preveriEnako("nov sorodnik dobi zeton", 200, sorodnik("tv-os"))
    // Clan s starim id-jem in samo sejo (brez seznanitve tu): njegov program dobi zeton, ki je vezan na njegov kljuc.
    val sk = usmerjevalnik(LazniPomnilnik()); val starPar = parKljucev(); val starKljuc = b64(starPar.public.encoded)
    sk.krog.dodaj(KrogZaupanja.Clan("pc", starKljuc, "PC", "linux", 1.0, "pc"))
    val sejaPc = sk.izdajSejo("pc")
    fun programPc(id: String) = sk.odgovori(zahteva("POST", "/cast/pair/sibling", """{"device_id":"$id","name":"C"}""", glave = mapOf("x-safeer-token" to sejaPc)))
    val zPc = polje(programPc("pc-control")?.telo.orEmpty(), "token")
    preveri("program clana s samo sejo dobi zeton, porok pa ni", sk.jeVeljavenZeton(zPc) && !sk.jePorok("pc-control"))
    sk.krog.dodaj(KrogZaupanja.Clan("pc-control", b64(parKljucev().public.encoded), "Druga", "linux", 2.0, "pc-control"))
    preveri("ko id dobi naprava z drugim kljucem, ta zeton ne velja", !sk.jeVeljavenZeton(zPc))
    // Naprava s starim id-jem po ponovni namestitvi vpise nov kljuc: zeton, s katerim ga je vpisala, velja naprej.
    val mk = usmerjevalnik(LazniPomnilnik()); val prvi = b64(parKljucev().public.encoded); val drugiKljuc = b64(parKljucev().public.encoded)
    mk.vpisiZeton("saf_tv_mk", HubUsmerjevalnik.SeznanjenaNaprava("pc-mk", "M", 1.0))
    fun vpisMk(kljuc: String) = mk.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"$kljuc"}""", glave = mapOf("x-safeer-token" to "saf_tv_mk")))?.koda
    preveriEnako("prvi kljuc", 200, vpisMk(prvi)); preveriEnako("zamenjan kljuc", 200, vpisMk(drugiKljuc))
    preveri("zeton po zamenjavi kljuca velja", mk.jeVeljavenZeton("saf_tv_mk") && mk.jePorok("pc-mk"))
    // Seznanitev z zaslona pod starim id-jem s kljucem, ki ga krog pozna pod drugim: v krog ne gre, izdani zeton pa dela (brez poroka).
    val dvaKljuc = b64(parKljucev().public.encoded)
    mk.krog.dodaj(KrogZaupanja.Clan("pc-dva", dvaKljuc, "D", "linux", 1.0, "pc-dva"))
    val vabiMk = mk.ustvariPridruzitev()
    val zMk = mk.pridruzi(vabiMk.id, vabiMk.skrivnost, "pc-mk", "M", pubkey = dvaKljuc, dokaz = dokaz(mk, vabiMk.id, "pc-mk", dvaKljuc)).first
    preveri("zeton seznanitve s kljucem z drugega id-ja velja", mk.jeVeljavenZeton(zMk) && mk.krog.clan("pc-mk")?.kljuc == drugiKljuc && !mk.jePorok("pc-mk"))
    // Sorodnik je program iste naprave: drugega kljuca ne vpise, sicer bi umik naprave prezivel kot samostojen clan.
    val tvKljuc = parKljucev().let { b64(it.public.encoded) }
    fun vpis(zeton: String, kljuc: String) = dl.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"$kljuc"}""", glave = mapOf("x-safeer-token" to zeton)))?.koda
    preveriEnako("naprava vpise svoj kljuc", 200, vpis("saf_tv_tv", tvKljuc))
    val zS = polje(dl.odgovori(zahteva("POST", "/cast/pair/sibling", """{"device_id":"tv-nov","name":"S"}""", glave = mapOf("x-safeer-token" to "saf_tv_tv")))?.telo.orEmpty(), "token")
    preveri("sorodnik poroka je porok tudi pred vpisom", dl.jePorok("tv-nov"))
    preveriEnako("sorodnik drugega kljuca ne vpise", 409, vpis(zS, tujKljuc))
    // Kljuc je v krogu pod id-jem naprave; sorodnik s starim id-jem dela z zetonom in pade z umikom naprave.
    preveri("sorodnikov zeton velja", dl.jeVeljavenZeton(zS) && !dl.krog.jeClan("tv-nov"))
    preveriEnako("sorodnik s kljucem svoje naprave se vpise", 200, vpis(zS, tvKljuc))
    preveri("in je clan z istim kljucem, zeton velja", dl.krog.clan("tv-nov")?.kljuc == tvKljuc && dl.jeVeljavenZeton(zS))
    dl.krog.umakni("tv-nov", "tv"); dl.krog.umakni("tv", "tv")
    preveri("umik naprave razveljavi tudi sorodnika", !dl.jeVeljavenZeton(zS) && !dl.jePorok("tv-nov"))

    // Izvor zetona prezivi ponovni zagon; zeton starejse razlicice (brez polja) je seznanitev.
    val zapisZetonov = LazniPomnilnik()
    zapisZetonov.pisi("cast_naprave", """{"saf_tv_star":{"device_id":"star","name":"S","paired_at":1},"saf_tv_nov":{"device_id":"nov","name":"N","paired_at":1,"brez_poroka":true}}""")
    usmerjevalnik(zapisZetonov).let { v ->
        preveri("star zeton je porok, zeton brez poroka ni", v.jePorok("star") && !v.jePorok("nov"))
        v.vpisiZeton("saf_tv_nov2", HubUsmerjevalnik.SeznanjenaNaprava("nov", "N", 2.0, brezPoroka = true)); v.shraniZetone()
    }
    preveriEnako("izvor se shrani", false, usmerjevalnik(zapisZetonov).jePorok("nov"))
    // Seznanjen clan se znova poveze prek povabila brez poroka: porok ostane.
    u.vpisiZeton("saf_tv_a", HubUsmerjevalnik.SeznanjenaNaprava(zrtevId, "Prenosnik", 1.0))
    u.vpisiZeton("saf_tv_b", HubUsmerjevalnik.SeznanjenaNaprava(zrtevId, "Prenosnik", 2.0, brezPoroka = true))
    preveriEnako("ponovna povezava clanu ne vzame poroka", true, u.jePorok(zrtevId))

    // Dovoljena prijava QR.
    val dovoljenKljuc = b64(parKljucev().public.encoded); val dovoljenId = KrogZaupanja.idIzKljuca(dovoljenKljuc)
    val dovoljen = zetonIz(qr(dovoljenId, seja(), dovoljenKljuc))
    preveriEnako("dovoljena naprava se vpise", 200, post("/cast/trust/enroll", """{"pubkey":"$dovoljenKljuc"}""", dovoljen)?.koda)
    preveri("dovoljena naprava je clan brez podpisa sredisca", u.krog.jeClan(dovoljenId) && !podpisan(dovoljenId))
    preveriEnako("s sejo ne dovoli prijave z id-jem drugega clana", 409, qr(zrtevId, seja())?.koda)
    preveriEnako("kljuc drugega clana je ostal", zrtevKljuc, u.krog.clan(zrtevId)?.kljuc)

    // Seznanjena naprava ne vpise tujega kljuca pod svoj id (jedro dostopa je iz kljuca).
    val seznanjen = u.zagotoviLastniZeton("gost-2", "Gost")
    preveri("tuj kljuc se ne vpise pod drug id", post("/cast/trust/enroll", """{"pubkey":"$zrtevKljuc"}""", seznanjen)?.koda == 409 && !u.krog.jeClan("gost-2"))

    // Clan s polnim dostopom na sredisci je porok kot doslej.
    u.sosedJamci = { it == clanId }
    val porocenKljuc = b64(parKljucev().public.encoded); val porocenId = KrogZaupanja.idIzKljuca(porocenKljuc)
    preveriEnako("povabilo naprave s polnim dostopom", 200, pridruzi(vabilo(seja()), porocenId, porocenKljuc)?.koda)
    preveri("naprava na povabilo poroka ima podpis sredisca", podpisan(porocenId))
}

private fun preizkusPodpisaStarihVnosov() {
    println()
    println("Nepodpisani vnosi huba se podpisejo")
    val hub = parKljucev()
    val telefon = parKljucev()
    val hubId = KrogZaupanja.idIzKljuca(b64(hub.public.encoded))
    // Hub brez podpisnika (tako je tekel HubUsmerjevalnik do 2.1.142): vnos telefona ostane nepodpisan.
    val krogHuba = KrogZaupanja()
    krogHuba.dodaj(KrogZaupanja.Clan(hubId, b64(hub.public.encoded), "TV", "tv", 100.0, hubId))
    krogHuba.dodaj(KrogZaupanja.Clan("n-oneplus", b64(telefon.public.encoded), "OnePlus", "phone", 200.0, hubId))
    val sosed = KrogZaupanja()
    sosed.zdruzi(JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis().surovo(hubId,
        JsonLahki.Zapis().niz("kljuc", b64(hub.public.encoded)).niz("ime", "TV").niz("platforma", "tv")
            .stevilo("dodano", 100.0).niz("dodal", hubId).toString()).toString()).toString())
    preveriEnako("sosed nepodpisan vnos zavrne", false, sosed.zdruzi(krogHuba.json(), preveriPodpise = true))
    preveriEnako("brez podpisnika se nic ne podpise", false, krogHuba.podpisiLastne())
    // Popravek: hub dobi podpisnika in podpise svoje stare vnose.
    krogHuba.lastniKljuc = b64(hub.public.encoded)
    krogHuba.podpisnik = { podatki -> podpisi(hub, podatki) }
    preveriEnako("stari vnosi huba so podpisani", true, krogHuba.podpisiLastne())
    preveriEnako("drugic ni vec kaj podpisati", false, krogHuba.podpisiLastne())
    preveriEnako("sosed zdaj sprejme novo napravo", true, sosed.zdruzi(krogHuba.json(), preveriPodpise = true))
    preveriEnako("nova naprava je v krogu soseda", true, sosed.jeClan("n-oneplus"))
    // Tujih vnosov (dodal jih je nekdo drug) hub ne podpise v svojem imenu.
    val drug = KrogZaupanja()
    drug.lastniKljuc = b64(hub.public.encoded)
    drug.podpisnik = { podatki -> podpisi(hub, podatki) }
    drug.zdruzi(JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis().surovo("n-tuj",
        JsonLahki.Zapis().niz("kljuc", b64(telefon.public.encoded)).niz("ime", "Tuj").niz("platforma", "phone")
            .stevilo("dodano", 50.0).niz("dodal", "n-nekdo-drug").toString()).toString()).toString())
    preveriEnako("tujega vnosa ne podpisemo", false, drug.podpisiLastne())
}

// ------------------------------------------------------------ podpisani vnosi v krogu (P2P)

private fun preizkusPodpisanegaKroga() {
    println()
    println("Podpisani vnosi v krogu")
    val hub = parKljucev()
    val telefon = parKljucev()
    val vsiljivec = parKljucev()
    val hubId = KrogZaupanja.idIzKljuca(b64(hub.public.encoded))

    // Hub doda telefon in vnos podpise (kot naprava, ki v krog doda drugo napravo).
    val krogHuba = KrogZaupanja()
    krogHuba.lastniKljuc = b64(hub.public.encoded)
    krogHuba.podpisnik = { podatki -> podpisi(hub, podatki) }
    krogHuba.dodaj(KrogZaupanja.Clan(hubId, b64(hub.public.encoded), "TV", "tv", 100.0, hubId))
    krogHuba.dodaj(KrogZaupanja.Clan("tel-1", b64(telefon.public.encoded), "Telefon", "phone", 200.0, hubId))
    preveri("vnos, ki ga dodamo mi, je podpisan", krogHuba.json().contains("podpis"))

    // Druga naprava, ki huba ze pozna, podpisan vnos sprejme tudi brez huba (npr. prek releja).
    val krogTablice = KrogZaupanja()
    krogTablice.zdruzi(JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis().surovo(hubId,
        JsonLahki.Zapis().niz("kljuc", b64(hub.public.encoded)).niz("ime", "TV").niz("platforma", "tv")
            .stevilo("dodano", 100.0).niz("dodal", hubId).toString()).toString()).toString())
    preveriEnako("podpisan vnos sprejmemo", true, krogTablice.zdruzi(krogHuba.json(), preveriPodpise = true))
    preveriEnako("telefon je v krogu", true, krogTablice.jeClan("tel-1"))

    // Nepodpisan ali ponarejen vnos tuje naprave ne pride noter.
    val ponaredek = JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis().surovo("vsiljivec",
        JsonLahki.Zapis().niz("kljuc", b64(vsiljivec.public.encoded)).niz("ime", "Vsiljivec").niz("platforma", "linux")
            .stevilo("dodano", 300.0).niz("dodal", hubId).toString()).toString()).toString()
    preveriEnako("nepodpisan vnos ne pride v krog", false, krogTablice.zdruzi(ponaredek, preveriPodpise = true))
    preveriEnako("vsiljivca ni v krogu", false, krogTablice.jeClan("vsiljivec"))
    val tujPodpis = podpisi(vsiljivec, KrogZaupanja.podatkiClana("vsiljivec", b64(vsiljivec.public.encoded), "linux", 300.0, hubId))
    val ponaredek2 = JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis().surovo("vsiljivec",
        JsonLahki.Zapis().niz("kljuc", b64(vsiljivec.public.encoded)).niz("ime", "Vsiljivec").niz("platforma", "linux")
            .stevilo("dodano", 300.0).niz("dodal", hubId).niz("podpis", tujPodpis).toString()).toString()).toString()
    preveriEnako("podpis z drugim kljucem ne velja", false, krogTablice.zdruzi(ponaredek2, preveriPodpise = true))

    // Brez preverjanja (krog od nasega huba) velja kot doslej - stare naprave se naprej delajo.
    preveriEnako("krog od huba sprejmemo tudi brez podpisov", true, krogTablice.zdruzi(ponaredek))

    // Umik mora biti podpisan.
    val krogDrugi = KrogZaupanja()
    krogDrugi.zdruzi(krogHuba.json())
    val laznjivUmik = JsonLahki.Zapis().stevilo("v", 1.0).surovo("umiki", JsonLahki.Zapis().surovo("tel-1",
        JsonLahki.Zapis().stevilo("umaknjeno", 400.0).niz("umaknil", "vsiljivec").toString()).toString()).toString()
    preveriEnako("nepodpisan umik ne umakne naprave", false, krogDrugi.zdruzi(laznjivUmik, preveriPodpise = true))
    preveriEnako("telefon ostane v krogu", true, krogDrugi.jeClan("tel-1"))
    krogHuba.umakni("tel-1", hubId, 500.0)
    preveri("nas umik je podpisan", krogHuba.json().contains("umiki") && krogHuba.json().contains("podpis"))
    preveriEnako("podpisan umik naprave brez polnega dostopa ne velja", false, krogDrugi.zdruzi(krogHuba.json(), preveriPodpise = true))
    preveriEnako("podpisan umik naprave s polnim dostopom sprejmemo", true, krogDrugi.zdruzi(krogHuba.json(), preveriPodpise = true, porok = { it == hubId }))
    preveriEnako("telefon ni vec v krogu", false, krogDrugi.jeClan("tel-1"))
}

// ------------------------------------------------------------ id iz kljuca: prehod brez nove seznanitve

private fun preizkusIdaIzKljuca() {
    println()
    println("Id iz kljuca")
    preveri("n- + 16 hex je id iz kljuca", KrogZaupanja.jeIdIzKljuca("n-0123456789abcdef"))
    preveri("s pripono sorodnika tudi", KrogZaupanja.jeIdIzKljuca("n-0123456789abcdef-os"))
    preveri("stari id ni id iz kljuca", !KrogZaupanja.jeIdIzKljuca("tv-philips-os") && !KrogZaupanja.jeIdIzKljuca("n-0123456789abcdeg"))
    preveri("brez locila pred pripono ni", !KrogZaupanja.jeIdIzKljuca("n-0123456789abcdefos"))
    val u = HubUsmerjevalnik()
    u.lastniOdtis = "ABCDEF0123"
    // Krog s starim id-jem in kljucem naprave (kot po prehodu na krog zaupanja, pred id-ji iz kljuca).
    val tel = parKljucev()
    val kljuc = b64(tel.public.encoded)
    u.krog.dodaj(KrogZaupanja.Clan("tv-stari", kljuc, "Stari TV", "tv", 1.0, "hub"))
    val novi = KrogZaupanja.idIzKljuca(kljuc)
    preveriEnako("clanZaId najde stari vnos po kljucu", "tv-stari", u.krog.clanZaId(novi)?.id)
    preveriEnako("tudi za sorodnika z istim kljucem", "tv-stari", u.krog.clanZaId("$novi-os")?.id)
    preveriEnako("neznan kljuc ne najde nikogar", null, u.krog.clanZaId(KrogZaupanja.idIzKljuca(b64(parKljucev().public.encoded))))
    // Prijava s podpisom pod novim id-jem: hub sprejme podpis s starim kljucem in nov id vpise kot alias.
    val izziv = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"$novi"}"""))
    preveriEnako("izziv za id iz kljuca, ki je v krogu pod starim id-jem, uspe", 200, izziv?.koda)
    val nonce = polje(izziv?.telo.orEmpty(), "nonce")
    val tuj = u.odgovori(zahteva("POST", "/cast/auth/ticket",
        """{"device_id":"$novi","nonce":"$nonce","signature":"${podpisi(parKljucev(), u.podatkiZaPodpis(novi, nonce))}"}"""))
    preveriEnako("tuj podpis pod novim id je 401", 401, tuj?.koda)
    preveriEnako("neuspeh ne vpise aliasa", null, u.krog.clan(novi))
    val izziv2 = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"$novi"}"""))
    val nonce2 = polje(izziv2?.telo.orEmpty(), "nonce")
    val pravi = u.odgovori(zahteva("POST", "/cast/auth/ticket",
        """{"device_id":"$novi","nonce":"$nonce2","signature":"${podpisi(tel, u.podatkiZaPodpis(novi, nonce2))}","name":"Novi TV","platform":"tv"}"""))
    preveriEnako("pravi podpis pod novim id da vstopnico", 200, pravi?.koda)
    preveriEnako("nov id je v krogu z istim kljucem", kljuc, u.krog.clan(novi)?.kljuc)
    preveriEnako("nov id podeduje ime naprave (ne povozi ga ime iz prijave)", "Stari TV", u.krog.clan(novi)?.ime)
    preveriEnako("nov id je dodal stari id", "tv-stari", u.krog.clan(novi)?.dodal)
    preveriEnako("stari id ostane (seznanitev prezivi)", kljuc, u.krog.clan("tv-stari")?.kljuc)
    preveri("odgovor prinese krog z obema", JsonLahki.objekt(pravi?.telo.orEmpty())?.objekt("ring")?.objekt("clani")?.ima("tv-stari") == true)
    // Vstopnica, izdana staremu id-ju, velja za prijavo pod novim (isti kljuc) - in obratno.
    val izziv3 = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tv-stari"}"""))
    val nonce3 = polje(izziv3?.telo.orEmpty(), "nonce")
    val stara = u.odgovori(zahteva("POST", "/cast/auth/ticket",
        """{"device_id":"tv-stari","nonce":"$nonce3","signature":"${podpisi(tel, u.podatkiZaPodpis("tv-stari", nonce3))}"}"""))
    val vstopnica = polje(stara?.telo.orEmpty(), "ticket")
    preveri("vstopnica staremu id-ju", u.porabiVstopnico(vstopnica))
    val prijava = Lazni(vstopnica = vstopnica)
    u.obdelaj(prijava, registracija(novi, "receiver"))
    preveriEnako("prijava pod novim id z vstopnico starega uspe", "accepted", polje(prijava.zadnje(), "status"))
    val drugKljuc = b64(parKljucev().public.encoded)
    u.krog.dodaj(KrogZaupanja.Clan("tel-drugi", drugKljuc, "Drugi", "phone", 1.0, "hub"))
    val vstopnica2 = polje(u.odgovori(zahteva("POST", "/cast/auth/ticket", run {
        val i = u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"tv-stari"}"""))
        val n = polje(i?.telo.orEmpty(), "nonce")
        """{"device_id":"tv-stari","nonce":"$n","signature":"${podpisi(tel, u.podatkiZaPodpis("tv-stari", n))}"}"""
    }))?.telo.orEmpty(), "ticket")
    preveri("se ena vstopnica", u.porabiVstopnico(vstopnica2))
    val tujec = Lazni(vstopnica = vstopnica2)
    u.obdelaj(tujec, registracija("tel-drugi", "sender"))
    preveri("z vstopnico enega kljuca se ni mogoce prijaviti kot drug kljuc", polje(tujec.zadnje(), "error_code") == "napacen_device_id")

    // Sejni zeton: prijava s podpisom da tudi zeton za HTTP (datoteke, zaslon), vezan na napravo.
    val seja = polje(pravi?.telo.orEmpty(), "session_token")
    preveri("prijava s podpisom vrne sejni zeton", seja.startsWith("saf_seja_"))
    preveri("sejni zeton velja kot zeton", u.jeVeljavenZeton(seja))
    preveriEnako("sejni zeton pove napravo", novi, u.napravaZeZetona(seja))
    preveri("izmisljen sejni zeton ne velja", !u.jeVeljavenZeton("saf_seja_izmisljen"))
    val vstopnicaSeje = u.odgovori(zahteva("POST", "/cast/ticket", "", glave = mapOf("x-safeer-token" to seja)))
    preveriEnako("s sejnim zetonom se dobi vstopnica", 200, vstopnicaSeje?.koda)
    u.krog.umakni(novi, "hub")
    u.krog.umakni("tv-stari", "hub")
    preveri("umik iz kroga ubije sejo", !u.jeVeljavenZeton(seja))
}

// ------------------------------------------------------------ zasebne oddaje: samo napravam, ki jim izvor to odpre

private fun preizkusZasebnihOddaj() {
    println("\n== zasebne oddaje: stanje predvajanja in usklajevanje samo dovoljenim ==")
    // Sredisce tece na napravi, ki ima v ozjem krogu tv1 in fonMoj; fonGost je v Linku, a samo pomaga pri povezavi.
    val ozji = setOf("tv1", "fonMoj")
    val u = HubUsmerjevalnik(null, { cas }, { n -> "z%d-%d".format(++stevec, n) }, ozjiKrog = { jedro, _ -> jedro in ozji })
    val tv = Lazni("192.168.0.71")
    val moj = Lazni("192.168.0.72")
    val gost = Lazni("192.168.0.73")
    u.odgovorNa(tv, registracija("tv1", "receiver", "[\"url\",\"sync\"]"))
    u.odgovorNa(moj, registracija("fonMoj", "sender", "[\"sync\"]"))
    u.odgovorNa(gost, registracija("fonGost", "sender", "[\"sync\"]"))
    fun stanja(o: Lazni) = o.prejeto.filter { tip(it) == "cast.status" }
    fun uskl(o: Lazni) = o.prejeto.filter { tip(it) == "sync.data" }
    fun pocisti() { tv.pocisti(); moj.pocisti(); gost.pocisti() }

    // Stanje predvajanja s seznamom: samo navedenim.
    pocisti()
    u.odgovorNa(tv, """{"id":"s1","type":"cast.status","device_id":"tv1","allow":["fonMoj"],"payload":{"state":"playing","title":"zasebno"}}""")
    preveriEnako("naprava s seznama dobi stanje predvajanja", 1, stanja(moj).size)
    preveriEnako("naprava, ki je ni na seznamu, ga ne dobi", 0, stanja(gost).size)
    preveri("seznam allow ne gre naprej", stanja(moj).none { it.contains("allow") })
    preveriEnako("posiljatelja stanja vpise sredisce", "tv1", polje(stanja(moj).last(), "sender"))
    preveri("tovor stanja ostane", stanja(moj).last().contains("zasebno"))

    // Prazen seznam: nihce (naprava nikomur ni odprla predvajalnika).
    pocisti()
    u.odgovorNa(tv, """{"id":"s2","type":"cast.status","device_id":"tv1","allow":[],"payload":{"state":"playing"}}""")
    preveri("prazen seznam: stanja ne dobi nihce", stanja(moj).isEmpty() && stanja(gost).isEmpty())

    // Izvor lahko navede tudi napravo zunaj ozjega kroga sredisca - o svojih vsebinah odloca izvor.
    pocisti()
    u.odgovorNa(tv, """{"id":"s3","type":"cast.status","device_id":"tv1","allow":["fonGost"],"payload":{"state":"playing"}}""")
    preveri("izvor sam odloci, komu odpre", stanja(gost).size == 1 && stanja(moj).isEmpty())

    // Starejsi izvor brez seznama: samo znotraj ozjega kroga naprave s srediscem.
    pocisti()
    u.odgovorNa(tv, """{"id":"s4","type":"cast.status","device_id":"tv1","payload":{"state":"playing"}}""")
    preveri("brez seznama: naprava iz ozjega kroga dobi, gost ne", stanja(moj).size == 1 && stanja(gost).isEmpty())
    pocisti()
    u.odgovorNa(gost, """{"id":"s5","type":"cast.status","device_id":"fonGost","payload":{"state":"playing"}}""")
    preveri("brez seznama od naprave zunaj ozjega kroga: nikomur", stanja(moj).isEmpty() && stanja(tv).isEmpty())

    // Usklajevanje s seznamom: samo navedenim; shramba zadnjega stanja velja za iste.
    pocisti()
    val uskladi = """{"id":"d1","type":"sync.data","allow":["tv1"],"payload":{"category":"continuity","version":4,"timestamp":500,"data":[{"u":"https://zasebno.primer/"}]}}"""
    preveriEnako("usklajevanje sprejeto", "accepted", polje(u.odgovorNa(moj, uskladi)!!, "status"))
    preveri("usklajevanje dobi navedena naprava, gost ne", uskl(tv).size == 1 && uskl(gost).isEmpty())
    preveri("seznam allow ne gre naprej tudi pri usklajevanju", uskl(tv).none { it.contains("allow") })
    pocisti()
    val zahtevek = """{"id":"z1","type":"sync.request","payload":{"category":"continuity"}}"""
    u.odgovorNa(gost, zahtevek)
    preveri("gost iz shrambe sredisca ne dobi zadnjega stanja", gost.prejeto.none { it.contains("zasebno.primer") })
    u.odgovorNa(tv, zahtevek)
    preveri("navedena naprava ga iz shrambe dobi", tv.prejeto.any { tip(it) == "sync.data" && it.contains("zasebno.primer") })

    // Starejsi izvor brez seznama (iz ozjega kroga): ozjemu krogu, gostu ne - tudi iz shrambe ne.
    pocisti()
    u.odgovorNa(tv, """{"id":"d2","type":"sync.data","payload":{"category":"bookmarks","version":1,"timestamp":600,"data":["starejsa-naprava"]}}""")
    preveri("brez seznama: usklajevanje ozjemu krogu, gostu ne", uskl(moj).size == 1 && uskl(gost).isEmpty())
    pocisti()
    u.odgovorNa(gost, """{"id":"z2","type":"sync.request","payload":{"category":"bookmarks"}}""")
    preveri("gost tudi starejsega stanja iz shrambe ne dobi", gost.prejeto.none { it.contains("starejsa-naprava") })

    // Naslovljeno usklajevanje (naprava ga poslje vsaki napravi ozjega kroga posebej) gre naslovniku.
    pocisti()
    u.odgovorNa(moj, """{"id":"d3","type":"sync.data","target":"tv1","allow":["tv1"],"payload":{"category":"media","version":2,"timestamp":700,"data":["film"]}}""")
    preveri("naslovljeno usklajevanje pride do naslovnika s pravim posiljateljem",
        uskl(tv).size == 1 && polje(uskl(tv).last(), "sender") == "fonMoj" && uskl(gost).isEmpty())
}

// ------------------------------------------------------------ Protocol v1: model naprave in katalog aplikacij

private fun preizkusProtokolaV1() {
    println()
    println("Protocol v1")
    val u = HubUsmerjevalnik()
    val pc = Lazni("192.168.0.60")
    val katalog = """{"firefox":{"name":"Firefox","kind":"app"},"vlc":{"name":"VLC","kind":"app","icon":"data:x"},"si.safeer.os":{"name":"Safeer OS","kind":"app"}}"""
    val odgovor = u.odgovorNa(pc, """{"id":"r1","type":"cast.register","payload":{"device_id":"pc-1","name":"Racunalnik","role":"sender",
        "capabilities":["url","apps"],"protocol":"1.0","platform":"linux","kind":"computer","version":"1.0.14","priority":80,"apps":$katalog}}""")
    preveriEnako("prijava v1 sprejeta", "accepted", polje(odgovor!!, "status"))
    val tv = Lazni("192.168.0.61")
    u.obdelaj(tv, registracija("tv-1", "receiver"))
    val seznam = tv.prejeto.map { JsonLahki.objekt(it) }.lastOrNull { it?.niz("type") == "cast.devices" }
    preveriEnako("tv dobi cast.devices", "cast.devices", seznam?.niz("type"))
    val naprave = seznam?.surovo("devices").orEmpty()
    preveri("v seznamu je model naprave v1", naprave.contains("\"platform\":\"linux\"") && naprave.contains("\"kind\":\"computer\"")
        && naprave.contains("\"version\":\"1.0.14\"") && naprave.contains("\"priority\":80") && naprave.contains("\"protocol\":\"1.0\""))
    // Seznam naprav dobi vsak clan Linka: iz kataloga ostane samo, ali ima naprava Safeer aplikacije.
    preveri("v seznamu so iz kataloga samo paketi Safeer", naprave.contains("\"apps\":{") && naprave.contains("\"si.safeer.os\":{\"name\":\"Safeer OS\"")
        && !naprave.contains("firefox") && !naprave.contains("VLC") && !naprave.contains("data:x"))
    preveri("naprava 0.2 nima polj v1", !naprave.substringAfter("\"id\":\"tv-1\"").contains("\"platform\""))
    // Naknadna objava kataloga.
    tv.pocisti()
    val objava = u.odgovorNa(pc, """{"id":"a1","type":"apps.announce","payload":{"apps":{"gimp":{"name":"GIMP","kind":"app"},"si.safeer.tablet":{"name":"Safeer OS","kind":"app"}}}}""")
    preveriEnako("apps.announce sprejet", "accepted", polje(objava!!, "status"))
    val novi = tv.prejeto.lastOrNull { it.contains("cast.devices") }.orEmpty()
    preveri("po objavi dobijo vsi nov seznam (samo paketi Safeer)", novi.contains("\"si.safeer.tablet\":{\"name\":\"Safeer OS\"") && !novi.contains("GIMP") && !novi.contains("si.safeer.os"))
    preveriEnako("ista objava drugic ne razposilja", "accepted", polje(u.odgovorNa(pc, """{"id":"a2","type":"apps.announce","payload":{"apps":{"gimp":{"name":"GIMP","kind":"app"},"si.safeer.tablet":{"name":"Safeer OS","kind":"app"}}}}""")!!, "status"))
    val neprijavljen = Lazni("192.168.0.62")
    preveriEnako("apps.announce brez prijave je zavrnjen", "rejected", polje(u.odgovorNa(neprijavljen, """{"id":"a3","type":"apps.announce","payload":{"apps":{"x":{"name":"X"}}}}""")!!, "status"))
    // Meje kataloga.
    preveriEnako("pokvarjen katalog odpade", "", u.preveriKatalog("[1,2]"))
    preveriEnako("prazen katalog odpade", "", u.preveriKatalog("{}"))
    val velik = (1..300).joinToString(",", "{", "}") { "\"a$it\":{\"name\":\"App $it\"}" }
    val ociscen = JsonLahki.objekt(u.preveriKatalog(velik))
    preveriEnako("katalog je omejen na NAJVEC_APLIKACIJ", HubUsmerjevalnik.NAJVEC_APLIKACIJ, ociscen?.kljuci()?.size)
    preveriEnako("predolg katalog odpade", "", u.preveriKatalog("x".repeat(HubUsmerjevalnik.NAJVEC_KATALOG_BAJTOV + 1)))
    preveri("vnos brez imena dobi id kot ime", u.preveriKatalog("""{"kodi":{}}""").contains("\"name\":\"kodi\""))
    // Katalog, ki ga naprava sestavi sama (KatalogAplikacij), mora Hub sprejeti - tudi pri napravi z zelo veliko
    // aplikacijami in dolgimi imeni. Katalog nad mejo bi Hub zavrgel v celoti in naprava bi ostala brez njega.
    fun seznam(n: Int, ime: (Int) -> String) = org.json.JSONArray().also { p ->
        for (i in 1..n) p.put(org.json.JSONObject().put("package", "si.primer.aplikacija.stevilka$i").put("label", ime(i)))
    }
    val katalogNaprave = si.safeer.tv.link.KatalogAplikacij
    val majhen = katalogNaprave.izSeznama(seznam(25) { "Aplikacija $it" })
    preveriEnako("majhen katalog naprave ostane cel", 25, majhen.length())
    preveriEnako("Hub sprejme majhen katalog naprave cel", 25, JsonLahki.objekt(u.preveriKatalog(majhen.toString()))?.kljuci()?.size)
    val stiristo = katalogNaprave.izSeznama(seznam(400) { "Aplikacija $it" })
    preveriEnako("katalog naprave ima najvec toliko vnosov, kot jih Hub hrani", HubUsmerjevalnik.NAJVEC_APLIKACIJ, stiristo.length())
    preveriEnako("Hub sprejme katalog naprave s 400 aplikacijami", HubUsmerjevalnik.NAJVEC_APLIKACIJ,
        JsonLahki.objekt(u.preveriKatalog(stiristo.toString()))?.kljuci()?.size)
    preveri("v katalogu ostanejo prvi po vrsti", stiristo.has("si.primer.aplikacija.stevilka1") && stiristo.has("si.primer.aplikacija.stevilka200") &&
        !stiristo.has("si.primer.aplikacija.stevilka201"))
    val dolga = katalogNaprave.izSeznama(seznam(400) { "Zelo dolgo ime aplikacije \"$it\" š/č\\ž " + "x".repeat(150) })
    preveri("katalog z dolgimi imeni ostane pod mejo Huba (${dolga.toString().length} znakov, ${dolga.length()} vnosov)",
        dolga.toString().length <= HubUsmerjevalnik.NAJVEC_KATALOG_BAJTOV && dolga.length() in 1 until HubUsmerjevalnik.NAJVEC_APLIKACIJ)
    preveriEnako("Hub sprejme katalog z dolgimi imeni v celoti", dolga.length(),
        JsonLahki.objekt(u.preveriKatalog(dolga.toString()))?.kljuci()?.size)
    preveriEnako("prazen seznam da prazen katalog", 0, katalogNaprave.izSeznama(org.json.JSONArray()).length())
    val podvojen = org.json.JSONArray().put(org.json.JSONObject().put("package", "a.b").put("label", "Prva"))
        .put(org.json.JSONObject().put("package", "a.b").put("label", "Druga")).put(org.json.JSONObject().put("label", "Brez paketa"))
    preveriEnako("isti paket samo enkrat, vnos brez paketa odpade", 1, katalogNaprave.izSeznama(podvojen).length())
}

// ------------------------------------------------------------ prijava s QR kodo

private fun sha256(s: String): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xff) }

private fun preizkusQrPrijave() {
    println("- prijava s QR kodo")
    val shramba = LazniPomnilnik()
    val u = usmerjevalnik(shramba)
    val telefon = u.zagotoviLastniZeton("fon-lastnik", "Telefon")
    val skrivnost = "qr-skrivnost-0123456789abcdef"
    val prevzem = "prevzem-samo-racunalnik-42"
    fun qr(pot: String, telo: String, glave: Map<String, String> = emptyMap(), od: String = "192.168.0.50") =
        u.odgovori(zahteva("POST", "/cast/pair/qr/$pot", telo, od, glave))
    val zTel = mapOf("x-safeer-token" to telefon)

    preveriEnako("z interneta je 403", 403,
        qr("start", """{"device_id":"n-pc","secret_sha256":"${sha256(skrivnost)}","poll_secret":"$prevzem"}""", od = "203.0.113.5")?.koda)
    preveriEnako("brez odtisa skrivnosti je 400", 400, qr("start", """{"device_id":"n-pc","poll_secret":"$prevzem"}""")?.koda)
    preveriEnako("prekratka skrivnost za prevzem je 400", 400,
        qr("start", """{"device_id":"n-pc","secret_sha256":"${sha256(skrivnost)}","poll_secret":"kratka"}""")?.koda)
    val start = qr("start", """{"device_id":"n-pc","name":"Računalnik","platform":"linux","secret_sha256":"${sha256(skrivnost)}","poll_secret":"$prevzem"}""")
    preveriEnako("prijava se odpre", 200, start?.koda)
    val qrId = polje(start?.telo.orEmpty(), "qr_id")
    preveri("qr_id in odtis huba sta v odgovoru", qrId.isNotEmpty() && polje(start?.telo.orEmpty(), "fp") == u.lastniOdtis)
    preveri("skrivnosti hub ne vrne", !start?.telo.orEmpty().contains(skrivnost) && !start?.telo.orEmpty().contains(prevzem))

    fun stanje(pr: String = prevzem, id: String = "n-pc") =
        qr("status", """{"qr_id":"$qrId","device_id":"$id","poll_secret":"$pr"}""")
    preveri("pred potrditvijo caka", stanje()?.koda == 200 && stanje()?.telo.orEmpty().contains("\"approved\":false"))
    preveriEnako("napacna skrivnost za prevzem = ni prijave", 404, stanje(pr = "ugibam-ugibam-ugibam")?.koda)
    preveriEnako("tuja naprava ne vidi prijave", 404, stanje(id = "n-tuj")?.koda)

    preveriEnako("podatke vidi samo seznanjena naprava", 401, qr("info", """{"qr_id":"$qrId","secret":"$skrivnost"}""")?.koda)
    preveriEnako("potrdi samo seznanjena naprava", 401, qr("approve", """{"qr_id":"$qrId","secret":"$skrivnost"}""")?.koda)
    preveriEnako("s tujim zetonom ne gre", 401,
        qr("approve", """{"qr_id":"$qrId","secret":"$skrivnost"}""", mapOf("x-safeer-token" to "saf_tv_ponarejen"))?.koda)
    val info = qr("info", """{"qr_id":"$qrId","secret":"$skrivnost"}""", zTel)
    preveri("telefon vidi ime in platformo", info?.koda == 200 && polje(info.telo, "name") == "Računalnik" && polje(info.telo, "platform") == "linux")
    preveriEnako("napacna skrivnost iz QR je 404", 404, qr("approve", """{"qr_id":"$qrId","secret":"napacna"}""", zTel)?.koda)
    preveri("racunalnik po zgresku se ni seznanjen", u.seznanjeneNaprave().none { it.deviceId == "n-pc" })

    val ok = qr("approve", """{"qr_id":"$qrId","secret":"$skrivnost"}""", zTel)
    preveri("telefon dovoli", ok?.koda == 200 && ok.telo.contains("\"approved\":true"))
    preveri("racunalnik je med seznanjenimi", u.seznanjeneNaprave().any { it.deviceId == "n-pc" })
    preveri("zeton je shranjen", shramba.vsebina.values.any { it.contains("n-pc") })
    preveriEnako("ponovna potrditev ne naredi drugega zetona", 1,
        run { qr("approve", """{"qr_id":"$qrId","secret":"$skrivnost"}""", zTel); u.seznanjeneNaprave().count { it.deviceId == "n-pc" } })
    val prevzeto = stanje()
    val zeton = polje(prevzeto?.telo.orEmpty(), "token")
    // Lazno sredisce skrivnosti iz QR ne pozna (ima le SHA-256), zato tega dokaza ne more narediti.
    val mac = javax.crypto.Mac.getInstance("HmacSHA256")
    mac.init(javax.crypto.spec.SecretKeySpec(skrivnost.toByteArray(), "HmacSHA256"))
    preveriEnako("sredisce dokaze, da je dobilo skrivnost iz QR (vezano na odtis)",
        Spake2.hex(mac.doFinal(u.lastniOdtis.toByteArray())), polje(prevzeto?.telo.orEmpty(), "qr_dokaz"))
    preveri("racunalnik prevzame zeton", prevzeto?.koda == 200 && zeton.startsWith("saf_tv_") && u.napravaZeZetona(zeton) == "n-pc")
    preveriEnako("zeton se prevzame samo enkrat", 404, stanje()?.koda)

    // Ugibanje skrivnosti iz QR: po NAJVEC_POSKUSOV prijava pade.
    val s2 = qr("start", """{"device_id":"n-pc2","secret_sha256":"${sha256(skrivnost)}","poll_secret":"$prevzem"}""")
    val qr2 = polje(s2?.telo.orEmpty(), "qr_id")
    var zadnja = 0
    repeat(HubUsmerjevalnik.NAJVEC_POSKUSOV) { zadnja = qr("info", """{"qr_id":"$qr2","secret":"ugib-$it"}""", zTel)?.koda ?: 0 }
    preveriEnako("po preveč poskusih je 429", 429, zadnja)
    preveriEnako("prava skrivnost po padcu ne gre vec", 404, qr("approve", """{"qr_id":"$qr2","secret":"$skrivnost"}""", zTel)?.koda)

    // Potek in preklic.
    val s3 = qr("start", """{"device_id":"n-pc3","secret_sha256":"${sha256(skrivnost)}","poll_secret":"$prevzem"}""")
    val qr3 = polje(s3?.telo.orEmpty(), "qr_id")
    cas += HubUsmerjevalnik.PIN_VELJA_MS + 1000
    preveriEnako("po poteku koda ne velja", 404, qr("approve", """{"qr_id":"$qr3","secret":"$skrivnost"}""", zTel)?.koda)
    val s4 = qr("start", """{"device_id":"n-pc4","secret_sha256":"${sha256(skrivnost)}","poll_secret":"$prevzem"}""")
    val qr4 = polje(s4?.telo.orEmpty(), "qr_id")
    preveri("tuj preklic ne velja", qr("cancel", """{"qr_id":"$qr4","device_id":"n-pc4","poll_secret":"ugibam-ugibam-ugibam"}""")?.telo.orEmpty().contains("\"cancelled\":false"))
    preveri("preklic naprave velja", qr("cancel", """{"qr_id":"$qr4","device_id":"n-pc4","poll_secret":"$prevzem"}""")?.telo.orEmpty().contains("\"cancelled\":true"))
    preveriEnako("po preklicu ni prijave", 404, qr("info", """{"qr_id":"$qr4","secret":"$skrivnost"}""", zTel)?.koda)
    val s5 = qr("start", """{"device_id":"fon-lastnik","secret_sha256":"${sha256(skrivnost)}","poll_secret":"$prevzem"}""")
    preveriEnako("naprava ne dovoli sama sebi", 409,
        qr("approve", """{"qr_id":"${polje(s5?.telo.orEmpty(), "qr_id")}","secret":"$skrivnost"}""", zTel)?.koda)
    preveriEnako("GET na pot QR je 405", 405, u.odgovori(zahteva("GET", "/cast/pair/qr/start"))?.koda)
    repeat(HubUsmerjevalnik.NAJVEC_CAKAJOCIH) {
        qr("start", """{"device_id":"n-poplava-$it","secret_sha256":"${sha256(skrivnost)}","poll_secret":"$prevzem"}""")
    }
    preveriEnako("čakajočih prijav je omejeno", 429,
        qr("start", """{"device_id":"n-poplava-x","secret_sha256":"${sha256(skrivnost)}","poll_secret":"$prevzem"}""")?.koda)
}

private fun preizkusKodeNaprave() {
    // 11. 10. 2026 (lastnik): »vsaka naprava se lahko spari z vsako napravo« - naprava, ki se prijavlja, pokaze
    // poleg QR svojo 6-mestno kodo, clan Linka jo vpise (approve brez qr_id).
    // 10. 12. 2026: koda ne gre po omrezju (niti kot SHA-256); sredisce in naprava jo drug drugemu dokazeta s SPAKE2.
    println("- koda naprave (prijava s QR, potrditev z vpisom kode)")
    val u = usmerjevalnik(LazniPomnilnik())
    u.lastniOdtis = "ab".repeat(32)
    u.cakanjeKodeMs = 3_000L
    val telefon = u.zagotoviLastniZeton("fon-lastnik", "Telefon")
    val zTel = mapOf("x-safeer-token" to telefon)
    fun qr(pot: String, telo: String, glave: Map<String, String> = emptyMap()) =
        u.odgovori(zahteva("POST", "/cast/pair/qr/$pot", telo, "192.168.0.50", glave))

    class Naprava(val id: String, val koda: String, val prevzem: String, val odtis: String = u.lastniOdtis) {
        val spake = Spake2.odjemalec(koda, id, HubUsmerjevalnik.IDENTITETA_HUBA, odtis.toByteArray(), id.toByteArray())
        var qrId = ""
        var izzivi = 0
        var zadnjiPa = ""
        var zeton = ""
        fun zacni(dodatno: String = ""): Int? {
            val o = qr("start", """{"device_id":"$id","name":"Nov PC","platform":"linux","secret_sha256":"${sha256("skrivnost-$prevzem")}","poll_secret":"$prevzem","pake_pb":"${Spake2.hex(spake.sporocilo())}"$dodatno}""")
            qrId = polje(o?.telo.orEmpty(), "qr_id")
            return o?.koda
        }
        fun stanje(cb: String = ""): String = qr("status", """{"qr_id":"$qrId","device_id":"$id","poll_secret":"$prevzem","pake_cb":"$cb"}""")?.telo.orEmpty()
        /** En krog povprasevanja, kot ga naredi odjemalec: cb poslje le, ce je sredisce dokazalo, da pozna kodo. */
        fun korak() {
            val t = stanje()
            if (polje(t, "token").isNotEmpty()) zeton = polje(t, "token")
            val pa = polje(t, "pake_pa")
            // Isti izziv se ponavlja, dokler caka: preveri se enkrat (tudi odjemalec steje le razlicne).
            if (pa.isEmpty() || pa == zadnjiPa) return
            zadnjiPa = pa
            izzivi++
            val cb = spake.zakljuci(Spake2.hex(pa))
            if (spake.preveri(Spake2.hex(polje(t, "pake_ca")))) stanje(Spake2.hex(cb))
        }
    }

    fun vpisi(pot: String, koda: String, vararg naprave: Naprava): HubStreznik.Odgovor? {
        var izid: HubStreznik.Odgovor? = null
        val nit = Thread { izid = qr(pot, """{"qr_id":"","secret":"$koda"}""", zTel) }
        nit.start()
        while (nit.isAlive) { naprave.forEach { it.korak() }; Thread.sleep(50) }
        nit.join()
        return izid
    }

    val nova = Naprava("n-nov", "123456", "prevzem-samo-racunalnik-42")
    preveri("prijava s kodo se odpre", nova.zacni() == 200 && nova.qrId.isNotEmpty())
    preveri("pred vpisom kode ni izziva", !nova.stanje().contains("pake_"))
    preveriEnako("kodo potrdi samo seznanjena naprava", 401, qr("approve", """{"qr_id":"","secret":"123456"}""")?.koda)
    preveriEnako("napacna koda je 404", 404, vpisi("approve", "654321", nova)?.koda)
    preveri("naprava je dobila izziv, a ni verjela", nova.izzivi == 1 && nova.zeton.isEmpty())
    preveriEnako("prekratka koda je 404", 404, qr("approve", """{"qr_id":"","secret":"12345"}""", zTel)?.koda)
    val info = vpisi("info", "123456", nova)
    preveri("telefon vidi ime naprave po kodi", info?.koda == 200 && polje(info.telo, "name") == "Nov PC")
    preveri("info zetona ne izda", u.seznanjeneNaprave().none { it.deviceId == "n-nov" })
    // Vsiljivec z istim device_id in svojo kodo: prave prijave ne izpodrine in zetona ne dobi.
    val vsiljivec = Naprava("n-nov", "999999", "prevzem-vsiljivca-000000")
    preveriEnako("druga prijava z istim device_id se odpre", 200, vsiljivec.zacni())
    val ok = vpisi("approve", "123456", vsiljivec, nova)
    preveri("telefon dovoli s kodo", ok?.koda == 200 && ok.telo.contains("\"approved\":true"))
    nova.korak(); vsiljivec.korak()
    preveri("zeton dobi samo naprava, ki pozna kodo", u.napravaZeZetona(nova.zeton) == "n-nov" && vsiljivec.zeton.isEmpty())

    // Star odjemalec (code_sha256): QR deluje, vpis kode ne vec.
    val star = qr("start", """{"device_id":"n-star","secret_sha256":"${sha256("dolga-skrivnost-qr-4567")}","poll_secret":"prevzem-samo-racunalnik-42","code_sha256":"${sha256("000000")}"}""")
    preveriEnako("star odjemalec: koda se ne sprejme", 404, qr("approve", """{"qr_id":"","secret":"000000"}""", zTel)?.koda)
    preveriEnako("star odjemalec: QR deluje", 200,
        qr("approve", """{"qr_id":"${polje(star?.telo.orEmpty(), "qr_id")}","secret":"dolga-skrivnost-qr-4567"}""", zTel)?.koda)

    cas += HubUsmerjevalnik.PIN_VELJA_MS + 61_000L
    // Posredovanje: naprava je videla drugo potrdilo kot sredisce (clovek v sredini) - brez zetona.
    val posredovana = Naprava("n-mitm", "222222", "prevzem-posredovana-1111", odtis = "cd".repeat(32))
    posredovana.zacni()
    preveriEnako("drugo potrdilo TLS: kode ni mogoce potrditi", 404, vpisi("approve", "222222", posredovana)?.koda)
    // Ponarejen cB ne velja.
    val slepa = Naprava("n-slepa", "333333", "prevzem-slepa-2222222222")
    slepa.zacni()
    var ponaredek: Int? = null
    val nit = Thread { ponaredek = qr("approve", """{"qr_id":"","secret":"333333"}""", zTel)?.koda }
    nit.start()
    while (nit.isAlive) { slepa.stanje("00".repeat(32)); Thread.sleep(50) }
    preveriEnako("ponarejen cB ne da potrditve", 404, ponaredek)

    cas += HubUsmerjevalnik.PIN_VELJA_MS + 61_000L
    // Tipkarske napake in druge kode ne smejo ubiti cakajoce prijave.
    u.cakanjeKodeMs = 300L
    val tarca = Naprava("n-tarca", "444444", "prevzem-tarca-3333333333")
    tarca.zacni()
    repeat(HubUsmerjevalnik.NAJVEC_POSKUSOV) { vpisi("approve", "${900000 + it}", tarca) }
    u.cakanjeKodeMs = 3_000L
    preveriEnako("po tipkarskih napakah prava koda se velja", 200, vpisi("approve", "444444", tarca)?.koda)
    // Hkrati tece le en vpis: drugi ne prepise izziva prvemu in ne obide meje ugibanja.
    cas += 61_000L
    val hkrati = Naprava("n-hkrati", "555555", "prevzem-hkrati-5555555555")
    hkrati.zacni()
    var prvi: Int? = null
    val nitPrvi = Thread { prvi = qr("approve", """{"qr_id":"","secret":"555555"}""", zTel)?.koda }
    nitPrvi.start()
    while (!hkrati.stanje().contains("pake_pa")) Thread.sleep(20)
    preveriEnako("drugi hkratni vpis je zavrnjen", 429, qr("approve", """{"qr_id":"","secret":"121212"}""", zTel)?.koda)
    while (nitPrvi.isAlive) { hkrati.korak(); Thread.sleep(50) }
    preveriEnako("prvi vpis uspe", 200, prvi)
    // Ugibanje clana: po NAJVEC_KODA_NAPAK napacnih na minuto je 429 tudi za pravo kodo, cez minuto spet gre.
    cas += 61_000L
    val tretji = Naprava("n-tretji", "777777", "prevzem-tretji-4444444444")
    tretji.zacni()
    var zadnja = 0
    repeat(HubUsmerjevalnik.NAJVEC_KODA_NAPAK) { zadnja = qr("approve", """{"qr_id":"","secret":"12${3456 + it}"}""", zTel)?.koda ?: 0; if (it == 0) u.cakanjeKodeMs = 20L }
    preveriEnako("se 404 do meje", 404, zadnja)
    preveriEnako("prava koda po prevec ugibanjih je 429", 429, qr("approve", """{"qr_id":"","secret":"777777"}""", zTel)?.koda)
}

// N-H1 (pregled 9. 12. 2026): zeton, izdan po golem HTTP (spletna vrata), je kratkozivec in brez kroga.
private fun preizkusSpletniZeton() {
    println("- spletni zeton (N-H1)")
    val u = usmerjevalnik(LazniPomnilnik())
    val (id, skrivnost) = u.ustvariPridruzitev()
    val ok = u.odgovoriSplet(zahteva("POST", "/cast/pair/qr/join", """{"qr_id":"$id","secret":"$skrivnost","device_id":"splet-1","name":"Brskalnik"}"""))
    val zeton = polje(ok?.telo.orEmpty(), "token")
    preveri("spletna pridruzitev vrne zeton", ok?.koda == 200 && zeton.isNotEmpty() && u.seznanjeneNaprave().any { it.deviceId == "splet-1" })
    preveri("odgovor po golem HTTP nima kroga", !ok?.telo.orEmpty().contains("\"ring\"") && !ok?.telo.orEmpty().contains("hub_pubkey"))
    // Pregled 26. 12. 2026 (7): zeton gre po golem HTTP. Kdor ga prestreze, ga na vratih TLS ne sme zamenjati za trajno clanstvo.
    fun sSpletnim(pot: String, telo: String = "{}") = u.odgovori(zahteva("POST", pot, telo, glave = mapOf("x-safeer-token" to zeton)))?.koda
    for ((pot, telo) in listOf("/cast/pair/sibling" to """{"device_id":"splet-1-os","name":"X"}""", "/cast/pair/qr/invite" to "{}", "/cast/ticket" to "{}",
        "/cast/pair/qr/approve" to """{"qr_id":"x","secret":"y"}""", "/cast/devices/leave" to "{}", "/cast/trust/enroll" to """{"pubkey":"${b64(parKljucev().public.encoded)}"}"""))
        preveriEnako("spletni zeton na vratih TLS: $pot", 401, sSpletnim(pot, telo))
    preveri("spletni zeton zunaj spletnih vrat ni zeton", !u.jeVeljavenZeton(zeton) && u.napravaZeZetona(zeton) == null)
    fun splet(pot: String, telo: String = "{}") = u.odgovoriSplet(zahteva("POST", pot, telo, glave = mapOf("x-safeer-token" to zeton)))
    val vstopnica = polje(splet("/cast/ticket")?.telo.orEmpty(), "ticket")
    preveri("spletni gost na spletnih vratih dobi vstopnico", vstopnica.isNotEmpty() && u.porabiVstopnico(vstopnica))
    val gost = Lazni(vstopnica = vstopnica)
    preveri("in se z njo prijavi", u.odgovorNa(gost, registracija("splet-1", "sender")).orEmpty().contains("accepted"))
    val povabilo = u.odgovorNa(gost, """{"id":"v1","type":"pair.invite","payload":{}}""").orEmpty()
    preveri("po povezavi ne odpre povabila", povabilo.contains("rejected") && gost.prejeto.none { it.contains("pair.invite.ok") })
    val (id4, s4) = u.ustvariPridruzitev(); val vsiljen = parKljucev(); val vsiljenId = KrogZaupanja.idIzKljuca(b64(vsiljen.public.encoded))
    u.odgovoriSplet(zahteva("POST", "/cast/pair/qr/join", """{"qr_id":"$id4","secret":"$s4","device_id":"$vsiljenId","name":"B","pubkey":"${b64(vsiljen.public.encoded)}"}"""))
    preveri("kljuc po golem HTTP ne pride v krog", !u.krog.jeClan(vsiljenId))
    cas += HubUsmerjevalnik.SPLETNI_ZETON_VELJA_MS - 1000
    preveriEnako("tik pred potekom zeton se velja", 200, splet("/cast/ticket")?.koda)
    cas += 2000
    preveriEnako("po poteku zeton ne velja", 401, splet("/cast/ticket")?.koda)
    val (id5, s5) = u.ustvariPridruzitev()
    val z5 = polje(u.odgovoriSplet(zahteva("POST", "/cast/pair/qr/join", """{"qr_id":"$id5","secret":"$s5","device_id":"splet-5","name":"B"}"""))?.telo.orEmpty(), "token")
    preveriEnako("spletni gost, ki v krogu ni, lahko odide", 200, u.odgovoriSplet(zahteva("POST", "/cast/devices/leave", "{}", glave = mapOf("x-safeer-token" to z5)))?.koda)
    // TLS pot (ne prek spletnih vrat) ostane dolgozivi zeton
    val (id2, s2) = u.ustvariPridruzitev()
    val tls = u.odgovori(zahteva("POST", "/cast/pair/qr/join", """{"qr_id":"$id2","secret":"$s2","device_id":"fon-2","name":"Telefon"}"""))
    val z2 = polje(tls?.telo.orEmpty(), "token")
    cas += HubUsmerjevalnik.SPLETNI_ZETON_VELJA_MS * 4
    preveri("zeton prek TLS poti ne poteče", u.napravaZeZetona(z2) == "fon-2")
}

private fun preizkusPridruzitve() {
    println("- pridruzitev s QR kodo sredisca")
    val u = usmerjevalnik(LazniPomnilnik())
    var pridruzen = ""
    u.naPridruzitev = { id, _ -> pridruzen = id }
    val (id, skrivnost) = u.ustvariPridruzitev()
    fun pridruzi(telo: String, od: String = "192.168.0.50") = u.odgovori(zahteva("POST", "/cast/pair/qr/join", telo, od))
    preveriEnako("z interneta je 403", 403,
        pridruzi("""{"qr_id":"$id","secret":"$skrivnost","device_id":"fon-nov","name":"Telefon"}""", "203.0.113.5")?.koda)
    preveriEnako("brez device_id je 400", 400, pridruzi("""{"qr_id":"$id","secret":"$skrivnost"}""")?.koda)
    preveriEnako("napacna skrivnost je 404", 404, pridruzi("""{"qr_id":"$id","secret":"ugibam","device_id":"fon-nov"}""")?.koda)
    preveri("po zgresku se ni seznanjen", u.seznanjeneNaprave().none { it.deviceId == "fon-nov" })
    val ok = pridruzi("""{"qr_id":"$id","secret":"$skrivnost","device_id":"fon-nov","name":"Telefon"}""")
    val zeton = polje(ok?.telo.orEmpty(), "token")
    preveri("telefon dobi zeton", ok?.koda == 200 && zeton.startsWith("saf_tv_") && u.napravaZeZetona(zeton) == "fon-nov")
    preveriEnako("odtis sredisca je v odgovoru", u.lastniOdtis, polje(ok?.telo.orEmpty(), "fp"))
    preveriEnako("sredisce izve, kdo se je pridruzil", "fon-nov", pridruzen)
    preveriEnako("koda velja samo enkrat", 404,
        pridruzi("""{"qr_id":"$id","secret":"$skrivnost","device_id":"fon-drug","name":"Drug"}""")?.koda)
    val (id2, s2) = u.ustvariPridruzitev()
    var zadnja = 0
    repeat(HubUsmerjevalnik.NAJVEC_POSKUSOV) { zadnja = pridruzi("""{"qr_id":"$id2","secret":"ugib-$it","device_id":"fon-x"}""")?.koda ?: 0 }
    preveriEnako("ugibanje je omejeno", 429, zadnja)
    preveriEnako("po padcu prava skrivnost ne gre", 404, pridruzi("""{"qr_id":"$id2","secret":"$s2","device_id":"fon-x"}""")?.koda)
    val (id3, s3) = u.ustvariPridruzitev()
    cas += HubUsmerjevalnik.PIN_VELJA_MS + 1000
    preveriEnako("po poteku koda ne velja", 404, pridruzi("""{"qr_id":"$id3","secret":"$s3","device_id":"fon-y"}""")?.koda)
    val (id4, s4) = u.ustvariPridruzitev()
    u.prekliciPridruzitev(id4)
    preveriEnako("preklicana koda ne velja", 404, pridruzi("""{"qr_id":"$id4","secret":"$s4","device_id":"fon-z"}""")?.koda)
}

private fun preizkusVabilaInOdhoda() {
    println("- vabilo nove naprave in odhod naprave")
    val u = usmerjevalnik(LazniPomnilnik())
    u.lastniOdtis = "ABCDEF0123"
    val hub = parKljucev()
    val kljucPc = parKljucev()
    val pcId = KrogZaupanja.idIzKljuca(b64(kljucPc.public.encoded))
    u.vpisiLastniKljuc("tv-hub", "Dnevna soba", b64(hub.public.encoded), "tv")
    val pc = u.zagotoviLastniZeton("$pcId-control", "Racunalnik")
    fun post(pot: String, telo: String, zeton: String? = pc, od: String = "192.168.0.50") =
        u.odgovori(zahteva("POST", pot, telo, od, glave = if (zeton != null) mapOf("x-safeer-token" to zeton) else emptyMap()))

    preveriEnako("vabilo brez zetona je 401", 401, post("/cast/pair/qr/invite", "{}", null)?.koda)
    preveriEnako("vabilo z interneta je 403", 403, post("/cast/pair/qr/invite", "{}", od = "203.0.113.5")?.koda)
    val v = post("/cast/pair/qr/invite", "{}")
    preveriEnako("seznanjena naprava dobi vabilo", 200, v?.koda)
    val qr = polje(v?.telo.orEmpty(), "qr_id"); val sk = polje(v?.telo.orEmpty(), "secret")
    preveriEnako("vabilo nosi odtis sredisca", "ABCDEF0123", polje(v?.telo.orEmpty(), "fp"))
    preveri("vabilo caka", post("/cast/pair/qr/invite/status", """{"qr_id":"$qr"}""")?.telo.orEmpty().contains("\"pending\":true"))
    val j = post("/cast/pair/qr/join", """{"qr_id":"$qr","secret":"$sk","device_id":"fon-novi","name":"Novi telefon"}""", null)
    preveriEnako("telefon se pridruzi z vabilom", 200, j?.koda)
    val st = post("/cast/pair/qr/invite/status", """{"qr_id":"$qr"}""")?.telo.orEmpty()
    preveri("racunalnik izve, da se je pridruzil", st.contains("\"joined\":true") && polje(st, "name") == "Novi telefon")
    preveriEnako("vabilo velja enkrat", 404, post("/cast/pair/qr/join", """{"qr_id":"$qr","secret":"$sk","device_id":"fon-x"}""", null)?.koda)
    val v2 = post("/cast/pair/qr/invite", "{}")
    val qr2 = polje(v2?.telo.orEmpty(), "qr_id")
    post("/cast/pair/qr/invite/cancel", """{"qr_id":"$qr2"}""")
    preveriEnako("preklicano vabilo ne velja", 404,
        post("/cast/pair/qr/join", """{"qr_id":"$qr2","secret":"${polje(v2?.telo.orEmpty(), "secret")}","device_id":"fon-y"}""", null)?.koda)

    // Odhod: racunalnik z dvema id-jema (Control in brskalnik, isti kljuc) zapusti Link; telefon ostane.
    preveriEnako("vpis racunalnika v krog", 200, post("/cast/trust/enroll", """{"pubkey":"${b64(kljucPc.public.encoded)}"}""")?.koda)
    val brsk = u.zagotoviLastniZeton(pcId, "Brskalnik")
    post("/cast/trust/enroll", """{"pubkey":"${b64(kljucPc.public.encoded)}"}""", brsk)
    val zTel = polje(j?.telo.orEmpty(), "token")
    preveriEnako("odhod brez zetona je 401", 401, post("/cast/devices/leave", "{}", null)?.koda)
    val o = post("/cast/devices/leave", "{}")
    preveriEnako("odhod uspe", 200, o?.koda)
    preveri("odsla sta oba id-ja racunalnika (${o?.telo})", Regex("\"count\":2(\\.0)?[,}]").containsMatchIn(o?.telo.orEmpty()))
    preveri("zeton racunalnika ne velja vec", u.napravaZeZetona(pc) == null && u.napravaZeZetona(brsk) == null)
    preveri("racunalnik ni vec v krogu", u.krog.clan("$pcId-control") == null && u.krog.clan(pcId) == null)
    preveri("telefon in sredisce ostaneta", u.napravaZeZetona(zTel) == "fon-novi" && u.krog.clan("tv-hub") != null)
    preveriEnako("izziv za odslo napravo je 401", 401,
        u.odgovori(zahteva("POST", "/cast/auth/challenge", """{"device_id":"$pcId-control"}"""))?.koda)
}

/** Pregled 27. 12. 2026: odstranitve, ki je sredisce ne pozna, ponoven vpis ne razveljavi; kode za umaknjeno napravo clan ne vidi. */
private fun preizkusPonovnegaVpisa() {
    println("- ponoven vpis in koda za umaknjeno napravo")
    val hub = parKljucev(); val clan = parKljucev(); val n = parKljucev()
    val hubKljuc = b64(hub.public.encoded); val clanKljuc = b64(clan.public.encoded); val nKljuc = b64(n.public.encoded)
    val hubId = KrogZaupanja.idIzKljuca(hubKljuc); val clanId = KrogZaupanja.idIzKljuca(clanKljuc); val nId = KrogZaupanja.idIzKljuca(nKljuc)
    val u = usmerjevalnik(LazniPomnilnik()); u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    u.krog.lastniKljuc = hubKljuc; u.krog.podpisnik = { podpisi(hub, it) }
    u.krog.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, hubId)); u.krog.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "linux", 1.0, hubId))
    u.vpisiZeton("saf_tv_m", HubUsmerjevalnik.SeznanjenaNaprava(clanId, "M", 1.0)); u.vpisiZeton("saf_tv_n", HubUsmerjevalnik.SeznanjenaNaprava(nId, "N", 1.0)); u.shraniZetone()

    // Odstranjena drugje, sredisce pa umika ne pozna: vpis s starim zetonom ne sme narediti novejsega vnosa, ki bi umik razveljavil.
    fun vpis(zeton: String) = u.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"$nKljuc"}""", glave = mapOf("x-safeer-token" to zeton)))?.koda
    preveri("ponoven vpis s starim zetonom casa vnosa ne pomladi", vpis("saf_tv_n") == 200 && u.krog.clan(nId)!!.dodano < 2.0)
    // Zetona, ki ju naprava dobi sama zase, nista nova seznanitev: ne lastno povabilo ne sorodni program (tudi ko je vnos starejsi od zetona).
    val lastno = u.izdajZeton(nId, nId, "N")!!
    preveri("lastno povabilo vnosa ne pomladi", vpis(lastno) == 200 && u.krog.clan(nId)!!.dodano == 1.0)
    u.izdajZeton(nId, "$nId-os", "N", sorodnikOd = nId)!!.let { z -> repeat(2) { preveri("sorodnik $it", vpis(z) == 200 && u.krog.clan("$nId-os")!!.dodano == 1.0) } }
    u.ustvariPridruzitev(nId).let { p -> preveri("lastno povabilo s kljucem vnosa ne pomladi", u.pridruzi(p.id, p.skrivnost, nId, "N", nKljuc).first != null && u.krog.clan(nId)!!.dodano == 1.0) }
    // Zeton, shranjen pred to razlicico (brez oznake), clanice ne pomladi.
    val ss = LazniPomnilnik(); usmerjevalnik(ss).let { s -> s.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv"); s.krog.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "linux", 1.0, hubId))
        s.vpisiZeton("saf_tv_star", HubUsmerjevalnik.SeznanjenaNaprava(nId, "N", 500.0, jedro = nId)); s.shraniZetone() }
    ss.pisi("cast_naprave", ss.beri("cast_naprave")!!.replace(Regex(",\"lastna\":(true|false)"), ""))
    preveri("zeton je brez oznake", "lastna" !in ss.beri("cast_naprave")!!)
    val st = usmerjevalnik(ss); st.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    preveri("star zeton clanice ne pomladi", st.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"$nKljuc"}""", glave = mapOf("x-safeer-token" to "saf_tv_star")))?.koda == 200 && st.krog.clan(nId)!!.dodano == 1.0)
    // Umik, ki pride med vpisom clana, obvelja.
    val m = usmerjevalnik(LazniPomnilnik()); m.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv"); m.krog.lastniKljuc = hubKljuc; m.krog.podpisnik = { podpisi(hub, it) }
    m.krog.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "linux", 1.0, hubId)); val zeClan = m.krog.clan(nId)!!
    m.krog.umakni(nId, hubId)
    preveri("umik med vpisom obvelja", !m.vpisiVKrog(nId, nKljuc, "N", "linux", false, zeClan) && !m.vpisiVKrog("$nId-os", nKljuc, "N", "linux", false, zeClan) && !m.krog.jeClan(nId) && !m.krog.jeClan("$nId-os"))
    // Enako, ce je umik nepotrjenemu vnosu ob tem znizal cas (izbrala si ga je lahko naprava sama).
    for (id in listOf(nId, "$nId-os")) {
        val b = usmerjevalnik(LazniPomnilnik()); b.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv"); b.krog.lastniKljuc = hubKljuc; b.krog.podpisnik = { podpisi(hub, it) }
        b.krog.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, hubId)); b.krog.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "linux", KrogZaupanja.zdaj() + 200.0, ""))
        val prebran = b.krog.clan(nId)!!; val ob = JsonLahki.stevilo(KrogZaupanja.zdaj())
        b.krog.zdruzi("""{"v":1,"clani":{},"umiki":{"$nId":{"umaknjeno":$ob,"umaknil":"$clanId","podpis":"${podpisi(clan, KrogZaupanja.podatkiUmika(nId, ob.toDouble(), clanId))}"}}}""", varujUmike = true, porok = { it == clanId })
        preveri("nepotrjena naprava je umaknjena", !b.krog.jeClan(nId))
        preveri("vpis s prej prebranim casom umika ne razveljavi ($id)", !b.vpisiVKrog(id, nKljuc, "N", "linux", false, prebran) && !b.krog.jeClan(nId) && !b.krog.jeClan("$nId-os"))
    }
    // Umik med izdajo zetona in prvim vpisom ter med podpisom izziva in vpisom drugega id-ja.
    val z = usmerjevalnik(LazniPomnilnik()); z.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv"); z.krog.lastniKljuc = hubKljuc; z.krog.podpisnik = { podpisi(hub, it) }
    fun umakniN(k: KrogZaupanja) = JsonLahki.stevilo(KrogZaupanja.zdaj()).let { ob ->
        k.zdruzi("""{"v":1,"clani":{},"umiki":{"$nId":{"umaknjeno":$ob,"umaknil":"$clanId","podpis":"${podpisi(clan, KrogZaupanja.podatkiUmika(nId, ob.toDouble(), clanId))}"}}}""", varujUmike = true, porok = { it == clanId }) }
    z.krog.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, hubId))
    z.vpisiZeton("saf_tv_nov", HubUsmerjevalnik.SeznanjenaNaprava(nId, "N", KrogZaupanja.zdaj(), jedro = nId))
    val svez = z.zetonSeznanitve("saf_tv_nov")!!
    umakniN(z.krog)
    preveri("odstranitev po izdaji zetona velja", !z.vpisiVKrog(nId, nKljuc, "N", "linux", false, null, svez) && !z.krog.jeClan(nId))
    for (koncnica in listOf("-os", "star")) {
        val v = usmerjevalnik(LazniPomnilnik()); v.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv"); v.krog.lastniKljuc = hubKljuc; v.krog.podpisnik = { podpisi(hub, it) }
        v.krog.dodaj(KrogZaupanja.Clan(clanId, clanKljuc, "M", "phone", 1.0, hubId)); v.krog.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "linux", 1.0, hubId))
        val prebran = v.krog.clan(nId)!!; val novId = if (koncnica == "star") "star-n" else nId + koncnica
        preveri("vzdevek clanice uspe ($koncnica)", v.vpisiVzdevek("$novId-1".takeIf { koncnica == "-os" } ?: "star-1", "N", "linux", prebran, 0))
        umakniN(v.krog)
        preveri("vzdevek po umiku naprave ne vrne ($koncnica)", !v.vpisiVzdevek(novId, "N", "linux", prebran, v.krog.stUmikov(novId)) && !v.krog.jeClan(novId) && !v.krog.jeClan(nId))
    }
    // Umaknjen je samo star id naprave, ki sicer ostane clanica.
    val si = usmerjevalnik(LazniPomnilnik()); si.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    si.krog.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "linux", 1.0, hubId)); val pred = si.krog.stUmikov("star-n")
    preveri("star id clanice je vpisan", si.vpisiVzdevek("star-n", "N", "linux", si.krog.clan(nId)!!, pred))
    si.krog.umakni("star-n", hubId); Thread.sleep(5)       // poznejsi cas vpisa sam umika ne bi ustavil
    preveri("umik samo starega id-ja med vpisom obvelja", si.krog.jeClan(nId) && !si.vpisiVzdevek("star-n", "N", "linux", si.krog.clan(nId)!!, pred) && !si.krog.jeClan("star-n"))
    // Sorodnik clanice, ki je nismo dodali mi, nasega podpisa ne dobi: drugje bi veljal za vrnitev s polnim dostopom.
    val w = usmerjevalnik(LazniPomnilnik()); w.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv"); w.krog.lastniKljuc = hubKljuc; w.krog.podpisnik = { podpisi(hub, it) }
    w.krog.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "linux", 1.0, clanId))
    preveri("sorodnik tujega vnosa je brez nasega podpisa", w.vpisiVKrog("$nId-os", nKljuc, "N", "linux", false, w.krog.clan(nId)) && w.krog.clan("$nId-os")!!.let { it.podpis.isBlank() && it.dodano == 1.0 })
    u.vpisiZeton("saf_tv_n2", HubUsmerjevalnik.SeznanjenaNaprava(nId, "N", KrogZaupanja.zdaj() - 1.0)); u.shraniZetone()
    preveri("vpis po novi seznanitvi ga", vpis("saf_tv_n2") == 200 && u.krog.clan(nId)!!.dodano > 1.0e9)

    u.krog.umakni(nId, hubId, KrogZaupanja.zdaj())
    for (id in listOf(nId, "$nId-os")) preveri("kode z zaslona za umaknjeno napravo clan brez polnega dostopa ne vidi ($id)", u.jePorok(clanId) && !u.smeVidetiKodo(clanId, id))
    for (id in listOf(nId, "$nId-os")) {
        preveri("seznanjen clan brez polnega dostopa zetona ne da ($id)", !u.smeDatiZeton(clanId, id))
        val p = u.ustvariPridruzitev(clanId)
        preveri("njegovo povabilo umaknjene naprave ne vrne ($id)", u.pridruzi(p.id, p.skrivnost, id, "N", nKljuc).second == "id_zaseden" && !u.krog.jeClan(id))
    }
    u.sosedJamci = { it == clanId }
    preveri("s polnim dostopom jo vidi", u.smeVidetiKodo(clanId, nId))
    val p = u.ustvariPridruzitev(clanId)
    preveri("s polnim dostopom jo povabi nazaj", u.pridruzi(p.id, p.skrivnost, nId, "N", nKljuc).first != null && u.krog.jeClan(nId))

    // Odstranitev s casom iz daljne prihodnosti: vpis ne sme javiti uspeha, ce naprava ni clan.
    val ob = JsonLahki.stevilo(KrogZaupanja.zdaj() + 10 * 86400.0)
    u.krog.zdruzi("""{"v":1,"clani":{},"umiki":{"$nId":{"umaknjeno":$ob,"umaknil":"$clanId","podpis":"${podpisi(clan, KrogZaupanja.podatkiUmika(nId, ob.toDouble(), clanId))}"}}}""", varujUmike = true, porok = { it == clanId })
    preveri("vpis pod poznejso odstranitvijo ne uspe", !u.vpisiVKrog(nId, nKljuc, "N", "linux", false) && !u.krog.jeClan(nId))

    // Nepodpisan vnos dobi ob vpisu podpis, cas pa ostane skoraj enak.
    val v = usmerjevalnik(LazniPomnilnik()); v.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    v.krog.dodaj(KrogZaupanja.Clan(nId, nKljuc, "N", "linux", 1.0, hubId))
    preveri("vnos je nepodpisan", v.krog.clan(nId)!!.podpis.isBlank())
    v.krog.lastniKljuc = hubKljuc; v.krog.podpisnik = { podpisi(hub, it) }
    v.vpisiZeton("saf_tv_n3", HubUsmerjevalnik.SeznanjenaNaprava(nId, "N", 1.0)); v.shraniZetone()
    v.odgovori(zahteva("POST", "/cast/trust/enroll", """{"pubkey":"$nKljuc"}""", glave = mapOf("x-safeer-token" to "saf_tv_n3")))
    preveri("nepodpisan vnos ob vpisu ostane, kot je", v.krog.clan(nId)!!.let { it.podpis.isBlank() && it.dodano == 1.0 })
}

/** Naprava z uro dalec v prihodnosti odide, umik pa podpise sredisce s svojim casom: sicer je ne bi mogli vec vrniti. */
private fun preizkusOdhodaIzPrihodnosti() {
    val hub = parKljucev(); val pc = parKljucev(); val hubKljuc = b64(hub.public.encoded); val pcKljuc = b64(pc.public.encoded)
    val hubId = KrogZaupanja.idIzKljuca(hubKljuc); val pcId = KrogZaupanja.idIzKljuca(pcKljuc)
    val u = usmerjevalnik(LazniPomnilnik()); u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    u.krog.lastniKljuc = hubKljuc; u.krog.podpisnik = { podpisi(hub, it) }
    u.krog.dodaj(KrogZaupanja.Clan(pcId, pcKljuc, "PC", "linux", 1.0, hubId))
    for (naprej in listOf(3600.0, 10 * 86400.0)) {
    val ob = JsonLahki.stevilo(KrogZaupanja.zdaj() + naprej)
    val telo = """{"umiki":{"$pcId":{"umaknjeno":$ob,"umaknil":"$pcId","podpis":"${podpisi(pc, KrogZaupanja.podatkiUmika(pcId, ob.toDouble(), pcId))}"}}}"""
    val o = u.odgovori(zahteva("POST", "/cast/devices/leave", telo, "192.168.0.50", glave = mapOf("x-safeer-token" to u.zagotoviLastniZeton(pcId, "PC"))))
    preveri("odhod z uro v prihodnosti uspe, umik ima cas sredisca", o?.koda == 200 && !u.krog.jeClan(pcId) && ob !in u.krog.json())
    u.krog.dodaj(KrogZaupanja.Clan(pcId, pcKljuc, "PC", "linux", KrogZaupanja.zdaj() + 1.0, hubId))
    preveri("napravo je mogoce znova seznaniti ($naprej)", u.krog.jeClan(pcId))
    }
}

/** »Pozabi to napravo«: naprava pozabi krog, zapoznela sporocila ga ne vrnejo, po novi seznanitvi pa spet velja (lastnik 12. 10. 2026). */
private fun preizkusPozabiNapravo() {
    println("- pozabi to napravo")
    val jaz = parKljucev(); val tv = parKljucev(); val jazKljuc = b64(jaz.public.encoded); val tvKljuc = b64(tv.public.encoded)
    val jazId = KrogZaupanja.idIzKljuca(jazKljuc); val tvId = KrogZaupanja.idIzKljuca(tvKljuc)
    val shramba = LazniPomnilnik()
    fun nov() = KrogZaupanja(shramba).also { it.lastniKljuc = jazKljuc; it.podpisnik = { b -> podpisi(jaz, b) } }
    val sredisce = KrogZaupanja().also { it.lastniKljuc = tvKljuc; it.podpisnik = { b -> podpisi(tv, b) } }
    for (c in listOf(KrogZaupanja.Clan(tvId, tvKljuc, "Dnevna soba", "tv", 1.0, tvId), KrogZaupanja.Clan(jazId, jazKljuc, "Tel", "phone", 1.0, tvId))) sredisce.dodaj(c)
    val k = nov(); var odvzeti = emptySet<String>(); k.obUmiku = { odvzeti = it }
    val prej = k.oznakaOdjave
    k.zdruzi(sredisce.json(), varujUmike = true, oznaka = prej); k.zabeleziStik(listOf(tvId))
    preveri("pred odjavo naprava pozna sredisce", k.jeClan(tvId))
    val odhod = k.umikiOdhoda()
    k.pozabi()
    preveri("po odjavi naprava ne pozna nikogar", k.clani().isEmpty() && k.clanZaId(tvId) == null)
    preveri("po odjavi v shrambi ni ne id-ja, ne kljuca, ne imena druge naprave", shramba.vsebina.values.none { tvId in it || tvKljuc in it || "Dnevna soba" in it })
    preveri("odvzamejo se dovoljenja vseh naprav", tvId in odvzeti)
    k.zdruzi(sredisce.json(), varujUmike = true, oznaka = prej)
    k.sprejmiPredlog(sredisce.json(), prej) { true }
    preveri("zapoznel krog s povezave pred odjavo ne velja", k.clani().isEmpty())
    val zagon = nov()
    preveri("odjava prezivi ponovni zagon", zagon.clani().isEmpty() && zagon.oznakaOdjave == k.oznakaOdjave && k.oznakaOdjave != prej)
    sredisce.zdruzi("""{"v":1,"clani":{},"umiki":$odhod}""", preveriPodpise = true)
    preveri("sredisce odhod sprejme, ni pa odstranitev", !sredisce.jeClan(jazId) && !sredisce.jeOdstranjena(jazId))
    sredisce.dodaj(KrogZaupanja.Clan(jazId, jazKljuc, "Tel", "phone", KrogZaupanja.zdaj() + 1.0, tvId))
    k.zdruzi(sredisce.json(), varujUmike = true, oznaka = k.oznakaOdjave)
    preveri("nova seznanitev napravo spet poveze", k.jeClan(tvId) && k.jeClan(jazId) && sredisce.jeClan(jazId))
}

/** Odhod velja na drugih napravah s podpisom naprave, ki odhaja; sredisce tam nima nujno polnega dostopa (lastnik 27. 12. 2026). */
private fun preizkusPodpisanegaOdhoda() {
    println("- odhod s podpisom naprave")
    val hub = parKljucev(); val pc = parKljucev(); val tel = parKljucev()
    val hubKljuc = b64(hub.public.encoded); val pcKljuc = b64(pc.public.encoded); val telKljuc = b64(tel.public.encoded)
    val hubId = KrogZaupanja.idIzKljuca(hubKljuc); val pcId = KrogZaupanja.idIzKljuca(pcKljuc); val telId = KrogZaupanja.idIzKljuca(telKljuc)
    val clani = listOf(KrogZaupanja.Clan(hubId, hubKljuc, "TV", "tv", 1.0, hubId), KrogZaupanja.Clan(pcId, pcKljuc, "PC", "linux", 1.0, hubId),
        KrogZaupanja.Clan("$pcId-os", pcKljuc, "PC", "linux", 1.0, hubId), KrogZaupanja.Clan(telId, telKljuc, "Tel", "phone", 1.0, hubId))
    for (podpisan in listOf(true, false)) {
        val u = usmerjevalnik(LazniPomnilnik()); u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
        u.krog.lastniKljuc = hubKljuc; u.krog.podpisnik = { podpisi(hub, it) }
        val sosed = KrogZaupanja(); val odhaja = KrogZaupanja().also { it.lastniKljuc = pcKljuc; it.podpisnik = { b -> podpisi(pc, b) } }
        for (c in clani) { u.krog.dodaj(c); sosed.dodaj(c); odhaja.dodaj(c) }
        val zeton = u.zagotoviLastniZeton(pcId, "PC")
        // Zraven podtakne umik telefona, podpisan s svojim kljucem.
        val tuj = """"$telId":{"umaknjeno":500,"umaknil":"$pcId","podpis":"${podpisi(pc, KrogZaupanja.podatkiUmika(telId, 500.0, pcId))}"}"""
        val telo = if (podpisan) """{"umiki":${odhaja.umikiOdhoda().dropLast(1)},$tuj}}""" else ""
        val o = u.odgovori(zahteva("POST", "/cast/devices/leave", telo, "192.168.0.50", glave = mapOf("x-safeer-token" to zeton)))
        preveriEnako("odhod uspe (podpisan $podpisan)", 200, o?.koda)
        preveri("odideta oba id-ja, telefon ostane (podpisan $podpisan)", !u.krog.jeClan(pcId) && !u.krog.jeClan("$pcId-os") && u.krog.jeClan(telId) && !u.jeVeljavenZeton(zeton))
        sosed.zdruzi(u.krog.json(), preveriPodpise = true)
        preveri("drugje brez zaupanja sredisca velja samo podpisan odhod (podpisan $podpisan)", sosed.jeClan(pcId) != podpisan && sosed.jeClan("$pcId-os") != podpisan && sosed.jeClan(telId))
        sosed.zdruzi(u.krog.json(), preveriPodpise = true, porok = { it == hubId })
        preveri("sredisce s polnim dostopom napravo odstrani (podpisan $podpisan)", !sosed.jeClan(pcId) && !sosed.jeClan("$pcId-os"))
        preveri("odjava ni odstranitev (podpisan $podpisan)", !u.krog.jeOdstranjena(pcId) && !u.krog.jeOdstranjena("$pcId-os"))
        if (podpisan) preveri("podpisan odhod tudi na tretji napravi ni odstranitev", !sosed.jeOdstranjena(pcId) && !sosed.jeOdstranjena("$pcId-os"))
    }
    // Sredisce pozna se en id naprave, ki ga ona sama ne: podpise ga samo, naprava pa zato ni odstranjena.
    val shramba = LazniPomnilnik(); val u = usmerjevalnik(shramba); u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    u.krog.lastniKljuc = hubKljuc; u.krog.podpisnik = { podpisi(hub, it) }
    val odhaja = KrogZaupanja().also { it.lastniKljuc = pcKljuc; it.podpisnik = { b -> podpisi(pc, b) } }
    for (c in clani) { u.krog.dodaj(c); if (c.id != "$pcId-os") odhaja.dodaj(c) }
    u.krog.dodaj(KrogZaupanja.Clan("pc-stari", pcKljuc, "PC", "linux", 1.0, hubId))
    u.odidi(pcId, JsonLahki.objekt(odhaja.umikiOdhoda()))
    for ((kdaj, k) in listOf("takoj" to u.krog, "po zagonu" to usmerjevalnik(shramba).krog)) for (id in listOf(pcId, "$pcId-os", "pc-stari"))
        preveri("odjava z nepopolnim seznamom ni odstranitev ($kdaj, $id)", !k.jeClan(id) && k.jeUmaknjen(id) && !k.jeOdstranjena(id))
    // Tretja naprava, ki srediscu priznava poln dostop: odhod ostane odhod, tudi za id-je, ki jih naprava, ki odhaja, ne pozna.
    val tretja = KrogZaupanja(); for (c in clani) tretja.dodaj(c)
    tretja.dodaj(KrogZaupanja.Clan("pc-stari", pcKljuc, "PC", "linux", 1.0, hubId))
    tretja.zdruzi(u.krog.json(), preveriPodpise = true, porok = { it == hubId })
    for (id in listOf(pcId, "$pcId-os", "pc-stari")) {
        preveri("nepopoln odhod: naprava na tretji napravi ni vec clanica ($id)", !tretja.jeClan(id))
        preveri("nepopoln odhod na tretji napravi ni odstranitev ($id)", !tretja.jeOdstranjena(id))
    }
}

/** Gumb »Odstrani« na srediscu: naprava gre iz kroga, ne samo ob zeton (preverba opomb 27. 12. 2026). */
private fun preizkusOdstraniNapravo() {
    println("- Odstrani na srediscu: odstranitev iz kroga")
    fun par() = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val hub = par(); val pc = par(); val tel = par()
    val hubKljuc = b64(hub.public.encoded); val pcKljuc = b64(pc.public.encoded); val telKljuc = b64(tel.public.encoded)
    val hubId = KrogZaupanja.idIzKljuca(hubKljuc); val pcId = KrogZaupanja.idIzKljuca(pcKljuc); val telId = KrogZaupanja.idIzKljuca(telKljuc)
    val clani = listOf(KrogZaupanja.Clan(hubId, hubKljuc, "TV", "tv", 1.0, hubId), KrogZaupanja.Clan(pcId, pcKljuc, "PC", "linux", 1.0, hubId),
        KrogZaupanja.Clan("$pcId-os", pcKljuc, "PC", "linux", 1.0, hubId), KrogZaupanja.Clan(telId, telKljuc, "Tel", "phone", 1.0, hubId))
    val u = usmerjevalnik(LazniPomnilnik()); u.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    u.krog.lastniKljuc = hubKljuc; u.krog.podpisnik = { podpisi(hub, it) }
    val zaupa = KrogZaupanja(); val nezaupa = KrogZaupanja()
    for (c in clani) { u.krog.dodaj(c); zaupa.dodaj(c); nezaupa.dodaj(c) }
    val zeton = u.zagotoviLastniZeton(pcId, "PC")
    u.odstraniNapravo(pcId)
    preveri("zeton ne velja vec", !u.jeVeljavenZeton(zeton))
    preveri("odstranjena oba id-ja, telefon in sredisce ostaneta", !u.krog.jeClan(pcId) && !u.krog.jeClan("$pcId-os") && u.krog.jeClan(telId) && u.krog.jeClan(hubId))
    preveri("to je odstranitev, ne odhod", u.krog.jeOdstranjena(pcId) && u.krog.jeOdstranjena("$pcId-os"))
    zaupa.zdruzi(u.krog.json(), preveriPodpise = true, porok = { it == hubId })
    nezaupa.zdruzi(u.krog.json(), preveriPodpise = true)
    preveri("kjer ima sredisce poln dostop, jo odstranijo", !zaupa.jeClan(pcId) && !zaupa.jeClan("$pcId-os") && zaupa.jeClan(telId))
    preveri("kjer ga nima, ostane", nezaupa.jeClan(pcId))
    u.odstraniNapravo(hubId)
    preveri("sredisce samega sebe ne odstrani", u.krog.jeClan(hubId))
    // Varnostni pregled 27. 12. 2026: povezava, odprta pred odstranitvijo, se po njej ne prijavi.
    u.obdelaj(Lazni("192.168.0.51"), registracija(pcId, "receiver"))
    preveri("odstranjena naprava se ne prijavi vec", !u.povezaniPrejemniki().contains(pcId))
    // Odstranitev, ki pride z druge naprave s polnim dostopom: star zeton ostane zapisan, a ne velja vec.
    val w = usmerjevalnik(LazniPomnilnik()); w.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    w.krog.lastniKljuc = hubKljuc; w.krog.podpisnik = { podpisi(hub, it) }
    val drugi = KrogZaupanja().also { it.lastniKljuc = telKljuc; it.podpisnik = { b -> podpisi(tel, b) } }
    for (c in clani) { w.krog.dodaj(c); drugi.dodaj(c) }
    val star = w.zagotoviLastniZeton(pcId, "PC"); w.veziZeton(pcId, pcKljuc)
    drugi.umakni(pcId, telId)
    w.krog.zdruzi(drugi.json(), preveriPodpise = true, porok = { it == telId })
    preveri("odstranitev z druge naprave: clana ni in zeton ne velja", !w.krog.jeClan(pcId) && !w.jeVeljavenZeton(star))
    w.obdelaj(Lazni("192.168.0.52"), registracija(pcId, "receiver"))
    preveri("po odstranitvi z druge naprave se ne prijavi", !w.povezaniPrejemniki().contains(pcId))
    // Sorodni program same naprave s srediscem: odvzame se mu zeton, sredisce ostane v krogu.
    val doma = w.zagotoviLastniZeton("$hubId-control", "Control")
    val domaSeja = w.izdajSejo("$hubId-control")
    fun vstopnica() = w.odgovori(zahteva("POST", "/cast/ticket", "", "192.168.0.50", glave = mapOf("x-safeer-token" to domaSeja)))?.koda
    preveriEnako("seja programa pred odvzemom velja", 200, vstopnica())
    w.odstraniNapravo("$hubId-control")
    preveriEnako("po odvzemu seja programa ne velja", 401, vstopnica())
    preveri("lastnemu programu vzame zeton, sredisce ostane", !w.jeVeljavenZeton(doma) && w.krog.jeClan(hubId))
    // Naprava samo z zetonom (ni v krogu): povezava, odprta pred odstranitvijo, se po njej ne prijavi.
    w.zagotoviLastniZeton("fon-zeton", "Fon")
    val odprta = w.izdajVstopnico("fon-zeton"); preveri("vstopnica porabljena", w.porabiVstopnico(odprta))
    w.odstraniNapravo("fon-zeton")
    w.obdelaj(Lazni("192.168.0.53", odprta), registracija("fon-zeton", "receiver"))
    preveri("naprava samo z zetonom se po odstranitvi ne prijavi", !w.povezaniPrejemniki().contains("fon-zeton"))
    // Sorodni program (star id, zeton pod kljucem naprave): Odstrani na njegovem vnosu odstrani celo napravo.
    val v = usmerjevalnik(LazniPomnilnik()); v.vpisiLastniKljuc(hubId, "TV", hubKljuc, "tv")
    v.krog.lastniKljuc = hubKljuc; v.krog.podpisnik = { podpisi(hub, it) }
    for (c in clani) v.krog.dodaj(c)
    val pcZeton = v.zagotoviLastniZeton(pcId, "PC"); v.veziZeton(pcId, pcKljuc)
    val o = v.odgovori(zahteva("POST", "/cast/pair/sibling", """{"device_id":"$pcId-control","name":"S"}""", "192.168.0.50", glave = mapOf("x-safeer-token" to pcZeton)))
    preveriEnako("sorodnik dobi zeton za preizkus", 200, o?.koda)
    v.odstraniNapravo("$pcId-control")
    preveri("odstrani sorodnika odstrani celo napravo", !v.krog.jeClan(pcId) && !v.jeVeljavenZeton(pcZeton) && v.krog.jeClan(telId))
}

private fun preizkusDvojnePovezave() {
    println("- nova povezava iste naprave zamenja staro")
    val u = usmerjevalnik(LazniPomnilnik())
    val stara = Lazni("192.168.0.70")
    u.obdelaj(stara, registracija("pc-1", "sender"))
    val nova = Lazni("192.168.0.70")
    u.obdelaj(nova, registracija("pc-1", "sender"))
    preveri("stara povezava je zaprta", stara.zaprt)
    preveri("nova povezava je prijavljena", u.povezaniPrejemniki().contains("\"id\":\"pc-1\""))
    // Zaprtje stare (njen bralec to javi kasneje) ne sme izbrisati nove.
    u.odklopi(stara)
    preveri("po zaprtju stare naprava ostane prijavljena", u.povezaniPrejemniki().contains("\"id\":\"pc-1\""))
    // Sonda registracije: ukaz sami sebi - prijavljena naprava dobi isti_naprava, osirotela naprava_ni_povezana.
    nova.pocisti()
    u.obdelaj(nova, """{"id":"sonda-1","type":"control.command","target":"pc-1","payload":{"action":"status","params":{}}}""")
    preveriEnako("prijavljena naprava dobi isti_naprava", "isti_naprava", polje(nova.zadnje(), "error_code"))
    u.odklopi(nova)
    stara.pocisti()
    u.obdelaj(stara, """{"id":"sonda-2","type":"control.command","target":"pc-1","payload":{"action":"status","params":{}}}""")
    preveriEnako("osirotela povezava dobi naprava_ni_povezana", "naprava_ni_povezana", polje(stara.zadnje(), "error_code"))
}

// ------------------------------------------------------------ identiteta naprave = kljuc

private fun preizkusIdentitete() {
    println()
    println("Identiteta naprave (kljuc)")
    val u = usmerjevalnik()
    val pc = parKljucev()
    val k = b64(pc.public.encoded)
    val jedro = KrogZaupanja.idIzKljuca(k)
    u.krog.dodaj(KrogZaupanja.Clan("pc-x", k, "Safeer (x)", "linux", 1.0, "hub"))
    u.krog.dodaj(KrogZaupanja.Clan("pc-x-control", k, "Safeer Control (x)", "linux", 1.0, "pc-x"))
    preveriEnako("brskalnik ima napravo iz kljuca", jedro, u.napravaIzKljuca("pc-x"))
    preveriEnako("Control na istem racunalniku ima isto napravo", jedro, u.napravaIzKljuca("pc-x-control"))
    preveriEnako("nov id iz kljuca s pripono tudi", jedro, u.napravaIzKljuca("$jedro-control"))
    preveriEnako("naprava brez kljuca v krogu je nima", null, u.napravaIzKljuca("fon-stari"))
    val tel = parKljucev()
    u.krog.dodaj(KrogZaupanja.Clan("fon-1", b64(tel.public.encoded), "Telefon", "phone", 1.0, "hub"))
    preveri("drug kljuc je druga naprava", u.napravaIzKljuca("fon-1") != jedro)

    val a = Lazni(); u.obdelaj(a, registracija("pc-x", "sender"))
    val b = Lazni(); u.obdelaj(b, registracija("pc-x-control", "sender"))
    val c = Lazni(); u.obdelaj(c, registracija("fon-stari", "sender"))
    val seznam = u.povezaniPrejemniki()
    preveriEnako("oba sorodnika v seznamu nosita isto napravo", 2, seznam.split("\"device\":\"$jedro\"").size - 1)
    val stari = JsonLahki.objekt("{\"s\":$seznam}")
    preveri("naprava brez kljuca je v seznamu brez polja device", seznam.contains("\"id\":\"fon-stari\"") &&
        !Regex("\"id\":\"fon-stari\"[^}]*\"device\"").containsMatchIn(seznam) && stari != null)

    u.preimenuj("pc-x-control", "Lastnikov racunalnik")
    preveriEnako("vzdevek velja za celo napravo (brskalnik)", "Lastnikov racunalnik", u.imeNaprave("pc-x"))
    preveriEnako("vzdevek velja za nov id iz kljuca", "Lastnikov racunalnik", u.imeNaprave("$jedro-control"))
    preveri("seznam kaze vzdevek pri obeh", u.povezaniPrejemniki().split("\"name\":\"Lastnikov racunalnik\"").size - 1 == 2)
    preveriEnako("ime je v krogu (za vse hube)", "Lastnikov racunalnik", u.krog.clan("pc-x")?.ime)
    u.preimenuj("pc-x", "Delovni")
    preveriEnako("novo ime zamenja staro za vse id-je", "Delovni", u.imeNaprave("pc-x-control"))
    val drugHub = usmerjevalnik()
    drugHub.krog.zdruzi(u.krog.json())
    preveriEnako("drug hub (po menjavi huba) vidi isto ime", "Delovni", drugHub.imeNaprave("pc-x-control"))
    u.vpisiLastniKljuc("pc-x", "Safeer (x)", k, "linux")
    preveriEnako("ponovni vpis lastnega kljuca ne povozi imena", "Delovni", u.imeNaprave("pc-x"))
    u.preimenuj("pc-x", "")
    preveriEnako("prazno ime odstrani vzdevek naprave", "Naprava pc-x-control", u.imeNaprave("pc-x-control"))
    preveriEnako("telefon ni dobil vzdevka racunalnika", "Telefon", u.imeNaprave("fon-1").let { if (it == "fon-1") "Telefon" else it })

    // Ime, katerega 64. znak je presledek, je shranjeno in to tudi pove.
    u.vpisiZeton("saf_dolgo", HubUsmerjevalnik.SeznanjenaNaprava("dolgo", "D", 1.0))
    val dolgoKljuc = b64(parKljucev().public.encoded)
    u.krog.dodaj(KrogZaupanja.Clan("dolgo", dolgoKljuc, "D", "tv", 1.0, "hub"))
    preveriEnako("dolgo ime s presledkom na meji uspe", null, u.preimenuj("dolgo", "a".repeat(63) + " bcd"))

    // Vzdevek, dan staremu id-ju pred krogom, velja tudi za nov id iz kljuca (prej se je izgubil).
    val shramba = LazniPomnilnik()
    val u2 = usmerjevalnik(shramba)
    u2.vpisiZeton("saf_tv_stari", HubUsmerjevalnik.SeznanjenaNaprava("tv-stari", "TV", 1.0)); u2.shraniZetone()
    u2.preimenuj("tv-stari", "Dnevna soba")
    val tv = parKljucev()
    val k2 = b64(tv.public.encoded)
    u2.krog.dodaj(KrogZaupanja.Clan("tv-stari", k2, "TV", "tv", 1.0, "hub"))
    preveriEnako("stari vzdevek velja za nov id", "Dnevna soba", u2.imeNaprave(KrogZaupanja.idIzKljuca(k2)))
    val u3 = usmerjevalnik(shramba)
    preveriEnako("in prezivi ponovni zagon huba", "Dnevna soba", u3.imeNaprave(KrogZaupanja.idIzKljuca(k2)))
}

// ------------------------------------------------------------ dnevnik brez skrivnosti

private fun preizkusDnevnika() {
    println()
    println("SafeerLog")
    val zapisano = ArrayList<String>()
    val prej = SafeerLog.izhod
    SafeerLog.izhod = { zapisano.add(it) }
    SafeerLog.napaka("Preizkus", "zeton saf_seja_abcdef123456 in {\"token\":\"skrivno123\",\"ticket\":\"t-9\"}",
        IllegalStateException("http://192.168.0.5:8080/#j=q1&s=zelo-skrivno&f=AB"))
    SafeerLog.napaka("Preizkus", "podpis MEUCIQDk3x9yZb0Qf1a2b3c4d5e6f7g8h9i0jKLMNOPQRSTUVWXYZ==")
    // Pregled U7: zeton v poti naslova dodatka (krajsi od 32 znakov) iz sporocila izjeme ne gre v dnevnik.
    SafeerLog.napaka("Preizkus", "dodatek", java.io.FileNotFoundException("https://webtor.io/token/kratek123/stremio/stream/movie/x.json"))
    SafeerLog.izhod = prej
    val vse = zapisano.joinToString("\n")
    preveriEnako("zapisi so trije", 3, zapisano.size)
    preveri("zeton v poti naslova dodatka ni v dnevniku", !vse.contains("kratek123") && vse.contains("/token/***"))
    preveri("sejni zeton ni v dnevniku", !vse.contains("abcdef123456"))
    preveri("token in ticket nista v dnevniku", !vse.contains("skrivno123") && !vse.contains("t-9"))
    preveri("skrivnost iz QR ni v dnevniku", !vse.contains("zelo-skrivno"))
    preveri("dolg podpis ni v dnevniku", !vse.contains("MEUCIQDk3x9"))
    preveri("vrsta napake in oznaka ostaneta", vse.contains("IllegalStateException") && vse.contains("SafeerLink/Preizkus"))
    SafeerLog.izhod = { throw RuntimeException("izhod odpove") }
    SafeerLog.napaka("Preizkus", "ne sme vreci")
    SafeerLog.izhod = prej
    preveri("dnevnik ne vrze, tudi ko izhod odpove", true)
}

/** Potrdi odjemalec, ne sredisce: vrnitev mora priti do sredisca in do drugih naprav (pregled 27. 12. 2026). */
private fun preizkusVrnitveCezSredisce() {
    println("\nVrnitev odstranjene naprave cez sredisce")
    for (zaupa in listOf(true, false)) {
        val (hub, telefon, tretji, clanH, x) = List(5) { parKljucev() }
        fun k(p: java.security.KeyPair) = b64(p.public.encoded)
        fun id(p: java.security.KeyPair) = KrogZaupanja.idIzKljuca(k(p))
        fun vnos(kdo: java.security.KeyPair, ob: Double, p: java.security.KeyPair) = KrogZaupanja.Clan(id(p), k(p), "N", "tv", ob, id(kdo), 0.0,
            podpisi(kdo, KrogZaupanja.podatkiClana(id(p), k(p), "tv", ob, id(kdo))))
        fun umik(ob: Double) = """{"v":1,"clani":{},"umiki":{"${id(x)}":{"umaknjeno":$ob,"umaknil":"${id(telefon)}","podpis":"${podpisi(telefon, KrogZaupanja.podatkiUmika(id(x), ob, id(telefon)))}"}}}"""
        val zdaj = KrogZaupanja.zdaj(); val zacetek = """{"v":1,"clani":{""" + listOf(hub, telefon, tretji, clanH, x).joinToString(",") {
            """"${id(it)}":{"kljuc":"${k(it)}","ime":"N","platforma":"tv","dodano":5.0,"dodal":"${id(telefon)}","podpis":"${podpisi(telefon, KrogZaupanja.podatkiClana(id(it), k(it), "tv", 5.0, id(telefon)))}"}""" } + """},"umiki":{}}"""
        fun KrogZaupanja.osnova(p: java.security.KeyPair) = also { it.zdruzi(zacetek); it.lastniKljuc = k(p); it.podpisnik = { b -> podpisi(p, b) }
            it.zdruzi(umik(zdaj - 100), preveriPodpise = true, porok = { i -> i == id(telefon) }); check(it.jeOdstranjena(id(x))) }
        val u = usmerjevalnik(); u.krog.osnova(hub); u.vpisiLastniKljuc(id(hub), "Hub", k(hub), "tv"); u.sosedJamci = { zaupa && it == id(telefon) }
        u.krog.obPredlogu = { u.posredujVrnitve(it) }
        val kt = KrogZaupanja().osnova(telefon); val k3 = KrogZaupanja().osnova(tretji)
        val vt = Lazni(); val v3 = Lazni(); val predlogi = ArrayList<KrogZaupanja.Clan>(); kt.obPredlogu = { predlogi += it }
        u.obdelaj(vt, registracija(id(telefon), "sender")); u.obdelaj(v3, registracija(id(tretji), "sender"))
        val vsa = ArrayList<String>()
        fun dostavi(o: Lazni, kr: KrogZaupanja) { vsa += o.prejeto; for (s in o.prejeto.toList()) if (tip(s) == "trust.proposal")
            kr.sprejmiPredlog(JsonLahki.objekt(s)!!.surovo("payload")!!) { it == id(telefon) } else if (tip(s) == "trust.update")
            kr.zdruzi(JsonLahki.objekt(s)!!.surovo("payload")!!, varujUmike = true, porok = { it == id(telefon) }); o.pocisti() }
        dostavi(vt, kt); dostavi(v3, k3); predlogi.clear()
        // Sosednje sredisce prinese predlog navadnega clana; sredisce ga zavrne.
        val n = vnos(clanH, Math.round((zdaj - 50) * 1000) / 1000.0, x)
        u.krog.zdruzi("""{"v":1,"clani":{"${n.id}":{"kljuc":"${n.kljuc}","ime":"N","platforma":"tv","dodano":${"%.3f".format(java.util.Locale.ROOT, n.dodano)},"dodal":"${n.dodal}","podpis":"${n.podpis}"}},"umiki":{}}""", preveriPodpise = true, porok = { it == id(telefon) && zaupa })
        val pozni = Lazni(); u.obdelaj(pozni, registracija(id(clanH), "sender"))
        dostavi(vt, kt); dostavi(v3, k3)
        preveri("odjemalec izve za predlog, ki ga sredisce zavrne (zaupa $zaupa)", predlogi.any { it.kljuc == k(x) } && !kt.jeClan(id(x)) && !k3.jeClan(id(x)) && !u.krog.jeClan(id(x)))
        preveri("predlog dobi tudi naprava, ki se poveze pozneje (zaupa $zaupa)", pozni.prejeto.any { tip(it) == "trust.proposal" && n.podpis.take(40) in it })
        preveri("predlog ne gre v trust.update, ki bi ga starejsa naprava sprejela", (vsa + pozni.prejeto).none { tip(it) == "trust.update" && n.podpis.take(40) in it })
        val nevedna = KrogZaupanja().also { it.dodaj(vnos(telefon, 5.0, clanH)) }
        for (s in pozni.prejeto) if (tip(s) == "trust.proposal") nevedna.sprejmiPredlog(JsonLahki.objekt(s)!!.surovo("payload")!!) { true }
        preveri("naprava, ki odstranitve ne pozna, iz predloga ne sprejme nicesar", !nevedna.jeClan(id(x)) && nevedna.jeClan(id(clanH)))
        preveri("telefon potrdi", predlogi.isNotEmpty() && kt.potrdiVrnitev(predlogi[0].copy(ime = "Televizor lastnika")))
        u.obdelaj(vt, """{"id":"p1","type":"trust.names","payload":${kt.json()}}""")
        dostavi(v3, k3)
        preveriEnako("potrditev pride do tretje naprave (zaupa $zaupa)", true, k3.jeClan(id(x)))
        preveriEnako("ime vrnjene naprave je iz kroga, ne iz predloga", "N", kt.clan(id(x))?.ime)
        preveriEnako("sredisce jo prizna samo, ce potrjevalcu zaupa", zaupa, u.krog.jeClan(id(x)))
        v3.pocisti()
        u.obdelaj(pozni, """{"id":"p3","type":"trust.proposal","target":"${id(tretji)}","payload":${KrogZaupanja.krogIz(listOf(n))}}""")
        preveri("naprava predloga ne poslje drugi mimo sredisca", v3.prejeto.none { tip(it) == "trust.proposal" })
        // Tuja potrditev (cel krog ob vsaki povezavi) ni potrditev posiljatelja; en podpisnik drugih ne izrine.
        v3.pocisti(); val tuja = vnos(telefon, Math.round((zdaj + 5) * 1000) / 1000.0, tretji)
        u.obdelaj(pozni, """{"id":"p4","type":"trust.names","payload":${KrogZaupanja.krogIz(listOf(tuja))}}""")
        preveri("vnosa, ki ga posiljatelj ni podpisal, sredisce ne posreduje", v3.prejeto.none { tip(it) == "trust.proposal" })
        for (i in 1..50) u.obdelaj(pozni, """{"id":"z$i","type":"trust.names","payload":${KrogZaupanja.krogIz(listOf(vnos(clanH, Math.round((zdaj + 10) * 1000 + i) / 1000.0, tretji)))}}""")
        preveri("50 sporocil istega clana ne da 50 razposiljanj", v3.prejeto.count { tip(it) == "trust.proposal" } in 1..16)
        val kasna = Lazni(); u.obdelaj(kasna, registracija("${id(tretji)}-os", "sender"))
        if (!zaupa) preveri("potrditev telefona ostane za pozne naprave", kasna.prejeto.any { tip(it) == "trust.proposal" && "\"dodal\":\"${id(telefon)}\"" in it })
        // Telefon napravo znova odstrani: stara potrditev je ne sme obuditi pri napravi s praznim krogom.
        u.krog.zdruzi(umik(KrogZaupanja.zdaj() + 1), preveriPodpise = true, porok = { i -> i == id(telefon) })
        for (pozna in listOf(true, false)) {
            val v = Lazni(); u.obdelaj(v, registracija("${id(tretji)}-k$pozna", "sender")); val prazna = KrogZaupanja()
            preveri("presezene potrditve sredisce novi napravi ne poslje (zaupa $zaupa)", v.prejeto.none { tip(it) == "trust.proposal" && "\"${id(x)}\":" in it })
            for (s in v.prejeto.toList()) { val t = JsonLahki.objekt(s)!!.surovo("payload").orEmpty()
                if (tip(s) == "trust.update") prazna.zdruzi(t, varujUmike = true, porok = { pozna && it == id(telefon) })
                if (tip(s) == "trust.proposal") prazna.sprejmiPredlog(t) { pozna && it == id(telefon) } }
            preveri("znova odstranjena naprava pri novi napravi ni clanica (zaupa $zaupa, nova zaupa $pozna)", prazna.jeClan(id(tretji)) && !prazna.jeClan(id(x)))
        }
        val pred = u.krog.stevilo(); val tujec = parKljucev(); val nov = vnos(telefon, zdaj, tujec)
        u.obdelaj(vt, """{"id":"p2","type":"trust.names","payload":${KrogZaupanja().also { it.dodaj(nov) }.json()}}""")
        preveri("nova naprava po tej poti ne vstopi", u.krog.stevilo() == pred && v3.prejeto.none { id(tujec) in it })
    }
}

private fun preizkusImenVKrogu() {
    println()
    println("Imena v krogu in trust.names")
    val u = usmerjevalnik()
    val tv = parKljucev()
    val k = b64(tv.public.encoded)
    u.krog.dodaj(KrogZaupanja.Clan("tv-1", k, "Safeer TV", "tv", 100.0, "hub"))
    u.preimenuj("tv-1", "Dnevna soba")
    preveriEnako("preimenovanje ne premakne casa vpisa", 100.0, u.krog.clan("tv-1")?.dodano)
    val star = KrogZaupanja()
    star.dodaj(KrogZaupanja.Clan("a-1", k, "Isto ime", "tv", 1.0, "hub"))
    preveri("enako ime brez casa imena se potrdi", star.preimenuj("a-1", "Isto ime") && (star.clan("a-1")?.imenovano ?: 0.0) > 0.0)
    preveri("enako ime s casom imena se ne ponovi", !star.preimenuj("a-1", "Isto ime"))
    preveri("preimenovanje ima svoj cas", (u.krog.clan("tv-1")?.imenovano ?: 0.0) > 0.0)

    // Ponovni vpis iste naprave (novejsi dodano) ohrani ime, ki ga je dal uporabnik.
    val tuj = KrogZaupanja()
    tuj.dodaj(KrogZaupanja.Clan("tv-1", k, "Safeer TV", "tv", 200.0, "hub"))
    u.krog.zdruzi(tuj.json())
    preveriEnako("novejsi vpis ohrani uporabnikovo ime", "Dnevna soba", u.krog.clan("tv-1")?.ime)

    // trust.names z naprave: hub vzame ime znanega clana z istim kljucem.
    val odjemalec = KrogZaupanja()
    odjemalec.zdruzi(u.krog.json())
    odjemalec.preimenuj("tv-1", "Spalnica", KrogZaupanja.zdaj() + 10)
    val n = Lazni(); u.obdelaj(n, registracija("fon-9", "sender"))
    n.pocisti()
    u.obdelaj(n, """{"id":"i1","type":"trust.names","payload":${odjemalec.json()}}""")
    preveriEnako("trust.names je sprejet", "accepted", polje(n.prejeto.firstOrNull { tip(it) == "trust.ack" } ?: "", "status"))
    preveriEnako("hub prevzame ime z naprave", "Spalnica", u.imeNaprave("tv-1"))
    preveri("hub razposlje nov krog", n.prejeto.any { tip(it) == "trust.update" })

    // Varnost: po tej poti ne pride nov clan, drug kljuc ali obujena naprava.
    val vsiljivec = parKljucev()
    val ponarejen = """{"v":1,"clani":{"tuj-1":{"kljuc":"${b64(vsiljivec.public.encoded)}","ime":"Tujec","platforma":"x","dodano":1.0,"dodal":"x","imenovano":${KrogZaupanja.zdaj() + 20}},""" +
        """"tv-1":{"kljuc":"${b64(vsiljivec.public.encoded)}","ime":"Ugrabljen","platforma":"tv","dodano":100.0,"dodal":"hub","imenovano":${KrogZaupanja.zdaj() + 30}}},"umiki":{}}"""
    u.obdelaj(n, """{"id":"i2","type":"trust.names","payload":$ponarejen}""")
    preveri("nov clan po trust.names ne vstopi", u.krog.clan("tuj-1") == null)
    preveriEnako("ime z drugim kljucem se ne prime", "Spalnica", u.imeNaprave("tv-1"))
    preveriEnako("kljuc clana ostane isti", k, u.krog.clan("tv-1")?.kljuc)
    u.krog.umakni("tv-1", "hub", KrogZaupanja.zdaj() + 40)
    odjemalec.preimenuj("tv-1", "Obujen", KrogZaupanja.zdaj() + 50)
    u.obdelaj(n, """{"id":"i3","type":"trust.names","payload":${odjemalec.json()}}""")
    preveri("umaknjena naprava se s preimenovanjem ne vrne", u.krog.clan("tv-1") == null)
    val neprijavljen = Lazni()
    u.obdelaj(neprijavljen, """{"id":"i4","type":"trust.names","payload":${odjemalec.json()}}""")
    preveriEnako("brez prijave trust.names ni sprejet", "rejected", polje(neprijavljen.zadnje(), "status"))
    val prihodnost = KrogZaupanja()
    prihodnost.dodaj(KrogZaupanja.Clan("fon-9", b64(parKljucev().public.encoded), "F", "phone", 1.0, "hub"))
    preveri("ime iz daljne prihodnosti se ne prime", !prihodnost.zdruziImena(
        """{"clani":{"fon-9":{"kljuc":"${prihodnost.clan("fon-9")!!.kljuc}","ime":"Z","imenovano":${KrogZaupanja.zdaj() + 10 * 86400}}}}"""))
}

private fun preizkusPredajeInGatewaya() {
    println("\n== handoff.request in internet gateway (RC1) ==")
    val u = usmerjevalnik()
    val tv = Lazni("192.168.0.20")
    val telefon = Lazni("192.168.0.30")
    u.odgovorNa(tv, registracija("tv1", "receiver"))
    u.odgovorNa(telefon, registracija("fon1", "sender", "[\"url\",\"internet.gateway\"]"))

    tv.pocisti()
    val predaja = u.odgovorNa(telefon, """{"id":"h1","type":"handoff.request","target":"tv1","sender":"ponarejen","payload":{"surface":"media","url":"https://safeer.si/v.mp4","title":"Film","position":42.5}}""")!!
    preveriEnako("predaja sprejeta", "accepted", polje(predaja, "status"))
    preveriEnako("zaslon dobi handoff.request", "handoff.request", tip(tv.zadnje()))
    preveri("hub vpise pravega posiljatelja", tv.zadnje().contains("\"sender\":\"fon1\"") && !tv.zadnje().contains("ponarejen"))
    preveri("tovor ostane (url, polozaj)", tv.zadnje().contains("https://safeer.si/v.mp4") && tv.zadnje().contains("42.5"))
    preveriEnako("predaja neznani napravi zavrnjena", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"h2","type":"handoff.request","target":"nihce","payload":{"url":"https://x.si"}}""")!!, "status"))
    preveriEnako("predaja sebi zavrnjena", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"h3","type":"handoff.request","target":"fon1","payload":{"url":"https://x.si"}}""")!!, "status"))
    preveriEnako("predaja brez tovora zavrnjena", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"h4","type":"handoff.request","target":"tv1"}""")!!, "status"))

    telefon.pocisti()
    u.odgovorNa(tv, """{"id":"g1","type":"internet.open","target":"fon1","sender":"ponarejen","stream_id":"tok-12345678","host":"safeer.si","port":443}""")
    preveriEnako("gateway dobi internet.open", "internet.open", tip(telefon.zadnje()))
    preveri("internet.open: posiljatelja vpise hub", telefon.zadnje().contains("\"sender\":\"tv1\"") && !telefon.zadnje().contains("ponarejen"))
    preveri("internet.open: vrata ostanejo", telefon.zadnje().contains("\"port\":443"))

    // Protokol 2 (docs/INTERNET-GATEWAY.md): pot po vrsti, razlicica, nadzor pretoka, stanje, odmik kosa.
    u.odgovorNa(tv, """{"id":"g2","type":"internet.open","target":"fon1","stream_id":"tok-12345678","host":"safeer.si","port":443,"path_id":"mobile","v":2}""")
    preveri("internet.open: pot in razlicica ostaneta", telefon.zadnje().contains("\"path_id\":\"mobile\"") && telefon.zadnje().contains("\"v\":2"))
    u.odgovorNa(tv, """{"id":"g2b","type":"internet.open","target":"fon1","stream_id":"tok-12345678","host":"safeer.si","port":443,"path_id":"mobile","v":2,"epoch":987654321,"tuje":"ne gre naprej"}""")
    preveri("internet.open: doba odjemalca (epoch) pride do ponudnika", telefon.zadnje().contains("\"epoch\":987654321"))
    preveri("internet.open: neznana polja ne gredo naprej", !telefon.zadnje().contains("tuje"))
    val velikKos = "Qk9M".repeat(8192)
    tv.pocisti()
    u.odgovorNa(telefon, "{\"id\":\"g2c\",\"type\":\"internet.data\",\"target\":\"tv1\",\"stream_id\":\"tok-12345678\",\"off\":0,\"data\":\"$velikKos\"}")
    preveriEnako("internet.data: kos 32 KiB pride cel", velikKos, polje(tv.zadnje(), "data"))
    tv.pocisti()
    preveriEnako("internet.data brez potrditve sredisca", null,
        u.odgovorNa(telefon, """{"id":"g3","type":"internet.data","target":"tv1","stream_id":"tok-12345678","off":7340032000,"data":"QUJDRA=="}"""))
    preveri("internet.data: kos in odmik prideta nespremenjena", tv.zadnje().contains("\"data\":\"QUJDRA==\"") && tv.zadnje().contains("\"off\":7340032000")
        && tv.zadnje().contains("\"sender\":\"fon1\""))
    u.odgovorNa(tv, """{"id":"g4","type":"internet.window","target":"fon1","stream_id":"tok-12345678","bytes":5368709120}""")
    preveriEnako("internet.window pride do ponudnika", "internet.window", tip(telefon.zadnje()))
    preveri("internet.window: velika stevila brez znanstvenega zapisa", telefon.zadnje().contains("\"bytes\":5368709120"))
    u.odgovorNa(tv, """{"id":"g5","type":"internet.eof","target":"fon1","stream_id":"tok-12345678"}""")
    preveriEnako("internet.eof pride do ponudnika", "internet.eof", tip(telefon.zadnje()))
    u.odgovorNa(tv, """{"id":"g6","type":"internet.query","target":"fon1","v":2}""")
    preveriEnako("internet.query pride do ponudnika", "internet.query", tip(telefon.zadnje()))
    tv.pocisti()
    u.odgovorNa(telefon, """{"id":"g7","type":"internet.status","target":"tv1","payload":{"protocol":2,"enabled":true,"permission":"pending"}}""")
    preveriEnako("internet.status pride do odjemalca", "internet.status", tip(tv.zadnje()))
    preveri("internet.status: tovor ostane", tv.zadnje().contains("\"permission\":\"pending\"") && tv.zadnje().contains("\"protocol\":2"))
    u.odgovorNa(telefon, """{"id":"g8","type":"internet.opened","target":"tv1","stream_id":"tok-12345678","path_id":"android-1","kind":"cellular"}""")
    preveri("internet.opened: vrsta poti ostane", tv.zadnje().contains("\"kind\":\"cellular\""))
    tv.pocisti()
    u.odgovorNa(telefon, """{"id":"g9","type":"internet.status","target":"tv1","payload":"ni objekt"}""")
    preveri("internet.status: tovor, ki ni objekt, se ne posreduje", !tv.zadnje().contains("ni objekt"))
    val zavrnitev = u.odgovorNa(tv, """{"id":"g10","type":"internet.open","target":"nihce","stream_id":"tok-12345678","host":"safeer.si","port":443,"v":2}""")!!
    preveriEnako("internet.open neznani napravi: zavrnitev sredisca", "rejected", polje(zavrnitev, "status"))
    preveriEnako("zavrnitev je internet.ack", "internet.ack", tip(zavrnitev))
    preveriEnako("zavrnitev nosi id zahteve", "g10", polje(zavrnitev, "ref_id"))
}

private fun preizkusPolitikeA() {
    println("\n== Politika A: Seznanitev na izbrani napravi (pairing host) ==")
    val pomnilnik = LazniPomnilnik()
    val u = usmerjevalnik(pomnilnik)
    u.lastniOdtis = "AA11BB22"
    val hub = parKljucev()
    u.vpisiLastniKljuc("tv-hub", "Safeer TV", b64(hub.public.encoded), "tv")

    // 1. Gostitelj (npr. že seznanjena tablica ali TV) odpre PrijavaActivity in ustvari vabilo
    val (hostId, hostSecret, hostPin) = u.ustvariPridruzitev()
    preveri("gostitelj takoj dobi 6-mestno kodo za prikaz", hostPin.length == 6 && hostPin.all { it.isDigit() })

    // 2. Nova naprava se začne seznanjati prek SPAKE2 (/cast/pair/start)
    val startRes = u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"nov-telefon","name":"Lastnikov telefon"}"""))
    preveriEnako("zacetek seznanitve uspe", 200, startRes?.koda)
    val pairId = polje(startRes!!.telo, "pair_id")
    val dodeljeniPin = u.cakajocePrijave().firstOrNull { it.pairId == pairId }?.pin
    preveriEnako("politika A: nova prijava prevzame kodo gostitelja", hostPin, dodeljeniPin)

    // 3. SPAKE2 izmenjava s prenosom javnega ključa nove naprave
    val kljucNove = parKljucev()
    val pubNove = b64(kljucNove.public.encoded)
    val odjemalec = Spake2.odjemalec(hostPin, "nov-telefon", HubUsmerjevalnik.IDENTITETA_HUBA, u.lastniOdtis.toByteArray(), pairId.toByteArray())
    val spakeRes = u.odgovori(zahteva("POST", "/cast/pair/spake",
        """{"pair_id":"$pairId","device_id":"nov-telefon","pb":"${HubUsmerjevalnik.bajteVHex(odjemalec.sporocilo())}"}"""))
    preveriEnako("spake korak 1 uspe", 200, spakeRes?.koda)
    val pa = HubUsmerjevalnik.hexVBajte(polje(spakeRes!!.telo, "pa"))!!
    val ca = HubUsmerjevalnik.hexVBajte(polje(spakeRes.telo, "ca"))!!
    val cb = odjemalec.zakljuci(pa)
    preveri("hubova potrditev velja", odjemalec.preveri(ca))

    // 4. Zaključek (/cast/pair/finish) s pubkey in platformo
    val finishRes = u.odgovori(zahteva("POST", "/cast/pair/finish",
        """{"pair_id":"$pairId","device_id":"nov-telefon","cb":"${HubUsmerjevalnik.bajteVHex(cb)}","pubkey":"$pubNove","platform":"phone"}"""))
    preveriEnako("finish uspe", 200, finishRes?.koda)
    val finishTelo = finishRes!!.telo
    val zeton = polje(finishTelo, "token")
    preveri("novi clan dobi veljaven zeton", u.jeVeljavenZeton(zeton))
    preveri("v odgovoru je krog zaupanja", finishTelo.contains("\"ring\":") && finishTelo.contains(pubNove))
    preveri("v odgovoru so hub podatki", finishTelo.contains("\"hub_id\":") && finishTelo.contains("\"fp\":"))
    preveri("nova naprava je takoj vpisana v krog na hubu", u.krog.clan("nov-telefon")?.kljuc == pubNove)
    preveriEnako("v krog je vpisana prava platforma", "phone", u.krog.clan("nov-telefon")?.platforma)

    // 5. Preizkus, da je vabilo gostitelja porabljeno in ni več aktivno
    val ponovniQr = u.odgovori(zahteva("POST", "/cast/pair/qr/join",
        """{"qr_id":"$hostId","secret":"$hostSecret","device_id":"fon-x","name":"X"}"""))
    preveriEnako("vabilo je po uspesnem SPAKE2 porabljeno", 404, ponovniQr?.koda)
}

// ------------------------------------------------------------ ime sosednjega sredisca

private fun preizkusImenaSoseda() {
    println("\n== Obramba: obvestilo imenuje tudi sosednje sredisce (Link Mesh) ==")
    preveriEnako("dohodna povezava", "192.168.0.71", HubUsmerjevalnik.naslovSoseda("192.168.0.71"))
    preveriEnako("odhodna povezava (URL)", "192.168.0.70", HubUsmerjevalnik.naslovSoseda("wss://192.168.0.70:8990/cast/ws"))
    preveriEnako("naslov z vrati", "192.168.0.70", HubUsmerjevalnik.naslovSoseda("192.168.0.70:45433"))
    preveriEnako("IPv6 v oklepajih", "fd00::1", HubUsmerjevalnik.naslovSoseda("wss://[fd00::1]:8990/cast/ws"))
    preveriEnako("goli IPv6", "fd00::1", HubUsmerjevalnik.naslovSoseda("fd00::1"))

    val u = usmerjevalnik()
    val hub = parKljucev()
    u.vpisiLastniKljuc("n-hub-soseda", "Televizor", b64(hub.public.encoded), "tv")
    val telefon = parKljucev()
    val idTelefona = KrogZaupanja.idIzKljuca(b64(telefon.public.encoded))
    u.krog.dodaj(KrogZaupanja.Clan(idTelefona, b64(telefon.public.encoded), "Telefon v kuhinji", "phone", KrogZaupanja.zdaj(), "n-hub-soseda"))
    preveriEnako("brez sosednje povezave ni imena", "", u.imePoNaslovu("192.168.0.117"))
    val povezava = object : HubUsmerjevalnik.Odjemalec {
        override val naslov = "192.168.0.117"
        override fun poslji(besedilo: String) {}
        override fun zapri(koda: Int, razlog: String) {}
    }
    preveri("sosed je sprejet", u.dodajSoseda(idTelefona, povezava, idTelefona))
    preveriEnako("sosednje sredisce dobi ime iz kroga", "Telefon v kuhinji", u.imePoNaslovu("192.168.0.117"))
    preveriEnako("drug naslov nima imena", "", u.imePoNaslovu("192.168.0.158"))
}

// ------------------------------------------------------------ varovalka kode

/** En poskus kode, kot ga naredi naprava: zeton, "napacna" ali napaka sredisca. Napadalec po napacni kodi ne klice /finish. */
private fun poskusKode(u: HubUsmerjevalnik, pairId: String, naprava: String, koda: String): String {
    val o = Spake2.odjemalec(koda, naprava, HubUsmerjevalnik.IDENTITETA_HUBA, u.lastniOdtis.toByteArray(), pairId.toByteArray())
    val prvi = u.spakeKorak1(pairId, naprava, o.sporocilo())
    if (prvi.pa == null || prvi.ca == null) return prvi.napaka ?: "?"
    val cb = o.zakljuci(prvi.pa)
    if (!o.preveri(prvi.ca)) return "napacna"
    val drugi = u.spakeKorak2(pairId, naprava, cb)
    return drugi.zeton ?: (drugi.napaka ?: "?")
}

private fun preizkusVarovalke() {
    println("\n== Varovalka kode: skupna omejitev ugibanja (ne po viru) ==")
    val naslovi = listOf("192.168.0.66", "192.168.0.67", "192.168.0.68", "192.168.0.69")

    // Pocasno ugibanje z vec naslovov ostane pod pragom obrambe po viru; skupna meja ga ustavi.
    val u = usmerjevalnik()
    u.lastniOdtis = "AA11BB22"
    val zapore = ArrayList<HubVarovalka.Zapora>()
    u.naZaporoKode = { zapore.add(it) }
    var izvedenih = 0
    var zavrnjenihZacetkov = 0
    for (i in 0 until 6) {
        cas += 61_000L
        val zacetek = u.zacniSeznanitev("vsiljivec-$i", "Telefon", naslovi[i % 4])
        if (zacetek == null) { zavrnjenihZacetkov++; continue }
        for (k in 0 until 5) {
            val izid = poskusKode(u, zacetek.first, "vsiljivec-$i", "000000")
            if (izid == "napacna") izvedenih++ else { preveriEnako("poskus cez mejo je zavrnjen", "seznanitev_zaprta", izid); break }
        }
    }
    preveriEnako("izvedenih je natanko meja minus ena poskusov", HubVarovalka.POSKUSOV - 1, izvedenih)
    preveriEnako("zapora je ena, zaradi kod, za eno uro", listOf("kode" to 3_600_000L), zapore.map { it.razlog to it.trajanjeMs })
    preveriEnako("po zapori sta zacetka zavrnjena", 2, zavrnjenihZacetkov)
    preveri("cakajoce prijave padejo (kode na zaslonih ugasnejo)", u.cakajocePrijave().isEmpty())
    preveri("povezovanje s kodo je zaprto", u.kodaZaprta())
    val zaprt = u.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"telefon","name":"Telefon"}"""))
    preveriEnako("zacetek po HTTP: 429", 429, zaprt?.koda)
    preveriEnako("zacetek po HTTP: razlog", "seznanitev_zaprta", polje(zaprt!!.telo, "code"))
    preveri("zacetek po HTTP: besedilo pove, kaj naj uporabnik naredi", polje(zaprt.telo, "detail").contains("Poveži naprave"))
    preveriEnako("obramba po viru ga steje kot tipanje", HubObramba.TIPANJE, HubObramba.vrstaNapake(429, zaprt.telo))

    // Vabilo zaupane naprave (»Poveži naprave«) povezovanje odpre tudi med zaporo.
    val vabilo = u.ustvariPridruzitev()
    preveri("z odprtim vabilom povezovanje ni zaprto", !u.kodaZaprta())
    val moja = u.zacniSeznanitev("telefon", "Telefon", "192.168.0.30")
    preveri("z vabilom se prijava zacne", moja != null)
    val zeton = poskusKode(u, moja!!.first, "telefon", vabilo.pin)
    preveri("prava koda z vabila izda zeton", u.jeVeljavenZeton(zeton))
    preveriEnako("uspeh vrne kredit", HubVarovalka.KREDIT_VABILA, u.varovalka.stanje().kredit)
    preveri("vabilo je porabljeno: povezovanje s kodo je spet zaprto", u.kodaZaprta())

    // Tudi z vabilom je poskusov med zaporo najvec KREDIT_VABILA.
    u.ustvariPridruzitev()
    var zVabilom = 0
    for (i in 0 until 4) {
        val zacetek = u.zacniSeznanitev("vsiljivec-v$i", "Telefon", naslovi[0]) ?: break
        for (k in 0 until 5) if (poskusKode(u, zacetek.first, "vsiljivec-v$i", "000000") == "napacna") zVabilom++
    }
    preveriEnako("z vabilom najvec deset poskusov na zaporo", HubVarovalka.KREDIT_VABILA, zVabilom)
    preveri("potem je povezovanje s kodo zaprto do konca zapore", u.kodaZaprta() && u.zacniSeznanitev("telefon-2", "Telefon", "192.168.0.31") == null)
    preveriEnako("zapora ostane ena", 1, zapore.size)

    // Krog, ki ga varovalka zavrne, po HTTP odgovori 429 s pojasnilom.
    val u2 = usmerjevalnik()
    u2.lastniOdtis = "AA11BB22"
    val start = u2.odgovori(zahteva("POST", "/cast/pair/start", """{"device_id":"fon","name":"Fon"}"""))
    val pair = polje(start!!.telo, "pair_id")
    repeat(HubVarovalka.POSKUSOV - 1) { u2.varovalka.poskus("192.168.0.66") }
    val o = Spake2.odjemalec("000000", "fon", HubUsmerjevalnik.IDENTITETA_HUBA, u2.lastniOdtis.toByteArray(), pair.toByteArray())
    val krog = u2.odgovori(zahteva("POST", "/cast/pair/spake", """{"pair_id":"$pair","device_id":"fon","pb":"${HubUsmerjevalnik.bajteVHex(o.sporocilo())}"}"""))
    preveriEnako("krog cez mejo: 429", 429, krog?.koda)
    preveriEnako("krog cez mejo: razlog", "seznanitev_zaprta", polje(krog!!.telo, "code"))

    // Domace povezovanje ne steje: uspesna seznanitev svoj poskus in zacetek vrne.
    val u3 = usmerjevalnik()
    u3.lastniOdtis = "AA11BB22"
    var uspelih = 0
    for (i in 0 until 25) {
        cas += 30_000L
        val (pairId, pin) = u3.zacniSeznanitev("naprava-${i % 5}", "Naprava", "192.168.0.${20 + i % 5}")!!
        if (u3.jeVeljavenZeton(poskusKode(u3, pairId, "naprava-${i % 5}", pin))) uspelih++
    }
    preveriEnako("petindvajset uspesnih seznanitev zapored", 25, uspelih)
    val s3 = u3.varovalka.stanje()
    preveriEnako("domace povezovanje ne steje", Triple(false, 0, 0), Triple(s3.zaprto, s3.poskusov, s3.zacetkov))

    // Stanje je v shrambi: ponovni zagon sredisca napadalcu ne vrne meje.
    val pomnilnik = LazniPomnilnik()
    val u4 = usmerjevalnik(pomnilnik)
    repeat(HubVarovalka.POSKUSOV) { u4.varovalka.poskus("192.168.0.66") }
    preveri("stanje varovalke je v shrambi", pomnilnik.vsebina[HubUsmerjevalnik.KLJUC_VAROVALKE].orEmpty().isNotEmpty())
    cas += 120_000L
    val u5 = usmerjevalnik(pomnilnik)
    preveri("po ponovnem zagonu je povezovanje s kodo se zaprto", u5.kodaZaprta() && u5.zacniSeznanitev("telefon", "Telefon", "192.168.0.30") == null)
    preveriEnako("zapora tece naprej", 3_480_000L, u5.varovalka.stanje().seMs)
}

// ------------------------------------------------------------ Safeer Chat
private fun preizkusKlepeta() {
    println("\n== Safeer Chat ==")
    val u = usmerjevalnik()
    val tv = Lazni("192.168.0.20"); val telefon = Lazni("192.168.0.30")
    u.odgovorNa(tv, registracija("tv1", "receiver")); u.odgovorNa(telefon, registracija("fon1", "sender"))
    val ok = u.odgovorNa(telefon, """{"id":"c1","type":"chat.send","target":"tv1","payload":{"text":"Živjo TV","created_at":"2026-09-28T08:00:00+00:00"}}""")!!
    preveriEnako("klepet sprejet", "accepted", polje(ok, "status"))
    preveriEnako("potrditev v prostoru chat", "chat.ack", tip(ok))
    preveriEnako("prejemnik dobi chat.send", "chat.send", tip(tv.zadnje()))
    preveri("posiljatelja vpise Hub", tv.zadnje().contains("\"sender\":\"fon1\"") && tv.zadnje().contains("Naprava fon1"))
    preveri("besedilo pride nespremenjeno", tv.zadnje().contains("Živjo TV"))
    preveriEnako("prazno sporocilo zavrnjeno", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"c2","type":"chat.send","target":"tv1","payload":{"text":""}}""")!!, "status"))
    val veliko = "x".repeat(17 * 1024)
    preveriEnako("preveliko sporocilo zavrnjeno", "meja",
        polje(u.odgovorNa(telefon, """{"id":"c3","type":"chat.send","target":"tv1","payload":{"text":"$veliko"}}""")!!, "error_code"))
    preveriEnako("neznana naprava zavrnjena", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"c4","type":"chat.send","target":"nihce","payload":{"text":"x"}}""")!!, "status"))
    preveriEnako("sam sebi zavrnjeno", "rejected",
        polje(u.odgovorNa(telefon, """{"id":"c5","type":"chat.send","target":"fon1","payload":{"text":"x"}}""")!!, "status"))
    // telefon se odklopi: sporocilo pocaka in pride ob naslednji prijavi
    u.odklopi(telefon)
    preveriEnako("nepovezani napravi: v cakalni vrsti", "queued",
        polje(u.odgovorNa(tv, """{"id":"c6","type":"chat.send","target":"fon1","payload":{"text":"Ko se vrneš"}}""")!!, "status"))
    preveriEnako("ena cakajoca", 1, u.steviloCakajocihKlepetov("fon1"))
    val telefon2 = Lazni("192.168.0.30")
    u.odgovorNa(telefon2, registracija("fon1", "sender"))
    preveri("ob prijavi dobi cakajoce sporocilo", telefon2.prejeto.any { tip(it) == "chat.send" && it.contains("Ko se vrneš") })
    preveriEnako("vrsta je prazna", 0, u.steviloCakajocihKlepetov("fon1"))
    // zastarelo (vec kot 7 dni) se zavrze
    u.odklopi(telefon2)
    u.odgovorNa(tv, """{"id":"c7","type":"chat.send","target":"fon1","payload":{"text":"staro"}}""")
    cas += 8L * 24 * 3600 * 1000
    val telefon3 = Lazni("192.168.0.30")
    u.odgovorNa(telefon3, registracija("fon1", "sender"))
    preveri("zastarelo sporocilo ne pride", telefon3.prejeto.none { it.contains("staro") })

    // cakalna vrsta prezivi ponovni zagon huba (Shramba)
    val pomnilnik = LazniPomnilnik()
    val u1 = usmerjevalnik(pomnilnik)
    val tvA = Lazni("192.168.0.20"); val fonA = Lazni("192.168.0.30")
    u1.odgovorNa(tvA, registracija("tv1", "receiver")); u1.odgovorNa(fonA, registracija("fon1", "sender"))
    u1.odklopi(fonA)
    u1.odgovorNa(tvA, """{"id":"c8","type":"chat.send","target":"fon1","payload":{"text":"Po ponovnem zagonu ✓"}}""")
    val u2 = usmerjevalnik(pomnilnik)
    val tvB = Lazni("192.168.0.20"); u2.odgovorNa(tvB, registracija("tv1", "receiver"))
    val fonB = Lazni("192.168.0.30"); u2.odgovorNa(fonB, registracija("fon1", "sender"))
    preveri("po ponovnem zagonu huba sporocilo pride", fonB.prejeto.any { tip(it) == "chat.send" && it.contains("Po ponovnem zagonu ✓") })
    preveriEnako("in se ne dostavi dvakrat", 0, u2.steviloCakajocihKlepetov("fon1"))
}

fun main() {
    println("Preizkus bralca JSON in usmerjevalnika Safeer Huba")
    preizkusJson()
    preizkusRegistra()
    preizkusKlepeta()
    preizkusDaljinca()
    preizkusSinhronizacije()
    preizkusZasebnihOddaj()
    preizkusSeznanjanja()
    preizkusPreklica()
    preizkusSorodnika()
    preizkusVstopnic()
    preizkusHttp()
    preizkusDeljenjaPoHttp()
    preizkusMeja()
    preizkusKroga()
    preizkusProtokolaV1()
    preizkusIdaIzKljuca()
    preizkusPodpisanegaKroga()
    preizkusPodpisaStarihVnosov()
    preizkusPodpisaSamoSeznanjenih()
    preizkusPorokaNovihNaprav()
    preizkusQrSPodpisom()
    preizkusQrPrijave()
    preizkusKodeNaprave()
    preizkusPridruzitve()
    preizkusSpletniZeton()
    preizkusVabilaInOdhoda()
    preizkusPolitikeA()
    preizkusImenaSoseda()
    preizkusVarovalke()
    preizkusPodpisanegaOdhoda()
    preizkusPozabiNapravo()
    preizkusOdhodaIzPrihodnosti()
    preizkusPonovnegaVpisa()
    preizkusOdstraniNapravo()
    preizkusDvojnePovezave()
    preizkusIdentitete()
    preizkusDnevnika()
    preizkusImenVKrogu()
    preizkusVrnitveCezSredisce()
    preizkusPredajeInGatewaya()
    preizkusSeznanitveBrezReleja()
    preizkusCodeRabbit250()
    println()
    if (napak == 0) {
        println("Vse v redu.")
    } else {
        println("Napak: $napak")
        // Brez tega je skript (in z njim CI) uspel tudi ob padlih preverbah.
        kotlin.system.exitProcess(1)
    }
}

