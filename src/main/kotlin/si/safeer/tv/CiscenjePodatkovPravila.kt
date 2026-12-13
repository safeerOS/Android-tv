package si.safeer.tv

/**
 * »Pocisti zgodovino« (pregled 2.1.241, B7): doslej je pobrisala samo tabelo zgodovine, piskotki in lokalna shramba so ostali, torej
 * so ostale tudi prijave (skupni TV). Zdaj potrditveno okno privzeto pobrise tudi podatke strani; uporabnik to lahko odkljuka.
 * Preizkus tests/CiscenjePodatkovPravilaTest.kt.
 */
object CiscenjePodatkovPravila {
    enum class Opravilo { ZGODOVINA, PISKOTKI, LOKALNA_SHRAMBA, SERVICE_WORKERJI, CACHE_STORAGE, PREDPOMNILNIK }

    /** Privzeto vkljuceno: na skupnem TV prijave ne smejo ostati po ciscenju. Besedilo ob kljukici pove, da gre za odjavo s strani. */
    const val PRIVZETO_TUDI_PODATKE = true

    fun opravila(tudiPodatke: Boolean): List<Opravilo> =
        if (tudiPodatke) listOf(Opravilo.ZGODOVINA, Opravilo.PISKOTKI, Opravilo.LOKALNA_SHRAMBA, Opravilo.SERVICE_WORKERJI, Opravilo.CACHE_STORAGE, Opravilo.PREDPOMNILNIK)
        else listOf(Opravilo.ZGODOVINA)

    /** Izvede vsa opravila; vrne tista, ki niso uspela ([izvajalec] vrne false ali vrze izjemo). Ostala se izvedejo do konca. */
    fun izvedi(tudiPodatke: Boolean, izvajalec: (Opravilo) -> Boolean): List<Opravilo> =
        opravila(tudiPodatke).filter { !(try { izvajalec(it) } catch (_: Throwable) { false }) }

    /** Kratka oznaka za obvestilo, kaj ni bilo pocisceno (angleska/slovenska skupna imena; ni po jezikih, ker gre za tehnicne izraze). */
    fun oznaka(o: Opravilo): String = when (o) {
        Opravilo.ZGODOVINA -> "history"
        Opravilo.PISKOTKI -> "cookies"
        Opravilo.LOKALNA_SHRAMBA -> "local storage"
        Opravilo.SERVICE_WORKERJI -> "service workers"
        Opravilo.CACHE_STORAGE -> "cache storage"
        Opravilo.PREDPOMNILNIK -> "cache"
    }
}
