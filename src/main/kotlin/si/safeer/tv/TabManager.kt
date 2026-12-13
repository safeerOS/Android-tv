package si.safeer.tv

import android.content.Context
import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import java.util.UUID

data class TabModel(
    val id: String = UUID.randomUUID().toString(),
    var webView: ChromiumEngineView?,
    var title: String = "Google",
    var url: String = "https://www.google.com",
    var isDesktop: Boolean = false,
    var favicon: String = "🔍",
    /** Zavihek spi: stran je odlozena, pogled je null in ne zaseda pomnilnika. */
    var spi: Boolean = false,
    /** Naslov, ki ga ob prebuditvi nalozimo nazaj. */
    var spalniNaslov: String = "",
    /** Kje je uporabnik bral, ko je zavihek zaspal. */
    var spalniOdmik: Int = 0,
    /** Zavihek predvaja zvok ali sliko - tak ne sme zaspati. */
    var predvaja: Boolean = false,
    /** Obrazec vsebuje uporabnikovo se nepredano spremembo. */
    var umazanObrazec: Boolean = false,
    /** Poceni Chromiumovo stanje zgodovine za restoreState. */
    var shranjenoStanje: Bundle? = null,
    /** Naslov ikone strani; bitne slike ne drzimo v pomnilniku zavihka. */
    var faviconUrl: String = "",
    /**
     * Globoko spanje: stari pogled je unicen (izrisovalnik in graficni pomnilnik sta sproscena),
     * `webView` je null. Ob prebuditvi ustvarimo nov pogled in obnovimo stanje.
     */
    var pogledSvez: Boolean = false,
    /** Zavihek je nastal kot pojavno okno (prijava); Nazaj ga zapre, ne pelje na prazno stran. */
    var jePojavni: Boolean = false,
    /** Zavihek, ki je to okno odprl - tja se vrnemo, ko ga zapremo. */
    var odpiralec: String? = null,
    /** Prilagojena namizna sirina (npr. 1280 za spletne aplikacije na TV). 0 = privzeto. */
    var namiznaSirina: Int = 0,
    /** Zavihek spletne aplikacije (nacin aplikacije): ob ponovnem vstopu se prevzame samo tak, ne uporabnikov zavihek. */
    var jeAplikacija: Boolean = false,
    /** Od kdaj neoddan obrazec odlaga spanje (0 = ne odlaga); rok da SpanjePravila.zaspi. */
    var odlozenoOd: Long = 0L
)

/**
 * Zavihki brskalnika na televizorju.
 *
 * Televizor ima okoli 2,7 GB pomnilnika, prostega pa le nekaj sto MB, in vsak odprt zavihek
 * drzi svojo stran v izrisovalniku. Zato zavihki v ozadju zaspijo: stran odlozimo, naslov in
 * mesto branja pa si zapomnimo in ju ob vrnitvi obnovimo. Uporabnik vidi le, da se stran ob
 * vrnitvi na hitro nalozi - ne vidi pa tega, da bi mu sistem brskalnik ubil.
 *
 * Aktivni zavihek in zavihek, ki predvaja, ne zaspita nikoli.
 */
