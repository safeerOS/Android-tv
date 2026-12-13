// Media3: ResolvingDataSource in DefaultHttpDataSource sta oznacena kot @UnstableApi.
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package si.safeer.tv.os

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Uporabnikova spletna aplikacija kot vir Safeer Media: v njej poiscemo in predvajamo v nasem
 * predvajalniku, okno aplikacije se ne odpre. Brez receptov za posamezne strani:
 *  - iskanje najdemo po standardu OpenSearch (`<link rel="search">`) ali po iskalnem obrazcu strani;
 *  - zadetke preberemo z izrisane strani (povezave s sliko in naslovom);
 *  - neposreden tok najprej poiscemo v omejenem odgovoru HTTP, brez WebViewa;
 *  - nato tok ujame varcni [LahkaStran], polni brskalnik pa ostane zadnja moznost.
 * Zascitene vsebine ne odklepamo: kar se ne da predati Media3, predvaja stran sama, upravlja pa jo
 * nas predvajalnik ([SpletniIgralec]).
 */
object SpletniVir {
    private const val PREDPONA = "splet:"
    private const val NASTAVITVE = "safeer_mediji"
    private const val TAG = "SafeerSpletniVir"
    private const val KATALOG_VELJA_MS = 15 * 60 * 1000L
    private const val PRAZEN_KATALOG_VELJA_MS = 5 * 60 * 1000L
    private val glavna = Handler(Looper.getMainLooper())
    private val straniSlik = ConcurrentHashMap<String, String>()

    fun jeEnota(s: Jamendo.Skladba) = s.id.startsWith(PREDPONA)

    /** Enota za znano stran posnetka (uvozeni seznami predvajanja): enaka, kot jo da iskanje po spletnem viru. */
    fun enota(stran: String, naslov: String, izvajalec: String, slika: String, video: Boolean) =
        Jamendo.Skladba(PREDPONA + stran, naslov, izvajalec, slika, "", stran, video = video)

    // ------------------------------------------------------------------ iskanje

