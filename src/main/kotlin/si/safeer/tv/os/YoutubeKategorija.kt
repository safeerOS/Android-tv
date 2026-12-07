package si.safeer.tv.os

import si.safeer.tv.cast.JsonLahki
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * V Glasbo gre samo glasba (lastnik 7. 12. 2026: »odstrani vse kanale in posnetke, ki niso glasba«). Odloca kategorija,
 * ki jo videu da YouTube sam, skupaj z naslovom. Brez Androida; preizkus: tests/YoutubeKategorijaTest.kt.
 * Isto pravilo kot je_glasba() v orodju glasba_ocisti.py, s katerim so bili ocisceni seznami na racunalniku.
 */
object YoutubeKategorija {
    /** Kategorije, v katerih glasbe ni; ostale (Entertainment, People & Blogs, Film ...) so lahko glasba. */
    val NI_GLASBA_KAT = setOf(
        "News & Politics", "Education", "Science & Technology", "Gaming", "Howto & Style", "Sports",
        "Travel & Events", "Autos & Vehicles", "Pets & Animals", "Nonprofits & Activism")
    private val NI_GLASBA = Regex(
        """\b(podcast|interview|intervju|vlog|reaction|trailer|tutorial|review|unboxing|episode|news|documentary|dokumentar|epizoda|oddaja|gameplay|walkthrough|""" +
            """behind the scenes|making of|full movie|featurette|q&a|livestream|daytrading|day ?trading)\b""",
        RegexOption.IGNORE_CASE)
    private val JE_GLASBA = Regex(
        """\b(official (music )?video|official audio|lyric(s)? video|lyrics|audio|music|song|songs|mix|playlist|""" +
            """remix|feat\.?|ft\.?|live|acoustic|album|single|cover|hits|visualizer)\b""",
        RegexOption.IGNORE_CASE)

    /**
     * Ali posnetek sodi v Glasbo. [kategorija]: kategorija YouTuba ali null/prazno, ce je ni bilo mogoce dobiti - takrat
     * posnetek ostane (ob dvomu ne brisemo). [narocnine]: seznam novih videov narocenih kanalov (strogo: glasben naslov
     * in kategorija, ki ni neglasbena); sicer seznam, ki ga je uporabnik sestavil sam (odpade samo izrazito neglasbeno).
     */
    fun jeGlasba(naslov: String, kategorija: String?, narocnine: Boolean): Boolean {
        if (kategorija.isNullOrEmpty()) return true
        val niGlasba = NI_GLASBA.containsMatchIn(naslov)
        val glasben = JE_GLASBA.containsMatchIn(naslov)
        if (kategorija == "Music") return !niGlasba || glasben
        if (niGlasba) return false
        val kategorijaSme = kategorija !in NI_GLASBA_KAT
        return if (narocnine) glasben && kategorijaSme else glasben || kategorijaSme
    }

    // ------------------------------------------------------------------ omrezje (loceno od pravila)

    private const val NASLOV = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val RAZLICICA = "2.20251120.01.00"
    private const val ROK_MS = 12_000
    private const val PREMOR_MS = 1_500L
    /** Odgovor player je obicajno pod 1 MB; vec ne beremo (4 hkrati na televizorju z malo pomnilnika). */
    private const val NAJVEC_ZNAKOV = 2_000_000
    const val HKRATI = 4
    const val NAJVEC_VNOSOV = 5000
    /** Po toliko zaporednih neuspehih YouTuba ne sprasujemo vec (uvoz ne sme trajati v nedogled). */
    const val NAJVEC_ZAPOREDNIH_NAPAK = 8
    private const val PREMOR_PO_NAPAKAH_MS = 10 * 60_000L

    private val RX_MIKRO = Regex(""""playerMicroformatRenderer"\s*:\s*\{""")
    private val RX_KATEGORIJA = Regex(""""category"\s*:\s*("(?:[^"\\]|\\.){0,80}")""")

    /** Kategorija iz odgovora player (microformat.playerMicroformatRenderer.category); prazno, ce je v odgovoru ni. */
    fun izOdgovora(telo: String): String {
        val mikro = RX_MIKRO.find(telo) ?: return ""
        val k = RX_KATEGORIJA.find(telo, mikro.range.last) ?: return ""
        // niz JSON odkodiramo (YouTube poslje »News & Politics«)
        return JsonLahki.niz(k.groupValues[1]).orEmpty()
    }

