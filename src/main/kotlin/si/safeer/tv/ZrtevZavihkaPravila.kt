package si.safeer.tv

/**
 * Kateri zavihek se zapre, ko jih je preveč (pregled 2.1.241, A4): doslej samo po nedavnosti, zato je odsel tudi zavihek, ki
 * predvaja, ali z neoddanim obrazcem. Cista odlocitev za [TabManager.sprostiProstor], preizkus tests/ZrtevZavihkaPravilaTest.kt.
 */
object ZrtevZavihkaPravila {
    /** [nedavnost]: mesto v seznamu nedavno uporabljenih (0 = najnovejsi), [Int.MAX_VALUE] = neznano (najstarejsi). [spi]: zavihek je zamrznjen. */
    class Kandidat(val id: String, val nedavnost: Int, val predvaja: Boolean, val umazanObrazec: Boolean, val spi: Boolean = false) {
        val zasciten: Boolean get() = predvaja || umazanObrazec
    }

    /** Najprej speci, nato najdlje neuporabljen med nezascitenimi; zasciteni se nikoli ne izberejo (null). */
    fun izberi(kandidati: List<Kandidat>): Kandidat? =
        kandidati.filter { !it.zasciten }.sortedWith(compareByDescending<Kandidat> { it.spi }.thenByDescending { it.nedavnost }).firstOrNull()

    /** Vsi kandidati so zasciteni: noben zavihek se ne zapre tiho, odprtje novega se zavrne z obvestilom. */
    fun zavrni(kandidati: List<Kandidat>): Boolean = kandidati.isNotEmpty() && kandidati.all { it.zasciten }
}