    /**
     * Vsi uporabnikovi viri; klice se z delovne niti, najdlje [rok] ms. API-ji (brez WebViewa) tecejo
     * hkrati, spletne aplikacije pa najvec dve naenkrat (televizor z 2 GB ne zmore sestih skritih
     * Chromiumov hkrati - 22. 9. 2026 so vsi potekli). Naslednji vir dobi le preostanek roka.
     */
    fun isciVse(a: Activity, viri: List<MedijskiViri.Vir>, beseda: String, rok: Long = 11_000): List<Pair<MedijskiViri.Vir, Jamendo.Skladba>> {
        val izid = java.util.Collections.synchronizedList(ArrayList<Pair<MedijskiViri.Vir, Jamendo.Skladba>>())
        val konec = System.currentTimeMillis() + rok
        val mesta = java.util.concurrent.Semaphore(2)
        val niti = viri.take(6).map { v -> Thread { try {
            if (v.tip == MedijskiViri.API) isciApi(a, v, beseda).forEach { izid.add(v to it) }
            else if (mesta.tryAcquire(konec - System.currentTimeMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                try {
                    val ostane = konec - System.currentTimeMillis()
                    if (ostane > 2_500) isci(a, v, beseda, ostane).forEach { izid.add(v to it) }
                } finally { mesta.release() }
            }
        } catch (_: Exception) { } }.apply { start() } }
        try { niti.forEach { it.join(rok + 500) } } catch (_: InterruptedException) { }
        return ArrayList(izid)
    }

    private fun isci(a: Activity, vir: MedijskiViri.Vir, beseda: String, rok: Long): List<Jamendo.Skladba> {
        val predloga = predloga(a, vir.naslov) ?: return emptyList()
        return beriStran(a, vir, predloga.replace("{searchTerms}", URLEncoder.encode(beseda, "UTF-8")), rok)
    }

    /**
     * Priljubljeno v uporabnikovih virih (gumb Video/Glasba brez iskanja): zacetna stran vsake spletne
     * aplikacije pokaze, kar je pri njej priljubljeno. Zdruzimo izmenicno, brez dvojnikov po naslovu;
     * vsaka enota ohrani oznako vira. Klice se z delovne niti.
     */
    fun priljubljeno(a: Activity, viri: List<MedijskiViri.Vir>, rok: Long = 15_000): List<Jamendo.Skladba> {
        val po = java.util.concurrent.ConcurrentHashMap<String, List<Jamendo.Skladba>>()
        val konec = System.currentTimeMillis() + rok
        // Android TV z malo pomnilnika: natanko en zacasni WebView naenkrat. Novejsi uporabnikovi
        // viri imajo prednost pri prvem branju; naslednja odprtja so hitra zaradi predpomnilnika.
        viri.filter { it.jeSplet }.takeLast(6).asReversed().forEach { v ->
            if (Thread.currentThread().isInterrupted) return@forEach
            val ostane = konec - System.currentTimeMillis()
            if (ostane < 700) return@forEach
            try {
                val enote = beriStran(a, v, v.naslov, ostane).map { it.copy(izvajalec = v.ime) }
                po[v.naslov] = enote
                android.util.Log.i(TAG, "vir=${v.ime}, enote=${enote.size}")
            } catch (e: Exception) {
                android.util.Log.w(TAG, "vir=${v.ime}, napaka=${e.javaClass.simpleName}")
            }
        }
        val seznami = viri.mapNotNull { po[it.naslov] }
        // Dvojnikov tu namenoma se ne zavrzemo. GlasbaActivity jih zdruzi po IMDb/TMDB oziroma
        // normaliziranem naslovu in letu, pri tem pa potrebuje vse kandidate, da lahko izbere
        // najkakovostnejsi vir. Enako stran istega vira vseeno obdrzimo samo enkrat.
        return (0 until (seznami.maxOfOrNull { it.size } ?: 0)).flatMap { i -> seznami.mapNotNull { it.getOrNull(i) } }
            .distinctBy { it.povezava }
    }

    /** Ocena kandidata za isto vsebino. Vec pomeni bolj neposreden, kakovosten in dobro opisan vir. */
    fun ocenaKandidata(s: Jamendo.Skladba): Int {
        val vse = (s.naslov + " " + s.povezava + " " + s.zvok).lowercase()
        val q = when {
            s.quality > 0 -> s.quality
            Regex("(?:2160p?|4k|uhd)").containsMatchIn(vse) -> 2160
            Regex("(?:1440p?|2k)").containsMatchIn(vse) -> 1440
            Regex("1080p?|full[- ]?hd|fhd").containsMatchIn(vse) -> 1080
            Regex("720p?|\bhd\b").containsMatchIn(vse) -> 720
            Regex("480p?|\bsd\b").containsMatchIn(vse) -> 480
            else -> 0
        }
        return q * 10 +
            (if (s.video) 1500 else 0) +
            (if (s.zvok.isNotBlank()) 900 else 0) +
            (if (s.mime.contains("dash") || s.mime.contains("mpegurl")) 500 else 0) +
            (if (s.povezava.startsWith("https://")) 120 else 0) +
            (if (s.imdbId.isNotBlank() || s.tmdbId.isNotBlank()) 90 else 0) +
            (if (s.mediaType.isNotBlank()) 60 else 0) +
            (if (s.slika.isNotBlank()) 30 else 0)
    }

    // Regularni izrazi so prevedeni enkrat (prej ob vsakem klicu: na televizorju je zdruzevanje 84 kartic
    // trajalo 4 s na glavni niti, ker je vsak par kartic na novo prevedel ~30 izrazov).
    private val RX_OKLEPAJI = Regex("(?i)\\[.*?\\]|\\(.*?\\)")
    private val RX_LETNICA = Regex("\\b(19|20)\\d{2}\\b")
    private val RX_SUM = Regex("(?i)\\b(4k|uhd|fhd|full.?hd|1080p?|720p?|hd|watch|online|official|music|video|videospot|audio|lyrics?|lyric|remastered|live|clip)\\b")
    private val RX_NEALFA = Regex("[^\\p{L}\\p{N}]")
    private val cistiNaslovi = android.util.LruCache<String, String>(4000)

    fun cistNaslov(t: String): String {
        cistiNaslovi.get(t)?.let { return it }
        val r = t.lowercase().replace(RX_OKLEPAJI, " ").replace(RX_LETNICA, "").replace(RX_SUM, "").replace(RX_NEALFA, "").trim()
        cistiNaslovi.put(t, r)
        return r
    }

    /** Ista povezava; vsebini brez povezave (vgrajeni kanali, posnetki z naprave) sta ista samo z istim id-jem. */
    private fun istiVir(a: Jamendo.Skladba, b: Jamendo.Skladba): Boolean =
        if (a.povezava.isBlank() || b.povezava.isBlank()) a.id == b.id else a.povezava == b.povezava

    /** Kanal v zivo: vgrajen (tv:) ali vnos dodatka vrste TV. */
    private fun jeKanal(s: Jamendo.Skladba) = s.id.startsWith("tv:") || Stremio.jeVZivo(s) || IptvSeznami.jeKanal(s)      // naloga 80: tudi kanal seznama IPTV
    private val kljuciKanalov = android.util.LruCache<String, String>(2000)
    private fun kljucKanala(ime: String): String = kljuciKanalov.get(ime) ?: KanaliPravila.kljucImena(ime).also { kljuciKanalov.put(ime, it) }

    fun zdruzljiva(a: Jamendo.Skladba, b: Jamendo.Skladba): Boolean {
        // Prazna povezava pri obeh NI ista vsebina: tako so se vsi vgrajeni kanali TV v zivo zlili v eno kartico.
        if (istiVir(a, b)) return true
        // Kanala v zivo sta ista samo z istim imenom ([KanaliPravila.kljucImena]): splosno ciscenje naslovov izenaci tudi
        // kanala, ki se locita po plusu ali besedi (izmerjeno 6. 10. 2026: dva razlicna kanala sta bila ena kartica).
        // Kanal se z drugo vsebino (film, posnetek) ne zdruzi.
        val kanalA = jeKanal(a)
        val kanalB = jeKanal(b)
        if (kanalA || kanalB) return kanalA && kanalB && kljucKanala(a.naslov) == kljucKanala(b.naslov)
        if (a.imdbId.isNotBlank() && b.imdbId.isNotBlank()) return a.imdbId.equals(b.imdbId, ignoreCase = true)
        if (a.tmdbId.isNotBlank() && b.tmdbId.isNotBlank()) return a.tmdbId.equals(b.tmdbId, ignoreCase = true)

        val aEp = if (a.season > 0 || a.episode > 0) "s${a.season}e${a.episode}" else ""
        val bEp = if (b.season > 0 || b.episode > 0) "s${b.season}e${b.episode}" else ""
        if (aEp.isNotBlank() && bEp.isNotBlank() && aEp != bEp) return false

        val ta = vrstaVsebine(a)
        val tb = vrstaVsebine(b)
        // Film in serija se nikoli ne združita med seboj ali z glasbo
        if (ta == FILM && tb != null && tb != FILM) return false
        if (tb == FILM && ta != null && ta != FILM) return false
        if (ta == SERIJA && tb != null && tb != SERIJA) return false
        if (tb == SERIJA && ta != null && ta != SERIJA) return false

        val na = cistNaslov(a.naslov)
        val nb = cistNaslov(b.naslov)
        val izvajalecA = cistNaslov(a.izvajalec)
        val izvajalecB = cistNaslov(b.izvajalec)

        val ujemataNaslov = (na.isNotBlank() && na == nb) ||
            (izvajalecA.isNotBlank() && cistNaslov("${a.izvajalec} ${a.naslov}") == nb) ||
            (izvajalecB.isNotBlank() && na == cistNaslov("${b.izvajalec} ${b.naslov}")) ||
            (izvajalecA.isNotBlank() && izvajalecB.isNotBlank() &&
             cistNaslov("${a.izvajalec} ${a.naslov}") == cistNaslov("${b.izvajalec} ${b.naslov}"))

        if (!ujemataNaslov) return false

        if (izvajalecA.isNotBlank() && izvajalecB.isNotBlank() && izvajalecA != izvajalecB) return false

        val ya = a.year
        val yb = b.year
        if (ya > 0 && yb > 0 && Math.abs(ya - yb) > 1) return false

        return true
    }

    fun najboljsiKandidati(v: List<Jamendo.Skladba>): List<Jamendo.Skladba> =
        v.distinctBy { it.povezava.ifBlank { "id:" + it.id } }.sortedByDescending(::ocenaKandidata)

    /** Stabilni kljuc iste vsebine med razlicnimi viri; epizod iste serije ne zdruzi med seboj. */
    fun kljucVsebine(s: Jamendo.Skladba): String {
        if (s.imdbId.isNotBlank()) return "imdb:${s.imdbId.lowercase()}"
        if (s.tmdbId.isNotBlank()) return "tmdb:${s.tmdbId}:${vrstaVsebine(s).orEmpty()}"
        val vrsta = vrstaVsebine(s)
        val krovnaVrsta = if (vrsta == VIDEOSPOT || !s.video) "glasba" else vrsta.orEmpty()
        val izvajalecDel = if (s.izvajalec.isNotBlank()) "${cistNaslov(s.izvajalec)}:" else ""
        val n = cistNaslov(s.naslov)
        val ep = if (s.season > 0 || s.episode > 0) ":s${s.season}e${s.episode}" else ""
        val y = if (s.year > 0) s.year.toString() else "?"
        return "$izvajalecDel$n:$y:$krovnaVrsta$ep"
    }

    /** Ena skupina na vsebino; znotraj skupine je najkakovostnejsi vir vedno prvi z zdruzenimi metapodatki. */
    /** Kljuci, po katerih se dve vsebini sploh lahko ujemata (isti pogoji kot v [zdruzljiva]); ostali pari se ne primerjajo. */
    private fun kljuciKandidata(s: Jamendo.Skladba): List<String> {
        val k = ArrayList<String>(5)
        k += if (s.povezava.isNotBlank()) "u:" + s.povezava else "id:" + s.id
        if (s.imdbId.isNotBlank()) k += "i:" + s.imdbId.lowercase()
        if (s.tmdbId.isNotBlank()) k += "t:" + s.tmdbId.lowercase()
        // Kanal v zivo se primerja samo s kanali z istim kljucem imena ([zdruzljiva]).
        if (jeKanal(s)) { k += "k:" + kljucKanala(s.naslov); return k }
        cistNaslov(s.naslov).takeIf { it.isNotBlank() }?.let { k += "n:$it" }
        if (s.izvajalec.isNotBlank()) cistNaslov("${s.izvajalec} ${s.naslov}").takeIf { it.isNotBlank() }?.let { k += "n:$it" }
        return k
    }

    /**
     * [stalne]: id-ji razlicic, ki so ze na zaslonu kot kartice - taka razlicica ostane glava svoje skupine
     * ([OsPravila.stalnaGlava]), da se kartica ne zamenja, ko je pozneje potrjena boljsa razlicica iste vsebine.
     */
    fun zdruziEnako(v: List<Jamendo.Skladba>, stalne: Set<String> = emptySet()): List<List<Jamendo.Skladba>> {
        val grupe = mutableListOf<MutableList<Jamendo.Skladba>>()
        val poKljucu = HashMap<String, MutableList<Int>>()   // kljuc -> indeksi grup, ki ga vsebujejo
        for (item in v) {
            val kljuci = kljuciKandidata(item)
            val kandidati = kljuci.flatMap { poKljucu[it].orEmpty() }.distinct()
            val obstojeca = kandidati.map { grupe[it] }.firstOrNull { g -> g.any { zdruzljiva(it, item) } }
            if (obstojeca != null) {
                if (obstojeca.none { istiVir(it, item) }) {
                    obstojeca.add(item)
                    val idx = grupe.indexOf(obstojeca)
                    for (k in kljuci) poKljucu.getOrPut(k) { ArrayList() }.let { if (idx !in it) it.add(idx) }
                }
            } else {
                grupe.add(mutableListOf(item))
                val idx = grupe.size - 1
                for (k in kljuci) poKljucu.getOrPut(k) { ArrayList() }.add(idx)
            }
        }
        return grupe.map { kandidati ->
            val urejeni = OsPravila.stalnaGlava(najboljsiKandidati(kandidati), stalne) { it.id }
            val glava = urejeni.first()
            val jeVideo = urejeni.any { it.video } || vrstaVsebine(glava) == FILM || vrstaVsebine(glava) == SERIJA
            val najboljsa = glava.copy(
                video = jeVideo,
                year = if (glava.year > 0) glava.year else urejeni.firstNotNullOfOrNull { it.year.takeIf { y -> y > 0 } } ?: 0,
                rating = if (glava.rating > 0.0) glava.rating else urejeni.firstNotNullOfOrNull { it.rating.takeIf { r -> r > 0.0 } } ?: 0.0,
                quality = maxOf(glava.quality, urejeni.maxOfOrNull { it.quality } ?: 0),
                genres = if (glava.genres.isNotEmpty()) glava.genres else urejeni.firstOrNull { it.genres.isNotEmpty() }?.genres ?: emptyList(),
                imdbId = glava.imdbId.ifBlank { urejeni.firstOrNull { it.imdbId.isNotBlank() }?.imdbId.orEmpty() },
                tmdbId = glava.tmdbId.ifBlank { urejeni.firstOrNull { it.tmdbId.isNotBlank() }?.tmdbId.orEmpty() },
                language = glava.language.ifBlank { urejeni.firstOrNull { it.language.isNotBlank() }?.language.orEmpty() },
                slika = glava.slika.ifBlank { urejeni.firstOrNull { it.slika.isNotBlank() }?.slika.orEmpty() },
                izvajalec = glava.izvajalec.ifBlank { urejeni.firstOrNull { it.izvajalec.isNotBlank() }?.izvajalec.orEmpty() },
                mediaType = if (urejeni.any { vrstaVsebine(it) == VIDEOSPOT }) "MusicVideo" else glava.mediaType
            )
            listOf(najboljsa) + urejeni.drop(1)
        }
    }

    private val RX_EPIZODA = Regex("(?i)s\\d{1,2}(?:e\\d{1,3})?|\\b(?:season|sezona|series)\\s*\\d+|\\b(?:episode|epizoda|del)\\s*\\d+")
    private val RX_FILM_URL = Regex("(?i)(?:^|[/_?&=.-])(?:movies?|films?|filmi)(?:[/_?&=.-]|$)")
    private val RX_SERIJA_URL = Regex("(?i)(?:^|[/_?&=.-])(?:tv|series|serie|serija|serije|shows?|watch[-_]?tv|tv[-_]?series|tv-?shows?|episodes?|epizod[ae]|seasons?|sezon[ae])(?:[/_?&=.-]|$)")
    private val RX_SPOT_URL = Regex("(?i)(?:^|[/_?&=.-])(?:music[-_ ]?videos?|videospoti?|official[-_ ]?videos?)(?:[/_?&=.-]|$)")
    private val RX_SPOT_NASLOV = Regex("(?i)\\bofficial (?:music )?video\\b|\\bvideospot\\b")
    private val RX_LETNICA_NASLOV = Regex("\\b(19\\d{2}|20\\d{2})\\b")
    private val RX_SEZONA_NASLOV = Regex("(?i)s\\d{1,2}|\\b(?:season|sezona)\\b")
    private val vrsteVsebine = android.util.LruCache<String, String>(4000)
    private const val NEZNANA = "\u0000"

    /** Film, serija ali videospot po standardnih oznakah in naslovu; null = ne vemo. Rezultat se hrani po vsebini. */
    fun vrstaVsebine(s: Jamendo.Skladba): String? {
        val kljuc = s.id + "\u0001" + s.povezava + "\u0001" + s.naslov + "\u0001" + s.mediaType + "\u0001" + s.season + "\u0001" + s.episode + "\u0001" + s.streznik + "\u0001" + s.video
        vrsteVsebine.get(kljuc)?.let { return if (it == NEZNANA) null else it }
        // Naloga 41: posnetek YouTube ali kanal v zivo ni film ne serija (videospot ostane videospot).
        val r = izracunajVrsto(s).let { v -> if ((v == FILM || v == SERIJA) && niFilmNiSerija(s)) null else v }
        vrsteVsebine.put(kljuc, r ?: NEZNANA)
        return r
    }

    /** Naloga 41 (lastnik 2. 11. 2026): YouTube posnetek ali kanal v zivo nikoli v Filmi | Serije. */
    fun niFilmNiSerija(s: Jamendo.Skladba): Boolean =
        OsPravila.niFilmNiSerija(if (Stremio.jeEnota(s)) Stremio.razstavi(s)?.third.orEmpty() else "", s.povezava, jeKanal(s))

    private fun izracunajVrsto(s: Jamendo.Skladba): String? {
        val u = s.povezava.lowercase()
        val n = s.naslov.lowercase()
        val peerTubeBrezEpizode = s.video && s.streznik.isNotBlank() && s.season <= 0 && s.episode <= 0 &&
            !RX_EPIZODA.containsMatchIn(u) && !RX_EPIZODA.containsMatchIn(n)
        when (s.mediaType.lowercase()) {
            "movie", "film" -> return FILM
            "tvseries", "tvseason", "tvepisode", "series" -> return if (peerTubeBrezEpizode) null else SERIJA
            "musicvideoobject", "musicvideo", "music video" -> return VIDEOSPOT
        }
        if (s.season > 0 || s.episode > 0) return SERIJA
        return when {
            // Izrecna pot za filme v URL (/movie/ ali /film/)
            RX_FILM_URL.containsMatchIn(u) -> FILM
            // Serije po domeni (watchseries), URL-ju (/tv/, /series/, /shows/) ali oznakah sezone/epizode
            u.contains("watchseries") || u.contains("watch-series") ||
                RX_SERIJA_URL.containsMatchIn(u) ||
                RX_EPIZODA.containsMatchIn(u) || RX_EPIZODA.containsMatchIn(n) -> if (peerTubeBrezEpizode) null else SERIJA
            // Videospoti po poti ali naslovu
            RX_SPOT_URL.containsMatchIn(u) || RX_SPOT_NASLOV.containsMatchIn(n) -> VIDEOSPOT
            // Filmi z letnico v naslovu (ob odsotnosti oznak sezone). Ne za PeerTube: tam je letnica v
            // naslovu predavanja ali posnetka ("What is TILvids? (2020)") in ne pomeni filma.
            s.streznik.isBlank() && RX_LETNICA_NASLOV.containsMatchIn(n) && !RX_SEZONA_NASLOV.containsMatchIn(n) -> FILM
            else -> null
        }
    }
    const val FILM = "film"
    const val SERIJA = "serija"
    const val VIDEOSPOT = "videospot"

    /** Groba, ponudniku neodvisna zvrst iz naslova/URL-ja. Vir ostane avtoriteta; ne ugibamo, ce ni signala. */
    fun zvrstVsebine(s: Jamendo.Skladba): String? {
        val strukturirana = s.genres.asSequence().map { it.lowercase() }.mapNotNull { g ->
            when {
                "comedy" in g || "komed" in g -> "Komedija"
                "horror" in g || "grozljiv" in g -> "Grozljivke"
                "drama" in g -> "Drama"
                "action" in g || "akcij" in g -> "Akcija"
                "fantasy" in g || "sci-fi" in g || "science fiction" in g || "fantast" in g -> "Fantastika"
                "crime" in g || "thriller" in g || "kriminal" in g -> "Kriminalke"
                "documentary" in g || "dokument" in g -> "Dokumentarci"
                "animation" in g || "anime" in g || "animacij" in g -> "Animacija"
                "family" in g || "druz" in g || "children" in g || "kids" in g -> "Druzinski"
                "romance" in g || "romantik" in g -> "Romantika"
                else -> null
            }
        }.firstOrNull()
        if (strukturirana != null) return strukturirana
        val t = (s.naslov + " " + s.povezava).lowercase()
        val zvrsti = listOf(
            "Komedija" to Regex("comedy|komedij|sitcom"),
            "Grozljivke" to Regex("horror|grozljiv|slasher"),
            "Drama" to Regex("drama|dramatic"),
            "Akcija" to Regex("action|akcij|martial"),
            "Fantastika" to Regex("fantasy|fantastik|sci[- ]?fi|science[- ]?fiction"),
            "Kriminalke" to Regex("crime|kriminal|detective|thriller"),
            "Dokumentarci" to Regex("documentary|dokumentar"),
            "Animacija" to Regex("animation|animated|anime|animacij"),
            "Druzinski" to Regex("family|druzinsk|kids|children"),
            "Romantika" to Regex("romance|romantic|romantik")
        )
        return zvrsti.firstOrNull { it.second.containsMatchIn(t) }?.first
    }

    @Volatile private var stariKatalogiPocisceni = false

    /**
     * Enkrat na proces: iz »safeer_mediji« odstrani kataloge, ki jih je tja pisala 0.5.96 in prej (»katalog<N>:« in
     * »katalog<N>_cas:«). Android jih potem ne drzi vec v pomnilniku in ne prepisuje ob vsaki spremembi (naloga 54).
     */
    private fun pocistiStareKataloge(c: Context) {
        if (stariKatalogiPocisceni) return
        stariKatalogiPocisceni = true
        try {
            val nast = c.getSharedPreferences(NASTAVITVE, Context.MODE_PRIVATE)
            val stari = nast.all.keys.filter { STARI_KATALOG.containsMatchIn(it) }
            if (stari.isNotEmpty()) {
                nast.edit().apply { stari.forEach { remove(it) } }.apply()
                android.util.Log.i(TAG, "iz nastavitev odstranjenih starih katalogov: ${stari.size}")
            }
        } catch (_: Exception) { }
    }

    private val STARI_KATALOG = Regex("^katalog\\d*(_cas)?:")

    @Synchronized
    private fun beriStran(a: Activity, vir: MedijskiViri.Vir, url: String, rok: Long): List<Jamendo.Skladba> {
        pocistiStareKataloge(a)
        val zapis = MedijskiPredpomnilnik.katalog(a, url)
        val shranjeno = zapis?.second
        val veljavnost = if (shranjeno != null && try { JSONArray(shranjeno).length() == 0 } catch (_: Exception) { false })
            PRAZEN_KATALOG_VELJA_MS else KATALOG_VELJA_MS
        if (zapis != null && shranjeno != null && System.currentTimeMillis() - zapis.first < veljavnost) {
            android.util.Log.i(TAG, "${URL(url).host}: predpomnilnik")
            return pretvori(vir, shranjeno)
        }
        val izid = AtomicReference("[]")
        val gotovo = CountDownLatch(1)
        val wv = AtomicReference<NevidniNajem?>()
        val brezPogleda = AtomicBoolean(false)
        val zacetek = System.currentTimeMillis()
        glavna.post {
            if (a.isFinishing) { gotovo.countDown(); return@post }
            val najem = nevidni(a) { brezPogleda.set(true); gotovo.countDown() }
            if (najem == null) { brezPogleda.set(true); gotovo.countDown(); return@post }
            val w = najem.pogled
            wv.set(najem)
            w.loadUrl(url)
            glavna.postDelayed({ wv.get()?.pogled?.evaluateJavascript(SOGLASJE_JS, null) }, 1_200)
            var prej = -1
            var mirujeOd = 0L
            fun poglej() {
                val ziv = wv.get()?.pogled ?: return
                ziv.evaluateJavascript(ZADETKI_JS) { r ->
                    val n = try { JSONArray(r ?: "[]").length() } catch (_: Exception) { 0 }
                    if (n > 0) izid.set(r)
                    val zdaj = System.currentTimeMillis()
                    if (n != prej) mirujeOd = zdaj else if (mirujeOd == 0L) mirujeOd = zdaj
                    // Dinamicna stran je pripravljena po 1,5 s brez spremembe stevila kartic,
                    // vendar nikoli ne cakamo dlje od roka.
                    if ((n > 0 && zdaj - mirujeOd >= 1_500) || (n == 0 && zdaj - mirujeOd >= 4_000) || zdaj - zacetek > rok - 700) {
                        // Prazen vir: ena vrstica v dnevnik, kje je stran obstala (soglasje, prijava, drugacna stran).
                        if (n == 0) ziv.evaluateJavascript("(function(){return location.href+' | '+document.readyState+' | a='+document.querySelectorAll('a[href]').length+' img='+document.images.length;})()") {
                            android.util.Log.i(TAG, "prazno: $it") }
                        gotovo.countDown()
                    }
                    else { prej = n; glavna.postDelayed({ poglej() }, 500) }
                }
            }
            glavna.postDelayed({ poglej() }, 1_500)
        }
        var prekinjeno = false
        try { gotovo.await(rok, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {
            prekinjeno = true
            Thread.currentThread().interrupt()
        }
        glavna.post { wv.getAndSet(null)?.let { odstrani(it, url) } }
        // Prekinjen pregled (uporabnik je zaprl ali zamenjal zaslon) ne sme zapisati praznega
        // predpomnilnika in nato nadaljevati skozi ostale vire.
        if (prekinjeno || brezPogleda.get()) return emptyList()
        val surovo = izid.get()
        val d = try { JSONArray(surovo) } catch (_: Exception) { return emptyList() }
        MedijskiPredpomnilnik.shraniKatalog(a, url, surovo)
        android.util.Log.i(TAG, "${java.net.URL(url).host}: ${d.length()} zadetkov v ${System.currentTimeMillis() - zacetek} ms")
        return pretvori(vir, surovo)
    }

    private fun pretvori(vir: MedijskiViri.Vir, surovo: String): List<Jamendo.Skladba> {
        val d = try { JSONArray(surovo) } catch (_: Exception) { return emptyList() }
        return (0 until d.length()).mapNotNull { d.optJSONObject(it) }.map { o ->
            val (surovNaslov, izvajalec) = Relevantnost.razdeli(o.optString("t"), "")
            // Odstranimo splosni SEO ovoj strani; uporabnik vidi naslov vsebine, ne spletnega oglasa.
            val naslov = surovNaslov
                .replace(Regex("(?i)^\\s*(watch|stream|play)\\s+"), "")
                .replace(Regex("(?i)\\s+(watch|stream)\\s+online(?:\\s+(?:HD|FHD|4K|UHD))?\\s*$"), "")
                .replace(Regex("(?i)\\s+online(?:\\s+(?:HD|FHD|4K|UHD))?\\s*$"), "")
                .trim().ifBlank { surovNaslov }
            val genres = o.optJSONArray("g")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) } } ?: emptyList()
            // Lena slika (YouTube) ali naslov strani namesto slike iz starega predpomnilnika: posnetek YouTuba dobi svojo slicico.
            val slika = OsPravila.slikaSpletnegaZadetka(o.optString("i"), o.optString("h"))
            if (slika.isNotBlank()) straniSlik[slika] = o.optString("h").ifBlank { vir.naslov }
            val sk = Jamendo.Skladba(PREDPONA + o.optString("h"), naslov, izvajalec.ifBlank { vir.ime }, slika, "",
                o.optString("h"), video = o.optBoolean("v"), mediaType = o.optString("mt"), genres = genres,
                year = o.optInt("y"), season = o.optInt("sn"), episode = o.optInt("en"),
                imdbId = o.optString("imdb"), tmdbId = o.optString("tmdb"),
                quality = o.optInt("q"), rating = o.optDouble("r"))
            val vrsta = vrstaVsebine(sk)
            val jeVideo = o.optBoolean("v") || vrsta == FILM || vrsta == SERIJA || vrsta == VIDEOSPOT ||
                vir.jePeerTube || sk.season > 0 || sk.episode > 0 || sk.quality > 0
            if (jeVideo != sk.video) sk.copy(video = jeVideo) else sk
        }
    }

