package si.safeer.tv

/**
 * Glasba v ozadju na telefonu in tablici (lastnik 20. 12. 2026). Brskalnik ob odhodu z zaslona utisa strani
 * (MainActivity.silenceBackgroundMedia); video YouTube, ki igra, zato prevzame GlasbaStoritev (storitev v ospredju z
 * obvestilom) od istega mesta. Storitev v ospredju sme zagnati samo vidna aktivnost, zato stanje beremo vnaprej (vsaki 2 s)
 * in odlocimo v onPause. Preizkus: tests/PredajaGlasbiPravilaTest.kt.
 */
object PredajaGlasbiPravila {
    /** Starejse stanje ne velja: uporabnik je medtem morda ustavil ali preskocil. */
    const val SVEZE_MS = 4_000L

    data class Stanje(val url: String, val mestoMs: Long, val casMs: Long)

    /** Odgovor skripta (sekunde predvajanja; -1 ali null = ne igra) v stanje; null, ce video ne igra. */
    fun izOdgovora(odgovor: String?, url: String, zdajMs: Long): Stanje? {
        val s = odgovor?.trim()?.toDoubleOrNull() ?: return null
        if (s.isNaN() || s < 0) return null
        return Stanje(url, (s * 1000).toLong(), zdajMs)
    }

    fun predaj(naDotik: Boolean, aplikacijaZZvokom: Boolean, jeVideoYoutube: Boolean, st: Stanje?, trenutniUrl: String?, zdajMs: Long): Boolean =
        naDotik && !aplikacijaZZvokom && jeVideoYoutube && st != null && st.url == trenutniUrl &&
            zdajMs - st.casMs in 0..SVEZE_MS

    /** Mesto za nadaljevanje: zadnje prebrano + cas od branja (najvec SVEZE_MS). */
    fun mesto(st: Stanje, zdajMs: Long): Long = st.mestoMs + (zdajMs - st.casMs).coerceIn(0, SVEZE_MS)
}
