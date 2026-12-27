package si.safeer.tv.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import si.safeer.tv.BuildConfig
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Safeer Cast Receiver Service za Android TV (tv-browser-2).
 *
 * Deluje kot zanesljiva storitev v ozadju, ki vzdržuje WebSocket povezavo s Safeer Cast Hubom
 * ali sprejema neposredne ukaze za predvajanje URL-jev in medijskih tokov.
 */
class CastReceiverService : Service() {

    companion object {
        private const val TAG = "SafeerCastReceiver"
        /** Prekinjen prevzem datoteke poskusimo znova toliko krat (z Range od mesta, kjer je ostal). */
        private const val POSKUSOV_PREVZEMA = 6
        private val CAKANJE_PREVZEMA_MS = longArrayOf(2_000, 4_000, 8_000, 15_000, 30_000)
        /** Domaca stran brskalnika; tipka Domov z daljinca Safeer Controla jo odpre. */
        private const val CHANNEL_ID = "safeer_cast_channel"
        private const val NOTIFICATION_ID = 4040

        const val ACTION_START = "si.safeer.tv.cast.START"
        const val ACTION_STOP = "si.safeer.tv.cast.STOP"
        const val ACTION_GATEWAY_CHANGED = "si.safeer.tv.cast.GATEWAY_CHANGED"
        /** Nastavitve ali dovoljenja Safeer Internet Gatewaya so se spremenila (brez nove prijave, ce zmoznost ostane ista). */
        const val ACTION_GATEWAY_PERMISSION = "si.safeer.tv.cast.GATEWAY_PERMISSION"
        const val EXTRA_HUB_URL = "extra_hub_url"
        const val EXTRA_DEVICE_NAME = "extra_device_name"

        /**
         * Privzetega vozlišča ni. Brskalnik je uporaben sam; Hub je nadgradnja, ki jo
         * uporabnik doda, če jo ima. Trdo zapisan naslov bi pomenil, da vsaka nameščena
         * kopija trka na tuje omrežje.
         */
        const val DEFAULT_HUB_URL = ""

        /** Ali je vozlišče sploh nastavljeno na tej napravi. */
        fun isConfigured(context: Context): Boolean =
            !context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_HUB_URL, "").isNullOrBlank()
        const val PREFS_NAME = "safeer_cast_prefs"
        const val KEY_HUB_URL = "hub_url"
        const val KEY_CONTROL_TOKEN = "control_token"
        const val KEY_TICKET_PATH = "hub_ticket_path"

        const val ACTION_OPEN_CAST = "si.safeer.tv.cast.OPEN"
        const val EXTRA_CAST_URL = "cast_url"
        const val EXTRA_CAST_TITLE = "cast_title"
        const val EXTRA_CAST_POSITION = "cast_position"
        /** Ali je bil Safeer na zaslonu, ko je vsebina prisla (sicer jo je uporabnik odprl z obvestilom od drugod). */
        const val EXTRA_CAST_IZ_SAFEERJA = "cast_iz_safeerja"
        private const val WAKE_NOTIFICATION_ID = 4041
        private const val WAKE_CHANNEL_ID = "safeer_cast_wake"

        /** Katero deljenje zaslona stoji za obvestilom o prihajajoci vsebini. */
        internal val obvestiloZaslona = ObvestiloZaslona()