    /**
     * Naslov iskanja v viru (predloga s {searchTerms}): OpenSearch, nato obrazec GET z iskalnim poljem;
     * mobilna poddomena (m.) ju pogosto nima, zato poskusimo se glavno domeno. Najdeno si zapomnimo.
     * Ce ni nicesar, ugibamo /search?q= - a tega si ne zapomnimo (22. 9. 2026: m.youtube.com je tako
     * obvisel na prazni strani).
     */
    private fun predloga(c: Context, naslov: String): String? {
        val kljuc = "iskanje2:$naslov"
        val nast = c.getSharedPreferences(NASTAVITVE, Context.MODE_PRIVATE)
        nast.getString(kljuc, null)?.let { return it }
        val osnova = try { URL(naslov) } catch (_: Exception) { return null }
        val najdena = najdiPredlogo(c, naslov)
            ?: osnova.host.takeIf { it.startsWith("m.") }?.let { najdiPredlogo(c, "${osnova.protocol}://www.${it.removePrefix("m.")}/") }
        if (najdena != null) { nast.edit().putString(kljuc, najdena).apply(); return najdena }
        return "${osnova.protocol}://${osnova.host}/search?q={searchTerms}"
    }

    /** OpenSearch ali iskalni obrazec GET na naslovu; null, ce ju stran nima. */
    private fun najdiPredlogo(c: Context, naslov: String): String? {
        val osnova = try { URL(naslov) } catch (_: Exception) { return null }
        // Namizni UA: mobilne razlicice strani (m.) opisa OpenSearch v glavi pogosto nimajo.
        val namizni = si.safeer.tv.ChromiumEngineView.DESKTOP_USER_AGENT
        val html = beri(c, naslov, null, namizni) ?: ""
        fun atr(oznaka: String, ime: String) =
            Regex("""(?i)\b$ime\s*=\s*["']([^"']*)["']""").find(oznaka)?.groupValues?.get(1)?.replace("&amp;", "&")
        fun polni(n: String) = try { URL(osnova, n).toString() } catch (_: Exception) { null }
        val openSearch = Regex("""(?i)<link[^>]+>""").findAll(html).map { it.value }
            .firstOrNull { atr(it, "rel")?.lowercase() == "search" }?.let { atr(it, "href") }?.let { polni(it) }
            ?.let { beri(c, it, null, namizni) }?.let { xml ->
                Regex("""(?i)<Url[^>]+>""").findAll(xml).map { it.value }
                    .firstOrNull { atr(it, "type")?.lowercase() == "text/html" }?.let { atr(it, "template") }
            }?.replace(Regex("""\{[^}]*\?\}"""), "")
        val obrazec = openSearch ?: Regex("""(?is)<form[^>]*>.*?</form>""").findAll(html).map { it.value }.firstNotNullOfOrNull { f ->
            val glava = Regex("""(?i)<form[^>]*>""").find(f)?.value ?: return@firstNotNullOfOrNull null
            if ((atr(glava, "method") ?: "get").lowercase() != "get") return@firstNotNullOfOrNull null
            val polje = Regex("""(?i)<input[^>]+>""").findAll(f).map { it.value }.firstOrNull { i ->
                atr(i, "type")?.lowercase() == "search" || atr(i, "name")?.lowercase() in setOf("q", "query", "search", "search_query", "s", "term", "keyword")
            } ?: return@firstNotNullOfOrNull null
            val ime = atr(polje, "name") ?: return@firstNotNullOfOrNull null
            val cilj = polni(atr(glava, "action").orEmpty().ifBlank { osnova.path }) ?: return@firstNotNullOfOrNull null
            cilj.substringBefore('#') + (if (cilj.contains('?')) "&" else "?") + ime + "={searchTerms}"
        }
        return obrazec?.takeIf { it.contains("{searchTerms}") }
    }

