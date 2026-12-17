package si.safeer.tv.os

/**
 * Cista pravila: kaj naredi aplikacija z izidom sistemske prepoznave govora (glasovno iskanje v lupi).
 * Brez Androida, da se da preizkusiti na JVM. Prej je vsak izid razen uspeha s tekstom koncal tiho (lastnik 17. 12. 2026:
 * »ko mikrofon poslusa in koncam, ne naredi nic«): zdaj ima vsak izid ali iskanje ali vidno sporocilo; tih je samo preklic.
 */
object GlasPravila {
    sealed class Izid {
        data class Isci(val besedilo: String) : Izid()
        object Preklic : Izid()
        object NiRazumel : Izid()
        object Omrezje : Izid()
        object Mikrofon : Izid()
        object Napaka : Izid()
    }

    // Vrednosti iz android.speech.RecognizerIntent / Activity (ponovljene tu, da pravila ostanejo brez Androida).
    private const val RESULT_OK = -1
    private const val RESULT_CANCELED = 0
    private const val RESULT_NO_MATCH = 1
    private const val RESULT_SERVER_ERROR = 3
    private const val RESULT_NETWORK_ERROR = 4
    private const val RESULT_AUDIO_ERROR = 5

    fun izid(koda: Int, predlogi: List<String>?): Izid = when (koda) {
        RESULT_OK -> predlogi?.firstOrNull { it.isNotBlank() }?.let { Izid.Isci(it.trim()) } ?: Izid.NiRazumel
        RESULT_CANCELED -> Izid.Preklic
        RESULT_NO_MATCH -> Izid.NiRazumel
        RESULT_NETWORK_ERROR, RESULT_SERVER_ERROR -> Izid.Omrezje
        RESULT_AUDIO_ERROR -> Izid.Mikrofon
        else -> Izid.Napaka
    }

    private val NESPLETNA_SHEMA = Regex("\\b(file|about|javascript|content|data|intent|blob):", RegexOption.IGNORE_CASE)

    /**
     * Besedilo za brskalnik: izgovor ne sme odpreti lokalnih datotek ali notranjih strani (nevarna shema), ker uporabnik
     * besedila pred odprtjem ne vidi in ga lahko vrne tudi tuj prepoznavalnik. Taka shema postane iskanje (presledek
     * namesto dvopicja, povsod v nizu); domene in https ostanejo.
     */
    fun zaNavigacijo(besedilo: String): String {
        // Povsod v nizu, ne samo na zacetku: domaca stran brskalnika odreze besedilo do »?« in bi pustila shemo v repu.
        return NESPLETNA_SHEMA.replace(besedilo.trim()) { it.groupValues[1] + " " }
    }
}
