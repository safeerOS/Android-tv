// Media3: SimpleBasePlayer je oznacen kot @UnstableApi.
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package si.safeer.tv.os

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONObject
import si.safeer.tv.ChromiumEngineView

/**
 * Skupna osnova za vsebino, ki jo zna predvajati le stran sama. LahkaStran uporabi sistemski WebView,
 * zadnja stopnja pa polni pogled brskalnika Safeer (z vsemi zascitami, brez oglasov,
 * predvajanje v ozadju), mi pa jo upravljamo kot vsak drug predvajalnik - kartica Domov,
 * obvestilo, tipke daljinca, zaslon predvajanja. Video pokazemo tako, da pogled pripnemo na
 * zaslon predvajanja; ko ga zapustis, zvok igra naprej.
 *
 * Predvajalnik strani je pogosto v okvirju (iframe) drugega izvora, kamor glavna stran ne seze:
 * zato v vsak okvir ob zacetku vstavimo posrednika ([POSREDNIK_JS]) - ukazi gredo navzdol,
 * stanje navzgor, s standardnim postMessage.
 */
open class SpletniIgralec protected constructor(
    protected val sk: Jamendo.Skladba,
    val pogled: WebView,
    samodejnoNalozi: Boolean,
    private val obNalozeni: (() -> Unit)?
) : SimpleBasePlayer(Looper.getMainLooper()) {

    constructor(ctx: Context, sk: Jamendo.Skladba, obNalozeni: (() -> Unit)? = null) :
        this(sk, ChromiumEngineView(ctx), true, obNalozeni)

    /**
     * Neodvisni pregled 5. 11. 2026: posrednik tece v glavnem svetu vsakega okvirja. Zastavica ima nakljucni del imena
     * (stran je ne more vnaprej nastaviti), stanje okvirja velja samo s kljucem, ki je le v zaprtju posrednika (na pogled -
     * vsak predvajalnik ima svoj pogled).
     */
    private val posrednik = posrednikJs(si.safeer.tv.SpletVarnostPravila.novNonce(), si.safeer.tv.SpletVarnostPravila.novZeton())

    init {
        if (samodejnoNalozi) (pogled as ChromiumEngineView).apply {
            mobilniPogled = true
            settings.mediaPlaybackRequiresUserGesture = false
            isFocusable = false
            val d = resources.displayMetrics
            layout(0, 0, d.widthPixels, d.heightPixels)
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
                    WebViewCompat.addDocumentStartJavaScript(this, posrednik, setOf("*"))
            } catch (_: Exception) { }
            // Brez tega pogled ob smrti izrisovalnika unici samega sebe, igralec pa ga uporablja naprej (NPE v pokazi/gostuj).
            naSmrtIzrisovalnika = { _, _ -> if (!sproscen) javiSmrtStrani() }
            onPageLoaded = nalozeno@ { _, _ ->
                if (sproscen) return@nalozeno
                pripraviNalozenoStran()
            }
        }
    }

    /** Vklopi skupno upravljanje in kino po tem, ko je stran pripravljena. */
    protected fun pripraviNalozenoStran() {
        if (sproscen) return
        if (!nalozenoSporoceno) {
            nalozenoSporoceno = true
            obNalozeni?.invoke()
        }
        pogled.evaluateJavascript(posrednik, null)
        pogled.evaluateJavascript(SpletniVir.SOGLASJE_JS, null)
        ukaz("play")
        ura.postDelayed({ if (!sproscen) ukaz("play") }, 3_000)
        ura.postDelayed({ if (!sproscen && igra && !pripravljeno) ukaz("play") }, 7_000)
        if (kino) {
            vklopiKino()
            ura.postDelayed({ if (!sproscen && kino) pogled.alpha = 1f }, 1_000)
        }
    }

    protected val ura = Handler(Looper.getMainLooper())
    /** Video je na zaslonu predvajanja: stran kaze samo video (slog ponovimo, ker ga nova stran pobrise). */
    protected var kino = false
    protected var igra = true
    /** Kaj zeli uporabnik (tipke, kartica, obvestilo); stran, ki se ustavi sama (odpet pogled), spet zazenemo. */
    private var zelja = true
    private var zadnjiZagon = 0L
    protected var pripravljeno = false
    private var polozaj = 0L
    private var trajanje = C.TIME_UNSET
    private var koncano = 0
    private var naslov = sk.naslov
    private var izvajalec = sk.izvajalec
    protected var sproscen = false
    /** Izrisovalnik strani je ubit: pogleda do sprostitve ne klicemo vec (Android ga dovoli le se odpeti in uniciti). */
    protected var mrtev = false
    private var nalozenoSporoceno = false
    /**
     * Posnetek je del nasega seznama predvajanja: konec javimo po dveh sekundah (ne cakamo, ali bo stran sama zacela
     * svoj naslednji predlog) - naslednji je nas, ne predlog strani.
     */
    var vVrsti = false

    // Zunanji pregled 3. 11. 2026: pavza je prijela samo ovoj - okvir youtube.com/embed dobi ukaz se po uradnem
    // postMessage vmesnika IFrame (enablejsapi=1), ce posrednik v okvirju ne tece.
    protected fun ukaz(c: String, t: Double = 0.0) {
        if (c == "pause") Log.i("SafeerOsMedia", "spletni igralec: ukaz pavza (zelja=$zelja, igra=$igra)")
        ukazJs(c, t)
    }

    private fun ukazJs(c: String, t: Double) {
        if (sproscen || mrtev) return
        pogled.evaluateJavascript("(function(){try{window.postMessage({safeer:'ukaz',c:'$c',t:$t},'*');}catch(e){}" +
            // Neodvisni pregled 4. 11. 2026: ukaz samo okvirjem, katerih gostitelj JE YouTube (ne iskanje podniza v src, ki ujame tudi
            // ?u=youtube.com/embed na tujem gostitelju).
            "try{var f={play:'playVideo',pause:'pauseVideo',seek:'seekTo'}['$c'];if(f){[].forEach.call(document.querySelectorAll('iframe[src]')," +
            "function(x){try{var h=new URL(x.src).hostname;if(h!=='www.youtube.com'&&h!=='youtube.com'&&h!=='www.youtube-nocookie.com')return;" +
            "x.contentWindow.postMessage(JSON.stringify({event:'command',func:f,args:f==='seekTo'?[$t,true]:[]}),'https://'+h);}catch(e){}});}}catch(e){}})()", null)
    }

    /** Vrhnja stran izreze najvecji iframe/video, vsak notranji okvir pa samo svoj dejanski video. */
    protected fun vklopiKino() {
        ukaz("kino")
        pogled.evaluateJavascript(KINO_JS) { r ->
            if (kino && (r == "true" || r?.contains("true") == true)) ura.postDelayed({ if (kino) pogled.alpha = 1f }, 120)
        }
    }

    /**
     * Naloga 109: polna stran posnetka (YouTube) kaze napako predvajalnika - besedilo (`.ytp-error`, »Video unavailable«,
     * »Private video« ...) gre poslusalcu enkrat ([NedelujocePravila.izNapakeYoutube] ga preslika v razlog).
     */
    var obNapakiStrani: ((String) -> Unit)? = null
    private var napakaJavljena = false

    private fun preveriNapakoStrani() {
        if (vgradno || napakaJavljena || obNapakiStrani == null || polozaj > 0L) return
        pogled.evaluateJavascript("(function(){return window.__safeerNapakaStrani||'';})()") { r ->
            if (sproscen || napakaJavljena) return@evaluateJavascript
            val besedilo = try { org.json.JSONArray("[" + (r ?: "\"\"") + "]").optString(0) } catch (_: Exception) { "" }
            if (besedilo.isBlank()) return@evaluateJavascript
            napakaJavljena = true
            Log.i("SafeerOsMedia", "spletni igralec: napaka strani \"${besedilo.lineSequence().firstOrNull().orEmpty().take(60)}\"")
            obNapakiStrani?.invoke(besedilo)
        }
    }

    /**
     * Naloga 113: stran, ki od nalaganja v [YoutubeVrstaPravila.ROK_ZASTOJA_MS] ne zacne igrati (logcat 27. 10. 2026:
     * m.youtube.com obvisi v BUFFERING, position=0, brez napake na strani), javimo poslusalcu enkrat - vrsta gre naprej z
     * obvestilom. Prej je skladba nalagala v nedogled.
     */
    var obZastoju: (() -> Unit)? = null
    var obSmrtiStrani: (() -> Unit)? = null
    private var zastojJavljen = false
    /** Cas nalaganja strani (0 = stran nalaga nekdo drug, npr. LahkaStran, ki ima svoj rok). */
    private var nalozenoOd = 0L
    /**
     * Cetrti slepi pregled 5. 11. 2026 (N-E, odlocitev vodje): zadnji cas (uptime), ko je okvir DRUGEGA izvora (ni na
     * [IZVORI_PREDVAJALNIKA], npr. predvajalnik na CDN) s kljucem posrednika javil, da igra. Tako stanje ni preverjeno
     * (lahko je oglas), zato sme SAMO odloziti zastoj, najvec za YoutubeVrstaPravila.NEPREVERJENO_PODALJSEK_MS (peti slepi
     * pregled, N4) - nikoli polozaja, konca, preskoka ali oznake NI_TOKA. Odlocitev vodje 5. 11. 2026 (z uporabnikove strani:
     * skladbe, ki igra, ne preskocimo): brez meje, ce okvir javi trajanje vsaj 90 s in cas enakomerno narasca
     * ([YoutubeVrstaPravila.NepreverjenoSledenje]).
     */
    private val nepreverjeno = YoutubeVrstaPravila.NepreverjenoSledenje()

    /** Sistem javlja, da zvok (STREAM_MUSIC) igra - tudi ko okvir drugega izvora se ni poslal porocila. */
    private fun zvokIgra(): Boolean = try {
        (pogled.context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager).isMusicActive
    } catch (_: Throwable) { false }

    /** Vsota intervalov (tik 1 s, vsak najvec 2 s), ko je sistem javil aktiven zvok in uporabnik zeli predvajanje; za nadaljevanje pri &t. */
    private var zvokMs = 0L
    private var zadnjiTik = 0L

    private fun preveriZastoj() {
        if (zastojJavljen || obZastoju == null || nalozenoOd == 0L) return
        val zdaj = SystemClock.uptimeMillis()
        val od = nadaljujSek()
        val vgradna = vgradnaStran(sk.povezava, od)
        val izginil = vgradna != null && koncano == 0 && izginotje.velja(zdaj, zvokIgra())
        if (!izginil && !YoutubeVrstaPravila.zastoj(zdaj - nalozenoOd, polozaj, pripravljeno, zelja, nepreverjeno.igra(zdaj),
                nepreverjeno.dolgIgra(zdaj), nepreverjeno.trajanjeDolgo(), nepreverjeno.tekMs(), zvokIgra())) return
        Log.i("SafeerOsMedia", "spletni igralec: ${if (vgradno) "vgradni predvajalnik" else "stran"} " +
            "${if (izginil) "se je ustavila sama" else "ne igra"} pri $od s (zvok=${zvokIgra()}, znak=${nepreverjeno.igra(zdaj)})")
        if (vgradna != null && YoutubeVrstaPravila.poZastojuVgradna(vgradno, imaVgradno = true)) {
            // Vgradni predvajalnik tece v okvirju nase prazne strani (kot na vsaki spletni strani, ki vgradi
            // posnetek): okvir ve, kdo ga vgrajuje, zato ga izdajatelj ne zavrne.
            vgradno = true
            nalozenoOd = SystemClock.uptimeMillis()
            izginotje.novDokument(); polozaj = 0L; pripravljeno = false
            pogled.loadDataWithBaseURL(VGRADNA_OSNOVA, vgradna, "text/html", "utf-8", null)
            return
        }
        javiZastoj()
    }

    private fun javiZastoj() {
        if (zastojJavljen) return
        zastojJavljen = true
        Log.i("SafeerOsMedia", "spletni igralec: zastoj")
        obZastoju?.invoke()
    }

    /** Sistem je ubil izrisovalnik strani (pomnilnik): stran ne bo vec igrala, pogled unici sprostitev. */
    private fun javiSmrtStrani() {
        mrtev = true
        if (zastojJavljen) return
        zastojJavljen = true
        Log.i("SafeerOsMedia", "spletni igralec: izrisovalnik strani je ubit")
        obSmrtiStrani?.invoke()
    }

    private val izginotje = YoutubeVrstaPravila.Izginotje()

    /** Uporabnikova zelja, ne stanje strani: ustavljena stran javi pavzo, rezerva pa mora igrati naprej. */
    val zeliIgrati: Boolean get() = zelja

    /** Mesto (s), od koder naj skladbo nadaljuje rezerva. */
    fun nadaljujSek(cakajoceMs: Long = 0L): Int = YoutubeVrstaPravila.nadaljujSek(izginotje.zadnjeMesto, zvokMs, cakajoceMs)

    private val tik = object : Runnable {
        override fun run() {
            if (sproscen || mrtev) return
            if (kino) vklopiKino()
            if (vgradno && polozaj <= 0L) preveriVgradno()
            preveriNapakoStrani()
            run { val z = SystemClock.uptimeMillis(); if (zelja && zvokIgra()) zvokMs += (z - zadnjiTik).coerceIn(0L, 2_000L); zadnjiTik = z }
            preveriZastoj()
            // Casovniki JS so skupni vsem pogledom procesa; ce jih je brskalnik ustavil, stran ne tece.
            if (zelja) pogled.resumeTimers()
            pogled.evaluateJavascript(STANJE_JS) { r ->
                if (sproscen) return@evaluateJavascript
                val o = try { JSONObject(r ?: "{}") } catch (_: Exception) { JSONObject() }
                // N-E: samo znak, da okvir drugega izvora igra (brez vrednosti) - preklice zastoj, nic drugega.
                if (o.optInt("u") == 1) nepreverjeno.znak(o.optDouble("ut", -1.0), o.optDouble("ud", 0.0), o.optDouble("uc", -1.0),
                    SystemClock.uptimeMillis())
                izginotje.porocilo((o.optDouble("t", 0.0) * 1000).toLong(), zelja, SystemClock.uptimeMillis())
                if (o.has("t")) {
                    pripravljeno = o.optInt("r") >= 2
                    polozaj = (o.optDouble("t", 0.0) * 1000).toLong()
                    trajanje = o.optDouble("d", 0.0).takeIf { it > 0 && it.isFinite() }?.let { (it * 1000).toLong() } ?: C.TIME_UNSET
                    // Stran ob koncu pogosto sama zacne naslednje (YouTube): konec javimo sele, ko obstane.
                    koncano = if (o.optBoolean("e")) koncano + 1 else 0
                    o.optString("n").takeIf { it.isNotBlank() }?.let { naslov = it }
                    o.optString("a").takeIf { it.isNotBlank() }?.let { izvajalec = it }
                    // Stran se je ustavila ali zagnala sama (npr. oglas je koncan): sledimo ji.
                    if (!o.optBoolean("e")) igra = o.optBoolean("p")
                    val zdaj = System.currentTimeMillis()
                    if (zelja && !igra && !o.optBoolean("e") && zdaj - zadnjiZagon > 2_500) { zadnjiZagon = zdaj; ukaz("play") }
                    if (kino && pogled.alpha < 1f && (igra || pripravljeno || polozaj > 0)) {
                        pogled.alpha = 1f
                    }
                }
                invalidateState()
                ura.postDelayed(this, 1_000)
            }
        }
    }

    /** Igra vgradni predvajalnik izdajatelja - rezerva, ko polna stran obstane ([YoutubeVrstaPravila.poZastojuVgradna]). */
    private var vgradno = false

    init {
        ura.postDelayed(tik, 1_500)
        if (samodejnoNalozi) {
            nalozenoOd = SystemClock.uptimeMillis()
            pogled.loadUrl(sk.povezava)
        }
    }

    /** Lastnik posnetka vgradnje ne dovoli (ali predvajalnik javi napako): polna stran je ze obstala, zato naprej. */
    private fun preveriVgradno() {
        if (!vgradno || sproscen) return
        pogled.evaluateJavascript("(function(){return !!window.__safeerNapaka;})()") { r ->
            if (sproscen || !vgradno || r != "true") return@evaluateJavascript
            Log.i("SafeerOsMedia", "vgradni predvajalnik ni dovoljen")
            javiZastoj()
        }
    }

    override fun getState(): State {
        val metapodatki = MediaMetadata.Builder().setTitle(naslov).setArtist(izvajalec).build()
        val postavka = MediaItemData.Builder(sk.id)
            .setMediaItem(MediaItem.Builder().setMediaId(sk.id).setMediaMetadata(metapodatki).build())
            .setMediaMetadata(metapodatki)
            .setDurationUs(if (trajanje == C.TIME_UNSET) C.TIME_UNSET else trajanje * 1000)
            .setIsSeekable(trajanje != C.TIME_UNSET)
            .build()
        return State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAll(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE, Player.COMMAND_RELEASE).build())
            .setPlaylist(listOf(postavka))
            .setPlayWhenReady(igra, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(when { koncano >= (if (vVrsti) 2 else 6) -> Player.STATE_ENDED; pripravljeno -> Player.STATE_READY; else -> Player.STATE_BUFFERING })
            .setContentPositionMs(PositionSupplier.getExtrapolating(polozaj, if (igra && pripravljeno) 1f else 0f))
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        igra = playWhenReady; zelja = playWhenReady
        ukaz(if (playWhenReady) "play" else "pause")
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        polozaj = positionMs.coerceAtLeast(0)
        ukaz("seek", polozaj / 1000.0)
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        igra = false; zelja = false
        ukaz("pause")
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        sproscen = true
        zelja = false
        odpni()
        ura.removeCallbacksAndMessages(null)
        // Unicen pogled ne sme ostati pripet na zaslonu Safeer (skrij() ga je prej znova pripel z gostuj()): pripet
        // drzi zaslon ziv in WebView v kopici do konca dejavnosti (naloga 53, meminfo: WebViews 2 brez brskalnika).
        try { (pogled.parent as? ViewGroup)?.removeView(pogled) } catch (_: Exception) { }
        if (!mrtev) try { pogled.stopLoading(); pogled.loadUrl("about:blank") } catch (_: Exception) { }
        try { pogled.destroy() } catch (_: Exception) { }
        Log.i("SafeerRam", "unicen WebView: polni ChromiumEngineView stopnje 3")
        // Pregled 3. 11. 2026: brez zivih WebView-jev se izrisovalnik konca (prej je ostal do konca procesa).
        LahkiWebViewPool.poUnicenju("polni pogon sproscen")
        return Futures.immediateVoidFuture()
    }

    /** Video na zaslon predvajanja: pogled gre nad povrsino (ki je pri tem predvajalniku prazna). */
    fun pokazi(nad: View) {
        if (sproscen || mrtev) return        // GlasbaStoritev.ustaviPredvajanje: osvezitev zaslona pride med sprostitvijo in koncem storitve, unicen WebView vrze NPE
        val stars = nad.parent as? ViewGroup ?: return
        if (pogled.parent === stars) return
        kino = true
        pogled.alpha = 0f
        pogled.setBackgroundColor(android.graphics.Color.BLACK)
        if (Build.VERSION.SDK_INT >= 26) pogled.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
        odhodOd = 0L; ura.removeCallbacks(straza)
        (pogled.parent as? ViewGroup)?.removeView(pogled)
        stars.addView(pogled, stars.indexOfChild(nad) + 1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        kino = true
        vklopiKino()
    }

    /** Cas odhoda z zaslona predvajanja (0 = na zaslonu ali ze obravnavano) in stanje ob odhodu - [straza]. */
    private var odhodOd = 0L
    private var polozajObOdhodu = 0L
    private var igralObOdhodu = false

    private val straza = Runnable {
        if (sproscen || kino || odhodOd == 0L) return@Runnable
        if (YoutubeVrstaPravila.ozadjeStoji(zelja, igralObOdhodu, polozajObOdhodu, polozaj, SystemClock.uptimeMillis() - odhodOd)) {
            Log.i("SafeerOsMedia", "spletni igralec: stran v ozadju stoji (polozaj $polozaj ms) - premor, nadaljuje cel zaslon")
            igra = false; zelja = false
            ukaz("pause")
            invalidateState()
        }
        odhodOd = 0L
    }

    /** Pogled z zaslona, brez ponovne pripetve; ob sprostitvi, dokler je pogled se ziv in nas. */
    protected fun odpni() {
        kino = false
        pogled.alpha = 0f
        if (Build.VERSION.SDK_INT >= 26 && !mrtev) pogled.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
        (pogled.parent as? ViewGroup)?.removeView(pogled)
    }

    /** Zaslon predvajanja je zaprt: pogled odpnemo, zvok igra naprej (ce stran v ozadju stoji, [straza] da premor). */
    fun skrij() {
        if (sproscen) return                 // pogled je unicen ali vrnjen v zalogo (morda ga ze ima drug predvajalnik)
        if (mrtev) { odpni(); return }
        val bilKino = kino
        odpni()
        zadnja?.get()?.let { gostuj(it) }
        if (zelja) ura.postDelayed({ ukaz("play") }, 400)
        if (bilKino) {
            odhodOd = SystemClock.uptimeMillis(); polozajObOdhodu = polozaj; igralObOdhodu = igra && polozaj > 0L
            ura.removeCallbacks(straza); ura.postDelayed(straza, YoutubeVrstaPravila.ROK_OZADJA_MS + 1_500L)
        }
    }

    /**
     * Odpet pogled Android ustavi. Zato stran, ko ni na zaslonu predvajanja, ostane pripeta na zaslon
     * Safeer, ki je v ospredju (1 tocka, pod vsebino) - kot brskalnik, ki igra v ozadju.
     */
    fun gostuj(a: android.app.Activity) {
        if (kino || sproscen || mrtev || a.isFinishing) return
        if (Build.VERSION.SDK_INT >= 26) pogled.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
        val koren = a.window.decorView as? ViewGroup ?: return
        if (pogled.parent === koren) return
        (pogled.parent as? ViewGroup)?.removeView(pogled)
        koren.addView(pogled, 0, android.widget.FrameLayout.LayoutParams(1, 1))
    }

    /** Zaslon, na katerem je bila stran pripeta, se zapira. */
    fun izgubi(a: android.app.Activity) {
        if (!kino && pogled.parent === a.window.decorView) (pogled.parent as ViewGroup).removeView(pogled)
    }

    companion object {
        /** Stran, v katero vgradimo predvajalnik izdajatelja (osnova za Referer okvirja). */
        private const val VGRADNA_OSNOVA = "https://safeer.si/predvajalnik/"

        /**
         * Prazna stran z vgradnim predvajalnikom za stran posnetka (YouTube): samo predvajalnik, brez cele mobilne
         * strani; zacne pri [odSek]. Za druge strani null.
         */
        internal fun vgradnaStran(stran: String, odSek: Int = 0): String? {
            val u = try { java.net.URL(stran) } catch (_: Exception) { return null }
            val g = u.host.lowercase().removePrefix("www.").removePrefix("m.").removePrefix("music.")
            val id = when {
                g == "youtu.be" -> u.path.trim('/').substringBefore('/')
                g == "youtube.com" && u.path == "/watch" -> Regex("(?:^|&)v=([A-Za-z0-9_-]{6,})").find(u.query.orEmpty())?.groupValues?.get(1).orEmpty()
                else -> ""
            }
            if (id.length < 6 || !id.all { it.isLetterOrDigit() || it == '_' || it == '-' }) return null
            return "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
                "<meta name=\"referrer\" content=\"strict-origin-when-cross-origin\"></head>" +
                "<body style=\"margin:0;background:#000;overflow:hidden\">" +
                "<iframe src=\"https://www.youtube.com/embed/$id?autoplay=1&playsinline=1&rel=0&enablejsapi=1&start=$odSek&origin=https%3A%2F%2Fsafeer.si\" " +
                "allow=\"autoplay; encrypted-media; fullscreen\" referrerpolicy=\"strict-origin-when-cross-origin\" " +
                "style=\"position:fixed;inset:0;width:100vw;height:100vh;border:0\"></iframe></body></html>"
        }

        /** Zadnji zaslon Safeer v ospredju (nastavi ga [GlasbaStoritev]). */
        @Volatile var zadnja: java.lang.ref.WeakReference<android.app.Activity>? = null

        /**
         * Posrednik v vsakem okviru strani. Ukaz {safeer:'ukaz'} izvede na svojem glavnem mediju (ce
         * ga nima: najvecji gumb »play«) in ga poda svojim okvirjem - nasa pavza drzi _safeer_app_bg, da je
         * zascita predvajanja v ozadju ne zazene znova, »play« jo sprosti; okvir z medijem vsako sekundo
         * sporoci stanje vrhnji strani ({safeer:'stanje'}).
         * Neodvisni pregled 5. 11. 2026: stran je window.__safeerAgent lahko nastavila vnaprej (posrednik se ni namestil,
         * upravljanje predvajanja izklopljeno), poslusalec 'message' pa ni preveril posiljatelja - vsak okvir (oglas) je lahko
         * poslal ukaz ali lazno stanje/napako, ki ju Kotlin uposteva (igra, konec, ponovno nalaganje). Zdaj: strogi nacin,
         * zastavica z nakljucnim imenom ([posrednikJs]), ukaz samo od tega okna (Kotlin) ali starsa (posrednik visje),
         * stanje in napaka samo s kljucem iz zaprtja posrednika.
         * Tretji neodvisni pregled 5. 11. 2026 (N6): kljuc ima posrednik v VSAKEM okvirju (tudi oglasa) - stran v okvirju je
         * prepisala getterje medija in nas posrednik je poslal lazno stanje ali napako (preskok skladbe). Vrhnja stran zato
         * sprejme stanje in napako samo z izvora same sebe ali vgradnega predvajalnika ([IZVORI_PREDVAJALNIKA]).
         * Cetrti slepi pregled 5. 11. 2026 (N-E): okvir drugega izvora (predvajalnik na CDN), ki igra, postavi samo cas
         * __safeerOkvirNepreverjenCas in stevila t, d, cas prejema - Kotlin z njimi le odlozi zastoj ([nepreverjeno]).
         * 26. 12. 2026: YouTube posnetku s sinhronizacijami jezik izbere sam; posrednik enkrat na posnetek vklopi izvirnik (oznaka
         * sledi nosi acont=original; izmerjeno na m.youtube.com in /embed/). Med oglasom preklop morda ne prime: ponavlja do minute.
         */
        internal const val POSREDNIK_JS = """(function(){'use strict';var Z='__safeerAgent_'+'__SAFEER_NONCE_AGENTA__',K='__SAFEER_KLJUC_AGENTA__';
          try{if(Object.getOwnPropertyDescriptor(window,Z))return;Object.defineProperty(window,Z,{__proto__:null,value:1,writable:false,configurable:false,enumerable:false});}catch(x){return;}
          try{var origPlay=HTMLMediaElement.prototype.play;HTMLMediaElement.prototype.play=function(){this.muted=false;this.volume=1.0;return origPlay.apply(this,arguments);};}catch(x){}
          function odtisni(el){if(!el)return;try{el.muted=false;el.volume=1.0;}catch(x){}
            var ub=[].slice.call(document.querySelectorAll('button,[role=button],.ytp-mute-button')).filter(function(b){
              var n=(b.getAttribute('aria-label')||b.getAttribute('title')||b.className||'')+'';return /unmute|vklopi zvok|odtisni/i.test(n);});
            if(ub[0])try{ub[0].click();}catch(x){}}
          function glavni(){var m=[].slice.call(document.querySelectorAll('video,audio'));
            return m.filter(function(x){return !x.paused;})[0]||m.sort(function(a,b){return (b.clientWidth*b.clientHeight)-(a.clientWidth*a.clientHeight);})[0];}
          function gumb(){var g=[].slice.call(document.querySelectorAll('button,[role=button]')).filter(function(b){
            var n=(b.getAttribute('aria-label')||b.getAttribute('title')||b.className||'')+'';var r=b.getBoundingClientRect();
            return /\bplay\b|predvajaj/i.test(n)&&r.width>0&&r.height>0;});
            g.sort(function(x,y){var a=x.getBoundingClientRect(),b=y.getBoundingClientRect();return b.width*b.height-a.width*a.height;});
            if(g[0])g[0].click();}
          window.addEventListener('message',function(e){var d=e.data;if(!d||d.safeer!=='ukaz')return;if(e.source!==window&&e.source!==window.parent)return;var m=glavni();
            if(d.c==='play'){window._safeer_app_bg=false;if(m){odtisni(m);if(m.paused){try{m.play();}catch(x){}}}else if(document.querySelector('button,[role=button]'))gumb();}
            else if(d.c==='pause'&&m){window._safeer_app_bg=true;try{m.pause();}catch(x){}}
            else if(d.c==='seek'&&m){try{m.currentTime=d.t;}catch(x){}}
            else if(d.c==='kino'){
              var v=[].slice.call(document.querySelectorAll('video')).filter(function(x){var r=x.getBoundingClientRect();return r.width>40&&r.height>24;})
                .sort(function(a,b){return b.clientWidth*b.clientHeight-a.clientWidth*a.clientHeight;})[0]||document.querySelector('video');
              if(v){odtisni(v);v.setAttribute('data-safeer-only-video','1');var s=document.getElementById('safeer-only-video');if(!s){s=document.createElement('style');s.id='safeer-only-video';(document.head||document.documentElement).appendChild(s);}
                s.textContent='html,body{margin:0!important;padding:0!important;width:100%!important;height:100%!important;background:#000!important;overflow:hidden!important}body>*:not([data-safeer-only-video]){visibility:hidden!important}video[data-safeer-only-video]{visibility:visible!important;position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;object-fit:contain!important;background:#000!important;z-index:2147483647!important}';}
            }
            for(var i=0;i<window.frames.length;i++){try{window.frames[i].postMessage(d,'*');}catch(x){}}});
          if(/(^|\.)youtube(-nocookie)?\.com$/.test(location.hostname||'')){var IZ='',PV='',PN=0;setInterval(function(){try{
            var p=document.getElementById('movie_player'),l=p.getAvailableAudioTracks(),v=p.getVideoData().video_id;if(!v||v===IZ||l.length<2)return;
            var o=function(t){try{return atob((t.id+'').split(';')[1].replace(/-/g,'+').replace(/_/g,'/')).indexOf('original')>=0;}catch(x){return false;}};
            if(v!==PV){PV=v;PN=0;}
            var i=l.filter(o)[0];if(i&&!o(p.getAudioTrack())){p.setAudioTrack(i);PN++;}if(!i||PN>=60||o(p.getAudioTrack()))IZ=v;}catch(x){}},1000);}
          if(window.top!==window){setInterval(function(){
            var er=document.querySelector('.ytp-error');if(er&&er.offsetWidth>0){try{window.top.postMessage({safeer:'napaka',k:K},'*');}catch(x){}}
            var m=glavni();if(m){try{window.top.postMessage({safeer:'stanje',k:K,
            p:!m.paused,t:m.currentTime||0,d:m.duration||0,r:m.readyState,e:!!m.ended},'*');}catch(x){}}},1000);}
          else{var O={__proto__:null};try{var lo=location.origin;if(typeof lo==='string'&&lo!=='null')O[lo]=1;}catch(x){}__SAFEER_IZVORI_AGENTA__
            window.addEventListener('message',function(e){var d=e.data;if(!d||e.source===window||d.k!==K)return;if(O[e.origin]!==1){if(d.safeer==='stanje'&&d.p===true&&typeof d.t==='number'&&d.t>0&&d.t<1e7){var nc=Date.now();window.__safeerOkvirNepreverjenCas=nc;window.__safeerOkvirNepreverjen={t:d.t,d:(typeof d.d==='number'&&d.d>0&&d.d<1e7)?d.d:0,c:nc};}return;}
            if(d.safeer==='stanje'){window.__safeerOkvir={p:d.p,t:d.t,d:d.d,r:d.r,e:d.e};window.__safeerOkvirCas=Date.now();}
            if(d.safeer==='napaka'){window.__safeerNapaka=Date.now();}});
            setInterval(function(){var er=document.querySelector('.ytp-error,yt-playability-error-supported-renderers,ytm-player-error-message-renderer,.player-error-message-container');
              if(er&&er.offsetWidth>0){var t=(er.innerText||'').trim().slice(0,300);if(t){window.__safeerNapakaStrani=t;}}},1000);}
        })()"""

        /**
         * Izvori okvirjev, od katerih vrhnja stran sprejme stanje predvajanja (poleg svojega izvora): vgradni predvajalnik
         * YouTube (vgradnaStran: www.youtube.com/embed, nocookie) in pogosti vgradni predvajalniki spletnih virov. Okvir
         * drugega izvora (oglas) stanja ne doseze - Kotlin bere le stanje vrhnjega medija ([STANJE_JS]).
         */
        internal val IZVORI_PREDVAJALNIKA = listOf(
            "https://www.youtube.com", "https://youtube.com", "https://m.youtube.com", "https://music.youtube.com",
            "https://www.youtube-nocookie.com", "https://player.vimeo.com", "https://www.dailymotion.com",
            "https://geo.dailymotion.com", "https://w.soundcloud.com", "https://bandcamp.com"
        )
        private val IZVOR = Regex("https://[a-z0-9.-]+(:[0-9]{1,5})?")

        /** POSREDNIK_JS z nakljucnim delom imena zastavice in kljucem stanja tega predvajalnika (samo sestnajstiski znaki). */
        internal fun posrednikJs(nonce: String, kljuc: String, izvori: List<String> = IZVORI_PREDVAJALNIKA): String {
            require(si.safeer.tv.SpletVarnostPravila.jeNonce(nonce) && Regex("[0-9a-f]{32,64}").matches(kljuc))
            require(izvori.all { IZVOR.matches(it) })
            val o = izvori.joinToString("") { "O['$it']=1;" }
            return POSREDNIK_JS.replace("__SAFEER_NONCE_AGENTA__", nonce).replace("__SAFEER_KLJUC_AGENTA__", kljuc)
                .replace("__SAFEER_IZVORI_AGENTA__", o)
        }

        /** Stanje: medij vrhnje strani, sicer zadnje stanje okvirja z medijem; naslov iz MediaSession strani. */
        private const val STANJE_JS = """(function(){var m=[].slice.call(document.querySelectorAll('video,audio'));
          m=m.filter(function(x){return !x.paused;})[0]||m.sort(function(a,b){return (b.clientWidth*b.clientHeight)-(a.clientWidth*a.clientHeight);})[0];
          var md=navigator.mediaSession&&navigator.mediaSession.metadata;var n=(md&&md.title)||'',a=(md&&md.artist)||'';
          if(m)return {p:!m.paused,t:m.currentTime||0,d:m.duration||0,r:m.readyState,e:!!m.ended,n:n,a:a};
          var o=window.__safeerOkvir;if(o&&Date.now()-window.__safeerOkvirCas<3000)return {p:o.p,t:o.t,d:o.d,r:o.r,e:o.e,n:n,a:a};
          var u=window.__safeerOkvirNepreverjenCas,un=window.__safeerOkvirNepreverjen;if(typeof u==='number'&&Date.now()-u<3000)return (un&&typeof un.t==='number'&&typeof un.d==='number'&&typeof un.c==='number')?{u:1,ut:un.t,ud:un.d,uc:un.c}:{u:1};
          return {};})()"""

        /**
         * Samo video strani cez ves pogled, ostala stran nevidna (splosen slog, za vsako stran). Cilj je
         * video vrhnje strani, sicer najvecji okvir (predvajalnik v iframu).
         */
        private const val KINO_JS = """(function(){try{
          var c=[].slice.call(document.querySelectorAll('video')).filter(function(x){var r=x.getBoundingClientRect();return r.width>80&&r.height>45;})
            .sort(function(a,b){var ar=a.getBoundingClientRect(),br=b.getBoundingClientRect();return br.width*br.height-ar.width*ar.height;})[0];
          if(!c){var f=[].slice.call(document.querySelectorAll('iframe')).filter(function(x){var r=x.getBoundingClientRect();return r.width>160&&r.height>90;});
            f.sort(function(a,b){var ar=a.getBoundingClientRect(),br=b.getBoundingClientRect();return br.width*br.height-ar.width*ar.height;});c=f[0];}
          if(!c){c=document.querySelector('video')||document.querySelector('iframe');}
          if(!c)return false;
          // Pomembno: samo visibility:hidden ni dovolj. Ko ponovno pokazemo prednike videa, lahko njihovi
          // drugi otroci (YouTube glava, priporocila, komentarji) postanejo vidni. Zato oznacimo tocno pot
          // do predvajalnika in na vsakem predniku skrijemo VSE sorojence te poti.
          [].slice.call(document.querySelectorAll('[data-safeer-path],[data-safeer-player],[data-safeer-hidden]')).forEach(function(x){
            x.removeAttribute('data-safeer-path');x.removeAttribute('data-safeer-player');x.removeAttribute('data-safeer-hidden');});
          c.setAttribute('data-safeer-player','1');
          var child=c,p=c.parentElement;
          while(p&&p!==document.documentElement){
            p.setAttribute('data-safeer-path','1');
            [].slice.call(p.children).forEach(function(x){if(x!==child)x.setAttribute('data-safeer-hidden','1');});
            child=p;p=p.parentElement;
          }
          var st=document.getElementById('safeer-kino');if(!st){st=document.createElement('style');st.id='safeer-kino';(document.head||document.documentElement).appendChild(st);}
          st.textContent='html,body{margin:0!important;padding:0!important;width:100%!important;height:100%!important;background:#000!important;overflow:hidden!important}'+
            '[data-safeer-hidden]{display:none!important}'+
            // Predniki ohranijo velikost (sesut okvir skrije video); odstranimo le, kar bi fiksnemu videu
            // spremenilo izhodisce (transform/filter/contain) ali ga obrezalo.
            '[data-safeer-path]{transform:none!important;filter:none!important;contain:none!important;overflow:visible!important;visibility:visible!important;opacity:1!important}'+
            '[data-safeer-player]{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;'+
            'object-fit:contain!important;z-index:2147483647!important;background:#000!important;transform:none!important;border:0!important;margin:0!important;padding:0!important}';
          return true;}catch(e){return false;}})()"""
    }
}