    // ------------------------------------------------------------------ uporabnikov API

    /**
     * Uporabnikov API: naslov iskanja z {q} (ali {searchTerms}), po zelji "| Glava: vrednost" za kljuc
     * (npr. "Authorization: Bearer ..."). Odgovor JSON preberemo splosno: vsak predmet z naslovom in
     * naslovom toka (ali strani) je zadetek. Tok s streznika API dobi isto glavo.
     */
    private fun isciApi(c: Context, vir: MedijskiViri.Vir, beseda: String): List<Jamendo.Skladba> {
        val (predloga, glava) = razdeliApi(vir.naslov)
        val q = URLEncoder.encode(beseda, "UTF-8")
        val telo = beri(c, predloga.replace("{q}", q).replace("{searchTerms}", q), glava) ?: return emptyList()
        val izid = ArrayList<Jamendo.Skladba>()
        fun hodi(x: Any?, globina: Int) {
            if (globina > 7 || izid.size >= 30) return
            when (x) {
                is JSONArray -> for (i in 0 until x.length()) hodi(x.opt(i), globina + 1)
                is JSONObject -> apiZadetek(x, vir, glava)?.let { izid.add(it) } ?: x.keys().forEach { hodi(x.opt(it), globina + 1) }
            }
        }
        hodi(try { org.json.JSONTokener(telo).nextValue() } catch (_: Exception) { return emptyList() }, 0)
        return izid
    }

