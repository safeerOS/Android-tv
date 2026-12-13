package si.safeer.tv.os

/**
 * Zetoni huba v Keystore (pregled D1, najdba 16, odlocitev lastnika): zeton se nikoli ne hrani v besedilu. Obstojeci
 * zetoni v navadnih SharedPreferences se ob prvem branju ENKRAT prepisejo: zapis, preverba z branjem nazaj in sele nato
 * brisanje starega. Ce karkoli odpove, se stari zeton izbrise in poverilnice ni (ponovna seznanitev), zeton pa ne ostane
 * v besedilu. Brez Androida: [Shramba] in [Sifra] sta vmesnika (preizkus: tests/ZetonPravilaTest.kt).
 */
object ZetonPravila {
    interface Shramba { fun beri(kljuc: String): String?; fun pisi(kljuc: String, vrednost: String): Boolean; fun odstrani(kljuc: String) }
    /** [ime] gre kot pridruzeni podatek (zapis ene vrednosti ni mogoce prestaviti pod drugo ime). Null = ne uspe. */
    interface Sifra { fun sifriraj(ime: String, besedilo: String): String?; fun desifriraj(ime: String, sifrat: String): String? }

    /** Zeton ali null. [staro] je ime kljuca z zetonom v besedilu (migracija), [novo] ime kljuca s sifratom. */
    fun preberi(sh: Shramba, sifra: Sifra, staro: String, novo: String): String? {
        val sifrat = sh.beri(novo)
        if (sifrat != null) return sifra.desifriraj(novo, sifrat)   // neberljiv (razveljavljen kljuc): ponovna seznanitev
        val golo = sh.beri(staro) ?: return null
        val ok = shrani(sh, sifra, staro, novo, golo)
        return if (ok) golo else null
    }

    /** Shrani sifrirano; stari zapis v besedilu odstrani VEDNO (tudi ob neuspehu). Vrne, ali je zeton shranjen. */
    fun shrani(sh: Shramba, sifra: Sifra, staro: String, novo: String, zeton: String): Boolean {
        val s = try { sifra.sifriraj(novo, zeton) } catch (_: Exception) { null }
        val shranjeno = s != null && sh.pisi(novo, s) && sh.beri(novo)?.let { sifra.desifriraj(novo, it) } == zeton
        if (!shranjeno) sh.odstrani(novo)
        sh.odstrani(staro)
        return shranjeno
    }
}