class TabManager(
    private val container: FrameLayout,
    private val onTabsUpdated: (count: Int, activeTab: TabModel?) -> Unit
) {

    companion object {
        private const val TAG = "SafeerRam"
        private const val PRAZNA = "about:blank"
        /** V tem casu drugo sesutje iste strani stejemo za ponovitev. */
        private const val PONOVITEV_MS = 60_000L
        private const val ZAMRZNI_TV_MS = 2 * 60 * 1000L
        private const val ZAMRZNI_DRUGO_MS = 5 * 60 * 1000L
        private const val STANJE_ZAMRZNITVE_JS = """(function(){try{
          var igra=[].some.call(document.querySelectorAll('video,audio'),function(m){return !m.paused&&!m.ended&&m.readyState>1;});
          var umazan=[].some.call(document.querySelectorAll('input,textarea,select'),function(e){
            if(e.type==='password'||e.type==='file')return !!e.value;
            if(e.tagName==='SELECT'){var d=[].findIndex.call(e.options,function(o){return o.defaultSelected;});return e.selectedIndex!==(d<0?0:d);}
            if(e.type==='checkbox'||e.type==='radio')return e.checked!==e.defaultChecked;
            return e.value!==e.defaultValue;});
          return (igra?'1':'0')+'|'+(umazan?'1':'0');}catch(e){return '0|0';}})()"""
    }

    private val tabs = mutableListOf<TabModel>()
    private val glavna = Handler(Looper.getMainLooper())
    private val roki = HashMap<String, Runnable>()
    private var activeTabId: String? = null

    /** Zadnji zavihek, ki ga je uporabnik zapustil. */
    private var prejsnjiId: String? = null

    /** Zavihki po zadnji uporabi (najnovejsi prvi): budni ostanejo prvi, zapremo zadnjega. */
    private val nedavni = ArrayDeque<String>()

    /** Obvestilo uporabniku, ko je bil zavihek zaprt zaradi omejitve stevila zavihkov (naslov zavihka). */
    var naZavrzenZavihek: ((String) -> Unit)? = null

    /** Zadnja smrt izrisovalnika po zavihkih: naslov in cas. Proti zankam sesutja. */
    private val zadnjaSmrt = HashMap<String, Pair<String, Long>>()

    val count: Int get() = tabs.size

    private fun ustvariPogled(context: Context): ChromiumEngineView {
        val pogled = ChromiumEngineView(context)
        Log.i(TAG, "ustvarjen WebView: zavihek")
        pogled.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        // Ko sistemu zmanjka pomnilnika, ubije izrisovalnik strani. Brez tega bi z njim
        // padel cel brskalnik; tako pa zavihek samo obnovimo.
        pogled.naSmrtIzrisovalnika = { stari, sesul -> obnoviPoSmrti(stari, sesul) }
        return pogled
    }

    /** A4: odprtje novega zavihka je bilo zavrnjeno, ker so vsi ostali zasciteni (predvajajo ali imajo neoddan obrazec). */
    var naZavrnjenZavihek: (() -> Unit)? = null

    /** Naredi prostor za nov zavihek, kadar jih je ze toliko, kot jih dovoli [BrowserMemoryPolicy]. Vrne false, ce prostora ni (zavrnitev). */
    private fun sprostiProstor(): Boolean {
        val najvec = BrowserMemoryPolicy.za(container.context).najvecZavihkov
        while (tabs.size >= najvec) {
            // Zapremo najdlje neuporabljenega (ne aktivnega); zavihek, ki predvaja ali ima neoddan obrazec, sele ko ni drugega (A4).
            val kandidati = tabs.filter { it.id != activeTabId }.map {
                ZrtevZavihkaPravila.Kandidat(it.id, nedavni.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i }, it.predvaja, it.umazanObrazec, it.spi)
            }
            if (ZrtevZavihkaPravila.zavrni(kandidati)) {
                try { naZavrnjenZavihek?.invoke() } catch (_: Exception) {}
                return false
            }
            val izbran = ZrtevZavihkaPravila.izberi(kandidati)?.id
            val victim = tabs.firstOrNull { it.id == izbran } ?: tabs.firstOrNull() ?: break
            nedavni.remove(victim.id)
            val idx = tabs.indexOf(victim)
            roki.remove(victim.id)?.let(glavna::removeCallbacks)
            try { victim.webView?.destroy() } catch (_: Exception) {}
            Log.i(TAG, "zavrzen zavihek: ${si.safeer.tv.os.Zasebno.zaDnevnik(victim.url)}")
            if (idx >= 0) tabs.removeAt(idx)
            // A4: zavihek se ne sme zapreti tiho; uporabnik dobi obvestilo, kateri zavihek je moral stran.
            try { naZavrzenZavihek?.invoke(victim.title.ifBlank { victim.url }) } catch (_: Exception) {}
        }
        return true
    }

    /**
     * Pogled za pojavno okno, ki (se) ni zavihek. Dokler ne vemo, kam okno pelje, ga med
     * zavihke ne vpisemo - sicer bi oglasno okno na polnem brskalniku zaprlo enega od
     * uporabnikovih zavihkov, ceprav ga cez trenutek sami zavrzemo.
     */
    fun pripraviPojavni(context: Context): ChromiumEngineView {
        val pogled = ustvariPogled(context)
        KazalecPravila.sirinaStrani(0, si.safeer.tv.os.Naprava.jeTelevizor(context)).takeIf { it > 0 }?.let { pogled.namiznaSirina = it }
        // Pogled, ki ni v oknu, ne izvede naslova, ki mu ga stran nastavi naknadno
        // (window.open('about:blank'), nato location = ...). Zato ga pritrdimo takoj -
        // a skritega in velikosti 1x1, da uporabnik o njem ne ve nicesar.
        pogled.layoutParams = FrameLayout.LayoutParams(1, 1)
        pogled.visibility = android.view.View.INVISIBLE
        try { container.addView(pogled) } catch (e: Exception) {
            Log.w(TAG, "Pojavnega pogleda ni bilo mogoce pripeti: ${e.message}")
        }
        return pogled
    }

    /** Okno se je izkazalo za pravo (prijava): pogled sprejmemo med zavihke in ga pokazemo. */
    fun posvoji(pogled: ChromiumEngineView, naslov: String, odpiralec: String? = null): TabModel? {
        if (!sprostiProstor()) { zavrziPojavni(pogled); return null }
        pogled.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        pogled.visibility = android.view.View.VISIBLE
        val tab = TabModel(
            webView = pogled, title = "Nov zavihek", url = naslov,
            jePojavni = true, odpiralec = odpiralec
        )
        tabs.add(tab)
        switchTab(tab.id)
        return tab
    }

    /**
     * Zapre pojavni zavihek in se vrne na zavihek, ki ga je odprl. Pojavno okno nima
     * zgodovine, v katero bi se lahko vrnilo: Nazaj v njem pomeni "zapri to okno".
     */
    fun zapriPojavni(context: Context, tab: TabModel) {
        val nazaj = tab.odpiralec
        closeTab(context, tab.id)
        if (nazaj != null && tabs.any { it.id == nazaj }) switchTab(nazaj)
    }

    /** window.close() iz strani: zapre pojavni zavihek s tem pogledom (ali se neprikazano okno). */
    fun zapriPojavniPoPogledu(context: Context, pogled: ChromiumEngineView): Boolean {
        val tab = tabs.firstOrNull { it.webView === pogled }
        if (tab == null) {
            // Okno, ki se ni postalo zavihek (skrito, 1x1), pospravimo.
            if (pogled.parent != null && pogled.visibility != android.view.View.VISIBLE) zavrziPojavni(pogled)
            return false
        }
        if (!tab.jePojavni) return false
        Log.i(TAG, "Pojavno okno se je zaprlo samo (window.close)")
        zapriPojavni(context, tab)
        return true
    }

    /** Okno je bilo oglas: pogled zavrzemo, zavihkov se nismo dotaknili. */
    fun zavrziPojavni(pogled: ChromiumEngineView) {
        try { (pogled.parent as? ViewGroup)?.removeView(pogled) } catch (_: Exception) {}
        try { pogled.destroy() } catch (e: Exception) {
            Log.w(TAG, "Pojavnega pogleda ni bilo mogoce pospraviti: ${e.message}")
        }
    }

    fun createTab(
        context: Context,
        url: String = "https://www.google.com",
        makeActive: Boolean = true,
        namiznaSirina: Int = 0
    ): TabModel? {
        if (!sprostiProstor()) return null
        val webView = ustvariPogled(context)
        // Lastnik 9. 11. 2026: na TV vsaka stran v namizni sirini (KazalecPravila.sirinaStrani).
        val sirina = KazalecPravila.sirinaStrani(namiznaSirina, si.safeer.tv.os.Naprava.jeTelevizor(context))
        if (sirina > 0) {
            webView.namiznaSirina = sirina
        }

        val tab = TabModel(
            webView = webView,
            title = "Nov zavihek",
            url = url,
            namiznaSirina = sirina
        )

        tabs.add(tab)

        if (makeActive || tabs.size == 1) {
            switchTab(tab.id)
        }

        webView.loadUrl(url)
        notifyUpdated()
        return tab
    }

    fun switchTab(tabId: String) {
        val target = tabs.find { it.id == tabId } ?: return
        if (activeTabId != null && activeTabId != tabId) prejsnjiId = activeTabId
        activeTabId = tabId
        nedavni.remove(tabId); nedavni.addFirst(tabId)

        roki.remove(tabId)?.let(glavna::removeCallbacks)
        val ciljniPogled = zbudi(target)
        val fokusPrej = try { container.rootView?.findFocus() } catch (_: Exception) { null }
        container.removeAllViews()
        if (ciljniPogled.parent != null) {
            (ciljniPogled.parent as? ViewGroup)?.removeView(ciljniPogled)
        }
        container.addView(ciljniPogled)
        brezSloja(ciljniPogled)
        // Lastnik 28. 10. 2026: po novem zavihku daljinec ni premikal (fokus je ostal na gumbu orodne vrstice brez cilja
        // pod njim) - stran dobi fokus kot v zbudiAktivnega; vpis v polje (naslovna vrstica) ostane.
        if (fokusPrej !is android.widget.EditText) try { ciljniPogled.requestFocus() } catch (_: Exception) {}
        for (tab in tabs) {
            val w = tab.webView ?: continue
            try {
                if (tab.id == tabId) {
                    w.settings.mediaPlaybackRequiresUserGesture = false
                    w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                    w.onResume()
                } else takojVOzadje(tab, w)
            } catch (_: Exception) {}
        }
        pospraviOzadje()

        notifyUpdated()
    }

    // ------------------------------------------------------------------ spanje zavihkov

    /** Vsak neaktivni zavihek dobi rok za zamrznitev; do takrat je le ustavljen. */
    private fun pospraviOzadje() {
        for (tab in tabs) {
            if (tab.id != activeTabId && !tab.spi) nacrtujZamrznitev(tab)
        }
    }

    /**
     * Uspava zavihke v ozadju. `vse` naj bo true, ko sistem javi pomanjkanje pomnilnika -
     * takrat ne obdrzimo niti zadnjega zapuscenega.
     */
    fun uspavajOzadje(vse: Boolean) {
        for (tab in tabs) {
            if (tab.id == activeTabId) continue
            if (vse) zamrzni(tab, prisilno = true) else nacrtujZamrznitev(tab)
        }
    }

    /**
     * Prednost izrisovalnikov po vidnosti brskalnika in stopnji onTrimMemory ([ZavihkiPravila.prednostIzrisovalnika]):
     * zavihki v ozadju se odpovejo prednosti, aktivni na zaslonu je pomemben. minSdk 28, API 26 je zagotovljen.
     */
    fun nastaviPrednosti(viden: Boolean, stopnja: Int) {
        for (tab in tabs) {
            val w = tab.webView ?: continue
            if (w.jeUniceno) continue
            try {
                when (ZavihkiPravila.prednostIzrisovalnika(tab.id == activeTabId, viden, stopnja, tab.predvaja)) {
                    ZavihkiPravila.Prednost.POMEMBNA -> w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                    ZavihkiPravila.Prednost.ODPOVEDANA -> w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
                    ZavihkiPravila.Prednost.BREZ_SPREMEMBE -> { }
                }
            } catch (e: Exception) { Log.w(TAG, "prednost izrisovalnika: ${e.message}") }
        }
    }

    /**
     * Brskalnik ni vec na zaslonu (uporabnik je sel v drugo aplikacijo ali na domaci zaslon):
     * zavihki v ozadju zaspijo takoj, aktivni pa sele, ko klicatelj tako odloci (`tudiAktivni`,
     * po daljsem casu v ozadju). Zavihek, ki predvaja, ostane buden.
     * Stran se ob vrnitvi nalozi znova; Safeer Link in daljinec med tem delujeta naprej.
     */
    fun uspavajVOzadju(tudiAktivni: Boolean) {
        vOzadju = true
        for (tab in tabs) {
            if (tab.id == activeTabId && !tudiAktivni) continue
            if (tab.id == activeTabId && tudiAktivni) zamrzni(tab, prisilno = false, dovoliAktivnega = true)
            else nacrtujZamrznitev(tab)
        }
        // Pregled Gemini 3. 11. 2026: brez zivega zavihka (ni zavihkov ali vsi ze spijo) zamrzniPogled ne tece in
        // naVsiSpijo ne pride - predpomnilniki in izrisovalnik bi ostali. Sprostitev sama preveri, ali smo res v ozadju.
        if (zivihPogledov() == 0) try { naVsiSpijo?.invoke() } catch (e: Exception) { Log.w(TAG, "sprostitev po spanju: ${e.message}") }
    }

    private fun nacrtujZamrznitev(tab: TabModel, dovoliAktivnega: Boolean = false) {
        roki.remove(tab.id)?.let(glavna::removeCallbacks)
        val opravilo = Runnable { zamrzni(tab, prisilno = false, dovoliAktivnega = dovoliAktivnega) }
        roki[tab.id] = opravilo
        glavna.postDelayed(opravilo, casZamrznitve())
    }

    private fun jeTv(): Boolean {
        val ui = container.context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    private fun casZamrznitve(): Long = if (jeTv()) ZAMRZNI_TV_MS else ZAMRZNI_DRUGO_MS

    /**
     * Klic, ko zaspi zadnji zivi zavihek. TV 3. 11. 2026: po spanju je izrisovalnik (65 MB) ostal, ker ga ni koncal
     * nihce - MainActivity ga zdaj konca prek LahkiWebViewPool.
     */
    var naVsiSpijo: (() -> Unit)? = null

    /** Brskalnik ni na zaslonu (od uspavajVOzadju do zbudiAktivnega): samo takrat sme zaspati aktivni zavihek. */
    private var vOzadju = false

    /** Zavihki z zivim (neunicenim) pogledom. */
    fun zivihPogledov(): Int = tabs.count { t -> t.webView?.let { !it.jeUniceno } == true }

    /** Aktivnost odhaja: cakajoca spanja ne smejo drzati unicene aktivnosti (TV 3. 11. 2026). */
    fun pospravi() {
        for (opravilo in roki.values) glavna.removeCallbacks(opravilo)
        roki.clear()
        naVsiSpijo = null
    }

    /** Takojsnja varcna nastavitev neaktivnega pogleda brez globalnega pauseTimers. */
    private fun takojVOzadje(tab: TabModel, w: ChromiumEngineView) {
        if (w.jeUniceno) return
        w.onPause()
        w.settings.mediaPlaybackRequiresUserGesture = true
        brezSloja(w)
        if (Build.VERSION.SDK_INT >= 26) w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
        w.evaluateJavascript(STANJE_ZAMRZNITVE_JS) { odgovor ->
            val deli = odgovor.orEmpty().replace("\"", "").split('|')
            tab.predvaja = deli.firstOrNull() == "1"
            tab.umazanObrazec = deli.getOrNull(1) == "1"
        }
    }

    private fun zamrzni(tab: TabModel, prisilno: Boolean, dovoliAktivnega: Boolean = false) {
        roki.remove(tab.id)?.let(glavna::removeCallbacks)
        val w = tab.webView ?: return
        // Pogled je medtem unicen (globoko spanje, sesutje izrisovalnika): nanj ne klicemo nicesar vec.
        if (w.jeUniceno) return
        if (!prisilno && tab.id == activeTabId && !dovoliAktivnega) return
        if (!prisilno) {
            w.evaluateJavascript(STANJE_ZAMRZNITVE_JS) { odgovor ->
                val deli = odgovor.orEmpty().replace("\"", "").split('|')
                tab.predvaja = deli.firstOrNull() == "1"
                tab.umazanObrazec = deli.getOrNull(1) == "1"
                // Prej je neoddan obrazec (tudi iskalno polje) odlagal spanje v nedogled; zdaj najvec do roka.
                val zdaj = android.os.SystemClock.uptimeMillis()
                val odlozeno = if (tab.odlozenoOd == 0L) 0L else zdaj - tab.odlozenoOd
                if (SpanjePravila.zaspi(tab.predvaja, tab.umazanObrazec, odlozeno, !jeTv(), w.cakaIzbiroDatotek)) zamrzniPogled(tab, w, dovoliAktivnega)
                else {
                    if (tab.umazanObrazec && tab.odlozenoOd == 0L) tab.odlozenoOd = zdaj
                    nacrtujZamrznitev(tab, dovoliAktivnega)
                }
            }
        } else {
            zamrzniPogled(tab, w, dovoliAktivnega)
        }
    }

    private fun zamrzniPogled(tab: TabModel, w: ChromiumEngineView, dovoliAktivnega: Boolean = false) {
        // Zakasnjeno spanje (odgovor strani, odlozen obrazec) aktivnega zavihka ne velja vec, ko je brskalnik spet na zaslonu.
        if (tab.webView !== w || (tab.id == activeTabId && (!dovoliAktivnega || !vOzadju))) return
        val naslov = (w.url ?: tab.url).trim().ifBlank { tab.url }
        tab.spalniNaslov = naslov
        tab.spalniOdmik = try { w.scrollY } catch (_: Exception) { 0 }
        tab.title = w.title?.takeIf { it.isNotBlank() } ?: tab.title
        tab.faviconUrl = try {
            val u = android.net.Uri.parse(naslov)
            if (u.scheme in listOf("http", "https") && u.host != null) "${u.scheme}://${u.host}/favicon.ico" else ""
        } catch (_: Exception) { "" }
        tab.shranjenoStanje = Bundle().also { stanje ->
            try { w.saveState(stanje) } catch (_: Exception) { stanje.clear() }
        }.takeIf { !it.isEmpty }
        tab.spi = true
        tab.pogledSvez = true
        tab.webView = null
        try { (w.parent as? ViewGroup)?.removeView(w) } catch (_: Exception) { }
        try { w.stopLoading(); w.onPause(); w.destroy() } catch (e: Exception) {
            Log.w(TAG, "Pogleda ni bilo mogoce uniciti: ${e.message}")
        }
        Log.i(TAG, "zamrznjen zavihek: ${si.safeer.tv.os.Zasebno.zaDnevnik(naslov)}")
        Log.i(TAG, "unicen WebView: zamrznjen zavihek")
        if (zivihPogledov() == 0) try { naVsiSpijo?.invoke() } catch (e: Exception) { Log.w(TAG, "sprostitev po spanju: ${e.message}") }
    }

    /** Ob vrnitvi na zaslon: aktivni zavihek, ki je zaspal v ozadju, se nalozi znova. */
    fun zbudiAktivnega() {
        vOzadju = false
        for (t in tabs) t.odlozenoOd = 0L   // uporabnik je spet tu: rok obrazca velja od naslednjega odhoda
        activeTabId?.let { id -> roki.remove(id)?.let(glavna::removeCallbacks) }
        val tab = tabs.find { it.id == activeTabId } ?: return
        if (!tab.spi) return
        val w = zbudi(tab)
        if (w.parent == null) container.addView(w)
        brezSloja(w)
        // Nov pogled se ni imel fokusa: brez tega bi daljinec po vrnitvi krmilil orodno vrstico.
        try { w.requestFocus() } catch (_: Exception) {}
        notifyUpdated()
    }

    /**
     * Nalozi naslov v zavihek. Zavihek, ki spi (webView == null), naslov dobi ob prebuditvi namesto starega stanja; prej se je
     * povezava iz druge aplikacije ali Casta tiho izgubila in onStart je obnovil staro stran (pregled TV 242, E1).
     */
    fun naloziNaslov(tab: TabModel, url: String) {
        val w = tab.webView
        if (w != null) { w.loadUrl(url); return }
        val st = SpanjePravila.stanjeZaZaspanega(url)
        tab.spalniNaslov = st.naslov
        tab.spalniOdmik = st.odmik
        if (!st.imaShranjenoStanje) tab.shranjenoStanje = null
        tab.url = st.naslov
    }

    /** Ali kateri zavihek spi (za dnevnik in meritve). */
    fun steviloSpecih(): Int = tabs.count { it.spi }

    private fun zbudi(tab: TabModel): ChromiumEngineView {
        tab.webView?.let { return it }
        tab.spi = false
        val naslov = tab.spalniNaslov
        val odmik = tab.spalniOdmik
        val w = ustvariPogled(container.context)
        tab.webView = w
        tab.pogledSvez = false
        try {
            // Lastnik 9. 11. 2026: tudi obnovljen ali uspavan zavihek (prej shranjen z 0) dobi namizno sirino na TV.
            val sirina = KazalecPravila.sirinaStrani(tab.namiznaSirina, si.safeer.tv.os.Naprava.jeTelevizor(container.context))
            if (sirina > 0) {
                w.namiznaSirina = sirina
            }
            w.isDesktopMode = tab.isDesktop
            w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
            w.onResume()
            val obnovljeno = tab.shranjenoStanje?.let { !ObnovaPoSmrtiPravila.trebaNaloziti(w.restoreState(it)?.size) } == true
            if (!obnovljeno) w.loadUrl(naslov.ifBlank { SpletDomaca.naslov(container.context) })
            if (odmik > 0) {
                // Mesto branja obnovimo, ko je stran ze na zaslonu.
                w.postDelayed({
                    try { w.scrollTo(0, odmik) } catch (_: Exception) {}
                }, 900)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Zavihka ni bilo mogoce prebuditi: ${e.message}")
        }
        Log.i(TAG, "obnovljen zavihek: ${si.safeer.tv.os.Zasebno.zaDnevnik(naslov)}")
        return w
    }

    /**
     * Strojni sloj je hiter, a stane cel zaslon grafike. Ima ga naj samo zavihek, ki je na
     * zaslonu; drugim ga vzamemo in ga ob vrnitvi vrnemo.
     */
    /**
     * Brez lastnega sloja tudi za vidni zavihek (4. 11. 2026, 2 GB TV: Graphics 67 MB v glavnem procesu). WebView rise
     * prek funktorja v RenderThread neposredno; LAYER_TYPE_HARDWARE doda zunanji medpomnilnik velikosti pogleda (1080p
     * RGBA ~8 MB) in eno kopijo vec na sliko. Sloj ni bil namenski: preizkus DRM 21. 10. 2026 je pokazal, da nanj ne vpliva
     * (zapisnik). Klice se ob vsaki menjavi zavihka (ce je sloj kdo vklopil, ga izklopi).
     */
    private fun brezSloja(pogled: ChromiumEngineView) {
        try {
            if (pogled.layerType != android.view.View.LAYER_TYPE_NONE) pogled.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
        } catch (e: Exception) {
            Log.w(TAG, "Sloja ni bilo mogoce spremeniti: ${e.message}")
        }
    }

    /**
     * Ob hudi stiski s pomnilnikom sprostimo se predpomnilnik strani v pomnilniku (slike in
     * viri se po potrebi preberejo z diska). Vsebine, ki jo uporabnik gleda, to ne pokvari.
     */
    /** Predpomnilnik HTTP je skupen vsem pogledom procesa: dovolj je en zivi pogled. Brez zivega pogleda (vsi speci) ga ni mogoce pocistiti: false. */
    fun pocistiPredpomnilnik(): Boolean {
        for (tab in tabs) {
            val w = tab.webView ?: continue
            try { w.clearCache(true); return true } catch (_: Exception) {}
        }
        return false
    }

    /**
     * Neodvisni pregled 13. 12. 2026 (2a): ob brisanju zgodovine (s podatki) odprti zavihki ne ostanejo prijavljeni na zaslonu:
     * zgodovina pogleda se pobrise, zivi pogled se ponovno nalozi (piskotki so ze pobrisani), shranjeno stanje spečih se zavrze.
     */
    fun pocistiZavihke(ponovnoNalozi: Boolean) {
        for (tab in tabs) {
            tab.shranjenoStanje = null
            val w = tab.webView ?: continue
            try { w.clearHistory(); if (ponovnoNalozi) w.reload() } catch (_: Exception) {}
        }
    }

    fun sprostiPredpomnilnike() {
        for (tab in tabs) {
            try { tab.webView?.clearCache(false) } catch (_: Exception) {}
        }
        Log.i(TAG, "Predpomnilniki strani sproscen")
    }

    /** Ali kateri zavihek trenutno predvaja; tak ne zaspi. */
    fun oznaciPredvajanje(tabId: String?, predvaja: Boolean) {
        for (tab in tabs) if (tab.id == tabId) tab.predvaja = predvaja
    }

    // ------------------------------------------------------------------ smrt izrisovalnika

    /**
     * Izrisovalnik strani je umrl (sistemu je zmanjkalo pomnilnika ali pa se je stran sesula).
     * Tak pogled je po Androidovih pravilih neuporaben: zavrzemo ga in naredimo novega.
     * Aktivni zavihek stran znova nalozi, zavihek v ozadju pa gre spat - do tja, kjer je bil.
     */
    private fun obnoviPoSmrti(stari: ChromiumEngineView, sesul: Boolean) {
        val idx = tabs.indexOfFirst { it.webView === stari }
        if (idx < 0) {
            try { stari.destroy() } catch (_: Exception) {}
            return
        }
        val tab = tabs[idx]
        val naslov = when {
            tab.spi && tab.spalniNaslov.isNotBlank() -> tab.spalniNaslov
            !(stari.url ?: "").isNullOrBlank() && stari.url != PRAZNA -> stari.url!!
            else -> tab.url
        }
        val bilAktiven = tab.id == activeTabId

        // Ce ista stran podre izrisovalnik dvakrat zapored, je ne nalagamo znova: sicer se
        // brskalnik vrti v krogu sesutij. Namesto nje odpremo domaco stran.
        val zdaj = System.currentTimeMillis()
        val prej = zadnjaSmrt[tab.id]
        val ponovitev = prej != null && prej.first == naslov && (zdaj - prej.second) < PONOVITEV_MS
        zadnjaSmrt[tab.id] = naslov to zdaj
        val zaNalozit = ObnovaPoSmrtiPravila.cilj(naslov, ponovitev, SpletDomaca.naslov(container.context), PRAZNA)

        Log.w(TAG, "Izrisovalnik je umrl (${if (sesul) "sesutje" else "sistem je sprostil pomnilnik"}); " +
            (if (ponovitev) "stran se je sesula dvakrat, odpiram domaco stran: "
             else "obnavljam zavihek ") + si.safeer.tv.os.Zasebno.zaDnevnik(naslov))

        val odl = ObnovaPoSmrtiPravila.odlocitev(bilAktiven, ponovitev)
        // Zgodovino zavihka vzamemo iz starega pogleda, dokler ga se ne unicimo (navigacijski seznam je v procesu brskalnika, ne v izrisovalniku).
        val zgodovina = if (odl.zgodovinaIzStarega) Bundle().also { b ->
            try { stari.saveState(b) } catch (_: Exception) { b.clear() }
        }.takeIf { !it.isEmpty } else null

        try { (stari.parent as? ViewGroup)?.removeView(stari) } catch (_: Exception) {}
        try { stari.destroy() } catch (_: Exception) {}

        tab.url = zaNalozit
        // Shranjeno stanje bi zbudi() obnovilo z restoreState in znova nalozilo stran, ki je podrla izrisovalnik (zanka).
        if (odl.pocistiShranjeno) tab.shranjenoStanje = null

        if (bilAktiven) {
            val nov = ustvariPogled(container.context)
            KazalecPravila.sirinaStrani(tab.namiznaSirina, si.safeer.tv.os.Naprava.jeTelevizor(container.context))
                .takeIf { it > 0 }?.let { nov.namiznaSirina = it }
            tab.webView = nov
            // Stari pogled je ze odstranjen; skritih pojavnih oken (prijava) ne smemo tiho izgubiti.
            container.addView(nov)
            tab.spi = false
            if (zgodovina == null || ObnovaPoSmrtiPravila.trebaNaloziti(nov.restoreState(zgodovina)?.size)) nov.loadUrl(zaNalozit)
            // Daljinec: nov pogled se ni imel fokusa (brez tega krmili orodno vrstico).
            if (odl.fokus) try { nov.requestFocus() } catch (_: Exception) {}
            Log.i(TAG, "obnovljen zavihek po smrti rendererja: ${si.safeer.tv.os.Zasebno.zaDnevnik(zaNalozit)}")
        } else {
            // Zavihka v ozadju ne budimo: naj pocaka, da ga uporabnik res zeli.
            tab.webView = null
            tab.spi = true
            tab.pogledSvez = true
            tab.spalniNaslov = zaNalozit
            Log.i(TAG, "zamrznjen zavihek po smrti rendererja: ${si.safeer.tv.os.Zasebno.zaDnevnik(zaNalozit)}")
        }
        notifyUpdated()
    }

    // ------------------------------------------------------------------ ostalo

    fun closeTab(context: Context, tabId: String) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx == -1) return

        val tabToClose = tabs[idx]
        roki.remove(tabId)?.let(glavna::removeCallbacks)
        // Pregled lupine 5. 11. 2026: WebView najprej iz drevesa pogledov, nato destroy (Android: unicen pogled ne sme
        // ostati pripet - aktivni zavihek je bil se v vsebniku).
        tabToClose.webView?.let { wv -> (wv.parent as? ViewGroup)?.removeView(wv); wv.destroy() }
        Log.i(TAG, "zavrzen zavihek: ${si.safeer.tv.os.Zasebno.zaDnevnik(tabToClose.url)}")
        tabs.removeAt(idx)
        nedavni.remove(tabId)
        if (prejsnjiId == tabId) prejsnjiId = null

        if (tabs.isEmpty()) {
            createTab(context, SpletDomaca.naslov(context), true)
        } else if (activeTabId == tabId) {
            val nextIdx = if (idx < tabs.size) idx else tabs.size - 1
            switchTab(tabs[nextIdx].id)
        } else {
            notifyUpdated()
        }
    }

    fun closeAllTabs(context: Context) {
        container.removeAllViews()
        for (tab in tabs) {
            roki.remove(tab.id)?.let(glavna::removeCallbacks)
            tab.webView?.let { wv -> (wv.parent as? ViewGroup)?.removeView(wv); wv.destroy() }
            Log.i(TAG, "zavrzen zavihek: ${si.safeer.tv.os.Zasebno.zaDnevnik(tab.url)}")
        }
        tabs.clear()
        nedavni.clear()
        prejsnjiId = null
        container.removeAllViews()
        createTab(context, SpletDomaca.naslov(context), true)
    }

    fun getActiveTab(): TabModel? {
        return tabs.find { it.id == activeTabId } ?: tabs.firstOrNull()
    }

    fun getAllTabs(): List<TabModel> = tabs.toList()

    fun switchToNextTab() {
        if (tabs.size <= 1) return
        val curIdx = tabs.indexOfFirst { it.id == activeTabId }
        if (curIdx != -1) {
            val nextIdx = (curIdx + 1) % tabs.size
            switchTab(tabs[nextIdx].id)
        }
    }

    fun switchToPrevTab() {
        if (tabs.size <= 1) return
        val curIdx = tabs.indexOfFirst { it.id == activeTabId }
        if (curIdx != -1) {
            val prevIdx = if (curIdx - 1 < 0) tabs.size - 1 else curIdx - 1
            switchTab(tabs[prevIdx].id)
        }
    }

    private fun notifyUpdated() {
        onTabsUpdated(tabs.size, getActiveTab())
    }

    fun saveState(outState: Bundle) {
        val tabList = ArrayList<Bundle>()
        for (tab in tabs) {
            val b = Bundle()
            b.putString("id", tab.id)
            b.putString("url", tab.url)
            b.putString("title", tab.title)
            b.putBoolean("isDesktop", tab.isDesktop)
            if (!tab.spi && tab.webView != null) {
                val stanje = Bundle()
                try { tab.webView!!.saveState(stanje) } catch (_: Exception) {}
                if (!stanje.isEmpty) b.putBundle("shranjenoStanje", stanje)
            } else if (tab.shranjenoStanje != null) {
                b.putBundle("shranjenoStanje", tab.shranjenoStanje)
            }
            b.putString("spalniNaslov", tab.spalniNaslov)
            b.putInt("spalniOdmik", tab.spalniOdmik)
            b.putBoolean("jeAplikacija", tab.jeAplikacija)
            tabList.add(b)
        }
        outState.putParcelableArrayList("tabs", tabList)
        outState.putString("activeTabId", activeTabId)
    }

    /** Vrne false, ce ni obnovljen noben zavihek (takrat MainActivity odpre domaco stran). */
    fun restoreState(inState: Bundle): Boolean {
        val tabList = (if (Build.VERSION.SDK_INT >= 34) inState.getParcelableArrayList("tabs", Bundle::class.java)
            else @Suppress("DEPRECATION") inState.getParcelableArrayList<Bundle>("tabs")) ?: return false
        // Gledalca deljenega zaslona ne obnovimo (seja je koncana, kljuc ne velja vec): ProfilStraniPravila.obnoviZavihek.
        val obnovljivi = tabList.filter { ProfilStraniPravila.obnoviZavihek(it.getString("url"), it.getString("spalniNaslov")) }
        if (obnovljivi.isEmpty()) return false
        tabs.clear()
        for (b in obnovljivi) {
            val tab = TabModel(
                id = b.getString("id") ?: java.util.UUID.randomUUID().toString(),
                webView = null,
                url = b.getString("url") ?: "https://www.google.com",
                title = b.getString("title") ?: "Google",
                isDesktop = b.getBoolean("isDesktop"),
                spi = true,
                pogledSvez = true,
                shranjenoStanje = b.getBundle("shranjenoStanje"),
                spalniNaslov = b.getString("spalniNaslov") ?: "",
                spalniOdmik = b.getInt("spalniOdmik"),
                jeAplikacija = b.getBoolean("jeAplikacija")
            )
            tabs.add(tab)
        }
        activeTabId = inState.getString("activeTabId")?.takeIf { id -> tabs.any { it.id == id } } ?: tabs.firstOrNull()?.id
        notifyUpdated()
        return true
    }

    fun saveToFile(context: Context) {
        val b = Bundle()
        saveState(b)
        val parcel = android.os.Parcel.obtain()
        b.writeToParcel(parcel, 0)
        val bytes = parcel.marshall()
        parcel.recycle()
        // Parcel.marshall ostaja: stanje vsebuje gnezdene Bundle (zavihki), pretvorba v JSON ni majhna sprememba
        val file = java.io.File(context.filesDir, "tabs_state.bin")
        val zacasna = java.io.File(context.filesDir, "tabs_state.bin.tmp")
        try {
            // zapis v zacasno datoteko + rename: ob prekinitvi (onStop, kill) ostane stara datoteka cela
            java.io.FileOutputStream(zacasna).use { tok ->
                tok.write(bytes)
                tok.fd.sync()
            }
            if (!zacasna.renameTo(file)) zacasna.delete()
        } catch (_: Exception) {
            zacasna.delete()
        }
    }

    fun restoreFromFile(context: Context): Boolean {
        try {
            val file = java.io.File(context.filesDir, "tabs_state.bin")
            if (!file.exists()) return false
            val bytes = file.readBytes()
            val parcel = android.os.Parcel.obtain()
            parcel.unmarshall(bytes, 0, bytes.size)
            parcel.setDataPosition(0)
            val b = parcel.readBundle(TabManager::class.java.classLoader)
            parcel.recycle()
            if (b != null) return restoreState(b)
        } catch (_: Exception) {}
        return false
    }
}