    /** "naslov | Glava: vrednost" -> naslov in glava (ali null). */
    private fun razdeliApi(vnos: String): Pair<String, Pair<String, String>?> {
        val deli = vnos.split('|', limit = 2)
        val g = deli.getOrNull(1)?.split(':', limit = 2)?.takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
        return deli[0].trim() to g
    }

    private fun apiZadetek(o: JSONObject, vir: MedijskiViri.Vir, glava: Pair<String, String>?): Jamendo.Skladba? {
        val polja = HashMap<String, Any?>()
        o.keys().forEach { polja[it.lowercase().replace("_", "")] = o.opt(it) }
        fun beri(vararg k: String): String = k.firstNotNullOfOrNull { ime ->
            when (val v = polja[ime]) { is String -> v.takeIf { it.isNotBlank() }; is JSONObject -> v.optString("url").ifBlank { v.optString("name") }.takeIf { it.isNotBlank() }
                is JSONArray -> (v.opt(v.length() - 1) as? JSONObject)?.optString("url")?.takeIf { it.isNotBlank() } ?: v.optString(0).takeIf { it.isNotBlank() }
                else -> null }
        }.orEmpty()
        val naslov = beri("title", "name", "trackname", "track", "songname")
        if (naslov.isBlank()) return null
        val izvajalec = beri("artist", "artistname", "author", "creator", "channel", "uploader", "album")
        val slika = beri("image", "thumbnail", "thumbnails", "artwork", "artworkurl", "artworkurl100", "artworkurl60", "cover", "coverart", "covermedium", "coverbig", "poster", "picture", "favicon").takeIf { it.startsWith("http") }.orEmpty()
        // Polje, ki je po imenu tok (stream, audio, preview ...), velja tudi brez koncnice (radijski tokovi);
        // splosno polje (url, src, file) le, ce je naslov ocitno medij.
        val izrecen = beri("streamurl", "stream", "urlresolved", "audio", "audiourl", "mp3", "mediaurl", "downloadurl", "previewurl", "preview").takeIf { it.startsWith("http") }
        val tok = izrecen ?: beri("file", "fileurl", "src", "url").takeIf { it.startsWith("http") && vrstaToka(it) != null }
        val stran = beri("link", "permalink", "permalinkurl", "page", "weburl", "htmlurl", "trackviewurl", "homepage", "url").takeIf { it.startsWith("http") }
        val video = beri("type", "kind", "mediatype").lowercase().contains("video")
        val m = tok?.let { vrstaToka(it) ?: if (izrecen != null) "" else null }
        return when {
            tok != null && m != null -> {
                if (glava != null) glaveDomene[domena(tok)] = mapOf(glava)
                Jamendo.Skladba("api:$tok", naslov, izvajalec.ifBlank { vir.ime }, slika, tok, stran ?: tok, video = video, mime = m)
            }
            stran != null -> Jamendo.Skladba(PREDPONA + stran, naslov, izvajalec.ifBlank { vir.ime }, slika, "", stran, video = video)
            else -> null
        }
    }

    // ------------------------------------------------------------------ predvajanje

    /** Prva stopnja: navaden omejen HTTP GET in standardne oznake HTML, brez zagona WebViewa. */
    fun razresi(a: Activity, sk: Jamendo.Skladba, koncano: (Jamendo.Skladba?) -> Unit) {
        Thread {
            val neposreden = vrstaToka(sk.povezava)?.let { sk.povezava to it }
                ?: beriHtmlToka(sk.povezava)
            val r = neposreden?.let { (tok, mime) ->
                zapomniGlave(tok, sk.povezava)
                razresenaSkladba(sk, tok, mime)
            }
            glavna.post {
                if (r != null) android.util.Log.i("SafeerOsMedia", "stopnja=1 uspeh=Media3")
                koncano(r)
            }
        }.apply { name = "Safeer-http-video"; start() }
    }

    /** Naslov je tok, ki ga zna nas predvajalnik: HLS, DASH ali zvocna/video datoteka (ne oglas, ne segment). */
    internal fun vrstaToka(u: String): String? {
        val l = u.lowercase()
        if (Regex("""doubleclick|googlesyndication|imasdk|adservice|/ads?/|[./]ads\.""").containsMatchIn(l)) return null
        val pot = l.substringBefore('?')
        return when {
            pot.endsWith(".m3u8") -> MedijskiViri.MIME_HLS
            pot.endsWith(".mpd") -> "application/dash+xml"
            listOf(".mp3", ".m4a", ".aac", ".ogg", ".oga", ".opus", ".flac", ".wav", ".mp4", ".webm").any { pot.endsWith(it) } &&
                !l.contains("range=") -> ""
            else -> null
        }
    }

    /** Sestavi enoto za Media3; uporablja jo HTTP in lahki WebView. */
    internal fun razresenaSkladba(sk: Jamendo.Skladba, tok: String, mime: String): Jamendo.Skladba {
        val q = when {
            tok.contains(Regex("(?:2160p?|4k|uhd)", RegexOption.IGNORE_CASE)) -> 2160
            tok.contains(Regex("(?:1440p?|2k)", RegexOption.IGNORE_CASE)) -> 1440
            tok.contains(Regex("1080p?|full[-_ ]?hd|fhd", RegexOption.IGNORE_CASE)) -> 1080
            tok.contains(Regex("720p?", RegexOption.IGNORE_CASE)) -> 720
            else -> sk.quality
        }
        return sk.copy(zvok = tok, video = true, mime = mime, quality = q)
    }

    private fun beriHtmlToka(naslov: String): Pair<String, String>? {
        val konec = System.currentTimeMillis() + 5_000
        if (ua.isBlank()) ua = si.safeer.tv.ChromiumEngineView.MOBILE_USER_AGENT
        // Javna stran nas s preusmeritvijo ne sme poslati v domace omrezje (D-V3).
        val p = try {
            PreusmeritevPravila.sledi(naslov, { n, _, _ ->
                (URL(n).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 5_000; readTimeout = 5_000
                    setRequestProperty("User-Agent", ua)
                    setRequestProperty("Accept", "text/html,application/xhtml+xml")
                }
            }, { it.responseCode }, { it.getHeaderField("Location") }, { it.disconnect() })
        } catch (_: Exception) { return null }
        return try {
            if (p.responseCode !in 200..299) return null
            p.readTimeout = (konec - System.currentTimeMillis()).coerceIn(1, 5_000).toInt()
            val koncni = p.url.toString()
            val tip = p.contentType.orEmpty().substringBefore(';').lowercase()
            if (tip.startsWith("video/") || tip in setOf(MedijskiViri.MIME_HLS.lowercase(),
                    "application/vnd.apple.mpegurl", "application/dash+xml")) {
                return koncni to (vrstaToka(koncni) ?: tip)
            }
            val bajti = p.inputStream.use { vhod ->
                val izhod = java.io.ByteArrayOutputStream()
                val kos = ByteArray(16 * 1024)
                var skupaj = 0
                while (skupaj < 1_000_000 && System.currentTimeMillis() < konec) {
                    p.readTimeout = (konec - System.currentTimeMillis()).coerceIn(1, 5_000).toInt()
                    val n = vhod.read(kos, 0, minOf(kos.size, 1_000_000 - skupaj))
                    if (n < 0) break
                    izhod.write(kos, 0, n); skupaj += n
                }
                izhod.toByteArray()
            }
            najdiTokVHtml(String(bajti, Charsets.UTF_8), koncni)
        } catch (_: Exception) { null } finally { p.disconnect() }
    }

    private fun najdiTokVHtml(html: String, osnova: String): Pair<String, String>? {
        val kandidati = LinkedHashSet<String>()
        fun dodaj(surov: String) {
            val cist = surov.trim().replace("\\/", "/")
                .replace("&amp;", "&").replace("&#38;", "&").replace("&quot;", "\"")
            val poln = try { URL(URL(osnova), cist).toString() } catch (_: Exception) { return }
            if (vrstaToka(poln) != null) kandidati.add(poln)
        }
        Regex("(?is)<(?:video|source)\\b[^>]*\\bsrc\\s*=\\s*['\"]([^'\"]+)['\"]")
            .findAll(html).forEach { dodaj(it.groupValues[1]) }
        Regex("(?is)<meta\\b[^>]*(?:property|name)\\s*=\\s*['\"]og:video(?::secure_url)?['\"][^>]*\\bcontent\\s*=\\s*['\"]([^'\"]+)['\"]")
            .findAll(html).forEach { dodaj(it.groupValues[1]) }
        Regex("(?is)<meta\\b[^>]*\\bcontent\\s*=\\s*['\"]([^'\"]+)['\"][^>]*(?:property|name)\\s*=\\s*['\"]og:video(?::secure_url)?['\"]")
            .findAll(html).forEach { dodaj(it.groupValues[1]) }
        Regex("(?is)['\"]contentUrl['\"]\\s*:\\s*['\"]([^'\"]+)['\"]")
            .findAll(html).forEach { dodaj(it.groupValues[1]) }
        Regex("(?i)['\"]([^'\"\\s<>]+\\.(?:m3u8|mpd|mp4)(?:\\?[^'\"<>]*)?)['\"]")
            .findAll(html).forEach { dodaj(it.groupValues[1]) }
        val najboljsi = kandidati.maxByOrNull(::ocenaToka) ?: return null
        return najboljsi to vrstaToka(najboljsi).orEmpty()
    }