        /** Obvestilo o prihajajoci vsebini ni vec potrebno: vsebina je odprta ali je deljenje zaslona koncano. */
        fun pospraviObvestiloPrebujanja(context: Context) {
            try {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager)
                    .cancel(WAKE_NOTIFICATION_ID)
            } catch (_: Throwable) { }
            obvestiloZaslona.pospravljeno()
        }
        private const val MAX_RECONNECT_ATTEMPTS = 10
        private const val IDLE_RETRY_MS = 600_000L

        /** MainActivity javi, ali je v ospredju; ce ni, naslov odpremo z namero. */
        @Volatile
        var krmilnikVOspredju: Boolean = false

        // Callback vmesnik za povezavo z MainActivity / ChromiumEngineView
        var mediaController: CastMediaController? = null

        /** Tekoča storitev, da lahko aplikacija pošlje stanje predvajanja nazaj pošiljatelju. */
        @Volatile
        var instance: CastReceiverService? = null
            private set

        /**
         * Zadnji seznam naprav, kot ga je javil Hub (cast.devices). Televizor ni samo zaslon:
         * stran Safeer Linka iz njega posilja odprto stran in besedilo, zato mora vedeti, komu.
         */
        @Volatile
        var zadnjeNaprave: String = "[]"
            private set

        /** Stran Safeer Linka se prijavi, da izve za nov seznam naprav in za stanje povezave. */
        @Volatile
        var naSpremembeNaprav: ((String) -> Unit)? = null

        @Volatile
        var naPovezavo: ((Boolean) -> Unit)? = null

        /** Odgovor Huba na nase posiljanje: (ref_id, status, error_code, error). */
        @Volatile
        var naPotrditev: ((String, String, String, String) -> Unit)? = null

        /** Odgovor na ukaz daljinca (control.result) ali zavrnitev sredisca (control.ack), za stran Linka. */
        @Volatile
        var naUkazOdziv: ((JSONObject) -> Unit)? = null

        @Volatile
        var povezan: Boolean = false
            private set

        fun start(context: Context, hubUrl: String? = null, deviceName: String? = null) {
            // Na televizorju s Safeer OS je sprejemnik v Safeer OS; Safeer Browser TV ne sme biti druga naprava v Linku.
            if (!si.safeer.tv.os.Sosed.vodimLink(context)) {
                Log.i(TAG, "Safeer Link te naprave vodi druga Safeer aplikacija - sprejemnika ne zaganjam.")
                return
            }
            // Brez nastavljenega vozlišča storitve sploh ne zaženemo: nobenega obvestila,
            // nobenega omrežnega prometa, nič, kar bi uporabnik brez Huba sploh opazil.
            if (hubUrl.isNullOrBlank() && !isConfigured(context)) {
                Log.i(TAG, "Safeer Hub ni nastavljen - sprejemnika ne zaganjam.")
                return
            }
            val intent = Intent(context, CastReceiverService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_HUB_URL, hubUrl)
                putExtra(EXTRA_DEVICE_NAME, deviceName)
            }
            context.startForegroundService(intent)
        }
    }

    interface CastMediaController {
        fun onCastUrlReceived(url: String, title: String?, startPosition: Double)
        fun onCastControl(action: String, position: Double?, volume: Double?)
        fun getCurrentPlaybackState(): Map<String, Any?>
        fun onContinuityState(state: JSONObject) {}
        fun onMediaSyncState(state: JSONObject) {}

        // Deljenje prek Safeer Linka (besedilo, zaslon, datoteka). Privzeto se ne zgodi nic,
        // da starejsi krmilniki ostanejo veljavni; brskalnik na televizorju jih prepise.
        fun onShareText(od: String, besedilo: String) {}
        fun onShareScreenStarted(url: String, od: String) {}
        fun onShareScreenStopped(id: String) {}
        fun onShareFileReceived(ime: String, pot: java.io.File, od: String) {}
    }

    /** Zaupnik odjemalca [client]: odtis potrdila, ki ga je hub res predstavil (podpis prijave veze izziv nanj - OdtisPrijave). */
    @Volatile private var zaupnikHuba: HubTls.Zaupnik? = null

    /**
     * Odjemalec za Hub: TLS z odtisom potrdila, ki si ga je naprava zapomnila ob seznanitvi.
     * Zgradi se ob vsaki povezavi, da po (ponovni) seznanitvi vzame nov odtis.
     */
    @Volatile
    private var client: OkHttpClient = zgradiOdjemalca()

    private fun zgradiOdjemalca(): OkHttpClient {
        val g = OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
        val odtis = try { HubTls.pripetiOdtis(this) } catch (_: Throwable) { null }
        // Izvoljeni hub (drug clan kroga): poleg odtisa iz oglasa mora potrdilo nositi njegov kljuc iz kroga.
        val kljuc = try { HubKrmilnik.kljucIzvoljenega(this) } catch (_: Throwable) { null }
        val (graditelj, zaupnik) = HubTls.okhttp(g, odtis, kljuc)
        zaupnikHuba = zaupnik
        return graditelj.build()
    }

    private var webSocket: WebSocket? = null
    private var internetPoti: si.safeer.tv.link.AndroidInternetPoti? = null
    private var internetGateway: si.safeer.tv.link.AndroidApplicationGateway? = null
    private var continuity: SafeerContinuity? = null
    private var workspace: SafeerWorkspace? = null
    private var mediaSync: SafeerMediaSync? = null
    private var linaZapiski: LinaZapiskiSinh? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    /** Odgovori preverjevalca doma (`avail.get`) cakajo na dodatke: svoje niti, omejeno stevilo (naprav v domu je malo). */
    private val domDelavci = java.util.concurrent.ThreadPoolExecutor(8, 8, 30L, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue<Runnable>(32)) { r -> Thread(r, "safeer-dom-odgovor").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }
    private var hubUrl: String = DEFAULT_HUB_URL
    /** Global Link: domaci hub ni v tem omrezju, povezava gre prek link.safeer.si (LAN ostane prvi). */
    @Volatile private var prekReleja = false

    /** Naslov za povezavo: LAN ali lokalna vrata releja do izvoljenega huba. */
    private fun aktivniUrl(): String =
        si.safeer.tv.link.GlobalLink.naslov(this, hubUrl, HubKrmilnik.izvoljeniHub(this)?.id, prekReleja)
    /** Id iz kljuca naprave (HubKrmilnik.lastniId); isti, kot ga hub te naprave vpise v krog in oglasa po mDNS. */
    private val deviceId: String by lazy { HubKrmilnik.lastniId() }
    /**
     * Zascita ukazov od naprave do naprave (E2e) za povezavo sprejemnika. Seje prezivijo ponovno povezavo s srediscem:
     * so med programoma, ne med programom in srediscem.
     */
    private val zascita: ZascitaLinka by lazy {
        ZascitaLinka(this, { deviceId }, { besedilo ->
            val w = webSocket
            w != null && povezan && try { w.send(besedilo) } catch (_: Throwable) { false }
        }) { notranje ->
            val w = webSocket
            if (w != null) obdelajSporocilo(w, notranje)
        }
    }
    private var deviceName: String = "Android TV"
    private var isRunning = false
    private var reconnectAttempts = 0

    /**
     * Ko uporabnik odpre Safeer OS, pokazemo vprasanja naprav, ki cakajo na dovoljenje za internet tega telefona
     * (link/InternetVprasanje): iz ozadja jih Android ne dovoli odpreti, obvestila pa so lahko izklopljena.
     */
    private val zasloniInterneta = object : android.app.Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: android.app.Activity) { si.safeer.tv.link.InternetVprasanje.pokaziCakajoce(a) }
        override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
        override fun onActivityStarted(a: android.app.Activity) {}
        override fun onActivityPaused(a: android.app.Activity) {}
        override fun onActivityStopped(a: android.app.Activity) {}
        override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
        override fun onActivityDestroyed(a: android.app.Activity) {}
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        try { application.registerActivityLifecycleCallbacks(zasloniInterneta) } catch (_: Throwable) { }
        // Zacasni torrenti (film iz kataloga, pomoc drugi napravi), ki jih 12 ur nihce ni predvajal, gredo ob zagonu (ZacasniPravila.VELJA_MS).
        if (si.safeer.tv.os.MagnetMotor.naVoljo) Thread({ try { si.safeer.tv.os.MagnetMotor.pocistiZacasne(applicationContext) } catch (_: Throwable) { } }, "safeer-magnet-ciscenje").apply { isDaemon = true; start() }
        // Vklop televizorja iz pripravljenosti: Safeer OS naj bo prvo, kar se vidi (os/VklopTelevizorja).
        si.safeer.tv.os.VklopTelevizorja.namesti(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !si.safeer.tv.os.Sosed.vodimLink(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_GATEWAY_PERMISSION) {
            // Odprti tokovi dovoljenih naprav tecejo naprej; nova prijava je potrebna samo, ko se zmoznost
            // internet.gateway pojavi ali izgine (ta je del cast.register).
            val prej = internetGateway?.dovoljeno
            internetGateway?.osveziIzShrambe()
            val zdaj = internetGateway?.dovoljeno
                ?: getSharedPreferences(si.safeer.tv.link.AndroidApplicationGateway.PREFS, Context.MODE_PRIVATE).getBoolean("gateway_enabled", false)
            if (isRunning && prej != zdaj) connectToHub()
            return START_STICKY
        }
        if (intent?.action == ACTION_GATEWAY_CHANGED) {
            internetGateway?.osveziIzShrambe()
            // Registracija capability je del cast.register, zato obnovimo povezavo brez ustavljanja storitve.
            if (isRunning) connectToHub()
            return START_STICKY
        }

        // Naslov vozlišča: 1. iz namere, 2. iz shranjenih nastavitev, 3. privzeti.
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prejsnjiNaslov = hubUrl
        val fromIntent = intent?.getStringExtra(EXTRA_HUB_URL)
        hubUrl = when {
            !fromIntent.isNullOrBlank() -> fromIntent.also { prefs.edit().putString(KEY_HUB_URL, it).apply() }
            else -> prefs.getString(KEY_HUB_URL, DEFAULT_HUB_URL) ?: DEFAULT_HUB_URL
        }
        intent?.getStringExtra(EXTRA_DEVICE_NAME)?.let { if (it.isNotBlank()) deviceName = it }
        instance = this

        startForeground(NOTIFICATION_ID, buildForegroundNotification())
        // Global Link: ko ta naprava gosti hub, je dosegljiv tudi svojim napravam zunaj doma.
        si.safeer.tv.link.GlobalLink.AgentHuba.zazeni(this)
        si.safeer.tv.link.DatotekeStreznik.pripravi(this)
        // Ze odprte povezave na isti naslov ne odpiramo znova: druga povezava iste naprave bi na hubu
        // zamenjala prvo, prva pa bi obvisela in cez pol minute sprozila nov krog zamenjav.
        val zePovezan = isRunning && povezan && webSocket != null && prejsnjiNaslov == hubUrl
        isRunning = true
        if (!zePovezan) connectToHub()

        return START_STICKY
    }

    private fun connectToHub() {
        if (!isRunning) return
        // Nov rod povezave: prejsnjo zapremo, njeni pozni klici (padec, zaprtje) nic vec ne spremenijo.
        val moj = ++rod
        oznakaOdjave = KrogNaprave.oznakaOdjave(this)      // pred zetonom in podpisom
        webSocket?.cancel()
        webSocket = null
        // Kosi tokov, ki so bili na poti po stari povezavi, so izgubljeni: tokovi se koncajo, odjemalec odpre nove.
        internetGateway?.povezavaIzgubljena()

        if (!hubUrl.startsWith("wss://")) {
            // Brez TLS bi zeton in vse, kar delimo, potovalo v cistem besedilu. Tak Hub naj se posodobi.
            Log.w(TAG, "Hub brez TLS ($hubUrl) - povezava zavrnjena; posodobi Safeer na gostitelju.")
            return
        }
        // Brez pripetega odtisa ali kljuca iz kroga bi sprejeli katerokoli potrdilo (tuj oglas mDNS) in od njega krog.
        if (HubTls.pripetiOdtis(this) == null && HubKrmilnik.kljucIzvoljenega(this) == null) {
            Log.w(TAG, "Hub se ni seznanjen (ni odtisa potrdila); ne povezujem se.")
            obnoviPripetje()
            scheduleReconnect()
            return
        }
        client = zgradiOdjemalca()
        val naslovHuba = aktivniUrl()
        Log.i(TAG, "Povezujem se na Safeer Cast Hub: $naslovHuba (naprava: $deviceId)")
        // S podpisom tudi, ce je nas kljuc v krogu pod starim id-jem: hub nov id sam vpise kot alias.
        val vpisan = try { KrogNaprave.lahkoSPodpisom(this, deviceId) } catch (_: Throwable) { false }
        if (vpisan) zVstopnicoSPodpisom(naslovHuba) { naslov -> odpriPovezavo(naslov, moj) }
        else {
            // Nas kljuc je v krogu pod drugim id (npr. Safeer OS iste naprave): ta id vpisemo kot alias
            // s podpisom, nato pridemo s podpisom tudi sami. Sicer po starem, z zetonom.
            val znani = try { KrogNaprave.znaniIdZaNasKljuc(this) } catch (_: Throwable) { null }
            if (znani != null && HubKrmilnik.izvoljeniHub(this) != null) vpisiAlias(naslovHuba, znani) { uspelo ->
                if (uspelo) zVstopnicoSPodpisom(naslovHuba) { naslov -> odpriPovezavo(naslov, moj) }
                else zVstopnico(naslovHuba, controlToken()) { naslov -> odpriPovezavo(naslov, moj) }
            } else zVstopnico(naslovHuba, controlToken()) { naslov -> odpriPovezavo(naslov, moj) }
        }
    }

    private var obnavljam = false

    /**
     * Do 2.1.239 je preklop na drug hub brez zetona izbrisal pripetje, sprejemnik pa se je vseeno povezal. Taki napravi
     * pripetje vrnemo, a samo hubu iz kroga zaupanja, ki to dokaze s potrdilom: oglaseni odtis IN kljuc clana.
     */
    private fun obnoviPripetje() {
        // Brez shranjenega naslova (npr. po "Pozabi napravo") ne pripenjamo nicesar.
        val shranjenNaslov = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_HUB_URL, null).orEmpty()
        if (obnavljam || shranjenNaslov.isBlank()) return
        obnavljam = true
        val shranjen = shranjenNaslov.substringAfter("://").substringBefore('/')
        HubDiscovery.poisciVse(this) { najdeni ->
            // Najprej hub na shranjenem naslovu, nato drugi clani kroga.
            val kandidati = najdeni.sortedByDescending { it.naslov.contains("//$shranjen/") }
                .filter { it.odtis.isNotBlank() && KrogNaprave.kljucHuba(this, it.id) != null }
            fun poskusi(i: Int) {
                val h = kandidati.getOrNull(i)
                val kljuc = h?.let { KrogNaprave.kljucHuba(this, it.id) }
                if (h == null || kljuc == null) { obnavljam = false; return }
                val odjemalec = HubTls.okhttp(okhttp3.OkHttpClient.Builder(), h.odtis, kljuc).first.build()
                val naslov = "https://" + h.naslov.substringAfter("://").substringBefore('/') + "/cast/health"
                odjemalec.newCall(okhttp3.Request.Builder().url(naslov).build()).enqueue(object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                        Log.i(TAG, "Hub iz kroga se ni potrdil: ${e.javaClass.simpleName}")
                        mainHandler.post { poskusi(i + 1) }
                    }
                    // Kakrsenkoli odgovor pomeni, da je rokovanje TLS z odtisom in kljucem uspelo.
                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        response.close()
                        mainHandler.post {
                            obnavljam = false
                            if (!isRunning || HubTls.pripetiOdtis(this@CastReceiverService) != null) return@post
                            // Med preverjanjem je lahko uporabnik izbral drug hub ali pozabil napravo.
                            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            if (prefs.getString(KEY_HUB_URL, null).orEmpty() != shranjenNaslov) return@post
                            HubTls.shraniOdtis(this@CastReceiverService, h.odtis)
                            prefs.edit().putString(KEY_HUB_URL, h.naslov).apply()
                            hubUrl = h.naslov
                            reconnectAttempts = 0
                        }
                    }
                })
            }
            poskusi(0)
        }
    }

    /** V krog izvoljenega huba vpise ta id kot alias id-ja [znani] (isti kljuc, dokazan s podpisom). */
    private fun vpisiAlias(wsUrl: String, znani: String, naprej: (Boolean) -> Unit) {
        klic("/cast/auth/challenge", JSONObject().put("device_id", znani)) { koda, telo ->
            val j = try { JSONObject(telo) } catch (_: Throwable) { JSONObject() }
            val nonce = j.optString("nonce")
            if (koda != 200 || nonce.isBlank()) { naprej(false); return@klic }
            // Pregled 12. 11. 2026 (S2): odtis iz rokovanja TLS, ne iz polja fp (OdtisPrijave)
            val odtisHuba = OdtisPrijave.zaPodpis(zaupnikHuba?.videni, j.optString("fp")) ?: run { naprej(false); return@klic }
            val podpis = try { KrogNaprave.podpisPrijave(znani, odtisHuba, nonce) } catch (_: Throwable) { naprej(false); return@klic }
            val telo2 = JSONObject().put("device_id", znani).put("nonce", nonce).put("signature", podpis)
                .put("alias", deviceId).put("name", deviceName).put("platform", HubKrmilnik.platforma(this))
            klic("/cast/trust/alias", telo2) { koda2, odgovor ->
                if (koda2 != 200) { Log.i(TAG, "Aliasa v krogu ni bilo mogoce vpisati ($koda2)."); naprej(false); return@klic }
                try { JSONObject(odgovor).optJSONObject("ring")?.let { KrogNaprave.sprejmi(this, it.toString(), oznakaOdjave) } } catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "krog iz prijave ni shranjen", e) }
                Log.i(TAG, "Id $deviceId vpisan v krog kot alias id-ja $znani.")
                naprej(true)
            }
        }
    }

    /**
     * Sredisce je odgovorilo ni_virov (cast.ack ali HTTP 503): obvestilo z imenom naprave, ki nima virov - najvec enkrat na
     * 10 min za isto napravo (HubStoritev.preveriZavrnitevVirov). Ponovna povezava ostane samodejna (scheduleReconnect).
     */
    private fun javiBrezVirov(odgovor: String?) {
        ViriNaprave.zavrnitevIzOdgovora(odgovor) ?: return
        val gostitelj = try { java.net.URI(aktivniUrl()).host.orEmpty().trim('[', ']') } catch (_: Throwable) { "" }
        val lastna = try {
            val n = java.net.InetAddress.getByName(gostitelj)
            gostitelj.isNotEmpty() && (n.isLoopbackAddress || java.net.NetworkInterface.getByInetAddress(n) != null)
        } catch (_: Throwable) { false }
        val ime = HubKrmilnik.izvoljeniHub(this)?.ime?.takeIf { it.isNotBlank() } ?: gostitelj
        HubStoritev.preveriZavrnitevVirov(this, odgovor, ime, lastna)
    }

    private fun osnova(wsUrl: String): String =
        wsUrl.replace(Regex("^wss"), "https").replace(Regex("^ws"), "http")
            .substringBefore("/cast/ws").substringBefore("/link/ws").substringBefore("/safeer/ws").trimEnd('/')

    /** POST JSON na hub; naprej(koda, telo), napaka omrezja = koda 0. */
    private fun klic(pot: String, telo: JSONObject?, naprej: (Int, String) -> Unit) {
        val z = Request.Builder().url("${osnova(aktivniUrl())}$pot")
            .post((telo?.toString() ?: "").toRequestBody("application/json".toMediaTypeOrNull()))
        client.newCall(z.build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: java.io.IOException) { naprej(0, "") }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val odgovor = it.body?.string().orEmpty()
                    // Sredisce nima virov za to napravo (ni_virov): uporabnik izve, katera naprava; poskus se ponovi sam.
                    if (it.code == 503) javiBrezVirov(odgovor)
                    naprej(it.code, odgovor)
                }
            }
        })
    }

    /**
     * Vstopnica s podpisom kljuca naprave (krog zaupanja): izziv -> podpis -> vstopnica. Tako se
     * televizor prijavi tudi izvoljenemu hubu, s katerim ni bil nikoli seznanjen s kodo. Ce hub
     * kroga ne pozna ali nas v njem nima, gre po starem z zetonom.
     */
    private fun zVstopnicoSPodpisom(wsUrl: String, naprej: (String) -> Unit) {
        klic("/cast/auth/challenge", JSONObject().put("device_id", deviceId)) { koda, telo ->
            val j = try { JSONObject(telo) } catch (_: Throwable) { JSONObject() }
            val nonce = j.optString("nonce")
            if (koda != 200 || nonce.isBlank()) {
                // Izvoljeni hub nas pod tem id ne pozna (401), nas kljuc pa ima pod drugim id (npr. Safeer OS
                // te naprave): vpisemo alias in poskusimo znova. Lastni krog tu ne steje - odloca hubov.
                val znani = if (koda == 401 && HubKrmilnik.izvoljeniHub(this) != null) try { KrogNaprave.znaniIdZaNasKljuc(this, razen = deviceId) } catch (_: Throwable) { null } else null
                if (znani != null) {
                    vpisiAlias(wsUrl, znani) { uspelo -> if (uspelo) zVstopnicoSPodpisom(wsUrl, naprej) else zVstopnico(wsUrl, controlToken(), naprej) }
                    return@klic
                }
                Log.i(TAG, "Prijava s podpisom ni mogoca ($koda); z zetonom.")
                zVstopnico(wsUrl, controlToken(), naprej); return@klic
            }
            val odtisHuba = OdtisPrijave.zaPodpis(zaupnikHuba?.videni, j.optString("fp")) ?: run {
                Log.w(TAG, "Odtisa potrdila ni (rokovanje TLS); z zetonom."); zVstopnico(wsUrl, controlToken(), naprej); return@klic
            }
            val podpis = try { KrogNaprave.podpisPrijave(deviceId, odtisHuba, nonce) } catch (e: Throwable) {
                Log.w(TAG, "Podpisa ni bilo mogoce narediti: ${e.message}"); zVstopnico(wsUrl, controlToken(), naprej); return@klic
            }
            klic("/cast/auth/ticket", JSONObject().put("device_id", deviceId).put("nonce", nonce).put("signature", podpis)) { koda2, telo2 ->
                val j2 = try { JSONObject(telo2) } catch (_: Throwable) { JSONObject() }
                val vstopnica = j2.optString("ticket")
                if (koda2 != 200 || vstopnica.isBlank()) {
                    Log.w(TAG, "Hub podpisa ni sprejel ($koda2); z zetonom.")
                    zVstopnico(wsUrl, controlToken(), naprej); return@klic
                }
                j2.optJSONObject("ring")?.let { KrogNaprave.sprejmi(this, it.toString(), oznakaOdjave) }
                shraniSejo(j2.optString("session_token"))
                Log.i(TAG, "Prijava s podpisom kljuca naprave.")
                val locilo = if (wsUrl.contains("?")) "&" else "?"
                naprej("$wsUrl${locilo}ticket=$vstopnica")
            }
        }
    }

    /**
     * Sejni zeton izvoljenega huba (prijava s podpisom) shranimo kot zeton za trenutni hub: z njim
     * naprava po HTTP deli zaslon, datoteke in besedilo, kot bi bila s hubom seznanjena s kodo.
     * Pravega zetona seznanitve (lasten hub, seznanitev s kodo) nikoli ne prepisemo.
     */
    private fun shraniSejo(seja: String) {
        // Pripet odtis brez zetona = hub iz kroga zaupanja (preklop ali izvolitev): seja velja zanj.
        if (seja.isBlank() || (HubKrmilnik.izvoljeniHub(this) == null && HubTls.pripetiOdtis(this) == null)) return
        val trenutni = controlToken().orEmpty()
        if (trenutni.isNotBlank() && !trenutni.startsWith("saf_seja_")) return
        KrogNaprave.zapisiPovezavo(this, oznakaOdjave) { putString(KEY_CONTROL_TOKEN, seja) }
    }

    /** Zeton za Safeer Control; nastavi se ob seznanitvi televizorja. */
    fun controlToken(): String? =
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_CONTROL_TOKEN, null)

    /** Rod trenutne povezave; povecan ob vsakem connectToHub. */
    @Volatile
    private var rod = 0
    /** KrogNaprave.oznakaOdjave ob zacetku te povezave; po odjavi se storitev ustavi in povezave ne zacne vec. */
    @Volatile private var oznakaOdjave = 0L

    private fun odpriPovezavo(naslov: String, moj: Int) {
        if (!isRunning || moj != rod) return
        val request = Request.Builder().url(naslov).build()
        if (BuildConfig.FLAVOR == "telefon" && internetGateway == null) {
            val p = si.safeer.tv.link.AndroidInternetPoti(this)
            internetPoti = p
            internetGateway = si.safeer.tv.link.AndroidApplicationGateway(this, p, posljiBesedilo = { besedilo ->
                val w = webSocket
                w != null && povezan && try { w.send(besedilo) } catch (_: Throwable) { false }
            }) { sporocilo ->
                val w = webSocket
                w != null && povezan && try { w.send(sporocilo.put("id", UUID.randomUUID().toString()).toString()) } catch (_: Throwable) { false }
            }
            // Ob zagonu (npr. po ponovnem zagonu telefona) znova zahtevaj mobilno pot, ce jo je uporabnik dovolil.
            internetGateway?.osveziIzShrambe()
        }

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (moj != rod) { webSocket.cancel(); return }
                Log.i(TAG, if (aktivniUrl() != hubUrl) "Uspešno povezan s Cast Hubom prek Global Linka." else "Uspešno povezan s Cast Hubom!")
                reconnectAttempts = 0
                // Uspeh prek LAN (npr. hub se je zamenjal, rele ga ne pozna): naslednjic spet najprej LAN.
                val u = webSocket.request().url
                if (prekReleja && !si.safeer.tv.link.GlobalLink.jeRele(u.host, u.port)) prekReleja = false
                if (prekReleja) { mainHandler.removeCallbacks(nazajVLan); mainHandler.postDelayed(nazajVLan, 300_000L) }
                povezan = true
                seznamNaprav = SeznamSprememb.Prejemnik()
                try { naPovezavo?.invoke(true) } catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "naPovezavo(true)", e) }

                // 1. Registracija naprave kot Receiver
                val registerMsg = JSONObject().apply {
                    put("id", UUID.randomUUID().toString())
                    put("type", "cast.register")
                    put("payload", JSONObject().apply {
                        put("device_id", deviceId)
                        put("name", deviceName)
                        put("role", "receiver")
                        val zmoznosti = mutableListOf("url", "media", "control", "volume", "seek", "text", "file", "screen", si.safeer.tv.link.Daljinec.ZMOZNOST,
                            si.safeer.tv.link.Daljinec.ZMOZNOST_ZVOK)
                        // Zascita od naprave do naprave: ukaze, odgovore in strani sprejemamo (in posiljamo) po preverjeni seji.
                        zmoznosti.add(E2e.ZMOZNOST)
                        // Seznam naprav: po posnetku samo spremembe (SeznamSprememb) - manj prometa v velikem krogu.
                        zmoznosti.add(SeznamSprememb.ZMOZNOST)
                        if (si.safeer.tv.link.DatotekeStreznik.vklopljeno(this@CastReceiverService)) {
                            zmoznosti.add(si.safeer.tv.link.DatotekeStreznik.ZMOZNOST)
                        }
                        if (BuildConfig.FLAVOR == "telefon" && internetGateway?.dovoljeno == true) {
                            zmoznosti.add("internet.gateway")
                            // Pregled 10. 11. 2026 (B): prehod sprejme internet.open/query iz preverjene seje.
                            zmoznosti.add(si.safeer.tv.link.InternetZascita.ZMOZNOST)
                        }
                        // Safeer Chat: sprejemnik tece stalno, zato sporocila pridejo tudi, ko Safeer OS ni odprt.
                        if (BuildConfig.FLAVOR != "brskalnik") zmoznosti.add(si.safeer.tv.os.KlepetLinka.ZMOZNOST)
                        if (BuildConfig.FLAVOR != "brskalnik") zmoznosti.add("magnet")
                        // Torrent zna prenasati in pretakati drugim napravam v Linku (MagnetPomoc).
                        if (si.safeer.tv.os.MagnetMotor.naVoljo) zmoznosti.add(si.safeer.tv.link.MagnetPomoc.ZMOZNOST)
                        // Seznami predvajanja Medijskega centra so enaki na vseh napravah v Linku (SeznamiSink).
                        if (BuildConfig.FLAVOR != "brskalnik") zmoznosti.add(si.safeer.tv.os.SeznamiSink.ZMOZNOST)
                        // Kljuci in dodatki se sami usklajujejo v ozjem krogu (UskladitevKljucev, dejanje secrets.sync).
                        if (BuildConfig.FLAVOR != "brskalnik") zmoznosti.add(si.safeer.tv.os.UskladitevKljucevPravila.ZMOZNOST)
                        // »Zahtevaj poln dostop« v ozjem krogu: pasico Dovoli / Zavrni ima samo Safeer OS (KrogProsnja).
                        if (BuildConfig.FLAVOR in setOf("os", "tablica", "telefon")) zmoznosti.add(si.safeer.tv.link.KrogProsnjaPravila.ZMOZNOST)
                        // Preverjevalec doma: Safeer OS (televizor, tablica, telefon) zna za dom vprasati dodatke (DomPreverjanje).
                        if (BuildConfig.FLAVOR in setOf("os", "tablica", "telefon")) zmoznosti.add(si.safeer.tv.os.DomPreverjanjePravila.ZMOZNOST)
                        // Povezani zasloni: telefon, tablica in televizor delijo cel zaslon drugi napravi (s potrditvijo na tej).
                        if (BuildConfig.FLAVOR in setOf("os", "tablica", "telefon")) zmoznosti.add(si.safeer.tv.link.Daljinec.ZMOZNOST_DELI_ZASLON)
                        // »Predvajaj na TV« z drugih naprav: identiteta filma ali epizode, TV predvaja z lastnimi viri (media.play).
                        if (BuildConfig.FLAVOR in setOf("os", "tablica", "telefon")) zmoznosti.add("media.play")
                        put("capabilities", org.json.JSONArray(zmoznosti))
                        // Protocol v1: model naprave in katalog aplikacij, ki jih zna ta zaslon zagnati.
                        HubKrmilnik.poljaV1(this@CastReceiverService, "screen", this, HubKrmilnik.prioriteta(this@CastReceiverService))
                        // Seznama namescenih programov sredisce ne dobi vec: z seznamom naprav ga je prejela vsaka naprava v
                        // Linku. Kdor ima na tej napravi dovoljenje za programe, ga dobi z ukazom apps.list (Dostop).
                    })
                }
                webSocket.send(registerMsg.toString())
                continuity = SafeerContinuity(this@CastReceiverService) { msg -> posljiUsklajevanje(webSocket, msg) }
                continuity?.requestLatest()
                workspace = SafeerWorkspace(this@CastReceiverService) { msg -> posljiUsklajevanje(webSocket, msg) }
                mediaSync = SafeerMediaSync(this@CastReceiverService) { msg -> posljiUsklajevanje(webSocket, msg) }
                mediaSync?.requestLatest()
                // Zapiski Line po ozjem krogu (samo ce je na napravi Lina z istim podpisom; glej LinaZapiskiSinh).
                val lz = LinaZapiskiSinh(this@CastReceiverService) { msg -> posljiUsklajevanje(webSocket, msg) }
                linaZapiski = lz
                lz.requestLatest()
                // Hub brez shranjenega stanja ne odgovori: ce ima vsaka naprava zapiske, bi ostali neobjavljeni do naslednje
                // spremembe. Enkratna objava ob povezavi, ko je seznam naprav ze prispel (CodeRabbit, 19. 11. 2026); prejemnik z
                // enakim stanjem ne odgovori (potrebnaObjava), zato zanke ni.
                mainHandler.postDelayed({ if (linaZapiski === lz) try { domDelavci.execute { try { lz.publish() } catch (_: Throwable) { } } } catch (_: Throwable) { } }, 6_000)
                si.safeer.tv.os.LinaVmesnikShramba.poSpremembi = { linaZapiski?.publish() }
                // Imena naprav iz nasega kroga (npr. dana na drugem hubu): hub vzame samo imena znanih clanov.
                if (packageName == si.safeer.tv.os.Sosed.OS) try { KrogNaprave.prevzemiImeTelevizorja(this@CastReceiverService) } catch (_: Throwable) { }
                try {
                    webSocket.send(JSONObject().put("id", UUID.randomUUID().toString()).put("type", "trust.names")
                        .put("payload", JSONObject(KrogNaprave.krog(this@CastReceiverService).json())).toString())
                } catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "trust.names", e) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (moj != rod) return
                handleIncomingMessage(webSocket, text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                // Hub zapira (npr. ker je ista naprava prisla z novo povezavo): odgovorimo, sicer
                // OkHttp povezave ne zapre in cez pol minute javi manjkajoci pong.
                webSocket.close(1000, null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (moj != rod) return
                if (response?.code == 503) javiBrezVirov(try { response.body?.string() } catch (_: Throwable) { null })
                Log.w(TAG, "Povezava s hubom padla: ${t.message}. Poskus ponovne povezave...")
                odklopljen()
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (moj != rod) return
                Log.i(TAG, "Povezava zaprta ($code): $reason")
                odklopljen()
                scheduleReconnect()
            }
        })
    }

    /**
     * Naslov odpre v brskalniku tudi takrat, ko ta ni v ospredju. Android 10+ zagon dejavnosti
     * iz ozadja pogosto zavrne, zato poleg neposrednega poskusa objavimo se obvestilo s
     * celozaslonsko namero -- tega sistem odpre sam.
     */
    private fun odpriVBrskalniku(url: String, title: String?, startPos: Double,
                                 deljenjeZaslona: String? = null, besediloObvestila: String? = null) {
        // Naslov je od druge naprave (cast.url, share.screen, handoff, open_url): samo http(s) ali nasa domaca stran.
        if (!si.safeer.tv.SpletVarnostPravila.vhodniNaslov(url, si.safeer.tv.SpletVarnostPravila.Vhod.LINK)) return
        // Tablica: poslana stran gre v mobilni Safeer. Deljen zaslon (stran s Huba) ostane v vgrajenem,
        // ki zaupa potrdilu Huba.
        val hub = hubHttpOsnova()
        val mobilna = if (hub.isNotEmpty() && url.startsWith(hub)) null
            else si.safeer.tv.os.Brskalnik.mobilniNaslov(this, url)
        val namera = mobilna ?: si.safeer.tv.os.Brskalnik.namera(this).apply {
            // Safeer OS na TV preda stran TV Browserju (en WebView); drugje je to brskalnik te aplikacije.
            action = ACTION_OPEN_CAST
            putExtra(EXTRA_CAST_URL, url)
            putExtra(EXTRA_CAST_TITLE, title ?: "")
            putExtra(EXTRA_CAST_POSITION, startPos)
            putExtra(EXTRA_CAST_IZ_SAFEERJA, safeerNaZaslonu())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        // Android 10+ zagon dejavnosti iz ozadja zavrne tiho, brez izjeme, zato tega poskusa
        // ne zapisujemo kot uspeh; pravi mehanizem je obvestilo s celozaslonsko namero spodaj.
        try {
            startActivity(namera)
        } catch (e: Exception) {
            Log.w(TAG, "Neposredni zagon brskalnika ni uspel: ${e.message}")
        }
        pripraviKanalZaPrebujanje()
        try {
            val zastavice = android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            val cakajoca = android.app.PendingIntent.getActivity(
                this, WAKE_NOTIFICATION_ID, namera, zastavice)
            val gradnik = android.app.Notification.Builder(this, WAKE_CHANNEL_ID)
            val obvestilo = gradnik
                .setContentTitle("Safeer Link")
                .setContentText(besediloObvestila?.takeIf { it.isNotBlank() } ?: if (title.isNullOrBlank()) url else title)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentIntent(cakajoca)
                .setFullScreenIntent(cakajoca, true)
                .setAutoCancel(true)
                .build()
            val upravitelj = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            upravitelj.notify(WAKE_NOTIFICATION_ID, obvestilo)
            if (deljenjeZaslona != null) obvestiloZaslona.zaZaslon(deljenjeZaslona) else obvestiloZaslona.zaDrugo()
            Log.i(TAG, "Objavljeno obvestilo s celozaslonsko namero za ${si.safeer.tv.os.Zasebno.zaDnevnik(url)}")
        } catch (e: Exception) {
            Log.w(TAG, "Obvestila s celozaslonsko namero ni bilo mogoce objaviti: ${e.message}")
        }
    }

    /**
     * Kanal za prebujanje mora biti IMPORTANCE_HIGH, sicer sistem celozaslonske namere ne odpre.
     * Kanal storitve v ospredju ostane tih, da med gledanjem ne moti.
     */
    private fun pripraviKanalZaPrebujanje() {
        try {
            val upravitelj = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (upravitelj.getNotificationChannel(WAKE_CHANNEL_ID) != null) return
            val kanal = android.app.NotificationChannel(
                WAKE_CHANNEL_ID,
                "Safeer Cast - prihajajoca vsebina",
                android.app.NotificationManager.IMPORTANCE_HIGH
            )
            kanal.description = "Odpre brskalnik, ko telefon poslje povezavo na televizor."
            kanal.setShowBadge(false)
            upravitelj.createNotificationChannel(kanal)
        } catch (e: Exception) {
            Log.w(TAG, "Kanala za prebujanje ni bilo mogoce ustvariti: ${e.message}")
        }
    }


    /**
     * Vzame enokratno vstopnico pri Safeer Controlu in sele nato odpre WebSocket.
     *
     * Vstopnica velja 30 sekund in se porabi ob prvi uporabi, zato jo vzamemo pri vsaki
     * povezavi posebej. Ce zetona ni, se povezemo brez nje (staro vozlisce) in to povemo
     * v dnevniku -- nezasciteno pot pustimo vidno, ne tiho.
     */
    private fun zVstopnico(wsUrl: String, token: String?, naprej: (String) -> Unit) {
        if (token.isNullOrBlank()) {
            Log.w(TAG, "Zeton za Safeer Control ni nastavljen - povezujem se BREZ avtentikacije.")
            naprej(wsUrl)
            return
        }
        val osnova = wsUrl.replace(Regex("^wss"), "https").replace(Regex("^ws"), "http")
            .substringBefore("/cast/ws").substringBefore("/link/ws").substringBefore("/safeer/ws")
            .trimEnd('/')
        val zahteva = Request.Builder()
            .url("$osnova${ticketPath()}")
            .addHeader("X-Safeer-Token", token)
            .post("".toRequestBody("application/json".toMediaTypeOrNull()))
            .build()
        client.newCall(zahteva).enqueue(object : Callback {
            override fun onFailure(call: Call, e: java.io.IOException) {
                Log.w(TAG, "Vstopnice ni bilo mogoce dobiti: ${e.message}")
                // Brez tega bi sprejemnik po padlem hubu obtical brez ponovnega poskusa (in brez izvolitve).
                mainHandler.post { odklopljen(); scheduleReconnect() }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val telo = it.body?.string().orEmpty()
                    if (!it.isSuccessful) {
                        Log.w(TAG, "Control je zavrnil zahtevo za vstopnico (${it.code}).")
                        // Izvoljeni hub nas ne pozna (ne podpisa ne zetona): ne vrtimo se v izvolitvah.
                        if (it.code == 401 && HubKrmilnik.izvoljeniHub(this@CastReceiverService) != null) {
                            mainHandler.post { odklopljen(); HubKrmilnik.hubNasJeZavrnil(this@CastReceiverService) }
                            return
                        }
                        mainHandler.post { odklopljen(); scheduleReconnect() }
                        return
                    }
                    val vstopnica = try {
                        JSONObject(telo).optString("ticket")
                    } catch (e: Exception) {
                        ""
                    }
                    if (vstopnica.isBlank()) {
                        Log.w(TAG, "Odgovor Controla ne vsebuje vstopnice.")
                        // Kot pri vsaki drugi napaki povezave: brez ponovnega poskusa bi sprejemnik obtical.
                        mainHandler.post { odklopljen(); scheduleReconnect() }
                        return
                    }
                    val locilo = if (wsUrl.contains("?")) "&" else "?"
                    naprej("$wsUrl${locilo}ticket=$vstopnica")
                }
            }
        })
    }


    /** Pot do vstopnice, kot jo je objavil Hub (privzeto /cast/ticket). */
    private fun ticketPath(): String =
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TICKET_PATH, null)
            // Starejse iskanje huba je kot privzeto shranilo pot, ki je Hub nima.
            ?.takeIf { it != "/api/auth/ws-ticket" } ?: "/cast/ticket"

    private fun scheduleReconnect() {
        if (!isRunning) return
        reconnectAttempts++
        // Vozlišče je lahko preprosto ugasnjeno. Deset poskusov z naraščajočim premorom,
        // nato mirujemo deset minut -- televizor ne sme vso noč trkati na vrata, ki jih ni.
        val delayMs = if (reconnectAttempts > MAX_RECONNECT_ATTEMPTS) {
            if (reconnectAttempts == MAX_RECONNECT_ATTEMPTS + 1) {
                Log.i(TAG, "Vozlišča ni; poskušam znova vsakih 10 minut.")
            }
            IDLE_RETRY_MS
        } else {
            (reconnectAttempts * 2000L).coerceAtMost(30000L)
        }
        // Po treh neuspehih pogledamo, ali se Safeer Link javlja kje drugje: sredisce je
        // morda prevzel telefon ali racunalnik (ali je dobilo nov naslov). Ce je bil televizor
        // z njim ze seznanjen, HubDiscovery preklopi naslov in zeton brez nove kode.
        if (reconnectAttempts == 3 || (reconnectAttempts > MAX_RECONNECT_ATTEMPTS && reconnectAttempts % 3 == 0)) {
            // Izvoljeni hub je izginil: ce je uporabnik Link prizgal, televizor spet gosti sam.
            if (HubKrmilnik.izvoljeniHub(this) != null && HubKrmilnik.jeZazelen(this)) {
                mainHandler.postDelayed({ HubKrmilnik.izvoljeniHubIzgubljen(this) }, delayMs / 2)
            } else {
                mainHandler.postDelayed({ poisciDrugoSredisce() }, delayMs / 2)
            }
        }
        // Global Link: po dveh neuspehih v LAN poskusimo domaci hub prek link.safeer.si (preden bi naprava
        // razglasila izvoljeni hub za izgubljenega in zacela gostiti sama) - a samo, ce v tem omrezju ni
        // nobenega huba. Ce je (npr. hub se je preselil), ostanemo v LAN in gremo nanj.
        if (reconnectAttempts == 2 && !prekReleja && si.safeer.tv.link.GlobalLink.vklopljen(this) &&
            si.safeer.tv.link.GlobalLink.osnovniId(HubKrmilnik.izvoljeniHub(this)?.id) != null) {
            try {
                HubDiscovery.discover(this, 4000L) { naslov ->
                    if (!isRunning || prekReleja) return@discover
                    if (naslov.isNullOrBlank()) {
                        Log.i(TAG, "Domaci hub ni v tem omrezju; poskusim prek Global Linka.")
                        prekReleja = true
                    } else {
                        if (HubKrmilnik.izvoljeniHub(this) != null && HubKrmilnik.jeZazelen(this)) {
                            // Hub se je zamenjal: samo naslov ne zadostuje (pripet je kljuc starega huba),
                            // zato takoj izvolitev - ta nastavi naslov, id in kljuc novega huba skupaj.
                            Log.i(TAG, "V tem omrezju je drug hub; nova izvolitev.")
                            HubKrmilnik.izvoljeniHubIzgubljen(this)
                        } else {
                            val nov = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_HUB_URL, naslov) ?: naslov
                            if (nov != hubUrl) { Log.i(TAG, "Hub je v tem omrezju na novem naslovu: $nov"); hubUrl = nov; reconnectAttempts = 0 }
                        }
                    }
                }
            } catch (e: Throwable) { Log.w(TAG, "Iskanje huba v LAN: ${e.message}") }
        }
        mainHandler.postDelayed({ connectToHub() }, delayMs)
    }

    /** Na releju: vsakih 5 min preverimo, ali je domaci hub spet v LAN; ce je, gremo domov (hitreje, brez releja). */
    private val nazajVLan = object : Runnable {
        override fun run() {
            if (!isRunning || !prekReleja) return
            Thread({
                if (si.safeer.tv.link.GlobalLink.lanDosegljiv(hubUrl)) mainHandler.post {
                    if (!prekReleja) return@post
                    Log.i(TAG, "Domaci hub je spet v omrezju; zapuscam Global Link.")
                    prekReleja = false
                    si.safeer.tv.link.GlobalLink.izklopi()
                    reconnectAttempts = 0
                    connectToHub()
                } else mainHandler.postDelayed(this, 300_000L)
            }, "safeer-global-link-lan").apply { isDaemon = true }.start()
        }
    }

    private fun poisciDrugoSredisce() {
        if (!isRunning) return
        val prej = hubUrl
        try {
            HubDiscovery.discover(this) { naslov ->
                if (!isRunning || naslov.isNullOrBlank()) return@discover
                val nov = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_HUB_URL, naslov) ?: naslov
                if (nov != prej) {
                    // Naslov zamenjamo; ze nacrtovani ponovni poskus (scheduleReconnect) ga vzame.
                    Log.i(TAG, "Sredisce se je preselilo: $prej -> $nov")
                    hubUrl = nov
                    reconnectAttempts = 0
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Iskanja drugega sredisca ni bilo mogoce zagnati: ${e.message}")
        }
    }

    private fun odklopljen() {
        povezan = false
        zadnjeNaprave = "[]"
        // Tokovi Safeer Internet Gatewaya brez Linka nimajo kam: zaprejo se, odjemalec odpre nove.
        try { internetGateway?.povezavaIzgubljena() } catch (_: Throwable) { }
        try { naPovezavo?.invoke(false) } catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "naPovezavo(false)", e) }
        try { naSpremembeNaprav?.invoke("[]") } catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "naSpremembeNaprav([])", e) }
    }

    /** Nadaljuj na: preda predvajanje/stran izbrani napravi (handoff.request prek Huba). */
    fun nadaljujNa(cilj: String, url: String, naslov: String? = null, polozaj: Double = 0.0): Boolean {
        val msg = SafeerHandoff.sporocilo(cilj, url, naslov ?: "", polozaj) ?: return false
        return posljiSporocilo(msg)
    }

    /**
     * Poslje odprto stran drugi napravi (telefonu, racunalniku ali drugemu zaslonu) prek Huba.
     * Vrne false, ce povezave ni; odgovor Huba (accepted/rejected) pride kot cast.ack.
     */
    fun posljiUrl(cilj: String, url: String, naslov: String?, id: String = UUID.randomUUID().toString()): Boolean {
        if (webSocket == null || !povezan) return false
        val sporocilo = JSONObject().apply {
            put("id", id)
            put("type", "cast.url")
            put("target", cilj)
            put("payload", JSONObject().apply {
                put("url", url)
                put("title", naslov ?: "")
                put("start_position", 0.0)
            })
        }
        // Napravi, ki zascito zna, gre stran samo po preverjeni seji; potrditev pride kot cast.ack (kot prej od sredisca).
        return zascita.poslji(sporocilo)
    }

    /** Seznam naprav iz posnetka in sprememb (SeznamSprememb); nov ob vsaki povezavi - prvo je vedno posnetek. */
    @Volatile private var seznamNaprav = SeznamSprememb.Prejemnik()

    private fun handleIncomingMessage(ws: WebSocket, surovo: String) {
        try {
            // Seznam naprav: posnetek ali spremembe. Naprej gre vedno cel cast.devices; ob vrzeli ali dvomu zahtevamo
            // posnetek, do takrat ostane zadnji pravi seznam.
            val (text, zahtevaj) = seznamNaprav.sprejmi(surovo)
            if (zahtevaj) try { ws.send(SeznamSprememb.zahteva(UUID.randomUUID().toString())) } catch (_: Throwable) { }
            if (text == null) return
            if (JsonLahki.pregloboko(text)) { Log.w(TAG, "Sporocilo zavrzeno: pregloboko gnezdeno ali ni strogi JSON."); return }
            val json = JSONObject(text)
            // Oznaka sporocila je kratka; z zelo dolgo bi odgovor ali potrditev, ki jo ponovi, polnila pomnilnik.
            if (ZascitaLinka.neveljavnaOznaka(json)) { Log.w(TAG, "Sporocilo z neveljavno oznako zavrzeno."); return }
            zascita.pospravi()      // kar predolgo caka na dogovor, klicatelj izve ob vsakem prejetem sporocilu
            // Jedro iz preverjenega kljuca vpise samo ZascitaLinka (za sporocilo iz preverjene seje): kar pride po
            // omrezju s tem poljem, ga izgubi.
            json.remove(ZascitaLinka.POLJE)
            val type = json.optString("type")
            if (type == "cast.devices") zascita.zapomniNaprave(json.optJSONArray("devices"))
            else if (type.startsWith("data.") && zascita.prejmi(json)) return
            obdelajSporocilo(ws, json)
        } catch (e: Throwable) {
            // Tudi Error (npr. StackOverflowError pri razclenjevanju): eno sporocilo ne sme podreti bralne niti.
            Log.e(TAG, "Napaka pri obdelavi vhodnega sporočila: ${e.javaClass.simpleName}")   // brez e.message (vsebina vhoda)
        }
    }

    /**
     * Odgovor na »Odpri tukaj«, ki se zacne brez vprasanja: pocakamo, da deljenje te naprave [posiljatelj] res tece in ga je Hub
     * sprejel - najvec DeljenjePravila.CAKA_ZACETEK_MS (racunalnik caka 8 s). Brez blokiranja glavne niti: preverba vsakih 100 ms.
     */
    private fun pocakajZacetekDeljenja(posiljatelj: String, refId: String, dejanje: String, izid: si.safeer.tv.link.Daljinec.Izid, od: Long) {
        val steklo = si.safeer.tv.link.DeljenjePravila.zacetekPotrjen(si.safeer.tv.link.DeljenjeZaslonaStoritev.tece,
            si.safeer.tv.link.DeljenjeZaslonaStoritev.cilj, posiljatelj, si.safeer.tv.link.DeljenjeZaslonaStoritev.znakGledalca)
        if (steklo || android.os.SystemClock.elapsedRealtime() - od >= si.safeer.tv.link.DeljenjePravila.CAKA_ZACETEK_MS) {
            Log.i(TAG, "Odpri tukaj: deljenje ${if (steklo) "tece" else "se ni steklo v roku"} (${android.os.SystemClock.elapsedRealtime() - od} ms)")
            posljiIzid(posiljatelj, refId, dejanje, izid.zZacetkom(steklo))
            return
        }
        mainHandler.postDelayed({ pocakajZacetekDeljenja(posiljatelj, refId, dejanje, izid, od) }, 100)
    }

    /** Odgovor na ukaz: napravi, ki zascito zna, samo po preverjeni seji (ZascitaLinka); starejsi kot prej. */
    private fun posljiIzid(posiljatelj: String, refId: String, dejanje: String, izid: si.safeer.tv.link.Daljinec.Izid) {
        if (posiljatelj.isBlank()) return
        val poslano = try {
            zascita.poslji(si.safeer.tv.link.Daljinec.sporociloIzida(posiljatelj, refId, dejanje, izid))
        } catch (e: Throwable) {
            Log.w(TAG, "Odgovora na ukaz ni bilo mogoce poslati: ${e.message}"); return
        }
        if (!poslano) Log.w(TAG, "Odgovora na ukaz ni bilo mogoce poslati.")
    }

    /**
     * Ukaz je prisel brez zascite v imenu naprave, ki zascito zna: ne izvedemo ga. Zavrnitev gre NEZASCITENA tistemu, ki
     * ga je poslal (oznaka sredisca): starejsi program iste naprave (isti kljuc, se brez zascite) tako dobi sporocilo
     * »posodobi Safeer« namesto izteka casa. Vsebine ne nosi.
     */
    private fun zavrniNezascitenUkaz(json: JSONObject, posiljatelj: String, msgId: String) {
        val dejanje = (json.optJSONObject("payload") ?: JSONObject()).optString("action", "")
        try {
            zascita.posljiNezasciteno(si.safeer.tv.link.Daljinec.sporociloIzida(posiljatelj, msgId, dejanje,
                si.safeer.tv.link.Daljinec.Izid(false, "Ukaz ni prišel zaščiten. Posodobi Safeer na napravi, ki ga pošilja.", koda = "zascita")))
        } catch (_: Throwable) { }
    }

    /**
     * Obdela sporocilo sredisca ali notranje sporocilo iz preverjene seje. Slednje poda ZascitaLinka z `sender` in s
     * poljem ZascitaLinka.POLJE (jedro iz preverjenega kljuca): po njem - ne po oznaki - se odloca o dostopu.
     */
    private fun obdelajSporocilo(ws: WebSocket, json: JSONObject) {
        try {
            val msgId = json.optString("id", UUID.randomUUID().toString())
            val type = json.optString("type")
            val zascitaJedro = json.optString(ZascitaLinka.POLJE, "")
            if (type in E2e.ZASCITENI_TIPI && zascitaJedro.isEmpty()) {
                // Naprava, ki zascito zna (ali ta naprava sama), teh sporocil ne posilja nezascitenih. Kar pride tako v
                // njenem imenu, ni od nje - ali pa ga je na poti kdo razgalil.
                val odKoga = json.optString("sender", "")
                if (odKoga.isNotBlank() && Dostop.zahtevaZascito(this, odKoga)) {
                    Log.i(TAG, "Zavrnjeno: $type brez zascite v imenu naprave, ki zascito zna.")
                    if (type == "control.command") zavrniNezascitenUkaz(json, odKoga, msgId)
                    return
                }
            }
            // Na ukaz, ki je sel zasciten, velja samo odgovor iz preverjene seje iste naprave.
            if (type == "control.result" && !zascita.veljaOdgovor(json)) {
                Log.i(TAG, "Zavrnjeno: odgovor na zasciten ukaz ni prisel iz seje naprave, ki smo jo vprasali.")
                return
            }

            if (type == "trust.update" || type == "trust.proposal") {
                // Krog zaupanja s sredisca: hranimo ga sami (kot Safeer OS v os/LinkOdjemalec), da ta program kljuce
                // naprav pozna tudi, kadar tece sam. Brez kljuca naprave v krogu z njo ni zascite od naprave do naprave.
                // Pregled 10. 11. 2026 (A): samo od sredisca (brez posiljatelja), ne po mesh.route od sosednjega.
                if (!KrogZaupanja.krogOdSredisca(if (json.isNull("sender")) null else json.optString("sender"))) {
                    Log.i(TAG, "Zavrnjeno: $type s posiljateljem ni od sredisca.")
                    return
                }
                json.optJSONObject("payload")?.let { if (type == "trust.proposal") KrogNaprave.sprejmiPredlog(this, it.toString(), oznakaOdjave) else KrogNaprave.sprejmi(this, it.toString(), oznakaOdjave) }
                return
            }
            if (type.startsWith("internet.") && internetGateway?.obdelaj(json) == true) return
            // Nova naprava se pridruzuje Linku: kodo pokaze tudi ta zaslon, ceprav sredisce ni tu.
            if (type.startsWith("pair.") && HubKrmilnik.sporociloPrijave(type, json.optJSONObject("payload")) { id ->
                    try { ws.send(JSONObject().put("id", UUID.randomUUID().toString()).put("type", "pair.reject")
                        .put("payload", JSONObject().put("pair_id", id)).toString()) } catch (_: Throwable) { }
                }) return
            if (type == "sync.data" && Dostop.smeSporocilo(this, json.optString("sender", ""), type)) {
                val payload = json.optJSONObject("payload") ?: JSONObject()
                workspace?.accept(payload) // passive only; never steals focus
                val state = continuity?.accept(payload)
                if (state != null && !state.optBoolean("passive", false)) mainHandler.post { mediaController?.onContinuityState(state) }
                val mediaState = mediaSync?.accept(payload)
                if (mediaState != null) mainHandler.post { mediaController?.onMediaSyncState(mediaState) }
                try { linaZapiski?.accept(payload) } catch (_: Throwable) { }
            }

            if (type == SafeerHandoff.TYPE) {
                if (!Dostop.smeSporocilo(this, json.optString("sender", ""), type, zascita = zascitaJedro)) { sendAck(ws, msgId, "error", "ni_dovoljeno"); return }
                val p = SafeerHandoff.payload(json)
                if (p != null) {
                    // Kot cast.url: predvajalnik v ospredju nadaljuje na polozaju, sicer se odpre brskalnik.
                    val url = p.getString("url"); val naslov = p.optString("title"); val polozaj = p.optDouble("position", 0.0)
                    mainHandler.post {
                        val krmilnik = mediaController
                        if (krmilnik != null && krmilnikVOspredju) krmilnik.onCastUrlReceived(url, naslov, polozaj)
                        else odpriVBrskalniku(url, naslov, polozaj)
                    }
                    sendAck(ws, msgId, "accepted")
                } else sendAck(ws, msgId, "error", "invalid_handoff")
                return
            }

            when (type) {
                "cast.ack" -> {
                    // Prijava ni sprejeta, ker sredisce nima virov: sredisce povezavo zapre (1013), ponovni poskus je samodejen.
                    if (json.optString("error_code") == ViriNaprave.KODA) javiBrezVirov(json.toString())
                    if (json.optString("ref_id", "").isNotBlank()) {
                        try {
                            naPotrditev?.invoke(
                                json.optString("ref_id", ""), json.optString("status", ""),
                                json.optString("error_code", ""), json.optString("error", "")
                            )
                        } catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "naPotrditev", e) }
                    }
                }

                "cast.devices" -> {
                    val naprave = json.optJSONArray("devices")?.toString() ?: "[]"
                    zadnjeNaprave = naprave
                    try { naSpremembeNaprav?.invoke(naprave) } catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "naSpremembeNaprav", e) }
                }

                "cast.url" -> {
                    if (!Dostop.smeSporocilo(this, json.optString("sender", ""), type, zascita = zascitaJedro)) { sendAck(ws, msgId, "error", "ni_dovoljeno"); return }
                    val payload = json.getJSONObject("payload")
                    val url = payload.getString("url")
                    val title = payload.optString("title", "")
                    val startPos = payload.optDouble("start_position", 0.0)
                    // Tedenski pregled 4. 11. 2026: shema od druge naprave (javascript: bi tekel v odprti strani).
                    if (!si.safeer.tv.SpletVarnostPravila.vhodniNaslov(url, si.safeer.tv.SpletVarnostPravila.Vhod.LINK)) {
                        sendAck(ws, msgId, "error", "neveljaven_naslov"); return
                    }

                    Log.i(TAG, "Prejet cast.url: ${si.safeer.tv.os.Zasebno.zaDnevnik(url)} ($title)")
                    mainHandler.post {
                        val krmilnik = mediaController
                        if (krmilnik != null && krmilnikVOspredju) {
                            krmilnik.onCastUrlReceived(url, title, startPos)
                        } else {
                            odpriVBrskalniku(url, title, startPos)
                        }
                    }
                    sendAck(ws, msgId, "accepted")
                }

                "cast.control" -> {
                    if (!Dostop.smeSporocilo(this, json.optString("sender", ""), type, zascita = zascitaJedro)) { sendAck(ws, msgId, "error", "ni_dovoljeno"); return }
                    val payload = json.getJSONObject("payload")
                    val action = payload.getString("action")
                    val position = if (payload.has("position")) payload.getDouble("position") else null
                    val volume = if (payload.has("volume")) payload.getDouble("volume") else null

                    Log.i(TAG, "Prejet cast.control: $action (pos: $position, vol: $volume)")
                    mainHandler.post {
                        mediaController?.onCastControl(action, position, volume)
                    }
                    sendAck(ws, msgId, "accepted")
                }

                "control.result", "control.ack" -> {
                    // Odgovor naprave na nas ukaz (ali zavrnitev sredisca): naprej strani daljinca.
                    if (type == "control.ack" && json.optString("status", "") == "accepted") return
                    if (type == "control.ack") Log.w(TAG, "Sredisce zavrnilo nase sporocilo: ${json.optString("error_code")} ${json.optString("error")}")
                    try { naUkazOdziv?.invoke(json) } catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "naUkazOdziv", e) }
                }

                "control.command" -> {
                    // Ukaz Safeer Controla (ali druge seznanjene naprave) prek sredisca.
                    // Izvede se na glavni niti; odgovor gre nazaj posiljatelju kot control.result.
                    val payload = json.optJSONObject("payload") ?: JSONObject()
                    val posiljatelj = json.optString("sender", "")
                    val dejanje = payload.optString("action", "")
                    val parametri = JSONObject((payload.optJSONObject("params") ?: payload).toString())
                    // Komu gre odgovor ali pretakanje, pove hub (sender), nikoli parametri ukaza.
                    parametri.remove(si.safeer.tv.link.Daljinec.PARAM_POSILJATELJ)
                    if (posiljatelj.isNotBlank()) parametri.put(si.safeer.tv.link.Daljinec.PARAM_POSILJATELJ, posiljatelj)
                    // Seznanitev ni dovoljenje: ukaz izvedemo le napravi, ki ji je uporabnik na TEJ napravi odprl ustrezno
                    // zmoznost (datoteke, programi, predvajalnik, zaslon). Drugi dobijo odgovor »naprava tega ne deli«.
                    // Dotik gledalca deljenega zaslona pride od sredisca pod posiljateljem »gledalec«: to ni naprava,
                    // zato zanj velja svoje pravilo (samo med deljenjem, samo upravljanje - Dostop.smeGledalec).
                    // Znak deljenja doda sredisce, ki deljenje gosti; v izvedbo ukaza ne gre. Gledalcu ne odgovarjamo
                    // (ni naprava v Linku, sredisce bi odgovor zavrnilo).
                    val gledalec = posiljatelj == DostopPravila.GLEDALEC
                    val znakGledalca = parametri.optString(DostopPravila.PARAM_ZNAK_GLEDALCA, "")
                    parametri.remove(DostopPravila.PARAM_ZNAK_GLEDALCA)
                    // Povezani zasloni: »deli cel zaslon« (apps.launch s CEL_ZASLON) ni le zagon programa - zahteva tudi
                    // zaslon (kot screen.start), gledalec pa ga ne sme nikoli. Potrditev Androida na tej napravi ostane.
                    val celZaslon = dejanje.trim().lowercase() == "apps.launch" &&
                        si.safeer.tv.link.Daljinec.CEL_ZASLON in setOf(parametri.optString("app", ""), parametri.optString("package", ""))
                    // »Zahtevaj poln dostop« (circle.*): prosta za Dostop (odloca uporabnik na tej napravi, pravila v os/KrogProsnja),
                    // a samo po preverjeni seji (spodaj) in samo v zmoznostih Safeer OS.
                    val krogDejanje = !gledalec && si.safeer.tv.link.KrogProsnjaPravila.jeDejanje(dejanje) &&
                        BuildConfig.FLAVOR in setOf("os", "tablica", "telefon")
                    val dovoljeno = (if (gledalec) Dostop.smeGledalec(this, dejanje, znakGledalca)
                    else krogDejanje || Dostop.smeDejanje(this, posiljatelj, dejanje, zascitaJedro)) &&
                        (!celZaslon || (!gledalec && Dostop.smeDejanje(this, posiljatelj, "screen.start", zascitaJedro)))
                    if (!dovoljeno) {
                        if (!gledalec) posljiIzid(posiljatelj, msgId, dejanje, si.safeer.tv.link.Daljinec.zavrnitevDostopa(dejanje))
                        return
                    }
                    // Usklajevanje kljucev samo po preverjeni seji (pregled V1/U1): na nezasciteni poti posiljatelja vpise sredisce.
                    if (krogDejanje && zascitaJedro.isEmpty()) {
                        posljiIzid(posiljatelj, msgId, dejanje, si.safeer.tv.link.Daljinec.Izid(false,
                            "Prošnja samo po zaščiteni poti. Posodobi Safeer na napravi, ki jo pošilja.", koda = "zascita"))
                        return
                    }
                    if (!gledalec && DostopPravila.samoZasciteno(dejanje) && zascitaJedro.isEmpty()) {
                        posljiIzid(posiljatelj, msgId, dejanje, si.safeer.tv.link.Daljinec.Izid(false,
                            "Uskladitev ključev samo po zaščiteni poti. Posodobi Safeer na napravi, ki jo pošilja.", koda = "zascita"))
                        return
                    }
                    if (dejanje == si.safeer.tv.os.DomPreverjanjePravila.DEJANJE && BuildConfig.FLAVOR in setOf("os", "tablica", "telefon")) {
                        // Preverjevalec doma: odgovor pocaka na dodatke (dolgo povprasevanje, do 4 s) - ne na glavni niti,
                        // in brez vrstice v dnevniku za vsako vprasanje (odjemalec sprasuje, dokler mreza caka).
                        try {
                            domDelavci.execute {
                                val izid = try {
                                    si.safeer.tv.link.Daljinec.Izid(true, "Razpolozljivost", si.safeer.tv.os.DomPreverjanje.odgovori(this@CastReceiverService, parametri))
                                } catch (e: Throwable) {
                                    SafeerLog.napaka("Sprejemnik", "avail.get", e)
                                    si.safeer.tv.link.Daljinec.Izid(false, "Napaka", koda = "napaka")
                                }
                                posljiIzid(posiljatelj, msgId, dejanje, izid)
                            }
                        } catch (_: java.util.concurrent.RejectedExecutionException) {
                            // Prevec vprasanj hkrati: brez odgovora; odjemalec po izteku casa preveri sam.
                        }
                        return
                    }
                    if (dejanje.trim().lowercase() == "files.list") {
                        // Datoteke te naprave: velika galerija (MediaStore, mape) se bere v ozadju, ne na glavni niti.
                        // Ce je vrsta polna, gre ukaz po stari poti (glavna nit) - odgovor pride v vsakem primeru.
                        val vOzadju = si.safeer.tv.link.DatotekeStreznik.vOzadju {
                            val izid = try {
                                si.safeer.tv.link.Daljinec.seznamDatotek(this@CastReceiverService, parametri)
                            } catch (e: Throwable) {
                                SafeerLog.napaka("Sprejemnik", "files.list", e)
                                si.safeer.tv.link.Daljinec.Izid(false, "Napaka", koda = "napaka")
                            }
                            if (!gledalec) posljiIzid(posiljatelj, msgId, dejanje, izid)
                        }
                        if (vOzadju) return
                    }
                    Log.i(TAG, "Prejet control.command od ${si.safeer.tv.link.LinkVarnostPravila.oznakaZaDnevnik(posiljatelj)}: $dejanje")
                    mainHandler.post {
                        val krmilnik = mediaController
                        val ospredje = if (krmilnik != null && krmilnikVOspredju) krmilnik as? si.safeer.tv.link.Daljinec.VOspredju else null
                        val izid = si.safeer.tv.link.Daljinec.izvedi(this@CastReceiverService, dejanje, parametri, ospredje,
                            si.safeer.tv.SpletDomaca.naslov(this@CastReceiverService)) { url, naslov ->
                            if (krmilnik != null && krmilnikVOspredju) krmilnik.onCastUrlReceived(url, naslov, 0.0)
                            else odpriVBrskalniku(url, naslov, 0.0)
                        }
                        if (gledalec) return@post
                        // »Odpri tukaj« brez vprasanja (trajno dovoljenje): odgovor pove, ali je deljenje res steklo (meritev M1).
                        if (izid.pocakajZacetek) pocakajZacetekDeljenja(posiljatelj, msgId, dejanje, izid, android.os.SystemClock.elapsedRealtime())
                        else posljiIzid(posiljatelj, msgId, dejanje, izid)
                    }
                }

                "cast.ping" -> {
                    val pong = JSONObject().apply {
                        put("id", msgId)
                        put("type", "cast.pong")
                    }
                    ws.send(pong.toString())
                }

                "chat.send" -> {
                    sendAck(ws, msgId, "accepted")
                    if (BuildConfig.FLAVOR != "brskalnik") {
                        try { si.safeer.tv.os.KlepetLinka.prejmi(this@CastReceiverService, json) }
                        catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "klepet", e) }
                    }
                }

                "share.text" -> {
                    val payload = json.optJSONObject("payload") ?: JSONObject()
                    val besedilo = payload.optString("text", "")
                    val od = imePosiljatelja(json)
                    Log.i(TAG, "Prejeto besedilo od ${si.safeer.tv.link.LinkVarnostPravila.oznakaZaDnevnik(json.optString("sender", ""))} (${besedilo.length} znakov)")
                    // Okno v brskalniku se po pol minute zapre samo, napis na zaslonu po nekaj sekundah. Besedilo zato
                    // shranimo v Sporocila (pogovor s to napravo), kjer ga uporabnik najde in kopira tudi pozneje;
                    // obvestilo dobi, kadar okna ni. Safeer Browser TV Sporocil nima.
                    if (BuildConfig.FLAVOR != "brskalnik") {
                        val vOknu = mediaController != null && krmilnikVOspredju
                        try { si.safeer.tv.os.KlepetLinka.prejmi(this@CastReceiverService, json, obvestilo = !vOknu) }
                        catch (e: Throwable) { SafeerLog.napaka("Sprejemnik", "besedilo v Sporocila", e) }
                    }
                    mainHandler.post {
                        val krmilnik = mediaController
                        if (krmilnik != null && krmilnikVOspredju) krmilnik.onShareText(od, besedilo)
                        else pokaziSporocilo("💬 $od", besedilo)
                    }
                    sendAck(ws, msgId, "accepted")
                }

                "share.screen" -> {
                    val payload = json.optJSONObject("payload") ?: JSONObject()
                    val dejanje = payload.optString("action", "")
                    val od = imePosiljatelja(json)
                    val idDeljenja = payload.optString("id", "")
                    if (dejanje == "start" && !Dostop.smeSporocilo(this, json.optString("sender", ""), type, dejanje)) {
                        // Zaslon druge naprave se tu ne odpre sam, ce ji tega nismo dovolili.
                        sendAck(ws, msgId, "error", "ni_dovoljeno")
                        return
                    }
                    if (dejanje == "start") {
                        val pot = payload.optString("path", "")
                        val url = if (pot.startsWith("/")) hubHttpOsnova() + pot else payload.optString("url", "")
                        if (si.safeer.tv.SpletVarnostPravila.vhodniNaslov(url, si.safeer.tv.SpletVarnostPravila.Vhod.LINK)) {
                            Log.i(TAG, "Deljenje zaslona od ${si.safeer.tv.link.LinkVarnostPravila.oznakaZaDnevnik(json.optString("sender", ""))}: ${si.safeer.tv.os.Zasebno.zaDnevnik(url)}")
                            mainHandler.post {
                                val krmilnik = mediaController
                                if (krmilnik != null && krmilnikVOspredju) krmilnik.onShareScreenStarted(url, od)
                                else odpriVBrskalniku(url,
                                    napisZaslona(si.safeer.tv.R.string.ui_share_screen_from, "Zaslon:") + " " + od, 0.0,
                                    idDeljenja, napisZaslona(si.safeer.tv.R.string.ui_share_screen_notice, od, od))
                            }
                        }
                    } else if (dejanje == "stop") {
                        Log.i(TAG, "Deljenje zaslona $idDeljenja je koncano")
                        // Obvestilo »... deli zaslon« nima vec cesa odpreti.
                        if (obvestiloZaslona.obKoncu(idDeljenja)) pospraviObvestiloPrebujanja(this@CastReceiverService)
                        mainHandler.post { mediaController?.onShareScreenStopped(idDeljenja) }
                    }
                    sendAck(ws, msgId, "accepted")
                }

                "share.file" -> {
                    val payload = json.optJSONObject("payload") ?: JSONObject()
                    val ime = payload.optString("name", "datoteka")
                    val pot = payload.optString("path", "")
                    val odtis = payload.optString("sha256", "")
                    val zaGostitelja = payload.optBoolean("for_host", false)
                    // Posiljanje cele mape: relativna mapa, v kateri datoteka pristane (starejsi Hub je ne poslje).
                    val podmapa = HubTokovi.varnaMapa(payload.optString("dir", ""))
                    val od = imePosiljatelja(json)
                    sendAck(ws, msgId, "accepted")
                    if (zaGostitelja || pot.isBlank()) {
                        // Hub tece na tej napravi: datoteka je ze v mapi prenosov.
                        val mapa = HubTokovi.podmapaVarno(HubKrmilnik.mapaZaPrejete(applicationContext), podmapa)
                        mainHandler.post { javiDatoteko(ime, java.io.File(mapa, ime), od) }
                    } else {
                        prevzemiDatoteko(hubHttpOsnova() + pot, ime, od, odtis, podmapa)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Napaka pri obdelavi vhodnega sporočila: ${e.javaClass.simpleName}")   // brez e.message in sledi sklada (vsebina vhoda)
        }
    }

    /** Ali ima ta aplikacija dejavnost na zaslonu (storitev v ospredju sama da pomembnost 125, ne 100). */
    private fun safeerNaZaslonu(): Boolean = try {
        val stanje = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(stanje)
        stanje.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    } catch (_: Throwable) { false }

    /** Napis v jeziku vmesnika (UiText); ce ta se ni pripravljen, v jeziku sistema, sicer [rezerva]. */
    private fun napisZaslona(vir: Int, rezerva: String, vararg deli: Any?): String {
        val izbrani = try { si.safeer.tv.UiText.get(vir, *deli) } catch (_: Throwable) { "" }
        if (izbrani.isNotBlank()) return izbrani
        return try { getString(vir, *deli) } catch (_: Throwable) { rezerva }
    }

    private fun imePosiljatelja(json: JSONObject): String {
        val ime = json.optString("sender_name", "")
        val privzeto = if (ime.isNotBlank()) ime else json.optString("sender", "naprava")
        return si.safeer.tv.link.LinkVzdevki.ime(this, json.optString("sender", ""), privzeto)
    }

    /** Naslov Huba za navadne zahteve HTTP (ws://x:y/cast/ws -> http://x:y). */
    private fun hubHttpOsnova(): String =
        aktivniUrl().replace(Regex("^wss"), "https").replace(Regex("^ws"), "http")
            .substringBefore("/cast/ws").substringBefore("/link/ws").substringBefore("/safeer/ws")
            .trimEnd('/')

    /** Kratko sporocilo uporabniku, kadar brskalnik ni v ospredju. */
    private fun pokaziSporocilo(naslov: String, besedilo: String) {
        try {
            android.widget.Toast.makeText(this, "$naslov: ${besedilo.take(200)}", android.widget.Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Log.w(TAG, "Sporocila ni bilo mogoce pokazati: ${e.message}")
        }
    }

    private fun javiDatoteko(ime: String, pot: java.io.File, od: String) {
        val krmilnik = mediaController
        if (krmilnik != null && krmilnikVOspredju) krmilnik.onShareFileReceived(ime, pot, od)
        else pokaziSporocilo("📁 $od", "Prejeta datoteka: $ime")
    }

    /**
     * Datoteko, ki caka na Hubu, prenesemo v mapo prenosov. V koscih, na lastni niti; ime
     * ostane tako, kot ga je dal posiljatelj, ob trku dobi stevilko kot na namizju.
     */
    /**
     * Prevzem datoteke s Huba. Prekinjen prevzem (izpad Wi-Fi; lastnik, 11. 10. 2026) nadaljuje, kjer je ostal (Range),
     * do POSKUSOV_PREVZEMA krat; kar je ze prislo, je v ».safeer-delno« in dobi koncno ime sele cela s pravim odtisom.
     */
    private fun prevzemiDatoteko(url: String, ime: String, od: String, pricakovanOdtis: String, podmapa: String = "") {
        Thread {
            var delno: java.io.File? = null
            try {
                val mapa = HubTokovi.podmapaVarno(HubKrmilnik.mapaZaPrejete(applicationContext), podmapa)
                val varno = HubTokovi.varnoIme(ime)
                // A8 (5. 11. 2026): ».safeer-delno« in koncno ime zasedena atomarno, brez simbolnih povezav, v mapi.
                delno = HubTokovi.zasediIme(mapa.canonicalFile, "$varno.safeer-delno")
                var razlog = ""
                var cela = false
                for (poskus in 0 until POSKUSOV_PREVZEMA) {
                    if (poskus > 0) Thread.sleep(CAKANJE_PREVZEMA_MS[minOf(poskus - 1, CAKANJE_PREVZEMA_MS.size - 1)])
                    val (izid, r) = prevzemEnkrat(url, delno, pricakovanOdtis)
                    razlog = r
                    if (izid == "ok") { cela = true; break }
                    if (izid == "koncno") break
                }
                if (!cela) throw java.io.IOException(razlog)
                val cilj = HubTokovi.vKoncnoIme(delno, mapa, varno)
                Log.i(TAG, "Datoteka je prenesena")
                mainHandler.post { javiDatoteko(cilj.name, cilj, od) }
            } catch (e: Exception) {
                Log.w(TAG, "Datoteke ni bilo mogoce prevzeti: ${e.javaClass.simpleName}")
                try { delno?.delete() } catch (_: Exception) { }
                mainHandler.post { pokaziSporocilo("📁 $od", "Datoteke $ime ni bilo mogoče prevzeti.") }
            }
        }.start()
    }

    /** En poskus prevzema: ("ok" | "znova" | "koncno", razlog). Nadaljuje od velikosti `delno`, ce Hub zna Range. */
    private fun prevzemEnkrat(url: String, delno: java.io.File, pricakovanOdtis: String): Pair<String, String> {
        val imamo = if (delno.isFile) delno.length() else 0L
        val zahteva = Request.Builder().url(url).get().apply { if (imamo > 0) header("Range", "bytes=$imamo-") }.build()
        return try {
            client.newCall(zahteva).execute().use { odgovor ->
                if (odgovor.code != 200 && odgovor.code != 206) return "koncno" to "Hub je odgovoril ${odgovor.code}"
                val telo = odgovor.body ?: return "znova" to "prazen odgovor"
                val prstni = java.security.MessageDigest.getInstance("SHA-256")
                val nadaljujem = odgovor.code == 206 && imamo > 0
                if (nadaljujem) java.io.FileInputStream(delno).use { v ->
                    val kos = ByteArray(1024 * 1024)
                    while (true) { val n = v.read(kos); if (n < 0) break; prstni.update(kos, 0, n) }
                }
                try {
                    telo.byteStream().use { vhod ->
                        java.io.FileOutputStream(delno, nadaljujem).use { izhod ->
                            val kos = ByteArray(64 * 1024)
                            while (true) {
                                val n = vhod.read(kos)
                                if (n < 0) break
                                izhod.write(kos, 0, n)
                                prstni.update(kos, 0, n)
                            }
                        }
                    }
                } catch (e: java.io.IOException) {
                    return "znova" to (e.message ?: "prevzem prekinjen")
                }
                val dolzina = odgovor.header("Content-Length")?.toLongOrNull()
                if (dolzina != null && delno.length() < dolzina + (if (nadaljujem) imamo else 0L)) return "znova" to "prevzem prekinjen"
                // Datoteka mora biti natanko taka, kot jo je Hub sprejel; sicer je ne obdrzimo.
                val dobljen = prstni.digest().joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
                val pricakovan = pricakovanOdtis.ifBlank { odgovor.header("x-safeer-sha256") ?: "" }
                if (pricakovan.isNotBlank() && pricakovan != dobljen) { delno.delete(); return "koncno" to "prstni odtis se ne ujema" }
                "ok" to ""
            }
        } catch (e: java.io.IOException) {
            "znova" to (e.message ?: "povezava prekinjena")
        }
    }

    /** Poslje poljubno sporocilo sredi scu (npr. control.command s strani daljinca). */
    fun posljiSporocilo(sporocilo: JSONObject): Boolean {
        if (webSocket == null || !povezan) return false
        // Ukaz, stran ali »nadaljuj na napravi« gre napravi, ki zascito zna, samo po preverjeni seji (ZascitaLinka).
        return zascita.poslji(sporocilo)
    }

    private fun sendAck(ws: WebSocket, refId: String, status: String, error: String? = null) {
        val ack = JSONObject().apply {
            put("id", UUID.randomUUID().toString())
            put("type", "cast.ack")
            put("ref_id", refId)
            put("status", status)
            if (error != null) put("error", error)
        }
        ws.send(ack.toString())
    }

    /**
     * Usklajevanje stanja (kaj je odprto, kaj se predvaja, kje): prej je slo vsem napravam v Linku (`target: all`),
     * zdaj vsaki napravi ozjega kroga (odprto ji je vse) posebej - tako ga tudi starejse sredisce ne more dati komu
     * drugemu. Seznam `allow` pove novemu srediscu, komu sme dati zadnje stanje iz svoje shrambe. Zahteve
     * (sync.request) gredo naprej z istim seznamom.
     */
    private fun posljiUsklajevanje(ws: WebSocket, msg: JSONObject): Boolean {
        val dovoljeni = Dostop.napraveZ(this, DostopPravila.Zahteva.VSE)
        msg.put("allow", org.json.JSONArray(dovoljeni))
        if (msg.optString("type") != "sync.data") return try { ws.send(msg.toString()) } catch (_: Throwable) { false }
        if (dovoljeni.isEmpty()) return false
        var poslano = false
        try {
            val naprave = org.json.JSONArray(zadnjeNaprave)
            val ze = HashSet<String>()
            for (i in 0 until naprave.length()) {
                val id = naprave.optJSONObject(i)?.optString("id").orEmpty()
                if (id.isBlank() || id == deviceId || !ze.add(id) || Dostop.jedro(this, id) !in dovoljeni) continue
                val kopija = JSONObject(msg.toString()).put("id", UUID.randomUUID().toString()).put("target", id)
                if (ws.send(kopija.toString())) poslano = true
            }
        } catch (_: Throwable) { }
        return poslano
    }

    private var zadnjaKontinuiteta = ""
    private var zadnjaKontinuitetaOb = 0L

    fun broadcastStatus(state: String, currentUrl: String?, title: String?, position: Double, duration: Double) {
        val statusMsg = JSONObject().apply {
            put("id", UUID.randomUUID().toString())
            put("type", "cast.status")
            put("device_id", deviceId)
            // Kaj ta naprava predvaja, smejo izvedeti samo naprave, ki jim je tu odprt predvajalnik; sredisce stanje
            // posreduje le njim (HubUsmerjevalnik). Prej ga je dobila vsaka naprava v Linku.
            put("allow", org.json.JSONArray(Dostop.napraveZ(this@CastReceiverService, DostopPravila.Zmoznost.PREDVAJALNIK)))
            put("payload", JSONObject().apply {
                put("state", state)
                put("current_url", currentUrl)
                put("title", title)
                put("position", position)
                put("duration", duration)
            })
        }
        webSocket?.send(statusMsg.toString())
        // Predvajanje je najpomembnejsa kontinuiteta: druga naprava lahko nadaljuje na istem mestu.
        // Status pride veckrat na sekundo; kontinuiteto objavimo le ob novem viru ali stanju
        // predvajanja, sicer najvec na 30 s (celoten seznam aktivnosti gre vsem napravam).
        if (currentUrl.isNullOrBlank()) return
        val zdaj = System.currentTimeMillis()
        val kljuc = "$currentUrl|$state"
        if (kljuc == zadnjaKontinuiteta && zdaj - zadnjaKontinuitetaOb < 30_000) return
        zadnjaKontinuiteta = kljuc; zadnjaKontinuitetaOb = zdaj
        continuity?.publish(JSONObject().apply {
            put("surface", "media"); put("url", currentUrl); put("title", title ?: "")
            put("media_title", title ?: ""); put("media_position", position); put("media_duration", duration)
            put("media_playing", state == "playing"); put("updated_by", deviceId)
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        try { application.unregisterActivityLifecycleCallbacks(zasloniInterneta) } catch (_: Throwable) { }
        try { internetGateway?.close() } catch (_: Throwable) { }
        internetGateway = null
        internetPoti = null
        webSocket?.close(1000, "Service stopped")
        webSocket = null
        mainHandler.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        // Staticni klic zapiskov Line ne sme obdrzati ugasnjene storitve (uhajanje); prepise ga naslednja povezava.
        si.safeer.tv.os.LinaVmesnikShramba.poSpremembi = null
        linaZapiski = null
        try { si.safeer.tv.link.ZvokSprejemnik.ustavi() } catch (_: Throwable) { }
        mediaController = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        si.safeer.tv.TihaObvestila.kanal(this)
    }

    private fun buildForegroundNotification(): Notification {
        val builder = Notification.Builder(this, si.safeer.tv.TihaObvestila.kanal(this))
        return builder
            .setContentTitle(getString(si.safeer.tv.R.string.obvestila_ozadje_kanal))
            .setContentText(getString(si.safeer.tv.R.string.ui_cast_ready))
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
    }
}
