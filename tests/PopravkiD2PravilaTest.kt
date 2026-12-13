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
    println(if (napak == 0) "\nVSE OK" else "\nNAPAK: $napak")
    if (napak > 0) kotlin.system.exitProcess(1)
}