    private fun ocenaToka(u: String): Int {
        val l = u.lowercase()
        return when {
            Regex("(?:2160p?|4k|uhd)").containsMatchIn(l) -> 21600
            Regex("(?:1440p?|2k)").containsMatchIn(l) -> 14400
            Regex("1080p?|full[-_ ]?hd|fhd").containsMatchIn(l) -> 10800
            Regex("720p?|\\bhd\\b").containsMatchIn(l) -> 7200
            Regex("480p?|\\bsd\\b").containsMatchIn(l) -> 4800
            else -> 0
        } + when {
            l.substringBefore('?').endsWith(".mpd") -> 700
            l.substringBefore('?').endsWith(".m3u8") -> 650
            l.substringBefore('?').endsWith(".mp4") -> 400
            else -> 0
        }
    }

    // ------------------------------------------------------------------ omrezje predvajalnika

    /** Glave za tok po njegovi domeni: Referer strani ali kljuc uporabnikovega API-ja (+ piskotki seje). */
    private val glaveDomene = ConcurrentHashMap<String, Map<String, String>>()
    /** Glave po natancnem gostitelju (z vrati): `behaviorHints.proxyHeaders.request` toka Stremio (User-Agent, Referer,
     *  Origin, Cookie ...). Po gostitelju, ne domeni, da UA enega dodatka ne velja za cel CDN. */
    private val glaveGostitelja = ConcurrentHashMap<String, Map<String, String>>()
    @Volatile private var ua = ""

    private fun domena(url: String) = try { URL(url).host.split('.').takeLast(2).joinToString(".") } catch (_: Exception) { "" }
    private fun gostitelj(url: String) = try { URL(url).let { it.host.lowercase() + (if (it.port > 0) ":" + it.port else "") } } catch (_: Exception) { "" }

    internal fun zapomniGlave(tok: String, stran: String) {
        glaveDomene[domena(tok)] = mapOf("Referer" to stran)
    }

    /** Glave po natancnem naslovu toka: predvajalnik jih da na VSE zahteve tega toka (tudi dele HLS/DASH na drugih
     *  gostiteljih - CDN), kot Stremio prek svojega posrednika. */
    private val glaveToka = ConcurrentHashMap<String, Map<String, String>>()

    /** Glave zahteve za tok (Stremio proxyHeaders): za ta tok in vse njegove dele, pa tudi za druge zahteve na isti gostitelj. */
    fun zapomniGlaveToka(tok: String, glave: Map<String, String>) {
        if (tok.isBlank()) return
        if (glave.isEmpty()) glaveToka.remove(tok) else glaveToka[tok] = glave
        val g = gostitelj(tok)
        if (g.isBlank()) return
        // Pregled 12. 11. 2026 (N5): glave drugega dodatka na istem gostitelju ne prepisejo in ne dedujejo se (GlaveTokaPravila).
        val zdruzene = GlaveTokaPravila.zdruzi(glaveGostitelja[g], glave)
        if (zdruzene == null) glaveGostitelja.remove(g) else glaveGostitelja[g] = zdruzene
    }

    /** Glave, ki spremljajo tok z natancno tem naslovom (prazno, ce jih nima). */
    fun glaveToka(tok: String): Map<String, String> = glaveToka[tok] ?: emptyMap()

    /**
     * Tok potrebuje glave zahteve, ki jih zvocnik v omrezju ne poslje: glave tega toka ali gostitelja (dodatek Stremio) ali
     * domene (Referer strani, kljuc uporabnikovega vira API). Takega toka zvocniku ne ponudimo (25. 10. 2026; prej se je
     * preverjal samo [glaveToka] - tok vira API s kljucem je dobil gumb, zvocnik pa ga brez kljuca ni mogel prebrati).
     */
    fun imaGlave(tok: String): Boolean = tok.isNotBlank() && (glaveToka[tok]?.isNotEmpty() == true ||
        glaveGostitelja[gostitelj(tok)]?.isNotEmpty() == true || glaveDomene[domena(tok)]?.isNotEmpty() == true)

    /**
     * Vir podatkov za nas predvajalnik: tokovom iz spletnih aplikacij doda Referer, piskotke in UA brskalnika.
     * UA gre v glave zahteve (ne v tovarno): DefaultHttpDataSource bi s svojim UA prepisal tistega iz proxyHeaders.
     */
    /** Uporabniski agent, s katerim predvajalnik zahteva tokove: sonda toka naj strezniku pokaze isto kot predvajanje. */
    fun agent(c: Context): String {
        if (ua.isBlank()) ua = try { WebSettings.getDefaultUserAgent(c) } catch (_: Exception) { "" }
        return ua
    }

    fun virPodatkov(c: Context, glaveVsem: Map<String, String> = emptyMap(), rokPovezaveMs: Int = 0): DataSource.Factory {
        if (ua.isBlank()) ua = try { WebSettings.getDefaultUserAgent(c) } catch (_: Exception) { "" }
        val odprto = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        // Pregled U4: tok po https ne sme preusmeritve na http (zeton ali vsebina bi sla necifrirano, cilj tudi v domace
        // omrezje); http sme na https. Media3 izbere tovarno ob odprtju po protokolu naslova.
        val varno = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(false)
        // Kanal ali postaja v zivo: krajsi rok povezave ([OsPravila.ROK_POVEZAVE_V_ZIVO_MS]); 0 = privzeti rok predvajalnika.
        if (rokPovezaveMs > 0) { odprto.setConnectTimeoutMs(rokPovezaveMs); varno.setConnectTimeoutMs(rokPovezaveMs) }
        // Grok 15, N6: kanal ali postaja v zivo sme https -> http (2 od 87 postaj iz kataloga, izmerjeno 25. 10. 2026).
        val http = DataSource.Factory { PoProtokolu(varno.createDataSource(), odprto.createDataSource(), vZivo = rokPovezaveMs > 0) }
        val app = c.applicationContext
        val osnovna = ResolvingDataSource.Factory(DefaultDataSource.Factory(c, http)) { izvirna ->
            // Tok Webtor sem ne pride: odpre ga [IzbirniVir] prek [WebtorVir] (preverjen koncni naslov, brez preusmeritev,
            // pripeti naslovi IP - pregled 26, T1); neprepoznan tok na webtor.io se ne odpre (fail-closed).
            // Webtor rezerva: tok dodatka s poverilnico ima v aplikaciji nadomestek brez zetona - pravi naslov samo za zahtevo.
            val pravi = SkrivniDodatki.dejanski(app, izvirna.uri.toString())
            // Tok s poverilnico je oznacen ([TOK_S_POVERILNICO]): nikoli https -> http, tudi v zivo (Grok 15, N6).
            val spec = if (pravi == izvirna.uri.toString()) izvirna
                else izvirna.buildUpon().setUri(android.net.Uri.parse(pravi)).setCustomData(TOK_S_POVERILNICO).build()
            val url = spec.uri.toString()
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@Factory spec
            // Pregled N1: zahtevi iz nadomestka (dodatek s poverilnico, npr. Webtor) piskotkov spleta ne dodamo - Media3 bi jih
            // poslal tudi cilju preusmeritve (gostitelj toka); zeton v poti zadosca.
            spec.withAdditionalHeaders(glaveZa(url, glaveVsem, piskotki = spec === izvirna))
        }
        return DataSource.Factory { IzbirniVir(app, osnovna.createDataSource()) { url -> glaveZa(url, glaveVsem, piskotki = false) } }
    }

    /**
     * Glave zahteve za [url], kot jih poslje nas predvajalnik: UA brskalnika, Referer domene, piskotki WebView, glave
     * gostitelja (proxyHeaders) in glave toka [glaveVsem] (zadnja beseda). Pregled 25. 10. (N4): enake uporablja sonda
     * toka za vsako zahtevo verige (seznam, razlicica, kljuc, kos), da ne dobi 403, ki ga predvajalnik ne bi.
     */
    fun glaveZa(url: String, glaveVsem: Map<String, String> = emptyMap(), piskotki: Boolean = true): Map<String, String> {
        val glave = HashMap<String, String>()
        if (ua.isNotBlank()) glave["User-Agent"] = ua
        glaveDomene[domena(url)]?.let { glave.putAll(it) }
        if (piskotki) try { CookieManager.getInstance().getCookie(url) } catch (_: Throwable) { null }?.let { glave["Cookie"] = it }
        // Glave toka (proxyHeaders) imajo zadnjo besedo - tudi nad UA brskalnika in piskotki.
        if (GlaveTokaPravila.gostiteljSme(glaveToka.containsKey(url))) glaveGostitelja[gostitelj(url)]?.let { glave.putAll(it) }
        // Glave, ki spremljajo ta tok, gredo na vsak njegov del - tudi na segmente HLS/DASH na drugem gostitelju.
        if (glaveVsem.isNotEmpty()) glave.putAll(glaveVsem)
        return glave
    }

