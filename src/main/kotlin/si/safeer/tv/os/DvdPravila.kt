package si.safeer.tv.os

/** Cista pravila branja slike DVD (pregled D1, najdba 1). Preizkus: tests/DvdPravilaTest.kt. */
object DvdPravila {
    const val SEKTOR = 2048

    /** Koliko bajtov zapisa mape ISO9660 beremo: najvec 64 sektorjev. */
    fun dolzinaMape(velikost: Long): Int = minOf(velikost, 64L * SEKTOR).toInt()

    /** Ali sme branje sploh teci (DataSpec zavrne dolzino 0 in negativno; pokvarjen ISO ima lahko velikost mape 0). */
    fun smemBrati(dolzina: Int): Boolean = dolzina > 0
}
