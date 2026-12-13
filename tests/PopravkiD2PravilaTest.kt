package si.safeer.tv.os

/**
 * Popravki pregleda TV 2.1.242 (D2/D2c): radio z celim stevilom, podvojeni razdelki doka,
 * »1h30«, ne-ASCII stevke v id-ju, neznan pomnilnik, omejeno branje besedila, DEL na nadomestnem paru.
 * Vsak primer pade brez ustreznega popravka (preverjeno z umikom popravka).
 */
private var napak = 0

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) {
    if (pricakovano == dobljeno) println("  OK   $opis") else { println("  NAPAKA $opis (pricakovano=$pricakovano, dobljeno=$dobljeno)"); napak++ }
}

fun main() {
    println("== D2c 1: Radio 101 / 105 sta razlicni postaji ==")
    val k101 = OsPravila.kljucImenaPostaje("Radio 101")
    val k105 = OsPravila.kljucImenaPostaje("Radio 105")
    preveriEnako("Radio 101 != Radio 105", true, k101 != k105)
    preveriEnako("Radio 105 != Radio 1", true, k105 != OsPravila.kljucImenaPostaje("Radio 1"))
    preveriEnako("Radio 105 ni samo »radio«", true, k105 != "radio")
    preveriEnako("Radio 1 87: frekvenca se se vedno odreze", OsPravila.kljucImenaPostaje("Radio 1"), OsPravila.kljucImenaPostaje("Radio 1 87"))
    preveriEnako("Rock Radio 87 ostane rock (frekvenca)", OsPravila.kljucImenaPostaje("Rock Radio"), OsPravila.kljucImenaPostaje("Rock Radio 87"))

    println("== D2c 13: podvojeni razdelki doka ==")
    preveriEnako("mediji,mediji,splet brez podvojenih", 1, PokrajinaPravila.dokVrstniRed("mediji,mediji,splet").count { it == "mediji" })

    println("== D2c 18: »1h30« ==")
    preveriEnako("1h30 = 90", 90, OsPravila.minutIzOpisa("1h30"))
    preveriEnako("1h 56min ostane 116", 116, OsPravila.minutIzOpisa("1h 56min"))
    preveriEnako("2 h ostane 120", 120, OsPravila.minutIzOpisa("2 h"))

    println("== D2c 29: id z nelatinskimi stevkami ni IMDb ==")
    preveriEnako("tt + arabsko-indijske stevke", false, OsPravila.jeImdb("tt١٢٣"))
    preveriEnako("tt1234567 velja", true, OsPravila.jeImdb("tt1234567"))
    preveriEnako("idPodnapisov z nelatinskimi stevkami", null, OsPravila.idPodnapisov("tt١٢٣", 0, 0))

    println("== D2c 17: neznan pomnilnik ni »malo« ==")
    preveriEnako("0 od 0 = neznano, ne malo", false, OsPravila.maloPomnilnika(0, 0))
    preveriEnako("0 od 2730 = malo", true, OsPravila.maloPomnilnika(0, 2730))

    println("== D2 3: omejeno branje besedila ==")
    preveriEnako("majhen odgovor se prebere", "{\"a\":1}", OsPravila.beriBesedilo("{\"a\":1}".byteInputStream(), 1024))
    val prevelik = try { OsPravila.beriBesedilo(ByteArray(5000) { 'a'.code.toByte() }.inputStream(), 1024); false } catch (_: java.io.IOException) { true }
    preveriEnako("odgovor nad mejo je IOException", true, prevelik)

    println("== D2 7: ponudba z lokalnim zvokom se zavrne ==")
    preveriEnako("content://", true, OsPravila.jeLokalniZvok("content://media/1"))
    preveriEnako("file:", true, OsPravila.jeLokalniZvok("file:///sdcard/a.mp3"))
    preveriEnako("pot", true, OsPravila.jeLokalniZvok("/sdcard/a.mp3"))
    preveriEnako("https velja", false, OsPravila.jeLokalniZvok("https://192.0.2.10/a.mp3"))
    preveriEnako("prazno velja (datoteka na strezniku naprave)", false, OsPravila.jeLokalniZvok(""))

    println("== D2b 19: DEL na nadomestnem paru ==")
    preveriEnako("emoji = 2 enoti", 2, PokrajinaPravila.dolzinaZadnjegaZnaka("a😀"))
    preveriEnako("navaden znak = 1", 1, PokrajinaPravila.dolzinaZadnjegaZnaka("ab"))
    preveriEnako("prazno = 0", 0, PokrajinaPravila.dolzinaZadnjegaZnaka(""))
    preveriEnako("sam nadomestni del = 1", 1, PokrajinaPravila.dolzinaZadnjegaZnaka("\uDE00"))

    println("== odlocitve 13. 12.: mrtev kanal 3003/3004 ==")
    preveriEnako("3003 ni takoj mrtev", false, OsPravila.mrtevKanal(3003, 0))
    preveriEnako("3004 ni takoj mrtev", false, OsPravila.mrtevKanal(3004, 0))
    preveriEnako("3003 je negotov", true, OsPravila.negotovKanal(3003))
    preveriEnako("3002 ostane mrtev", true, OsPravila.mrtevKanal(3002, 0))
    preveriEnako("mrtev sele po zaporednih", true, OsPravila.mrtevPoNegotovih(OsPravila.NEGOTOVIH_ZA_MRTEV))

    println("== odlocitve 13. 12.: povezava odklepa ne na zasebnega gostitelja ==")
    preveriEnako("192.168 je zaseben", null, OsPravila.povezavaOdklepa("https://192.168.1.5/odkleni"))
    preveriEnako("10.x", null, OsPravila.povezavaOdklepa("http://10.0.0.2:8080/x"))
    preveriEnako("localhost", null, OsPravila.povezavaOdklepa("http://localhost/x"))
    preveriEnako("ime .local", null, OsPravila.povezavaOdklepa("https://tv.local/x"))
    preveriEnako("IPv6 literal", null, OsPravila.povezavaOdklepa("http://[::1]/x"))
    preveriEnako("potrjena lastna naprava velja", "http://192.168.1.5/x", OsPravila.povezavaOdklepa("http://192.168.1.5/x") { it == "192.168.1.5" })
    preveriEnako("javni gostitelj velja", "https://iptv.example/premium", OsPravila.povezavaOdklepa("https://iptv.example/premium"))
    preveriEnako("192.0.2.1 (TEST-NET) velja kot javni", "http://192.0.2.1/", OsPravila.povezavaOdklepa("http://192.0.2.1"))

    println("== odlocitve 13. 12.: naslovi IP (vsi javni) ==")
    fun ip(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
    preveriEnako("zasebni 172.16", false, OsPravila.jeJavniNaslovIp(ip(172, 16, 0, 1)))
    preveriEnako("172.32 javni", true, OsPravila.jeJavniNaslovIp(ip(172, 32, 0, 1)))
    preveriEnako("loopback", false, OsPravila.jeJavniNaslovIp(ip(127, 0, 0, 1)))
    preveriEnako("link-local", false, OsPravila.jeJavniNaslovIp(ip(169, 254, 1, 1)))
    preveriEnako("CGNAT", false, OsPravila.jeJavniNaslovIp(ip(100, 64, 0, 1)))
    preveriEnako("vsi javni, en zaseben = ni", false, OsPravila.vsiJavni(listOf(ip(8, 8, 8, 8), ip(10, 0, 0, 1))))
    preveriEnako("vsi javni", true, OsPravila.vsiJavni(listOf(ip(8, 8, 8, 8), ip(1, 1, 1, 1))))
    preveriEnako("prazen izid imenika ni javen", false, OsPravila.vsiJavni(emptyList()))
    val v6lo = ByteArray(16).also { it[15] = 1 }
    preveriEnako("::1", false, OsPravila.jeJavniNaslovIp(v6lo))
    preveriEnako("fd00::", false, OsPravila.jeJavniNaslovIp(ByteArray(16).also { it[0] = 0xfd.toByte() }))
    preveriEnako("::ffff:10.0.0.1", false, OsPravila.jeJavniNaslovIp(ByteArray(16).also { it[10] = 0xff.toByte(); it[11] = 0xff.toByte(); it[12] = 10; it[15] = 1 }))
    preveriEnako("2001:db8::1 javni", true, OsPravila.jeJavniNaslovIp(ByteArray(16).also { it[0] = 0x20; it[1] = 0x01; it[2] = 0x0d; it[3] = 0xb8.toByte(); it[15] = 1 }))

    println("== odlocitve 13. 12.: podnapis javnega dodatka ne na zasebni naslov ==")
    val zas = listOf(Triple("http://192.168.1.9/p.vtt", "en", false), Triple("https://subs.example/p.vtt", "en", false))
    preveriEnako("javni dodatek: samo javni gostitelj", listOf("https://subs.example/p.vtt"), OsPravila.podnapisiDodatka(zas, javniDodatek = true).map { it.url })
    preveriEnako("lokalni dodatek: oba", 2, OsPravila.podnapisiDodatka(zas, javniDodatek = false).size)

    println("== odlocitve 13. 12.: kljuc toka postaje obdrzi poizvedbo ==")
    preveriEnako("?station=a != ?station=b", true, OsPravila.kljucTokaPostaje("https://r.example/play?station=a") != OsPravila.kljucTokaPostaje("https://r.example/play?station=b"))
    preveriEnako("brez poizvedbe enako", "r.example/play", OsPravila.kljucTokaPostaje("https://www.r.example/play/"))

    println("== odlocitve 13. 12.: neuspeh iskanja posnetka najvec 1 dan ==")
    preveriEnako("po 2 dneh znova", true, OsPravila.poskusiZnovaIskanje(0L, 2 * 86_400_000L))
    preveriEnako("po 12 urah ne", false, OsPravila.poskusiZnovaIskanje(0L, 43_200_000L))

    println("== odlocitve 13. 12.: lupa »Weather Report« in »Mr.Robot« ==")
    preveriEnako("Weather Report gre v iskanje", LupaPravila.Ukaz(LupaPravila.ISCI, "Weather Report"), LupaPravila.razcleni("Weather Report"))
    preveriEnako("weather in Paris ostane vreme", LupaPravila.VREME, LupaPravila.razcleni("weather in Paris").vrsta)
    preveriEnako("vreme Maribor ostane vreme", LupaPravila.VREME, LupaPravila.razcleni("vreme Maribor").vrsta)
    preveriEnako("sam »weather« je vreme", LupaPravila.VREME, LupaPravila.razcleni("weather").vrsta)
    preveriEnako("Mr.Robot ni naslov", false, LupaPravila.jeNaslov("Mr.Robot"))
    preveriEnako("node.js ni naslov", false, LupaPravila.jeNaslov("node.js"))
    preveriEnako("safeer.si je naslov", true, LupaPravila.jeNaslov("safeer.si"))
    preveriEnako("example.com/pot je naslov", true, LupaPravila.jeNaslov("example.com/pot"))

    println(if (napak == 0) "\nVSE OK" else "\nNAPAK: $napak")
    if (napak > 0) kotlin.system.exitProcess(1)
}
