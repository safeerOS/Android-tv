package si.safeer.tv.os

/** Pregled TV 242 (D3): cista pravila varnosti Sporocil (nezaupano telo pisma, naslov streznika). Preizkus: tests/SporocilaVarnostPravilaTest.kt. */
object SporocilaVarnostPravila {
    private val RX_ZACETEK = Regex("(?i)<(script|style)\\b")

    /**
     * Telo pisma brez skript in slogov; vhod je nezaupan. En prehod: prejsnji `(?is)<(script|style)\\b.*?</\\1>` je bil nad
     * oznako brez zakljucka kvadraticen (vsaka oznaka je iskala zakljucek do konca). Oznaka brez zakljucka ostane (kot prej).
     */
    fun brezSkript(h: String): String {
        val izhod = StringBuilder(h.length)
        val brezZakljucka = HashSet<String>()
        var i = 0
        while (true) {
            val m = RX_ZACETEK.find(h, i) ?: break
            val ime = m.groupValues[1].lowercase()
            val konec = if (ime in brezZakljucka) -1 else h.indexOf("</$ime>", m.range.last + 1, ignoreCase = true)
            if (konec < 0) {
                brezZakljucka.add(ime)
                izhod.append(h, i, m.range.last + 1); i = m.range.last + 1
            } else {
                izhod.append(h, i, m.range.first).append(' '); i = konec + ime.length + 3
            }
        }
        return izhod.append(h, i, h.length).toString()
    }

    /** Http je dovoljen samo za lokalni streznik: localhost ali naslov IPv4 127.x.x.x (ne ime, ki se zacne z 127.). */
    fun jeLokalniHttp(gostitelj: String): Boolean {
        if (gostitelj == "localhost") return true
        val d = gostitelj.split('.')
        return d.size == 4 && d[0] == "127" && d.all { it.length in 1..3 && it.all(Char::isDigit) && it.toInt() <= 255 }
    }
}
