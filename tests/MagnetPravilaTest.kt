package si.safeer.tv.os

private var napak = 0

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) =
    if (pricakovano == dobljeno) println("  ok  $opis") else { napak++; println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno") }

private fun brezIzjeme(opis: String, f: () -> Any?) {
    try { f(); println("  ok  $opis") } catch (e: Throwable) { napak++; println("  NAPAKA  $opis: izjema $e") }
}

/** Neodvisni pregled 12. 11. 2026: S1 (izjema ob neveljavnem %) in S2 (skrajsan zapis naslova IP) v [MagnetPravila]. */
fun main(args: Array<String>) {
    println("Preizkus pravil magnet povezav")
    val hex = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a"
    preveriEnako("veljaven magnet", hex, MagnetPravila.hash("magnet:?xt=urn:btih:${hex.uppercase()}&dn=Film"))
    preveriEnako("xt=%zz je neveljaven, brez izjeme", null, MagnetPravila.hash("magnet:?xt=%zz"))
    preveriEnako("xt s pustim % je neveljaven", null, MagnetPravila.hash("magnet:?xt=urn:btih:%"))
    preveriEnako("neveljaven xt, nato veljaven", hex, MagnetPravila.hash("magnet:?xt=%zz&xt=urn:btih:$hex"))
    brezIzjeme("zSledilniki s tr=% ne vrze izjeme") { MagnetPravila.zSledilniki("magnet:?xt=urn:btih:$hex&tr=%&dn=100%", listOf("udp://p.example.com:1/a")) }
    preveriEnako("zSledilniki preskoci neveljaven tr", "magnet:?xt=urn:btih:$hex&tr=udp%3A%2F%2Fp.example.com%3A1%2Fa",
        MagnetPravila.zSledilniki("magnet:?xt=urn:btih:$hex&tr=%", listOf("udp://p.example.com:1/a")))

    for (naslov in listOf("http://127.1/announce", "http://0x7f.0.0.1/a", "http://192.168.1/a", "http://10.1/a", "http://2130706433/a",
        "http://127.0.0.1/a", "http://192.168.0.1:80/a", "udp://[::1]:80/a", "http://localhost/a", "http://tracker.local/a")) {
        preveriEnako("domaci naslov zavrnjen: $naslov", false, MagnetPravila.javenSledilnik(naslov))
    }
    for (naslov in listOf("udp://tracker.opentrackr.org:1337/announce", "https://tracker.example.com/announce", "http://8.8.8.8/announce", "http://1.2.3.example.com/a")) {
        preveriEnako("javni sledilnik dovoljen: $naslov", true, MagnetPravila.javenSledilnik(naslov))
    }
    preveriEnako("shema file: zavrnjena", false, MagnetPravila.javenSledilnik("file:///etc/passwd"))

    // N2: dn brez znakov Cc/Cf (U+202E obrne smer in skrije koncnico)
    val rlo = "\u202e"
    preveriEnako("ocistiIme: Cf in Cc ven", "film gpj.exe", MagnetPravila.ocistiIme("film " + rlo + "gpj.exe"))
    preveriEnako("ocistiIme: brez U+202E", false, MagnetPravila.ocistiIme("a${rlo}b\u0000c\u200bd").any { Character.getType(it) == Character.FORMAT.toInt() || Character.isISOControl(it) })
    preveriEnako("zSledilniki: dn brez Cf", false, MagnetPravila.zSledilniki("magnet:?xt=urn:btih:$hex&dn=Film%E2%80%AEgpj.exe", emptyList()).contains("%E2%80%AE"))
    preveriEnako("DebridPravila.imeMagneta: brez Cf", "Film gpj.exe", DebridPravila.imeMagneta("magnet:?xt=urn:btih:$hex&dn=Film%E2%80%AEgpj.exe"))
    // S3: magnet iz dodatka - veljaven hash, omejeno stevilo sledilnikov
    val veliko = (1..200).map { "tracker:udp://t$it.example.com:80/announce" }
    val m = MagnetPravila.izDodatka(hex, "Film.mkv", veliko)
    preveriEnako("izDodatka: najvec 20 sledilnikov", MagnetPravila.NAJVEC_SLEDILNIKOV, m!!.split("&tr=").size - 1)
    preveriEnako("izDodatka: hash() ga prebere (pod 8192 znakov)", hex, MagnetPravila.hash(m))
    preveriEnako("izDodatka: neveljaven hash ni tok", null, MagnetPravila.izDodatka("$hex&tr=http%3A%2F%2Fzlo.example", "x", emptyList()))
    preveriEnako("izDodatka: prekratek hash", null, MagnetPravila.izDodatka("abc", "x", emptyList()))
    preveriEnako("izDodatka: base32 hash velja", true, MagnetPravila.izDodatka("YEX6DQDLXISUVHOJ6UM3GNNKPQJWPKEK", "", emptyList()) != null)
    preveriEnako("izDodatka: sledilnik z presledkom ali brez oznake preskocen", 1,
        MagnetPravila.izDodatka(hex, "", listOf("tracker:udp://a.example:1/x y", "dht:abc", "tracker:udp://b.example:1/x"))!!.split("&tr=").size - 1)
    // N3: en razclenjevalnik hasha - TorBox in MagnetPravila se ujemata tudi pri kodiranem xt in predolgem magnetu
    val kodiran = "magnet:?xt=urn%3Abtih%3A$hex&dn=x"
    preveriEnako("TorBox hash = MagnetPravila.hash (kodiran xt)", MagnetPravila.hash(kodiran), TorBoxPravila.hashIzMagneta(kodiran))
    preveriEnako("kodiran xt velja v obeh", hex, TorBoxPravila.hashIzMagneta(kodiran))
    val predolg = "magnet:?xt=urn:btih:$hex&dn=" + "a".repeat(9000)
    preveriEnako("predolg magnet: oba zavrneta", null to null, MagnetPravila.hash(predolg) to TorBoxPravila.hashIzMagneta(predolg))
    val glasba = java.io.File(args.firstOrNull() ?: ".", "si/safeer/tv/os/GlasbaActivity.kt").readText()
    preveriEnako("GlasbaActivity.btih gre skozi MagnetPravila.hash", true, "private fun btih(magnet: String): String? = MagnetPravila.hash(magnet)" in glasba)

    // Neodvisni pregled 13. 12. 2026 (najdba 5): enolicno ime kopije za deljenje.
    run {
        val zasedena = setOf("a.mp4", "a (2).mp4", "brez")
        val ime = { i: String -> MagnetPravila.imeDeljene(i) { it in zasedena } }
        if (ime("b.mp4") != "b.mp4") { println("NAPAKA: prosto ime ostane"); napak++ }
        if (ime("a.mp4") != "a (3).mp4") { println("NAPAKA: zasedeno ime dobi (3): ${ime("a.mp4")}"); napak++ }
        if (ime("brez") != "brez (2)") { println("NAPAKA: brez pripone: ${ime("brez")}"); napak++ }
        if (ime("..") != "datoteka") { println("NAPAKA: samo pike: ${ime("..")}"); napak++ }
        if (ime("x/y.mp4") != "x_y.mp4") { println("NAPAKA: poševnica: ${ime("x/y.mp4")}"); napak++ }
    }
    // 15. 12. 2026 (lastnik: Jexi ni stekel): prvi pomocnik je bil mrtev (testni racunalnik), drugi (prenosnik) se ni poskusil.
    // Dva pomocnika, skupni rok ostane 45 s (30 + 15), nato predvaja TV sam.
    run {
        if (!MagnetPravila.poskusiNaslednjegaPomocnika(0)) { println("NAPAKA: prvi pomocnik se poskusi"); napak++ }
        if (!MagnetPravila.poskusiNaslednjegaPomocnika(1)) { println("NAPAKA: drugi pomocnik se poskusi, ce prvi odpove"); napak++ }
        if (MagnetPravila.poskusiNaslednjegaPomocnika(2)) { println("NAPAKA: tretji pomocnik se ne poskusa"); napak++ }
        if (MagnetPravila.manjseNaprej(listOf(24.3, 2.5, 13.0, 8.0), listOf(0, 0, 0, 0)) != listOf(1, 3, 0, 2)) { println("NAPAKA: manjsi torrenti (do 12 GB) naprej, red znotraj skupine ostane"); napak++ }
        if (MagnetPravila.manjseNaprej(listOf(2.0, 20.0), listOf(2, 0)) != listOf(1, 0)) { println("NAPAKA: mrtev torrent (razred sejalcev 2) ostane za zivim, tudi ce je manjsi"); napak++ }
        if (MagnetPravila.manjseNaprej(listOf(0.0, 8.0), listOf(0, 0)) != listOf(1, 0)) { println("NAPAKA: neznana velikost ni med majhnimi"); napak++ }
        if (MagnetPravila.manjseNaprej(listOf(5.0, 20.0), listOf(0, 0)) != listOf(0, 1)) { println("NAPAKA: ze urejeno ostane"); napak++ }
        if (MagnetPravila.ROK_DRUGE_NAPRAVE_MS > 20_000L) { println("NAPAKA: druge naprave cakamo najvec 20 s"); napak++ }
        if (MagnetPravila.NAJVEC_HKRATI != 3 || MagnetPravila.NAJVEC_HKRATI != MagnetPravila.NAJVEC_REZERVNIH_TORRENTOV + 1) { println("NAPAKA: tekma 3 torrentov = prvi + rezervni"); napak++ }
        val tek = setOf("aa", "bb", "cc")
        if (!MagnetPravila.poraznikZaBrisanje("BB", tek, "aa", false, false)) { println("NAPAKA: poraznik se odstrani"); napak++ }
        if (MagnetPravila.poraznikZaBrisanje("aa", tek, "aa", false, false)) { println("NAPAKA: zmagovalec se ne odstrani"); napak++ }
        if (MagnetPravila.poraznikZaBrisanje("dd", tek, "aa", false, false)) { println("NAPAKA: torrent zunaj tekme se ne dotakne"); napak++ }
        if (MagnetPravila.poraznikZaBrisanje("bb", tek, "aa", true, false) || MagnetPravila.poraznikZaBrisanje("bb", tek, "aa", false, true)) { println("NAPAKA: dokoncan ali obdrzan se ne brise"); napak++ }
        if (MagnetPravila.NAJVEC_REZERVNIH_TORRENTOV < 1) { println("NAPAKA: ce prvi torrent nikjer ne steče, se poskusi vsaj se en torrent"); napak++ }
        if (MagnetPravila.rokPomocnika(0) != 20_000L || MagnetPravila.rokPomocnika(1) != 10_000L) { println("NAPAKA: roka 20 s in 10 s"); napak++ }
        if (MagnetPravila.rokPomocnika(0) + MagnetPravila.rokPomocnika(1) > 30_000L) { println("NAPAKA: skupni rok pomocnikov"); napak++ }
    }
    // Izbira pomocnika: ima ze film > najvec proste moci, a pomocnik, ki je v tej seji ze odpovedal, gre na konec; nikoli prazna izbira, ce je kdo na voljo.
    run {
        val proste = mapOf("test" to 0.9, "prenosnik" to 0.4)
        if (MagnetPravila.izberiPomocnika(listOf("test", "prenosnik"), setOf("prenosnik"), emptySet(), proste) != "prenosnik") { println("NAPAKA: kdor film ze ima, ima prednost"); napak++ }
        if (MagnetPravila.izberiPomocnika(listOf("test", "prenosnik"), emptySet(), emptySet(), proste) != "test") { println("NAPAKA: brez drugih razlogov najvec proste moci"); napak++ }
        if (MagnetPravila.izberiPomocnika(listOf("test", "prenosnik"), emptySet(), setOf("test"), proste) != "prenosnik") { println("NAPAKA: pomocnik, ki je odpovedal, ni prvi"); napak++ }
        if (MagnetPravila.izberiPomocnika(listOf("test"), emptySet(), setOf("test"), proste) != "test") { println("NAPAKA: edini pomocnik se vedno poskusi"); napak++ }
        if (MagnetPravila.izberiPomocnika(emptyList(), emptySet(), emptySet(), proste) != null) { println("NAPAKA: brez pomocnikov ni izbire"); napak++ }
    }
    // 13. 12. 2026: sledilniki magneta + privzeti; dolg rok branja samo za lokalni tok torrenta.
    run {
        val h = "a".repeat(40)
        val m = MagnetPravila.zSledilniki("magnet:?xt=urn:btih:$h&tr=udp%3A%2F%2Fmrtev.example.com%3A1%2Fa", listOf("udp://zivi.example.com:2/b"))
        if (!(m.contains("mrtev.example.com") && m.contains("zivi.example.com"))) { println("NAPAKA: sledilniki magneta in privzeti skupaj: $m"); napak++ }
        if (m.indexOf("mrtev") > m.indexOf("zivi")) { println("NAPAKA: magnetovi imajo prednost"); napak++ }
        if (MagnetPravila.zSledilniki("magnet:?xt=urn:btih:$h&tr=udp%3A%2F%2Fa.example.com%3A1%2Fa", listOf("udp://a.example.com:1/a")).split("&tr=").size != 2) { println("NAPAKA: podvojen sledilnik"); napak++ }
        if (!MagnetPravila.jeLokalniTorrentTok("http://127.0.0.1:41234/t/abc")) { println("NAPAKA: lokalni tok torrenta"); napak++ }
        if (MagnetPravila.jeLokalniTorrentTok("http://127.0.0.1:8080/video.mp4") || MagnetPravila.jeLokalniTorrentTok("https://x.example/t/a")) { println("NAPAKA: tuj tok ni torrent"); napak++ }
    }
    if (!MagnetPravila.preklopiNaTv(true, false)) { println("NAPAKA: tok ne tece, TV mora predvajati sam"); napak++ }
    if (MagnetPravila.preklopiNaTv(true, true) || MagnetPravila.preklopiNaTv(false, false)) { println("NAPAKA: brez preklopa, ce tece ali ce je uporabnik zamenjal vsebino"); napak++ }
    if (napak == 0) println("MagnetPravilaTest: OK") else { println("Napak: $napak"); System.exit(1) }
}
