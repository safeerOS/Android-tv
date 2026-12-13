package si.safeer.tv.os

/**
 * Zetoni huba v Keystore (pregled D1, najdba 16, odlocitev lastnika): zeton se nikoli ne hrani v besedilu. Obstojeci
 * zetoni v navadnih SharedPreferences se ob prvem branju ENKRAT prepisejo: zapis, preverba z branjem nazaj in sele nato
 * brisanje starega. Ce karkoli odpove, se stari zeton izbrise in poverilnice ni (ponovna seznanitev), zeton pa ne ostane
 * v besedilu. Brez Androida: [Shramba] in [Sifra] sta vmesnika (preizkus: tests/ZetonPravilaTest.kt).
 */
object ZetonPravila {
    interface Shramba { fun beri(kljuc: String): String?; fun pisi(kljuc: String, vrednost: String): Boolean; fun odstrani(kljuc: String) }
    enum class Napaka { TRAJNA, ZACASNA }

    /**
     * [ime] gre kot pridruzeni podatek (zapis ene vrednosti ni mogoce prestaviti pod drugo ime). Null = ne uspe.
     * [napaka]: razvrstitev ZADNJE napake (glej [razvrsti]); izrecno, brez privzete vrednosti.
     */
    interface Sifra {
        fun sifriraj(ime: String, besedilo: String): String?
        fun desifriraj(ime: String, sifrat: String): String?
        fun napaka(): Napaka
    }

    /**
     * Razvrstitev napake (odlocitev lastnika 13. 12. 2026), brez razclenjevanja besedila izjem: ZNANA trajna napaka
     * ([trajnaZnak], npr. KeyPermanentlyInvalidatedException, UnrecoverableKeyException) v verigi vzrokov -> TRAJNA; ocena
     * sistema ([sistem]: true = zacasna, false = trajna, null = brez ocene; samo kjer jo Android daje, API 33+) false -> TRAJNA;
     * vse ostalo (neznano) -> ZACASNA, a OMEJENO na [NAJVEC_ODLOZITEV] zagonov, zato napacna razvrstitev ne more skoditi.
     */
    fun razvrsti(e: Throwable?, trajnaZnak: (Throwable) -> Boolean, sistem: (Throwable) -> Boolean?): Napaka {
        val veriga = generateSequence(e) { it.cause }.take(6).toList()
        if (veriga.any(trajnaZnak)) return Napaka.TRAJNA
        if (veriga.firstNotNullOfOrNull { sistem(it) } == false) return Napaka.TRAJNA
        return Napaka.ZACASNA
    }

    /** Najvec toliko zagonov (procesov) se migracija odlozi; potem ponovna seznanitev, zeton ne ostane v besedilu za vedno. */
    const val NAJVEC_ODLOZITEV = 3
    /** Dnevnik odlozitve (BREZ zetona). */
    var dnevnik: (String) -> Unit = {}
    private val vZagonu = HashSet<String>()
    /** Za preizkus: nov zagon procesa. */
    fun novZagon() { synchronized(vZagonu) { vZagonu.clear() } }
    private fun stevec(novo: String) = novo + "_odlozeno"

    /** Zeton ali null. [staro] je ime kljuca z zetonom v besedilu (migracija), [novo] ime kljuca s sifratom. */
    fun preberi(sh: Shramba, sifra: Sifra, staro: String, novo: String): String? {
        val sifrat = sh.beri(novo)
        if (sifrat != null) return sifra.desifriraj(novo, sifrat)   // neberljiv (razveljavljen kljuc): ponovna seznanitev
        val golo = sh.beri(staro) ?: return null
        if (synchronized(vZagonu) { novo in vZagonu }) return golo   // v tem zagonu ze odlozeno: brez ponavljanja v zanki
        val napaka = poskusi(sh, sifra, novo, golo)
        if (napaka == null) { sh.odstrani(staro); sh.odstrani(stevec(novo)); return golo }
        sh.odstrani(novo)
        if (napaka == Napaka.ZACASNA) {
            val n = (sh.beri(stevec(novo))?.toIntOrNull() ?: 0) + 1
            if (n < NAJVEC_ODLOZITEV && sh.pisi(stevec(novo), n.toString())) {
                synchronized(vZagonu) { vZagonu.add(novo) }
                dnevnik("migracija zetona $novo odlozena (zacasna napaka, zagon $n od $NAJVEC_ODLOZITEV), zeton ostane na starem mestu")
                return golo
            }
            dnevnik("migracija zetona $novo ni uspela v $NAJVEC_ODLOZITEV zagonih: stari zapis izbrisan, potrebna ponovna seznanitev")
        } else dnevnik("migracija zetona $novo ni uspela (trajna napaka): stari zapis izbrisan, potrebna ponovna seznanitev")
        sh.odstrani(staro); sh.odstrani(stevec(novo))
        return null
    }

    /** Shrani sifrirano; stari zapis v besedilu odstrani VEDNO (tudi ob neuspehu). Vrne, ali je zeton shranjen. */
    fun shrani(sh: Shramba, sifra: Sifra, staro: String, novo: String, zeton: String): Boolean {
        val shranjeno = poskusi(sh, sifra, novo, zeton) == null
        if (!shranjeno) sh.odstrani(novo)
        sh.odstrani(staro); sh.odstrani(stevec(novo))
        return shranjeno
    }

    /** Null = uspeh; sicer razvrstitev napake (napaka same sifre po [Sifra.napaka]; pisanje/branje nazaj, ki odpove, je neznano = zacasna). */
    private fun poskusi(sh: Shramba, sifra: Sifra, novo: String, zeton: String): Napaka? {
        val s = try { sifra.sifriraj(novo, zeton) } catch (_: Exception) { null } ?: return sifra.napaka()
        if (!sh.pisi(novo, s)) return Napaka.ZACASNA
        return if (sh.beri(novo)?.let { sifra.desifriraj(novo, it) } == zeton) null else sifra.napaka()
    }
}
