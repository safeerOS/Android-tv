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

    println(if (napak == 0) "\nVSE OK" else "\nNAPAK: $napak")
    if (napak > 0) kotlin.system.exitProcess(1)
}