    /** Oznaka v DataSpec.customData: naslov je razresen iz dodatka s poverilnico (zeton v poti). */
    private val TOK_S_POVERILNICO = Any()

    /** Vir HTTP po protokolu naslova ob odprtju: https brez menjave protokola ([varno]), http z dovoljeno preusmeritvijo na https. */
    private class PoProtokolu(private val varno: DataSource, private val odprto: DataSource, private val vZivo: Boolean = false) : DataSource {
        private var zdaj: DataSource? = null
        override fun addTransferListener(poslusalec: androidx.media3.datasource.TransferListener) {
            varno.addTransferListener(poslusalec); odprto.addTransferListener(poslusalec)
        }
        override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
            // Grok 15, N6: postaja ali kanal v zivo brez poverilnice sme https -> http; posnetek in tok s poverilnico nikoli.
            // Grok 23, R1: odloca tudi vsaka zahteva sama (glave, naslov) - piskotki in zeton segmenta HLS ne gredo po http.
            val d = if (dataSpec.uri.scheme.equals("https", ignoreCase = true) &&
                !OsPravila.dovoliHttpPreusmeritev(vZivo, dataSpec.customData === TOK_S_POVERILNICO, dataSpec.uri.toString(),
                    dataSpec.httpRequestHeaders.keys)) varno else odprto
            zdaj = d
            return d.open(dataSpec)
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            (zdaj ?: throw java.io.IOException("vir ni odprt")).read(buffer, offset, length)
        override fun getUri(): android.net.Uri? = zdaj?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = zdaj?.responseHeaders ?: emptyMap()
        override fun close() { try { zdaj?.close() } finally { zdaj = null } }
    }

    /** Ista meja kot rezerva Jamendo.bajti ([OsPravila.NAJVEC_SLIKA]); prej 16 MB, z rezervo brez meje (OOM 28. 10. 2026). */
    private const val NAJVEC_SLIKA = OsPravila.NAJVEC_SLIKA

    /** Slika spletnega vira z enakim kontekstom kot stran (Referer, piskotki, brskalniski UA). */
    fun bajtiSlike(c: Context, naslov: String): ByteArray? = try {
        if (ua.isBlank()) ua = try { WebSettings.getDefaultUserAgent(c) } catch (_: Exception) { "SafeerOS" }
        // Pregled 12. 11. 2026 (S2): preusmeritvam sledimo rocno; piskotek WebView in Referer samo prvemu skoku (naslov plakata
        // iz dodatka ni zaupanja vreden, preusmeritev ju ne sme odnesti tujemu gostitelju). Zasebni naslovi niso blokirani (lokalni dodatki).
        val p = PreusmeritevPravila.sledi(naslov,
            odpri = { n, _, prvi ->
                // Lastnik 13. 12. 2026: javno ime gostitelja (varnaSlikaVira) se razresi in VSI naslovi morajo biti javni; velja za vsak skok
                // preusmeritve. Pripenjanja naslova ni (povezava ime razresi znova), zato zascita pred zamenjavo DNS ni popolna.
                if (OsPravila.varnaSlikaVira(n) && !OsPravila.vsiJavni(java.net.InetAddress.getAllByName(URL(n).host).map { it.address }))
                    throw java.io.IOException("gostitelj slike ni javen")
                val k = URL(n).openConnection() as HttpURLConnection
                k.instanceFollowRedirects = false
                k.connectTimeout = 8_000; k.readTimeout = 10_000
                k.setRequestProperty("User-Agent", ua)
                if (prvi) {
                    straniSlik[naslov]?.let { k.setRequestProperty("Referer", it) }
                    try { CookieManager.getInstance().getCookie(n) } catch (_: Exception) { null }?.let { k.setRequestProperty("Cookie", it) }
                }
                k
            },
            koda = { k -> try { k.responseCode } catch (e: Exception) { k.disconnect(); throw e } },
            location = { k -> k.getHeaderField("Location") },
            zapri = { k -> k.disconnect() })
        // Grok 10, M6: najvec NAJVEC_SLIKA bajtov - slika s tuje strani ne sme napolniti pomnilnika.
        try {
            if (p.responseCode !in 200..299 || OsPravila.prevelikaNapoved(p.contentLengthLong)) null
            else p.inputStream.use { OsPravila.beriOmejeno(it, NAJVEC_SLIKA, p.contentLengthLong) }
        } finally { p.disconnect() }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }   // OOM na TV 28. 10. 2026: brez slike, brez padca

    // ------------------------------------------------------------------ nevidni WebView

    /** WebView pod vsebino zaslona (prosojen): stran tece kot vidna, uporabnik je ne vidi in ne doseze. */
    @SuppressLint("SetJavaScriptEnabled")
    private data class NevidniNajem(val lastnik: Any, val pogled: WebView)

