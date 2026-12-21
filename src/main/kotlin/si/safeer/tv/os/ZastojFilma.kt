package si.safeer.tv.os

/**
 * Lastnik 21. 12. 2026 (TV, film 4K): vir je posiljal pocasneje, kot film tece. To ni napaka toka, zato je predvajalnik
 * cakal brez konca, ceprav je imel rezervne tokove. Steje cakanje med predvajanjem; cista logika, samo glavna nit.
 */
class ZastojFilma {
    private val postanki = ArrayList<LongArray>()   // zacetek, konec
    private var od = -1L
    private var odlog = 0L

    fun zacetek(zdajMs: Long) { if (od < 0L) od = zdajMs }

    /** [premor] = ustavil je uporabnik; odlog po previjanju ostane za cakanje po premoru. */
    fun konec(zdajMs: Long, premor: Boolean = false) {
        if (od >= 0L && zdajMs > od + odlog) postanki.add(longArrayOf(od + odlog, zdajMs))
        od = -1L
        if (!premor) odlog = 0L
    }

    /** Nova vsebina. */
    fun pocisti() { postanki.clear(); od = -1L; odlog = 0L }

    /** Cakanje po previjanju je pricakovano (torrent, Usenet): prvih [ODLOG_MS] ne steje. */
    fun previjanje() { pocisti(); odlog = ODLOG_MS }

    /** Film je v zadnjih [OKNO_MS] skupaj stal vsaj [MEJA_MS]. */
    fun menjaj(zdajMs: Long): Boolean {
        val okno = zdajMs - OKNO_MS
        postanki.removeAll { it[1] <= okno }
        val prej = postanki.sumOf { it[1] - maxOf(it[0], okno) }
        return prej + (if (od >= 0L) maxOf(0L, zdajMs - od - odlog) else 0L) >= MEJA_MS
    }

    companion object {
        private const val OKNO_MS = 180_000L
        private const val MEJA_MS = 15_000L
        private const val ODLOG_MS = 30_000L

        /** Indeks rezerve za pocasen tok [naslov]: prva z drugega streznika, sicer prva; -1 = rezerv ni. */
        fun rezerva(naslov: String, rezerve: List<String>): Int {
            fun streznik(u: String) = u.substringAfter("://").substringBefore('/').lowercase()
            return rezerve.indexOfFirst { streznik(it) != streznik(naslov) }.let { if (it < 0) rezerve.lastIndex.coerceAtMost(0) else it }
        }
    }
}
