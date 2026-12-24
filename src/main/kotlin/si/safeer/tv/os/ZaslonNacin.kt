package si.safeer.tv.os

/**
 * Cista pravila za nacin zaslona racunalnika (lastnik 17. 12. 2026): uporabnik izbere, ali naprava kaze isto kot
 * monitor, je dodatni zaslon racunalnika ali kaze Linin zaslon (kjer Lina dela, medtem ko uporabnik dela na monitorju).
 * Brez Androida, da se da preizkusiti na JVM.
 *
 * Nacin ponudimo samo racunalniku, ki ga oglasi v seznamu naprav; nikoli tihega preklopa na monitor: ce racunalnik
 * nacina ne potrdi, uporabnik izve razlog in sam izbere »isto kot na monitorju«.
 */
object ZaslonNacin {
    enum class Nacin(val ime: String) { MONITOR("monitor"), DODATNI("extend"), LINA("lina") }

    enum class Napaka { DODATNI_NI_NAMESCEN, DODATNI_NI_USPEL, LINA_NI_VKLOPLJENA, LINA_NI_KROG }

    /** Zmoznosti racunalnika v seznamu naprav (ista prijava kot "desktop"). */
    const val ZM_DODATNI = "screen.extend"
    const val ZM_LINA = "screen.lina"

    /** Polji zahteve screen.start: [screen] in "extend". */
    data class Zahteva(val screen: String, val extend: Boolean)

    fun izImena(ime: String?): Nacin = Nacin.values().firstOrNull { it.ime == ime } ?: Nacin.MONITOR

    /** Kaj ponudimo. Linin zaslon sme gledati samo naprava iz ozjega kroga (lastnik 17. 12. 2026). */
    fun naVoljo(zmoznosti: Collection<String>, vKrogu: Boolean): List<Nacin> = listOfNotNull(
        Nacin.MONITOR,
        Nacin.DODATNI.takeIf { ZM_DODATNI in zmoznosti },
        Nacin.LINA.takeIf { ZM_LINA in zmoznosti && vKrogu })

    /** Izbran nacin, ce ga racunalnik se ponuja; sicer monitor (starejsi racunalnik novih polj ne sme dobiti). */
    fun veljaven(nacin: Nacin, zmoznosti: Collection<String>, vKrogu: Boolean): Nacin =
        if (nacin in naVoljo(zmoznosti, vKrogu)) nacin else Nacin.MONITOR

    /** [cilj] je "desktop" ali "apps" (locen zaslon programov, ki nacina ne pozna). */
    fun zahteva(nacin: Nacin, cilj: String): Zahteva = when {
        cilj != "desktop" -> Zahteva(cilj, false)
        nacin == Nacin.LINA -> Zahteva("lina", false)
        else -> Zahteva("desktop", nacin == Nacin.DODATNI)
    }

    /** Koda zavrnitve racunalnika za zahtevani nacin; null = ni napaka nacina (obicajna pot). */
    fun napaka(nacin: Nacin, koda: String): Napaka? = when (nacin) {
        Nacin.DODATNI -> when (koda) {
            "ni_modula", "ni_knjiznice" -> Napaka.DODATNI_NI_NAMESCEN
            "ni_monitorja", "ni_podaljsanja" -> Napaka.DODATNI_NI_USPEL
            else -> null
        }
        Nacin.LINA -> when (koda) {
            "ni_lininega_zaslona" -> Napaka.LINA_NI_VKLOPLJENA
            "ni_ozji_krog" -> Napaka.LINA_NI_KROG
            else -> null
        }
        Nacin.MONITOR -> null
    }

    /** Uspesen odgovor mora nacin potrditi ("extended" oz. "screen": "lina"); sicer bi uporabnik tiho gledal monitor. */
    fun preveri(nacin: Nacin, odgovorScreen: String, extended: Boolean): Napaka? = when (nacin) {
        Nacin.DODATNI -> if (extended) null else Napaka.DODATNI_NI_USPEL
        Nacin.LINA -> if (odgovorScreen == "lina") null else Napaka.LINA_NI_VKLOPLJENA
        Nacin.MONITOR -> null
    }

    /** Na Linin zaslon ne posiljamo miske, tipk ne ploscka: samo gledanje. */
    fun vnos(odgovorScreen: String): Boolean = odgovorScreen != "lina"

    /** Na Lininem zaslonu je kazalec v sliki; zmoznosti "kazalec" tam ne oglasimo (tudi z diagnostiko ne). */
    fun kazalecKotPodatek(nacin: Nacin): Boolean = nacin != Nacin.LINA

    /** Zmoznost "full-range" (racunalnik sme poslati polni razpon) oglasi samo TV: drugi dekoderji niso izmerjeni. */
    fun oglasiPolniRazpon(televizor: Boolean, sdk: Int): Boolean = televizor && sdk >= 24

    /**
     * Kljuci MediaFormat za tok, ki mu glava pove "full_range" (24. 12. 2026: oznako v toku TV prezre): polni razpon,
     * BT.601 (matrika graficne na racunalniku), SDR. Sicer prazno - dekoder ostane, kot je bil.
     */
    fun barve(polniRazpon: Boolean, sdk: Int): Map<String, Int> =
        if (polniRazpon && sdk >= 24) mapOf("color-range" to 1, "color-standard" to 4, "color-transfer" to 3) else emptyMap()
}
