package si.safeer.tv.os

/**
 * Zetoni huba v Keystore (pregled D1, najdba 16, odlocitev lastnika): zeton se nikoli ne hrani v besedilu. Obstojeci
 * zetoni v navadnih SharedPreferences se ob prvem branju ENKRAT prepisejo: zapis, preverba z branjem nazaj in sele nato
 * brisanje starega. Ce karkoli odpove, se stari zeton izbrise in poverilnice ni (ponovna seznanitev), zeton pa ne ostane
 * v besedilu. Brez Androida: [Shramba] in [Sifra] sta vmesnika (preizkus: tests/ZetonPravilaTest.kt).
 */
object ZetonPravila {
    interface Shramba { fun beri(kljuc: String): String?; fun pisi(kljuc: String, vrednost: String): Boolean; fun odstrani(kljuc: String) }
    /**
     * [ime] gre kot pridruzeni podatek (zapis ene vrednosti ni mogoce prestaviti pod drugo ime). Null = ne uspe.
     * [zacasna]: ali je ZADNJA napaka dokazano zacasna (npr. Keystore se ni pripravljen). Privzeto false = trajna: kjer
     * razvrstitev ni zanesljiva, napako stejemo za trajno (varnost pred udobjem, odlocitev lastnika 13. 12. 2026).
     */
    interface Sifra {
        fun sifriraj(ime: String, besedilo: String): String?
        fun desifriraj(ime: String, sifrat: String): String?
        fun zacasna(): Boolean = false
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
        if (poskusi(sh, sifra, novo, golo)) { sh.odstrani(staro); sh.odstrani(stevec(novo)); return golo }
        sh.odstrani(novo)
        if (sifra.zacasna()) {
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
        val shranjeno = poskusi(sh, sifra, novo, zeton)
        if (!shranjeno) sh.odstrani(novo)
        sh.odstrani(staro); sh.odstrani(stevec(novo))
        return shranjeno
    }

    private fun poskusi(sh: Shramba, sifra: Sifra, novo: String, zeton: String): Boolean {
        val s = try { sifra.sifriraj(novo, zeton) } catch (_: Exception) { null }
        return s != null && sh.pisi(novo, s) && sh.beri(novo)?.let { sifra.desifriraj(novo, it) } == zeton
    }
}
