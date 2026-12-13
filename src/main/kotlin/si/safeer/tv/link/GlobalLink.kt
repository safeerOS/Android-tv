package si.safeer.tv.link

import android.content.Context
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import si.safeer.tv.cast.HubTls
import si.safeer.tv.cast.KrogZaupanja
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import si.safeer.tv.cast.HubKrmilnik
import si.safeer.tv.cast.KrogNaprave

/**
 * Global Link na Androidu: kadar domaci hub (npr. racunalnik) ni v istem omrezju, gre povezava do njega
 * prek link.safeer.si. Naprava odpre lokalna vrata 127.0.0.1; vsaka povezava nanje postane kanal releja
 * do huba. Skozi kanal tece nespremenjen TLS Safeer Linka (pripet odtis huba), zato rele vidi samo
 * sifrirane bajte. Worker spusti samo naprave iz hubovega kroga zaupanja (podpis s kljucem naprave).
 * Pot: LAN vedno prvi; ko LAN ne odgovarja, najprej neposredno na javni naslov doma, ce ga je sredisce objavilo
 * in preverilo (NeposrednaPot, INTERNET_DIRECT), sicer rele (GlobalMesh: LOCAL -> DIRECT -> RELAY). Oboje gre skozi
 * ista krajevna vrata [Rele], zato klicatelji (Safeer OS, Mesh, datoteke, zaslon) ne vedo, katera pot je bila.
 */
object GlobalLink {
    const val GOSTITELJ = "link.safeer.si"
    private const val TAG = "SafeerGlobalLink"
    private const val PREFS = "safeer_global_link"

