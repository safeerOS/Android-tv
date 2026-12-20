package si.safeer.tv

import si.safeer.tv.os.osBarva
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.Dialog
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.widget.*
import org.json.JSONObject
import java.net.URLEncoder

class MainActivity : android.app.Activity(), si.safeer.tv.cast.CastReceiverService.CastMediaController,
    si.safeer.tv.link.Daljinec.VOspredju {

    private val PRIVZETI_SPLETNI_PORTALI = listOf(
        "YouTube" to "https://www.youtube.com",
        "Google" to "https://www.google.com",
        "Gmail" to "https://mail.google.com",
        "RTV 365" to "https://365.rtvslo.si",
        "Reddit" to "https://www.reddit.com",
        "Wikipedia" to "https://www.wikipedia.org"
    )

    private var osStranskaVrstica: si.safeer.tv.os.StranskaVrstica? = null

    internal lateinit var mainRoot: RelativeLayout
    internal lateinit var mobileTopBar: LinearLayout
    internal var mobileBottomBar: LinearLayout? = null
    internal lateinit var btnBack: Button
    private var btnForward: Button? = null
    internal lateinit var btnHome: Button
    internal lateinit var btnReload: Button
    internal lateinit var btnFavorite: Button
    private lateinit var omniboxContainer: LinearLayout
    internal lateinit var tvSecurityLock: TextView
    internal lateinit var editUrl: EditText
    private lateinit var btnClearUrl: TextView
    /** Mikrofon v naslovni vrstici Spleta (ga ni v vseh postavitvah). */
    private var spletGlas: View? = null
    internal lateinit var btnSearchTrigger: TextView
    private lateinit var btnPointerToggle: Button
    private lateinit var btnAddTab: Button
    private lateinit var btnTabCount: Button
    private lateinit var btnMenu: Button
    private var spletZavihki: LinearLayout? = null
    private var spletLinkZnacka: TextView? = null
    private var spletScit: Button? = null
    private var spletSirokiChrome = false
    /** Meni, odprt z daljinca s telefona: tipke daljinca gredo vanj, dokler je odprt. */
    private var meniDaljinca: Dialog? = null
    private lateinit var pageProgressBar: ProgressBar
    internal lateinit var webViewContainer: FrameLayout
    internal lateinit var virtualPointerView: VirtualPointerView

    // Overlays & Secondary Views
    internal lateinit var searchSuggestionsOverlay: LinearLayout
    internal lateinit var portalChipsContainer: LinearLayout
    internal lateinit var suggestionsListContainer: LinearLayout

    internal lateinit var tabSwitcherOverlay: RelativeLayout
    private lateinit var tabsGridView: GridView
    private lateinit var btnNewTabInSwitcher: Button
    private lateinit var btnCloseTabsSwitcher: Button
    private lateinit var btnCloseAllTabs: TextView

    /** »Nadaljuj v aplikaciji ...«: povratek v aplikacijo, ki je odprla zavihek (AplikacijaPovezave). */
    // Poiscemo ga v initViews: v Safeer OS pripraviSafeerSpletChrome izprazni vrstico, preden bi ga lazy poiskal.
    private var btnAplikacija: Button? = null

    internal lateinit var findInPageBar: LinearLayout
    private lateinit var editFindText: EditText
    private lateinit var tvFindMatches: TextView
    private lateinit var btnFindPrev: Button
    private lateinit var btnFindNext: Button
    private lateinit var btnFindClose: Button

    // Managers & Repositories
    internal lateinit var tabManager: TabManager
    private lateinit var repository: BrowserRepository
    private lateinit var downloadHandler: DownloadHandler
    private lateinit var spletIkone: SpletIkone

    internal lateinit var chrome: TvChrome
    internal lateinit var keyRouter: TvKeyRouter
    internal lateinit var playback: HostPlayback
    internal lateinit var channelPad: ChannelDigitPad

    internal var customVideoView: View? = null
    internal var customVideoCallback: WebChromeClient.CustomViewCallback? = null
    private var isDarkModeActive: Boolean = true

    internal fun activeWebView(): ChromiumEngineView? = tabManager.getActiveTab()?.webView

    internal fun activeUrl(): String = tabManager.getActiveTab()?.url ?: ""

    internal fun isChromeFocused(): Boolean {
        if (::mobileTopBar.isInitialized && mobileTopBar.visibility != View.VISIBLE) return false
        return btnBack.hasFocus() || btnForward?.hasFocus() == true || btnHome.hasFocus() || btnReload.hasFocus() ||
            btnFavorite.hasFocus() || spletGlas?.hasFocus() == true || spletScit?.hasFocus() == true || btnPointerToggle.hasFocus() ||
            btnAddTab.hasFocus() || btnTabCount.hasFocus() || btnMenu.hasFocus() ||
            btnClearUrl.hasFocus() || btnSearchTrigger.hasFocus() ||
            editUrl.hasFocus() || mobileTopBar.hasFocus() || spletZavihki?.hasFocus() == true ||
            btnAplikacija?.hasFocus() == true
    }

    internal fun isTopBarFocused(): Boolean = isChromeFocused()

    internal fun nastaviVidnostChrome(vidnost: Int) {
        // Lastnik 30. 10. 2026: vrstica z naslovom na TV ni vedno skrita (skrita le v nacinu spletne aplikacije).
        mobileTopBar.visibility = vidnost
        mobileBottomBar?.visibility = vidnost
    }

    internal fun isTelevisionDevice(): Boolean {
        val ui = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        return ui == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    private fun applySystemUi() {
        if (!isTelevisionDevice()) return
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )
    }

    /** D-Pad strip on the omnibox row. Skip tiny 🔍/✕ inside the URL field — they trap focus into the WebView. */
    internal fun moveChromeFocus(right: Boolean): Boolean {
        // Pregled lupine 5. 11. 2026: sosed je, kar je na zaslonu desno (levo) v isti vrstici - postavitve TV (Nazaj, Domov,
        // Osvezi) in Safeer OS se razlikujejo, stalni seznam je preskakoval. Samo gumbi, ki so res na zaslonu (isShown:
        // btnAddTab je v Safeer OS lahko brez starsa in VISIBLE).
        val chain = listOf(
            btnBack, btnForward, btnReload, btnHome, editUrl, spletGlas, btnFavorite, spletScit,
            btnPointerToggle, btnAddTab, btnTabCount, btnMenu, btnAplikacija
        ).filterNotNull().filter { it.isShown }
        if (chain.isEmpty()) return false
        val focused = currentFocus
        val idx = when {
            focused == null -> -1
            focused === btnSearchTrigger || focused === btnClearUrl -> chain.indexOf(editUrl)
            else -> chain.indexOfFirst { it === focused }
        }
        if (idx < 0) return false
        val xy = IntArray(2)
        val okvirji = chain.map { v -> v.getLocationOnScreen(xy); ZavihkiPravila.Okvir(xy[0], xy[1], v.width, v.height) }
        val next = ZavihkiPravila.sosedVVrstici(okvirji, idx, right)
        if (next < 0) return true
        val target = chain[next]
        if (target !== editUrl) hideKeyboard()
        target.requestFocus()
        return true
    }

    internal fun superDispatchKey(event: KeyEvent): Boolean = super.dispatchKeyEvent(event)

    private fun handlePageScroll(@Suppress("UNUSED_PARAMETER") direction: Int, @Suppress("UNUSED_PARAMETER") scrollY: Int) {
        // Toolbar occupies its own row above the WebView. Sliding it away would leave a blank band.
        if (nacinAplikacije == null && mobileTopBar.translationY != 0f && mobileTopBar.visibility == View.VISIBLE) {
            mobileTopBar.animate().translationY(0f).setDuration(180).start()
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        // Isti APK nosi vse prevode; privzeto odloca jezik televizorja, uporabnik pa
        // lahko v meniju izbere svojega.
        super.attachBaseContext(JezikVmesnika.vKontekstu(newBase))
    }

    /**
     * Lastnik 4. 11. 2026: Scit privzeto vklopljen. Brskalnik ga ponudi ENKRAT ob prvem zagonu samo, ce ga vodi sam
     * (na napravi ni Safeer OS); sistemsko potrditev za VPN da uporabnik v ScitActivity, mi je ne obidemo.
     */
    private fun ponudiScitObZagonu() {
        try {
            if (isFinishing || !hasWindowFocus()) return
            val S = si.safeer.tv.scit.Scit
            if (!si.safeer.tv.scit.ScitPregled.ponudiObZagonu(si.safeer.tv.os.Sosed.vodimLink(this), S.ponujeno(this), S.jeVklopljen(this), S.prejUporabljen(this))) return
            S.oznaciPonujeno(this)
            android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.scit_ime))
                .setMessage(getString(R.string.scit_z_ponudba))
                .setPositiveButton(getString(R.string.scit_z_vklopi)) { _, _ ->
                    try { startActivity(Intent(this, si.safeer.tv.scit.ScitActivity::class.java)) } catch (_: Throwable) { }
                }
                .setNegativeButton(getString(R.string.scit_z_ne_zdaj), null)
                .show()
        } catch (_: Throwable) { }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 30. 11. 2026: po smrti procesa (posodobitev med sejo deljenja) sistem aktivnost znova ustvari z ISTO prvotno namero -
        // removeExtra v obravnavajCastNamero velja samo v pomnilniku, zato je onResume znova odprl mrtvo sejo /cast/screen/
        // (ERR_CONNECTION_REFUSED, z daljincem ni bilo izhoda). Namera iz obnove ali iz zgodovine ni nova zahteva za predvajanje.
        if (ProfilStraniPravila.zavrziCastNamero(savedInstanceState != null,
                ((intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0)) {
            intent?.removeExtra(si.safeer.tv.cast.CastReceiverService.EXTRA_CAST_URL)
        }
        // Lastnik 15. 11. 2026: predpomnilnik spletnih strani na USB disku, ce ga uporabnik ima (pred prvim WebView); disk se
        // izmeri v ozadju, odlocitev velja od naslednjega zagona.
        BrskalnikPredpomnilnik.priklopi(this)
        // B8 (2.1.242): stikalo blokatorja oglasov se ohrani po zagonu (prej je bilo spet vklopljeno).
        AdBlockNastavitve.nalozi(this)
        si.safeer.tv.os.UsbPredpomnilnik.osveziStanje(this)
        // Safeer OS: brskalnik ima isto temo kot domaci zaslon (lastnik, 11. 10. 2026: »zdaj je videti kot 2 razlicni
        // temi«). Barve brskalnika so atributi teme (?attr/osX); Safeer Browser ostane v svoji zeleni AppTheme.
        if (BuildConfig.FLAVOR in setOf("os", "tablica", "telefon")) si.safeer.tv.os.Tema.uporabi(this)
        super.onCreate(savedInstanceState)
        svezaDejavnost = savedInstanceState == null
        // Aplikacijski kontekst v izbranem jeziku: nizi in glava Accept-Language
        // tako sledijo izbiri uporabnika, ne da bi zadrzali Activity v pomnilniku.
        UiText.init(JezikVmesnika.vKontekstu(applicationContext))
        // Agent za sezname groženj (Feodo, URLhaus, Phishing Army ...) in podpisani vir Safeer Threat Intelligence: zacneta
        // cim prej (le zagon niti), da se shranjeni seznami nalagajo v ozadju med izrisom. Prve zahteve v shouldInterceptRequest
        // omejeno pocakajo na to nalaganje (ZascitaZagona, 4. 11. 2026); glavna nit ne caka nikoli.
        ThreatFeedsUpdater.start(this)
        SignedThreatIntel.start(this)
        val brskalnikVsebina = layoutInflater.inflate(R.layout.activity_main, null, false)
        if (jeNavadenZagonIzOs(intent)) {
            osStranskaVrstica = si.safeer.tv.os.StranskaVrstica.ovij(this, brskalnikVsebina,
                si.safeer.tv.os.StranskaVrstica.Razdelek.SPLET)
        }
        setContentView(osStranskaVrstica ?: brskalnikVsebina)
        si.safeer.tv.os.Robovi.uporabi(this)
        if (savedInstanceState == null && BuildConfig.FLAVOR == "brskalnik") window.decorView.postDelayed({ ponudiScitObZagonu() }, 2_500)

        // Barve vrstic delujejo samo do Androida 14; od 15 (API 35, targetSdk 36) jih sistem ne uposteva.
        if (Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION") window.setStatusBarColor(osBarva(R.color.os_ozadje))
            @Suppress("DEPRECATION") window.setNavigationBarColor(Color.parseColor("#000000"))
        }
        applySystemUi()

        repository = BrowserRepository(this)
        downloadHandler = DownloadHandler(this)
        spletIkone = SpletIkone(this) {
            mainHandler.post { osveziOdprteSpletneDomace() }
        }
        isDarkModeActive = getSharedPreferences("safeer_ui_prefs", MODE_PRIVATE).getBoolean("dark_mode", true)

        initViews()
        if (SpletDomaca.jeSafeerOs(this)) pripraviSafeerSpletChrome() else uporabiVektorskeIkoneTv()
        playback = HostPlayback(this)
        // Ujet pretok predamo domacemu predvajalniku, na katerikoli strani smo.
        DashPrevzem.listener = { session ->
            runOnUiThread { playback.playDash(session) }
        }
        DashPrevzem.onNeedPageLicense = {
            runOnUiThread {
                activeWebView()?.evaluateJavascript(
                    "try{window._safeer_medij_report_drm_cfg&&window._safeer_medij_report_drm_cfg()}catch(e){}",
                    null
                )
            }
        }
        chrome = TvChrome(this)
        chrome.poveziFokus()
        poveziObrisStrani()
        channelPad = ChannelDigitPad(this)
        keyRouter = TvKeyRouter(this)
        setupTabManager()
        setupOmnibox()
        setupSearchSuggestions()
        setupTopButtons()
        setupTouchGestures()
        setupFindInPage()

        // Safeer Cast in Hub po prvem izrisu (View.post pred pripetjem okna tece po prvem prehodu izrisa): za prvi izris
        // in zascito nista potrebna (TV 4. 11. 2026: zagon 930 ms proti 305 ms pri TV Bro).
        window.decorView.post { poPrvemIzrisu() }
        installServiceWorkerThreatShield()

        val targetUrl = incomingBrowseUrl(intent)
        // Lastnik 2. 11. 2026 18:25: na televizorju se brskalnik zapre BREZ starih zavihkov (ne zasedajo RAM-a). Nov zagon
        // zacne z domaco stranjo; zavihki se obnovijo samo, ce je sistem aktivnost obnovil (smrt procesa med rabo).
        val restored = if (BrowserMemoryPolicy.obnoviZavihke(ChromiumEngineView.naDotik(this), savedInstanceState != null))
            tabManager.restoreFromFile(this)
        else { try { java.io.File(filesDir, "tabs_state.bin").delete() } catch (_: Exception) {}; false }
        var vstopVLupino = false
        if (targetUrl != null) {
            // Hladen zagon spletne aplikacije v lupini: en zavihek (njen), ob izhodu se unici (zapriAplikacijoVLupini).
            vstopVLupino = jeAplikacijaVLupini(intent, targetUrl)
            val tab = if (vstopVLupino) odpriAplikacijoVLupini(targetUrl, intent)
                else tabManager.createTab(this, targetUrl, true)
            oznaciIzvorZavihka(tab, intent, novZavihek = true)
        } else if (!restored) {
            tabManager.createTab(this, SpletDomaca.naslov(this), true)
        } else if (intent?.getBooleanExtra(si.safeer.tv.os.Brskalnik.EXTRA_ODPRI_DOMACO, false) == true) {
            // Splet iz Safeer OS po obnovi aktivnosti: domaca stran, obnovljeni zavihki ostanejo (lastnik 4. 11. 2026).
            pokaziDomacoZavihek()
        }
        intent?.removeExtra(si.safeer.tv.os.Brskalnik.EXTRA_ODPRI_DOMACO)
        // Pregled lupine 5. 11. 2026: obnova je vrnila vse zavihke in prej aktivnega (npr. 3.) - pravilo lastnika (RAM):
        // ostane samo aktivni zavihek (ZavihkiPravila.zapriOstale, OBNOVA). Drugi krog pregleda 5. 11. 2026: ne ob vstopu v
        // lupino - odpriAplikacijoVLupini je ze pustil en zavihek (APLIKACIJA) in si zapomnil prejsnjega; OBNOVA bi tega
        // zaprla in ob izhodu iz aplikacije bi TabManager v ozadju naredil nov WebView.
        if (ZavihkiPravila.obnovaPustiEnega(restored, vstopVLupino)) pustiEnZavihek(ZavihkiPravila.Namera.OBNOVA)

        if (BuildConfig.DEBUG) {
        debugJsReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    "si.safeer.tv.EVAL_JS" -> {
                        val cmd = intent.getStringExtra("cmd") ?: return
                        tabManager.getActiveTab()?.webView?.evaluateJavascript(cmd, null)
                    }
                    "si.safeer.tv.EXO_SMOKE" -> {
                        SafeerDbg.log("H337", "MainActivity.kt:smoke", "broadcast smoke", JSONObject())
                        playback.playClearSmoke()
                    }
                    "si.safeer.tv.ACTION_OPEN_URL" -> {
                        val url = varenVhod(intent.getStringExtra("url"), SpletVarnostPravila.Vhod.NAMERA) ?: return
                        val newTab = intent.getBooleanExtra("new_tab", false)
                        val activeTab = tabManager.getActiveTab()
                        if (newTab || activeTab == null) {
                            tabManager.createTab(this@MainActivity, url, true)
                        } else {
                            activeTab.webView?.loadUrl(url)
                        }
                        showTvOsd("🌐 Povezava na TV", url.take(50))
                    }
                    "si.safeer.tv.ACTION_CHANNEL_TUNE" -> {
                        val ch = intent.getIntExtra("channel", -1)
                        if (ch > 0) {
                            playback.tuneLiveChannel(ch)
                            showTvOsd("📺 Preklop na kanal", "Kanal $ch")
                        }
                    }
                    "si.safeer.tv.ACTION_PLAY_PAUSE" -> {
                        playback.togglePlayPause()
                    }
                    "si.safeer.tv.ACTION_SEEK" -> {
                        val delta = intent.getIntExtra("seconds", 10)
                        playback.seekBy(delta)
                    }
                    "si.safeer.tv.ACTION_SEARCH" -> {
                        val query = intent.getStringExtra("query") ?: ""
                        val engine = intent.getStringExtra("engine") ?: "google"
                        if (query.isNotEmpty()) {
                            val searchUrl = when (engine.lowercase()) {
                                "youtube", "yt" -> "https://www.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8")
                                "google" -> SmartOmnibox.Iskalnik.GOOGLE.iskanje + URLEncoder.encode(query, "UTF-8")
                                else -> SmartOmnibox.razresi(this@MainActivity, query)?.url ?: return
                            }
                            val activeTab = tabManager.getActiveTab()
                            if (activeTab != null) {
                                activeTab.webView?.loadUrl(searchUrl)
                            } else {
                                tabManager.createTab(this@MainActivity, searchUrl, true)
                            }
                            showTvOsd("🔍 Iskanje ($engine)", query)
                        }
                    }
                    "si.safeer.tv.ACTION_SCREEN_OFF_AUDIO" -> {
                        val enable = intent.getBooleanExtra("enable", true)
                        toggleScreenOffAudio(enable)
                    }
                }
            }
        }
        val debugFilter = android.content.IntentFilter().apply {
            addAction("si.safeer.tv.EVAL_JS")
            addAction("si.safeer.tv.EXO_SMOKE")
            addAction("si.safeer.tv.ACTION_OPEN_URL")
            addAction("si.safeer.tv.ACTION_CHANNEL_TUNE")
            addAction("si.safeer.tv.ACTION_PLAY_PAUSE")
            addAction("si.safeer.tv.ACTION_SEEK")
            addAction("si.safeer.tv.ACTION_SEARCH")
            addAction("si.safeer.tv.ACTION_SCREEN_OFF_AUDIO")
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(debugJsReceiver, debugFilter, Context.RECEIVER_EXPORTED)
            } else {
                // Samo razvojna gradnja (BuildConfig.DEBUG); pred Androidom 13 zastavice ni.
                @Suppress("DEPRECATION", "UnspecifiedRegisterReceiverFlag")
                registerReceiver(debugJsReceiver, debugFilter)
            }
        } catch (_: Exception) {}
        }
        if (BuildConfig.DEBUG && intent?.getBooleanExtra("exo_smoke", false) == true) {
            webViewContainer.post { playback.playClearSmoke() }
        }
        // Safeer OS (lupina) odpre stran Safeer Link neposredno: seznanitev, naprave, daljinec.
        if (intent?.getBooleanExtra(EXTRA_ODPRI_LINK, false) == true) {
            intent.removeExtra(EXTRA_ODPRI_LINK)
            zapomniLinkIzOs(intent)
            webViewContainer.post { odpriSafeerLink() }
        }
        intent?.getStringExtra(EXTRA_SPLETNA_APLIKACIJA)?.let { naslov ->
            val ime = intent.getStringExtra(EXTRA_APLIKACIJA_IME).orEmpty()
            val ozadje = intent.getBooleanExtra(EXTRA_ZVOK_V_OZADJU, false)
            val odlocitev = spletnaIzNamere(intent, naslov)
            intent.removeExtra(EXTRA_SPLETNA_APLIKACIJA)
            webViewContainer.post { odpriSpletnoIzNamere(odlocitev, naslov, ime, ozadje) }
        }
        zapomniIzvor(intent)
    }

    /**
     * Ce je brskalnik odprl Safeer OS, si to zapomnimo: ob izhodu iz brskalnika se vrnemo v
     * Safeer OS. Uporabnik, ki je v lupini, ne sme nepricakovano pristati na zaslonu Androida -
     * iz Safeer OS se gre ven samo takrat, kadar to sam izbere (nastavitve Safeer OS).
     */
    private fun zapomniIzvor(namera: Intent?) {
        val paket = namera?.getStringExtra(EXTRA_IZ_SAFEER_OS)
        // MainActivity je izvozena: paket iz namere sprejmemo samo, ce je Safeer z enakim podpisom (pregled apk-24, S1).
        val podpisUjema = !paket.isNullOrBlank() && try {
            packageManager.checkSignatures(packageName, paket) == android.content.pm.PackageManager.SIGNATURE_MATCH
        } catch (e: Throwable) { false }
        if (SafeerIzvor.jeZaupan(paket, packageName, podpisUjema)) {
            izSafeerOs = paket
            ohraniMestoVOs = namera?.getBooleanExtra(EXTRA_OS_OHRANI_MESTO, false) == true
        }
    }

    /**
     * Brskalnik je odprl zaslon globlje v Safeer OS (Safeer Media): ob izhodu se vrnemo tja, ne na
     * zacetni zaslon (21. 9. 2026: Nazaj z Googla ali spletnega vira je vrglo iz Safeer Media).
     */
    private var ohraniMestoVOs = false
    private val EXTRA_OS_OHRANI_MESTO = "os_ohrani_mesto"

    /** Safeer OS je odprl stran Link: zapomnimo si, da mora biti videti in se obnasati kot del sistema. */
    private fun zapomniLinkIzOs(namera: Intent) {
        linkIzOs = !namera.getStringExtra(EXTRA_IZ_SAFEER_OS).isNullOrBlank()
        linkOsOzadje = namera.getStringExtra(EXTRA_OS_OZADJE)
        linkOsVrni = namera.getStringExtra("os_vrni")
        linkOsZatemnitev = namera.getIntExtra(EXTRA_OS_ZATEMNITEV, si.safeer.tv.os.Ozadje.PRIVZETA_ZATEMNITEV)
    }

    /**
     * Zaprta stran Link, ki jo je odprl Safeer OS: nazaj v Safeer OS. Brskalnika ne koncamo, kadar
     * je Safeer OS drug paket - morda ima uporabnik v njem odprte zavihke; samo Safeer OS pride naprej.
     */
    private fun vrniVOsPoLinku() {
        val paket = izSafeerOs
        if (paket == null || paket == packageName) { finish(); return }
        // Samo NEW_TASK, brez CLEAR_TOP: Android prinese obstojeco nalogo Safeer OS v ospredje tocno
        // tam, kjer je uporabnik bil (Naprave ali Domov), namesto da bi jo pocistil.
        try {
            startActivity(Intent()
                .setComponent(android.content.ComponentName(paket, "si.safeer.tv.os.DomovActivity"))
                .putExtra("os_vrni", linkOsVrni)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Throwable) { android.util.Log.w("SafeerLink", "Nazaj v Safeer OS ni slo: ${e.message}") }
    }

    /** Konec brskanja: nazaj v Safeer OS, ce je brskalnik odprl on; sicer navaden konec. */
    private fun koncajVrniSe() {
        val paket = izSafeerOs
        // Iz Safeer Media: samo koncamo - Android vrne na zaslon, ki nas je odprl. Zacetni zaslon
        // Safeer OS bi (ker je en sam v nalogi) pobrisal vse nad sabo, tudi Safeer Media.
        if (paket != null && paket != packageName && !ohraniMestoVOs) {
            try {
                startActivity(Intent()
                    .setComponent(android.content.ComponentName(paket, "si.safeer.tv.os.DomovActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            } catch (e: Throwable) {
                android.util.Log.w("SafeerTV", "V Safeer OS se ni bilo mogoce vrniti: ${e.message}")
            }
        }
        finish()
    }

    // ------------------------------------------------------------------ nacin aplikacije (spletne aplikacije Safeer OS)

    /** Naslov spletne aplikacije, dokler tece v nacinu aplikacije; sicer null. */
    internal var nacinAplikacije: String? = null
        private set
    /** Zavihek, v katerem tece spletna aplikacija; ob izhodu ga zapremo. */
    private var zavihekAplikacije: String? = null
    /** Zavihek, ki je bil spredaj pred vstopom v spletno aplikacijo - ob izhodu se vrnemo nanj. */
    private var prejsnjiZavihek: String? = null

    /**
     * Spletna stran kot aplikacija: cez ves zaslon, brez vrstice z naslovom in brez zavihkov -
     * uporabnik vidi samo aplikacijo. Zascita (Scit, blokiranje oglasov in nevarnih strani,
     * preprecevanje pojavnih oken) ostane ista kot v brskalniku. Nazaj gre po zgodovini, na
     * zacetku pa zapre aplikacijo in vrne Safeer OS.
     */
    internal fun vklopiNacinAplikacije(naslov: String, ime: String) {
        // Dodatek spletna_aplikacija iz namere (izvozena dejavnost): samo http(s), tedenski pregled 4. 11. 2026.
        if (varenVhod(naslov, SpletVarnostPravila.Vhod.SPLET) == null) return
        nacinAplikacije = naslov
        nastaviVidnostChrome(View.GONE)
        // Ob zagonu brskalnika se domaca stran nalozi z zamikom; aplikacijo nalozimo za njo,
        // da ne tekmujeta za isti zavihek.
        mainHandler.postDelayed({
            if (nacinAplikacije != naslov) return@postDelayed
            nastaviVidnostChrome(View.GONE)
            // Aplikacija dobi svoj zavihek: njena zgodovina se zacne pri njej, zato Nazaj na
            // zacetku zapre aplikacijo in ne pripelje na domaco stran brskalnika.
            // Nadaljujemo, kjer je uporabnik koncal (ce je bil tam pred kratkim); sicer zacetna stran.
            val zacetni = try { si.safeer.tv.os.SpletneAplikacije.nadaljevanje(this, naslov) } catch (_: Throwable) { naslov }
            val siroka = zvokVOzadju || si.safeer.tv.os.OsPravila.sirokaAplikacijaNaTv(
                si.safeer.tv.os.Naprava.jeTelevizor(this), zacetni)
            val zeljenaSirina = if (siroka) 1280 else 0

            // Predpomnjenje: ce zavihek za to aplikacijo ze obstaja (v ozadju ali speč),
            // ga zgolj prebudimo/preklopimo nanj brez ponovnega dolgotrajnega nalaganja.
            // Pregled 30. 10. 2026: samo zavihki spletnih aplikacij (ne uporabnikov zavihek ali pojavno okno prijave).
            prejsnjiZavihek = tabManager.getActiveTab()?.id
            val obstojeci = tabManager.getAllTabs().firstOrNull { t ->
                if (!t.jeAplikacija) return@firstOrNull false
                val tu = (t.webView?.url ?: t.spalniNaslov.ifBlank { t.url }).trim()
                si.safeer.tv.os.SpletneAplikacije.gostitelj(tu) == si.safeer.tv.os.SpletneAplikacije.gostitelj(naslov)
            }

            zavihekAplikacije = try {
                if (obstojeci != null) {
                    val spremenjena = obstojeci.namiznaSirina != zeljenaSirina
                    obstojeci.namiznaSirina = zeljenaSirina
                    obstojeci.webView?.namiznaSirina = zeljenaSirina
                    tabManager.switchTab(obstojeci.id)
                    obstojeci.webView?.onResume()
                    // Skripta sirine velja od naslednjega nalaganja.
                    if (spremenjena) obstojeci.webView?.reload()
                    obstojeci.id
                } else {
                    tabManager.createTab(this, zacetni, true, zeljenaSirina)?.also { it.jeAplikacija = true }?.id
                }
            } catch (_: Throwable) { null }

            if (zavihekAplikacije == null) odpriVZavihku(zacetni)
            // Lastnik 11. 11. 2026: isto pravilo kot v brskalniku (en vir): zapomnjena izbira gostitelja, sicer privzeto.
            virtualPointerView.isPointerVisible = kazalecZaStran(zacetni, false)
            activeWebView()?.requestFocus()
        }, 350)
        if (ime.isNotBlank()) Toast.makeText(this, UiText.get(R.string.ui_web_app_odprta, ime), Toast.LENGTH_LONG).show()
    }

    /**
     * Doda stran, ki je odprta, med spletne aplikacije Safeer OS. Ime in ikono poisce v ozadju
     * (manifest spletne aplikacije); domaci zaslon jo pokaze takoj, ikona pride za njo.
     */
    private fun dodajTrenutnoStranMedAplikacije() {
        val naslov = activeUrl()
        if (naslov.isBlank() || TvSite.isBrowserHome(naslov) || !naslov.startsWith("http")) {
            Toast.makeText(this, UiText.get(R.string.ui_aplikacija_ni_strani), Toast.LENGTH_LONG).show()
            return
        }
        val ime = (tabManager.getActiveTab()?.title ?: "").ifBlank { si.safeer.tv.os.SpletneAplikacije.gostitelj(naslov) }
        if (si.safeer.tv.os.SpletneAplikacije.jeDodana(this, naslov)) {
            Toast.makeText(this, UiText.get(R.string.ui_aplikacija_ze_dodana, ime), Toast.LENGTH_LONG).show()
            return
        }
        si.safeer.tv.os.SpletneAplikacije.dodaj(this, naslov, ime) {
            // Kartica se pojavi tudi v vrsti Safeer na domacem zaslonu televizorja.
            try { si.safeer.tv.os.DomacaVrsta.osvezi(this) } catch (_: Throwable) { }
        }
        Toast.makeText(this, UiText.get(R.string.ui_aplikacija_dodana, ime), Toast.LENGTH_LONG).show()
    }

    /** Kje je uporabnik v tej aplikaciji ostal; ob vrnitvi v pol ure ga postavimo nazaj tja. */
    private fun zapomniMestoAplikacije(kljuc: String) {
        try { si.safeer.tv.os.SpletneAplikacije.zapomniMesto(this, kljuc, activeUrl()) } catch (_: Throwable) { }
    }

    // ------------------------------------------------------------------ spletna aplikacija v lupini Safeer OS

    /**
     * Pregled lupine 5. 11. 2026: spletna aplikacija iz Safeer OS ostane v lupini (stranska vrstica in vrstica z naslovom,
     * odlocitev lastnika 3a65e877), ima pa zivljenjski cikel aplikacije - svoj zavihek (aktivni se ne prepise), en zavihek
     * (RAM), ob Domov, drugem razdelku ali drugem vstopu se unici, mesto ostane zapomnjeno (SpletneAplikacije).
     */
    private var zavihekVLupini: String? = null
    private var prejsnjiVLupini: String? = null
    private var kljucVLupini: String? = null
    private var zvokVLupini = false

    private fun jeAplikacijaVLupini(namera: Intent?, naslov: String): Boolean {
        if (namera == null) return false
        val vstop = ZavihkiPravila.vstopAplikacije(
            celZaslon = !namera.getStringExtra(EXTRA_SPLETNA_APLIKACIJA).isNullOrBlank(),
            vLupini = namera.getBooleanExtra(ZavihkiPravila.DODATEK_V_LUPINI, false),
            dovoljeno = spletnaIzNamere(namera, naslov) == SpletVarnostPravila.SpletnaAplikacija.CEZ_ZASLON)
        return vstop == ZavihkiPravila.VstopAplikacije.V_LUPINI
    }

    private fun odpriAplikacijoVLupini(naslov: String, namera: Intent?): TabModel? {
        zapriAplikacijoVLupini()
        pustiEnZavihek(ZavihkiPravila.Namera.APLIKACIJA)
        // Nadaljevanje je zapomnjen naslov iste aplikacije; tudi ta gre skozi preverbo vhoda.
        val zacetni = (try { si.safeer.tv.os.SpletneAplikacije.nadaljevanje(this, naslov) } catch (_: Throwable) { naslov })
            .let { varenVhod(it, SpletVarnostPravila.Vhod.SPLET) } ?: naslov
        prejsnjiVLupini = tabManager.getActiveTab()?.id
        val tab = tabManager.createTab(this, zacetni, true)?.also { it.jeAplikacija = true } ?: return null
        zavihekVLupini = tab.id
        kljucVLupini = naslov
        zvokVLupini = namera?.getBooleanExtra(EXTRA_ZVOK_V_OZADJU, false) == true
        return tab
    }

    private fun zapriAplikacijoVLupini() {
        val id = zavihekVLupini ?: return
        val tab = tabManager.getAllTabs().firstOrNull { it.id == id }
        // Drugi krog pregleda 5. 11. 2026: zavihek, ki predvaja, ostane - enako kot pri pustiEnZavihek.
        if (tab != null && !ZavihkiPravila.unici(zvokVLupini, tab.webView?.cakaIzbiroDatotek == true, isChangingConfigurations,
                predvaja = tab.predvaja)) return
        zavihekVLupini = null
        val prejsnji = prejsnjiVLupini
        prejsnjiVLupini = null
        val kljuc = kljucVLupini
        kljucVLupini = null
        zvokVLupini = false
        if (tab == null) return
        if (kljuc != null) try { si.safeer.tv.os.SpletneAplikacije.zapomniMesto(this, kljuc, tab.webView?.url ?: tab.url) } catch (_: Throwable) { }
        prejsnji?.takeIf { p -> p != id && tabManager.getAllTabs().any { it.id == p } }
            ?.let { try { tabManager.switchTab(it) } catch (_: Throwable) { } }
        try { tabManager.closeTab(this, id) } catch (_: Throwable) { }
    }

    /** Brskalnik je bil ustavljen (onStop) in se se ni vrnil na zaslon (onResume) - za ZavihkiPravila.zapriOstale. */
    private var bilVOzadju = false

    /**
     * Lastnik 4. 11. 2026 23:43: zagon z zaganjalnika ali iz Safeer OS, ko je bil brskalnik v ozadju - ostane en zavihek
     * (aktivni, domaca stran), ostali se unicijo (WebView destroy, RAM). Zavihek, ki predvaja, ostane.
     */
    private fun pustiEnZavihekObZagonu() = pustiEnZavihek(ZavihkiPravila.Namera.ZAGANJALNIK)

    /** Pregled lupine 5. 11. 2026: isto pravilo za vsak vstop od zunaj ([ZavihkiPravila.zapriOstale] s pravo vrsto namere). */
    private fun pustiEnZavihek(namera: ZavihkiPravila.Namera) {
        if (!ZavihkiPravila.zapriOstale(namera, tabManager.count, bilVOzadju)) return
        val aktivni = tabManager.getActiveTab()?.id ?: return
        tabManager.getAllTabs().filter { it.id != aktivni && !it.predvaja }.map { it.id }
            .forEach { try { tabManager.closeTab(this, it) } catch (_: Throwable) { } }
    }

    /** Gostitelj, za katerega je bil kazalec nazadnje nastavljen samodejno ([uporabiPrivzetiKazalec]). */
    private var kazalecZaGostitelja: String? = null

    /**
     * Lastnik 9. 11. 2026: na strani, ki ni za TV (npr. 24ur.com), daljinec sam deluje kot kazalec; na nasih straneh, YouTubu za
     * TV in v pregledovalniku PDF ostanejo puscice. Samo ob menjavi gostitelja (premik znotraj strani ne preklaplja), nikoli
     * med vlecenjem in v nacinu spletne aplikacije (tam odloca [si.safeer.tv.os.OsPravila.miskaZaAplikacijo]).
     */
    internal fun uporabiPrivzetiKazalec(naslov: String) {
        if (!::virtualPointerView.isInitialized || !si.safeer.tv.os.Naprava.jeTelevizor(this)) return
        if (nacinAplikacije != null || virtualPointerView.vlecem) return
        val g = KazalecPravila.gostitelj(naslov)
        // Slepi pregled 9. 11.: stran za ogled (/watch, /shorts/) ima bliznjice OK = predvajaj/premor, dvakrat OK = cel zaslon
        // (GenericWebSiteProfile, samo brez kazalca) - steje kot stran za TV; kljuc loci ogled od ostalih strani gostitelja.
        val ogled = TvSite.isWatchPage(naslov)
        val kljuc = KazalecPravila.kljucStrani(g, ogled)
        if (kljuc == kazalecZaGostitelja) return
        kazalecZaGostitelja = kljuc
        // F5: Googlove strani imajo lastne tipke (prijava, iskanje) za puscice; kazalec jih obide - puscice so privzete, izbira uporabnika velja.
        virtualPointerView.isPointerVisible = kazalecZaStran(naslov, stranZaTvNaslov(naslov))
    }

    /** Ali je kazalec za [naslov] vklopljen: isto pravilo za brskalnik in spletno aplikacijo (lastnik 11. 11. 2026). */
    private fun kazalecZaStran(naslov: String, zaTv: Boolean): Boolean =
        KazalecPravila.privzetoKazalec(
            si.safeer.tv.os.Naprava.jeTelevizor(this), naslov, zaTv, zapomnjenaIzbiraKazalca(naslov),
            si.safeer.tv.os.OsPravila.miskaZaAplikacijo(true, naslov))

    /** Uporabnikova zapomnjena izbira kazalec/puscice za [naslov] (null = ni je). */
    private fun zapomnjenaIzbiraKazalca(naslov: String): Boolean? {
        val g = KazalecPravila.gostitelj(naslov)
        val ogled = TvSite.isWatchPage(naslov)
        // F1: izbira za gostitelja velja vedno; izbira, narejena na strani za ogled, samo tam (KazalecPravila.zapomnjenaZaStran).
        return KazalecPravila.zapomnjenaZaStran(
            KazalecNastavitve.zapomnjeno(this, KazalecPravila.kljucStrani(g, true)),
            KazalecNastavitve.zapomnjeno(this, KazalecPravila.kljucStrani(g, false)), ogled)
    }

    /** Stran je narejena za daljinec (nasa stran, YouTube za TV, pregledovalnik PDF, ogled) - kazalec je tam izjema. */
    private fun stranZaTvNaslov(naslov: String): Boolean = KazalecPravila.stranZaTv(
        TvSite.isWatchPage(naslov), SpletMostPravila.jeDovoljenIzvor(naslov), GooglePravila.youtubeZaTv(naslov),
        PdfPregledovalnik.jePregledovalnik(naslov), GooglePravila.jeGoogle(naslov))

    /**
     * Ali na [naslov] tece skript za fokus (lastnik 15. 11. 2026: cela stran ni vec skripta; KazalecPravila.skriptZaFokus).
     * Klice ga UserScriptManager ob vsakem vbrizgu; odlocitev izhaja iz naslova in zapomnjene izbire, ne iz stanja pogleda,
     * zato ni odvisna od vrstnega reda dogodkov ob navigaciji.
     */
    private val mojSkriptZaFokus: (String) -> Boolean = { naslov -> skriptZaFokusZa(naslov) }

    internal fun skriptZaFokusZa(naslov: String): Boolean =
        KazalecPravila.skriptZaFokus(
            si.safeer.tv.os.Naprava.jeTelevizor(this), naslov, stranZaTvNaslov(naslov), zapomnjenaIzbiraKazalca(naslov),
            si.safeer.tv.os.OsPravila.miskaZaAplikacijo(true, naslov))

    /** Rocni preklop kazalca: brskalnik si ga zapomni za gostitelja odprte strani. */
    internal fun zapomniKazalec() {
        // Slepi pregled 9. 11.: izbira velja za kljuc strani (ogled loceno od clankov istega gostitelja).
        val url = activeUrl()
        KazalecNastavitve.zapomni(this, KazalecPravila.kljucStrani(KazalecPravila.gostitelj(url), TvSite.isWatchPage(url)),
            virtualPointerView.isPointerVisible)
    }

    internal fun izklopiNacinAplikacije() {
        val bila = nacinAplikacije ?: return
        zapomniMestoAplikacije(bila)
        nacinAplikacije = null
        val bilZvokVOzadju = zvokVOzadju
        zvokVOzadju = false
        // Slepi pregled 9. 11.: naslednja stran istega gostitelja spet dobi privzeti kazalec. Kazalec aplikacije ne ostane v
        // brskalniku: izklop, nato pravilo za stran, ki je zdaj odprta (lastnik 11. 11. 2026: en vir za oba nacina).
        kazalecZaGostitelja = null
        virtualPointerView.isPointerVisible = false
        // Lastnik 29. 10. 2026: Zavihek spletne aplikacije ohranimo v predpomnilniku zavihkov
        // (tabManager), da se ob ponovnem vstopu v aplikacijo ne nalaga znova iz nicle.
        // Ce pomnilnik zahteva sprostitev, TabManager po casu ali ob pritisku RAM-a poskrbi za varno zamrznitev.
        // Pregled 30. 10. 2026: zavihek aplikacije ne ostane spredaj v navadnem brskanju - nazaj na prejsnji zavihek,
        // aplikacija pa se ustavi (zvok, video), razen ce je bila odprta z zvokom v ozadju.
        val aplikacija = zavihekAplikacije?.let { id -> tabManager.getAllTabs().firstOrNull { it.id == id } }
        if (aplikacija != null && !bilZvokVOzadju) try { aplikacija.webView?.onPause() } catch (_: Throwable) { }
        prejsnjiZavihek?.takeIf { id -> id != zavihekAplikacije && tabManager.getAllTabs().any { it.id == id } }
            ?.let { try { tabManager.switchTab(it) } catch (_: Throwable) { } }
        // Vodja 4. 11. 2026 23:43 (RAM, pravilo lastnika 2. 11.): zavihek aplikacije ne ostane med odprtimi zavihki - mesto je
        // zapomnjeno zgoraj, ponoven vstop nadaljuje tam (ZavihkiPravila.unici). Zvok v ozadju in izbira datotek ostaneta.
        if (aplikacija != null && ZavihkiPravila.unici(bilZvokVOzadju, aplikacija.webView?.cakaIzbiroDatotek == true, isChangingConfigurations))
            try { tabManager.closeTab(this, aplikacija.id) } catch (_: Throwable) { }
        prejsnjiZavihek = null
        zavihekAplikacije = null
        nastaviVidnostChrome(View.VISIBLE)
        mobileTopBar.translationY = 0f
        // Zavihek, na katerega smo se vrnili, dobi kazalec po pravilu brskalnika (nacinAplikacije je ze null).
        try { uporabiPrivzetiKazalec(activeUrl()) } catch (_: Throwable) { }
    }

    private var wakeLock: android.os.PowerManager.WakeLock? = null
    private var debugJsReceiver: android.content.BroadcastReceiver? = null
    private var webViewsPaused = false
    /**
     * Stran iz Safeer OS Medijev (uporabnikov vir glasbe ali videa): ko uporabnik pritisne Domov,
     * zvok strani igra naprej v ozadju (proces drzi storitev v ospredju, budnost drzimo mi).
     * Nazaj stran zapre in s tem tudi zvok. Velja samo za tak nacin aplikacije.
     */
    private var zvokVOzadju = false
    /** Stevec utisanj: zakasnjeni onPause pogleda velja le, ce vmes ni bilo onResume. */
    private var generacijaUtisanja = 0
    private var globalOsdView: TextView? = null
    private var screenOffOverlay: View? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val spletStanje = object : Runnable {
        override fun run() {
            if (!SpletDomaca.jeSafeerOs(this@MainActivity) || isFinishing) return
            osveziSpletnoStanje()
            mainHandler.postDelayed(this, 2_000L)
        }
    }

    /**
     * Pomnilnik v ozadju: televizor ima 2-3 GB pomnilnika in Safeer je z odprtimi stranmi
     * njegov najvecji porabnik tudi takrat, ko uporabnik gleda kaj drugega. Ko brskalnik
     * zapusti zaslon, zavihki v ozadju zaspijo takoj; aktivni zavihek zaspi, ce se brskalnik
     * v casu iz SpanjePravila.zamikAktivnega ne vrne. Ob vrnitvi se stran nalozi znova. Zavihek, ki predvaja,
     * ne zaspi nikoli; Safeer Link (sredisce) in daljinec delujeta ves cas.
     */
    /** Dodatek namere, s katerim Safeer OS odpre stran Safeer Link. */
    private val EXTRA_ODPRI_LINK = "odpri_link"
    /** Dodatek namere: brskalnik je odprl Safeer OS in ob izhodu se vrnemo vanj, ne na Android. */
    private val EXTRA_IZ_SAFEER_OS = "iz_safeer_os"
    /** Ozadje in zatemnitev Safeer OS, da stran Link lezi na istem ozadju kot sistem. */
    private val EXTRA_OS_OZADJE = "os_ozadje"
    private val EXTRA_OS_ZATEMNITEV = "os_zatemnitev"
    /** Paket Safeer OS, ce je brskalnik odprl on; sicer null. */
    private var izSafeerOs: String? = null
    /** Stran Safeer Link je odprl Safeer OS: ima videz sistema, ob zaprtju gremo nazaj v Safeer OS. */
    private var linkIzOs = false
    private var linkOsOzadje: String? = null
    private var linkOsZatemnitev = si.safeer.tv.os.Ozadje.PRIVZETA_ZATEMNITEV
    /** Uporabnik je s strani Link odprl spletno stran: takrat ostanemo v brskalniku. */
    private var linkOdprlZavihek = false
    /** Deljenje zaslona iz strani Link: komu (id, ime) in most, ki mu povemo izid dovoljenja. */
    private var linkZaslonCilj = ""
    private var linkZaslonIme = ""
    /**
     * Brskalnik je na zaslon prisel samo zato, ker je druga naprava zacela deliti zaslon. Ko deljenje
     * konca, se umakne in televizor pokaze tisto, kar je bilo prej (Safeer OS, program ...).
     */
    private var deljenjeOdprloBrskalnik = false
    /** Deljen zaslon se je odprl, ko je bil Safeer na zaslonu (ne z obvestilom iz druge aplikacije). */
    private var deljenjeIzSafeerja = false
    /** Ta dejavnost je nastala samo za deljen zaslon (ni obstojeci brskalnik z uporabnikovimi zavihki). */
    private var nastalaZaDeljenje = false
    /** Od onCreate brez shranjenega stanja do konca prvega onResume. */
    private var svezaDejavnost = false
    private var linkMost: si.safeer.tv.link.LinkMost? = null
    /** Koda zahteve za sistemsko okno »Zacni zajem zaslona«. */
    private val ZAHTEVA_ZAJEM_ZASLONA = 4711
    private val ZAHTEVA_IZBIRA_DATOTEK = 4712
    private val ZAHTEVA_DOVOLJENJE_IZBIRA = 4713
    private val ZAHTEVA_GLAS = 4714
    /** Kam v Safeer OS se vrnemo po zaprtju strani Link (npr. "naprave"); prazno = domaci zaslon. */
    private var linkOsVrni: String? = null
    /** Dodatka, s katerima Safeer OS odpre spletno aplikacijo cez ves zaslon. */
    private val EXTRA_SPLETNA_APLIKACIJA = "spletna_aplikacija"
    private val EXTRA_ZVOK_V_OZADJU = "zvok_v_ozadju"
    private val EXTRA_APLIKACIJA_IME = "aplikacija_ime"

    /** Prosti pomnilnik je pod mejo, pri kateri drug program (npr. video) zacne zatikati. */
    private fun malo_rama(): Boolean = try {
        val am = getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        mi.lowMemory || mi.availMem < maxOf(700L * 1024 * 1024, mi.totalMem / 3)
    } catch (_: Throwable) { false }
    private var naZaslonu = true
    private val spanjeAktivnega = Runnable {
        if (naZaslonu || !::tabManager.isInitialized) return@Runnable
        try {
            // Pogled se unici sele po odgovoru strani (predvaja, obrazec); sprostitev zato tece v naVsiSpijo.
            tabManager.uspavajVOzadju(tudiAktivni = true)
            android.util.Log.i("SafeerPomnilnik", "Brskalnik je v ozadju; aktivni zavihek gre spat.")
        } catch (_: Exception) {}
    }

    /**
     * Vsi zavihki spijo ali je brskalnik zaprt: vrnemo predpomnilnike in koncamo izrisovalnik. TV 3. 11. 2026: prej je
     * spanje klicalo samo application.onTrimMemory (ta ne pride do onTrimMemory aktivnosti in LahkiWebViewPool), in to
     * pred unicenjem pogleda - izrisovalnik (65 MB) je ostal do konca procesa.
     */
    private fun sprostiPoSpanju(razlog: String) {
        if (!::tabManager.isInitialized || !SpanjePravila.koncajIzrisovalnik(naZaslonu, tabManager.zivihPogledov())) return
        // WebView (registriran kot ComponentCallbacks2) sprosti V8, slike in graficne vire, mi pa svoje.
        try { @Suppress("DEPRECATION") application.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE) } catch (_: Throwable) {}
        try { UserScriptManager.sprostiPredpomnilnik() } catch (_: Throwable) {}
        // Izrisovalnik konca samo, ce ga noben drug WebView procesa (okno Linka, lahki predvajalnik) ne rabi.
        try { si.safeer.tv.os.LahkiWebViewPool.sprostiProstega() } catch (_: Throwable) {}
        System.gc()
        android.util.Log.i("SafeerPomnilnik", "Brskalnik ni na zaslonu ($razlog); spi ${tabManager.steviloSpecih()} zavihkov, izrisovalnik in predpomnilniki sprosceni.")
    }

    private val hideGlobalOsdRunnable = Runnable {
        globalOsdView?.animate()?.alpha(0f)?.setDuration(250)?.withEndAction {
            globalOsdView?.visibility = View.GONE
        }?.start()
    }

    fun showTvOsd(title: String, subtitle: String? = null, durationMs: Long = 3000L) {
        runOnUiThread {
            if (globalOsdView == null) {
                val tv = TextView(this)
                tv.setTextColor(Color.WHITE)
                tv.textSize = 22f
                tv.setPadding(44, 20, 44, 20)
                tv.gravity = Gravity.CENTER
                val bg = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#E60B0F17"))
                    cornerRadius = 20f
                    setStroke(2, Color.parseColor("#3300D2FF"))
                }
                tv.background = bg
                tv.elevation = 60f
                val lp = RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                    addRule(RelativeLayout.CENTER_HORIZONTAL)
                    bottomMargin = 70
                }
                mainRoot.addView(tv, lp)
                globalOsdView = tv
            }
            val text = if (!subtitle.isNullOrEmpty()) "$title\n$subtitle" else title
            globalOsdView?.text = text
            globalOsdView?.alpha = 1f
            globalOsdView?.visibility = View.VISIBLE
            globalOsdView?.bringToFront()
            mainHandler.removeCallbacks(hideGlobalOsdRunnable)
            if (durationMs > 0) {
                mainHandler.postDelayed(hideGlobalOsdRunnable, durationMs)
            }
        }
    }

    fun isScreenOffActive(): Boolean = screenOffOverlay != null

    fun toggleScreenOffAudio(enable: Boolean? = null) {
        runOnUiThread {
            val shouldEnable = enable ?: (screenOffOverlay == null)
            if (shouldEnable) {
                acquireWakeLock()
                if (screenOffOverlay == null) {
                    val overlay = View(this).apply {
                        setBackgroundColor(Color.BLACK)
                        isClickable = true
                        isFocusable = true
                        isFocusableInTouchMode = true
                        elevation = 120f
                        setOnClickListener { toggleScreenOffAudio(false) }
                    }
                    mainRoot.addView(
                        overlay,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                    screenOffOverlay = overlay
                    overlay.requestFocus()
                }
                showTvOsd(UiText.get(R.string.ui_background_audio), UiText.get(R.string.ui_press_key), 4000L)
            } else {
                screenOffOverlay?.let { mainRoot.removeView(it) }
                screenOffOverlay = null
                showTvOsd(UiText.get(R.string.ui_screen_on), durationMs = 2000L)
            }
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                wakeLock = pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Safeer:BackgroundAudioWakeLock")
                wakeLock?.setReferenceCounted(false)
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(2 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {}
    }

    private fun silenceBackgroundMedia(reason: String) {
        if (!::tabManager.isInitialized) return
        // Vir iz Medijev: ob odhodu na Domov (onPause/onStop) stran igra naprej; Nazaj jo ustavi.
        if (zvokVOzadju && nacinAplikacije != null && (reason == "onPause" || reason == "onStop")) {
            acquireWakeLock()
            return
        }
        val tabs = tabManager.getAllTabs()
        // #region agent log
        SafeerDbg.log(
            "H210",
            "MainActivity.kt:$reason",
            "pauseAll",
            JSONObject()
                .put("tabs", tabs.size)
                .put("already", webViewsPaused)
                .put("wl", wakeLock?.isHeld == true)
        )
        // #endregion
        val js = """
            (function(){
                window._safeer_app_bg = true;
                try { sessionStorage.setItem('safeer_app_bg','1'); } catch (eS) {}
                try { if (window._safeerSiteAgent && window._safeerSiteAgent.clearWant) window._safeerSiteAgent.clearWant(); } catch (e) {}
                var n = 0;
                document.querySelectorAll('video,audio').forEach(function(m){
                    try { m.pause(); m.muted = true; m.volume = 0; n++; } catch (e2) {}
                });
                try { if (navigator.mediaSession) navigator.mediaSession.playbackState = 'paused'; } catch (e3) {}
                return n;
            })();
        """.trimIndent()
        val firstSilence = !webViewsPaused
        webViewsPaused = true
        // Utisanje tece po klicu JS, torej z zamikom. Ce se brskalnik vmes ze vrne na zaslon
        // (onResume), zakasneli onPause/pauseTimers NE smeta vec teci: pogled bi ostal ustavljen
        // in slika na televizorju bi zamrznila, ceprav se stran nalozi (npr. odprtje naslova
        // od zunaj, kratek dialog). Vsak onResume zato razveljavi cakajoce utisanje.
        val generacija = ++generacijaUtisanja
        // Domace predvajanje tece v nasem predvajalniku in ne v strani: takrat casovnikov ne
        // ustavljamo in budnost obdrzimo, sicer slika zamrzne. Velja za vsako stran enako.
        val predvajaDomace = playback.isNativeActive()
        for (tab in tabs) {
            val w = tab.webView ?: continue
            try {
                if (firstSilence) {
                    w.evaluateJavascript(js) {
                        if (generacija != generacijaUtisanja) return@evaluateJavascript
                        try { w.onPause() } catch (_: Exception) {}
                        if (!predvajaDomace) {
                            try { w.pauseTimers() } catch (_: Exception) {}
                        }
                    }
                } else {
                    w.post {
                        if (generacija != generacijaUtisanja) return@post
                        try { w.onPause() } catch (_: Exception) {}
                        if (!predvajaDomace) {
                            try { w.pauseTimers() } catch (_: Exception) {}
                        }
                    }
                }
            } catch (_: Exception) {
                try { w.onPause() } catch (_: Exception) {}
            }
        }
        if (!predvajaDomace) {
            releaseWakeLock()
            try {
                @Suppress("DEPRECATION")
                (getSystemService(AUDIO_SERVICE) as? AudioManager)?.abandonAudioFocus(null)
            } catch (_: Exception) {}
        }
    }

    private fun resumeBackgroundMedia() {
        generacijaUtisanja++   // cakajoce zakasnjeno utisanje (glej silenceBackgroundMedia) ne velja vec
        if (!::tabManager.isInitialized) return
        val tabs = tabManager.getAllTabs()
        // #region agent log
        SafeerDbg.log(
            "H211",
            "MainActivity.kt:onResume",
            "resumeAll",
            JSONObject().put("tabs", tabs.size).put("paused", webViewsPaused)
        )
        // #endregion
        try { tabManager.getActiveTab()?.webView?.resumeTimers() } catch (_: Exception) {}
        val activeId = tabManager.getActiveTab()?.id
        for (tab in tabs) {
            val w = tab.webView ?: continue
            try {
                if (tab.id == activeId) w.onResume()
                else w.onPause()
            } catch (_: Exception) {}
            if (tab.id == activeId) {
                try {
                    w.evaluateJavascript(
                        "try{window._safeer_app_bg=false;sessionStorage.removeItem('safeer_app_bg');}catch(e){}",
                        null
                    )
                } catch (_: Exception) {}
            }
        }
        webViewsPaused = false
    }

    internal fun stopPageMedia(reason: String) {
        if (!::tabManager.isInitialized) return
        val tabs = tabManager.getAllTabs()
        // #region agent log
        SafeerDbg.log(
            "H220",
            "MainActivity.kt:$reason",
            "stopPage",
            JSONObject().put("tabs", tabs.size)
        )
        // #endregion
        val js = """
            (function(){
                window._safeer_app_bg = true;
                try { sessionStorage.setItem('safeer_app_bg','1'); } catch (eS) {}
                try { if (window._safeerSiteAgent && window._safeerSiteAgent.clearWant) window._safeerSiteAgent.clearWant(); } catch (e) {}
                var n = 0;
                document.querySelectorAll('video,audio').forEach(function(m){
                    try { m.pause(); m.muted = true; m.volume = 0; n++; } catch (e2) {}
                });
                try { if (navigator.mediaSession) navigator.mediaSession.playbackState = 'paused'; } catch (e3) {}
                try { if (window._safeerDbg) window._safeerDbg('H220','site_agent.js','stopPage',{n:n,path:(location.pathname||'').slice(0,40)}); } catch (e4) {}
                return n;
            })();
        """.trimIndent()
        for (tab in tabs) {
            try { tab.webView?.evaluateJavascript(js, null) } catch (_: Exception) {}
        }
        try {
            @Suppress("DEPRECATION")
            (getSystemService(AUDIO_SERVICE) as? AudioManager)?.abandonAudioFocus(null)
        } catch (_: Exception) {}
    }

    private val medijskaSeja by lazy { si.safeer.tv.tv.BrskalnikMedijskaSeja(this) }

    /** Zadnje prebrano predvajanje videa YouTube (PredajaGlasbiPravila); null = ne igra. */
    private var ytStanje: PredajaGlasbiPravila.Stanje? = null
    /** Vsak onPause poveca: odgovor branja, ki je bil ob odhodu se v zraku, stanja ne sme obuditi. */
    private var generacijaBranja = 0

    /** Na telefonu in tablici vsaki 2 s: ali video YouTube igra in kje (za predajo glasbi ob odhodu z zaslona). */
    private val branjePredvajanja = object : Runnable {
        override fun run() {
            val wv = activeWebView()
            val id = wv?.url?.let { si.safeer.tv.os.YoutubeZvokPravila.videoId(it) }
            if (wv == null || id == null) ytStanje = null
            else {
                val gen = generacijaBranja
                wv.evaluateJavascript(
                    // Med oglasom (ad-showing) ne predajamo: currentTime bi bil cas oglasa. Drugi del: 1 = prenos v zivo.
                    "(function(){var o=document.querySelector('.html5-video-player.ad-showing,.ad-interrupting');if(o)return '-1;0';" +
                        "var v=document.querySelector('video');if(!v||v.paused||v.ended||v.readyState<2)return '-1;0';" +
                        "return v.currentTime+';'+(v.duration===Infinity?1:0);})()"
                ) {
                    if (gen == generacijaBranja) ytStanje = PredajaGlasbiPravila.izOdgovora(it, id, android.os.SystemClock.elapsedRealtime())
                }
            }
            mainHandler.postDelayed(this, 2_000L)
        }
    }

    /**
     * Lastnik 20. 12. 2026: glasba naj igra v ozadju. Video YouTube, ki igra, prevzame GlasbaStoritev od istega mesta;
     * klic iz onPause, ko je aktivnost se vidna (storitve v ospredju iz ozadja Android ne dovoli; ne prestavljaj v onStop).
     * Vrne true, ce to ni odhod (menjava nastavitev, deljen zaslon, izbira datoteke na napravi na dotik): takrat stran
     * ostane, kot je, in onPause je ne utisa (onStop jo, ce aktivnost res ni vec vidna).
     */
    private fun predajGlasbiCeIgra(): Boolean {
        generacijaBranja++
        if (!::tabManager.isInitialized || !ChromiumEngineView.naDotik(this)) return false
        val wv = activeWebView() ?: return false
        if (isChangingConfigurations || (Build.VERSION.SDK_INT >= 24 && isInMultiWindowMode) || wv.cakaIzbiroDatotek) return true
        val st = ytStanje ?: return false
        val url = wv.url ?: return false
        val zdaj = android.os.SystemClock.elapsedRealtime()
        if (!PredajaGlasbiPravila.predaj(true, zvokVOzadju && nacinAplikacije != null, st,
                si.safeer.tv.os.YoutubeZvokPravila.videoId(url), zdaj)) return false
        ytStanje = null
        val naslov = wv.title?.removeSuffix(" - YouTube")?.takeIf { it.isNotBlank() } ?: url
        // video = false: samo tako gre YouTube v Media3 zvok (YoutubeVrstaPravila.posameznoPrekMedia3); true bi slo v
        // SpletniIgralec (slika v strani) in ozadje ne bi delovalo.
        val sk = si.safeer.tv.os.SpletniVir.enota(url, naslov, "", "", false)
        try {
            si.safeer.tv.os.GlasbaStoritev.zacetnoMesto = sk.id to PredajaGlasbiPravila.mesto(st, zdaj)
            si.safeer.tv.os.GlasbaStoritev.predvajajSplet(this, sk)
            si.safeer.tv.os.GlasbaStoritev.predanoIzBrskalnika = sk.id to st.vZivo
        } catch (e: Exception) {
            si.safeer.tv.os.GlasbaStoritev.zacetnoMesto = null
            android.util.Log.w("SafeerBrskalnik", "glasba v ozadju: predaja ni uspela (${e.javaClass.simpleName})")
        }
        return false
    }

    /**
     * Vrnitev v brskalnik po predaji: storitev ustavimo in stran nadaljuje na njenem mestu (brez dvojnega zvoka).
     * Predani id je v GlasbaStoritev (preživi novo aktivnost). Ce storitev igra kaj drugega ali na zvocniku, je ne motimo.
     */
    private var gestaPredPrevzemom: Boolean? = null
    private var vrniGesto = Runnable {}

    private fun prevzemiOdGlasbe() {
        val (id, vZivo) = si.safeer.tv.os.GlasbaStoritev.predanoIzBrskalnika ?: return
        // Storitev ne tece (zaprta v obvestilu), igra na zvocniku ali kaj drugega: stran ostane ustavljena, storitve ne motimo.
        val p = si.safeer.tv.os.GlasbaStoritev.predvajalnik
        val t = si.safeer.tv.os.GlasbaStoritev.trenutna()
        if (p == null) {
            // Storitev se ni zagnala ali je zaprta: ustavimo jo (sicer bi zacela igrati v ozadju), stran ostane ustavljena.
            si.safeer.tv.os.GlasbaStoritev.ustavi(this)
            return
        }
        if (si.safeer.tv.os.GlasbaStoritev.naZvocniku() || (t != null && t.id != id)) {
            si.safeer.tv.os.GlasbaStoritev.predanoIzBrskalnika = null
            return
        }
        val stanje = p.playbackState
        val igra = PredajaGlasbiPravila.stranNadaljuje(t != null, stanje, p.playWhenReady)
        val mesto = if (t != null) PredajaGlasbiPravila.mestoZaStran(stanje, p.currentPosition, vZivo) else null
        si.safeer.tv.os.GlasbaStoritev.ustavi(this)   // pobrise tudi predanoIzBrskalnika in neporabljeno zacetnoMesto
        val wv = activeWebView() ?: return
        // Na dotik play() brez dotika zavrne (OnePlus 9, 20. 12. 2026: stran je ostala ustavljena na pravem mestu): gesto
        // spustimo kot TabManager ob preklopu zavihka in jo vrnemo po 2,5 s (tudi ce skript ne steče).
        if (igra) {
            // Izvirno vrednost hranimo, dokler vracanje ni koncano: druga vrnitev v 2,5 s ne sme shraniti ze spuscene.
            val gesta = gestaPredPrevzemom ?: wv.settings.mediaPlaybackRequiresUserGesture
            gestaPredPrevzemom = gesta
            wv.settings.mediaPlaybackRequiresUserGesture = false
            mainHandler.removeCallbacks(vrniGesto)
            vrniGesto = Runnable {
                try { wv.settings.mediaPlaybackRequiresUserGesture = gesta } catch (_: Exception) {}
                gestaPredPrevzemom = null
            }
            mainHandler.postDelayed(vrniGesto, 2_500L)
        }
        // Nase utisanje je za skripte YouTube »uporabnikova pavza« (_safeer_user_paused, _safeer_app_bg): pobrisemo ju in
        // za 2,5 s utisamo njihov poslusalec pavze; play() ponovimo, dokler ga izrisovalnik ne sprejme.
        val skok = PredajaGlasbiPravila.skokJs(mesto)
        val js = "(function(){window._safeer_app_bg=false;try{sessionStorage.removeItem('safeer_app_bg');}catch(e){}" +
            "window.__safeerPrevzemDo=Date.now()+2500;var v=document.querySelector('video');if(!v)return 'brez';" +
            "var mp=document.getElementById('movie_player')||document.querySelector('.html5-video-player');" +
            "v._safeer_user_paused=${!igra};v.muted=false;v.volume=1;$skok" +
            (if (igra) "function poskusi(n){var r;try{r=v.play();}catch(e){}if(r&&r.then)r.then(function(){},function(){" +
                "if(n>0)setTimeout(function(){poskusi(n-1);},250);});}poskusi(8);" +
                "if(mp&&typeof mp.playVideo==='function'){try{mp.playVideo();}catch(e2){}}" else "") +
            "return 'ok';})()"
        // Nastavitev gre do izrisovalnika po svoji poti: skript malo pozneje (vrstni red ni zagotovljen).
        mainHandler.postDelayed({ try { wv.evaluateJavascript("try{" + PredajaDiag.JS + "}catch(e){}" + js, null) } catch (_: Exception) {} }, 150L)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(branjePredvajanja)
        val niOdhod = predajGlasbiCeIgra()
        medijskaSeja.izklopi()
        mainHandler.removeCallbacks(spletStanje)
        // Vlecenje z daljincem ne sme obviseti v strani, ko aktivnost odide (pregled 30. 10. 2026).
        try { virtualPointerView.koncajVlecenje(activeWebView(), preklic = true) } catch (_: Throwable) { }
        nacinAplikacije?.let { zapomniMestoAplikacije(it) }
        si.safeer.tv.cast.CastReceiverService.krmilnikVOspredju = false
        si.safeer.tv.cast.HubKrmilnik.naPrijavoZaZaslon = null
        if (!niOdhod) silenceBackgroundMedia("onPause")
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        medijskaSeja.vklopi()
        // onNewIntent pride pred onResume: do tu velja, da je bil brskalnik v ozadju (ZavihkiPravila.zapriOstale).
        mainHandler.post { bilVOzadju = false }
        si.safeer.tv.os.NamestiApk.nadaljujCeCaka(this)
        if (SpletDomaca.jeSafeerOs(this)) {
            mainHandler.removeCallbacks(spletStanje)
            mainHandler.post(spletStanje)
        }
        // Spletna aplikacija tece cez ves zaslon tudi po vrnitvi iz ozadja.
        if (nacinAplikacije != null && ::mobileTopBar.isInitialized) nastaviVidnostChrome(View.GONE)
        si.safeer.tv.cast.CastReceiverService.krmilnikVOspredju = true
        si.safeer.tv.cast.HubKrmilnik.naPrijavoZaZaslon = { runOnUiThread { pokaziKodoZaSeznanitev() } }
        pokaziKodoZaSeznanitev()
        obravnavajCastNamero(intent)
        svezaDejavnost = false
        si.safeer.tv.os.Posodobitve.ponudiCeJeCas(this)   // nova razlicica brskalnika s safeer.si: tiha pasica
        resumeBackgroundMedia()
        prevzemiOdGlasbe()
        if (ChromiumEngineView.naDotik(this)) {
            mainHandler.removeCallbacks(branjePredvajanja)
            mainHandler.postDelayed(branjePredvajanja, 500L)
        }
    }

    override fun onStart() {
        super.onStart()
        naZaslonu = true
        mainHandler.removeCallbacks(spanjeAktivnega)
        if (::tabManager.isInitialized) {
            try { tabManager.zbudiAktivnega() } catch (_: Exception) {}
            try { tabManager.nastaviPrednosti(viden = true, stopnja = 0) } catch (_: Exception) {}
        }
        // Branje stanja Cast se v onStop ustavi; ob vrnitvi naprej, ce je predvajanje se tece.
        if (castState == "playing" || castState == "paused" || castState == "buffering") startCastStatusPolling()
    }

    override fun onStop() {
        // Vodja 4. 11. 2026 23:43: Domov ali druga aplikacija med spletno aplikacijo - zavihek aplikacije se unici (mesto
        // je zapomnjeno), razen zvoka v ozadju in izbire datotek (ZavihkiPravila.unici).
        if (nacinAplikacije != null && ZavihkiPravila.unici(zvokVOzadju, activeWebView()?.cakaIzbiroDatotek == true, isChangingConfigurations))
            try { izklopiNacinAplikacije() } catch (_: Throwable) { }
        // Spletna aplikacija v lupini: Domov ali drug razdelek Safeer OS - zavihek se unici (izjeme: ZavihkiPravila.unici).
        try { zapriAplikacijoVLupini() } catch (_: Throwable) { }
        bilVOzadju = true
        ustaviCastBranje()
        silenceBackgroundMedia("onStop")
        naZaslonu = false
        if (::tabManager.isInitialized) {
            try { tabManager.saveToFile(this) } catch (_: Exception) {}
            try {
                tabManager.naVsiSpijo = { sprostiPoSpanju("vsi zavihki spijo") }
                tabManager.uspavajVOzadju(tudiAktivni = false)
                tabManager.nastaviPrednosti(viden = false, stopnja = 0)
                mainHandler.removeCallbacks(spanjeAktivnega)
                // TV 3. 11. 2026: po Domov je aktivni zavihek spal sele po 10 min (270 MB + 65 MB izrisovalnika);
                // zdaj na TV po 30 s. Stran, ki igra v ozadju (vir iz Medijev), ne zaspi.
                SpanjePravila.zamikAktivnega(ChromiumEngineView.naDotik(this), malo_rama(), zvokVOzadju,
                    predanoGlasbi = si.safeer.tv.os.GlasbaStoritev.predanoIzBrskalnika != null)
                    ?.let { mainHandler.postDelayed(spanjeAktivnega, it) }
            } catch (_: Exception) {}
        }
        super.onStop()
    }

    /**
     * Sistem javi, da mu zmanjkuje pomnilnika. To je edini trenutek, ko lahko kaj ukrenemo,
     * preden nas ubije: zavihki v ozadju gredo spat, stran pa se ob vrnitvi nalozi znova.
     * Aktivnega zavihka in tistega, ki predvaja, se ne dotaknemo.
     */
    // TRIM_MEMORY_RUNNING_* in COMPLETE: opusceni v API 35, Android 9-13 (npr. TV z Androidom 11) jih se posilja.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        try {
            if (level < TRIM_MEMORY_RUNNING_MODERATE) return
            if (::tabManager.isInitialized) tabManager.uspavajOzadje(true)
            // Zavihki, ki so ostali budni (npr. predvajajo), naj ne drzijo pomembne prednosti izrisovalnika.
            if (::tabManager.isInitialized) tabManager.nastaviPrednosti(naZaslonu, level)
            si.safeer.tv.os.LahkiWebViewPool.sprostiProstega()
            si.safeer.tv.os.GlasbaActivity.sprostiSlike(level)
            if (level >= TRIM_MEMORY_RUNNING_CRITICAL) {
                if (::tabManager.isInitialized) tabManager.sprostiPredpomnilnike()
                UserScriptManager.sprostiPredpomnilnik()
            }
            android.util.Log.i(
                "SafeerPomnilnik",
                "Sistem javlja pomanjkanje pomnilnika (stopnja $level); zavihki v ozadju gredo spat."
            )
        } catch (_: Exception) {}
    }

    override fun onLowMemory() {
        super.onLowMemory()
        try {
            if (::tabManager.isInitialized) tabManager.uspavajOzadje(true)
            si.safeer.tv.os.LahkiWebViewPool.sprostiProstega()
            si.safeer.tv.os.GlasbaActivity.sprostiSlike()
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        medijskaSeja.sprosti()
        koncajIzbiroDatotek(null)
        // Pregled III11: onDestroy stare dejavnosti sme pobrisati samo svojo odlocitev - nova dejavnost je lahko ze nastavila svojo.
        if (UserScriptManager.skriptZaFokus === mojSkriptZaFokus) UserScriptManager.skriptZaFokus = null   // objekt ne sme drzati dejavnosti
        silenceBackgroundMedia("onDestroy")
        // Huba tu NE ustavljamo: od 2.1.89 zivi v HubStoritev, da je televizor dosegljiv
        // tudi, ko brskalnik ni odprt. Ugasne ga uporabnik v Safeer Linku.
        if (::tabManager.isInitialized) {
            tabManager.pospravi()
            for (tab in tabManager.getAllTabs()) {
                try { tab.webView?.destroy() } catch (_: Exception) {}
            }
        }
        // TV 3. 11. 2026: po izhodu je proces ostal (prazen, v predpomnilniku) z 200 MB in izrisovalnikom 60 MB; v kopici
        // je ostala unicena aktivnost z zavihki (Activities: 1, WebViews: 1). Drzala sta jo staticna kazalca spodaj in
        // cakajoce spanje na glavni niti.
        mainHandler.removeCallbacksAndMessages(null)
        castPollRunning = false
        if (si.safeer.tv.cast.CastReceiverService.mediaController === this) si.safeer.tv.cast.CastReceiverService.mediaController = null
        DashPrevzem.onNeedPageLicense = null
        si.safeer.tv.cast.HubKrmilnik.naPrijavoZaZaslon = null
        naZaslonu = false
        sprostiPoSpanju("brskalnik zaprt")
        try { debugJsReceiver?.let { unregisterReceiver(it) } } catch (_: Exception) {}
        try { playback.release() } catch (_: Exception) {}
        DashPrevzem.listener = null
        releaseWakeLock()
        super.onDestroy()
    }

    // Tedenski pregled 4. 11. 2026 (N15): umaknjena izbira »Odpri povezavo v Safeer OS (vgrajeni brskalnik)« (lastnik
    // 30. 10. 2026). Cilj si.safeer.os/si.safeer.tv.MainActivity ne obstaja (okusi/os ga odstrani; na TV splet odpira TV
    // Browser, na tablici in telefonu MainActivity ni izvozena), zato se okno ni pokazalo nikoli.

    /**
     * TV 2. 11. 2026 18:27: aplikacija Claude je odprla prijavo (VIEW https://claude.ai/...), po prijavi pa ni bilo poti
     * nazaj v aplikacijo. Zapomnimo si, katera aplikacija je zavihek odprla (Activity.referrer velja samo med onCreate/
     * onNewIntent te namere); ChromiumEngineView ji vrne glavno navigacijo na naslov, ki ga odpre natanko ona.
     */
    private fun oznaciIzvorZavihka(tab: TabModel?, namera: Intent?, novZavihek: Boolean) {
        val wv = tab?.webView ?: return
        val ref = try { referrer } catch (_: Exception) { null }
        val idApl = try { namera?.getStringExtra(AplikacijaPovezave.ID_APLIKACIJE) } catch (_: Exception) { null }
        val izvor = AplikacijaPovezave.izvor(namera?.action, namera?.dataString, ref?.scheme, ref?.host, idApl, packageName)
        wv.izvornaAplikacija = izvor
        wv.izvorNalozenihStrani = 0
        wv.izvorNovZavihek = izvor != null && novZavihek
        wv.izvorSeja = if (izvor != null) java.util.UUID.randomUUID().toString() else null
        wv.izvorZadnjiNaslov = null
        wv.naPredajAplikaciji = { paket, naslov -> predajAplikaciji(wv, paket, naslov) }
        // Lastnik 3. 11. 2026 (prijava v Claude na TV): da vemo, ali aplikacija odpre prijavo za aplikacijo ali le spletno stran,
        // zapisemo shemo, gostitelja, prvi del poti in imena parametrov - nikoli vrednosti (koda za prijavo).
        if (izvor != null) android.util.Log.i("SafeerBrskalnik", "zavihek je odprla aplikacija $izvor: " +
            AplikacijaPovezave.zaDnevnik(namera?.dataString) + " imena=" + try {
                namera?.data?.queryParameterNames?.sorted()?.joinToString(",").orEmpty()
            } catch (_: Exception) { "" })
        osveziGumbAplikacije(fokus = false)
    }

    /**
     * Pojavno okno (prijava z Google v novem oknu) iz zavihka aplikacije podeduje njen izvor: povratni naslov prijave se
     * lahko nalozi prav v njem (TV 2. 11. 2026 19:35).
     */
    private fun podedujIzvor(otrok: ChromiumEngineView?, stars: ChromiumEngineView?) {
        if (otrok == null || stars?.izvornaAplikacija == null) return
        otrok.izvornaAplikacija = stars.izvornaAplikacija
        otrok.izvorSeja = stars.izvorSeja
        otrok.izvorNovZavihek = true
        otrok.izvorNalozenihStrani = 1
        otrok.naPredajAplikaciji = { paket, naslov -> predajAplikaciji(otrok, paket, naslov) }
    }

    /**
     * [naslov] (tak, kot je - s kodo prijave) odpre aplikacija izvora; zavihki in pojavna okna njene namere se zaprejo
     * (uporabnik je spet v aplikaciji). V dnevnik samo zaDnevnik (brez poizvedbe).
     */
    private fun predajAplikaciji(pogled: ChromiumEngineView, paket: String, naslov: String): Boolean {
        if (!AplikacijaPovezaveSistem.odpri(this, paket, naslov)) return false
        val seja = pogled.izvorSeja
        android.util.Log.i("SafeerBrskalnik", "povezava vrnjena aplikaciji $paket: ${AplikacijaPovezave.zaDnevnik(naslov)}")
        val vSeji = { v: ChromiumEngineView? -> v != null && (v === pogled || (seja != null && v.izvorSeja == seja)) }
        tabManager.getAllTabs().forEach { t -> t.webView?.takeIf(vSeji)?.let { it.izvornaAplikacija = null; it.izvorZadnjiNaslov = null } }
        pogled.izvornaAplikacija = null
        // Ne med klicem WebViewClienta: zavihke (in njihove poglede) zapremo po njem.
        webViewContainer.post {
            if (isFinishing || isDestroyed) return@post
            val zapri = tabManager.getAllTabs().filter { t -> vSeji(t.webView) && t.webView?.izvorNovZavihek == true }
            // Se neposvojeno pojavno okno (pogled ni med zavihki): pospravimo ga kot vratar.
            if (tabManager.getAllTabs().none { it.webView === pogled } && pogled.izvorNovZavihek) {
                try { tabManager.zavrziPojavni(pogled) } catch (_: Throwable) {}
            }
            val vsi = tabManager.getAllTabs().size
            zapri.forEach { t -> try { tabManager.closeTab(this, t.id) } catch (_: Throwable) {} }
            // Brskalnik je nastal samo za prijavo: ne ostane pred aplikacijo (in ne zaseda zaslona).
            if (zapri.isNotEmpty() && zapri.size >= vsi) moveTaskToBack(true)
            osveziGumbAplikacije(fokus = false)
        }
        return true
    }

    /**
     * Gumb »Nadaljuj v aplikaciji <ime>«: viden, ko aktivni zavihek ima izvor in trenutni naslov odpre natanko ta
     * aplikacija (npr. naslov je nalozil uporabnik sam, mimo navigacije strani). [fokus]: ob koncu nalaganja strani dobi
     * fokus, da je na daljincu en pritisk OK - razen na prvi strani, ki jo je poslala aplikacija (tam se uporabnik prijavlja).
     */
    private fun osveziGumbAplikacije(fokus: Boolean) {
        val gumb = btnAplikacija ?: return
        if (!::tabManager.isInitialized) return
        val wv = tabManager.getActiveTab()?.webView
        // Zadnji naslov aplikacije (ne koren), ki ga ni prevzela, ima prednost pred trenutno stranjo.
        val paket = if (nacinAplikacije != null || wv == null) null
            else AplikacijaPovezaveSistem.aplikacijaZa(this, wv.izvornaAplikacija, wv.izvorZadnjiNaslov ?: wv.url)
        if (paket == null) {
            if (gumb.visibility != View.GONE) {
                val imelFokus = gumb.hasFocus()
                gumb.visibility = View.GONE
                if (imelFokus) wv?.requestFocus()
            }
            gumb.tag = null
            return
        }
        gumb.text = UiText.get(R.string.ui_nadaljuj_v_aplikaciji, AplikacijaPovezaveSistem.ime(this, paket))
        gumb.contentDescription = gumb.text
        gumb.tag = paket
        if (ChromiumEngineView.naDotik(this)) gumb.isFocusableInTouchMode = false
        gumb.setOnClickListener {
            val v = tabManager.getActiveTab() ?: return@setOnClickListener
            val p = it.tag as? String ?: return@setOnClickListener
            val pogled = v.webView ?: return@setOnClickListener
            val naslov = pogled.izvorZadnjiNaslov ?: pogled.url ?: return@setOnClickListener
            if (!predajAplikaciji(pogled, p, naslov)) it.visibility = View.GONE
        }
        gumb.visibility = View.VISIBLE
        // TV 2. 11. 2026: gumb je bil viden ze ob onUrlChanged (pred onPageLoaded), zato pogoj »na novo viden« fokusa ni
        // dal nikoli. Fokus dobi enkrat za vsak nalozen naslov zavihka (ne vsakic, da uporabnika ne vlece iz strani).
        val kljuc = "${tabManager.getActiveTab()?.id}|${wv!!.url}"
        if (fokus && kljuc != fokusGumbaZa && wv.izvorNalozenihStrani >= 2 && !ChromiumEngineView.naDotik(this)) {
            fokusGumbaZa = kljuc
            hideKeyboard()
            gumb.post { if (gumb.visibility == View.VISIBLE) gumb.requestFocus() }
        }
    }

    /** Zavihek in naslov, za katerega je gumb »Nadaljuj v aplikaciji« ze dobil fokus. */
    private var fokusGumbaZa: String? = null

    /** Tedenski pregled 4. 11. 2026 (UXSS): naslov iz namere druge aplikacije samo, ce ga dovoli SpletVarnostPravila. */
    private fun incomingBrowseUrl(intent: Intent?): String? {
        val data = intent?.dataString
        // Neodvisni pregled 4. 11. 2026 09:10: nas ponudnik content:// samo s podeljenim dovoljenjem branja.
        if (!data.isNullOrEmpty()) {
            val branje = ((intent?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
            return varenVhod(data, SpletVarnostPravila.Vhod.NAMERA, branje)
        }
        val q = intent?.getStringExtra(SearchManager.QUERY) ?: intent?.getStringExtra("query")
        if (!q.isNullOrBlank()) {
            return varenVhod(SmartOmnibox.razresi(this, q)?.url, SpletVarnostPravila.Vhod.NAMERA)
        }
        return null
    }

    /**
     * Tedenski pregled 4. 11. 2026 (S1): od Safeerja je namera po zascitenem vhodu (dovoljenje LINK) ali v okusu, kjer
     * MainActivity ni izvozena (tablica, telefon, predvajalnik - samo nasa koda). Sicer cez cel zaslon samo naslov s seznama.
     */
    private fun spletnaIzNamere(namera: Intent, naslov: String): SpletVarnostPravila.SpletnaAplikacija {
        val odSafeerja = namera.component?.className == si.safeer.tv.os.Brskalnik.VARNI_VHOD || try {
            !packageManager.getActivityInfo(android.content.ComponentName(this, MainActivity::class.java), 0).exported
        } catch (_: Exception) { false }
        return SpletVarnostPravila.spletnaAplikacija(naslov, odSafeerja) {
            try { si.safeer.tv.os.SpletneAplikacije.jeDodana(this, naslov) } catch (_: Throwable) { false }
        }
    }

    private fun odpriSpletnoIzNamere(odlocitev: SpletVarnostPravila.SpletnaAplikacija, naslov: String, ime: String, ozadje: Boolean) {
        when (odlocitev) {
            // Pregled lupine 5. 11. 2026: pred spletno aplikacijo en zavihek (RAM); zavrnjena namera ne zapre nicesar.
            SpletVarnostPravila.SpletnaAplikacija.CEZ_ZASLON -> {
                zvokVOzadju = ozadje; pustiEnZavihek(ZavihkiPravila.Namera.APLIKACIJA); vklopiNacinAplikacije(naslov, ime)
            }
            // Tuja aplikacija: stran se odpre, a z naslovno vrstico - uporabnik vidi, kje je.
            SpletVarnostPravila.SpletnaAplikacija.ZAVIHEK -> {
                if (nacinAplikacije != null) izklopiNacinAplikacije(); odpriVZavihku(naslov); pustiEnZavihek(ZavihkiPravila.Namera.POGLED)
            }
            SpletVarnostPravila.SpletnaAplikacija.ZAVRNI -> varenVhod(naslov, SpletVarnostPravila.Vhod.SPLET)
        }
    }

    /** Naslov od zunaj (namera, Safeer Link) ali null; zavrnjen se ne nalozi (javascript:, data:, intent: ...). */
    private fun varenVhod(url: String?, vhod: SpletVarnostPravila.Vhod, dovoljenjeBranja: Boolean = false): String? {
        if (url == null) return null
        if (SpletVarnostPravila.vhodniNaslov(url, vhod, dovoljenjeBranja)) return url
        android.util.Log.w("SafeerBrskalnik", "Zavrnjen naslov od zunaj ($vhod): " + url.substringBefore(':').take(16))
        return null
    }

    /**
     * Namera, s katero nas prebudi sprejemnik Safeer Cast. Dodatek porabimo takoj, da se
     * naslov ob naslednjem onResume ne nalozi se enkrat.
     */
    private fun obravnavajCastNamero(namera: Intent?): Boolean {
        val url = namera?.getStringExtra(si.safeer.tv.cast.CastReceiverService.EXTRA_CAST_URL)
        if (url.isNullOrEmpty()) return false
        namera.removeExtra(si.safeer.tv.cast.CastReceiverService.EXTRA_CAST_URL)
        // Dejavnost je izvozena: dodatek cast_url lahko poslje katerakoli aplikacija (tedenski pregled 4. 11. 2026).
        if (varenVhod(url, SpletVarnostPravila.Vhod.LINK) == null) return true
        // Vsebina se odpira: obvestilo, ki bi jo odprlo, ni vec potrebno (ostalo je, kadar je zagon uspel neposredno).
        si.safeer.tv.cast.CastReceiverService.pospraviObvestiloPrebujanja(this)
        deljenjeOdprloBrskalnik = url.contains("/cast/screen/")
        deljenjeIzSafeerja = namera.getBooleanExtra(si.safeer.tv.cast.CastReceiverService.EXTRA_CAST_IZ_SAFEERJA, false)
        nastalaZaDeljenje = deljenjeOdprloBrskalnik && svezaDejavnost
        val naslov = namera.getStringExtra(si.safeer.tv.cast.CastReceiverService.EXTRA_CAST_TITLE)
        val mesto = namera.getDoubleExtra(si.safeer.tv.cast.CastReceiverService.EXTRA_CAST_POSITION, 0.0)
        onCastUrlReceived(url, naslov, mesto)
        return true
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) setIntent(intent)
        nastaviOsVrstico(intent)
        zapomniIzvor(intent)
        if (obravnavajCastNamero(intent)) return
        if (intent?.getBooleanExtra(EXTRA_ODPRI_LINK, false) == true) {
            intent.removeExtra(EXTRA_ODPRI_LINK)
            zapomniLinkIzOs(intent)
            webViewContainer.post { odpriSafeerLink() }
            return
        }
        val spletna = intent?.getStringExtra(EXTRA_SPLETNA_APLIKACIJA)
        if (spletna != null) {
            zapriAplikacijoVLupini()
            val ime = intent.getStringExtra(EXTRA_APLIKACIJA_IME).orEmpty()
            val ozadje = intent.getBooleanExtra(EXTRA_ZVOK_V_OZADJU, false)
            val odlocitev = spletnaIzNamere(intent, spletna)
            intent.removeExtra(EXTRA_SPLETNA_APLIKACIJA)
            webViewContainer.post { odpriSpletnoIzNamere(odlocitev, spletna, ime, ozadje) }
            return
        }
        // Navaden zagon brskalnika po tem, ko je tekla spletna aplikacija: vrni vrstico z naslovom.
        if (nacinAplikacije != null) izklopiNacinAplikacije()
        // Vsak drug vstop zapre spletno aplikacijo v lupini (Splet, zaganjalnik, druga aplikacija, nov naslov).
        zapriAplikacijoVLupini()
        // Lastnik 4. 11. 2026: Splet iz Safeer OS vedno pokaze domaco stran, ne zadnjega brskanja; zavihki ostanejo.
        if (intent?.getBooleanExtra(si.safeer.tv.os.Brskalnik.EXTRA_ODPRI_DOMACO, false) == true) {
            intent.removeExtra(si.safeer.tv.os.Brskalnik.EXTRA_ODPRI_DOMACO)
            webViewContainer.post { if (!isFinishing) { pokaziDomacoZavihek(); pustiEnZavihekObZagonu() } }
            return
        }
        val url = incomingBrowseUrl(intent)
        // Pregled 30. 10. 2026: dejavnost je izvozena - preizkusni dodatek samo v razvojni gradnji.
        if (BuildConfig.DEBUG && intent?.getBooleanExtra("exo_smoke", false) == true) {
            playback.playClearSmoke()
            return
        }
        if (!url.isNullOrEmpty()) {
            if (jeAplikacijaVLupini(intent, url)) {
                oznaciIzvorZavihka(odpriAplikacijoVLupini(url, intent), intent, novZavihek = true)
                return
            }
            val activeTab = tabManager.getActiveTab()
            if (activeTab != null) {
                tabManager.naloziNaslov(activeTab, url)
                oznaciIzvorZavihka(activeTab, intent, novZavihek = false)
            } else {
                oznaciIzvorZavihka(tabManager.createTab(this, url, true), intent, novZavihek = true)
            }
            // Pregled lupine 5. 11. 2026: zunanji naslov (VIEW) - ostali zavihki se zaprejo (RAM, en zavihek).
            pustiEnZavihek(ZavihkiPravila.Namera.POGLED)
        } else if (intent?.action == Intent.ACTION_MAIN) {
            // #region agent log
            SafeerDbg.log(
                "H110",
                "MainActivity.kt:onNewIntent",
                "launcher home",
                org.json.JSONObject().put("action", intent.action ?: "")
            )
            // #endregion
            showBrowserStartPage()
            pustiEnZavihekObZagonu()
        }
    }

    // ------------------------------------------------------------------
    // Safeer Cast — sprejemnik povezav iz domačega omrežja
    // ------------------------------------------------------------------

    /** Zadnje znano stanje predvajanja; pošiljatelju ga javimo ob vsaki spremembi. */
    private var castState: String = "idle"
    private var castPosition: Double = 0.0
    private var castDuration: Double = 0.0
    private var castPollRunning = false
    /** Zaporedna branja brez medija na strani (ZavihkiPravila.castBranjeNaprej). */
    private var castPraznih = 0

    /** Kar ni potrebno ne za prvi izris ne za zascito; nic od tega ne varuje vhoda (preverbe namer ostanejo v onCreate). */
    private fun poPrvemIzrisu() {
        if (isFinishing || isDestroyed) return
        // Safeer Cast: sprejemnik povezav s telefona in računalnika (vozlišče v domačem omrežju).
        startCastReceiver()
        // Safeer Hub v tem brskalniku. Ne zažene se sam od sebe: steče le, če ga je uporabnik
        // v Safeer Linku že prižgal. Takrat je televizor vozlišče za telefone v hiši tudi
        // brez računalnika.
        try { si.safeer.tv.cast.HubStoritev.zagotovi(this) } catch (_: Exception) {}
    }

    private fun startCastReceiver() {
        try {
            si.safeer.tv.cast.CastReceiverService.mediaController = this
            val zazeni = {
                // Isto ime kot Safeer OS in hub (os_ime_vrste): ena naprava, eno ime v Linku.
                si.safeer.tv.cast.CastReceiverService.start(
                    this,
                    null,
                    getString(R.string.os_ime_vrste) + " (" + android.os.Build.MODEL + ")"
                )
            }
            // Ob zagonu NIKOLI ne sprozimo seznanjanja -- brskalnik je najprej brskalnik.
            // Sprejemnik zazenemo tiho SAMO, ce je televizor ze seznanjen; to je uporabnik
            // izbral sam prek menija Safeer Link. Ce ni seznanjen, se ne zgodi nic: nobene
            // kode, nobenega obvestila. Kodo za seznanitev pokaze le Safeer Link, ko jo
            // uporabnik izrecno zahteva.
            if (si.safeer.tv.cast.CastReceiverService.isConfigured(this)
                    && si.safeer.tv.cast.HubPairing.token(this) != null) {
                zazeni()
            }
        } catch (e: Exception) {
            android.util.Log.w("SafeerCast", "Sprejemnika ni bilo mogoce zagnati: " + e.message)
        }
    }

    /** JavaScript za vse predvajalnike v strani (video in audio). */
    /**
     * Daljinec Safeer Controla (prek Safeer Linka), ko je brskalnik v ospredju: tipke gredo
     * po isti poti kot s pravega daljinca, drsenje in posnetek zaslona po dejavnem zavihku.
     * Kar ni nasteto, izvede storitev sama (glasnost, aplikacije, ponovni zagon ...).
     */
    override fun izvediUkaz(dejanje: String, parametri: JSONObject): si.safeer.tv.link.Daljinec.Izid? {
        return when (dejanje) {
            "key" -> {
                val ime = parametri.optString("key", "").trim().lowercase()
                if (ime == "home") {
                    // Pregled lupine 5. 11. 2026: kot pravi daljinec sistemski Domov (Safeer Vnos); uspeh samo, ce se je kaj zgodilo.
                    try { if (playback.isActive()) playback.exit() } catch (_: Exception) { }
                    val sistemski = try { si.safeer.tv.link.VnosStoritev.tipka("home") } catch (_: Throwable) { false }
                    return when (ZavihkiPravila.domovDaljinca(sistemski, nacinAplikacije != null)) {
                        ZavihkiPravila.Domov.SISTEM -> si.safeer.tv.link.Daljinec.Izid(true, "Domov")
                        ZavihkiPravila.Domov.DOMACA_STRAN -> {
                            showBrowserStartPage()
                            si.safeer.tv.link.Daljinec.Izid(true, "Zacetna stran brskalnika")
                        }
                        ZavihkiPravila.Domov.NI_MOGOCE -> si.safeer.tv.link.Daljinec.Izid(false,
                            "Na tej napravi vklopi Safeer Vnos (Nastavitve → Ožji krog zaupanja).", koda = "vnos_ni_vklopljen")
                    }
                }
                val meni = meniDaljinca?.takeIf { it.isShowing }
                if (ime == "menu") {
                    // Sistemske tipke MENU brskalnik ne pozna: odpre (ali zapre) se isti meni kot z gumbom v vrstici.
                    if (meni != null) meni.dismiss() else showMobileMenu()
                    return si.safeer.tv.link.Daljinec.Izid(true, "Meni")
                }
                val koda = si.safeer.tv.link.Daljinec.TIPKE[ime]
                    ?: return si.safeer.tv.link.Daljinec.Izid(false, "Neznana tipka: $ime", koda = "neznana_tipka")
                val zdaj = android.os.SystemClock.uptimeMillis()
                // Odprt meni je svoje okno: tipke mora dobiti on, sicer se premika stran pod njim.
                val cilj: (KeyEvent) -> Boolean = if (meni != null) meni::dispatchKeyEvent else this::dispatchKeyEvent
                cilj(KeyEvent(zdaj, zdaj, KeyEvent.ACTION_DOWN, koda, 0))
                cilj(KeyEvent(zdaj, zdaj + 40, KeyEvent.ACTION_UP, koda, 0))
                si.safeer.tv.link.Daljinec.Izid(true, "Tipka $ime")
            }
            "scroll" -> {
                val smer = parametri.optString("direction", "down").trim().lowercase()
                val js = when (smer) {
                    "up" -> "window.scrollBy({top:-Math.round(window.innerHeight*0.8),behavior:'smooth'})"
                    "down" -> "window.scrollBy({top:Math.round(window.innerHeight*0.8),behavior:'smooth'})"
                    "top" -> "window.scrollTo({top:0,behavior:'smooth'})"
                    "bottom" -> "window.scrollTo({top:document.documentElement.scrollHeight,behavior:'smooth'})"
                    else -> return si.safeer.tv.link.Daljinec.Izid(false, "Neznana smer: $smer")
                }
                val wv = activeWebView() ?: return si.safeer.tv.link.Daljinec.Izid(false, "Ni odprtega zavihka")
                try { wv.evaluateJavascript(js, null) } catch (_: Exception) { }
                si.safeer.tv.link.Daljinec.Izid(true, "Drsenje $smer")
            }
            "screenshot" -> posnetekZaslona()
            "status" -> si.safeer.tv.link.Daljinec.Izid(true, "Stanje", si.safeer.tv.link.Daljinec.stanje(this,
                JSONObject().put("url", si.safeer.tv.PdfPregledovalnik.javniNaslov(activeUrl()))
                    .put("title", tabManager.getActiveTab()?.webView?.title ?: "")
                    .put("playing", castState)))
            else -> null
        }
    }

    /** Posnetek dejavnega zavihka: pomanjsan JPEG (najvec 640 px), da gre skozi sredisce. */
    private fun posnetekZaslona(): si.safeer.tv.link.Daljinec.Izid {
        val pogled: View = customVideoView ?: activeWebView()
            ?: return si.safeer.tv.link.Daljinec.Izid(false, "Ni odprtega zavihka")
        val sirina = pogled.width
        val visina = pogled.height
        if (sirina <= 0 || visina <= 0) return si.safeer.tv.link.Daljinec.Izid(false, "Zaslon se ni pripravljen")
        val merilo = minOf(1f, 640f / sirina)
        val slika = android.graphics.Bitmap.createBitmap(
            (sirina * merilo).toInt().coerceAtLeast(1), (visina * merilo).toInt().coerceAtLeast(1),
            android.graphics.Bitmap.Config.RGB_565)
        val platno = android.graphics.Canvas(slika)
        platno.scale(merilo, merilo)
        try {
            pogled.draw(platno)
        } catch (e: Throwable) {
            slika.recycle()
            return si.safeer.tv.link.Daljinec.Izid(false, "Posnetka ni bilo mogoce narediti: ${e.message}")
        }
        val izhod = java.io.ByteArrayOutputStream()
        slika.compress(android.graphics.Bitmap.CompressFormat.JPEG, 55, izhod)
        val (w, h) = Pair(slika.width, slika.height)
        slika.recycle()
        val b64 = android.util.Base64.encodeToString(izhod.toByteArray(), android.util.Base64.NO_WRAP)
        return si.safeer.tv.link.Daljinec.Izid(true, "Posnetek zaslona",
            JSONObject().put("image", "data:image/jpeg;base64," + b64).put("width", w).put("height", h))
    }

    private fun castJs(telo: String) {
        val js = "(function(){try{var m=document.querySelectorAll('video,audio');" +
            "for(var i=0;i<m.length;i++){var v=m[i];" + telo + "}}catch(e){}})()"
        runOnUiThread {
            try { activeWebView()?.evaluateJavascript(js, null) } catch (_: Exception) {}
        }
    }

    /** Naslov s telefona: odpremo ga v dejavnem zavihku in povemo, da smo ga sprejeli. */
    override fun onCastUrlReceived(url: String, title: String?, startPosition: Double) {
        // cast.url in handoff iz Safeer Linka: shema naslova je od druge naprave (tedenski pregled 4. 11. 2026).
        if (varenVhod(url, SpletVarnostPravila.Vhod.LINK) == null) return
        runOnUiThread {
            try {
                // Ce je nad brskalnikom se celozaslonski predvajalnik (npr. YouTube), ga umaknemo,
                // sicer bi nova stran tekla pod njim in je ne bi bilo videti.
                try { if (playback.isActive()) playback.exit() } catch (_: Exception) { }
                val activeTab = tabManager.getActiveTab()
                if (activeTab != null) {
                    tabManager.naloziNaslov(activeTab, url)
                } else {
                    tabManager.createTab(this, url, true)
                }
                showTvOsd("📲 " + UiText.get(R.string.ui_link_prejeto), (title ?: url).take(60))
                if (startPosition > 0.5) {
                    // Počakamo, da se predvajalnik postavi, nato skočimo na zapomnjeno mesto.
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        castJs("v.currentTime=" + startPosition + ";")
                    }, 4000)
                }
                castState = "buffering"
                castPosition = startPosition
                startCastStatusPolling()
                sendCastStatus()
            } catch (e: Exception) {
                android.util.Log.w("SafeerCast", "Naslova ni bilo mogoce odpreti: " + e.message)
            }
        }
    }

    // ---- deljenje prek Safeer Linka: besedilo, zaslon, datoteka ----

    /** Besedilo z druge naprave: pokazemo ga v oknu, ki ga daljinec zapre z enim pritiskom. */
    override fun onShareText(od: String, besedilo: String) {
        runOnUiThread {
            try {
                val jePovezava = si.safeer.tv.os.OsPravila.jePovezava(besedilo)
                val okno = android.app.AlertDialog.Builder(this)
                    .setTitle("💬 " + od)
                    .setMessage(besedilo.take(4000))
                    .setNegativeButton(getString(android.R.string.ok), null)
                // Telefon in tablica: besedilo je navadno namenjeno drugi aplikaciji na tej napravi.
                if (si.safeer.tv.cast.HubKrmilnik.platforma(this) != "tv") {
                    okno.setNeutralButton(getString(R.string.os_bliznjica_kopiraj)) { _, _ ->
                        si.safeer.tv.os.Odlozisce.kopiraj(this, besedilo)
                    }
                }
                if (jePovezava) {
                    okno.setPositiveButton(getString(R.string.ui_share_open_link)) { _, _ ->
                        onCastUrlReceived(besedilo.trim(), null, 0.0)
                    }
                }
                val prikazano = okno.show()
                // Daljinec: fokus takoj na gumbu, da ga zapre en pritisk; po pol minute se
                // umakne samo, da ne prekrije filma, ce nihce ne pritisne nicesar.
                try { prikazano.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus() } catch (_: Exception) { }
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    try { if (prikazano.isShowing) prikazano.dismiss() } catch (_: Exception) { }
                }, 30_000L)
            } catch (e: Exception) {
                showTvOsd("💬 " + od, besedilo.take(120))
            }
        }
    }

    /** Zaslon druge naprave: odpremo stran gledalca (slika ohrani razmerje, crno ozadje). */
    override fun onShareScreenStarted(url: String, od: String) {
        if (varenVhod(url, SpletVarnostPravila.Vhod.LINK) == null) return
        runOnUiThread {
            try {
                try { if (playback.isActive()) playback.exit() } catch (_: Exception) { }
                val activeTab = tabManager.getActiveTab()
                if (activeTab != null) tabManager.naloziNaslov(activeTab, url) else tabManager.createTab(this, url, true)
                // Tuj zaslon gledamo cez cel televizor: vrstica z naslovom bi le jemala prostor.
                nastaviVidnostChrome(View.GONE)
                showTvOsd("📱 " + getString(R.string.ui_share_screen_from), od)
            } catch (e: Exception) {
                android.util.Log.w("SafeerCast", "Zaslona ni bilo mogoce odpreti: " + e.message)
            }
        }
    }

    /** Deljenje se je koncalo: ce se gledamo ta zaslon, se vrnemo na zacetno stran. */
    override fun onShareScreenStopped(id: String) {
        runOnUiThread {
            try {
                val trenutni = activeUrl()
                val gledamoTega = id.isNotBlank() && trenutni.contains("/cast/screen/" + id + "/")
                if (gledamoTega) {
                    showBrowserStartPage()
                }
                showTvOsd(getString(R.string.ui_share_screen_ended))
                if (gledamoTega && deljenjeOdprloBrskalnik) {
                    // Brskalnika ni odprl uporabnik: vrnemo ga tja, kjer je bil, sicer ostane na zaslonu
                    // (tudi po izklopu in vklopu televizorja) namesto Safeer OS.
                    deljenjeOdprloBrskalnik = false
                    // Telefon in tablica: Domov Safeer OS je v isti nalogi pod brskalnikom - naloga v ozadje bi
                    // uporabnika vrgla na domaci zaslon naprave. Brskalnik, ki je nastal samo za ta zaslon,
                    // zato zapremo; dejavnost pod njim ostane, kjer je bila (cast/PoDeljenju).
                    if (si.safeer.tv.cast.PoDeljenju.zapriBrskalnik(nastalaZaDeljenje && tabManager.count <= 1,
                            deljenjeIzSafeerja, isTaskRoot)) finish()
                    else moveTaskToBack(true)
                }
            } catch (e: Exception) {
                android.util.Log.w("SafeerCast", "Konca deljenja ni bilo mogoce obdelati: " + e.message)
            }
        }
    }

    /** Datoteka je v mapi prenosov: povemo, kje. */
    override fun onShareFileReceived(ime: String, pot: java.io.File, od: String) {
        runOnUiThread {
            val mapa = try { PrenosiMapa.opis(this) } catch (_: Exception) { "Download" }
            showTvOsd("📁 " + getString(R.string.ui_share_file_received), ime + "  ·  " + mapa + "  ·  " + od, 6000L)
        }
    }

    /** Ukazi predvajalnika s telefona. */
    override fun onCastControl(action: String, position: Double?, volume: Double?) {
        when (action) {
            "play" -> { castJs("v.play();"); castState = "playing"; startCastStatusPolling() }
            "pause" -> { castJs("v.pause();"); castState = "paused" }
            "stop" -> { castJs("v.pause();v.currentTime=0;"); castState = "stopped"; ustaviCastBranje() }
            "seek" -> position?.let { castJs("v.currentTime=" + it + ";"); castPosition = it }
            "volume" -> volume?.let { castJs("v.volume=" + it + ";v.muted=false;") }
            "mute" -> castJs("v.muted=true;")
            "unmute" -> castJs("v.muted=false;")
            else -> android.util.Log.w("SafeerCast", "Neznan ukaz: " + action)
        }
        sendCastStatus()
    }

    /** Trenutno stanje predvajanja (zadnje izmerjeno; osvežuje ga startCastStatusPolling). */
    override fun getCurrentPlaybackState(): Map<String, Any?> = mapOf(
        "state" to castState,
        "current_url" to activeUrl(),
        "title" to (tabManager.getActiveTab()?.webView?.title ?: ""),
        "position" to castPosition,
        "duration" to castDuration
    )

    /**
     * Vsakih pet sekund preberemo, kje je predvajanje, in to javimo pošiljatelju. Pregled lupine 5. 11. 2026: branje se
     * prej ni nikoli ustavilo (lasten Handler, brez konca) in je drzalo aktivnost po onDestroy. Zdaj mainHandler (onDestroy
     * ga izprazni), konec ob idle/stopped, v onStop in ko medija ni vec (ZavihkiPravila.castBranjeNaprej).
     */
    private val castBranje = object : Runnable {
        override fun run() {
            if (!castPollRunning || isFinishing || isDestroyed) return
            if (!ZavihkiPravila.castBranjeNaprej(castState, castPraznih)) { ustaviCastBranje(); return }
            try {
                val js = "(function(){var v=document.querySelector('video,audio');" +
                    "if(!v)return '';return (v.paused?'paused':'playing')+'|'+v.currentTime+'|'+(v.duration||0);})()"
                activeWebView()?.evaluateJavascript(js) { odgovor ->
                    if (!castPollRunning) return@evaluateJavascript
                    val ocisceno = odgovor?.trim('"') ?: ""
                    val deli = ocisceno.split("|")
                    if (deli.size == 3) {
                        castPraznih = 0
                        castState = deli[0]
                        castPosition = deli[1].toDoubleOrNull() ?: castPosition
                        castDuration = deli[2].toDoubleOrNull() ?: castDuration
                        sendCastStatus()
                    } else {
                        castPraznih++
                        if (!ZavihkiPravila.castBranjeNaprej(castState, castPraznih)) {
                            castState = "idle"
                            sendCastStatus()
                            ustaviCastBranje()
                        }
                    }
                }
            } catch (_: Exception) {}
            if (castPollRunning) mainHandler.postDelayed(this, 5000)
        }
    }

    private fun startCastStatusPolling() {
        castPraznih = 0
        if (castPollRunning) return
        castPollRunning = true
        mainHandler.removeCallbacks(castBranje)
        mainHandler.postDelayed(castBranje, 5000)
    }

    private fun ustaviCastBranje() {
        castPollRunning = false
        mainHandler.removeCallbacks(castBranje)
    }

    private fun sendCastStatus() {
        try {
            si.safeer.tv.cast.CastReceiverService.instance?.broadcastStatus(
                castState, activeUrl(), tabManager.getActiveTab()?.webView?.title,
                castPosition, castDuration
            )
        } catch (_: Exception) {}
    }

    /**
     * Vstop v Splet iz Safeer OS (lastnik 4. 11. 2026): preklop na zavihek z domaco stranjo ali nov tak zavihek.
     * Za razliko od tipke Domov ([showBrowserStartPage]) zadnje brskanje ostane v svojem zavihku.
     */
    private fun pokaziDomacoZavihek() {
        if (nacinAplikacije != null) izklopiNacinAplikacije()
        try { if (playback.isActive()) playback.exit() } catch (_: Exception) { }
        try { customVideoCallback?.onCustomViewHidden() } catch (_: Exception) {}
        try { customVideoView?.let { mainRoot.removeView(it) } } catch (_: Exception) {}
        customVideoView = null
        customVideoCallback = null
        webViewContainer.visibility = View.VISIBLE
        nastaviVidnostChrome(View.VISIBLE)
        mobileTopBar.translationY = 0f
        val zavihki = tabManager.getAllTabs()
        val aktivni = tabManager.getActiveTab()
        val i = si.safeer.tv.os.OsPravila.zavihekDomace(zavihki.map { it.url.ifBlank { it.spalniNaslov } },
            zavihki.indexOfFirst { it.id == aktivni?.id }) { TvSite.isBrowserHome(it) }
        if (i >= 0) {
            if (zavihki[i].id != aktivni?.id) tabManager.switchTab(zavihki[i].id)
        } else {
            tabManager.createTab(this, SpletDomaca.naslov(this), true)
        }
    }

    private fun showBrowserStartPage() {
        // V nacinu spletne aplikacije domace strani ne kazemo - uporabnik je odprl aplikacijo.
        if (nacinAplikacije != null) return
        try {
            customVideoCallback?.onCustomViewHidden()
        } catch (_: Exception) {}
        try {
            customVideoView?.let { mainRoot.removeView(it) }
        } catch (_: Exception) {}
        customVideoView = null
        customVideoCallback = null
        webViewContainer.visibility = View.VISIBLE
        nastaviVidnostChrome(View.VISIBLE)
        mobileTopBar.translationY = 0f
        val home = SpletDomaca.naslov(this)
        val activeTab = tabManager.getActiveTab()
        if (activeTab != null) {
            stopPageMedia("startPage")
            activeTab.webView?.loadUrl(home)
        } else {
            tabManager.createTab(this, home, true)
        }
    }

    private fun initViews() {
        mainRoot = findViewById(R.id.mainRoot)
        mobileTopBar = findViewById(R.id.mobileTopBar)
        btnBack = findViewById(R.id.btnBack)
        btnHome = findViewById(R.id.btnHome)
        btnReload = findViewById(R.id.btnReload)
        btnFavorite = findViewById(R.id.btnFavorite)
        omniboxContainer = findViewById(R.id.omniboxContainer)
        tvSecurityLock = findViewById(R.id.tvSecurityLock)
        editUrl = findViewById(R.id.editUrl)
        btnClearUrl = findViewById(R.id.btnClearUrl)
        btnSearchTrigger = findViewById(R.id.btnSearchTrigger)
        btnPointerToggle = findViewById(R.id.btnPointerToggle)
        // Kazalec je za daljinec; na tablici (dotik) ga ne potrebujemo.
        if (ChromiumEngineView.naDotik(this)) btnPointerToggle.visibility = View.GONE
        btnAddTab = findViewById(R.id.btnAddTab)
        btnTabCount = findViewById(R.id.btnTabCount)
        btnMenu = findViewById(R.id.btnMenu)
        pageProgressBar = findViewById(R.id.pageProgressBar)
        webViewContainer = findViewById(R.id.webViewContainer)
        btnAplikacija = findViewById(R.id.btnNadaljujVAplikaciji)
        virtualPointerView = findViewById(R.id.virtualPointerView)
        // K12 (lastnik 15. 11. 2026): hitrost kazalca iz nastavitev (3 stopnje; privzeta srednja = izmerjeni Hi Browser).
        virtualPointerView.gibNastavitve = KazalecGibanje.hitrost(KazalecNastavitve.hitrostStopnja(this))
        // Lastnik 15. 11. 2026: skript za fokus samo tam, kjer daljinec vodijo puscice. Odlocitev za vbrizg ob nalaganju daje
        // skriptZaFokusZa; ce uporabnik na strani s kazalcem preklopi na puscice, se skript vbrizga v ze nalozeno stran.
        UserScriptManager.skriptZaFokus = mojSkriptZaFokus
        virtualPointerView.naSpremembo = { kazalec ->
            if (!kazalec && si.safeer.tv.os.Naprava.jeTelevizor(this)) {
                activeWebView()?.takeIf { it.progress >= 100 }?.let { UserScriptManager.vbrizgajFokusZdaj(it) }
            }
        }

        searchSuggestionsOverlay = findViewById(R.id.searchSuggestionsOverlay)
        portalChipsContainer = findViewById(R.id.portalChipsContainer)
        suggestionsListContainer = findViewById(R.id.suggestionsListContainer)

        tabSwitcherOverlay = findViewById(R.id.tabSwitcherOverlay)
        tabsGridView = findViewById(R.id.tabsGridView)
        btnNewTabInSwitcher = findViewById(R.id.btnNewTabInSwitcher)
        btnCloseTabsSwitcher = findViewById(R.id.btnCloseTabsSwitcher)
        btnCloseAllTabs = findViewById(R.id.btnCloseAllTabs)

        findInPageBar = findViewById(R.id.findInPageBar)
        editFindText = findViewById(R.id.editFindText)
        tvFindMatches = findViewById(R.id.tvFindMatches)
        btnFindPrev = findViewById(R.id.btnFindPrev)
        btnFindNext = findViewById(R.id.btnFindNext)
        btnFindClose = findViewById(R.id.btnFindClose)
        // Postavitev je narejena za daljinec (focusableInTouchMode): na dotik bi prvi dotik gumbu samo dal fokus,
        // klik pa se ne bi izvedel. Pri krizcu v naslovni vrstici je polje s tem izgubilo fokus - urejanje se je
        // zaprlo, naslov pa ni bil pobrisan.
        if (ChromiumEngineView.naDotik(this)) {
            listOf<View>(btnBack, btnHome, btnReload, btnClearUrl, btnSearchTrigger, btnFavorite, btnPointerToggle,
                btnAddTab, btnTabCount, btnMenu).forEach { it.isFocusableInTouchMode = false }
            btnAplikacija?.isFocusableInTouchMode = false
            spletGlas?.isFocusableInTouchMode = false
        }
    }

    /** Naslovna vrstica Spleta v Safeer OS (gumb menija stranske vrstice gre pred njen prvi pogled). */
    private var spletNaslovna: LinearLayout? = null

    /** Chrome razdelka Splet: namizni dve zgornji vrstici ali telefonski naslov zgoraj in navigacija spodaj. */
    /**
     * Samostojni brskalnik na TV: vektorske ikone namesto emoji znakov v orodni vrstici (pregled po skilu safeer-ui-brez-sluzi,
     * lastnik 15. 11. 2026: emoji 🔄 🖱 🔍 ➕ ⭐ so barvni, odvisni od pisave naprave in odstopajo od crno-zelene podobe).
     * Isti nacin kot Splet ([pripraviSafeerSpletChrome]): besedilo prazno, ikona kot leva risba, opis za bralnik zaslona ostane.
     */
    private fun uporabiVektorskeIkoneTv() {
        fun ikona(g: TextView, ikona: Int) {
            g.text = ""; g.gravity = Gravity.CENTER
            g.setCompoundDrawablesRelativeWithIntrinsicBounds(ikona, 0, 0, 0)
            g.setPadding(0, 0, 0, 0)
        }
        ikona(btnBack, R.drawable.ic_m_back)
        ikona(btnReload, R.drawable.ic_m_reload)
        ikona(btnSearchTrigger, R.drawable.ic_m_isci)
        ikona(btnFavorite, R.drawable.ic_m_star)
        ikona(btnPointerToggle, R.drawable.ic_m_kazalec)
        ikona(btnAddTab, R.drawable.ic_splet_plus)
        ikona(btnMenu, R.drawable.ic_splet_vec)
    }

    private fun pripraviSafeerSpletChrome() {
        spletSirokiChrome = resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT ||
            resources.configuration.screenWidthDp >= 600
        mobileBottomBar?.let { mainRoot.removeView(it) }
        mobileBottomBar = null
        mobileTopBar.removeAllViews()
        mobileTopBar.orientation = LinearLayout.VERTICAL
        mobileTopBar.setBackgroundColor(osBarva(R.color.os_ozadje))
        mobileTopBar.layoutParams = mobileTopBar.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }

        val naslovna = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(if (spletSirokiChrome) 8 else 10), dp(5), dp(if (spletSirokiChrome) 8 else 10), dp(7))
            setBackgroundColor(osBarva(R.color.os_ozadje))
        }
        fun nastaviIkono(gumb: Button, ikona: Int, opis: Int) {
            gumb.text = ""; gumb.contentDescription = getString(opis); gumb.gravity = Gravity.CENTER
            gumb.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0)
            gumb.setCompoundDrawablesRelativeWithIntrinsicBounds(ikona, 0, 0, 0)
            gumb.setPadding(0, 0, 0, 0)
        }
        fun gumb(ikona: Int, opis: Int) = Button(this).apply {
            nastaviIkono(this, ikona, opis)
            setTextColor(osBarva(R.color.os_besedilo)); setBackgroundResource(R.drawable.splet_chrome_gumb)
            isFocusable = true; minWidth = 0; minHeight = 0
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(4) }
        }
        btnForward = gumb(R.drawable.ic_m_forward, R.string.btn_forward).also { naprej ->
            naprej.setOnClickListener { activeWebView()?.takeIf { it.canGoForward() }?.goForward() }
        }

        val navigacija = listOf(
            btnBack to (R.drawable.ic_m_back to R.string.btn_back),
            btnForward!! to (R.drawable.ic_m_forward to R.string.btn_forward),
            btnReload to (R.drawable.ic_m_reload to R.string.btn_reload),
            btnHome to (R.drawable.ic_splet_home to R.string.btn_home)
        )
        navigacija.forEach { (v, podatki) ->
            (v.parent as? ViewGroup)?.removeView(v)
            nastaviIkono(v, podatki.first, podatki.second)
            v.setBackgroundResource(R.drawable.splet_chrome_gumb)
            v.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(4) }
            if (spletSirokiChrome) naslovna.addView(v)
        }

        (omniboxContainer.parent as? ViewGroup)?.removeView(omniboxContainer)
        omniboxContainer.setBackgroundResource(R.drawable.splet_naslov)
        btnSearchTrigger.visibility = View.GONE
        tvSecurityLock.text = ""
        tvSecurityLock.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_splet_lock, 0, 0, 0)
        naslovna.addView(omniboxContainer, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(if (spletSirokiChrome) 4 else 0); marginEnd = dp(7)
        })
        (btnFavorite.parent as? ViewGroup)?.removeView(btnFavorite)
        nastaviIkono(btnFavorite, R.drawable.ic_m_star, R.string.btn_favorite)
        btnFavorite.setBackgroundResource(R.drawable.splet_chrome_gumb)
        // Mikrofon v naslovni vrstici (lastnik 17. 12. 2026): izgovorjeno iskanje gre kot natipkano (performNavigation).
        // Chrome se gradi ob zagonu in ob vsaki spremembi konfiguracije: stari mikrofon pred novim odstrani (sicer jih je vec).
        (spletGlas?.parent as? ViewGroup)?.removeView(spletGlas)
        val btnGlas = Button(this).apply {
            nastaviIkono(this, R.drawable.ic_splet_mikrofon, R.string.os_splet_glas)
            setBackgroundResource(R.drawable.splet_chrome_gumb)
            isFocusable = true; minWidth = 0; minHeight = 0
            if (ChromiumEngineView.naDotik(this@MainActivity)) isFocusableInTouchMode = false
            setOnClickListener { si.safeer.tv.os.GlasVnos.zacni(this@MainActivity, ZAHTEVA_GLAS, getString(R.string.os_splet_glas)) }
        }
        omniboxContainer.addView(btnGlas, LinearLayout.LayoutParams(dp(36), dp(36)))
        spletGlas = btnGlas
        omniboxContainer.addView(btnFavorite, LinearLayout.LayoutParams(dp(36), dp(36)))

        spletScit = gumb(R.drawable.ic_m_shield, R.string.scit_ime).apply {
            setOnClickListener { showThreatStatsDialog() }
        }
        if (spletSirokiChrome) naslovna.addView(spletScit, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(4) })

        listOf(btnTabCount, btnMenu).forEach { v ->
            (v.parent as? ViewGroup)?.removeView(v); v.setBackgroundResource(R.drawable.splet_chrome_gumb)
            v.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(3) }
            naslovna.addView(v)
        }
        // Gumb »Nadaljuj v aplikaciji« ostane v vrstici, desno od menija (vrstico smo zgoraj izpraznili).
        btnAplikacija?.let { g ->
            (g.parent as? ViewGroup)?.removeView(g)
            naslovna.addView(g, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { marginStart = dp(6) })
        }
        // Telefon pokonci: levo je gumb menija Safeer OS (tri crte), zato je meni Spleta tri pike.
        nastaviIkono(btnMenu, if (osStranskaVrstica?.jePredal() == true) R.drawable.ic_splet_vec else R.drawable.ic_splet_menu, R.string.btn_menu)
        btnPointerToggle.visibility = View.GONE

        if (spletSirokiChrome) {
            btnTabCount.visibility = View.GONE
            val vrstica = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
                setPadding(dp(10), dp(5), dp(12), 0); setBackgroundColor(osBarva(R.color.os_ozadje))
            }
            val drsnik = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
            spletZavihki = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
            drsnik.addView(spletZavihki, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)))
            vrstica.addView(drsnik, LinearLayout.LayoutParams(0, dp(46), 1f))
            spletLinkZnacka = TextView(this).apply {
                setTextColor(osBarva(R.color.os_besedilo)); textSize = 13f; gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.splet_znacka); isFocusable = false
            }
            vrstica.addView(spletLinkZnacka, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                gravity = Gravity.CENTER_VERTICAL; marginStart = dp(8)
            })
            mobileTopBar.addView(vrstica, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(51)))
        } else {
            btnTabCount.visibility = View.VISIBLE
            btnAddTab.visibility = View.GONE
            val spodnja = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6)); setBackgroundColor(osBarva(R.color.os_ozadje))
                elevation = dp(12).toFloat()
            }
            for (v in listOf(btnBack, btnForward!!, btnHome, btnReload, spletScit!!)) {
                (v.parent as? ViewGroup)?.removeView(v)
                spodnja.addView(v, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    marginStart = dp(3); marginEnd = dp(3)
                })
            }
            mainRoot.addView(spodnja, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)).apply {
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
            })
            mobileBottomBar = spodnja
        }
        mobileTopBar.addView(naslovna, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        // Telefon pokonci: stranska vrstica je skrita (predal); njen gumb menija je prvi v naslovni vrstici.
        spletNaslovna = naslovna
        osStranskaVrstica?.gumbPred(naslovna.getChildAt(0))
        // Na dotik prvi pritisk ne sme le premakniti fokusa (postavitev je narejena za daljinec TV).
        if (!isTelevisionDevice()) {
            listOf<View?>(btnBack, btnForward, btnReload, btnHome, btnFavorite, spletScit, btnTabCount, btnMenu, btnAddTab)
                .forEach { it?.isFocusableInTouchMode = false }
        }
        osveziSpletnoStanje()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun narisiSpletneZavihke() {
        val cilj = spletZavihki ?: return
        cilj.removeAllViews()
        val aktivni = tabManager.getActiveTab()?.id
        for (tab in tabManager.getAllTabs()) {
            val ovoj = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                isSelected = tab.id == aktivni; isFocusable = true; isClickable = true
                setBackgroundResource(R.drawable.splet_zavihek); setPadding(dp(12), 0, dp(4), 0)
                setOnClickListener { tabManager.switchTab(tab.id) }
            }
            val naslov = if (TvSite.isBrowserHome(tab.url)) getString(R.string.splet_nov_zavihek)
                else tab.title.ifBlank { tab.url }.take(24)
            ovoj.addView(TextView(this).apply {
                text = naslov; setTextColor(osBarva(R.color.os_besedilo)); textSize = 13f; maxLines = 1
                compoundDrawablePadding = dp(7)
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_splet_globe, 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            ovoj.addView(Button(this).apply {
                text = ""; setTextColor(osBarva(R.color.os_umirjeno)); contentDescription = getString(R.string.ui_close)
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_splet_close, 0, 0, 0); gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.splet_chrome_gumb); isFocusable = true; minWidth = 0; minHeight = 0
                setOnClickListener { tabManager.closeTab(this@MainActivity, tab.id) }
            }, LinearLayout.LayoutParams(dp(34), dp(34)))
            cilj.addView(ovoj, LinearLayout.LayoutParams(dp(210), dp(44)).apply { marginEnd = dp(4) })
        }
        (btnAddTab.parent as? ViewGroup)?.removeView(btnAddTab)
        btnAddTab.text = ""; btnAddTab.visibility = View.VISIBLE; btnAddTab.setBackgroundResource(R.drawable.splet_chrome_gumb)
        btnAddTab.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_splet_plus, 0, 0, 0); btnAddTab.gravity = Gravity.CENTER
        cilj.addView(btnAddTab, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    private fun osveziSpletnoStanje() {
        val povezano = si.safeer.tv.cast.CastReceiverService.povezan
        spletLinkZnacka?.text = getString(if (povezano) R.string.splet_link_povezano else R.string.splet_link_ni_povezano)
        spletScit?.contentDescription = getString(R.string.splet_scit)
    }

    /** Bliznjice, odstranjene z zacetne strani Spleta (kljuci naslovov). Spletna aplikacija sama ostane v Programih. */
    private fun skriteBliznjice(): Set<String> =
        getSharedPreferences("safeer_splet", MODE_PRIVATE).getStringSet("skrite_bliznjice", emptySet()).orEmpty().toSet()

    private fun shraniSkriteBliznjice(skrite: Set<String>) {
        getSharedPreferences("safeer_splet", MODE_PRIVATE).edit().putStringSet("skrite_bliznjice", HashSet(skrite)).apply()
    }

    /** Poslje zacetni strani jezik, obstojeci iskalnik in isti vir bliznjic kot Safeer OS. */
    private fun inicSpletnoStran(wv: ChromiumEngineView) {
        if (!SpletMostPravila.jeDovoljenIzvor(wv.url)) return
        val jezikVmesnika = if (Build.VERSION.SDK_INT >= 24) resources.configuration.locales[0].toLanguageTag()
            else {
                @Suppress("DEPRECATION")
                resources.configuration.locale.toLanguageTag()
            }
        // Activity je ze ovit v JezikVmesnika.vKontekstu: ta locale je jezik Safeer OS,
        // tudi kadar je uporabnik izbral drug jezik kot ga ima naprava.
        val jezik = SpletMostPravila.izberiJezik(jezikVmesnika, jezikVmesnika)
        val portali = org.json.JSONArray()
        val uporabniski = si.safeer.tv.os.SpletneAplikacije.seznam(this)
        val skrite = skriteBliznjice()
        val seznam = (if (uporabniski.isNotEmpty()) uporabniski.map { it.ime to it.url } else PRIVZETI_SPLETNI_PORTALI)
            .filter { SpletMostPravila.kljucBliznjice(it.second) !in skrite }
        for ((ime, url) in seznam) {
            val favicon = spletIkone.preberi(url)
            portali.put(JSONObject().put("title", ime).put("url", url).put("favicon", favicon))
            if (favicon.isEmpty()) spletIkone.zagotovi(url)
        }
        val stanje = JSONObject()
            .put("language", jezik)
            .put("engine", SmartOmnibox.iskalnik(this).oznaka)
            .put("portals", portali)
            // Bliznjice, ki jih je uporabnik odstranil z zacetne strani (tudi vgrajene); stran jih ne pokaze niti kot privzete.
            .put("hidden", org.json.JSONArray(skrite.toList()))
            .put("no_defaults", true)   // seznam vodi aplikacija; prazen seznam ostane prazen
            .put("tv", isTelevisionDevice())
        wv.evaluateJavascript("window.safeerSpletInit&&window.safeerSpletInit(${stanje})", null)
    }

    /** Kljucavnica v naslovu Safeer OS: vektorska ikona, zelena za varno, oranzna za nesifrirano povezavo. */
    internal fun nastaviSpletnoKljucavnico(varno: Boolean) {
        tvSecurityLock.text = ""
        tvSecurityLock.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_splet_lock, 0, 0, 0)
        tvSecurityLock.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(
            if (varno) osBarva(R.color.os_mint) else Color.parseColor("#F59E0B"))
    }

    /** Nova ikona se brez ponovnega nalaganja pokaze na vseh odprtih zacetnih straneh. */
    private fun osveziOdprteSpletneDomace() {
        if (!::tabManager.isInitialized || isFinishing || isDestroyed) return
        for (tab in tabManager.getAllTabs()) {
            val wv = tab.webView ?: continue
            if (SpletMostPravila.jeDovoljenIzvor(wv.url)) inicSpletnoStran(wv)
        }
    }

    private fun pokaziDodajBliznjico(wv: ChromiumEngineView) {
        if (!SpletMostPravila.jeDovoljenIzvor(wv.url) || isFinishing) return
        val ime = EditText(this).apply { hint = getString(R.string.splet_portal_ime); isSingleLine = true }
        val naslov = EditText(this).apply {
            hint = getString(R.string.splet_portal_url); isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val vsebina = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), 0)
            addView(ime); addView(naslov)
        }
        val okno = AlertDialog.Builder(this)
            .setTitle(R.string.splet_portal_naslov)
            .setView(vsebina)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.splet_portal_dodaj, null)
            .create()
        okno.setOnShowListener {
            okno.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                var url = naslov.text.toString().trim()
                if (!url.contains("://")) url = "https://$url"
                if (!SpletMostPravila.jeSpletniNaslov(url)) {
                    naslov.error = getString(R.string.splet_portal_neveljaven); return@setOnClickListener
                }
                val prikaz = ime.text.toString().trim().ifBlank { android.net.Uri.parse(url).host.orEmpty() }
                // Znova dodana bliznjica ni vec med odstranjenimi.
                shraniSkriteBliznjice(skriteBliznjice() - SpletMostPravila.kljucBliznjice(url))
                si.safeer.tv.os.SpletneAplikacije.dodaj(this, url, prikaz) {
                    runOnUiThread {
                        if (!isDestroyed && SpletMostPravila.jeDovoljenIzvor(wv.url)) inicSpletnoStran(wv)
                    }
                }
                Toast.makeText(this, R.string.splet_portal_dodan, Toast.LENGTH_SHORT).show()
                okno.dismiss()
            }
        }
        okno.show()
    }

    private fun setupTabManager() {
        tabManager = TabManager(webViewContainer) { count, activeTab ->
            btnTabCount.text = String.format(java.util.Locale.getDefault(), "%d", count)
            // Preverba TV 5. 11. 2026 (N11): gumb s samo stevilko - bralnik zaslona pove, da so to zavihki.
            btnTabCount.contentDescription = getString(R.string.btn_tab_count, count)
            if (activeTab != null) {
                activeTab.webView?.let { wv ->
                    wv.isDarkMode = isDarkModeActive
                    attachTabListeners(activeTab)
                    chrome.updateOmniboxDisplay(activeTab.url, wv.title)
                    updateBookmarkButton(activeTab.url)
                    uporabiPrivzetiKazalec(activeTab.url)
                }
            }
            if (SpletDomaca.jeSafeerOs(this)) {
                narisiSpletneZavihke()
                osveziSpletnoStanje()
            }
            osveziGumbAplikacije(fokus = false)
        }
        // A4 (2.1.242): zavihek, zaprt zaradi omejitve stevila zavihkov, ne izgine tiho.
        tabManager.naZavrnjenZavihek = {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) Toast.makeText(this, getString(R.string.ui_zavihek_zavrnjen), Toast.LENGTH_LONG).show()
            }
        }
        tabManager.naZavrzenZavihek = { naslov ->
            runOnUiThread {
                if (!isFinishing && !isDestroyed) Toast.makeText(this, getString(R.string.ui_zavihek_zaprt, naslov.take(40)), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Zadnje prepusceno pojavno okno; en pritisk na daljincu sprozi vec dogodkov klika. */
    private var zadnjePojavno: Pair<String, Long> = "" to 0L

    /**
     * Stran je zahtevala novo okno. Kam pelje, se ne vemo, zato dobi zavihek v ozadju, ki ni
     * viden in v katerem se ne nalozi nic. Ko brskalnik pove prvi naslov, se zavihek pokaze
     * (prijava) ali tiho zapre (oglas).
     *
     * Okno namenoma dobi pravi pogled in ne nadomestka: brez povezave z izvorno stranjo
     * (window.opener) prijava z Google, Facebook ali X ne more vrniti odgovora in se konca
     * v praznem oknu.
     */
    /** Prenos brez nedavnega uporabnikovega dejanja (skrit okvir, samodejna preusmeritev): uporabnik ga potrdi. */
    private fun potrdiPrenos(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        if (isFinishing || isDestroyed) return
        val ime = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
        val gostitelj = try { android.net.Uri.parse(url).host.orEmpty() } catch (_: Throwable) { "" }
        val okno = AlertDialog.Builder(this)
            .setTitle(R.string.splet_prenos_naslov)
            .setMessage(getString(R.string.splet_prenos_vprasanje, gostitelj, ime))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.splet_prenos_prenesi) { _, _ -> downloadHandler.startDownload(url, userAgent, contentDisposition, mimeType) }
            .create()
        // Privzeta izbira je Preklici: nehoten OK z daljincem ne prenese datoteke.
        okno.setOnShowListener { okno.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus() }
        okno.show()
    }

    private fun odpriPojavnoOkno(
        resultMsg: android.os.Message, kretnja: Boolean, povezava: String?,
        odprl: android.webkit.WebView, preprecevanje: Boolean
    ): Boolean {
        val transport = resultMsg.obj as? android.webkit.WebView.WebViewTransport ?: return false
        // Pogled se ni zavihek: dokler ne vemo, kam okno pelje, se stevec zavihkov ne
        // premakne in noben uporabnikov zavihek se ne umakne, da bi naredil prostor.
        val pogled = try { tabManager.pripraviPojavni(this) } catch (_: Throwable) { return false }
        // Pregled 9. 11. 2026 (N7): stars je zavihek, katerega pogled je okno odprl - ne aktivni zavihek (okno lahko
        // odpre stran v ozadju); po njem se racunata pravilo iste domene in Nazaj.
        val zavihekOdprl = tabManager.getAllTabs().firstOrNull { it.webView === odprl } ?: tabManager.getActiveTab()
        val odpiralec = zavihekOdprl?.id
        val starsevski = zavihekOdprl?.webView
        podedujIzvor(pogled, starsevski)
        var odloceno = false

        fun zavrzi(razlog: String, naslov: String) {
            android.util.Log.i("SafeerPojavno", "$razlog: ${si.safeer.tv.os.Zasebno.zaDnevnik(naslov)}")
            // Pogleda ne unicujemo znotraj njegovega lastnega povratnega klica - Chromium
            // je takrat se sredi obdelave navigacije. Pospravimo ga v naslednjem obhodu.
            pogled.post { tabManager.zavrziPojavni(pogled) }
        }

        val izvorStrani = starsevski?.url
        val vAplikaciji = nacinAplikacije != null
        pogled.vratarPojavnega = vratar@{ naslov ->
            if (odloceno) return@vratar false
            odloceno = true
            val zdaj = android.os.SystemClock.elapsedRealtime()
            val podvojeno = naslov == zadnjePojavno.first && zdaj - zadnjePojavno.second < 2_000L
            // Lastnik 4. 11. 2026 (rtvslo.si -> 365.rtvslo.si): povezava, ki jo uporabnik klikne, se odpre; prijava ostane, kot je.
            val odlocitev = if (PrijavnaOkna.jePrijava(naslov)) null
                else SpletVarnostPravila.pojavnoOkno(kretnja, naslov, izvorStrani, povezava, vAplikaciji, preprecevanje)
            when {
                podvojeno -> {
                    zavrzi("Podvojeno okno zaprto", naslov)
                    false
                }
                odlocitev == SpletVarnostPravila.PojavnoOkno.ISTI_ZAVIHEK -> {
                    zadnjePojavno = naslov to zdaj
                    android.util.Log.i("SafeerPojavno", "Povezava v istem zavihku: ${si.safeer.tv.os.Zasebno.zaDnevnik(naslov)}")
                    pogled.post {
                        tabManager.zavrziPojavni(pogled)
                        try { starsevski?.loadUrl(naslov) } catch (_: Throwable) {}
                    }
                    false
                }
                odlocitev == SpletVarnostPravila.PojavnoOkno.NOV_ZAVIHEK -> {
                    zadnjePojavno = naslov to zdaj
                    android.util.Log.i("SafeerPojavno", "Povezava v novem zavihku: ${si.safeer.tv.os.Zasebno.zaDnevnik(naslov)}")
                    pogled.post {
                        tabManager.zavrziPojavni(pogled)
                        // Tuja domena iz spletne aplikacije: navaden zavihek brskalnika z naslovno vrstico.
                        if (nacinAplikacije != null) izklopiNacinAplikacije()
                        try {
                            // Nazaj zapre zavihek in vrne na stran, ki ga je odprla (kot pri prijavnem oknu).
                            val nov = tabManager.createTab(this, naslov, true) ?: return@post
                            nov.jePojavni = true
                            nov.odpiralec = odpiralec
                            podedujIzvor(nov.webView, starsevski)
                        } catch (_: Throwable) {}
                    }
                    false
                }
                odlocitev != null -> {
                    zavrzi("Pojavno okno preprečeno", naslov)
                    false
                }
                else -> {
                    zadnjePojavno = naslov to zdaj
                    // Prazna lupina je ze prikazala svojo stran; tak pogled ostane prazen,
                    // ce ga preselimo med zavihke, zato ga zavrzemo in naslov odpremo v
                    // novem zavihku. Okno, ki se ni nicesar prikazalo, pa sprejmemo takega,
                    // kot je - tako ostane povezava z izvorno stranjo (window.opener).
                    val lupina = (pogled.url ?: "") == "about:blank"
                    if (lupina) {
                        android.util.Log.i("SafeerPojavno", "Prijava v novem zavihku: ${si.safeer.tv.os.Zasebno.zaDnevnik(naslov)}")
                        pogled.post {
                            tabManager.zavrziPojavni(pogled)
                            try {
                                // Tudi ta zavihek je pojavno okno: Nazaj ga zapre in vrne na
                                // stran, ki ga je odprla, ne pa hodi po njegovi zgodovini.
                                val nov = tabManager.createTab(this, naslov, true) ?: return@post
                                nov.jePojavni = true
                                nov.odpiralec = odpiralec
                                podedujIzvor(nov.webView, starsevski)
                            } catch (_: Throwable) {}
                        }
                        false
                    } else {
                        pogled.post {
                            try {
                                tabManager.posvoji(pogled, naslov, odpiralec)
                                android.util.Log.i("SafeerPojavno", "Prijavno okno odprto: ${si.safeer.tv.os.Zasebno.zaDnevnik(naslov)}")
                            } catch (e: Throwable) {
                                android.util.Log.w("SafeerPojavno", "Zavihka ni bilo mogoce odpreti: ${e.message}")
                                tabManager.zavrziPojavni(pogled)
                            }
                        }
                        true
                    }
                }
            }
        }

        transport.webView = pogled
        resultMsg.sendToTarget()

        // Prazna lupina, ki nikamor ne odnavigira, se po tiho pospravi.
        pogled.postDelayed({
            if (!odloceno) {
                odloceno = true
                pogled.vratarPojavnega = null
                tabManager.zavrziPojavni(pogled)
            }
        }, 15_000L)
        return true
    }

    private var izbiraDatotek: android.webkit.ValueCallback<Array<android.net.Uri>>? = null
    private var izbiraPogled: ChromiumEngineView? = null
    private var izbiraVec = false
    private var izbiraTipi: List<String> = listOf(IzbiraDatotek.VSE)

    /**
     * <input type=file> (4. 11. 2026, prenos s telefona bf12168): sistemski izbirnik (SAF), brez dovoljenja za shrambo.
     * Ce ga televizor nima (DocumentsUI na nekaterih TV manjka), vrnemo false: WebView izbor zapre sam, brez sesutja.
     */
    @Suppress("DEPRECATION")
    private fun odpriIzbiroDatotek(
        pogled: ChromiumEngineView,
        povratek: android.webkit.ValueCallback<Array<android.net.Uri>>,
        parametri: android.webkit.WebChromeClient.FileChooserParams
    ): Boolean {
        // Nedokoncan prejsnji izbor zapremo s praznim odgovorom, sicer WebView naslednjega ne odpre.
        koncajIzbiroDatotek(null)
        val nacin = parametri.mode
        val odpri = android.webkit.WebChromeClient.FileChooserParams.MODE_OPEN
        val odpriVec = android.webkit.WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        // MODE_SAVE brskalnik ne podpira: false, da WebView izbor zapre sam.
        if (nacin != odpri && nacin != odpriVec) return false
        val vec = nacin == odpriVec
        val tipi = IzbiraDatotek.mimeTipi(parametri.acceptTypes) { k ->
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(k)
        }
        izbiraDatotek = povratek
        izbiraVec = vec
        izbiraTipi = tipi
        izbiraPogled = pogled
        pogled.cakaIzbiroDatotek = true
        // OPEN_DOCUMENT, sicer GET_CONTENT (IzbiraDatotek.naslednji).
        if (IzbirnikDatotekTv.zazeniSistemski(this, ZAHTEVA_IZBIRA_DATOTEK, tipi, vec)) return true
        // TV 4. 11. 2026: televizor brez DocumentsUI in brez upravitelja datotek - prej je OK na gumbu tiho propadel.
        // Dovoljenje za branje medijev je v manifestu (Datoteke Safeer OS); brez njega so na seznamu samo nase datoteke.
        if (!si.safeer.tv.os.KrajevneDatoteke.imamoDovoljenje(this)) {
            try { requestPermissions(si.safeer.tv.os.KrajevneDatoteke.dovoljenja(), ZAHTEVA_DOVOLJENJE_IZBIRA); return true }
            catch (_: Exception) { }
        }
        odpriLastenIzbirnik()
        return true
    }

    /** Lasten izbirnik (seznam iz MediaStore); stran dobi samo, kar prestane IzbiraDatotek.sprejmi. */
    private fun odpriLastenIzbirnik() {
        if (izbiraDatotek == null) return
        IzbirnikDatotekTv.pokazi(this, izbiraTipi, izbiraVec) { uriji ->
            val sprejeti = IzbiraDatotek.sprejmi(uriji.orEmpty().map { it.toString() }, IzbiraDatotek.LASTNA_DRUZINA, izbiraVec)
                .map { android.net.Uri.parse(it) }
            koncajIzbiroDatotek(if (sprejeti.isEmpty()) null else sprejeti.toTypedArray())
        }
    }

    /** Odgovor strani: izbrane datoteke ali null ob preklicu - vedno natanko enkrat. */
    private fun koncajIzbiroDatotek(uriji: Array<android.net.Uri>?) {
        val povratek = izbiraDatotek ?: return
        izbiraDatotek = null
        izbiraPogled?.cakaIzbiroDatotek = false
        izbiraPogled = null
        try { povratek.onReceiveValue(uriji) } catch (_: Exception) { }
    }

    private fun attachTabListeners(tab: TabModel) {
        val wv = tab.webView ?: return
        wv.onIzbiraDatotek = { povratek, parametri -> odpriIzbiroDatotek(wv, povratek, parametri) }
        try {
            wv.setOnScrollChanged { direction, scrollY -> handlePageScroll(direction, scrollY) }
            wv.setOnChromeHidden { hidden ->
                chrome.setChromeHidden(hidden)
            }
        } catch (_: Exception) {}

        wv.onProgressUpdate = { progress ->
            if (tabManager.getActiveTab()?.id == tab.id) {
                if (progress < 100) {
                    pageProgressBar.visibility = View.VISIBLE
                    pageProgressBar.progress = progress
                } else {
                    pageProgressBar.visibility = View.GONE
                }
            }
        }

        wv.onUrlChanged = { newUrl ->
            tab.url = newUrl
            if (tabManager.getActiveTab()?.id == tab.id) {
                chrome.updateOmniboxDisplay(newUrl, wv.title)
                chrome.applyUrlChrome(newUrl)
                updateBookmarkButton(newUrl)
                osveziGumbAplikacije(fokus = false)
            }
        }

        // Slepi pregled TV2 (F1): nacin kazalec/puscice se odloca samo ob novem dokumentu, ne ob history.replaceState ali #sidru.
        wv.onNovDokument = { novUrl ->
            if (tabManager.getActiveTab()?.id == tab.id) uporabiPrivzetiKazalec(novUrl)
        }

        wv.onPageLoaded = { finalUrl, pageTitle ->
            tab.url = finalUrl
            tab.title = pageTitle
            if (tabManager.getActiveTab()?.id == tab.id) {
                updateBookmarkButton(finalUrl)
                osveziGumbAplikacije(fokus = true)
            }
            if (finalUrl.isNotEmpty() && !finalUrl.startsWith("about:", ignoreCase = true)) {
                val cleanTitle = if (pageTitle.isNotEmpty()) pageTitle else finalUrl
                repository.addHistory(cleanTitle, finalUrl)
            }
            if (SpletMostPravila.jeDovoljenIzvor(finalUrl)) inicSpletnoStran(wv)
            narisiSpletneZavihke()
        }

        wv.onSpletSporocilo = { ukaz ->
            if (tabManager.getActiveTab()?.id == tab.id && SpletMostPravila.jeDovoljenIzvor(wv.url)) {
                when (ukaz) {
                    is SpletMostPravila.Ukaz.Navigacija -> wv.loadUrl(ukaz.url)
                    // Polje zacetne strani: naslov ali iskanje odloci SmartOmnibox, enako kot v naslovni vrstici
                    // (naprave v domacem omrezju po http, tipkarska napaka v domeni gre v iskanje).
                    is SpletMostPravila.Ukaz.Poizvedba -> performNavigation(ukaz.besedilo)
                    SpletMostPravila.Ukaz.DodajBliznjico -> pokaziDodajBliznjico(wv)
                    is SpletMostPravila.Ukaz.OdstraniBliznjico -> shraniSkriteBliznjice(skriteBliznjice() + SpletMostPravila.kljucBliznjice(ukaz.url))
                    SpletMostPravila.Ukaz.ObnoviBliznjice -> { shraniSkriteBliznjice(emptySet()); inicSpletnoStran(wv) }
                }
            }
        }

        wv.onTitleChanged = { title ->
            tab.title = title
            if (tabManager.getActiveTab()?.id == tab.id) {
                chrome.updateOmniboxDisplay(tab.url, title)
            }
            narisiSpletneZavihke()
        }

        wv.onSecurityChanged = { isSecure ->
            if (tabManager.getActiveTab()?.id == tab.id) {
                val url = tab.url
                if (SpletDomaca.jeSafeerOs(this)) {
                    nastaviSpletnoKljucavnico(url.startsWith("file://") || url.startsWith("about:") || url.isEmpty() || isSecure)
                } else if (url.startsWith("file://") || url.startsWith("about:") || url.isEmpty()) {
                    tvSecurityLock.text = "S"
                    tvSecurityLock.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)   // XX9: stara ikona kljucavnice/opozorila ne sme ostati ob »S«
                    tvSecurityLock.setTextColor(Color.parseColor("#10B981"))
                } else {
                    // Vektorska kljucavnica / opozorilo namesto emoji znakov (skil safeer-ui-brez-sluzi).
                    tvSecurityLock.text = ""
                    tvSecurityLock.setCompoundDrawablesRelativeWithIntrinsicBounds(if (isSecure) R.drawable.ic_splet_lock else R.drawable.ic_m_threat, 0, 0, 0)
                    tvSecurityLock.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(
                        if (isSecure) Color.parseColor("#10B981") else Color.parseColor("#F59E0B"))
                }
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            // PDF se ne prenese, ampak odpre v vgrajenem pregledovalniku.
            if (PdfPregledovalnik.jePdf(url, mimeType, contentDisposition)) {
                PdfPregledovalnik.odpri(this, wv, url, userAgent, contentDisposition, mimeType)
                return@setDownloadListener
            }
            // Manifest pretoka ni datoteka za prenos - sam po sebi je neuporaben, brskalnik
            // pa ga predvaja. Preverimo naslov in ne stanja predvajalnika: prenos se javi
            // prej, kot se predvajalnik zazene.
            if (DashPrevzem.jeManifest(url)) {
                return@setDownloadListener
            }
            if (SpletVarnostPravila.prenosBrezPotrditve(ChromiumEngineView.msOdVnosa())) {
                downloadHandler.startDownload(url, userAgent, contentDisposition, mimeType)
            } else {
                potrdiPrenos(url, userAgent, contentDisposition, mimeType)
            }
        }
        // Pregledovalnik PDF: "prenesi izvirnik" gre kot navaden prenos, "gor" iz orodne vrstice v naslovno vrstico.
        wv.onPdfPrenos = { url, userAgent -> downloadHandler.startDownload(url, userAgent, null, "application/pdf") }
        wv.naPojavnoOkno = { resultMsg, kretnja, povezava, odprl, preprecevanje -> odpriPojavnoOkno(resultMsg, kretnja, povezava, odprl, preprecevanje) }
        // window.close(): pojavni zavihek (prijava) se zapre in vrne na stran, ki ga je odprla. Navaden
        // zavihek ostane - stran ne sme zapreti uporabnikovega zavihka.
        wv.naZapriOkno = { pogled -> pogled.post { tabManager.zapriPojavniPoPogledu(this, pogled) } }
        wv.onPdfFokusVen = { smer ->
            if (smer == "gor") {
                if (nacinAplikacije == null) {
                    nastaviVidnostChrome(android.view.View.VISIBLE)
                    mobileTopBar.animate().translationY(0f).setDuration(150).start()
                }
                editUrl.requestFocus()
            }
        }

        wv.onFullscreenToggled = { customView, callback ->
            val mode = SiteProfileResolver.fromUrl(tab.url.ifEmpty { wv.url ?: "" }).playbackMode()
            if (mode == PlaybackMode.InPlaceWebView || mode == PlaybackMode.ExoPlayer) {
                SafeerDbg.log(
                    "H320",
                    "MainActivity.kt:fs",
                    "skip android custom-view",
                    JSONObject().put("show", customView != null).put("mode", mode.name)
                )
            } else if (customView != null) {
                playback.enter(customView, callback)
            } else {
                playback.exit()
            }
        }
    }

    /**
     * Pregled lupine 5. 11. 2026: ko je fokus z GOR sel iz strani v vrstico z naslovom, je na strani ostal obris izbire
     * (.safeer-active-card) - na zaslonu dva okvirja. Ob odhodu fokusa iz WebViewa ga skrijemo, ob vrnitvi ga vrnemo na
     * isti element, ce je se v pogledu. Drugi krog pregleda 5. 11. 2026: element hrani skript daljinca v zaprtju
     * (tv_spatial.js _safeer_skrij_obris / _safeer_vrni_obris) - prej window._safeerObrisZunaj in razred, ki ju lahko
     * nastavi stran, in _safeer_highlight, ki od neodvisnega pregleda 5. 11. 2026 ni vec izvoz. Imena imajo nakljucni del strani.
     */
    private fun poveziObrisStrani() {
        fun webViewOd(v: View?): android.webkit.WebView? {
            var p: Any? = v
            while (p is View) { if (p is android.webkit.WebView) return p; p = p.parent }
            return null
        }
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { stari, novi ->
            val od = webViewOd(stari)
            val v = webViewOd(novi)
            if (od === v) return@addOnGlobalFocusChangeListener
            try { od?.evaluateJavascript(jsObrisa(od, "_safeer_skrij_obris"), null) } catch (_: Throwable) { }
            try { v?.evaluateJavascript(jsObrisa(v, "_safeer_vrni_obris"), null) } catch (_: Throwable) { }
        }
    }

    /** Klic izvoza skripta daljinca z nakljucnim delom imena strani (neodvisni pregled 5. 11. 2026, najdba 6). */
    private fun jsObrisa(wv: android.webkit.WebView, ime: String): String {
        val f = TvTipke.izvoz((wv as? ChromiumEngineView)?.nonceIzvozov, ime)
        return "(function(){try{if(typeof $f==='function')$f();}catch(_){}})()"
    }

    /** Urejanje naslovne vrstice tece (polje ali plosca predlogov ima fokus); vneseno besedilo takrat ostane. */
    private var urejanjePolja = false

    private fun jeVPlosciPredlogov(v: View): Boolean {
        var p: Any? = v
        while (p is View) { if (p === searchSuggestionsOverlay) return true; p = p.parent }
        return false
    }

    private fun setupOmnibox() {
        editUrl.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                omniboxContainer.setBackgroundResource(if (SpletDomaca.jeSafeerOs(this)) R.drawable.splet_naslov_fokus else R.drawable.bg_omnibox_urejanje)
                // GOR iz plosce predlogov nazaj v polje: urejanje tece naprej, besedilo in plosca ostaneta (TV 3. 11. 2026).
                if (urejanjePolja) return@setOnFocusChangeListener
                urejanjePolja = true
                // Lastnik 1. 11. 2026: z daljincem je bila plosca z bliznjicami odprta ze ob samem prehodu fokusa cez
                // naslovno vrstico in je prekrila vrh strani (Googlovo iskanje). Na TV se pokaze sele ob urejanju
                // (OK odpre tipkovnico - showKeyboard, ali vnos besedila); na dotik takoj kot prej.
                searchSuggestionsOverlay.visibility = if (ChromiumEngineView.naDotik(this)) View.VISIBLE else View.GONE
                mobileTopBar.animate().translationY(0f).setDuration(150).start()
                val currentUrl = tabManager.getActiveTab()?.url ?: ""
                // Na dotik: na strani z zadetki je v polju iskani niz (izbran), da ga dopolnis ali prepises. Z daljincem
                // ostane polje tam prazno - OK na praznem polju odpre tipkovnico (TvKeyRouter).
                val poizvedba = if (ChromiumEngineView.naDotik(this)) SmartOmnibox.poizvedba(currentUrl) else null
                if (poizvedba != null) {
                    editUrl.setText(poizvedba)
                    editUrl.selectAll()
                } else if (currentUrl.startsWith("https://www.google.com") || currentUrl.startsWith("file:///android_asset") || currentUrl == "about:blank") {
                    editUrl.setText("")
                } else {
                    editUrl.setText(currentUrl)
                    // Izbira ostane tudi po dotiku, ki je polju dal fokus (selectAllOnFocus v postavitvi); brez tega jo
                    // je dotik takoj nadomestil s kazalcem in naslova ni bilo mogoce kar prepisati.
                    editUrl.selectAll()
                }
                btnClearUrl.visibility = if (editUrl.text.isNotEmpty()) View.VISIBLE else View.GONE
                // Ob samem prihodu fokusa ne posljemo nicesar: v polju je naslov odprte
                // strani, ta pa ni iskalni niz in ne sodi v Googlovo storitev za predloge.
                // setText zgoraj je predloge ze narocil (TextWatcher) - preklicemo jih, sicer bi se cez trenutek
                // kot predlog pokazala kar stran, ki je odprta.
                suggestionRunnable?.let { suggestionHandler.removeCallbacks(it) }
                suggestionsListContainer.removeAllViews()
                // setText zgoraj je prek TextWatcher plosco ze pokazal - na TV ostane skrita do urejanja.
                if (!ChromiumEngineView.naDotik(this)) searchSuggestionsOverlay.visibility = View.GONE
                chrome.pokaziCipPrilepi(true)
            }
        }
        // Konec urejanja odloci, KAM je sel fokus: TV 3. 11. 2026 je izguba fokusa polja skrila plosco ravno takrat, ko
        // je fokus prisel na predlog, in naslov strani je prepisal vneseno besedilo.
        editUrl.viewTreeObserver.addOnGlobalFocusChangeListener { _, novi ->
            if (!urejanjePolja) return@addOnGlobalFocusChangeListener
            if (!OmniboxTipke.koncajUrejanje(novi === editUrl, novi != null && jeVPlosciPredlogov(novi), novi === btnSearchTrigger)) return@addOnGlobalFocusChangeListener
            urejanjePolja = false
            run {
                omniboxContainer.setBackgroundResource(if (SpletDomaca.jeSafeerOs(this)) R.drawable.splet_naslov else R.drawable.bg_mobile_omnibox)
                btnClearUrl.visibility = View.GONE
                searchSuggestionsOverlay.visibility = View.GONE
                chrome.pokaziCipPrilepi(false)
                val activeTab = tabManager.getActiveTab()
                chrome.updateOmniboxDisplay(activeTab?.url ?: "", activeTab?.webView?.title)
                // Na dotik: dotik strani zapre urejanje naslova - z njim naj gre tudi tipkovnica (prej je ostala
                // odprta nad stranjo). Polje na strani, ki ga uporabnik tapne, jo takoj zatem odpre samo.
                if (ChromiumEngineView.naDotik(this)) hideKeyboard()
            }
        }

        editUrl.setOnClickListener {
            showKeyboard()
        }

        omniboxContainer.setOnClickListener {
            editUrl.requestFocus()
            showKeyboard()
        }

        editUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (editUrl.hasFocus()) {
                    if (count > 0 || before > 0) searchSuggestionsOverlay.visibility = View.VISIBLE
                    btnClearUrl.visibility = if (!s.isNullOrEmpty()) View.VISIBLE else View.GONE
                    fetchGoogleSuggestions(s?.toString() ?: "")
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        (editUrl as? OmniboxPolje)?.obZaprtju = { closeSuggestionsAndFocusWeb() }

        editUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                performNavigation(editUrl.text.toString().trim())
                hideKeyboard()
                editUrl.clearFocus()
                searchSuggestionsOverlay.visibility = View.GONE
                tabManager.getActiveTab()?.webView?.requestFocus()
                true
            } else {
                false
            }
        }

        btnClearUrl.setOnClickListener {
            editUrl.setText("")
            editUrl.requestFocus()
            showKeyboard()
            suggestionsListContainer.removeAllViews()
        }

        btnSearchTrigger.setOnClickListener {
            val text = editUrl.text.toString().trim()
            if (KazalecPravila.lupaUrediNaslov(urejanjePolja, text.isNotEmpty())) {
                // Polje ima naslov odprte strani: lupa ga odpre za urejanje (prej ga je samo ponovno naložila).
                editUrl.requestFocus()
                editUrl.selectAll()
                showKeyboard()
            } else if (text.isNotEmpty()) {
                performNavigation(text)
                hideKeyboard()
                editUrl.clearFocus()
                searchSuggestionsOverlay.visibility = View.GONE
                tabManager.getActiveTab()?.webView?.requestFocus()
            }
        }
    }

    private fun setupSearchSuggestions() {
        chrome.renderPortals()
    }

    internal fun closeSuggestionsAndFocusWeb() {
        hideKeyboard()
        editUrl.clearFocus()
        searchSuggestionsOverlay.visibility = View.GONE
        tabManager.getActiveTab()?.webView?.requestFocus()
    }

    private val suggestionHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var suggestionRunnable: Runnable? = null

    /** Ali je besedilo videti kot naslov strani in ne kot iskanje. */
    private fun jeNaslovStrani(besedilo: String): Boolean {
        val t = besedilo.trim().lowercase()
        if (t.isEmpty()) return false
        if (t.contains("://") || t.startsWith("file:") || t.startsWith("about:") ||
            t.startsWith("safeer:") || t.startsWith("data:") || t.startsWith("content:")
        ) {
            return true
        }
        if (t.contains(" ")) return false
        return t.contains(".") && !t.endsWith(".")
    }

    /** Zaporedna stevilka poizvedbe predlogov: pozen odgovor starejse poizvedbe ne povozi novejsih predlogov (pregled TV 242, E7). */
    private val predlogiZahtevek = java.util.concurrent.atomic.AtomicInteger()

    private fun fetchGoogleSuggestions(query: String) {
        val moj = predlogiZahtevek.incrementAndGet()
        val trimmed = query.trim()
        suggestionRunnable?.let { suggestionHandler.removeCallbacks(it) }
        // Naslovov strani ne posiljamo nikomur; predlogi so za iskanje, ne za brskanje.
        if (trimmed.length < 2) {
            runOnUiThread { suggestionsListContainer.removeAllViews() }
            return
        }
        val iskalnik = SmartOmnibox.iskalnik(this)
        val runTask = Runnable {
            Thread {
                val iz = try { predlogiZgodovine(trimmed) } catch (_: Exception) { emptyList() }
                if (moj != predlogiZahtevek.get()) return@Thread
                displaySuggestions(iz)
                val vir = iskalnik.predlogi
                if (vir == null || jeNaslovStrani(trimmed)) return@Thread
                try {
                    val encoded = URLEncoder.encode(trimmed, "UTF-8")
                    val url = java.net.URL(vir + encoded)
                    val conn = url.openConnection() as java.net.HttpURLConnection
                    try {
                    conn.connectTimeout = 1500
                    conn.readTimeout = 1500
                    conn.setRequestProperty("User-Agent", ChromiumEngineView.CHROME_ANDROID_USER_AGENT)
                    conn.setRequestProperty("Accept", "*/*")
                    conn.setRequestProperty("Accept-Language", "sl-SI,sl;q=0.9,en-US;q=0.8,en;q=0.7")
                    if (conn.responseCode == 200) {
                        val responseText = conn.inputStream.bufferedReader().use { it.readText() }
                        val jsonArr = org.json.JSONArray(responseText)
                        if (jsonArr.length() > 1) {
                            val suggestionsArr = jsonArr.getJSONArray(1)
                            val list = iz.toMutableList()
                            for (i in 0 until minOf(suggestionsArr.length(), 5)) {
                                list.add(Predlog("🔍", suggestionsArr.getString(i), suggestionsArr.getString(i)))
                            }
                            if (moj == predlogiZahtevek.get()) displaySuggestions(list)
                        }
                    }
                    } finally { conn.disconnect() }
                } catch (_: Exception) {}
            }.start()
        }
        suggestionRunnable = runTask
        suggestionHandler.postDelayed(runTask, 300)
    }

    /** Predlog v omniboxu: ikona, prikazano besedilo in kar se ob izbiri vnese. */
    private data class Predlog(val ikona: String, val besedilo: String, val vnos: String)

    /** Do 3 obiskane strani, katerih naslov ali ime vsebuje vtipkano (samo lokalno). */
    private fun predlogiZgodovine(q: String): List<Predlog> {
        val m = q.lowercase()
        return repository.getHistory(BrowserRepository.NAJVEC_ZGODOVINE)
            .filter { !it.url.startsWith("file:") && (it.url.lowercase().contains(m) || it.title.lowercase().contains(m)) }
            .distinctBy { it.url }.take(3)
            .map { Predlog("🕘", if (it.title.isNotBlank() && it.title != it.url) "${it.title} · ${Uri.parse(it.url).host ?: ""}" else it.url, it.url) }
    }

    private fun displaySuggestions(list: List<Predlog>) {
        runOnUiThread {
            suggestionsListContainer.removeAllViews()
            if (list.isEmpty()) return@runOnUiThread

            for (predlog in list) {
                val item = predlog.vnos
                val tv = TextView(this).apply {
                    text = context.getString(R.string.fmt_ikona_besedilo_2, predlog.ikona, predlog.besedilo)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(Color.parseColor("#F8FAFC"))
                    textSize = 14f
                    setBackgroundResource(R.drawable.bg_mobile_omnibox)
                    setPadding(28, 16, 28, 16)
                    isFocusable = true
                    // Na dotik bi prvi dotik predlog samo izbral; odpreti ga mora ze prvi.
                    isFocusableInTouchMode = !ChromiumEngineView.naDotik(context)
                    val lp = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    lp.setMargins(0, 4, 0, 4)
                    layoutParams = lp

                    setOnFocusChangeListener { _, hasFocus ->
                        if (hasFocus) {
                            setBackgroundResource(R.drawable.bg_tab_card_active)
                        } else {
                            setBackgroundResource(R.drawable.bg_mobile_omnibox)
                        }
                    }

                    setOnClickListener {
                        performNavigation(item)
                        closeSuggestionsAndFocusWeb()
                    }
                }
                suggestionsListContainer.addView(tv)
            }
        }
    }

    /** [iskalnik] = iskalnik, izbran samo za ta vnos (cip na domaci strani); sicer nastavljeni. */
    internal fun performNavigation(input: String, iskalnik: SmartOmnibox.Iskalnik? = null) {
        var cleanInput = input.trim()
        if (cleanInput.isEmpty()) return

        if (TvSite.isBrowserHome(cleanInput)) {
            cleanInput = cleanInput.substringAfter(".html", "").substringAfter('?', "").trim()
            if (cleanInput.isEmpty()) return
        }

        val isk = iskalnik ?: SmartOmnibox.iskalnik(this)
        val odlocitev = SmartOmnibox.razresi(this, cleanInput, isk) ?: return
        val gostitelj = odlocitev.preveri
        if (gostitelj == null || !imaOmrezje()) {
            odpriOdlocitev(cleanInput, odlocitev)
            return
        }
        // Vtipkana domena: kratko preverimo, da obstaja; tipkarska napaka (youtube.cmo) gre v iskanje.
        Thread {
            val obstaja = SmartOmnibox.obstaja(gostitelj)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                odpriOdlocitev(cleanInput, if (obstaja) odlocitev else SmartOmnibox.Odlocitev(SmartOmnibox.iskanje(this, cleanInput, isk), true))
            }
        }.start()
    }

    private fun imaOmrezje(): Boolean = try {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.activeNetwork != null
    } catch (_: Exception) { true }

    private fun odpriOdlocitev(vnos: String, odlocitev: SmartOmnibox.Odlocitev) {
        if (odlocitev.iskanje && SiteProfileResolver.fromUrl(activeUrl()).handleSearch(vnos, this)) return
        val activeTab = tabManager.getActiveTab()
        if (activeTab != null) {
            tabManager.naloziNaslov(activeTab, odlocitev.url)
        } else {
            tabManager.createTab(this, odlocitev.url, true)
        }
    }

    private fun setupTopButtons() {
        btnBack.setOnClickListener {
            onBackPressed()
        }

        btnHome.setOnClickListener {
            stopPageMedia("btnHome")
            tabManager.getActiveTab()?.webView?.loadUrl(SpletDomaca.naslov(this))
        }

        btnReload.setOnClickListener {
            val activeTab = tabManager.getActiveTab()
            activeTab?.webView?.reload()
        }

        btnFavorite.setOnClickListener {
            toggleBookmarkCurrentPage()
        }

        btnFavorite.setOnLongClickListener {
            showBookmarksDialog()
            true
        }

        btnPointerToggle.setOnClickListener {
            virtualPointerView.isPointerVisible = !virtualPointerView.isPointerVisible
            zapomniKazalec()
            Toast.makeText(
                this,
                if (virtualPointerView.isPointerVisible) UiText.get(R.string.ui_pointer_on) else UiText.get(R.string.ui_pointer_off),
                Toast.LENGTH_SHORT
            ).show()
        }

        btnAddTab.setOnClickListener {
            tabManager.createTab(this, SpletDomaca.naslov(this), true)
        }

        btnTabCount.setOnClickListener {
            toggleTabSwitcher()
        }

        btnMenu.setOnClickListener {
            showMobileMenu()
        }

        // Tab switcher buttons
        // Pregled lupine 5. 11. 2026: najprej se seznam zapre (vrne fokus strani), nato dejanje, fokus na aktivni zavihek.
        btnNewTabInSwitcher.setOnClickListener {
            zapriSeznamZavihkov()
            tabManager.createTab(this, SpletDomaca.naslov(this), true)
            fokusNaStran()
        }

        btnCloseTabsSwitcher.setOnClickListener {
            zapriSeznamZavihkov()
            fokusNaStran()
        }

        btnCloseAllTabs.setOnClickListener {
            zapriSeznamZavihkov()
            tabManager.closeAllTabs(this)
            fokusNaStran()
        }
    }

    internal fun toggleBookmarkCurrentPage() {
        val activeTab = tabManager.getActiveTab() ?: return
        val curUrl = activeTab.url
        if (curUrl.isEmpty() || curUrl == "about:blank" || curUrl.startsWith("file:///android_asset")) {
            Toast.makeText(this, UiText.get(R.string.ui_cannot_bookmark), Toast.LENGTH_SHORT).show()
            return
        }
        if (SpletDomaca.jeSafeerOs(this)) {
            val naslov = activeTab.webView?.title?.takeIf { it.isNotBlank() }
                ?: activeTab.title.ifBlank { android.net.Uri.parse(curUrl).host.orEmpty() }
            if (si.safeer.tv.os.SpletneAplikacije.jeDodana(this, curUrl)) {
                Toast.makeText(this, R.string.os_spletne_ze_dodana, Toast.LENGTH_SHORT).show()
            } else {
                si.safeer.tv.os.SpletneAplikacije.dodaj(this, curUrl, naslov)
                Toast.makeText(this, R.string.splet_portal_dodan, Toast.LENGTH_SHORT).show()
            }
            updateBookmarkButton(curUrl)
            return
        }
        val isBm = repository.isBookmarked(curUrl)
        if (isBm) {
            repository.removeBookmark(curUrl)
            updateBookmarkButton(curUrl)
            showTvOsd(UiText.get(R.string.ui_bookmarks), getString(R.string.toast_bookmark_removed))
            Toast.makeText(this, getString(R.string.toast_bookmark_removed), Toast.LENGTH_SHORT).show()
        } else {
            val title = activeTab.webView?.title?.takeIf { it.isNotBlank() } ?: activeTab.title.ifBlank { curUrl }
            repository.addBookmark(title, curUrl)
            updateBookmarkButton(curUrl)
            showTvOsd(UiText.get(R.string.ui_bookmarks), "⭐ $title")
            Toast.makeText(this, getString(R.string.toast_bookmark_added), Toast.LENGTH_SHORT).show()
        }
    }

    internal fun updateBookmarkButton(url: String) {
        if (!::btnFavorite.isInitialized) return
        if (SpletDomaca.jeSafeerOs(this)) {
            // Safeer OS: zvezdica je vektorska ikona v naslovni vrstici (brez emoji znakov).
            val dodana = url.isNotEmpty() && url != "about:blank" && !url.startsWith("file:///android_asset") &&
                si.safeer.tv.os.SpletneAplikacije.jeDodana(this, url)
            btnFavorite.text = ""
            btnFavorite.setCompoundDrawablesRelativeWithIntrinsicBounds(if (dodana) R.drawable.ic_m_star_filled else R.drawable.ic_m_star, 0, 0, 0)
            btnFavorite.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(
                Color.parseColor(if (dodana) "#FBBF24" else "#DCE7E3"))
            return
        }
        // TV: vektorska zvezdica (prazna / polna rumena), brez emoji znakov (skil safeer-ui-brez-sluzi).
        val zaznamek = !(url.isEmpty() || url == "about:blank" || url.startsWith("file:///android_asset")) &&
            (if (SpletDomaca.jeSafeerOs(this)) si.safeer.tv.os.SpletneAplikacije.jeDodana(this, url) else repository.isBookmarked(url))
        btnFavorite.text = ""
        btnFavorite.setCompoundDrawablesRelativeWithIntrinsicBounds(if (zaznamek) R.drawable.ic_m_star_filled else R.drawable.ic_m_star, 0, 0, 0)
        btnFavorite.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(
            Color.parseColor(if (zaznamek) "#FBBF24" else "#DCE7E3"))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchGestures() {
        val gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            private val SWIPE_THRESHOLD = 80
            private val SWIPE_VELOCITY_THRESHOLD = 80

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null) return false
                val diffX = e2.x - e1.x
                val diffY = e2.y - e1.y

                if (Math.abs(diffX) > Math.abs(diffY) &&
                    Math.abs(diffX) > SWIPE_THRESHOLD &&
                    Math.abs(velocityX) > SWIPE_VELOCITY_THRESHOLD
                ) {
                    if (diffX > 0) {
                        tabManager.switchToPrevTab()
                        Toast.makeText(this@MainActivity, UiText.get(R.string.ui_previous_tab), Toast.LENGTH_SHORT).show()
                    } else {
                        tabManager.switchToNextTab()
                        Toast.makeText(this@MainActivity, UiText.get(R.string.ui_next_tab), Toast.LENGTH_SHORT).show()
                    }
                    return true
                }
                return false
            }
        })

        omniboxContainer.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            false
        }
    }

    private fun toggleTabSwitcher() {
        if (tabSwitcherOverlay.visibility == View.VISIBLE) {
            zapriSeznamZavihkov()
        } else {
            renderTabsGrid()
            // Lastnik 4. 11. 2026 23:47: smerne tipke niso premaknile nicesar - fokus je skakal med GridView in vozliscem v
            // WebViewu pod seznamom. Stran pod seznamom fokusa ne dobi, dokler je seznam odprt; fokus na aktivni kartici.
            webViewContainer.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            try { activeWebView()?.clearFocus() } catch (_: Throwable) { }
            tabSwitcherOverlay.visibility = View.VISIBLE
            val vsi = tabManager.getAllTabs()
            val i = ZavihkiPravila.zacetnaKartica(vsi.indexOfFirst { it.id == tabManager.getActiveTab()?.id }, vsi.size)
            if (i < 0) btnNewTabInSwitcher.requestFocus()
            else tabsGridView.post { tabsGridView.requestFocus(); tabsGridView.setSelection(i) }
        }
    }

    /** Zapre seznam zavihkov in strani pod njim vrne fokus (glej toggleTabSwitcher). */
    private fun zapriSeznamZavihkov() {
        tabSwitcherOverlay.visibility = View.GONE
        webViewContainer.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    private fun renderTabsGrid() {
        val allTabs = tabManager.getAllTabs()
        val activeId = tabManager.getActiveTab()?.id

        tabsGridView.adapter = object : BaseAdapter() {
            override fun getCount(): Int = allTabs.size
            override fun getItem(position: Int): Any = allTabs[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val tab = allTabs[position]
                val view = convertView ?: LayoutInflater.from(this@MainActivity)
                    .inflate(R.layout.item_tab_card, parent, false)

                val tvTitle = view.findViewById<TextView>(R.id.tvTabTitle)
                val tvUrl = view.findViewById<TextView>(R.id.tvTabUrl)
                val tvActiveBadge = view.findViewById<TextView>(R.id.tvActiveBadge)
                val btnClose = view.findViewById<TextView>(R.id.btnTabClose)
                val cardRoot = view.findViewById<RelativeLayout>(R.id.tabCardRoot)

                val domaca = TvSite.isBrowserHome(tab.url)
                tvTitle.text = if (domaca) getString(R.string.splet_nov_zavihek)
                    else tab.title.ifEmpty { UiText.get(R.string.ui_tab_number , position + 1) }
                // Notranji naslov zacetne strani (file:///android_asset/...) uporabniku ne pove nicesar.
                tvUrl.text = if (domaca) "" else tab.url
                
                val isActive = (tab.id == activeId)
                cardRoot.setBackgroundResource(if (isActive) R.drawable.bg_tab_card_active else R.drawable.bg_tab_card)
                tvActiveBadge.visibility = if (isActive) View.VISIBLE else View.GONE

                view.setOnClickListener { izberiZavihekIzSeznama(tab.id) }

                btnClose.setOnClickListener { zapriZavihekIzSeznama(tab.id, position) }

                return view
            }
        }
        // Pregled lupine 5. 11. 2026: z daljincem ima fokus GridView, ne kartica - brez teh poslusalcev OK ni naredil
        // nicesar, krizec na kartici pa ni fokusabilen. OK preklopi, dolg OK zapre zavihek (isto kot krizec).
        tabsGridView.setOnItemClickListener { _, _, pozicija, _ -> allTabs.getOrNull(pozicija)?.let { izberiZavihekIzSeznama(it.id) } }
        tabsGridView.setOnItemLongClickListener { _, _, pozicija, _ ->
            allTabs.getOrNull(pozicija)?.let { zapriZavihekIzSeznama(it.id, pozicija) }
            true
        }
    }

    /** Pregled lupine 5. 11. 2026: najprej zapri seznam (vrne fokus strani pod njim), nato preklopi in fokus na stran. */
    private fun izberiZavihekIzSeznama(id: String) {
        zapriSeznamZavihkov()
        tabManager.switchTab(id)
        fokusNaStran()
    }

    /** Zapre zavihek s seznama; fokus ostane na seznamu, na kartici na istem mestu (ali zadnji). */
    private fun zapriZavihekIzSeznama(id: String, pozicija: Int) {
        tabManager.closeTab(this, id)
        renderTabsGrid()
        val i = pozicija.coerceAtMost(tabManager.count - 1).coerceAtLeast(0)
        tabsGridView.post { tabsGridView.requestFocus(); tabsGridView.setSelection(i) }
    }

    /** Fokus na aktivni zavihek, ko se je postavitev uredila. */
    private fun fokusNaStran() {
        webViewContainer.post { if (!isFinishing) activeWebView()?.requestFocus() }
    }

    // ------------------------------------------------------------------
    // Safeer Link — stanje, seznanitev in sinhronizacija na televizorju
    // ------------------------------------------------------------------

    private var linkOkno: Dialog? = null

    // ---- Safeer Link: koda za seznanitev, ko stran Linka ni odprta ----
    private var kodaOkno: android.app.AlertDialog? = null

    /**
     * Druga naprava se zeli povezati na Hub tega televizorja: kodo pokazemo takoj, cez karkoli
     * gleda uporabnik. Ce je odprta stran Safeer Linka, kodo pokaze ona.
     */
    private fun pokaziKodoZaSeznanitev() {
        try {
            if (linkOkno != null) {
                kodaOkno?.let { if (it.isShowing) it.dismiss() }
                kodaOkno = null
                return
            }
            val p = si.safeer.tv.cast.HubKrmilnik.cakajocePrijave().lastOrNull()
            if (p == null) {
                kodaOkno?.let { if (it.isShowing) it.dismiss() }
                kodaOkno = null
                return
            }
            val koda = p.pin.map { it.toString() }.joinToString(" ")
            val navodilo = UiText.get(R.string.ui_link_pair_code_body).replace("%1\$s", p.ime)
            val obstojece = kodaOkno
            if (obstojece != null && obstojece.isShowing && obstojece.window?.decorView?.tag == p.pairId) return
            obstojece?.let { if (it.isShowing) it.dismiss() }

            val vsebina = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(64, 32, 64, 16)
                addView(android.widget.TextView(this@MainActivity).apply {
                    text = navodilo
                    textSize = 20f
                })
                addView(android.widget.TextView(this@MainActivity).apply {
                    text = koda
                    textSize = 44f
                    setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
                    gravity = android.view.Gravity.CENTER
                    setPadding(0, 32, 0, 16)
                })
            }
            val okno = android.app.AlertDialog.Builder(this)
                .setTitle(UiText.get(R.string.ui_link_pair_code_title))
                .setView(vsebina)
                .setNegativeButton(UiText.get(R.string.ui_link_pair_reject)) { _, _ ->
                    try { si.safeer.tv.cast.HubKrmilnik.zavrniPrijavo(p.pairId) } catch (_: Exception) { }
                }
                .setPositiveButton(getString(android.R.string.ok), null)
                .create()
            okno.setOnDismissListener { if (kodaOkno === okno) kodaOkno = null }
            kodaOkno = okno
            okno.show()
            try { okno.window?.decorView?.tag = p.pairId } catch (_: Exception) { }
            try { okno.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.requestFocus() } catch (_: Exception) { }
        } catch (e: Exception) {
            android.util.Log.w("SafeerLink", "Kode za seznanitev ni bilo mogoce pokazati: " + e.message)
        }
    }

    /** Odpre naslov tako, kot ga odpira brskalnik sam: v dejavnem zavihku, sicer v novem. */
    private fun odpriVZavihku(naslov: String) {
        val activeTab = tabManager.getActiveTab()
        if (activeTab != null) {
            tabManager.naloziNaslov(activeTab, naslov)
        } else {
            tabManager.createTab(this, naslov, true)
        }
    }

    /**
     * Sistemsko vprasanje za zajem zaslona (MediaProjection); odgovor pride v onActivityResult.
     * Od Androida 14 vprasamo samo za cel zaslon: eno vprasanje, brez izbire med aplikacijami.
     */
    private fun zahtevajZajemZaslona(cilj: String, ime: String) {
        linkZaslonCilj = cilj
        linkZaslonIme = ime
        try {
            val upravitelj = getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
            val namera = try {
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    val razredNastavitve = Class.forName("android.media.projection.MediaProjectionConfig")
                    val nastavitev = razredNastavitve.getMethod("createConfigForDefaultDisplay").invoke(null)
                    upravitelj.javaClass.getMethod("createScreenCaptureIntent", razredNastavitve)
                        .invoke(upravitelj, nastavitev) as android.content.Intent
                } else upravitelj.createScreenCaptureIntent()
            } catch (_: Throwable) {
                upravitelj.createScreenCaptureIntent()
            }
            @Suppress("DEPRECATION")
            startActivityForResult(namera, ZAHTEVA_ZAJEM_ZASLONA)
        } catch (e: Exception) {
            linkZaslonCilj = ""
            linkZaslonIme = ""
            linkMost?.zajemZavrnjen(cilj)
        }
    }

    @Deprecated("Activity.onActivityResult - dejavnost ni ComponentActivity")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == ZAHTEVA_GLAS) {
            si.safeer.tv.os.GlasVnos.izid(this, resultCode, data) { performNavigation(si.safeer.tv.os.GlasPravila.zaNavigacijo(it)) }
            return
        }
        if (requestCode == ZAHTEVA_IZBIRA_DATOTEK) {
            // Izbirnik, ki se zapre sam (nadomestek), ni preklic: naslednji po vrsti (IzbirnikDatotekTv.poOdgovoru).
            when (IzbirnikDatotekTv.poOdgovoru(this, ZAHTEVA_IZBIRA_DATOTEK, resultCode, izbiraTipi, izbiraVec)) {
                IzbirnikDatotekTv.PoOdgovoru.NOV_IZBIRNIK -> return
                IzbirnikDatotekTv.PoOdgovoru.LASTEN -> {
                    if (!si.safeer.tv.os.KrajevneDatoteke.imamoDovoljenje(this)) {
                        try { requestPermissions(si.safeer.tv.os.KrajevneDatoteke.dovoljenja(), ZAHTEVA_DOVOLJENJE_IZBIRA); return }
                        catch (_: Exception) { }
                    }
                    odpriLastenIzbirnik()
                    return
                }
                IzbirnikDatotekTv.PoOdgovoru.KONEC -> { }
            }
            // Strani gre samo, kar je vrnil sistemski izbirnik (content:// tuje avtoritete), nikoli nas ponudnik.
            val surovi = mutableListOf<String?>()
            if (resultCode == android.app.Activity.RESULT_OK && data != null) {
                data.clipData?.let { c -> for (i in 0 until c.itemCount) surovi += c.getItemAt(i).uri?.toString() }
                surovi += data.data?.toString()
            }
            val sprejeti = IzbiraDatotek.sprejmi(surovi, IzbiraDatotek.LASTNA_DRUZINA, izbiraVec).map { android.net.Uri.parse(it) }
            koncajIzbiroDatotek(if (sprejeti.isEmpty()) null else sprejeti.toTypedArray())
            return
        }
        if (requestCode != ZAHTEVA_ZAJEM_ZASLONA) return
        val cilj = linkZaslonCilj
        val ime = linkZaslonIme
        linkZaslonCilj = ""
        linkZaslonIme = ""
        if (resultCode == android.app.Activity.RESULT_OK && data != null && cilj.isNotBlank()) {
            val most = linkMost
            if (most != null) most.zajemDovoljen(resultCode, data, cilj, ime)
            else si.safeer.tv.link.LinkMost.zazeniDeljenje(this, resultCode, data, cilj, ime)
        } else if (cilj.isNotBlank()) {
            linkMost?.zajemZavrnjen(cilj)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Lasten izbirnik datotek: z dovoljenjem ali brez (takrat samo nase datoteke) - stran vedno dobi odgovor.
        if (requestCode == ZAHTEVA_DOVOLJENJE_IZBIRA) { odpriLastenIzbirnik(); return }
        // Stran Linka je vprasala za dovoljenje za medije; naj se izrise s pravim stanjem.
        linkMost?.naDovoljenje(requestCode)
    }

    /**
     * Odpre Safeer Link v svojem pogledu.
     *
     * Pogled je locen od zavihkov in nalozi samo stran iz aplikacije, zato njegov most
     * ni dosegljiv nobeni spletni strani. Ta pogled tudi ne sme nikamor navigirati.
     */
    // JavaScript potrebuje sama stran Safeer Linka iz aplikacije; pogled ne nalozi nicesar drugega.
    @Suppress("SetJavaScriptEnabled")
    private fun odpriSafeerLink() {
        // Safeer Link vodi Safeer OS (Safeer Browser TV je predhodnik): stran Linka je tam.
        if (!si.safeer.tv.os.Sosed.vodimLink(this)) {
            try {
                startActivity(android.content.Intent().setComponent(android.content.ComponentName(si.safeer.tv.os.Sosed.OS,
                    "si.safeer.tv.os.DomovActivity")).putExtra("os_vrni", "naprave")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Throwable) { }
        }
        try {
            val pogled = android.webkit.WebView(this)
            si.safeer.tv.os.LahkiWebViewPool.prijavi(pogled)       // naloga 64
            pogled.settings.javaScriptEnabled = true
            pogled.settings.domStorageEnabled = true
            pogled.settings.allowFileAccess = false
            pogled.settings.allowContentAccess = false
            pogled.settings.setSupportMultipleWindows(false)
            pogled.settings.javaScriptCanOpenWindowsAutomatically = false
            pogled.setBackgroundColor(android.graphics.Color.parseColor("#0b1017"))
            // Na televizorju mora fokus prevzeti stran, sicer daljinec nima kam.
            pogled.isFocusable = true
            pogled.isFocusableInTouchMode = true

            val okno = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val izOs = linkIzOs
            linkIzOs = false
            linkOdprlZavihek = false
            if (izOs) {
                // Odprl ga je Safeer OS: stran lezi na ozadju Safeer OS in je videti kot del sistema,
                // ne kot okno brskalnika. Lastne fotografije Safeer OS brskalnik ne vidi (je v drugi
                // aplikaciji), zato takrat vzamemo privzeto ozadje.
                pogled.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                val izbira = if (izSafeerOs == packageName) si.safeer.tv.os.Ozadje.izbrana(this)
                    else si.safeer.tv.os.Ozadje.VSE.firstOrNull {
                        it.oznaka == linkOsOzadje && it.oznaka != si.safeer.tv.os.Ozadje.LASTNA
                    } ?: si.safeer.tv.os.Ozadje.VSE[0]
                val podlaga = android.widget.FrameLayout(this)
                podlaga.background = si.safeer.tv.os.Ozadje.sestavi(this, izbira, linkOsZatemnitev)
                podlaga.addView(pogled, android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                okno.setContentView(podlaga)
            } else {
                okno.setContentView(pogled)
            }

            // Naslov strani preberemo tu, na glavni niti: most ga bo vprasal z druge,
            // kjer WebView svojih metod ne da brati.
            val zavihek = tabManager.getActiveTab()
            // Odprt PDF ima notranji naslov pregledovalnika; drugim napravam posljemo izvornega.
            val naslovStrani = PdfPregledovalnik.javniNaslov(zavihek?.webView?.url ?: zavihek?.url ?: "")
            val imeStrani = zavihek?.webView?.title

            val most = si.safeer.tv.link.LinkMost(
                this,
                pogled,
                { Pair(naslovStrani, imeStrani) },
                { okno.dismiss() },
                { naslov -> linkOdprlZavihek = true; odpriVZavihku(naslov) },
                { cilj, ime -> zahtevajZajemZaslona(cilj, ime) }
            )
            linkMost = most
            pogled.addJavascriptInterface(most, "SafeerLink")

            // onRenderProcessGone je spodaj; Lint ga v anonimnem razredu Kotlina ne najde.
            pogled.webViewClient = @Suppress("MissingOnRenderProcessGone") object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: android.webkit.WebView?,
                    request: android.webkit.WebResourceRequest?
                ): Boolean {
                    val naslov = request?.url?.toString() ?: return true
                    if (naslov.startsWith("file:///android_asset/link/")) return false
                    okno.dismiss()
                    if (naslov.startsWith("http://") || naslov.startsWith("https://")) {
                        linkOdprlZavihek = true
                        odpriVZavihku(naslov)
                    }
                    return true
                }

                override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.requestFocus()
                }

                // Ce sistem ubije izrisovalnik (malo pomnilnika) in tu vrnemo false, Android zapre
                // ves brskalnik. Zapremo samo okno Safeer Link; pogled unici poslusalec ob zaprtju.
                override fun onRenderProcessGone(
                    view: android.webkit.WebView?,
                    detail: android.webkit.RenderProcessGoneDetail?
                ): Boolean {
                    android.util.Log.w("SafeerLink", "Izrisovalnik okna Safeer Link je koncal; zapiram okno.")
                    webViewContainer.post { try { okno.dismiss() } catch (_: Exception) {} }
                    return true
                }
            }

            okno.setOnDismissListener {
                try { most.pospravi() } catch (_: Exception) {}
                si.safeer.tv.os.LahkiWebViewPool.odjavi(pogled)
                try { pogled.destroy() } catch (_: Exception) {}
                linkOkno = null
                if (izOs && !linkOdprlZavihek) vrniVOsPoLinku()
            }

            pogled.loadUrl("file:///android_asset/link/index.html" + if (izOs) "?os=1" else "")
            linkOkno = okno
            okno.show()
        } catch (e: Exception) {
            Toast.makeText(this, UiText.get(R.string.ui_link_open_failed), Toast.LENGTH_SHORT).show()
            android.util.Log.w("SafeerLink", "Zaslon se ni odprl: " + e.message)
        }
    }

    private fun showMobileMenu() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_mobile_menu)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.setGravity(Gravity.BOTTOM)

        val activeTab = tabManager.getActiveTab()
        val wv = activeTab?.webView

        val menuBtnBack = dialog.findViewById<ImageButton>(R.id.menuBtnBack)
        val menuBtnForward = dialog.findViewById<ImageButton>(R.id.menuBtnForward)
        val menuBtnReload = dialog.findViewById<ImageButton>(R.id.menuBtnReload)
        val menuBtnStar = dialog.findViewById<ImageButton>(R.id.menuBtnStar)

        menuBtnBack.setOnClickListener {
            if (wv?.canGoBack() == true) wv.goBack()
            dialog.dismiss()
        }

        menuBtnForward.setOnClickListener {
            if (wv?.canGoForward() == true) wv.goForward()
            dialog.dismiss()
        }

        menuBtnReload.setOnClickListener {
            wv?.reload()
            dialog.dismiss()
        }

        val curUrl = activeTab?.url ?: ""
        val isBm = repository.isBookmarked(curUrl)
        menuBtnStar.setImageResource(if (isBm) R.drawable.ic_m_star_filled else R.drawable.ic_m_star)
        menuBtnStar.setOnClickListener {
            if (isBm) {
                repository.removeBookmark(curUrl)
                updateBookmarkButton(curUrl)
                Toast.makeText(this, getString(R.string.toast_bookmark_removed), Toast.LENGTH_SHORT).show()
            } else {
                repository.addBookmark(wv?.title ?: UiText.get(R.string.ui_bookmark), curUrl)
                updateBookmarkButton(curUrl)
                Toast.makeText(this, getString(R.string.toast_bookmark_added), Toast.LENGTH_SHORT).show()
            }
            dialog.dismiss()
        }

        dialog.findViewById<LinearLayout>(R.id.rowMenuNewTab).setOnClickListener {
            tabManager.createTab(this, SpletDomaca.naslov(this), true)
            dialog.dismiss()
            editUrl.requestFocus()
            showKeyboard()
        }

        dialog.findViewById<LinearLayout>(R.id.rowMenuSafeerLink).setOnClickListener {
            dialog.dismiss()
            odpriSafeerLink()
        }

        // ⭐ Trenutna stran med aplikacije Safeer OS: na domacem zaslonu dobi svojo plosccico z
        // imenom in ikono iz manifesta, odpre pa se cez ves zaslon, brez vrstice brskalnika.
        val rowDodajAplikacijo = dialog.findViewById<LinearLayout>(R.id.rowMenuDodajAplikacijo)
        val txtDodajAplikacijo = dialog.findViewById<android.widget.TextView>(R.id.txtMenuDodajAplikacijo)
        val naslovZaAplikacijo = activeUrl()
        val zeDodana = naslovZaAplikacijo.isNotBlank() && si.safeer.tv.os.SpletneAplikacije.jeDodana(this, naslovZaAplikacijo)
        if (zeDodana) txtDodajAplikacijo.text = UiText.get(R.string.fmt_ikona_besedilo, UiText.get(R.string.menu_dodaj_aplikacijo), "✓")
        rowDodajAplikacijo.setOnClickListener {
            dialog.dismiss()
            dodajTrenutnoStranMedAplikacije()
        }

        dialog.findViewById<LinearLayout>(R.id.rowMenuBookmarks).setOnClickListener {
            dialog.dismiss()
            showBookmarksDialog()
        }

        dialog.findViewById<LinearLayout>(R.id.rowMenuDownloads).setOnClickListener {
            dialog.dismiss()
            showDownloadsDialog()
        }

        dialog.findViewById<LinearLayout>(R.id.rowMenuHistory).setOnClickListener {
            dialog.dismiss()
            showHistoryDialog()
        }

        val cbDesktop = dialog.findViewById<CheckBox>(R.id.cbDesktopSite)
        cbDesktop.isChecked = activeTab?.isDesktop ?: false
        dialog.findViewById<LinearLayout>(R.id.rowMenuDesktopSite).setOnClickListener {
            val nextState = !cbDesktop.isChecked
            cbDesktop.isChecked = nextState
            activeTab?.isDesktop = nextState
            wv?.isDesktopMode = nextState
            wv?.reload()
            dialog.dismiss()
        }

        // Stanje scita: zeleno, s stevilom groženj, ki jih je ta zagon ze ustavil.
        val ustavljenih = ThreatBlockEngine.totalBlockedThreats.get()
        dialog.findViewById<TextView>(R.id.tvThreatCountBadge).text =
            if (ustavljenih > 0) UiText.get(R.string.ui_shield_active_count, ustavljenih) else UiText.get(R.string.ui_shield_active)
        // Threat Shield Status Dialog
        dialog.findViewById<LinearLayout>(R.id.rowMenuThreatStats).setOnClickListener {
            dialog.dismiss()
            showThreatStatsDialog()
        }

        val cbAdBlock = dialog.findViewById<CheckBox>(R.id.cbAdBlock)
        cbAdBlock.isChecked = AdBlockEngine.isEnabled
        dialog.findViewById<LinearLayout>(R.id.rowMenuAdBlock).setOnClickListener {
            AdBlockEngine.isEnabled = !AdBlockEngine.isEnabled
            AdBlockNastavitve.shrani(this, AdBlockEngine.isEnabled)
            cbAdBlock.isChecked = AdBlockEngine.isEnabled
            Toast.makeText(
                this,
                if (AdBlockEngine.isEnabled) UiText.get(R.string.ui_adblock_on) else UiText.get(R.string.ui_adblock_off),
                Toast.LENGTH_SHORT
            ).show()
            wv?.reload()
            dialog.dismiss()
        }

        // Ozadje domacega zaslona televizorja. Philips te nastavitve nima nikjer v sistemu,
        // zato jo ponudimo tu - in jo znamo tudi vrniti, kakrsna je bila.
        val txtJezik = dialog.findViewById<android.widget.TextView>(R.id.txtJezik)
        txtJezik.text = JezikVmesnika.imeIzbire(this)
        dialog.findViewById<LinearLayout>(R.id.rowMenuJezik).setOnClickListener {
            val oznake = listOf(JezikVmesnika.SAMODEJNO) + JezikVmesnika.JEZIKI.map { it.first }
            val imena = (listOf(UiText.get(R.string.ui_lang_auto).ifBlank { "Automatic" }) +
                JezikVmesnika.JEZIKI.map { it.second }).toTypedArray()
            val trenutni = oznake.indexOf(JezikVmesnika.izbrani(this))
            android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_language))
                .setSingleChoiceItems(imena, trenutni) { d, izbrano ->
                    d.dismiss()
                    dialog.dismiss()
                    if (oznake[izbrano] != JezikVmesnika.izbrani(this)) {
                        JezikVmesnika.nastavi(this, oznake[izbrano])
                        recreate()
                    }
                }
                .show()
        }

        val cbTvOzadje = dialog.findViewById<CheckBox>(R.id.cbTvOzadje)
        cbTvOzadje.isChecked = TvOzadje.jeCrno(this)
        // Ozadje domacega zaslona televizorja: na telefonu in tablici te vrstice ni.
        dialog.findViewById<LinearLayout>(R.id.rowMenuTvOzadje).visibility =
            if (si.safeer.tv.os.Sosed.jeTelevizor(this)) View.VISIBLE else View.GONE
        dialog.findViewById<LinearLayout>(R.id.rowMenuTvOzadje).setOnClickListener {
            if (!TvOzadje.podprto(this)) {
                Toast.makeText(this, UiText.get(R.string.ui_tv_wallpaper_failed), Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val crno = !TvOzadje.jeCrno(this)
            val uspelo = if (crno) TvOzadje.vklopiCrno(this) else TvOzadje.povrni(this)
            cbTvOzadje.isChecked = TvOzadje.jeCrno(this)
            val sporocilo = when {
                !uspelo -> UiText.get(R.string.ui_tv_wallpaper_failed)
                crno -> UiText.get(R.string.ui_tv_wallpaper_black)
                else -> UiText.get(R.string.ui_tv_wallpaper_restored)
            }
            Toast.makeText(this, sporocilo, Toast.LENGTH_LONG).show()
            dialog.dismiss()
        }

        val cbSponsorBlock = dialog.findViewById<CheckBox>(R.id.cbSponsorBlock)
        cbSponsorBlock.isChecked = SponsorBlockSettings.isEnabled(this)
        dialog.findViewById<LinearLayout>(R.id.rowMenuSponsorBlock).setOnClickListener {
            val enabled = !SponsorBlockSettings.isEnabled(this)
            SponsorBlockSettings.setEnabled(this, enabled)
            cbSponsorBlock.isChecked = enabled
            Toast.makeText(
                this,
                if (enabled) UiText.get(R.string.ui_sponsorblock_on) else UiText.get(R.string.ui_sponsorblock_off),
                Toast.LENGTH_SHORT
            ).show()
            wv?.reload()
            dialog.dismiss()
        }

        // 🚫 Preprecevanje pojavnih oken. Privzeto vklopljeno; en klik na predvajalnik naj
        // predvaja film, ne odpira zavihka z oglasom.
        val cbPopupBlock = dialog.findViewById<CheckBox>(R.id.cbPopupBlock)
        cbPopupBlock.isChecked = PojavnaOknaNastavitve.jeVklopljeno(this)
        dialog.findViewById<LinearLayout>(R.id.rowMenuPopupBlock).setOnClickListener {
            val vklopljeno = !PojavnaOknaNastavitve.jeVklopljeno(this)
            PojavnaOknaNastavitve.nastavi(this, vklopljeno)
            cbPopupBlock.isChecked = vklopljeno
            Toast.makeText(
                this,
                if (vklopljeno) UiText.get(R.string.ui_popup_block_on) else UiText.get(R.string.ui_popup_block_off),
                Toast.LENGTH_SHORT
            ).show()
            wv?.reload()
            dialog.dismiss()
        }

        // Hitrost kazalca (K12, lastnik 15. 11. 2026): tri stopnje 2200 / 3300 / 4400 px/s, klik jih zakroži; izbira se zapomni in velja takoj.
        // Vrstica je samo na televizorju - drugje navideznega kazalca ni (brez gumba, ki nic ne naredi).
        val rowKazalecHitrost = dialog.findViewById<LinearLayout>(R.id.rowMenuKazalecHitrost)
        val txtKazalecHitrost = dialog.findViewById<android.widget.TextView>(R.id.txtKazalecHitrost)
        rowKazalecHitrost.visibility = if (si.safeer.tv.os.Naprava.jeTelevizor(this)) View.VISIBLE else View.GONE
        fun imeHitrosti(stopnja: Int) = getString(when (stopnja) {
            0 -> R.string.kazalec_hitrost_pocasi
            2 -> R.string.kazalec_hitrost_hitro
            else -> R.string.kazalec_hitrost_srednje
        })
        txtKazalecHitrost.text = imeHitrosti(KazalecNastavitve.hitrostStopnja(this))
        rowKazalecHitrost.setOnClickListener {
            val naslednja = KazalecGibanje.naslednjaStopnja(KazalecNastavitve.hitrostStopnja(this))
            KazalecNastavitve.nastaviHitrost(this, naslednja)
            virtualPointerView.gibNastavitve = KazalecGibanje.hitrost(naslednja)
            txtKazalecHitrost.text = imeHitrosti(naslednja)
        }

        // Velikost besedila (C2, 2.1.242): stran je na TV v sirini 1280 (odlocitev 9. 11. 2026), besedilo ~75 %. Tri stopnje 100 / 125 / 150 %,
        // klik jih zakrozi; izbira se zapomni, stran se osvezi (textZoom se nastavi ob zacetku nalaganja). Vrstica samo na televizorju.
        val rowBesedilo = dialog.findViewById<LinearLayout>(R.id.rowMenuBesediloVelikost)
        val txtBesedilo = dialog.findViewById<android.widget.TextView>(R.id.txtBesediloVelikost)
        rowBesedilo.visibility = if (si.safeer.tv.os.Naprava.jeTelevizor(this)) View.VISIBLE else View.GONE
        fun imeVelikosti(stopnja: Int) = getString(when (stopnja) {
            1 -> R.string.besedilo_velikost_1
            2 -> R.string.besedilo_velikost_2
            else -> R.string.besedilo_velikost_0
        })
        txtBesedilo.text = imeVelikosti(BesediloNastavitve.stopnja(this))
        rowBesedilo.setOnClickListener {
            val naslednja = BesediloVelikostPravila.naslednjaStopnja(BesediloNastavitve.stopnja(this))
            BesediloNastavitve.nastavi(this, naslednja)
            txtBesedilo.text = imeVelikosti(naslednja)
            wv?.reload()
        }

        // 🛡 Safeer Scit: filter DNS za ves televizor (vse aplikacije). Vklop odpre sistemsko okno z dovoljenjem (prvic).
        // Lastnik 4. 11. 2026: Scit je na napravi en sam. Kadar ga vodi Safeer OS (TV z namescenim Safeer OS), kljukica
        // kaze NJEGOVO stanje (ScitSorodnikStoritev, dovoljenje LINK istega podpisa) in klik ga krmili tam - brez
        // drugega VPN-ja v brskalniku in brez skoka na domaci zaslon (prej: brskalnik je izginil, videti kot sesutje).
        val cbScit = dialog.findViewById<CheckBox>(R.id.cbScit)
        val txtScit = dialog.findViewById<android.widget.TextView>(R.id.txtMenuScit)
        val scitVodimo = si.safeer.tv.os.Sosed.vodimLink(this)
        var scitSosed: Boolean? = null
        fun narisiScit(vklopljen: Boolean, blokiranih: Long?) {
            cbScit.isChecked = vklopljen
            txtScit.text = if (vklopljen && blokiranih != null)
                UiText.get(R.string.menu_scit) + " · " + UiText.get(R.string.scit_blokiranih_danes, blokiranih)
            else UiText.get(R.string.menu_scit)
        }
        fun izOdgovora(b: android.os.Bundle?) {
            scitSosed = b?.takeIf { it.containsKey("vklopljen") }?.getBoolean("vklopljen")
            narisiScit(si.safeer.tv.scit.ScitPregled.kljukica(false, false, scitSosed), b?.getLong("blokiranih"))
        }
        if (scitVodimo) {
            val v = si.safeer.tv.scit.Scit.jeVklopljen(this)
            narisiScit(v, si.safeer.tv.scit.Scit.statistika(this).blokiranih)
        } else {
            narisiScit(false, null)
            si.safeer.tv.os.Sosed.poslji(this, si.safeer.tv.os.Sosed.OS, si.safeer.tv.scit.ScitSorodnikStoritev.DEJANJE,
                si.safeer.tv.scit.ScitSorodnikStoritev.STANJE, si.safeer.tv.scit.ScitSorodnikStoritev.ODGOVOR, potekMs = 4000) { b ->
                if (dialog.isShowing) izOdgovora(b)
            }
        }
        fun zaslonScitaOs(vklop: Boolean) {
            try {
                val namera = Intent().setComponent(android.content.ComponentName(si.safeer.tv.os.Sosed.OS, "si.safeer.tv.scit.ScitActivity"))
                if (!vklop) namera.putExtra(si.safeer.tv.scit.ScitActivity.EXTRA_POKAZI, true)
                startActivity(namera)
                dialog.dismiss()
            } catch (_: Throwable) { Toast.makeText(this, getString(R.string.scit_napaka_dovoljenje), Toast.LENGTH_LONG).show() }
        }
        dialog.findViewById<LinearLayout>(R.id.rowMenuScit).setOnClickListener {
            when (si.safeer.tv.scit.ScitPregled.klik(scitVodimo, scitSosed)) {
                si.safeer.tv.scit.ScitPregled.Klik.ZASLON_SOSEDA -> { zaslonScitaOs(false); return@setOnClickListener }
                si.safeer.tv.scit.ScitPregled.Klik.PREK_SOSEDA_VKLOPI, si.safeer.tv.scit.ScitPregled.Klik.PREK_SOSEDA_IZKLOPI -> {
                    val vklopi = scitSosed != true
                    si.safeer.tv.os.Sosed.poslji(this, si.safeer.tv.os.Sosed.OS, si.safeer.tv.scit.ScitSorodnikStoritev.DEJANJE,
                        if (vklopi) si.safeer.tv.scit.ScitSorodnikStoritev.VKLOPI else si.safeer.tv.scit.ScitSorodnikStoritev.IZKLOPI,
                        si.safeer.tv.scit.ScitSorodnikStoritev.ODGOVOR, potekMs = 6000) { b ->
                        // Prvi vklop v Safeer OS potrebuje sistemsko okno: odpre ga Safeer OS (njegov zaslon Scita).
                        if (b?.getBoolean("potrebuje_okno") == true) { zaslonScitaOs(true); return@poslji }
                        if (dialog.isShowing) izOdgovora(b)
                        // CodeRabbit 4. 11. 2026: odgovor pride do 6 s po kliku - zaprt meni ne odpre zaslona sam od sebe.
                        if (b == null) { if (dialog.isShowing) zaslonScitaOs(false) }
                        else Toast.makeText(this, getString(if (b.getBoolean("vklopljen")) R.string.scit_vklopljen else R.string.scit_izklopljen), Toast.LENGTH_SHORT).show()
                    }
                    return@setOnClickListener
                }
                si.safeer.tv.scit.ScitPregled.Klik.LOKALNO -> { }
            }
            val zeVklopljen = si.safeer.tv.scit.Scit.jeVklopljen(this)
            // Izklop ne potrebuje sistemskega dovoljenja, vklop pa samo ob prvi vzpostavitvi VPN-ja -
            // v obeh primerih, ko sistemsko okno ni potrebno, preklopimo takoj v mestu, da checkbox in
            // dejansko stanje soglasata in nas ne vrze iz brskalnika (prejsnja napaka: vedno je odprlo
            // ScitActivity, cetudi dovoljenje ni bilo potrebno).
            if (zeVklopljen || si.safeer.tv.scit.Scit.dovoljenjeNamera(this) == null) {
                val zdajVklopljen: Boolean
                val sporociloId: Int
                if (zeVklopljen) {
                    si.safeer.tv.scit.Scit.izklopi(this)
                    zdajVklopljen = false
                    sporociloId = R.string.scit_izklopljen
                } else {
                    val ok = si.safeer.tv.scit.Scit.vklopi(this)
                    zdajVklopljen = ok
                    sporociloId = if (ok) R.string.scit_vklopljen else R.string.scit_napaka_dovoljenje
                }
                narisiScit(zdajVklopljen, si.safeer.tv.scit.Scit.statistika(this).blokiranih)
                Toast.makeText(this, getString(sporociloId), Toast.LENGTH_SHORT).show()
            } else {
                val namera = Intent(this, si.safeer.tv.scit.ScitActivity::class.java)
                try { startActivity(namera) } catch (_: Throwable) { }
                dialog.dismiss()
            }
        }

        // 📁 Kam se shranjujejo prenesene datoteke (velja tudi za datoteke prek Safeer Linka).
        val txtPrenosiMapa = dialog.findViewById<android.widget.TextView>(R.id.txtPrenosiMapa)
        txtPrenosiMapa.text = PrenosiMapa.opis(this)
        dialog.findViewById<LinearLayout>(R.id.rowMenuPrenosiMapa).setOnClickListener {
            val oznake = PrenosiMapa.VSE
            val imena = arrayOf(
                UiText.get(R.string.ui_dir_downloads),
                UiText.get(R.string.ui_dir_documents),
                UiText.get(R.string.ui_dir_pictures),
                UiText.get(R.string.ui_dir_music),
                UiText.get(R.string.ui_dir_movies)
            )
            val trenutni = oznake.indexOf(PrenosiMapa.izbranaMapa(this))
            android.app.AlertDialog.Builder(this)
                .setTitle(UiText.get(R.string.ui_download_dir_title))
                .setSingleChoiceItems(imena, trenutni) { d, izbrano ->
                    d.dismiss()
                    dialog.dismiss()
                    PrenosiMapa.nastaviMapo(this, oznake[izbrano])
                    Toast.makeText(
                        this,
                        UiText.get(R.string.ui_download_dir_set, PrenosiMapa.opis(this)),
                        Toast.LENGTH_LONG
                    ).show()
                }
                .show()
        }

        // 🔍 Iskalnik, ki ga uporablja polje za iskanje in naslove.
        val txtIskalnik = dialog.findViewById<android.widget.TextView>(R.id.txtIskalnik)
        txtIskalnik.text = SmartOmnibox.iskalnik(this).ime
        dialog.findViewById<LinearLayout>(R.id.rowMenuIskalnik).setOnClickListener {
            val vsi = SmartOmnibox.Iskalnik.values()
            android.app.AlertDialog.Builder(this)
                .setTitle(UiText.get(R.string.omnibox_iskalnik))
                .setSingleChoiceItems(vsi.map { it.ime }.toTypedArray(), vsi.indexOf(SmartOmnibox.iskalnik(this))) { d, i ->
                    SmartOmnibox.nastaviIskalnik(this, vsi[i])
                    d.dismiss()
                    dialog.dismiss()
                    Toast.makeText(this, UiText.get(R.string.omnibox_iskalnik) + ": " + vsi[i].ime, Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        val cbDark = dialog.findViewById<CheckBox>(R.id.cbDarkMode)
        cbDark.isChecked = isDarkModeActive
        dialog.findViewById<LinearLayout>(R.id.rowMenuDarkMode).setOnClickListener {
            isDarkModeActive = !isDarkModeActive
            cbDark.isChecked = isDarkModeActive
            getSharedPreferences("safeer_ui_prefs", MODE_PRIVATE).edit().putBoolean("dark_mode", isDarkModeActive).apply()
            tabManager.getAllTabs().forEach { t ->
                t.webView?.applyDarkMode(isDarkModeActive)
            }
            Toast.makeText(
                this,
                if (isDarkModeActive) UiText.get(R.string.ui_dark_on) else UiText.get(R.string.ui_light_on),
                Toast.LENGTH_SHORT
            ).show()
            dialog.dismiss()
        }

        // Daljinec s telefona: tipke gredo v odprti meni (svoje okno), ne v dejavnost.
        meniDaljinca = dialog
        dialog.setOnDismissListener { if (meniDaljinca === dialog) meniDaljinca = null }
        dialog.show()
        dialog.findViewById<View>(R.id.rowMenuNewTab)?.requestFocus()
    }

    /**
     * Zahteve service workerjev ne gredo skozi WebViewClient; brez tega bi kompromitirana stran lahko
     * iz service workerja kontaktirala C2 strežnik. (WebSocket povezav WebView ne izpostavi.)
     */
    private fun installServiceWorkerThreatShield() {
        try {
            android.webkit.ServiceWorkerController.getInstance().setServiceWorkerClient(object : android.webkit.ServiceWorkerClient() {
                override fun shouldInterceptRequest(request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? =
                    PresuMerilnik.izmeri(PresuMerilnik.Kat.SW) { ThreatBlockEngine.handleThreatIntercept(request.url.toString(), false) }
            })
        } catch (e: Exception) {
            android.util.Log.w("SafeerSecurity", "Service worker Threat Shield ni na voljo: ${e.message}")
        }
    }

    private fun showThreatStatsDialog() {
        val totalThreats = ThreatBlockEngine.totalBlockedThreats.get()
        val c2 = ThreatBlockEngine.blockedC2Count.get()
        val malware = ThreatBlockEngine.blockedMalwareCount.get()
        val phishing = ThreatBlockEngine.blockedPhishingCount.get()

        AlertDialog.Builder(this)
            .setTitle("🛑 Safeer Threat Shield & AdBlock")
            .setMessage(
                """
                Varnostni ščit varuje vašo napravo pred nevarnimi C2 strežniki in zlonamerno kodo:
                
                • Blokiranih C2 Botnet strežnikov: $c2
                • Blokiranih Malware prenosov: $malware
                • Blokiranih Phishing strani: $phishing
                • Skupaj preprečenih groženj: $totalThreats
                
                Viri: abuse.ch Feodo Tracker, URLhaus, ThreatFox, Phishing Army, HaGeZi TIF in Fake, SI-CERT, StevenBlack Hosts; oglasi: EasyList.
                """.trimIndent() + "\n" + UiText.get(R.string.ui_bankguard_status) + "\n" +
                    ThreatFeedsUpdater.statusLine() + "\n" + SignedThreatIntel.statusLine()
            )
            .setPositiveButton(UiText.get(R.string.ui_update_lists)) { _, _ ->
                Toast.makeText(this, UiText.get(R.string.ui_updating), Toast.LENGTH_SHORT).show()
                ThreatFeedsUpdater.updateFeedsAsync(this) { added ->
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, UiText.get(R.string.ui_lists_checked, added), Toast.LENGTH_LONG).show()
                    }
                }
                SignedThreatIntel.requestUpdate { installed ->
                    if (installed) runOnUiThread {
                        Toast.makeText(this@MainActivity, UiText.get(R.string.ui_signed_intel_updated), Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton(UiText.get(R.string.ui_close), null)
            .show()
    }

    private fun showFindInPage() {
        findInPageBar.visibility = View.VISIBLE
        editFindText.requestFocus()
        showKeyboard()

        val activeWv = tabManager.getActiveTab()?.webView
        activeWv?.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            tvFindMatches.text = if (numberOfMatches > 0) "${activeMatchOrdinal + 1}/$numberOfMatches" else "0/0"
        }
        val query = editFindText.text.toString()
        if (query.isNotEmpty()) {
            activeWv?.findAllAsync(query)
        } else {
            tvFindMatches.text = "0/0"
        }
    }

    internal fun showBookmarksDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_bookmarks)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val listView = dialog.findViewById<ListView>(R.id.bookmarksListView)
        val btnClose = dialog.findViewById<Button>(R.id.btnCloseBookmarks)
        val bookmarks = repository.getBookmarks()

        listView.adapter = object : BaseAdapter() {
            override fun getCount(): Int = bookmarks.size
            override fun getItem(position: Int): Any = bookmarks[position]
            override fun getItemId(position: Int): Long = bookmarks[position].id

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val bm = bookmarks[position]
                val view = convertView ?: LayoutInflater.from(this@MainActivity)
                    .inflate(R.layout.item_bookmark, parent, false)

                view.findViewById<TextView>(R.id.tvBmIcon).text = bm.icon
                view.findViewById<TextView>(R.id.tvBmTitle).text = bm.title
                view.findViewById<TextView>(R.id.tvBmUrl).text = bm.url

                view.setOnClickListener {
                    tabManager.getActiveTab()?.webView?.loadUrl(bm.url)
                    dialog.dismiss()
                }

                view.findViewById<Button>(R.id.btnDeleteBm).setOnClickListener {
                    repository.removeBookmark(bm.url)
                    updateBookmarkButton(activeUrl())
                    dialog.dismiss()
                    showBookmarksDialog()
                }

                return view
            }
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun showHistoryDialog() {
        val history = repository.getHistory(BrowserRepository.NAJVEC_ZGODOVINE)
        // Ciscenje je prva vrstica: prej je bilo na gumbu pod seznamom in si moral z
        // daljincem cez vse obiske, da si prisel do njega.
        val items = (listOf(UiText.get(R.string.ui_history_clear_item)) +
            history.map { "${it.title}\n${it.url}" }).toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(UiText.get(R.string.ui_history_title))
            .setItems(items) { _, which ->
                if (which == 0) {
                    potrdiCiscenjeZgodovine()
                } else {
                    val selected = history[which - 1]
                    tabManager.getActiveTab()?.webView?.loadUrl(selected.url)
                }
            }
            .setNegativeButton(UiText.get(R.string.ui_close), null)
            .show()
    }

    /** Kratko vprasanje pred brisanjem, da en napacen pritisk ne pobrise vsega. */
    private fun potrdiCiscenjeZgodovine() {
        // B7 (2.1.242): skupni TV - zgodovina brez piskotkov in lokalne shrambe pusti prijave. Kljukica je privzeto vklopljena,
        // besedilo pove, da gre za odjavo s strani.
        var tudiPodatke = CiscenjePodatkovPravila.PRIVZETO_TUDI_PODATKE
        AlertDialog.Builder(this)
            .setTitle(UiText.get(R.string.ui_history_clear_confirm))
            .setMultiChoiceItems(arrayOf(UiText.get(R.string.ui_history_clear_podatki)), booleanArrayOf(tudiPodatke)) { _, _, vklopljeno ->
                tudiPodatke = vklopljeno
            }
            .setPositiveButton(UiText.get(R.string.ui_ok)) { _, _ ->
                val neuspela = CiscenjePodatkovPravila.izvedi(tudiPodatke) { opravilo ->
                    when (opravilo) {
                        CiscenjePodatkovPravila.Opravilo.ZGODOVINA -> { repository.clearHistory(); true }
                        CiscenjePodatkovPravila.Opravilo.PISKOTKI -> {
                            android.webkit.CookieManager.getInstance().removeAllCookies(null)
                            android.webkit.CookieManager.getInstance().flush()
                            true
                        }
                        // WebStorage.deleteAllData v Chromiumu pobrise vso shrambo izvorov (localStorage, IndexedDB, Cache Storage, service workerje);
                        // ServiceWorkerController nima API-ja za brisanje, zato posebnega klica ni.
                        CiscenjePodatkovPravila.Opravilo.LOKALNA_SHRAMBA -> { android.webkit.WebStorage.getInstance().deleteAllData(); true }
                        // Service workerji in Cache Storage: platformni deleteAllData jih po dokumentaciji ne omenja, ServiceWorkerController
                        // nima brisanja. androidx.webkit deleteBrowsingData jih pobrise, kjer je funkcija na voljo; sicer opravilo velja za neuspelo.
                        CiscenjePodatkovPravila.Opravilo.SERVICE_WORKERJI,
                        CiscenjePodatkovPravila.Opravilo.CACHE_STORAGE ->
                            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DELETE_BROWSING_DATA)) {
                                androidx.webkit.WebStorageCompat.deleteBrowsingData(android.webkit.WebStorage.getInstance()) {}
                                true
                            } else false
                        // Predpomnilnik HTTP je skupen vsem pogledom procesa; en zivi pogled zadostuje (spece zavihke zajame skupni predpomnilnik).
                        CiscenjePodatkovPravila.Opravilo.PREDPOMNILNIK -> tabManager.pocistiPredpomnilnik()
                    }
                }
                tabManager.pocistiZavihke(tudiPodatke)
                val sporocilo = UiText.get(R.string.ui_history_cleared) +
                    if (neuspela.isEmpty()) "" else "\n" + UiText.get(R.string.ui_history_clear_nepopolno, neuspela.joinToString { CiscenjePodatkovPravila.oznaka(it) })
                Toast.makeText(this, sporocilo, if (neuspela.isEmpty()) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
            }
            .setNegativeButton(UiText.get(R.string.ui_cancel), null)
            .show()
    }

    /**
     * Prenosi v svojem oknu.
     *
     * Prej je ta vrstica v meniju odprla sistemsko namero za prikaz prenosov, televizor pa
     * take aplikacije nima - uporabnik je dobil sporocilo, da dejanja ne more obdelati noben
     * program. Zdaj seznam pokazemo sami: preberemo ga pri sistemskem prenosniku, kar pomeni,
     * da vidimo tudi tiste, ki se prenasajo, in da ne potrebujemo dovoljenja za shrambo.
     */
    private fun showDownloadsDialog() {
        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as? android.app.DownloadManager
        val vrstice = ArrayList<String>()
        val idji = ArrayList<Long>()
        try {
            dm?.query(android.app.DownloadManager.Query())?.use { c ->
                val iId = c.getColumnIndex(android.app.DownloadManager.COLUMN_ID)
                val iNaslov = c.getColumnIndex(android.app.DownloadManager.COLUMN_TITLE)
                val iStanje = c.getColumnIndex(android.app.DownloadManager.COLUMN_STATUS)
                val iVelikost = c.getColumnIndex(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val iDoslej = c.getColumnIndex(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                while (c.moveToNext() && vrstice.size < 50) {
                    val ime = (if (iNaslov >= 0) c.getString(iNaslov) else null) ?: "?"
                    val stanje = if (iStanje >= 0) c.getInt(iStanje) else 0
                    val velikost = if (iVelikost >= 0) c.getLong(iVelikost) else -1L
                    val doslej = if (iDoslej >= 0) c.getLong(iDoslej) else 0L
                    val opis = when (stanje) {
                        android.app.DownloadManager.STATUS_SUCCESSFUL -> velikostVBesedi(velikost)
                        android.app.DownloadManager.STATUS_FAILED -> UiText.get(R.string.ui_downloads_failed)
                        else -> {
                            val delez = if (velikost > 0) (doslej * 100 / velikost) else 0L
                            UiText.get(R.string.ui_downloads_running) + " · " + delez + "%"
                        }
                    }
                    vrstice.add(ime + "\n" + opis)
                    idji.add(if (iId >= 0) c.getLong(iId) else -1L)
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("SafeerPrenosi", "Seznama prenosov ni bilo mogoce prebrati: " + e.message)
        }

        val gradnik = AlertDialog.Builder(this).setTitle(UiText.get(R.string.ui_downloads_title))
        if (vrstice.isEmpty()) {
            gradnik.setMessage(UiText.get(R.string.ui_downloads_empty))
        } else {
            gradnik.setItems(vrstice.toTypedArray()) { _, kateri -> odpriPrenos(idji[kateri]) }
        }
        gradnik.setNegativeButton(UiText.get(R.string.ui_close), null).show()
    }

    private fun velikostVBesedi(bajtov: Long): String {
        if (bajtov <= 0) return ""
        val mb = bajtov / 1048576.0
        val jezik = java.util.Locale.getDefault()
        return if (mb >= 1) String.format(jezik, "%.1f MB", mb) else String.format(jezik, "%.0f kB", bajtov / 1024.0)
    }

    /** Odpre preneseno datoteko s programom, ki jo zna odpreti; ce ga ni, to jasno povemo. */
    private fun odpriPrenos(id: Long) {
        if (id < 0) return
        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as? android.app.DownloadManager ?: return
        try {
            val naslov = dm.getUriForDownloadedFile(id)
            if (naslov == null) {
                Toast.makeText(this, UiText.get(R.string.ui_downloads_running), Toast.LENGTH_SHORT).show()
                return
            }
            val vrsta = dm.getMimeTypeForDownloadedFile(id) ?: "*/*"
            val namera = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(naslov, vrsta)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(namera)
        } catch (e: Exception) {
            Toast.makeText(this, UiText.get(R.string.ui_downloads_cannot_open), Toast.LENGTH_LONG).show()
        }
    }

    private fun setupFindInPage() {
        editFindText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val wv = tabManager.getActiveTab()?.webView ?: return
                wv.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                    tvFindMatches.text = if (numberOfMatches > 0) "${activeMatchOrdinal + 1}/$numberOfMatches" else "0/0"
                }
                wv.findAllAsync(s.toString())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnFindPrev.setOnClickListener {
            tabManager.getActiveTab()?.webView?.findNext(false)
        }

        btnFindNext.setOnClickListener {
            tabManager.getActiveTab()?.webView?.findNext(true)
        }

        btnFindClose.setOnClickListener {
            tabManager.getActiveTab()?.webView?.clearMatches()
            findInPageBar.visibility = View.GONE
            hideKeyboard()
        }
    }

    internal fun showKeyboard() {
        if (editUrl.hasFocus()) searchSuggestionsOverlay.visibility = View.VISIBLE
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(editUrl, si.safeer.tv.os.Tipkovnica.NAMIG)
    }

    internal fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val token = currentFocus?.windowToken ?: editUrl.windowToken ?: window.decorView.windowToken
        imm?.hideSoftInputFromWindow(token, 0)
    }

    internal var lastCenterClickTime: Long = 0L

    private val TIPKE_POTRDI = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A)

    /**
     * K8 (lastnik 15. 11. 2026): prava miska (zracna ali USB) skrije navidezni kazalec; tipka daljinca ga spet pokaze (TvKeyRouter).
     * Nasi sinteticni dogodki gredo neposredno v WebView, ne skozi dejavnost, zato kazalec ne skrije samega sebe. Vsak dogodek stane
     * en klic pravila; ko je kazalec ze skrit, takoj vrne (lebdenje miske ~60 dogodkov na sekundo).
     */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (::virtualPointerView.isInitialized && KazalecPravila.jeDogodekMiske(ev.source, ev.actionMasked)) virtualPointerView.skrijZaMisko()
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Samo tipka OK sme dovoliti en sinteticni dotik (triggerNativeTap); puscice ne.
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in TIPKE_POTRDI) ChromiumEngineView.oznaciTipko()
        // Katerakoli tipka je vnos: stran sme nanj odgovoriti s skrivanjem vrstice (drsenje), oglas brez vnosa pa ne.
        if (event.action == KeyEvent.ACTION_DOWN) ChromiumEngineView.oznaciVnos()
        val vrstica = osStranskaVrstica
        if (vrstica != null) {
            // Odprt predal stranske vrstice (telefon pokonci): Nazaj ga zapre, stran ostane, kjer je.
            if ((event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) && vrstica.prestrezi(event)) return true
            if (vrstica.imaFokus()) {
                // Fokus v stranski vrstici: smerne tipke, OK in Nazaj pripadajo meniju. Brskalnikov usmerjevalnik bi
                // jih poslal strani (GOR v naslovno vrstico, NAZAJ po zgodovini strani) in meni zaprl.
                when (si.safeer.tv.os.OsPravila.tipkaVMeniju(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount)) {
                    si.safeer.tv.os.OsPravila.TipkaMenija.MENIJU -> return super.dispatchKeyEvent(event)
                    si.safeer.tv.os.OsPravila.TipkaMenija.NIC -> return true
                    si.safeer.tv.os.OsPravila.TipkaMenija.V_VSEBINO -> { vrstica.fokusVsebine(); return true }
                    si.safeer.tv.os.OsPravila.TipkaMenija.IZHOD -> { silenceBackgroundMedia("backMenu"); koncajVrniSe(); return true }
                    si.safeer.tv.os.OsPravila.TipkaMenija.DRUGAM -> { }
                }
            } else if (activeWebView()?.hasFocus() != true) {
                // Orodna vrstica in drugi domaci pogledi: levo od skrajno levega je meni (iskanje fokusa Androida).
                // V strani odloci stran sama ([GenericWebSiteProfile], levi rob): za Android je cela stran en
                // pogled in bi meni nasel levo od vsakega mesta v njej - LEVO je zato vedno odprl meni.
                if (vrstica.prestrezi(event)) return true
            }
        }
        return keyRouter.dispatch(event)
    }

    /** Splet tece v lupini Safeer OS (leva stranska vrstica). */
    internal fun imaOsVrstico(): Boolean = osStranskaVrstica != null

    /** Levi rob strani: fokus gre v stransko vrstico Safeer OS. */
    internal fun vOsVrstico() { osStranskaVrstica?.fokusMenija() }

    override fun onConfigurationChanged(nova: Configuration) {
        super.onConfigurationChanged(nova)
        osStranskaVrstica?.prilagodiSirino()
        if (SpletDomaca.jeSafeerOs(this)) pripraviSafeerSpletChrome()
    }

    /** Vrstico dobi samo navaden Splet iz Safeer OS; spletne aplikacije in stran Link ostanejo cele. */
    private fun jeNavadenZagonIzOs(namera: Intent?): Boolean = ZavihkiPravila.stranskaVrstica(
        izOs = !namera?.getStringExtra(EXTRA_IZ_SAFEER_OS).isNullOrBlank(),
        celZaslon = !namera?.getStringExtra(EXTRA_SPLETNA_APLIKACIJA).isNullOrBlank(),
        odpriLink = namera?.getBooleanExtra(EXTRA_ODPRI_LINK, false) == true)

    /** MainActivity je singleTask: isti zivi pogled po potrebi ovijemo ali spet razpremo. */
    private fun nastaviOsVrstico(namera: Intent?) {
        if (!::mainRoot.isInitialized) return
        val prikazi = jeNavadenZagonIzOs(namera)
        if (prikazi && osStranskaVrstica == null) {
            osStranskaVrstica = si.safeer.tv.os.StranskaVrstica.ovij(this, mainRoot,
                si.safeer.tv.os.StranskaVrstica.Razdelek.SPLET)
            setContentView(osStranskaVrstica)
            osStranskaVrstica?.gumbPred(spletNaslovna?.getChildAt(0))
        } else if (!prikazi && osStranskaVrstica != null) {
            osStranskaVrstica?.odvij()
            osStranskaVrstica = null
            setContentView(mainRoot)
        } else return
        si.safeer.tv.os.Robovi.uporabi(this)
        // Pregled lupine 5. 11. 2026: setContentView odstrani fokus (pogled se premakne v drug koren) - nazaj na stran.
        fokusNaStran()
    }

    @Suppress("DEPRECATION")
    internal fun handleBrowserBack() {
        val urlBefore = activeUrl()
        // Deljen zaslon druge naprave: "nazaj" ga zapre in vrne vrstico z naslovom.
        if (urlBefore.contains("/cast/screen/") && urlBefore.contains("/view")) {
            showBrowserStartPage()
            return
        }
        val native = playback.isNativeActive()
        if (playback.isActive()) {
            playback.exit()
            activeWebView()?.exitFullscreenVideo()
            // Po domacem predvajanju stran v ozadju pogosto obtici na svojem predvajalniku;
            // osvezimo jo, da spet pokaze svoj seznam. Velja za vsako stran enako.
            if (native) {
                activeWebView()?.reload()
                return
            }
            if (!TvSite.isYoutubeTv(urlBefore)) {
                return
            }
        }

        if (searchSuggestionsOverlay.visibility == View.VISIBLE) {
            searchSuggestionsOverlay.visibility = View.GONE
            hideKeyboard()
            editUrl.clearFocus()
            activeWebView()?.requestFocus()
            return
        }

        if (findInPageBar.visibility == View.VISIBLE) {
            activeWebView()?.clearMatches()
            findInPageBar.visibility = View.GONE
            return
        }

        if (tabSwitcherOverlay.visibility == View.VISIBLE) {
            zapriSeznamZavihkov()
            btnTabCount.requestFocus()
            return
        }

        if (editUrl.hasFocus()) {
            hideKeyboard()
            editUrl.clearFocus()
            activeWebView()?.requestFocus()
            return
        }

        // Lastnik 2. 11. 2026: po prijavi (Claude) je Nazaj pot nazaj v aplikacijo - zgodovina bi peljala le skozi
        // strani prijave. Samo, ko je gumb »Nadaljuj v aplikaciji« ponujen (AplikacijaPovezave.nazajVAplikacijo).
        if (AplikacijaPovezave.nazajVAplikacijo(btnAplikacija?.takeIf { it.visibility == View.VISIBLE }?.tag as? String,
                nacinAplikacije != null)) {
            val pogled = tabManager.getActiveTab()?.webView
            val naslov = pogled?.izvorZadnjiNaslov ?: pogled?.url
            if (pogled != null && naslov != null && predajAplikaciji(pogled, btnAplikacija?.tag as String, naslov)) return
        }

        // Spletna aplikacija: nazaj gre po njeni zgodovini, na zacetku pa se aplikacija zapre.
        if (nacinAplikacije != null) {
            val pogled = activeWebView()
            // Domaca stran brskalnika ni del aplikacije: ce bi prisli nanjo, raje koncamo.
            if (pogled != null && pogled.canGoBack() && !TvSite.isBrowserHome(activeUrl())) { pogled.goBack(); return }
            izklopiNacinAplikacije()
            silenceBackgroundMedia("backWebApp")
            koncajVrniSe()
            return
        }

        // Opozorilo eMudhra: Nazaj na daljincu = gumb »Nazaj na varno« (mimo blokiranih gostiteljev)
        if (EmudhraRevocations.jeOpozorilnaStran(activeUrl())) {
            activeWebView()?.let { EmudhraOpozorilo.nazajNaVarno(it, this); return }
        }

        val curUrl = activeUrl()
        if (TvSite.isBrowserHome(curUrl)) {
            // Televizor: Nazaj gre v stransko vrstico. Na dotik (vrstica nima fokusa) zapusti Splet nazaj v Safeer OS -
            // prej je fokus na dotik spodletel in Nazaj ni naredil nicesar.
            if (osStranskaVrstica?.nazajVMeni() == true) return
            SafeerDbg.log("H220", "MainActivity.kt:back", "leave browser", JSONObject().put("url", curUrl.take(80)))
            silenceBackgroundMedia("backHome")
            koncajVrniSe()
            return
        }

        val profile = SiteProfileResolver.fromUrl(curUrl)
        if (profile.handleBack(this)) return

        if (osStranskaVrstica?.nazajVMeni() == true) return

        super.onBackPressed()
    }

    // Gumb Nazaj ostane klasicen (enableOnBackInvokedCallback=false): onBackPressed je prava pot na Androidu 9-16.
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        handleBrowserBack()
    }
}
