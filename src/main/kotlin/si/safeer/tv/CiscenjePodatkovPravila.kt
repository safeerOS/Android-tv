package si.safeer.tv

/**
 * »Pocisti zgodovino« (pregled 2.1.241, B7): doslej je pobrisala samo tabelo zgodovine, piskotki in lokalna shramba so ostali, torej
 * so ostale tudi prijave (skupni TV). Zdaj potrditveno okno privzeto pobrise tudi podatke strani; uporabnik to lahko odkljuka.
 * Preizkus tests/CiscenjePodatkovPravilaTest.kt.
 */
object CiscenjePodatkovPravila {
    enum class Opravilo { ZGODOVINA, PISKOTKI, LOKALNA_SHRAMBA, PREDPOMNILNIK }

    /** Privzeto vkljuceno: na skupnem TV prijave ne smejo ostati po ciscenju. Besedilo ob kljukici pove, da gre za odjavo s strani. */
    const val PRIVZETO_TUDI_PODATKE = true

    fun opravila(tudiPodatke: Boolean): List<Opravilo> =
        if (tudiPodatke) listOf(Opravilo.ZGODOVINA, Opravilo.PISKOTKI, Opravilo.LOKALNA_SHRAMBA, Opravilo.PREDPOMNILNIK)
        else listOf(Opravilo.ZGODOVINA)
}
