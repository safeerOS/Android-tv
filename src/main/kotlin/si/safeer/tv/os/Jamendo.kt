package si.safeer.tv.os

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Glasba z Jamenda (api.jamendo.com v3.0): skladbe neodvisnih izvajalcev, brez
 * oglasov. Pogoji API-ja: nekomercialna raba (Safeer), ob vsaki skladbi izvajalec, Jamendo in
 * povezava na stran skladbe; brez shranjevanja za poslusanje brez povezave.
 * Radio je v [Radio] (Jamendo radiji imajo pokvarjeno potrdilo).
 *
 * Ključ aplikacije (client_id) je javen - posilja se z vsako zahtevo. Skrivnega ključa ne rabimo.
 * Iskanje skladb po besedi in oznakah s tem ključem vrača prazen seznam (preverjeno 21. 9. 2026),
 * zato iscemo po izvajalcih; seznami so razvrsceni po priljubljenosti.
 */
object Jamendo {
    private const val OSNOVA = "https://api.jamendo.com/v3.0"
    private const val KLJUC = "8d37f069"

    /** Ena enota za predvajanje: skladba, radijska postaja, video ali datoteka z naprave. */
    data class Skladba(
        override val id: String,
        override val naslov: String,
        override val izvajalec: String,
        val slika: String,
        val zvok: String,
        val povezava: String,
        val radio: Boolean = false,
        /** Video (slika na zaslonu); pri PeerTubu je [zvok] prazen, dokler ga ne razresimo. */
        val video: Boolean = false,
        val mime: String = "",
        /** Streznik PeerTube, pri katerem vprasamo za datoteko videa. */
        val streznik: String = "",
        /** Kanal PeerTube (ime@streznik) za "se s tega kanala"; znan po razresitvi. */
        val kanal: String = "",
        /** Strukturirani podatki spletnega vira (schema.org/JSON-LD), kadar jih stran objavi. */
        val mediaType: String = "",
        val genres: List<String> = emptyList(),
        val year: Int = 0,
        val season: Int = 0,
        val episode: Int = 0,
        val imdbId: String = "",
        val tmdbId: String = "",
        /** Najvisja kakovost, ki jo vir izrecno objavi (npr. 1080 ali 2160); 0 pomeni neznano. */
        val quality: Int = 0,
        /** Ocena vsebine, ce jo spletna aplikacija objavi; 0 pomeni neznano. */
        val rating: Double = 0.0,
        /** Stevilo glasov za oceno (npr. IMDb), ce vir to objavi; 0 pomeni neznano. */
        val imdbVotes: Int = 0,
        /** Jezik vsebine (ISO 639); prazen pomeni, da ga vir ne objavi. */
        val language: String = "",
        /** Podnapisi ob videu (datoteke z naprave ali iz istega torrenta). */
        val podnapisi: List<Podnapisi.Podnapis> = emptyList(),
        /** Cas zadnjega videvanja tega naslova v katalogu spletnega vira. */
        override val zadnjiVideni: Long = 0L,
        /** Ime izdaje (Usenet: ime NZB/izdaje, debrid: filename iz behaviorHints). */
        val imeDatoteke: String = "",
    ) : DomovVrsticePravila.Naslov, KatalogPravila.Naslov {
        override val zvrsti: List<String> get() = genres
        override fun sCasom(cas: Long): KatalogPravila.Naslov = copy(zadnjiVideni = cas)
    }

    data class Izvajalec(val id: String, val ime: String, val slika: String)

    /**
     * Najbolj poslusane skladbe (razvrscene po priljubljenosti). [jezik] (ISO 639-1) = samo skladbe z besedilom v tem
     * jeziku (Jamendo jih izbere sam; preverjeno 4. 10. 2026).
     */
    fun priljubljene(stevilo: Int = 48, jezik: String = ""): List<Skladba> {
        val poizvedba = "order=popularity_total&limit=$stevilo" + jezikPoizvedbe(jezik)
        // Jamendo obcasno vrne prazen seznam (preverjeno na tablici 21. 9. 2026); drugi poskus ga dobi.
        return skladbe(poizvedba).ifEmpty { Thread.sleep(800); skladbe(poizvedba) }.distinctBy { it.id }.take(stevilo)
    }

    /**
     * Stran skladb po poslusanosti: [zvrst] (oznaka Jamenda, prazno = vse), [jezik] besedila (ISO 639-1, prazno = vsi),
     * [odmik] = koliko skladb preskociti. Za mrezo Glasbe z izbirama zvrsti in jezika.
     */
    // Zunanji pregled Glasbe 3. 11. 2026: »Najnovejse« vprasa Jamendo po datumu izida (releasedate_desc) - prej je samo
    // preuredil nalozene popularne skladbe.
    // Dodatki Stremio ostanejo kot doslej: protokol (catalog/{tip}/{id}/{extra}) pozna samo genre, skip in search, razvrstitve
    // po datumu izida ni - »Najnovejse« jih samo preuredi po letu.
    fun stran(zvrst: String, jezik: String, stevilo: Int, odmik: Int, najnovejse: Boolean = false): List<Skladba> =
        skladbe("order=${OsPravila.redJamenda(najnovejse)}&limit=$stevilo&offset=$odmik" + (if (zvrst.isNotBlank()) "&tags=${kodiraj(zvrst)}" else "") +
            jezikPoizvedbe(jezik)).distinctBy { it.id }