    private fun nevidni(a: Activity, obZrusitvi: (() -> Unit)? = null): NevidniNajem? {
        val lastnik = Any()
        val pogled = LahkiWebViewPool.poskusiPridobiti(a, lastnik) { obZrusitvi?.invoke() } ?: return null
        LahkaStran.nastaviVarcno(pogled, true, true)
        pogled.webViewClient = Zaprt(lastnik, obZrusitvi)
        ua = pogled.settings.userAgentString
        // Brskalnik ob odhodu v ozadje ustavi casovnike JS za VSE poglede procesa (pauseTimers);
        // brez njih se strani ne izrisejo. Ko delamo, jih zazenemo.
        pogled.resumeTimers()
        (pogled.parent as? ViewGroup)?.removeView(pogled)
        (a.window.decorView as ViewGroup).addView(pogled, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return NevidniNajem(lastnik, pogled)
    }

    /** Vse ostane v nevidnem pogledu: sheme, ki niso http (intent:, aplikacije), se ne odprejo nikjer. */
    private open class Zaprt(private val lastnik: Any, private val obZrusitvi: (() -> Unit)? = null) : WebViewClient() {
        @Volatile private var stran: String? = null

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) { stran = url }

        override fun shouldOverrideUrlLoading(view: WebView?, req: WebResourceRequest?): Boolean =
            req?.url?.scheme?.lowercase() !in setOf("http", "https", "blob", "data")

        override fun shouldInterceptRequest(view: WebView?, req: WebResourceRequest?): WebResourceResponse? =
            req?.let { LahkaStran.varcniOdgovor(it, stran) }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            // Chromium lahko na televizorju z malo pomnilnika zapre izrisovalnik. Dogodek obravnavamo,
            // odstranimo mrtvi pogled in klicatelju omogocimo takoj zakljuciti namesto zrusitve aplikacije.
            if (view != null) LahkiWebViewPool.zavrzi(view, lastnik, "renderer nevidnega vira je umrl")
            obZrusitvi?.invoke()
            return true
        }
    }

    private fun odstrani(najem: NevidniNajem, izvor: String) {
        LahkiWebViewPool.vrni(najem.pogled, najem.lastnik, izvor)
    }

    private fun beri(c: Context, naslov: String, glava: Pair<String, String>? = null, agent: String? = null): String? {
        if (ua.isBlank()) ua = try { WebSettings.getDefaultUserAgent(c) } catch (_: Exception) { "" }
        // Preusmeritve rocno: glava s kljucem gre samo prvotnemu gostitelju (D-V2).
        val p = try {
            PreusmeritevPravila.sledi(naslov, { n, skrivne, _ ->
                (URL(n).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 5_000; readTimeout = 6_000
                    setRequestProperty("User-Agent", agent ?: ua)
                    if (skrivne) glava?.let { setRequestProperty(it.first, it.second) }
                }
            }, { it.responseCode }, { it.getHeaderField("Location") }, { it.disconnect() })
        } catch (_: Exception) { return null }
        return try { if (p.responseCode in 200..299) p.inputStream.bufferedReader().use { it.readText().take(1_000_000) } else null }
        catch (_: Exception) { null } finally { p.disconnect() }
    }

    // ------------------------------------------------------------------ skripte (splosne, za vsako stran)

    /** Zadetki izrisane strani: povezave na istem mestu z opazno sliko in besedilom, brez navigacije. */
    private const val ZADETKI_JS = """(function(){try{
      var po={},red=[],h=location.hostname.replace(/^www\./,'');
      function arr(x){return x==null?[]:(Array.isArray(x)?x:[x]);}
      function abs(u){try{return new URL(u,location.href).href.split('#')[0];}catch(e){return '';}}
      function tip(x){var t=x&&x['@type'];return Array.isArray(t)?(t[0]||''):(t||'');}
      function idji(x){var r={imdb:'',tmdb:''},v=[]; arr(x&&x.sameAs).forEach(function(z){if(typeof z==='string')v.push(z);});
        arr(x&&x.identifier).forEach(function(z){if(typeof z==='string')v.push(z);else if(z){var p=(z.propertyID||z.name||'')+':'+(z.value||'');v.push(p);}});
        v.forEach(function(z){var m=(''+z).match(/(?:imdb\.com\/title\/|IMDb:?)\s*(tt\d+)/i);if(m)r.imdb=m[1];
          m=(''+z).match(/(?:themoviedb\.org\/(?:movie|tv)\/|TMDB:?)\s*(\d+)/i);if(m)r.tmdb=m[1];});return r;}
      var strukturirani={};
      function dodajLD(x){if(!x||typeof x!=='object')return;if(Array.isArray(x)){x.forEach(dodajLD);return;}if(x['@graph'])dodajLD(x['@graph']);
        var mt=tip(x),u=abs(x.url||(x.mainEntityOfPage&&x.mainEntityOfPage['@id'])||x['@id']||'');
        if(u&&/Movie|TVSeries|TVSeason|TVEpisode|VideoObject|MusicVideoObject/i.test(mt)){var ids=idji(x),g=arr(x.genre).map(function(q){return typeof q==='string'?q:(q&&q.name)||'';}).filter(Boolean);
          var d=x.datePublished||'',yy=parseInt((''+d).slice(0,4))||0,sn=parseInt(x.seasonNumber||(x.partOfSeason&&x.partOfSeason.seasonNumber))||0,en=parseInt(x.episodeNumber)||0;
          strukturirani[u]={mt:mt,g:g,y:yy,sn:sn,en:en,imdb:ids.imdb,tmdb:ids.tmdb};}
        ['itemListElement','mainEntity','subjectOf','video','episode','partOfSeries'].forEach(function(k){if(x[k]&&typeof x[k]==='object')dodajLD(x[k]);});}
      document.querySelectorAll('script[type="application/ld+json"]').forEach(function(e){try{dodajLD(JSON.parse(e.textContent));}catch(q){}});
      function meta(u){if(strukturirani[u])return strukturirani[u];var best=null;Object.keys(strukturirani).some(function(k){if(k.split('?')[0]===u.split('?')[0]){best=strukturirani[k];return true;}});return best||{};}
      function besedilo(a){return (a.getAttribute('title')||a.getAttribute('aria-label')||a.innerText||'').replace(/\s+/g,' ').trim();}
      function smiselno(t){return t.length>=2&&!/^[\d:\s.,]+$/.test(t);}
      var as=document.querySelectorAll('a[href]');
      for(var i=0;i<as.length;i++){
        var a=as[i],u=a.href.split('#')[0];
        if(!/^https?:/.test(u))continue;
        var uh='';try{uh=new URL(u).hostname.replace(/^www\./,'');}catch(e){continue;}
        if(uh.indexOf(h)<0&&h.indexOf(uh)<0)continue;
        if(/[?&](q|query|search|search_query)=|\/(search|login|signin|signup|register|account|settings|help|about|privacy|terms|cookies?|download|premium|addons?|add-ons?|plugins?|extensions?)(\/|\?|$)/i.test(u))continue;
        var z=po[u];if(!z){var m=meta(u),pot='';try{pot=new URL(u).pathname;}catch(e){}
          var mt=m.mt||'',vid=/Movie|TVSeries|TVSeason|TVEpisode|VideoObject|MusicVideoObject/i.test(mt)||/(^|\/|_|-|\.)(movie|movies|film|films|tv|watch-?series|watch-?tv|tv-?series|tv-?shows?|series|serie|serije|shows?|watch|video|videos|episode|episodes|music-video|music-videos)(\/|_|-|\.|$)/i.test(pot)||/watchseries/i.test(u);
          z=po[u]={h:u,t:'',n:'',i:'',v:vid,mt:mt,g:m.g||[],y:m.y||0,sn:m.sn||0,en:m.en||0,imdb:m.imdb||'',tmdb:m.tmdb||'',q:0,r:0};red.push(z);}
        var card=a.closest('article,li,[class*=card],[class*=item],[class*=movie],[class*=poster]')||a,ct=(card.innerText||'').replace(/\s+/g,' ');
        var qm=ct.match(/(?:2160p?|4k|uhd|1440p?|2k|1080p?|full\s*hd|fhd|720p?|480p?)/i);if(qm){var q=(''+qm[0]).toLowerCase();z.q=/2160|4k|uhd/.test(q)?2160:/1440|2k/.test(q)?1440:/1080|full|fhd/.test(q)?1080:/720/.test(q)?720:480;}
        if(!z.y){var ym=ct.match(/\b(19\d{2}|20\d{2})\b/);if(ym)z.y=parseInt(ym[1])||0;}
        var rm=ct.match(/(?:★|⭐|rating\s*:?)\s*(10(?:\.0)?|[0-9](?:\.[0-9])?)/i);if(rm)z.r=parseFloat(rm[1])||0;
        var ti=a.querySelector('h1,h2,h3,h4,[class*=title],[id*=title]')||(a.matches('[class*=title],[id*=title]')?a:null);
        var tn=ti?(ti.innerText||ti.getAttribute('title')||'').replace(/\s+/g,' ').trim():'';if(!z.n&&smiselno(tn))z.n=tn.slice(0,140);
        var t=besedilo(a);if(smiselno(t)&&t.length>z.t.length)z.t=t.slice(0,140);
        if(!z.i){var k=a,img=null;for(var j=0;j<3&&k&&!img;j++){img=k.querySelector('img');k=k.parentElement;}
          if(img){var r=img.getBoundingClientRect(),set=img.getAttribute('srcset')||img.getAttribute('data-srcset')||'',
            ss=img.getAttribute('data-src')||img.getAttribute('data-lazy-src')||img.getAttribute('data-original')||img.getAttribute('data-poster')||img.getAttribute('data-image')||'';
            if(!ss&&set)ss=set.split(',').pop().trim().split(/\s+/)[0];if(!ss){var bg=getComputedStyle(img).backgroundImage.match(/url\(["']?([^"')]+)/);ss=(bg&&bg[1])||img.currentSrc||img.getAttribute('src')||'';}ss=ss?abs(ss):'';if(ss===location.href.split('#')[0])ss='';
            /* Grok 10, M9: nadomestek data:/blob: (lena slika) ni slika - posnetek YouTuba dobi slicico v Kotlinu. */
            if(ss&&!/^https?:/.test(ss))ss='';
            /* Lena slika (YouTube jo nalozi sele na zaslonu, src prazen) ni slika: abs('') je naslov strani - kartica brez slike (k). */
            if(r.width>=48&&r.height>=32&&(!ss||/^https?:/.test(ss))){
              /* Grok 10, M8: kartica brez slike samo za YouTube (slicico sestavi Kotlin); drugje kot doslej brez slike ni zadetka. */
              if(ss)z.i=ss;else if(/(^|\.)(youtube\.com|youtu\.be)$/.test(uh))z.k=1;
              z.v=z.v||(r.width/r.height>1.2)||(card.matches&&card.matches('[class*=movie],[class*=film],[class*=series],[class*=poster],[class*=show],[class*=video],[class*=card],[class*=item]'))||/(movie|film|series|watch|show|tv|episode)/i.test(u);
              if(!z.t&&smiselno(img.alt||''))z.t=img.alt;}}}
      }
      var vse=red.filter(function(z){return (z.i||z.k)&&(z.n||z.t);}).map(function(z){if(z.n)z.t=z.n;return z;});
      function skupina(z){var p='';try{p=new URL(z.h).pathname+new URL(z.h).hostname;}catch(e){}
        if(/TVSeries|TVSeason|TVEpisode/i.test(z.mt)||/(^|\/|_|-|\.)(watch-?series|watch-?tv|tv-?series|tv-?shows?|series|serie|serije|shows?|tv|episodes?)(\/|_|-|\.|$)/i.test(p)||/watchseries/i.test(z.h))return 1;
        if(/MusicVideo/i.test(z.mt)||/(^|\/|_|-|\.)(music-video|music-videos|videospoti?)(\/|_|-|\.|$)/i.test(p))return 2;
        if(/Movie/i.test(z.mt)||/(^|\/|_|-|\.)(movie|movies|film|films)(\/|_|-|\.|$)/i.test(p))return 0;return 3;}
      var g=[[],[],[],[]];vse.forEach(function(z){g[skupina(z)].push(z);});var ven=[];
      for(var k=0;ven.length<48;k++){var kaj=false;for(var q=0;q<g.length&&ven.length<48;q++)if(g[q][k]){ven.push(g[q][k]);kaj=true;}if(!kaj)break;}
      return ven;}catch(e){return [];}})()"""

    /**
     * Okno za piskotke/soglasje zapre predvajanje: izberemo najbolj zasebno moznost (zavrni, nadaljuj
     * brez sprejemanja) - po besedilu gumba, za vsako stran enako. Tudi v okvirjih istega izvora.
     */
    internal const val SOGLASJE_JS = """(function(){try{var vz=/continue without accepting|reject all|reject|decline|refuse|only necessary|necessary only|use necessary|zavrni|nadaljuj brez|samo nujn|ablehnen|refuser|rifiuta|rechazar/i;
      function isci(d){var b=[].slice.call(d.querySelectorAll('button,[role=button],a'));for(var i=0;i<b.length;i++){var t=(b[i].innerText||b[i].getAttribute('aria-label')||'').trim();
        if(t.length<40&&vz.test(t)){b[i].click();return true;}}var f=d.querySelectorAll('iframe');for(var j=0;j<f.length;j++){try{if(isci(f[j].contentDocument))return true;}catch(e){}}return false;}
      var n=0;(function k(){if(!isci(document)&&++n<8)setTimeout(k,1000);})();}catch(e){}})()"""

}
