package si.safeer.tv.scit

/**
 * F3 (neodvisni pregled 29. 11. 2026, enako kot Linux core/os_scit.py): krajevni program, ki poplavi Scit s poizvedbami za
 * imena pocasnega streznika, ne sme zasesti vseh mest za cakajoce poizvedbe - sicer Scit poizvedbe drugih programov zavrze,
 * sistem pa se po casovnem izteku obrne na drug streznik (mimo Scita). Zato ena domena nikoli ne zasede vec kot
 * [NAJVEC_NA_DOMENO] mest, ko je zasedenih vec kot [POLNO_DELEZ] vseh, pa samo [NAJVEC_NA_DOMENO_POLNO].
 * Ciste odlocitve brez Androida (tests/ScitMejeTest.kt).
 */
internal object ScitMeje {
    const val NAJVEC_NA_DOMENO = 128
    const val NAJVEC_NA_DOMENO_POLNO = 32
    const val POLNO_DELEZ = 0.75

    private val DRUGA_RAVEN = setOf("co", "com", "org", "net", "gov", "ac", "edu")

    /** Zadnji dve oznaki imena (pri co.uk, com.si ipd. tri). */
    fun kljucDomene(ime: String): String {
        val oznake = ime.lowercase().trimEnd('.').split('.').filter { it.isNotEmpty() }
        if (oznake.size >= 3 && oznake.last().length == 2 && oznake[oznake.size - 2] in DRUGA_RAVEN) {
            return oznake.takeLast(3).joinToString(".")
        }
        return oznake.takeLast(2).joinToString(".")
    }

    /** Ali sme domena z [naDomeno] ze cakajocimi dobiti se eno mesto, ko je skupaj zasedenih [skupaj] od [najvecSkupaj]. */
    fun sme(naDomeno: Int, skupaj: Int, najvecSkupaj: Int): Boolean {
        val polno = skupaj >= najvecSkupaj * POLNO_DELEZ
        return naDomeno < (if (polno) NAJVEC_NA_DOMENO_POLNO else NAJVEC_NA_DOMENO)
    }
}
