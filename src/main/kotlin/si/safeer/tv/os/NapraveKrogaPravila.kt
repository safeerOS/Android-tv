package si.safeer.tv.os

/**
 * Naloga 42 D (27. 10. 2026): Safeer Link na novem zaganjalniku - naprave ozjega kroga. Klik na napravo odpre gledanje
 * njenega zaslona in upravljanje z daljincem po ISTI poti kot kartica Zaslon na starem domacem zaslonu: racunalnik
 * (zmoznost »desktop«) v ZaslonActivity, naprava Android, ki deli zaslon, prek PovezaniZasloni (deljenje zaslona + vnos).
 *
 * Dovoljenja ozjega kroga se sinhronizirajo: »Vedno dovoli« za deljenje zaslona (ZaupanjeZaslona), ki ga uporabnik da na
 * eni svoji napravi, velja na vseh njegovih napravah v ozjem krogu brez ponovne potrditve - prek sifrirane poti
 * usklajevanja kljucev (secrets.sync, [UskladitevKljucevPravila.PREDPONA_ZAUPANJA]). Zunaj kroga nic: zaupanje se ne
 * poslje napravi zunaj kroga, ne sprejme od nje in ne velja za napravo, ki ni v krogu TE naprave. Besedilo dohodnega
 * sporocila (Safeer Chat, e-posta ...) nikoli ne podeli dostopa ([VIR_SPOROCILO]).
 * Ciste odlocitve (tests/NapraveKrogaPravilaTest.kt).
 */
object NapraveKrogaPravila {
    const val ZMOZNOST_RACUNALNIK = "desktop"

    const val POT_RACUNALNIK = "racunalnik"
    const val POT_DELI_ZASLON = "deli_zaslon"
    /** Naprava v krogu, ki zaslona ne deli: odpre se seznam naprav (Safeer Link), kjer je vse ostalo. */
    const val POT_NAPRAVE = "naprave"

    data class Naprava(val id: String, val ime: String, val zmoznosti: Set<String>, val taNaprava: Boolean, val vKrogu: Boolean,
                       val povezana: Boolean)

    /** Naprave za seznam: samo druge naprave v ozjem krogu; povezane prve, nato po imenu. */
    fun zaPrikaz(naprave: List<Naprava>): List<Naprava> =
        naprave.filter { it.vKrogu && !it.taNaprava }
            .distinctBy { it.id }
            .sortedWith(compareByDescending<Naprava> { it.povezana }.thenBy { it.ime.lowercase() })

    /**
     * Clani kroga, ki zdaj niso povezani, po en na kljuc: [clani] so (id, jedro kljuca, ime), [povezane] id-ji na zvezi,
     * [mojeJedro] ta naprava. Lastnik mora lahko odstraniti tudi napravo, ki je ni doma.
     */
    fun nedosegljive(clani: List<Triple<String, String, String>>, povezane: Set<String>, mojeJedro: String): List<Pair<String, String>> =
        clani.groupBy { it.second }
            .filter { (jedro, vsi) -> jedro != mojeJedro && vsi.none { it.first in povezane || it.first == jedro && jedro in povezane } &&
                povezane.none { it.startsWith(jedro) } }
            .map { (_, vsi) -> vsi.minByOrNull { it.first.length }!!.let { it.first to it.third.ifBlank { it.first } } }
            .sortedBy { it.second.lowercase() }

    /** Privzeto ime nasih aplikacij: »Safeer (model)«, »Safeer OS (model)« ...; zaklepaj je lahko odrezan. */
    private val RX_IME_APLIKACIJE = Regex("^Safeer(?: OS| Control| Link| TV)? \\((.+)$", RegexOption.IGNORE_CASE)

    /**
     * Kljuc fizicne naprave iz imena in vrste: vsaka aplikacija (in vsaka ponovna namestitev) ima svoj kljuc, zato je bil
     * isti telefon v seznamu veckrat pod razlicnimi imeni (lastnik 29. 12. 2026). Ime, ki ga je dal uporabnik, ostane celo.
     */
    fun kljucNaprave(ime: String, platforma: String): String {
        val model = RX_IME_APLIKACIJE.find(ime.trim())?.groupValues?.get(1)?.removeSuffix(")") ?: ime
        return model.trim().lowercase() + "|" + platforma
    }

    /**
     * Nedosegljive po ena vrstica na fizicno napravo z vsemi id-ji; izpadejo tiste, katerih naprava je ze povezana
     * ([povezane] kljuci iz [kljucNaprave]). Vnosi so (id, ime).
     */
    fun poNapravah(nedosegljive: List<Pair<String, String>>, povezane: Set<String>,
                   platforma: (String) -> String): List<Pair<List<String>, String>> =
        nedosegljive.groupBy { kljucNaprave(it.second, platforma(it.first)) }
            .filterKeys { it !in povezane }
            .map { (_, vsi) -> vsi.map { it.first } to (vsi.firstOrNull { it.second.startsWith("Safeer OS") } ?: vsi.first()).second }

    /** Pot ob kliku - ista kot kartica Zaslon (DomovActivity.odpriZaslon). [deliZaslon] = Daljinec.ZMOZNOST_DELI_ZASLON. */
    fun pot(zmoznosti: Set<String>, deliZaslon: String): String = when {
        ZMOZNOST_RACUNALNIK in zmoznosti -> POT_RACUNALNIK
        deliZaslon in zmoznosti -> POT_DELI_ZASLON
        else -> POT_NAPRAVE
    }

    // ------------------------------------------------------------------ sinhronizacija zaupanja v ozjem krogu

    /** Kanal, po katerem je zaupanje prislo: samo usklajevanje kljucev med potrjenimi napravami kroga. */
    const val VIR_USKLADITEV = "secrets.sync"
    /** Dohodno sporocilo (besedilo) - nikoli ne podeli dostopa. */
    const val VIR_SPOROCILO = "sporocilo"

    /** Jedro iz kljuca naprave (»n-« + 16 sestnajstiskih znakov, KrogZaupanja.idIzKljuca); stari id-ji brez kljuca ne. */
    private val RX_JEDRO = Regex("^n-[0-9a-f]{16}$")

    fun veljavnoJedro(jedro: String): Boolean = RX_JEDRO.matches(jedro)

    /**
     * Prejeto zaupanje za napravo [jedro] se uporabi samo: po usklajevanju kljucev, od posiljatelja v ozjem krogu te
     * naprave, za napravo, ki je TUDI v ozjem krogu te naprave, in nikoli za to napravo samo (sama sebi ne deli).
     * Odvzem (grob) velja pod istimi pogoji - naprava zunaj kroga zaupanja tu tako ali tako nima.
     */
    fun sprejmiZaupanje(vir: String, posiljateljVKrogu: Boolean, jedro: String, jedroVKrogu: Boolean, jedroJeTaNaprava: Boolean): Boolean =
        vir == VIR_USKLADITEV && posiljateljVKrogu && veljavnoJedro(jedro) && jedroVKrogu && !jedroJeTaNaprava

    /** Lastna zaupanja, ki gredo drugim napravam kroga: samo veljavna jedra naprav, ki so v ozjem krogu te naprave. */
    fun zaPoslati(vedno: Set<String>, vKrogu: (String) -> Boolean): Set<String> =
        vedno.filter { veljavnoJedro(it) && try { vKrogu(it) } catch (_: Throwable) { false } }.toSortedSet()
}