    fun vklopljen(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("vklopljen", true)
    /** Preizkus: tudi doma vedno prek releja (nastavitve). */
    fun samoRele(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("samo_rele", false)
    fun nastavi(c: Context, vklopljen: Boolean, samoRele: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("vklopljen", vklopljen)
            .putBoolean("samo_rele", vklopljen && samoRele).apply()
        if (!vklopljen) izklopi()
    }

    /**
     * Povezava Safeer OS v Link trenutno tece prek releja: naprava je zdoma (ali je vklopljen preizkus
     * »tudi doma prek interneta«). Do datotek drugih naprav gremo takrat naravnost po isti poti, brez
     * cakanja na neposredni poskus v omrezje, v katerem nas ni.
     */
    @Volatile var zdoma = false

    /** En rele na hub (sprejemnik in Safeer OS lahko hkrati uporabljata istega; drug drugemu ga ne zapreta). */
    private val releji = HashMap<String, Rele>()

    /** Hubi, ki jih rele ne pozna (404: ne objavlja se vec): minuto jih ne klicemo in ostanemo na LAN. */
    private val odsotni = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val PREMOR_ODSOTNEGA_MS = 60_000L
    fun hubOdsoten(id: String?): Boolean {
        val cilj = osnovniId(id) ?: return false
        return System.currentTimeMillis() - (odsotni[cilj] ?: 0L) < PREMOR_ODSOTNEGA_MS
    }

    /** Osnovni id huba iz kljuca (`n-<16 hex>`, brez pripone sorodnika) ali null. */
    fun osnovniId(id: String?): String? {
        val s = id ?: return null
        return if (KrogZaupanja.jeIdIzKljuca(s)) s.take(KrogZaupanja.DOLZINA_ID_IZ_KLJUCA) else null
    }

    /**
     * Naslov, na katerega naj se odjemalec poveze: [hubUrl] (LAN) ali lokalna vrata releja do [hubId],
     * kadar [prekRele] in je Global Link vklopljen. Pot (/cast/ws ...) ostane ista.
     */
    fun naslov(c: Context, hubUrl: String, hubId: String?, prekRele: Boolean): String {
        if (!(prekRele || samoRele(c)) || !vklopljen(c)) return hubUrl
        // Lastni hub te naprave (127.0.0.1) je vedno tu; rele je samo za hub na drugi napravi.
        val lokalno = try { InetAddress.getByName(URI(hubUrl).host).isLoopbackAddress } catch (_: Throwable) { false }
        if (lokalno) return hubUrl
        val cilj = osnovniId(hubId) ?: return hubUrl
        // Hub se ne objavlja (npr. ugasnjen): nazaj na LAN, kjer volitve najdejo novega; brez klicev releja.
        // Izjema: do njega je na voljo neposredna pot od zunaj (rele ni pogoj zanjo).
        if (hubOdsoten(cilj) && !samoRele(c) && neposredna(c, cilj).konec() == null) return hubUrl
        val r = rele(c, cilj)
        val pot = try { URI(hubUrl).rawPath.orEmpty() } catch (_: Throwable) { "" }
        return "wss://127.0.0.1:${r.vrata}$pot"
    }

    private fun rele(c: Context, cilj: String): Rele = synchronized(this) {
        releji[cilj]?.takeIf { it.tece } ?: Rele(c.applicationContext, cilj).also {
            releji[cilj] = it
            neposredna(c, cilj).isci()      // oglas neposredne poti iscemo takoj (v ozadju), ne sele ob prvi povezavi
        }
    }

    // ------------------------------------------------------------------ neposredna pot od zunaj (INTERNET_DIRECT)

    private val neposredne = java.util.concurrent.ConcurrentHashMap<String, NeposrednaPot.OdZunaj>()

    /** Stanje neposredne poti do sredisca [cilj] (oglas, premor, zadnja pot). */
    fun neposredna(c: Context, cilj: String): NeposrednaPot.OdZunaj = neposredne.getOrPut(cilj) {
        val app = c.applicationContext
        NeposrednaPot.OdZunaj(
            cilj,
            kljuc = { kljucClana(app, cilj) },
            nasId = { KrogZaupanja.idIzKljuca(HubTls.javniKljucB64()) },
            podpisi = { b -> java.util.Base64.getDecoder().decode(HubTls.podpisi(b)) },
            poisci = { hub, kljuc -> poisciOglas(hub, kljuc) },
            omrezje = { ip -> krajevniNaslovProti(ip) },
        )
    }

    /** Kljuc veljavnega clana kroga, ki da id [cilj] (`n-<16 hex>`); null, ce ga v krogu ni. */
    private fun kljucClana(c: Context, cilj: String): String? =
        KrogNaprave.krog(c).clani().firstOrNull { runCatching { KrogZaupanja.idIzKljuca(it.kljuc) }.getOrNull() == cilj }?.kljuc

    /** Prisotnost sredisca na releju (vidi jo samo clan njegovega kroga) -> preverjen oglas ali null. */
    private fun poisciOglas(hub: String, kljuc: String): NeposrednaPot.Oglas? {
        val pot = "/v1/presence?device_id=$hub"
        val z = Request.Builder().url("https://$GOSTITELJ$pot").header("User-Agent", "SafeerLink/1.0")
        podpisaneGlave("GET", pot).forEach { (k, v) -> z.header(k, v) }
        val telo = iskanje.newCall(z.build()).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return null
        val namigi = JSONObject(telo).optJSONObject("presence")?.optJSONArray("candidate_hints") ?: return null
        for (i in 0 until minOf(namigi.length(), 32)) {
            NeposrednaPot.preveriOglas(namigi.optString(i), hub, kljuc)?.let { return it }
        }
        return null
    }

    private val iskanje: OkHttpClient by lazy {
        GlobalLinkPravila.odjemalec(OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)).build()
    }

    /** Nas naslov na poti do [ip] (brez prometa): sprememba pomeni drugo omrezje (premor po neuspehu se izbrise). */
    private fun krajevniNaslovProti(ip: String): String = try {
        java.net.DatagramSocket().use { it.connect(InetAddress.getByName(ip), 9); it.localAddress?.hostAddress.orEmpty() }
    } catch (_: Throwable) { "" }

    /** Za nastavitve: zadnja pot do vsakega sredisca zunaj doma ("neposredno"/"rele") in ms do povezave. */
    fun stanjePoti(): Map<String, Pair<String, Long?>> =
        neposredne.mapValues { (_, o) -> o.zadnjaPot to (if (o.zadnjaPot == NeposrednaPot.POT_NEPOSREDNO) o.zadnjiMs else null) }
            .filterValues { it.first.isNotEmpty() }

    /** Bajti v obe smeri med krajevno povezavo in neposredno vticnico; konec ene smeri zapre obe. */
    private fun cevNeposredno(t: java.net.Socket, tcp: Socket) {
        brezZamika(tcp)
        fun smer(iz: java.io.InputStream, v: java.io.OutputStream) {
            val buf = ByteArray(64 * 1024)
            try {
                while (true) {
                    val n = iz.read(buf)
                    if (n < 0) break
                    v.write(buf, 0, n)
                    v.flush()
                }
            } catch (_: Throwable) { }
            try { t.close() } catch (_: Throwable) { }
            try { tcp.close() } catch (_: Throwable) { }
        }
        Thread({ smer(tcp.getInputStream(), t.getOutputStream()) }, "safeer-neposredno-tx").apply { isDaemon = true }.start()
        smer(t.getInputStream(), tcp.getOutputStream())
    }

    /** Ali do naprave [hubId] vodi rele: Global Link je vklopljen, id je izpeljan iz kljuca, naprava se releju javlja. */
    fun releMogoc(c: Context, hubId: String?): Boolean {
        if (!vklopljen(c)) return false
        val cilj = osnovniId(hubId) ?: return false
        return !hubOdsoten(cilj) || samoRele(c) || neposredna(c, cilj).konec() != null
    }

    /** Krajevna vrata releja do naprave [hubId] (rele se odpre ob prvi rabi) ali null, kadar releja do nje ni. */
    fun vrataReleja(c: Context, hubId: String?): Int? {
        if (!releMogoc(c, hubId)) return null
        val cilj = osnovniId(hubId) ?: return null
        return rele(c, cilj).vrata
    }

    /** Ali povezava na [host]:[port] tece skozi enega od nasih relejev (sicer je LAN ali lastni hub). */
    fun jeRele(host: String, port: Int): Boolean =
        host == "127.0.0.1" && synchronized(this) { releji.values.any { it.tece && it.vrata == port } }

    fun izklopi() = synchronized(this) { releji.values.forEach { it.zapri() }; releji.clear() }
    // Neposredne poti (oglas, premor) ostanejo: so samo stanje, brez odprtih vticnic.

    /** Ali je naslov LAN huba dosegljiv (kratek TCP poskus); za vrnitev z releja domov. */
    fun lanDosegljiv(hubUrl: String): Boolean = try {
        val u = URI(hubUrl)
        Socket().use { it.connect(InetSocketAddress(u.host, if (u.port > 0) u.port else 443), 1500) }
        true
    } catch (_: Throwable) { false }

    /** Glave X-Safeer-*: podpis nad METODA\nPOT\nCAS\nhex(SHA-256(telo)) s kljucem naprave (kot worker.mjs). */
    fun podpisaneGlave(metoda: String, pot: String, telo: ByteArray = ByteArray(0)): Map<String, String> {
        val cas = (System.currentTimeMillis() / 1000).toString()
        val izvlecek = MessageDigest.getInstance("SHA-256").digest(telo).joinToString("") { "%02x".format(it) }
        val podpis = HubTls.podpisi("$metoda\n$pot\n$cas\n$izvlecek".toByteArray(Charsets.UTF_8))
        return mapOf("X-Safeer-Key" to HubTls.javniKljucB64(), "X-Safeer-Time" to cas, "X-Safeer-Signature" to podpis)
    }

    /** Lokalna vrata do huba [cilj]; vsaka sprejeta povezava je en kanal releja. */
    class Rele(private val context: Context, val cilj: String) {
        // Izrecno IPv4: na Androidu InetAddress.getLoopbackAddress() vrne ::1, odjemalec pa se poveze na 127.0.0.1.
        private val streznik = ServerSocket(0, 16, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val vrata: Int = streznik.localPort
        @Volatile var tece = true; private set
        private val http = GlobalLinkPravila.odjemalec(OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS)).build()
        private val odprtih = java.util.concurrent.atomic.AtomicInteger(0)

        init {
            Thread({
                while (tece) {
                    val s = try { streznik.accept() } catch (_: Throwable) { break }
                    // Vsaka povezava v svoji niti: neposredni poskus traja do ROK_POVEZAVE_MS (+ rokovanje), naslednja
                    // povezava nanj ne sme cakati.
                    // Pregled 12. 11. 2026 (S3): katerakoli aplikacija na TV se lahko poveze na ta vrata - brez meje bi zagnala tisoce niti.
                    if (!GlobalLinkPravila.smeSprejeti(odprtih.get())) { try { s.close() } catch (_: Throwable) {}; continue }
                    odprtih.incrementAndGet()
                    Thread({ try { kanal(s) } finally { odprtih.decrementAndGet() } }, "safeer-global-link-kanal").apply { isDaemon = true }.start()
                }
            }, "safeer-global-link").apply { isDaemon = true }.start()
            Log.i(TAG, "Rele do $cilj na 127.0.0.1:$vrata")
        }

        private fun kanal(tcp: Socket) {
            // INTERNET_DIRECT: preverjen oglas sredisca in brez premora -> naravnost (TCP najvec 1,5 s), sicer rele.
            val nep = neposredna(context, cilj)
            val p = try { nep.odpri() } catch (_: Throwable) { null }
            if (p != null) {
                Log.i(TAG, "Neposredno do $cilj (${p.msTcp} ms)")
                cevNeposredno(p.vticnica, tcp)
                return
            }
            nep.prekRele()
            if (hubOdsoten(cilj)) { try { tcp.close() } catch (_: Throwable) { }; return }
            val kanal = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val pot = "/v1/connect?to=$cilj&kanal=$kanal"
            val z = Request.Builder().url("https://$GOSTITELJ$pot").header("User-Agent", "SafeerLink/1.0")
            try { podpisaneGlave("GET", pot).forEach { (k, v) -> z.header(k, v) } } catch (e: Throwable) {
                Log.w(TAG, "Podpisa ni: ${e.message}"); try { tcp.close() } catch (_: Throwable) { }; return
            }
            http.newWebSocket(z.build(), cev(tcp, takoj = false, cilj = cilj))
        }

        fun zapri() {
            tece = false
            try { streznik.close() } catch (_: Throwable) { }
            http.dispatcher.executorService.shutdown()
        }
    }

    // ------------------------------------------------------------------ hub na tej napravi

    /**
     * Kadar ta naprava (TV, tablica, telefon) gosti hub, je ta dosegljiv napravam iz njenega kroga tudi
     * zunaj doma - enako kot Control na racunalniku (core/link_rele.py AgentHuba). Objavi, kdo sme do
     * njega (clani kroga), poslusa na /v1/listen in vsak kanal (/v1/accept) poveze z lokalnim hubom.
     */
    object AgentHuba {
        @Volatile private var nit: Thread? = null
        private val http = GlobalLinkPravila.odjemalec(OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(30, TimeUnit.SECONDS)).build()
        private val odprtihKanalov = java.util.concurrent.atomic.AtomicInteger(0)

        fun zazeni(c: Context) {
            if (nit != null) return
            val app = c.applicationContext
            // Pregled 12. 11. 2026 (N2): umik (ali nova naprava) v krogu takoj posodobi seznam dovoljenih na releju.
            KrogNaprave.obSpremembiKroga("global-link-hub") { ctx -> objaviTakoj(ctx) }
            nit = Thread({ zanka(app) }, "safeer-global-link-hub").apply { isDaemon = true; start() }
        }

        /** Objava v svoji niti (odziv kroga ne sme na omrezje); hub, ki ne tece ali je Global Link izklopljen, ne objavlja. */
        private fun objaviTakoj(c: Context) {
            val app = c.applicationContext
            if (!(vklopljen(app) && HubKrmilnik.tece())) return
            Thread({ try { objavi(app) } catch (_: Throwable) { } }, "safeer-global-link-objava").apply { isDaemon = true }.start()
        }

        private fun objavi(c: Context): Boolean {
            val nas = KrogZaupanja.idIzKljuca(HubTls.javniKljucB64())
            val dovoljeni = JSONArray()
            GlobalLinkPravila.dovoljeniIdji(KrogNaprave.krog(c).clani().map { runCatching { KrogZaupanja.idIzKljuca(it.kljuc) }.getOrNull() }, nas)
                .forEach { dovoljeni.put(it) }
            val telo = JSONObject().put("allow", dovoljeni).put("ttl", 120).toString().toByteArray()
            val z = Request.Builder().url("https://$GOSTITELJ/v1/presence").header("User-Agent", "SafeerLink/1.0")
                .post(telo.toRequestBody("application/json".toMediaType()))
            podpisaneGlave("POST", "/v1/presence", telo).forEach { (k, v) -> z.header(k, v) }
            return http.newCall(z.build()).execute().use { it.isSuccessful }
        }

        private fun zanka(c: Context) {
            var cakaj = 5_000L
            while (true) {
                if (!(vklopljen(c) && HubKrmilnik.tece() && HubKrmilnik.vrata() > 0)) { Thread.sleep(15_000); continue }
                val zacetek = System.currentTimeMillis()
                var sporocilo = "konec"
                try {
                    if (!objavi(c)) throw IllegalStateException("prisotnost zavrnjena")
                    val konec = java.util.concurrent.CountDownLatch(1)
                    val z = Request.Builder().url("https://$GOSTITELJ/v1/listen").header("User-Agent", "SafeerLink/1.0")
                    podpisaneGlave("GET", "/v1/listen").forEach { (k, v) -> z.header(k, v) }
                    val ws = http.newWebSocket(z.build(), object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) { Log.i(TAG, "Hub te naprave je dosegljiv prek $GOSTITELJ") }
                        override fun onMessage(webSocket: WebSocket, text: String) {
                            val j = try { JSONObject(text) } catch (_: Throwable) { return }
                            val kanal = j.optString("kanal")
                            if (j.optString("type") == "incoming" && GlobalLinkPravila.veljavenKanal(kanal) && GlobalLinkPravila.smeSprejeti(odprtihKanalov.get())) {
                                odprtihKanalov.incrementAndGet()
                                Thread({ try { sprejmi(kanal) } finally { odprtihKanalov.decrementAndGet() } }, "safeer-global-link-kanal").apply { isDaemon = true }.start()
                            }
                        }
                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = konec.countDown()
                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            Log.i(TAG, "Poslusanje prekinjeno (${response?.code ?: t.message})"); konec.countDown()
                        }
                    })
                    // Vsakih 10 s preverimo, ali hub se tece (sicer takoj nehamo sprejemati kanale);
                    // prisotnost obnovimo vsako minuto.
                    var krog = 0
                    while (!konec.await(10, TimeUnit.SECONDS)) {
                        if (!(vklopljen(c) && HubKrmilnik.tece())) { ws.close(1000, "izklop"); break }
                        if (++krog % 6 == 0) try { objavi(c) } catch (_: Throwable) { }
                    }
                } catch (e: Throwable) {
                    sporocilo = e.message ?: "napaka"
                }
                val trajanje = System.currentTimeMillis() - zacetek
                // Prvi ponovni poskus po 5 s, nato 10, 20 ... do 5 min; po povezavi, ki je zdrzala minuto, spet 5 s.
                val zdaj = GlobalLinkPravila.zamikZdaj(cakaj, trajanje)
                val spanje = GlobalLinkPravila.razprsen(zdaj)
                Log.i(TAG, "Global Link huba: $sporocilo; znova cez ${spanje / 1000} s")
                Thread.sleep(spanje)
                cakaj = GlobalLinkPravila.naslednjiZamik(zdaj)
            }
        }

        /**
         * Kanal releja pride v hub z izvornim naslovom [si.safeer.tv.cast.HubUsmerjevalnik.VIR_RELE], da hub loci relay od lastne
         * naprave (127.0.0.1) in prek releja ne sprejme seznanitve. Neodvisni pregled 13. 12. 2026 (najdba 3): ce vezava na ta naslov
         * ne uspe, kanala NE odpremo (prej brez oznake: hub bi ga imel za lastno napravo in seznanitev prek releja bi spet bila mogoca).
         * Na TV ima lo 127.0.0.1/8, zato je vezava obicajno mogoca.
         */
        private fun poveziZOznakoReleja(vrata: Int): Socket {
            val s = Socket()
            try {
                s.bind(InetSocketAddress(InetAddress.getByName(si.safeer.tv.cast.HubUsmerjevalnik.VIR_RELE), 0))
                s.connect(InetSocketAddress("127.0.0.1", vrata), 5_000)
                return s
            } catch (e: Throwable) {
                try { s.close() } catch (_: Throwable) { }
                Log.w(TAG, "Oznaka releja ni mogoca (${e.message}); kanal zavrnjen.")
                throw e
            }
        }

        private fun sprejmi(kanal: String) {
            val tcp = try { poveziZOznakoReleja(HubKrmilnik.vrata()) } catch (_: Throwable) { return }
            val pot = "/v1/accept?kanal=$kanal"
            val z = Request.Builder().url("https://$GOSTITELJ$pot").header("User-Agent", "SafeerLink/1.0")
            try { podpisaneGlave("GET", pot).forEach { (k, v) -> z.header(k, v) } } catch (_: Throwable) { tcp.close(); return }
            http.newWebSocket(z.build(), cev(tcp, takoj = true))
        }
    }

    /** Krajevna vticnica kanala naj vsak kos poslje takoj (TCP_NODELAY); napaka ne sme podreti kanala. */
    internal fun brezZamika(tcp: Socket): Boolean = try { tcp.tcpNoDelay = true; true } catch (_: Throwable) { false }

    /** Poslusalec, ki bajte kanala prenasa v lokalno TCP povezavo in nazaj ([takoj]: brez cakanja na "ready"). */
    internal fun cev(tcp: Socket, takoj: Boolean, cilj: String? = null): WebSocketListener = object : WebSocketListener() {
        init {
            // Brez Naglovega zbiranja: kosi iz releja (16 KiB) so na krajevni zanki (MSS ~64 KiB) vsi »majhni« in bi
            // vsak cakal na potrditev prejsnjega - do 40 ms. Slika oddaljenega zaslona je zato prihajala v sunkih.
            brezZamika(tcp)
        }
        private fun posiljaj(webSocket: WebSocket) {
            Thread({
                val buf = ByteArray(16 * 1024)
                try {
                    val vhod = tcp.getInputStream()
                    while (true) {
                        val n = vhod.read(buf)
                        if (n < 0) break
                        // Polna vrsta: cakamo najvec 10 s (prej brez meje - nit in vticnica sta ostali za vedno).
                        val zacetekVrste = System.currentTimeMillis()
                        var prekinitev = false
                        while (true) {
                            val akcija = GlobalLinkPravila.odlocitevVrste(webSocket.queueSize(), System.currentTimeMillis() - zacetekVrste, tcp.isClosed)
                            if (akcija == GlobalLinkPravila.Akcija.PREKINI) { prekinitev = true; break }
                            if (akcija == GlobalLinkPravila.Akcija.NADALJUJ) break
                            Thread.sleep(10)
                        }
                        if (prekinitev) break
                        if (!webSocket.send(buf.toByteString(0, n))) break
                    }
                } catch (_: Throwable) { }
                webSocket.close(1000, "konec")
            }, "safeer-global-link-tx").apply { isDaemon = true }.start()
        }
        @Volatile private var pripravljen = takoj
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (takoj) { posiljaj(webSocket); return }
            // Hub mora kanal sprejeti v 20 s; sicer ga ni (npr. ravno nehal gostiti) - ne cakamo v nedogled.
            Thread({
                Thread.sleep(20_000)
                if (!pripravljen) {
                    Log.i(TAG, "Hub kanala ni sprejel v 20 s")
                    if (cilj != null) odsotni[cilj] = System.currentTimeMillis()
                    webSocket.cancel(); zapri()
                }
            }, "safeer-global-link-rok").apply { isDaemon = true }.start()
        }
        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!takoj && text == "ready" && !pripravljen) { pripravljen = true; posiljaj(webSocket) }
        }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            try { tcp.getOutputStream().write(bytes.toByteArray()) } catch (_: Throwable) { webSocket.close(1000, "konec") }
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { zapri(); webSocket.close(1000, null) }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = zapri()
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.i(TAG, "Kanal releja ni uspel (${response?.code ?: t.message})")
            if (response?.code == 404 && cilj != null) odsotni[cilj] = System.currentTimeMillis()
            zapri()
        }
        private fun zapri() { try { tcp.close() } catch (_: Throwable) { } }
    }
}