    /** Popularna glasba po zvrsti. Jamendo tags uporablja kot vsebinski signal; ce zvrst nima rezultatov, vrne prazen seznam. */
    fun poZvrsti(zvrst: String, stevilo: Int = 18, jezik: String = ""): List<Skladba> =
        try { skladbe("tags=${kodiraj(zvrst)}&order=popularity_total&limit=$stevilo" + jezikPoizvedbe(jezik)).distinctBy { it.id }.take(stevilo) }
        catch (_: Exception) { emptyList() }

    private val KODA_JEZIKA = Regex("^[a-z]{2}$")
    private fun jezikPoizvedbe(jezik: String) = if (KODA_JEZIKA.matches(jezik)) "&lang=$jezik" else ""

    /** Skladbe izvajalca, najbolj poslusane najprej. */
    fun odIzvajalca(id: String): List<Skladba> =
        skladbe("artist_id=${kodiraj(id)}&order=popularity_total&limit=48")

    /**
     * Iskanje dejanskih skladb. Jamendo pri nekaterih poizvedbah/kljucih vrne prazen
     * `namesearch`, zato poskusimo se splosni `search`. Rezultate zdruzimo po id-ju.
     * Tako razdelek Iskanje ne prikazuje samo izvajalcev, ampak tudi skladbe za predvajanje.
     */
    fun isciSkladbe(beseda: String, stevilo: Int = 36): List<Skladba> {
        val q = beseda.trim()
        if (q.length < 2) return emptyList()
        val poImenu = try { skladbe("namesearch=${kodiraj(q)}&order=popularity_total&limit=$stevilo") } catch (_: Exception) { emptyList() }
        if (poImenu.size >= stevilo) return poImenu.take(stevilo)
        val splosno = try { skladbe("search=${kodiraj(q)}&order=popularity_total&limit=$stevilo") } catch (_: Exception) { emptyList() }
        return (poImenu + splosno).distinctBy { it.id }.take(stevilo)
    }

    fun isciIzvajalce(beseda: String): List<Izvajalec> {
        val j = zahteva("/artists/?namesearch=${kodiraj(beseda)}&order=popularity_total&limit=36")
        val r = j.optJSONArray("results") ?: return emptyList()
        return (0 until r.length()).map { r.getJSONObject(it) }.map {
            Izvajalec(it.optString("id"), OsPravila.htmlBesedilo(it.optString("name")), it.optString("image"))
        }.filter { it.id.isNotBlank() && it.ime.isNotBlank() }
    }

    private fun skladbe(poizvedba: String): List<Skladba> {
        // musicinfo: jezik besedila skladbe (za filter po jeziku vsebine); instrumentalne ga nimajo.
        val r = zahteva("/tracks/?$poizvedba&audioformat=mp32&include=musicinfo").optJSONArray("results") ?: return emptyList()
        return (0 until r.length()).map { r.getJSONObject(it) }.map {
            // Katalog vrne imena HTML-kodirana (&amp;); na kartici so besedilo.
            Skladba(it.optString("id"), OsPravila.htmlBesedilo(it.optString("name")), OsPravila.htmlBesedilo(it.optString("artist_name")),
                it.optString("image").ifBlank { it.optString("album_image") }, it.optString("audio"),
                it.optString("shorturl").ifBlank { it.optString("shareurl") },
                language = it.optJSONObject("musicinfo")?.optString("lang").orEmpty().takeIf { j -> KODA_JEZIKA.matches(j) }.orEmpty())
        }.filter { it.zvok.startsWith("https://") }
    }

    private fun zahteva(pot: String): JSONObject {
        val locilo = if (pot.contains("?")) "&" else "?"
        val povezava = URL("$OSNOVA$pot${locilo}client_id=$KLJUC&format=json").openConnection() as HttpURLConnection
        povezava.connectTimeout = 10_000
        povezava.readTimeout = 15_000
        povezava.setRequestProperty("User-Agent", "SafeerOS")
        try {
            if (povezava.responseCode != 200) throw java.io.IOException("HTTP ${povezava.responseCode}")
            val telo = povezava.inputStream.bufferedReader().use { it.readText() }
            val j = JSONObject(telo)
            val glava = j.optJSONObject("headers")
            if (glava != null && glava.optString("status") != "success") throw java.io.IOException(glava.optString("error_message"))
            return j
        } finally {
            povezava.disconnect()
        }
    }

    /**
     * Slika (naslovnica) kot bajti; majhne slike, zato brez predpomnilnika na disku. Najvec [OsPravila.NAJVEC_SLIKA] -
     * prej brez meje (OutOfMemoryError na TV 28. 10. 2026: 64 MB za eno sliko).
     */
    fun bajti(naslov: String): ByteArray? = try {
        // Rezerva ima isto pravilo o naslovih kot SpletniVir.bajtiSlike: javni gostitelj ne vodi v domace omrezje.
        val p = PreusmeritevPravila.sledi(naslov,
            odpri = { n, _, _ ->
                OsPravila.preveriGostiteljaSlike(n)
                (URL(n).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 8_000; readTimeout = 10_000
                    setRequestProperty("User-Agent", "SafeerOS")
                }
            },
            koda = { k -> try { k.responseCode } catch (e: Exception) { k.disconnect(); throw e } },
            location = { k -> k.getHeaderField("Location") },
            zapri = { k -> k.disconnect() })
        try {
            if (p.responseCode != 200 || OsPravila.prevelikaNapoved(p.contentLengthLong)) null
            else p.inputStream.use { OsPravila.beriOmejeno(it, OsPravila.NAJVEC_SLIKA, p.contentLengthLong) }
        } finally { p.disconnect() }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }   // brez naslovnice, a aplikacija ne pade

    private fun kodiraj(s: String) = URLEncoder.encode(s, "UTF-8")
}
