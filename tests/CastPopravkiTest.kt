package si.safeer.tv.cast

// Pregled TV 242 (veja tv-242-pop-F): omejeno branje odgovora nezaupnega huba in strukturni preizkusi tistega, kar
// zahteva Android (storitve): preizkus bere izvorno kodo, kot DeljenjeZaslonaPotTest. Argumenti: HubPairing.kt,
// QrPrijavaActivity.kt, CastReceiverService.kt, ScitStoritev.kt.
fun main(args: Array<String>) {
    // 3, 8: meja velja za dolzino, ne za zacetek; presezek vrne null in ne bere naprej.
    check(OmejenoBranje.beri("{\"a\":1}".byteInputStream(), 100) == "{\"a\":1}")
    check(OmejenoBranje.beri(ByteArray(100) { 'x'.code.toByte() }.inputStream(), 100)?.length == 100)
    check(OmejenoBranje.beri(ByteArray(101) { 'x'.code.toByte() }.inputStream(), 100) == null)
    var prebrano = 0
    val neskoncen = object : java.io.InputStream() { override fun read(): Int { prebrano++; return 'x'.code } }
    check(OmejenoBranje.beri(neskoncen, 1000) == null)
    check(prebrano <= 1000 + 4096) { "prebrano $prebrano" }

    if (args.size < 4) { println("Uporaba: CastPopravkiTestKt <HubPairing.kt> <QrPrijavaActivity.kt> <CastReceiverService.kt> <ScitStoritev.kt>"); kotlin.system.exitProcess(2) }
    val pairing = java.io.File(args[0]).readText()
    val qr = java.io.File(args[1]).readText()
    val sprejemnik = java.io.File(args[2]).readText()
    val scit = java.io.File(args[3]).readText()
    fun telo(koda: String, glava: String): String {
        val z = koda.indexOf(glava); check(z >= 0) { "ni najdeno: $glava" }
        val odprt = koda.indexOf('{', z)
        var globina = 0
        for (i in odprt until koda.length) {
            if (koda[i] == '{') globina++
            if (koda[i] == '}') { globina--; if (globina == 0) return koda.substring(odprt, i + 1) }
        }
        error("neuravnotezeno: $glava")
    }

    val napake = ArrayList<String>()
    fun preveri(pogoj: Boolean, opis: String) { if (!pogoj) napake.add(opis) }

    // 3: HubPairing.post ne bere telesa brez meje.
    val post = telo(pairing, "private fun post(")
    preveri("body?.string()" !in post && "OmejenoBranje.beri" in post, "najdba 3: HubPairing.post bere odgovor brez meje")
    // 8: QR prijava: brez preusmeritev in z mejo.
    val klic = telo(qr, "private fun klic(")
    preveri("instanceFollowRedirects = false" in klic, "najdba 8: QrPrijava sledi preusmeritvam")
    preveri("readText()" !in klic && "OmejenoBranje.beri" in klic, "najdba 8: QrPrijava bere odgovor brez meje")
    // 4: prazna vstopnica ne sme pustiti sprejemnika brez ponovnega poskusa.
    val prazna = sprejemnik.substringAfter("if (vstopnica.isBlank()) {").substringBefore("val locilo")
    preveri("scheduleReconnect()" in prazna, "najdba 4: prazna vstopnica: brez ponovnega poskusa")
    // 9: branje tunela, ki vrne -1 (zaprt TUN), konca zanko in ne vrti procesorja.
    val zanka = telo(scit, "private fun zanka(")
    preveri(Regex("""if \(n < 0\) break""").containsMatchIn(zanka), "najdba 9: Scit: n < 0 ne konca zanke")
    if (napake.isNotEmpty()) { napake.forEach { println("NAPAKA: $it") }; error("CastPopravkiTest: ${napake.size} napak") }
    println("CastPopravkiTest: OK")
}