    private fun beriOmejeno(tok: InputStream): String {
        val izpis = StringBuilder()
        InputStreamReader(tok, Charsets.UTF_8).use { r ->
            val kos = CharArray(16_384)
            var n = r.read(kos)
            while (n >= 0 && izpis.length < NAJVEC_ZNAKOV) {
                izpis.append(kos, 0, n)
                n = r.read(kos)
            }
        }
        return izpis.toString()
    }

    /**
     * Kategorija videa brez prijave (brez piskotkov). Vrne null, ce YouTube v dveh poskusih ni odgovoril, in prazno,
     * ce je odgovoril brez kategorije.
     */
    fun prenesi(id: String): String? {
        if (!YouTubeNarocnine.jeIdVidea(id)) return null
        val telo = """{"context":{"client":{"clientName":"WEB","clientVersion":"$RAZLICICA","hl":"en"}},"videoId":"$id"}"""
        for (poskus in 0 until 2) {
            try {
                val c = (URL(NASLOV).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = ROK_MS
                    readTimeout = ROK_MS
                    instanceFollowRedirects = false
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                try {
                    c.outputStream.use { it.write(telo.toByteArray(Charsets.UTF_8)) }
                    if (c.responseCode in 200..299) return izOdgovora(beriOmejeno(c.inputStream))
                } finally {
                    c.disconnect()
                }
            } catch (_: Exception) {
            }
            if (poskus == 0) {
                try { Thread.sleep(PREMOR_MS) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return null }
            }
        }
        return null
    }

    /**
     * Predpomnilnik id -> kategorija: v pomnilniku in v trajni shrambi, ki jo da klicatelj ([nalozi] enkrat ob prvi
     * uporabi, [shrani] dobi celoto po vsakem krogu z novimi vnosi). Shrani se samo znana, neprazna kategorija:
     * neuspeh ali odgovor brez kategorije se ob naslednjem uvozu vprasa znova.
     */
    class Predpomnilnik(
        private val nalozi: () -> Map<String, String>,
        private val shrani: (Map<String, String>) -> Unit,
        private val prenos: (String) -> String? = YoutubeKategorija::prenesi,
    ) {
        private val znane = HashMap<String, String>()
        private var nalozeno = false
        private var premorDo = 0L

        /** Kategorije za [ids], ki jih poznamo ali smo jih zdaj dobili (najvec [HKRATI] zahtev hkrati); neznanih v izidu ni. */
        @Synchronized
        fun kategorije(ids: Collection<String>): Map<String, String> {
            if (!nalozeno) {
                nalozeno = true
                try { znane.putAll(nalozi()) } catch (_: Exception) { }
            }
            val iskani = ids.toSet()
            val manjka = iskani.filter { it !in znane }
            val nove = if (manjka.isEmpty() || System.currentTimeMillis() < premorDo) emptyMap() else prenesiVse(manjka)
            znane.putAll(nove)
            val izid = HashMap<String, String>()
            for (id in iskani) znane[id]?.let { izid[id] = it }
            if (nove.isNotEmpty()) {
                // shortcut: ob polni meji odpadejo poljubni stari vnosi (ne najstarejsi), LRU ko bo to merljivo motilo
                if (znane.size > NAJVEC_VNOSOV) znane.keys.filter { it !in iskani }.take(znane.size - NAJVEC_VNOSOV).forEach { znane.remove(it) }
                if (znane.size > NAJVEC_VNOSOV) znane.keys.take(znane.size - NAJVEC_VNOSOV).forEach { znane.remove(it) }
                try { shrani(HashMap(znane)) } catch (_: Exception) { }
            }
            return izid
        }

        private fun prenesiVse(manjka: List<String>): Map<String, String> {
            val bazen = Executors.newFixedThreadPool(HKRATI) { r -> Thread(r, "safeer-yt-kategorija").apply { isDaemon = true } }
            val zapored = AtomicInteger(0)
            try {
                val naloge = manjka.map { id ->
                    bazen.submit(Callable<String?> {
                        if (zapored.get() >= NAJVEC_ZAPOREDNIH_NAPAK) null
                        else {
                            val k = try { prenos(id) } catch (_: Exception) { null }
                            if (k == null) zapored.incrementAndGet() else zapored.set(0)
                            k
                        }
                    })
                }
                val nove = HashMap<String, String>()
                manjka.forEachIndexed { i, id ->
                    val k = try { naloge[i].get() } catch (_: Exception) { null }
                    if (!k.isNullOrEmpty()) nove[id] = k
                }
                if (zapored.get() >= NAJVEC_ZAPOREDNIH_NAPAK) premorDo = System.currentTimeMillis() + PREMOR_PO_NAPAKAH_MS
                return nove
            } finally {
                bazen.shutdownNow()
            }
        }
    }
}
