package si.safeer.tv

/**
 * Kateri zavihek se zapre, ko jih je preveč (pregled 2.1.241, A4): doslej samo po nedavnosti, zato je odsel tudi zavihek, ki
 * predvaja, ali z neoddanim obrazcem. Cista odlocitev za [TabManager.sprostiProstor], preizkus tests/ZrtevZavihkaPravilaTest.kt.
 */
object ZrtevZavihkaPravila {
    /** [nedavnost]: mesto v seznamu nedavno uporabljenih (0 = najnovejsi), [Int.MAX_VALUE] = neznano (najstarejsi). */
    class Kandidat(val id: String, val nedavnost: Int, val predvaja: Boolean, val umazanObrazec: Boolean)

    /** Najdlje neuporabljen med nezascitenimi; ce so vsi zasciteni (omejitev RAM), najdlje neuporabljen med vsemi. */
    fun izberi(kandidati: List<Kandidat>): Kandidat? {
        val nezasciteni = kandidati.filter { !it.predvaja && !it.umazanObrazec }
        return (nezasciteni.ifEmpty { kandidati }).maxByOrNull { it.nedavnost }
    }
}
