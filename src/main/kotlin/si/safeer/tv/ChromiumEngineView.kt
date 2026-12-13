package si.safeer.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.webkit.*

@SuppressLint("SetJavaScriptEnabled")
class ChromiumEngineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : WebView(context, attrs, defStyleAttr) {
    /** Zacetki zadnjih pojavnih oken te strani (PojavnaOknaMeja). */
    private val pojavnaOknaCasi = ArrayDeque<Long>()


    companion object {
        /**
         * Naloga 94: naslov dodatka, ki ga ta hip preverjamo ali ponujamo, in kdaj (elapsedRealtime) - eno okno naenkrat za vse
         * poglede, tudi pojavna. Naloga 100: zaklep, starejsi od [ZAKLEP_DODATKA_MS], ne velja (nit ali okno, ki ga ni sprostilo).
         */
        private val dodatekVTeku = java.util.concurrent.atomic.AtomicReference<Pair<String, Long>?>(null)
        private const val ZAKLEP_DODATKA_MS = 120_000L
        /** Naloga 100: odprto okno »Dodaj vir« in aktivnost, v kateri je - ob unicenju aktivnosti ga zapremo in zaklep sprostimo. */
        @Volatile private var dodatekOkno: java.lang.ref.WeakReference<android.app.AlertDialog>? = null
        @Volatile private var dodatekDejavnost: java.lang.ref.WeakReference<android.content.Context>? = null

        private fun zakleniDodatek(naslov: String): Boolean {
            val zdaj = android.os.SystemClock.elapsedRealtime()
            val prej = dodatekVTeku.get()
            if (prej != null && zdaj - prej.second in 0 until ZAKLEP_DODATKA_MS) return false
            return dodatekVTeku.compareAndSet(prej, naslov to zdaj)
        }

        private fun sprostiDodatek() { dodatekVTeku.set(null); dodatekOkno = null; dodatekDejavnost = null }
        /**
         * Cas zadnje tipke daljinca (tudi ukazov s telefona, ki gredo skozi dispatchKeyEvent). Most
         * `triggerNativeTap` je dosegljiv vsaki strani; brez te meje bi stran sama sprozila prave
         * dotike (npr. na gumb v tujem iframu). Dovolimo en dotik kratko po tipki.
         */
        @Volatile private var zadnjaTipka = 0L
        /**
         * Zunanji pregled 3. 11. 2026: stran je lahko pred nasim skriptom zamenjala window.SafeerBridge in tako prejela zeton.
         * Ob zacetku dokumenta (pred skriptami strani) zato most v glavnem okvirju zaklenemo: lastnost postane nespremenljiva
         * in objekt zamrznjen. Zeton je zdaj na pogled in se zamenja ob vsaki novi strani ([zetonDotika]).
         */
        internal const val ZAKLEP_MOSTU_JS = """(function(){try{if(window.top!==window)return;var b=window.SafeerBridge;if(!b)return;
try{Object.freeze(b);}catch(e){}Object.defineProperty(window,'SafeerBridge',{value:b,writable:false,configurable:false});}catch(e){}})();"""
        /**
         * Pregled Groka 5. 11. 2026 (najdbi 1 in 10): tv_spatial.js tece v svetu strani (evaluateJavascript) in sele pri 35 %
         * nalaganja - stran je pred njim lahko prepisala getBoundingClientRect, elementFromPoint, contains ali Date.now in
         * izbrala tocko pravega dotika. Ob zacetku dokumenta glavnega okvirja (pred skriptami strani) izvirnike shranimo v
         * zamrznjen objekt v nespremenljivi lastnosti. Ime je zasedeno tudi, ce kaj manjka (null), da ga stran ne ponaredi.
         * Neodvisni pregled 5. 11. 2026 (najdbi 5 in 7): tudi izvirna defineProperty, getOwnPropertyDescriptor, focus,
         * activeElement, control in type (izvozi, polje za datoteko); ime ima nakljucni del pogleda ([nonceIzvirnikov],
         * [izvirnikiJs]), opisnik je brez prototipa.
         * Tretji neodvisni pregled 5. 11. 2026 (N5): tudi most SafeerBridge in njegova metoda triggerNativeTap (most, tap) -
         * Object.freeze na mostu Java ni dokazan, tv_spatial.js zato window.SafeerBridge ne bere vec; disabled za polje datoteke.
         */
        internal const val IZVIRNIKI_JS = """(function(){'use strict';try{if(window.top!==window)return;}catch(e){return;}var I=null,M=null,T=null;try{M=window.SafeerBridge||null;T=(M&&typeof M.triggerNativeTap==='function')?M.triggerNativeTap:null;if(!T)M=null;}catch(e){M=null;T=null;}try{var R=Reflect.apply,gd=Object.getOwnPropertyDescriptor;var g=function(o,k){var d=gd(o,k);return d&&d.get;};var r=DOMRectReadOnly.prototype;I=Object.freeze({apply:R,gbcr:Element.prototype.getBoundingClientRect,efp:Document.prototype.elementFromPoint,contains:Node.prototype.contains,tag:g(Element.prototype,'tagName'),src:g(HTMLIFrameElement.prototype,'src'),rl:g(r,'left'),rt:g(r,'top'),rw:g(r,'width'),rh:g(r,'height'),now:Performance.prototype.now,perf:performance,dp:Object.defineProperty,gopd:gd,ctl:g(HTMLLabelElement.prototype,'control'),typ:g(HTMLInputElement.prototype,'type'),fokus:HTMLElement.prototype.focus,akt:g(Document.prototype,'activeElement'),dis:g(HTMLInputElement.prototype,'disabled'),most:M,tap:T});}catch(e){I=null;}try{Object.defineProperty(window,'__safeer_izvirniki_'+'__SAFEER_NONCE_IZVIRNIKOV__',{__proto__:null,value:I,writable:false,configurable:false,enumerable:false});}catch(e){}})();"""

        /** IZVIRNIKI_JS z nakljucnim delom imena tega pogleda (isti niz dobi tv_spatial.js, SpletVarnostPravila.vstaviNonce). */
        internal fun izvirnikiJs(nonce: String): String = IZVIRNIKI_JS.replace(SpletVarnostPravila.NONCE_IZVIRNIKOV_MESTO, nonce)
        private const val DOTIK_PO_TIPKI_MS = 1500L

        fun oznaciTipko() {
            zadnjaTipka = SystemClock.uptimeMillis()
            zadnjeDejanje = zadnjaTipka
            zagonDejanje.oznaci(zadnjaTipka)
        }

        /**
         * Uporabnikovo dejanje, ki je lahko klik (tipka OK, dotik): samo kratko po njem sme stran odpreti drugo aplikacijo
         * (namera). Za razliko od [zadnjaTipka] se ne porabi. Oglas ob nalaganju strani tako ne odpre trgovine sam.
         */
        @Volatile private var zadnjeDejanje = 0L

        /** Isto dejanje, vendar se po uspesnem zunanjem zagonu porabi (eno dejanje odpre najvec eno aplikacijo). */
        private val zagonDejanje = SpletVarnostPravila.PorabljivoDejanje()

        /** Katerakoli tipka ali premik prsta: samo kratko po njem sme stran skriti ali pokazati vrstico brskalnika. */
        @Volatile private var zadnjiVnos = 0L

        fun oznaciVnos() { zadnjiVnos = SystemClock.uptimeMillis() }

        internal fun msOdDejanja(): Long = zagonDejanje.msOd(SystemClock.uptimeMillis())

        internal fun msOdVnosa(): Long = maxOf(zadnjiVnos, zadnjeDejanje).let { if (it == 0L) Long.MAX_VALUE else SystemClock.uptimeMillis() - it }

        /** En dotik na tipko: po uporabi se dovoljenje porabi. */
        @Synchronized
        internal fun porabiDotik(): Boolean {
            val t = zadnjaTipka
            if (t == 0L || SystemClock.uptimeMillis() - t > DOTIK_PO_TIPKI_MS) return false
            zadnjaTipka = 0L
            return true
        }


        const val MOBILE_USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        const val CHROME_ANDROID_USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        const val SMART_TV_USER_AGENT = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/8.2 Chrome/106.0.5249.126 TV Safari/537.36"
        @Volatile private var googleUaPredpomnjen: String? = null

        /** Googlove strani in prijava: privzeti WebView kot Chrome na Androidu (glej [GooglePravila.uaBrezWebView]). */
        fun googleUa(c: Context): String = googleUaPredpomnjen ?: (try {
            GooglePravila.uaBrezWebView(android.webkit.WebSettings.getDefaultUserAgent(c))
        } catch (_: Exception) { CHROME_ANDROID_USER_AGENT }).also { googleUaPredpomnjen = it }
        private val nastavitveniDnevnik = java.util.concurrent.atomic.AtomicInteger(0)
        private val medijskiDnevnik = java.util.concurrent.atomic.AtomicInteger(0)
        private val lastDashChannel = java.util.concurrent.atomic.AtomicReference("")

        /**
         * Naprava z dotikom (Safeer OS Tablet brez Safeer Mobile Browserja): vgrajeni brskalnik se
         * vede kot mobilni - User-Agent Chroma za Android (tablicne strani), obicajna povecava, pravi
         * YouTube namesto youtube.com/tv in brez navigacije z daljincem (lastnik, 22. 9. 2026).
         */
        fun naDotik(c: Context): Boolean = !si.safeer.tv.os.Naprava.jeTelevizor(c)

        /** Po gostitelju (GooglePravila.youtubeNaTv): notyoutube.com ali youtube.com.zlo.test ni YouTube. */
        fun rewriteYoutubeForTv(url: String): String = GooglePravila.youtubeNaTv(url)
    }

    var isDesktopMode: Boolean = false
        set(value) {
            field = value
            settings.userAgentString = if (value) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
            settings.useWideViewPort = value
            settings.loadWithOverviewMode = value
        }

    /**
     * Temni nacin strani. Lastnik 28. 10. 2026 (Facebook na TV): nas temni slog CSS je ugibal po imenih razredov in
     * stran pobarval napol (bela glava, temen obrazec, siv napis na temnem) - »takega kontrasta in izgleda ni vesel
     * nihce«. Kjer WebView zna, zato temni Chromium sam (algoritmicno, kot »temne spletne vsebine« v Chromu; strani
     * z lastnim temnim videzom dobijo prefers-color-scheme: dark), slog CSS pa ostane samo za starejse WebViewe.
     */
    var isDarkMode: Boolean = true
        set(value) {
            field = value
            nastaviNativnoTemno(value)
        }

    /** Ali WebView temni strani sam ([isDarkMode] potem ne vstavlja sloga CSS). */
    val nativnoTemno: Boolean by lazy {
        try {
            androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.ALGORITHMIC_DARKENING)
        } catch (_: Throwable) { false }
    }

    private fun nastaviNativnoTemno(temno: Boolean) {
        if (!nativnoTemno) return
        try { androidx.webkit.WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, temno) } catch (_: Throwable) {}
    }

    /**
     * Pogled, ki mora biti mobilni tudi na televizorju: spletni predvajalnik Safeer Media (SpletniIgralec)
     * kaze samo video strani, zato potrebuje obicajno stran z videom - ne youtube.com/tv, ki odpre svoj
     * domaci zaslon in ga daljinec na tem skritem pogledu ne upravlja.
     */
    var mobilniPogled = false
    val dotik: Boolean get() = mobilniPogled || naDotik(context)

    /**
     * Siroka postavitev za spletne vire iz Safeer Media: stran dobi sirino [namiznaSirina] (npr.
     * 1280) kot na racunalniku in se pomanjsa na zaslon. Pri 960 tockah televizorja je vecina
     * strani v postavitvi za tablico - ogromne ikone in spodnja vrstica, ki prekrije vsebino
     * (21. 9. 2026, rtvslo.si/radio). 0 = obicajno, kot vse ostale strani.
     */
    var namiznaSirina = 0
        set(v) {
            field = v
            if (v <= 0 || namiznaSkripta) return
            namiznaSkripta = true
            val js = namiznaJs(v)
            try {
                if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
                    dodajSkriptZacetka(js, setOf("*"))
            } catch (_: Exception) {}
        }
    private var namiznaSkripta = false

    /** Povecava, pri kateri je stran sirine [namiznaSirina] cela na zaslonu (v odstotkih). */
    private fun namiznaPovecava(): Int {
        val d = resources.displayMetrics
        val sirinaDp = (if (width > 0) width else d.widthPixels) / d.density
        return (sirinaDp * 100 / namiznaSirina).toInt().coerceIn(30, 100)
    }

    // Lastnik 9. 11. 2026: velja za vse strani na TV; strani z identiteto Android (Googlova prijava, mobilni pogled), YouTube
    // za TV (SMART-TV) in nas pregledovalnik PDF ostanejo v svoji postavitvi - isto kot KazalecPravila.brezSirine.
    private fun namiznaJs(w: Int) = """(function(){if(/Android|SMART-TV/.test(navigator.userAgent)||!/^https?:$/.test(location.protocol)||
        location.hostname==='${PdfPregledovalnik.GOSTITELJ}')return;var c='width=$w';function s(){var m=document.querySelector('meta[name="viewport"]');
        if(!m){if(!document.head)return;m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}
        if(m.content!==c)m.content=c;}s();var o=new MutationObserver(s);o.observe(document.documentElement,{childList:true,subtree:true});
        document.addEventListener('DOMContentLoaded',function(){s();setTimeout(function(){o.disconnect();s();},3000);});})();"""

    var onProgressUpdate: ((Int) -> Unit)? = null
    var onUrlChanged: ((String) -> Unit)? = null

    /**
     * Slepi pregled TV2 (F1): nov DOKUMENT glavnega okvirja (onPageStarted, po preusmeritvah onPageFinished), NE
     * history.pushState/replaceState in #sidro (doUpdateVisitedHistory). Samo na tem brskalnik samodejno izbere nacin
     * kazalec/puscice; stran ga brez tipke daljinca ne more preklopiti.
     */
    var onNovDokument: ((String) -> Unit)? = null
    private var novDokumentCaka = false

    /** PDF pregledovalnik prosi za prenos izvirnika (url, userAgent). */
    var onPdfPrenos: ((String, String?) -> Unit)? = null
    /** Pregledovalnik PDF preda fokus brskalniku ("gor" = naslovna vrstica). */
    var onPdfFokusVen: ((String) -> Unit)? = null
    /** Stran odpira izbiro datotek (<input type=file>); MainActivity zazene sistemski izbirnik (4. 11. 2026). */
    var onIzbiraDatotek: ((ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean)? = null
    /** Sistemski izbirnik je odprt: zavihek ne sme zaspati (SpanjePravila.zaspi), sicer se datoteka nima kam vrniti. */
    @Volatile var cakaIzbiroDatotek: Boolean = false
    /**
     * En sam primerek mostu: applyUserAgentForUrl ga ob vsaki navigaciji znova doda (tudi v
     * onPageStarted), Chromium pa ob istem predmetu ne naredi nic - nov primerek bi staro vezavo
     * na odprti strani razveljavil ("most.shrani is not a function").
     */
    private val pdfMost by lazy { PdfPregledovalnik.Most(context, { url, ua -> onPdfPrenos?.invoke(url, ua) }, { smer -> onPdfFokusVen?.invoke(smer) }) }
    var onTitleChanged: ((String) -> Unit)? = null
    var onSecurityChanged: ((Boolean) -> Unit)? = null
    var onPageLoaded: ((String, String) -> Unit)? = null
    /** Ukaz strogo omejene zacetne strani Safeer OS. */
    var onSpletSporocilo: ((SpletMostPravila.Ukaz) -> Unit)? = null
    var onFullscreenToggled: ((View?, WebChromeClient.CustomViewCallback?) -> Unit)? = null

    /**
     * Stran je zahtevala novo okno. MainActivity zanj pripravi skrit zavihek in vrne true,
     * kadar je okno prevzel. Naslova se ne poznamo - zato okno dobi vratarja spodaj.
     */
    /** Most SafeerPdf je dodan za naslednje nalaganje (samo nas pregledovalnik PDF). */
    private var pdfMostDodan = false

    /**
     * Novo okno strani: sporocilo, ali je bila uporabnikova kretnja, href povezave pod fokusom/dotikom (ali null),
     * pogled, ki je okno odprl, in ali je preprecevanje pojavnih oken vklopljeno.
     */
    var naPojavnoOkno: ((android.os.Message, Boolean, String?, WebView, Boolean) -> Boolean)? = null

    /**
     * Stran je poklicala window.close(). Lastnik 30. 10. 2026: Googlova prijava (claude.ai) je obstala na
     * praznem »accounts.google.com/gsi/transform« - okno je odgovor poslalo strani, ki ga je odprla, in se
     * hotelo zapreti, brskalnik pa zapiranja ni poznal.
     */
    var naZapriOkno: ((ChromiumEngineView) -> Unit)? = null

    /**
     * Vratar pojavnega okna. Nastavljen je samo na pogledu, ki ga je dobilo novo okno: pove
     * mu prvi naslov, kamor okno pelje, vratar pa odgovori, ali sme tja. Dokler vratar ne
     * odgovori, se v tem pogledu ne nalozi nic.
     */
    var vratarPojavnega: ((String) -> Boolean)? = null

    /**
     * Paket aplikacije, ki je ta zavihek odprla z VIEW https (AplikacijaPovezave.izvor); null za uporabnikove zavihke.
     * TV 2. 11. 2026: po prijavi v aplikacijo Claude ni bilo poti nazaj - glavno navigacijo na naslov, ki ga odpre
     * natanko ta aplikacija, ji predamo (kot Chrome z App Links).
     */
    var izvornaAplikacija: String? = null
    /** Nalozene strani od namere aplikacije. 0: njen naslov in preusmeritve se se nalagajo - tega ne vracamo (zanka). */
    var izvorNalozenihStrani = 0
    val izvorZacetek: Boolean get() = izvorNalozenihStrani == 0
    /** Zavihek je nastal za namero aplikacije: po predaji se zapre. */
    var izvorNovZavihek = false
    /** Namera aplikacije, iz katere je ta pogled (tudi pojavno okno prijave iz njega): po predaji se zaprejo vsi. */
    var izvorSeja: String? = null
    /** Zadnji naslov (ne koren), ki ga odpre izvor in ga aplikacija ni prevzela: gumb in Nazaj ga poskusita znova. */
    var izvorZadnjiNaslov: String? = null
    /** MainActivity: preda naslov aplikaciji (paket, naslov); true, ce jo je aplikacija prevzela. */
    var naPredajAplikaciji: ((String, String) -> Boolean)? = null

    /**
     * Izrisovalnik strani je umrl. Prvi argument je ta pogled, drugi pove, ali je slo za
     * sesutje strani ali za to, da je sistem sprostil pomnilnik. Nastavi ga TabManager.
     */
    var naSmrtIzrisovalnika: ((ChromiumEngineView, Boolean) -> Unit)? = null

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    /** Zeton dotika tega pogleda za trenutno stran (nov ob vsaki strani glavnega okvirja); samo v besedilu nasega skripta. */
    @Volatile internal var zetonDotika: String = SpletVarnostPravila.novZeton()
        private set
    /** IZVIRNIKI_JS je registriran ob zacetku dokumenta: samo tedaj tv_spatial.js zaupa lastnosti __safeer_izvirniki_*. */
    @Volatile internal var izvirnikiRegistrirani = false
        private set
    /**
     * Nakljucni del imena izvirnikov (__safeer_izvirniki_<n>) TRENUTNEGA dokumenta glavnega okvirja.
     * Peti slepi pregled 5. 11. 2026 (N5): prej enak za ves pogled - stran ga je prebrala (Object.getOwnPropertyNames) in ga
     * poznala v vseh poznejsih dokumentih. Zdaj ga ob vsaki navigaciji glavnega okvirja zamenjamo (nova registracija
     * skripta zacetka dokumenta, stara odstranjena - [registrirajIzvirnike]); aplikacija zaupa samo imenu dokumenta, ki je
     * nastal po zadnji registraciji. Ce dokument kljub temu dobi drugo ime (navigacija se je zacela pred registracijo),
     * izvirnikov ni in pravih dejanj ni (varna napaka).
     */
    @Volatile internal var nonceIzvirnikov: String = ""
        private set
    /** Ime izvirnikov prejsnjega dokumenta - samo za preverbo zive kopije v istem dokumentu (N8, [vrniPrejsnjoStran]). */
    @Volatile internal var nonceIzvirnikovPrej: String = ""
        private set
    /** Ime, ki ga dobi naslednji dokument (zadnja registracija). */
    private var nonceIzvirnikovNaslednji: String = ""
    private var izvirnikiRocaj: androidx.webkit.ScriptHandler? = null
    /**
     * Drugi skripti zacetka dokumenta v vrstnem redu registracije (izvor, rocaj). Izvirniki morajo teci PRED njimi:
     * protiadblock.js ovije Element.prototype.getBoundingClientRect (ovoj klice Function.prototype.apply, ki ga lahko prepise
     * stran) - izvirniki, zajeti za njim, bi bili ponarejeni (peti slepi pregled, N5; preizkus tv_peti_pregled_test.js).
     * Ob novi registraciji izvirnikov zato znova registriramo tudi te, v istem vrstnem redu.
     */
    private class SkriptZacetka(val js: String, val izvori: Set<String>, var rocaj: androidx.webkit.ScriptHandler?)
    private val skriptiZacetka = ArrayList<SkriptZacetka>()

    /** Skript zacetka dokumenta za izvirniki (vrstni red ostane tudi ob menjavi imena izvirnikov). */
    private fun dodajSkriptZacetka(js: String, izvori: Set<String>) {
        // Lint RequiresFeature (tv-izdaja 6. 11. 2026, 3 nova opozorila): klicatelji so ze za preverbo, ta velja tudi za nove.
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val h = androidx.webkit.WebViewCompat.addDocumentStartJavaScript(this, js, izvori)
            skriptiZacetka += SkriptZacetka(js, izvori, h)
        }
    }

    /**
     * Nova registracija IZVIRNIKI_JS z novim imenom (peti slepi pregled, N5): odstrani vse skripte zacetka dokumenta,
     * registrira izvirnike in nato ostale v prejsnjem vrstnem redu. Dokumenti, ki ze tecejo, obdrzijo svoje.
     *
     * CodeRabbit 6. 11. 2026: ce je dodajanje izvirnikov vrglo izjemo, se ostali skripti (zaklep mostu, GPC, protiadblock,
     * youtube_zacetek) niso registrirali vec do konca pogleda - naslednji klic jih je spet samo odstranil. Zdaj se ostali
     * registrirajo vedno; ime naslednjega dokumenta je novo tudi ob napaki, zato ga nima noben dokument in tv_spatial.js
     * izvirnikov ne najde (prava dejanja zavrne - varna napaka, kot doslej).
     */
    private fun registrirajIzvirnike(): Boolean {
        val n = SpletVarnostPravila.novNonce()
        // Brez DOCUMENT_START_SCRIPT ni izvirnikov (prej je preverbo naredil samo klicatelj; lint RequiresFeature).
        if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) return false
        try { izvirnikiRocaj?.remove() } catch (_: Exception) {}
        izvirnikiRocaj = null
        for (sk in skriptiZacetka) { try { sk.rocaj?.remove() } catch (_: Exception) {}; sk.rocaj = null }
        nonceIzvirnikovNaslednji = n
        val izvirniki = try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
                izvirnikiRocaj = androidx.webkit.WebViewCompat.addDocumentStartJavaScript(this, izvirnikiJs(n), setOf("*"))
            izvirnikiRocaj != null
        } catch (e: Exception) {
            android.util.Log.w("SafeerSplet", "izvirniki: registracija ni uspela (${e.javaClass.simpleName})")
            false
        }
        // Ostali vedno, tudi ce izvirnikov ni (dodajSkriptZacetka in ta zanka imata vsak svojo preverbo za lint).
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) for (sk in skriptiZacetka) {
            try { sk.rocaj = androidx.webkit.WebViewCompat.addDocumentStartJavaScript(this, sk.js, sk.izvori) }
            catch (e: Exception) { android.util.Log.w("SafeerSplet", "skript zacetka: ponovna registracija ni uspela (${e.javaClass.simpleName})") }
        }
        return izvirniki
    }
    /**
     * Nakljucni del imen izvozov tv_spatial.js za trenutno stran (nov ob vsaki strani, kot [zetonDotika]): stran imen pred
     * nasim skriptom ne pozna in jih ne more zasesti (neodvisni pregled 5. 11. 2026, najdba 6).
     */
    @Volatile internal var nonceIzvozov: String = SpletVarnostPravila.novNonce()
        private set
    /**
     * Tretji neodvisni pregled 5. 11. 2026 (N8): onPageStarted brez novega dokumenta (prenos, odgovor 204) zamenja zeton in
     * nonce, v dokumentu pa tece se kopija skripta s prejsnjima. Prejsnji par hranimo; ce je v dokumentu ziva kopija s
     * prejsnjim nonce, se tv_spatial.js ne namesti drugic, aplikacija pa se vrne na ta par ([vrniPrejsnjoStran]).
     */
    @Volatile internal var nonceIzvozovPrej: String = ""
        private set
    @Volatile private var zetonDotikaPrej: String = ""
    /**
     * Isti dokument ima zivo kopijo skripta s prejsnjim nonce (UserScriptManager.injectOnPageFinished): nazaj na njen par.
     * Cetrti slepi pregled 5. 11. 2026 (N-B): nova stran je nonce prejsnje prebrala (Object.getOwnPropertyNames) in sama
     * postavila zastavico s tem imenom - aplikacija ji je vrnila prejsnji zeton (orakelj) in daljinca ni namestila. Zdaj samo,
     * ce kopija na nakljucen [izziv] vrne odtis PREJSNJEGA zetona ([odgovor], TvTipke.zivaKopijaVelja); sicer prejsnji par
     * pozabimo (skript se namesti z novim parom, brez preverbe prejsnjega nonce).
     */
    internal fun vrniPrejsnjoStran(nonce: String, odgovor: String?, izziv: String): Boolean {
        val velja = SpletVarnostPravila.jeNonce(nonce) && nonce == nonceIzvozovPrej && zetonDotikaPrej.length >= 32 &&
            TvTipke.zivaKopijaVelja(odgovor, zetonDotikaPrej, izziv)
        if (!velja) {
            nonceIzvozovPrej = ""
            zetonDotikaPrej = ""
            nonceIzvirnikovPrej = ""
            return false
        }
        zetonDotika = zetonDotikaPrej
        nonceIzvozov = nonceIzvozovPrej
        // Isti dokument: izvirniki so pod imenom prejsnje strani (N5).
        if (SpletVarnostPravila.jeNonce(nonceIzvirnikovPrej)) nonceIzvirnikov = nonceIzvirnikovPrej
        return true
    }
    /** Pogled je ze pokazal namig za kazalec na tej strani (zeton strani) - namig najvec enkrat na stran. */
    @Volatile internal var namigKazalcaZa: String = ""
    /** Strogo narascajoc stevec tipk daljinca za dokaz tipke (TvTipke.ukazTipke, najdba 5: starejsi par ne velja vec). */
    private val stevecTipk = java.util.concurrent.atomic.AtomicLong(0L)
    internal fun naslednjaTipka(): Long = stevecTipk.incrementAndGet()
    private val jsBridge = SafeerWebAppInterface(context, this)
    private val spletMost = object {
        @JavascriptInterface
        fun sporocilo(json: String?) {
            val ukaz = json?.let(SpletMostPravila::razcleni) ?: return
            // Klic pride z WebView niti. URL preverimo sele na glavni niti, neposredno pred dejanjem,
            // zato navigacija, ki je medtem zapustila zacetno stran, most takoj zapre.
            post {
                if (!SpletMostPravila.jeDovoljenIzvor(url)) {
                    android.util.Log.w("SafeerAndroid", "Zavrnjen ukaz z zunanje strani.")
                    return@post
                }
                onSpletSporocilo?.invoke(ukaz)
            }
        }
    }
    private var scriptNavGen = 0
    private var earlyScriptNavGen = -1
    private var finishedScriptNavGen = -1

    /** C6: vsaka nova navigacija (loadUrl, nazaj/naprej/osvezi, povezava, onPageStarted) unici zeton; zakasnela stran napake se potem ne nalozi. */
    private val napakaZeton = StranNapakeOmrezja.Zeton()

    override fun goBack() { napakaZeton.nova(); super.goBack() }
    override fun goForward() { napakaZeton.nova(); super.goForward() }
    override fun reload() { napakaZeton.nova(); super.reload() }
    override fun goBackOrForward(steps: Int) { napakaZeton.nova(); super.goBackOrForward(steps) }

    init {
        // H56: izpis merilnika shouldInterceptRequest v logcat (oznaka SafeerPerf); brez naslovov.
        PresuMerilnik.izpis = { android.util.Log.i("SafeerPerf", it) }
        PresuMerilnik.vklopljen = AbStikala.stikala.presuVklop   // privzeto izklopljen (stikalo presu=on)
        nastaviNativnoTemno(isDarkMode)  // privzeta vrednost ne gre skozi setter
        setupSettings()
        setupClients()
        si.safeer.tv.os.LahkiWebViewPool.prijavi(this)     // naloga 64: izrisovalnik koncamo samo brez zivih WebView-jev
    }

        fun setOnScrollChanged(callback: ((Int, Int) -> Unit)?) {
            jsBridge.onScrollCallback = callback
        }

        fun setOnChromeHidden(callback: ((Boolean) -> Unit)?) {
            jsBridge.onChromeHidden = callback
        }

    fun applyDarkMode(enable: Boolean) {
        isDarkMode = enable
        UserScriptManager.injectDarkModeToggle(this, enable)
    }

    /** V androidx.webkit 1.11 je ta zastavica se oznacena kot interna; podporo preverimo prej. */
    @Suppress("RestrictedApi")
    private fun brezGlaveRequestedWith() {
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
    }

    private fun setupSettings() {
        // Pregled 3. 11. 2026 (2 GB TV): strojna plast je zunanji medpomnilnik velikosti pogleda (1080p ~8 MB) tudi za
        // nevidne poglede - brez nje; od 4. 11. 2026 tudi vidni zavihek (TabManager.brezSloja), WebView rise prek funktorja.
        setLayerType(View.LAYER_TYPE_NONE, null)
        overScrollMode = View.OVER_SCROLL_NEVER
        isHapticFeedbackEnabled = false
        isScrollbarFadingEnabled = true
        scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY
        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        // Piskotki tretjih strani le tam, kjer jih potrebuje prijava ali placilo (glej applyUserAgentForUrl).
        // Soglasij (YouTube SOCS/CONSENT) ne vsiljujemo vec: format se spreminja, stran vprasa sama enkrat.
        cm.setAcceptThirdPartyCookies(this, false)

        // 1. Strip X-Requested-With header to bypass Google OAuth WebView block
        try {
            brezGlaveRequestedWith()
        } catch (_: Exception) {}

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // WebSQL (opusceno v API 35): stari WebView na Androidu 9-14 ga se podpira, strani ga lahko rabijo.
            @Suppress("DEPRECATION") setDatabaseEnabled(true)
            // Brskalnik sprejema naslove od drugod (Link, telefon): dostop do datotecnega sistema ostane
            // izklopljen. Nase strani v file:///android_asset delujejo tudi tako (WebSettings.setAllowFileAccess).
            allowFileAccess = false
            allowContentAccess = true
            // Samodejno predvajanje: na dotik le po uporabnikovem dotiku; na televizorju dovoljeno, ker
            // sinteticni klik daljinca za Chromium ni uporabnikova gesta (YouTube TV sicer ne zacne).
            mediaPlaybackRequiresUserGesture = dotik
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Nova okna sprejemamo (lastna logika pojavnih oken), samodejnih brez klika pa ne.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            useWideViewPort = !AbStikala.stikala.wideIzklop
            loadWithOverviewMode = !AbStikala.stikala.wideIzklop
            textZoom = 100
            // Po blokadi gostitelja eMudhra do ponovnega zagona brez predpomnilnika
            cacheMode = if (EmudhraRevocations.imaBlokiraneGostitelje()) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            userAgentString = abNamiznaUa()
            // Televizor (2 GB): brez pripravljanja vsebine izven vidnega obmocja.
            offscreenPreRaster = BrowserMemoryPolicy.za(context).predRaster
            safeBrowsingEnabled = true
        }

        setInitialScale(100)

        addJavascriptInterface(jsBridge, "SafeerBridge")
        // SafeerPdf samo za nas pregledovalnik PDF ([applyUserAgentForUrl]).

        try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                // Izvirniki metod za tv_spatial.js pred vsemi drugimi skripti (IZVIRNIKI_JS, pregled Groka 5. 11. 2026).
                // Peti slepi pregled (N5): ime izvirnikov se menja ob vsaki strani (registrirajIzvirnike v onPageStarted).
                if (registrirajIzvirnike()) {
                    nonceIzvirnikov = nonceIzvirnikovNaslednji
                    izvirnikiRegistrirani = true
                }
                dodajSkriptZacetka(UserScriptManager.GPC_AND_DNT_JS,
                    setOf("*")
                )
                dodajSkriptZacetka(UserScriptManager.FORCE_UNMUTE_JS,
                    setOf(
                        "https://*.youtube.com",
                        "https://youtube.com",
                        "https://*.googlevideo.com"
                    )
                )
                // SponsorBlock: zahteva samo iz glavnega okvirja YouTuba (SpletVarnostPravila.sponzorZahteva, pregled 5. 11. 2026).
                if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    androidx.webkit.WebViewCompat.addWebMessageListener(this, "SafeerSporocila", setOf("https://youtube.com", "https://*.youtube.com")) { _, sporocilo, izvor, glavniOkvir, _ ->
                        SpletVarnostPravila.sponzorZahteva(sporocilo.data, glavniOkvir, izvor.toString())?.let { poisciSponzorje(it) }
                    }
                }
                // Most dotika zaklenjen pred skriptami strani (ZAKLEP_MOSTU_JS, pregled 3. 11. 2026).
                dodajSkriptZacetka(ZAKLEP_MOSTU_JS, setOf("*"))
                // Stran ne sme zaznati blokatorja oglasov: splosna skripta pred skriptami strani (assets/protiadblock.js).
                UserScriptManager.protiAdblockJs(context).takeIf { it.isNotEmpty() }?.let { js ->
                    dodajSkriptZacetka(js, setOf("*"))
                }
                // YouTube brez cakanja na oglas: mora teci pred skriptami strani (assets/youtube_zacetek.js).
                UserScriptManager.youtubeZacetekJs(context).takeIf { it.isNotEmpty() }?.let { js ->
                    dodajSkriptZacetka(js,
                        setOf(
                            "https://*.youtube.com",
                            "https://youtube.com",
                            "https://*.youtube-nocookie.com",
                            "https://youtube-nocookie.com"
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        isFocusable = true
        isFocusableInTouchMode = true
        // JS spatial nav owns D-Pad. Native WebView focus would land on the page's own chrome.
        settings.setNeedInitialFocus(false)
    }

    /** Stran za prijavo ali placilo po splosnih oznakah v naslovu (ne po imenu strani). */
    private fun jePrijavaAliPlacilo(url: String): Boolean =
        Regex("""(?i)(^|[/.?&=_-])(login|log-in|signin|sign-in|signon|oauth2?|openid|sso|auth|authorize|account|accounts|checkout|payment|payments|pay|3ds|acs)([/.?&=_-]|$)""").containsMatchIn(url.substringAfter("://"))

    /**
     * Pogled je unicen (zaprt zavihek, sproscen izrisovalnik). Chromium na unicenem pogledu ob
     * nastavljanju User-Agenta ali mostu JS ne vrne napake, ampak ustavi ves proces (SIGTRAP), Android
     * pa nato ponudi odstranitev posodobitev WebViewa. Zato po unicenju ne nastavljamo nicesar vec.
     */
    @Volatile
    private var uniceno = false
    /** Zaporedna ponovna nalaganja ob preusmeritvi ali novi identiteti (zascita pred zanko, SpletVarnostPravila). */
    private var ponovnihNalaganj = 0
    private var zacetekOknaNalaganj = 0L

    /** Za klicatelje (TabManager.zamrzni): na unicenem pogledu ne klicemo nicesar (dnevnik TV 28. 10.: evaluateJavascript). */
    val jeUniceno: Boolean get() = uniceno

    /**
     * Posnetek, ki ga uporabnik odpre s strani YouTuba (dotik na zadetek, naslednji posnetek), zacne sam. Na dotik je
     * za predvajanje sicer potreben dotik; stran posnetka pa se nalozi kot nova stran (assets/youtube_zacetek.js) in
     * dotik s prejsnje strani zanjo ne velja. Naslov, ki ga odpre aplikacija (obnovljen zavihek, povezava od drugod),
     * ostane pri pravilu dotika - zvok se ne zacne sam od sebe.
     */
    private var youtubeSamodejno = false

    /** Tece obravnava navigacije strani (shouldOverrideUrlLoading): loadUrl od tam ni naslov »od zunaj«. */
    private var vNavigacijiStrani = false

    /**
     * Naloga 94: ponudi dodatek Stremio z naslovom manifesta [naslov] (iz [si.safeer.tv.os.OsPravila.naslovDodatka]) v Moje vire.
     * Ista pot kot rocno dodajanje v Mojih virih: manifest mora odgovoriti ([si.safeer.tv.os.Stremio.preveriObVnosu], naloga 57d),
     * nato [si.safeer.tv.os.MedijskiViri.dodajDodatek] in pregled kanalov v ozadju. Nikoli brez potrditve. [sicerNalozi]: neposreden
     * klik na .../manifest.json - ce to ni dodatek, se naslov nalozi kot doslej.
     */
    /** [poKretnji]: navigacija je imela uporabnikovo kretnjo (klik na Install); sicer je privzeta izbira Preklici. */
    private fun ponudiDodatek(view: WebView?, vnos: String, sicerNalozi: String?, poKretnji: Boolean = true) {
        val ctx = context
        val glavna = android.os.Handler(android.os.Looper.getMainLooper())
        val naslov = si.safeer.tv.os.MedijskiViri.preveriDodatek(si.safeer.tv.os.MedijskiViri.STREMIO, vnos).first ?: return
        // En pritisk OK na povezavi prozi navigacijo dvakrat (sinteticni Enter + tipka sama), stran pa jo lahko ponovi:
        // za isti naslov samo eno preverjanje ali okno naenkrat (tudi ce ga je sprozilo pojavno okno, ki se zapre).
        if (!zakleniDodatek(naslov)) return
        dodatekDejavnost = java.lang.ref.WeakReference(ctx)
        fun ze(n: String) = si.safeer.tv.os.MedijskiViri.vsi(ctx).any {
            // Webtor rezerva: dodatek s poverilnico je shranjen kot nadomestek - primerjamo nadomestka.
            it.tip == si.safeer.tv.os.MedijskiViri.STREMIO &&
                si.safeer.tv.os.Stremio.osnova(it.naslov) == si.safeer.tv.os.Stremio.osnova(si.safeer.tv.os.SkrivnostiPravila.vNadomestek(n)) }
        if (ze(naslov)) {
            sprostiDodatek()
            android.util.Log.i("SafeerOsMedia", "Splet: dodatek ze med viri")
            android.widget.Toast.makeText(ctx, R.string.os_mediji_dodatek_ze, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        Thread({
            // Naloga 100: zaklep se sprosti tudi, ce nit pade, preden preda delo glavni niti.
            var predano = false
            try {
                si.safeer.tv.os.Stremio.pripravi(ctx)
                // Pregled S1: dodatek s poverilnico se preveri z nadomestkom - pravi naslov ne gre v nobeno datoteko nastavitev
                // (ime in zasebnost manifesta se zapiseta pod nadomestkom). Ce sifriranje ne uspe, ga ne preverimo (in ne shranimo).
                val preverjen = if (si.safeer.tv.os.SkrivnostiPravila.skrivnaPredponaDodatka(naslov) != null)
                    si.safeer.tv.os.SkrivniDodatki.zavaruj(ctx, naslov) else naslov
                val koda = if (preverjen == null) 0 else try { si.safeer.tv.os.Stremio.preveriObVnosu(preverjen) } catch (_: Exception) { 0 }
                val ime = if (koda == 200 && preverjen != null) (try { si.safeer.tv.os.Stremio.manifest(preverjen)?.ime } catch (_: Exception) { null }) else null
                predano = glavna.post { try {
                val dejavnost = ctx as? android.app.Activity
                if (dejavnost == null || dejavnost.isFinishing || dejavnost.isDestroyed) { sprostiDodatek(); return@post }
                android.util.Log.i("SafeerOsMedia", "Splet: dodatek, manifest koda=$koda, neposreden=${sicerNalozi != null}")
                if (koda != 200) {
                    sprostiDodatek()
                    // Neposreden klik na manifest.json, ki ni dodatek (ali ne odgovori): stran se odpre kot doslej.
                    if (sicerNalozi != null) { view?.loadUrl(sicerNalozi); return@post }
                    android.widget.Toast.makeText(ctx, if (koda > 0) ctx.getString(R.string.os_mediji_streznik_ne_odgovarja, koda)
                        else ctx.getString(R.string.os_mediji_streznik_ne_odgovarja_brez), android.widget.Toast.LENGTH_LONG).show()
                    return@post
                }
                var dodano = false
                fun dodaj() {
                    if (dodano) return
                    dodano = true
                    if (ze(naslov)) {
                        android.widget.Toast.makeText(ctx, R.string.os_mediji_dodatek_ze, android.widget.Toast.LENGTH_SHORT).show()
                        return
                    }
                    // Webtor rezerva: dodatek s poverilnico se shrani samo sifriran (null = sifriranje ni uspelo).
                    val v = si.safeer.tv.os.MedijskiViri.dodajDodatek(ctx, si.safeer.tv.os.MedijskiViri.STREMIO, naslov, "")
                    if (v == null) {
                        android.widget.Toast.makeText(ctx, R.string.os_mediji_dodatek_ni_shranjen, android.widget.Toast.LENGTH_LONG).show()
                        return
                    }
                    // Kot v Mojih virih (GlasbaActivity.shraniDodatek): kanale novega dodatka preverimo v ozadju.
                    si.safeer.tv.os.PregledKanalov.zacni(ctx.applicationContext, v.naslov, rocno = false, jeSeznam = false)
                    android.widget.Toast.makeText(ctx, R.string.os_mediji_dodatek_dodano, android.widget.Toast.LENGTH_SHORT).show()
                }
                try {
                    android.app.AlertDialog.Builder(ctx)
                        .setTitle(ctx.getString(R.string.os_mediji_dodatek_vprasanje, ime?.takeIf { it.isNotBlank() } ?: android.net.Uri.parse(naslov).host.orEmpty()))
                        // Webtor rezerva: naslov z zetonom ali kljucem ne na zaslon (»https://webtor.io/…/stremio/manifest.json«).
                        .setMessage(si.safeer.tv.os.SkrivnostiPravila.zaPrikaz(naslov))
                        .setPositiveButton(R.string.os_mediji_dodatek_ujet_dodaj) { _, _ -> dodaj() }
                        .setNegativeButton(android.R.string.cancel, null)
                        .create().apply {
                            // Daljinec: fokus je na Dodaj; OK sprozi gumb, ki ima fokus (naloga 100: na Preklici preklice), Nazaj
                            // preklice. Tipk na ravni okna ne prestrezamo.
                            // CodeRabbit 9. 11. 2026: brez kretnje (preusmeritev v 5 s po nepovezani tipki) fokus na Preklici -
                            // nehoten OK ne doda vira.
                            setOnShowListener {
                                getButton(if (poKretnji) android.app.AlertDialog.BUTTON_POSITIVE else android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
                            }
                            setOnDismissListener { sprostiDodatek() }
                            dodatekOkno = java.lang.ref.WeakReference(this)
                            show()
                        }
                } catch (_: Exception) { sprostiDodatek() }
            } catch (_: Throwable) { sprostiDodatek() } }
            } catch (_: Throwable) {
                // Napaka pred predajo (npr. Stremio.pripravi): zaklep sprosti finally.
            } finally {
                if (!predano) sprostiDodatek()
            }
        }, "safeer-dodatek").apply { isDaemon = true }.start()
    }

    override fun destroy() {
        // Naloga 100: aktivnost odhaja (zaprtje ali sprememba nastavitev) - okno »Dodaj vir« zapremo, zaklep sprostimo.
        val a = context as? android.app.Activity
        if (a != null && (a.isFinishing || a.isChangingConfigurations) && dodatekDejavnost?.get() === a) {
            try { dodatekOkno?.get()?.dismiss() } catch (_: Throwable) { }
            sprostiDodatek()
        }
        if (!uniceno) android.util.Log.i("SafeerRam", "unicen WebView: ChromiumEngineView")
        if (!uniceno) si.safeer.tv.os.LahkiWebViewPool.odjavi(this)
        uniceno = true
        super.destroy()
    }

    /**
     * User-Agent, ki ga dobi [url] - isto pravilo kot v [applyUserAgentForUrl], brez spreminjanja nastavitev. TV 1. 11. 2026:
     * menjava identitete med navigacijo (Gmail »Sign in«: workspace.google.com -> accounts.google.com) sesuje WebView 153.
     */
    private fun uaZaUrl(url: String): String {
        // Cetrti slepi pregled 5. 11. 2026 (N-A): identiteta po sirokem pravilu (GooglePravila.googleIdentiteta), Google nacin
        // (brez zascite) samo za izrecne gostitelje (GooglePravila.jeGoogle) - obe pravili morata biti enaki tukaj in v
        // applyUserAgentForUrl, sicer naloziZNovoIdentiteto nalaga v zanki.
        if (GooglePravila.googleIdentiteta(url)) {
            // Ista identiteta za vse Googlove strani in prijavo (menjava med navigacijo sesuje WebView 153).
            return googleUa(context)
        }
        return when {
            GooglePravila.chromeAndroidStran(url) -> googleUa(context)
            dotik -> CHROME_ANDROID_USER_AGENT
            GooglePravila.youtubeZaTv(url) -> SMART_TV_USER_AGENT
            else -> abNamiznaUa()
        }
    }

    /** Namizni UA; A/B stikalo ua= (AbStikala, samo adb setprop) ga za meritev zamenja. */
    private fun abNamiznaUa(): String = when (AbStikala.stikala.ua) {
        "android" -> CHROME_ANDROID_USER_AGENT
        "tv" -> SMART_TV_USER_AGENT
        else -> DESKTOP_USER_AGENT
    }

    private fun applyUserAgentForUrl(url: String) {
        if (uniceno) return
        try {
            removeJavascriptInterface("SafeerAndroid")
            if (SpletMostPravila.jeDovoljenIzvor(url)) addJavascriptInterface(spletMost, "SafeerAndroid")
        } catch (_: Exception) {}
        // Testni telefon 9. 11. 2026: window.SafeerPdf je videla vsaka stran in vsak okvir tujega izvora (prstni odtis
        // uporabnikov Safeerja). Most dobi samo nas pregledovalnik PDF; klici so se vedno vezani na zeton.
        try {
            removeJavascriptInterface("SafeerPdf")
            pdfMostDodan = PdfPregledovalnik.jePregledovalnik(url)
            if (pdfMostDodan) addJavascriptInterface(pdfMost, "SafeerPdf")
        } catch (_: Exception) {}
        // Most SafeerBridge domaco stran preveri sam, na glavni niti tik pred dejanjem (SafeerWebAppInterface.naDomaci):
        // zastavica, postavljena tu, je veljala tudi za stari dokument in za about:blank (zunanji pregled 8. 10. 2026).
        val host = try { Uri.parse(url).host?.lowercase() ?: "" } catch (_: Exception) { "" }
        val isGoogle = UserScriptManager.isGoogleDomain(url)

        // Prijava, placilo in pravi bancni strezniki: piskotki tretjih strani in samodejna okna
        // (OAuth, 3-D Secure). Drugod ne - manj sledenja in manj nezelenih oken.
        val prijava = isGoogle || mobilniPogled || jePrijavaAliPlacilo(url) || ThreatBlockEngine.isRealBankHost(host)
        try { CookieManager.getInstance().setAcceptThirdPartyCookies(this, prijava) } catch (_: Exception) {}
        settings.javaScriptCanOpenWindowsAutomatically = prijava
        if (isGoogle) {
            try {
                removeJavascriptInterface("SafeerBridge")
            } catch (_: Exception) {}
            settings.textZoom = 100
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            // Prijava: Chrome na Androidu z resnicno razlicico WebViewa (GooglePravila.uaBrezWebView) + brez glave
            // X-Requested-With (brezGlaveRequestedWith). 2. 11. 2026 17:19 je Google Safari na Macu zavrnil (»ta brskalnik
            // morda ni varen«); uvoz YouTuba se na istem TV s Chrome na Androidu prijavi (lastnik 17:20: moznost b).
            // Zgodovina: Safari je 30. 10. deloval (claude.ai), namizni Chrome 1. 11. zavrnjen.
            settings.userAgentString = googleUa(context)
            // CodeRabbit 9. 11. 2026: brez tega je Googlova stran obdrzala namizno povecavo prejsnje strani.
            setInitialScale(KazalecPravila.zacetnaPovecava(namiznaSirina, false, true, 100))
            // Lastnik 1. 11. 2026 10:50: setUserAgentMetadata je na TV (Android 11, WebView) sesul TV Browser (SIGTRAP v
            // libwebviewchromium, AwSettings.setUserAgentMetadataFromMap) ob kliku »Prijava« na Gmailu. Client Hints zato
            // ne nastavljamo vec (funkcija odstranjena).
            return
        } else {
            try {
                addJavascriptInterface(jsBridge, "SafeerBridge")
            } catch (_: Exception) {}
        }

        // Po gostitelju (zunanji pregled 2. 11. 2026): prej je zadoscal niz »youtube.com« kjerkoli v gostitelju ali naslovu.
        val isYoutubeTv = GooglePravila.youtubeZaTv(url)
        // Televizor: siroka postavitev, namizni pogled in predvajanje brez dotika so pravilni
        // povsod. Prej so te nastavitve dobile samo nastete strani, kar je pomenilo, da je
        // brskalnik delal dobro tam, kjer smo stran poznali - zdaj jih dobi vsaka.
        settings.useWideViewPort = !AbStikala.stikala.wideIzklop
        settings.loadWithOverviewMode = !AbStikala.stikala.wideIzklop
        val brezSirine = KazalecPravila.brezSirine(dotik, isYoutubeTv,
            GooglePravila.googleIdentiteta(url) || GooglePravila.chromeAndroidStran(url), PdfPregledovalnik.jePregledovalnik(url),
            url.startsWith("http://") || url.startsWith("https://"))
        // C2 (2.1.242): stran v sirini 1280 je na TV ~75 %; uporabnik izbere povecavo besedila, privzeto 100 (videz kot doslej).
        settings.textZoom = BesediloVelikostPravila.zaStran(BesediloNastavitve.stopnja(context), brezSirine)
        setInitialScale(KazalecPravila.zacetnaPovecava(namiznaSirina, brezSirine, false, if (namiznaSirina > 0) namiznaPovecava() else 100))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        @Suppress("DEPRECATION") settings.setDatabaseEnabled(true)
        settings.mediaPlaybackRequiresUserGesture = dotik && !mobilniPogled && !youtubeSamodejno
        settings.setNeedInitialFocus(false)
        // Mesane vsebine kot v Chromu: skripte in okvirji po http v strani https so prepovedani,
        // slike, zvok in video pa se nalozijo (Chromium jih po moznosti nadgradi na https).
        // NEVER_ALLOW je na televizorju pobral sicer veljavne slike (npr. sličice na YouTube TV).
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.userAgentString = when {
            // Googlova stran zunaj Google nacina (Gmail, Drive, storage.googleapis.com ...): ista identiteta kot prej, zascita ostane.
            GooglePravila.googleIdentiteta(url) -> googleUa(context)
            // claude.ai, anthropic.com, Cloudflare preverjanje: kot Googlova prijava (GooglePravila.chromeAndroidStran),
            // brez setUserAgentMetadata (SIGTRAP na TV 1. 11. 2026). X-Requested-With je izklopljen za vse (brezGlaveRequestedWith).
            GooglePravila.chromeAndroidStran(url) -> googleUa(context)
            dotik -> CHROME_ANDROID_USER_AGENT
            isYoutubeTv -> SMART_TV_USER_AGENT
            else -> abNamiznaUa()
        }
        if (dotik && namiznaSirina <= 0) setInitialScale(0)
    }


    override fun loadUrl(url: String) {
        napakaZeton.nova()
        // Tedenski pregled 4. 11. 2026 (UXSS): javascript:/data: z loadUrl bi tekel v izvoru odprte strani.
        if (SpletVarnostPravila.skriptniNaslov(url)) return
        if (PdfPregledovalnik.jeLokalni(url)) {
            // PDF z naprave: ne nalaga ga WebView (content:// mu ni dovoljen), ampak nas pregledovalnik.
            PdfPregledovalnik.odpriLokalno(context, this, Uri.parse(url), null)
            return
        }
        val sanitized = UrlSanitizer.sanitize(url)
        val target = if (dotik) YoutubeNaDotik.prevedi(sanitized) else rewriteYoutubeForTv(sanitized)
        if (!vNavigacijiStrani) youtubeSamodejno = false
        applyUserAgentForUrl(target)
        val privacyHeaders = mapOf("Sec-GPC" to "1", "DNT" to "1")
        super.loadUrl(target, privacyHeaders)
    }

    override fun loadUrl(url: String, additionalHttpHeaders: Map<String, String>) {
        napakaZeton.nova()
        if (SpletVarnostPravila.skriptniNaslov(url)) return
        if (PdfPregledovalnik.jeLokalni(url)) {
            // PDF z naprave: ne nalaga ga WebView (content:// mu ni dovoljen), ampak nas pregledovalnik.
            PdfPregledovalnik.odpriLokalno(context, this, Uri.parse(url), null)
            return
        }
        val sanitized = UrlSanitizer.sanitize(url)
        val target = if (dotik) YoutubeNaDotik.prevedi(sanitized) else rewriteYoutubeForTv(sanitized)
        if (!vNavigacijiStrani) youtubeSamodejno = false
        applyUserAgentForUrl(target)
        val combinedHeaders = additionalHttpHeaders.toMutableMap()
        combinedHeaders["Sec-GPC"] = "1"
        combinedHeaders["DNT"] = "1"
        super.loadUrl(target, combinedHeaders)
    }

    class SafeerWebAppInterface(private val context: Context, private val webView: WebView) {
        var onScrollCallback: ((Int, Int) -> Unit)? = null
        var onChromeHidden: ((Boolean) -> Unit)? = null

        /**
         * Ali je ZDAJ v pogledu domaca stran brskalnika (brave_home.html). Most je dosegljiv vsaki strani in vsakemu
         * okvirju, klici pa pridejo z niti mostu. Zato naslov preberemo na glavni niti (WebView ga drugje ne da) - pri
         * dejanjih v isti nalogi na glavni niti tik pred dejanjem ([naDomaciZdaj]), pri branju ([naDomaci]) s cakanjem
         * najvec 1 s. Prej je zastavica ob zacetku navigacije veljala tudi za stari dokument in za about:blank (zunanji
         * pregled kode 8. 10. 2026).
         */
        private fun naDomaci(ime: String): Boolean {
            val ok = try {
                if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) naDomaciZdaj()
                else java.util.concurrent.FutureTask { naDomaciZdaj() }.also { webView.post(it) }
                    .get(1, java.util.concurrent.TimeUnit.SECONDS)
            } catch (_: Exception) {
                false
            }
            if (!ok) android.util.Log.w("SafeerBridge", "Zavrnjen klic $ime() z zunanje strani.")
            return ok
        }

        /** Samo na glavni niti. */
        private fun naDomaciZdaj(): Boolean = SpletVarnostPravila.jeDomacaBrskalnika(webView.url)

        /** Dejanje mostu na glavni niti, a samo ce je v pogledu se vedno domaca stran. */
        private fun naDomaciNaGlavni(ime: String, dejanje: () -> Unit) {
            (context as? android.app.Activity)?.runOnUiThread {
                if (naDomaciZdaj()) dejanje() else android.util.Log.w("SafeerBridge", "Zavrnjen klic $ime() z zunanje strani.")
            }
        }

        // Neodvisni pregled 5. 11. 2026 (kot telefon d6cd2ec): sponsorSegments ni vec na SafeerBridge - vidi ga vsak okvir
        // strani YouTube (tudi okvir oglasa) in je sprozal poljubno poizvedb SponsorBlock. Zahteva gre po SafeerSporocila
        // (addWebMessageListener) samo iz glavnega okvirja z izvorom YouTuba ([poisciSponzorje]).

        /** Skript daljinca (tv_spatial.js) sporoci drsenje; vrstico skrije/pokaze samo kratko po uporabnikovem vnosu (oglas ne). */
        @android.webkit.JavascriptInterface
        fun onScrollChanged(direction: Int, scrollY: Int) {
            if (msOdVnosa() > SpletVarnostPravila.ZAGON_PO_DEJANJU_MS) return
            (context as? android.app.Activity)?.runOnUiThread {
                onScrollCallback?.invoke(direction, scrollY)
            }
        }

        /** Ni dosegljiv iz strani (brez @JavascriptInterface): oglas bi lahko skril naslovno vrstico. Nase strani ga ne klicejo. */
        fun setChromeHidden(hidden: Boolean) {
            (context as? android.app.Activity)?.runOnUiThread {
                onChromeHidden?.invoke(hidden)
            }
        }

        // Zunanji pregled 3. 11. 2026: onMedijskaZahteva in forceAudioOn odstranjena - nasi skripti ju ne klicejo vec,
        // most pa vidi vsak okvir strani (tuj okvir bi DashPrevzem podtaknil naslov in glave s piskotki tujega gostitelja).
        // Seznam dovoljenih metod: tests/preveri_mostove.py.

        @android.webkit.JavascriptInterface
        fun getUiLanguage(): String {
            return UiText.language
        }

        // Neodvisni pregled 4. 11. 2026: kot telefon - cilj obrezan, prazen (ali null iz strani) zavrnjen.
        @android.webkit.JavascriptInterface
        fun navigate(url: String?) {
            val cilj = SpletVarnostPravila.ciljNavigacije(url) ?: return
            naDomaciNaGlavni("navigate") { webView.loadUrl(cilj) }
        }

        /** Polje na domaci strani: isti razresevalnik kot vrstica z naslovom (naslov ali iskanje). */
        @android.webkit.JavascriptInterface
        fun isci(vnos: String, iskalnik: String?) {
            val izbran = SmartOmnibox.Iskalnik.values().firstOrNull { it.oznaka == iskalnik && it != SmartOmnibox.Iskalnik.GOOGLE }
            naDomaciNaGlavni("isci") {
                val ma = context as? MainActivity
                if (ma != null) ma.performNavigation(vnos, izbran)
                else SmartOmnibox.razresi(context, vnos, izbran ?: SmartOmnibox.iskalnik(context))?.let { webView.loadUrl(it.url) }
            }
        }

        @android.webkit.JavascriptInterface
        fun getHomeTiles(): String {
            if (!naDomaci("getHomeTiles")) return "[]"
            return try {
                HomeTilesStore.toJson(context)
            } catch (_: Exception) {
                "[]"
            }
        }

        @android.webkit.JavascriptInterface
        fun openHomeTilesEditor() {
            val act = context as? android.app.Activity ?: return
            naDomaciNaGlavni("openHomeTilesEditor") {
                HomeTilesStore.showEditor(act) { reloadHome() }
            }
        }

        @android.webkit.JavascriptInterface
        fun addHomeTile() {
            val act = context as? android.app.Activity ?: return
            naDomaciNaGlavni("addHomeTile") {
                HomeTilesStore.showTileForm(act, null) { created ->
                    val tiles = HomeTilesStore.load(act)
                    tiles.add(created)
                    HomeTilesStore.save(act, tiles)
                    reloadHome()
                }
            }
        }

        private fun reloadHome() {
            webView.post {
                webView.loadUrl(SpletDomaca.naslov(context))
            }
        }

        @android.webkit.JavascriptInterface
        fun triggerNativeTap(x: Float, y: Float, zeton: String?): Boolean {
            // Vrne, ali je dotik sprejet: ce ne, stran klikne sama (natanko en klik, tv_spatial.js SAFEER_EN_KLIK).
            // Najprej zeton (3. 11. 2026): klic tujega okvirja brez njega ne sme porabiti dovoljenja tipke OK.
            val pricakovan = (webView as? ChromiumEngineView)?.zetonDotika ?: ""
            if (!SpletVarnostPravila.zetonVelja(zeton, pricakovan)) {
                android.util.Log.w("SafeerBridge", "Zavrnjen triggerNativeTap brez zetona (tuj okvir ali skript strani).")
                return false
            }
            if (!porabiDotik()) {
                android.util.Log.w("SafeerBridge", "Zavrnjen triggerNativeTap brez tipke daljinca.")
                return false
            }
            val aktivnost = context as? android.app.Activity ?: return false
            // Neodvisni pregled 5. 11. 2026 (najdba 2): dotik tece asinhrono na niti UI. Ce je od klica minilo predolgo ali je
            // pogled medtem nalozil drugo stran (nov zeton), dotika ni - stran bi vmes lahko premaknila tuj okvir pod tocko.
            val casKlica = SystemClock.uptimeMillis()
            val zetonKlica = pricakovan
            aktivnost.runOnUiThread {
                try {
                    val odKlica = SystemClock.uptimeMillis() - casKlica
                    val zetonZdaj = (webView as? ChromiumEngineView)?.zetonDotika ?: ""
                    if (!SpletVarnostPravila.dotikSeVelja(odKlica, zetonKlica, zetonZdaj)) {
                        android.util.Log.w("SafeerBridge", "Zavrnjen pozen triggerNativeTap (" + odKlica + " ms ali nova stran).")
                        return@runOnUiThread
                    }
                    // Tretji neodvisni pregled 5. 11. 2026 (N3): med klicem in dotikom tece koda strani. Tik pred dotikom skript
                    // cilj preveri znova z izvirniki (_safeer_preveri_cilj, dokaz tipke in nakljucen izziv); dotik samo z
                    // odtisom zetona te strani (TvTipke.ciljVelja). Preostanek: stran lahko cilj premakne se med tem odgovorom
                    // in dotikom (dve sporocili med nitjo UI in izrisovalnikom).
                    val c = webView as? ChromiumEngineView ?: return@runOnUiThread
                    val izziv = TvTipke.novIzziv()
                    c.evaluateJavascript(TvTipke.ukazTipke(c.zetonDotika, c.nonceIzvozov, c.naslednjaTipka()) +
                        TvTipke.izvoz(c.nonceIzvozov, "_safeer_preveri_cilj") + "('$izziv');") { o ->
                        try {
                            if (!TvTipke.ciljVelja(o, zetonKlica, izziv, "dotik") || c.zetonDotika != zetonKlica) {
                                android.util.Log.w("SafeerBridge", "Zavrnjen triggerNativeTap: cilj se je spremenil pred dotikom.")
                                return@evaluateJavascript
                            }
                            // getScale je opuscen od API 17, a edini sinhroni vir povecave; dela na vseh razlicicah.
                            @Suppress("DEPRECATION") val scale = webView.scale
                            val vx = x * scale
                            val vy = y * scale
                            // Pregled Gemini 2. 11. 2026: dotik samo znotraj vidnega pogleda (tocka izven ni klik na element).
                            if (!SpletVarnostPravila.dotikVPogledu(vx, vy, webView.width, webView.height)) return@evaluateJavascript
                            val downTime = SystemClock.uptimeMillis()
                            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, vx, vy, 0)
                            val up = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, vx, vy, 0)
                            webView.dispatchTouchEvent(down)
                            webView.dispatchTouchEvent(up)
                            down.recycle()
                            up.recycle()
                        } catch (_: Exception) {}
                    }
                } catch (_: Exception) {}
            }
            return true
        }
    }

    /**
     * ⏭ SponsorBlock: stran YouTube sporoci ID videa po SafeerSporocila (samo glavni okvir), aplikacija v ozadju poisce
     * sponzorske odseke (po predponi zgoscene vrednosti, brez ID-ja) in jih vrne strani. Glavna nit.
     */
    private fun poisciSponzorje(id: String) {
        if (!SponsorBlockSettings.isEnabled(context)) return
        if (!UserScriptManager.isYouTubeUrl(url)) return
        com.safeer.threatfeed.SponsorBlock.fetchAsync(id) { segments ->
            val error = com.safeer.threatfeed.SponsorBlock.lastError
            android.util.Log.i("SafeerSponsorBlock", "video $id: ${segments.size} odsekov za preskok" + if (error.isEmpty()) "" else " ($error)")
            post {
                if (UserScriptManager.isYouTubeUrl(url)) {
                    evaluateJavascript(com.safeer.threatfeed.SponsorBlock.applyScript(id, segments), null)
                }
            }
        }
    }

    /** Prosojna slika 1x1 namesto privzetega plakata za video. */
    private val prazenPlakat: android.graphics.Bitmap by lazy {
        android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888).also {
            it.eraseColor(android.graphics.Color.TRANSPARENT)
        }
    }

    private fun setupClients() {
        webChromeClient = object : WebChromeClient() {
            // WebView pred zacetkom predvajanja sam narise svoj privzeti plakat:
            // siva ploskev z ogromnim gumbom za predvajanje cez cel zaslon. Na YouTubu
            // se pokaze ob vsakem prehodu na naslednji video v mesanici. Vrnemo prazno
            // (prosojno) sliko, da ostane vidno ozadje strani.
            override fun getDefaultVideoPoster(): android.graphics.Bitmap? = prazenPlakat

            // Brez tega WebView izbiro datotek tiho preklice in nalaganje na strani ne dela (do 4. 11. 2026, kot telefon).
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null || fileChooserParams == null) return false
                return try { onIzbiraDatotek?.invoke(filePathCallback, fileChooserParams) ?: false } catch (_: Exception) { false }
            }

            // Okna JavaScripta: privzeti WebChromeClient jih tiho preklice, zato jih
            // narisemo sami -- sicer prijave in potrditve na straneh ne delujejo.
            override fun onJsAlert(
                view: android.webkit.WebView?,
                url: String?,
                message: String?,
                result: android.webkit.JsResult?
            ): Boolean = JsOkna.alert(view, url, message, result)

            override fun onJsConfirm(
                view: android.webkit.WebView?,
                url: String?,
                message: String?,
                result: android.webkit.JsResult?
            ): Boolean = JsOkna.confirm(view, url, message, result)

            override fun onJsPrompt(
                view: android.webkit.WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: android.webkit.JsPromptResult?
            ): Boolean = JsOkna.prompt(view, url, message, defaultValue, result)

            override fun onJsBeforeUnload(
                view: android.webkit.WebView?,
                url: String?,
                message: String?,
                result: android.webkit.JsResult?
            ): Boolean = JsOkna.predZapustitvijo(view, url, message, result)

            override fun onCloseWindow(window: WebView?) {
                super.onCloseWindow(window)
                val pogled = (window as? ChromiumEngineView) ?: this@ChromiumEngineView
                naZapriOkno?.invoke(pogled)
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                if (resultMsg == null) return false
                // Lastnik 27. 10. 2026: zanka pojavnih oken je TV napolnila do OutOfMemoryError - nad mejo nobenega pogleda.
                if (!PojavnaOknaMeja.dovoli(pojavnaOknaCasi, android.os.SystemClock.uptimeMillis())) {
                    android.util.Log.i("SafeerRam", "pojavno okno zavrnjeno: prevec v kratkem casu")
                    return false
                }
                // Uporabnikov klik sam po sebi ni razlog za novo okno: strani s filmi porabijo
                // prav prvi klik na predvajalnik in z njim odprejo oglas. Zato ne gledamo, ali
                // je bil klik, in tudi ne, na kateri strani smo - pomembno je edino, KAM okno
                // pelje. Tega izvemo sele, ko okno dobi svoj pogled, zato ga preda naprej
                // MainActivity, ki mu nastavi vratarja.
                // Izklopljeno preprecevanje (meni) gre isto pot z obicajnim vedenjem brskalnika. Testni telefon 9. 11. 2026:
                // okno v lastnem pogledu (transport.webView = this) je WebView zavrnil z IllegalArgumentException
                // »Parent WebView cannot host its own popup window« - klik na target=_blank je sesul brskalnik.
                val preprecevanje = PojavnaOknaNastavitve.jeVklopljeno(context)
                // Lastnik 4. 11. 2026: povezava, ki jo je uporabnik kliknil (href pod fokusom ali dotikom), loci kliknjeno
                // povezavo target=_blank od window.open oglasa ob kliku na predvajalnik (SpletVarnostPravila.pojavnoOkno).
                val povezava = try {
                    view?.hitTestResult?.takeIf { it.type == WebView.HitTestResult.SRC_ANCHOR_TYPE }?.extra
                } catch (_: Exception) { null }
                return naPojavnoOkno?.invoke(resultMsg, isUserGesture, povezava, this@ChromiumEngineView, preprecevanje) ?: false
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                onProgressUpdate?.invoke(newProgress)
                if (newProgress >= 35 && earlyScriptNavGen != scriptNavGen) {
                    earlyScriptNavGen = scriptNavGen
                    // Vgrajeni PDF pregledovalnik ima svoje smerne tipke in videz; skript brskalnika ne dobi.
                    view?.let { if (!PdfPregledovalnik.jePregledovalnik(it.url)) UserScriptManager.injectEarlyScript(it, it.url) }
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                if (!title.isNullOrEmpty()) {
                    onTitleChanged?.invoke(title)
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                customView = view
                customViewCallback = callback
                onFullscreenToggled?.invoke(view, callback)
            }

            override fun onHideCustomView() {
                customView = null
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
                onFullscreenToggled?.invoke(null, null)
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                callback?.invoke(origin, false, false)
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val origin = request.origin?.toString() ?: ""
                val resources = request.resources.orEmpty().filter {
                    it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                }.toTypedArray()
                // #region agent log
                SafeerDbg.log(
                    "H29",
                    "ChromiumEngineView.kt:perm",
                    "permission request",
                    org.json.JSONObject()
                        .put("origin", origin.take(140))
                        .put("res", resources.joinToString(","))
                )
                // #endregion
                val grantNow = Runnable {
                    try {
                        if (resources.isEmpty()) {
                            request.deny()
                            return@Runnable
                        }
                        request.grant(resources)
                        try {
                            this@ChromiumEngineView.evaluateJavascript(
                                """
                                (function(){
                                    try {
                                        if (window._safeer_app_bg) return;
                                        try { if (sessionStorage.getItem('safeer_app_bg') === '1') return; } catch (eBg) {}
                                        window._safeer_medij_drm_ok = true;
                                        window._safeer_medij_drm_at = Date.now();
                                        if (window._safeerSiteAgent) {
                                            window._safeerSiteAgent.onDrm();
                                        } else if (window._safeer_medij_want_play) {
                                            var v = window._safeer_medij_player_el || document.querySelector('video');
                                            var r = v ? v.getBoundingClientRect() : {width:0,height:0};
                                            if (v && v.paused && (v.videoWidth||0) >= 320 && v.readyState >= 2) {
                                                try { v.muted = false; v.volume = 1.0; } catch (e0) {}
                                                try { v.play(); } catch (e1) {}
                                            }
                                        }
                                        if (window._safeerDbg) {
                                            var vv = window._safeer_medij_player_el || document.querySelector('video');
                                            var rr = vv ? vv.getBoundingClientRect() : {width:0,height:0};
                                            window._safeerDbg('H101','ChromiumEngineView.kt:drm','play after drm',{
                                                hasV:!!vv, paused:vv?!!vv.paused:true, rs:vv?vv.readyState:-1,
                                                vw:vv?(vv.videoWidth||0):0, w:Math.round(rr.width||0)
                                            });
                                        }
                                    } catch (e) {}
                                })();
                                """.trimIndent(),
                                null
                            )
                        } catch (_: Exception) {}
                        // #region agent log
                        SafeerDbg.log(
                            "H29",
                            "ChromiumEngineView.kt:perm",
                            "permission granted",
                            org.json.JSONObject()
                                .put("origin", origin.take(140))
                                .put("res", resources.joinToString(","))
                                .put("ui", android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
                        )
                        // #endregion
                    } catch (e: Exception) {
                        // #region agent log
                        SafeerDbg.log(
                            "H29",
                            "ChromiumEngineView.kt:perm",
                            "permission grant failed",
                            org.json.JSONObject().put("err", e.javaClass.simpleName)
                        )
                        // #endregion
                        try { request.deny() } catch (_: Exception) {}
                    }
                }
                val activity = context as? android.app.Activity
                if (activity != null) {
                    activity.runOnUiThread(grantNow)
                } else {
                    grantNow.run()
                }
            }

            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                val msg = consoleMessage?.message() ?: ""
                val line = consoleMessage?.lineNumber() ?: 0
                val src = consoleMessage?.sourceId() ?: ""
                android.util.Log.d("SafeerConsole", "[${si.safeer.tv.os.Zasebno.zaDnevnik(src)}:$line] ${if (BuildConfig.DEBUG) msg else ""}")
                return true
            }
        }

        // onRenderProcessGone je spodaj; Lint ga v anonimnem razredu Kotlina ne najde.
        webViewClient = @Suppress("MissingOnRenderProcessGone") object : WebViewClient() {
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    val url = request.url?.toString()
                    if (url != null) {
                        try {
                            si.safeer.tv.os.SpletneAplikacije.zabeleziNapako(context, url)
                        } catch (_: Throwable) {}
                        // C6 (2.1.242): brez interneta ali ob napaki DNS lastna slovenska stran z »Poskusi znova« namesto Androidove.
                        val koda = error?.errorCode ?: return
                        if (StranNapakeOmrezja.pokazi(koda, true, url)) {
                            zadnjaNapakaOmrezja = url
                            prikaziNapakoOmrezja(view, url, koda)
                        }
                    }
                }
            }

            /**
             * Stran se izrisuje v svojem procesu. Ko sistemu zmanjka pomnilnika, ubije tega -
             * in ce tu vrnemo false, Android ubije se cel brskalnik. Zato vrnemo true in
             * pogled zavrzemo sami: zavihek se obnovi, uporabnik pa ostane v brskalniku.
             */
            override fun onRenderProcessGone(
                view: WebView?,
                detail: android.webkit.RenderProcessGoneDetail?
            ): Boolean {
                val sesul = detail?.didCrash() == true
                android.util.Log.w(
                    "SafeerPomnilnik",
                    if (sesul) "Izrisovalnik strani se je sesul; obnavljam zavihek."
                    else "Sistem je zaradi pomanjkanja pomnilnika ubil izrisovalnik strani; obnavljam zavihek."
                )
                val pogled = this@ChromiumEngineView
                val obnovi = pogled.naSmrtIzrisovalnika
                // Pogleda od tu naprej ni vec dovoljeno uporabljati, zato delo odlozimo.
                pogled.post {
                    if (obnovi != null) {
                        obnovi(pogled, sesul)
                    } else {
                        try { (pogled.parent as? android.view.ViewGroup)?.removeView(pogled) } catch (_: Exception) {}
                        try { pogled.destroy() } catch (_: Exception) {}
                    }
                }
                return true
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                // loadUrl, ki ga sprozi obravnava navigacije strani (ociscen naslov, preusmeritev), ni naslov »od zunaj«.
                vNavigacijiStrani = true
                if (request?.isForMainFrame == true && !StranNapakeOmrezja.jeStran(request.url?.toString())) napakaZeton.nova()
                try { return obravnavajNavigacijo(view, request) } finally { vNavigacijiStrani = false }
            }

            private fun obravnavajNavigacijo(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val urlStr = uri.toString()
                if (request.isForMainFrame) glavnaZahteva = urlStr
                if (urlStr.equals(SslNapaka.NAZAJ_URL, ignoreCase = true)) {
                    // Gumb Nazaj na strani napake potrdila (enako kot history.back(), ki ga lahko naredi vsaka stran).
                    if (request.isForMainFrame) view?.let { nazajZNapakePotrdila(it) }
                    return true
                }
                // Stran napake potrdila nalozimo samo sami (loadDataWithBaseURL); stran je ne more odpreti in z njo
                // podtakniti naslova v naslovno vrstico.
                if (SslNapaka.jeStran(urlStr)) return true
                // Stran napake omrezja: gumb »Poskusi znova« znova nalozi naslov; stran sama se odpre samo z loadDataWithBaseURL.
                if (StranNapakeOmrezja.jePonovi(urlStr)) {
                    // Samo s strani napake (kot gumb eMudhra): druga stran ne sme sprozati nalaganja mimo obravnave navigacije.
                    if (request.isForMainFrame && StranNapakeOmrezja.jeStran(view?.url))
                        StranNapakeOmrezja.ponovniNaslov(urlStr)?.let { cilj -> view?.let { v -> v.post { v.loadUrl(cilj) } } }
                    return true
                }
                if (StranNapakeOmrezja.jeStran(urlStr)) return true
                if (urlStr.equals(EmudhraRevocations.NAZAJ_NA_VARNO_URL, ignoreCase = true)) {
                    // Gumb na opozorilni strani; veljaven le z nje
                    if (view != null && EmudhraRevocations.jeOpozorilnaStran(view.url)) EmudhraOpozorilo.nazajNaVarno(view, context)
                    return true
                }
                // App Links (TV 2. 11. 2026, aplikacija Claude): pred vsemi ponovnimi nalaganji (loadUrl ne gre vec skozi to
                // obravnavo, zato bi povratek zgresili). Samo glavni okvir, samo http(s), samo paket, ki je zavihek odprl.
                val izvorApl = izvornaAplikacija
                // TV 2. 11. 2026 19:35: tudi preusmeritve brez kretnje in tudi zacetno nalaganje - povratni naslov prijave
                // (/sso-callback/android?koda) se NE nalozi, ampak gre aplikaciji tak, kot je (enkratna koda).
                if (izvorApl != null && request.isForMainFrame) {
                    val cilj = AplikacijaPovezaveSistem.predajNavigacijo(context, izvorApl, true, urlStr)
                    if (cilj != null) {
                        android.util.Log.i("SafeerBrskalnik", "naslov za aplikacijo $cilj: ${AplikacijaPovezave.zaDnevnik(urlStr)} " +
                            "(preusmeritev ${request.isRedirect}, kretnja ${request.hasGesture()})")
                        if (naPredajAplikaciji?.invoke(cilj, urlStr) == true) return true
                        izvorZadnjiNaslov = urlStr
                    }
                }
                // Odhod z Googla (zadetek iskanja, tudi prek preusmeritve google.com/goto): spodaj
                // zamenjamo User-Agent in most JS - ta menjava sredi navigacije jo je tiho prekinila in
                // noben zadetek se ni odprl (21. 9. 2026). Tako navigacijo na koncu sprozimo znova.
                val zGoogla = request.isForMainFrame && urlStr.startsWith("http", ignoreCase = true) &&
                    UserScriptManager.isGoogleDomain(view?.url) && !UserScriptManager.isGoogleDomain(urlStr)
                // S strani YouTuba na stran YouTuba (posnetek, ki ga je uporabnik izbral, ali naslednji): zacne sam.
                if (request.isForMainFrame) {
                    youtubeSamodejno = UserScriptManager.isYouTubeUrl(urlStr) && UserScriptManager.isYouTubeUrl(view?.url)
                }
                // TV 1. 11. 2026 15:09: Gmail »Prijava« (mail.google.com -> preusmeritev na accounts.google.com) je sesul
                // TV Browser (SIGTRAP v libwebviewchromium, AwSettings iz applyUserAgentForUrl v shouldOverrideUrlLoading).
                // WebView 153 ne prenese menjave nastavitev med PREUSMERITVIJO glavnega okvirja: preusmeritev prekinemo in
                // naslov nalozimo znova (loadUrl sam nastavi identiteto, preden zacne).
                // TV 1. 11. 2026 18:23: tudi navadna navigacija z menjavo identitete (Gmail »Sign in«) sesuje WebView 153, ce
                // nastavitve spremenimo v tem klicu - takrat nicesar ne spreminjamo tu, navigacijo prekinemo in nalozimo znova.
                // Novo okno: vratar odloci, preden ga morebitno ponovno nalaganje z novo identiteto obide (SpletVarnostPravila.vratarNajprej).
                val vratarPrej = vratarPojavnega
                if (vratarPrej != null && SpletVarnostPravila.vratarNajprej(true, request.isForMainFrame, urlStr,
                        BuildConfig.FLAVOR != "brskalnik" && si.safeer.tv.os.OsPravila.naslovDodatka(urlStr) != null)) {
                    vratarPojavnega = null
                    if (!vratarPrej(urlStr)) return true
                }
                if (SpletVarnostPravila.naloziZNovoIdentiteto(request.isForMainFrame, urlStr, uaZaUrl(urlStr) != settings.userAgentString) ||
                    SpletVarnostPravila.naloziPoPreusmeritvi(request.isForMainFrame, request.isRedirect, urlStr,
                        UserScriptManager.isGoogleDomain(urlStr) || UserScriptManager.isGoogleDomain(view?.url))) {
                    val (st, od, dovoljeno) = SpletVarnostPravila.ponovnoNalaganje(ponovnihNalaganj, zacetekOknaNalaganj,
                        android.os.SystemClock.uptimeMillis())
                    ponovnihNalaganj = st; zacetekOknaNalaganj = od
                    if (!dovoljeno) {
                        android.util.Log.w("SafeerSplet", "zanka preusmeritev ustavljena ($st nalaganj v ${SpletVarnostPravila.OKNO_ZANKE_MS} ms)")
                        return true
                    }
                    val v = view
                    post { if (!uniceno) v?.loadUrl(urlStr) }
                    return true
                }
                val uaPrej = settings.userAgentString
                // Pregled Gemini 2. 11. 2026: ne-http navigacija (intent:, mailto: ...) ne zamenja identitete sredi navigacije
                // (WebView 153 to sesuje); stran ostane ista, zato most in UA ostaneta, kakor sta.
                if (urlStr.startsWith("http://", ignoreCase = true) || urlStr.startsWith("https://", ignoreCase = true)) applyUserAgentForUrl(urlStr)
                else try { removeJavascriptInterface("SafeerAndroid") } catch (_: Exception) {}   // most nikoli ne-http izvoru
                val isMainFrame = request.isForMainFrame
                // Lastnik 1. 11. 2026: zadetek Gmail (mail.google.com -> preusmeritev na accounts.google.com) je ostal na
                // strani z zadetki. Menjava User-Agenta ali Client Hints sredi navigacije jo tiho prekine (kot zGoogla) -
                // ce se je glavnemu okvirju identiteta brskalnika spremenila, navigacijo sprozimo znova z novo.
                val identitetaSpremenjena = isMainFrame && urlStr.startsWith("http", ignoreCase = true) &&
                    settings.userAgentString != uaPrej

                // 0.a Naloga 94: gumb "Install" na strani z dodatki Stremio (stremio://, spletni Stremio v novem oknu, .../manifest.json):
                //     v Safeer OS in Predvajalniku ponudimo vir v Moje vire - brez tipkanja naslova z daljincem. Pred vratarjem
                //     pojavnega okna: »Install (web)« odpre novo okno, ki ga je vratar prej tiho zaprl.
                val dodatek = if (BuildConfig.FLAVOR != "brskalnik" && SpletVarnostPravila.dodatekPoDejanju(
                        request.isForMainFrame, urlStr.startsWith("stremio:", ignoreCase = true), request.hasGesture(), msOdVnosa()))
                    si.safeer.tv.os.OsPravila.naslovDodatka(urlStr) else null
                if (dodatek != null) {
                    // Neposreden klik na .../manifest.json (ne stremio:// in ne spletni Stremio): naslov dodatka je naslov sam.
                    val neposreden = dodatek == urlStr.substringBefore('#')
                    // Pojavno okno (spletni Stremio) se tiho zapre - vratar odloci kot doslej, naslov ostane v tem oknu.
                    vratarPojavnega?.let { v -> vratarPojavnega = null; if (v(urlStr)) return false }
                    ponudiDodatek(view, dodatek, if (neposreden) urlStr else null, request.hasGesture())
                    return true
                }

                // 0. Novo okno: dokler ne vemo, kam pelje, se v njem ne nalozi nic. Vratar
                //    odgovori enkrat; ce cilj ni prijava, navigacijo tu ustavimo in zavihek
                //    izgine, ne da bi uporabnik karkoli videl.
                val vratar = vratarPojavnega
                if (vratar != null && isMainFrame && urlStr.startsWith("http", ignoreCase = true)) {
                    vratarPojavnega = null
                    if (!vratar(urlStr)) return true
                }

                // 1. Odklep nevarne domene na lastno odgovornost (iz varnostnega opozorila)
                if (urlStr.startsWith("safeer://bypass-threat", ignoreCase = true)) {
                    // Enokratni žeton iz varnostnega opozorila; stran ne more sama odkleniti domene.
                    val bypass = ThreatBlockEngine.consumeBypassToken(uri.getQueryParameter("token") ?: "")
                    if (bypass != null) {
                        ThreatBlockEngine.allowForSession(bypass.domain)
                        view?.loadUrl(bypass.targetUrl)
                    } else {
                        android.util.Log.w("SafeerSecurity", "Zavrnjen neveljaven ali potekel bypass token.")
                    }
                    return true
                }

                // 1.5 Kirurško čiščenje sledilnih parametrov (UTM, fbclid, itd.)
                val sanitizedUrl = UrlSanitizer.zaNavigacijo(urlStr, isMainFrame)
                if (sanitizedUrl != null) {
                    view?.loadUrl(sanitizedUrl)
                    return true
                }

                // 2. Blokiraj le resnične botnet/malware grožnje in znane oglasne domene
                val host = uri.host?.lowercase()?.trim() ?: ""

                if (isMainFrame && !dotik && GooglePravila.jeYoutube(urlStr)) {
                    val rewritten = rewriteYoutubeForTv(urlStr)
                    if (rewritten != urlStr) {
                        view?.loadUrl(rewritten)
                        return true
                    }
                }
                if (ThreatBlockEngine.isThreat(urlStr)) {
                    view?.let { wv ->
                        val match = ThreatBlockEngine.checkThreat(urlStr)
                        if (match != null) {
                            val html = ThreatBlockEngine.createSecurityInterstitialHtml(urlStr, match)
                            // Nevtralen izvor: opozorilo ne deli piskotkov in localStorage z blokirano stranjo.
                            wv.loadDataWithBaseURL("safeer://security-interstitial", html, "text/html", "UTF-8", null)
                        }
                    }
                    return true
                }

                // Blokiraj klik na znana oglasna omrežja (popunderji). Znotraj iste strani ne
                // blokiramo nicesar: klik, ki ostane na tej strani, ni popunder, predvajalnik
                // pa se tako ne more zatakniti - pravilo velja za vsako stran enako.
                val domaciGostitelj = try {
                    Uri.parse(interceptPageUrl).host?.lowercase().orEmpty()
                } catch (_: Exception) {
                    ""
                }
                val istaStran = domaciGostitelj.isNotEmpty() &&
                    (host == domaciGostitelj || host.endsWith(".$domaciGostitelj") ||
                        domaciGostitelj.endsWith(".$host"))
                if (!istaStran && AdBlockEngine.shouldBlockUrl(urlStr)) {
                    return true
                }

                val scheme = uri.scheme?.lowercase() ?: ""
                // 3. Posebne sheme odpremo v drugi aplikaciji - varno (zunanji pregled kode 8. 10. 2026): parseUri je ohranil
                //    komponento, izbirnik in zastavice, zato je stran lahko odprla nase skrite dejavnosti (exported=false ne
                //    velja za lasten proces) ali dala dovoljenje za nase datoteke. Zdaj: brez komponente, izbirnika, ClipData
                //    in tujih zastavic, kategorija BROWSABLE, samo VIEW, nikoli nas paket ali krajevne sheme, in samo po
                //    uporabnikovem dejanju. Rezervni naslov samo http(s).
                if (scheme != "http" && scheme != "https" && scheme != "file" && scheme != "about") {
                    val jeIntent = urlStr.startsWith("intent:", ignoreCase = true)
                    val namera = try {
                        if (jeIntent) Intent.parseUri(urlStr, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, uri)
                    } catch (_: Exception) {
                        null
                    } ?: return true
                    val rezerva = if (jeIntent) try { namera.getStringExtra("browser_fallback_url") } catch (_: Exception) { null } else null
                    namera.component = null
                    namera.selector = null
                    namera.clipData = null
                    namera.replaceExtras(null as android.os.Bundle?)   // pregled 3. 11. 2026: dodatki strani ne gredo naprej
                    namera.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    namera.addCategory(Intent.CATEGORY_BROWSABLE)
                    val shemaPodatkov = namera.data?.scheme ?: if (jeIntent) null else scheme
                    val dovoljena = SpletVarnostPravila.dovoljenaNamera(namera.action, shemaPodatkov, namera.`package`, context.packageName) &&
                        SpletVarnostPravila.dovoljenZunanjiZagon(request.hasGesture(), msOdDejanja())
                    var odprto = false
                    if (dovoljena) {
                        try { context.startActivity(namera); odprto = true; zagonDejanje.porabi() } catch (_: Exception) {}
                    } else {
                        android.util.Log.w("SafeerSecurity", "Zavrnjena namera s strani (shema ${shemaPodatkov ?: "-"}, kretnja ${request.hasGesture()}).")
                    }
                    if (!odprto && SpletVarnostPravila.varenRezervniNaslov(rezerva)) view?.loadUrl(rezerva!!)
                    return true
                }

                if (zGoogla || identitetaSpremenjena) {
                    view?.loadUrl(urlStr)
                    return true
                }
                // Za vsa legitimna spletna mesta dovoli normalno odpiranje
                return false
            }

            // H56 (12. 11. 2026): cas klica merimo za vsak zahtevek (stevilo, skupaj, najvec, po nitih); vedenje je nespremenjeno.
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
                PresuMerilnik.izmeri(PresuMerilnik.Kat.VSE) { presezi(request) }

            private fun presezi(request: WebResourceRequest?): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                // content:// (krajevne datoteke in mediji) samo kot glavni dokument, ki ga odpre uporabnik; stran ga ne sme
                // vstaviti kot sliko, skripto ali okvir (zunanji pregled kode 8. 10. 2026).
                if (!SpletVarnostPravila.dovoliContentZahtevo(url, request.isForMainFrame)) {
                    return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                }
                // Vgrajeni PDF pregledovalnik in dokument, ki ga bere (pdf.safeer.internal).
                if (request.url?.host == PdfPregledovalnik.GOSTITELJ) {
                    return PdfPregledovalnik.odgovor(context, url)
                }
                val isMainFrame = request.isForMainFrame
                // Za onReceivedSslError: napaka glavnega dokumenta dobi stran napake, napaka slike ali skripte ne.
                if (isMainFrame) glavnaZahteva = url
                // Threat Shield pred vsemi izjemami: besedilo v URL-ju (npr. ".mpd", "recaptcha") ne sme obiti preverjanja.
                // A/B stikalo scit=off (samo meritev, adb setprop): brskalnik zahtevkov ne filtrira.
                if (AbStikala.stikala.scitIzklop) return null
                val threatResponse = ThreatBlockEngine.handleThreatIntercept(url, isMainFrame)
                if (threatResponse != null) {
                    return threatResponse
                }
                // Po gostitelju: niz »recaptcha« ali »gstatic.com« v poti ali poizvedbi ni vec izjema od filtra oglasov.
                // Cetrti slepi pregled 5. 11. 2026 (N-A): brez *.googleapis.com z uporabnisko vsebino (GooglePravila.jeGoogleVir).
                if (GooglePravila.jeGoogleVir(url)) {
                    return null
                }
                val method = request.method ?: "GET"
                val reqHeaders: Map<String, String> = request.requestHeaders ?: emptyMap()

                if (DashPrevzem.shouldPassthrough(url)) {
                    try {
                        DashPrevzem.observe(url, method, reqHeaders)
                    } catch (_: Exception) {}
                    val lowerUrl = url.lowercase()
                    val isMedia = lowerUrl.contains(".mpd") || lowerUrl.contains("license") ||
                        lowerUrl.contains("widevine") || lowerUrl.contains("cenc") ||
                        lowerUrl.contains("/drm/") || lowerUrl.contains("drmtoday")
                    if (isMedia && medijskiDnevnik.incrementAndGet() <= 16) {
                        SafeerDbg.log(
                            "H286",
                            "ChromiumEngineView.kt:intercept",
                            "media passthrough",
                            org.json.JSONObject()
                                .put("method", method)
                                .put("main", isMainFrame)
                                .put("url", url.take(180))
                        )
                    }
                    val dashCh = Regex("""__c/([^/]+)""").find(url)?.groupValues?.getOrNull(1) ?: ""
                    if (dashCh.isNotEmpty() && lastDashChannel.getAndSet(dashCh) != dashCh) {
                        SafeerDbg.log(
                            "H292",
                            "ChromiumEngineView.kt:intercept",
                            "dash channel",
                            org.json.JSONObject().put("ch", dashCh)
                        )
                    }
                    if (method.equals("POST", ignoreCase = true) && medijskiDnevnik.get() <= 24) {
                        val host = try { Uri.parse(url).host ?: "" } catch (_: Exception) { "" }
                        SafeerDbg.log(
                            "H329",
                            "ChromiumEngineView.kt:intercept",
                            "post passthrough",
                            org.json.JSONObject().put("host", host).put("path", (Uri.parse(url).path ?: "").take(80))
                        )
                    }
                    return null
                }

                // Lastnik 15. 11. 2026: ko Scit (DNS, v ozadju) dokazano filtrira, brskalnik oglasnih zahtev ne pregleduje (hitrost).
                if (!si.safeer.tv.scit.ScitStanjePravila.brskalnikFiltriraOglase(AdBlockEngine.isEnabled, !si.safeer.tv.scit.ScitStanjePravila.dnsNePokrije(url) && si.safeer.tv.scit.Scit.dnsFiltrira(context))) return null
                return PresuMerilnik.izmeri(PresuMerilnik.Kat.ADBLOCK) {
                    AdBlockEngine.handleIntercept(url, interceptPageUrl, request.requestHeaders?.get("Accept"), isMainFrame)
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                PresuMerilnik.novaStran()
                // Nov zeton dotika za vsako stran: ukraden zeton prejsnje strani ne velja vec (pregled 3. 11. 2026).
                zetonDotikaPrej = zetonDotika
                nonceIzvozovPrej = nonceIzvozov
                zetonDotika = SpletVarnostPravila.novZeton()
                nonceIzvozov = SpletVarnostPravila.novNonce()
                // Nova navigacija (tudi ponovni poskus): ce spet ne uspe, onReceivedError zastavico postavi znova.
                if (!StranNapakeOmrezja.jeStran(url)) { zadnjaNapakaOmrezja = null; napakaZeton.nova() }
                // Peti slepi pregled (N5): ta dokument je nastal po zadnji registraciji izvirnikov - njegovo ime; za
                // naslednji dokument novo ime (po tem klicu, da se nastavitve ne menjajo sredi povratnega klica).
                if (izvirnikiRegistrirani) {
                    nonceIzvirnikovPrej = nonceIzvirnikov
                    nonceIzvirnikov = nonceIzvirnikovNaslednji
                    post { if (!uniceno) registrirajIzvirnike() }
                }
                if (!EmudhraRevocations.jeOpozorilnaStran(url)) emudhraZastavica.novaNavigacija()
                if (emudhraBlokirano(view, url)) return
                url?.let { interceptPageUrl = it }
                bankCheckGeneration++ // prekliči preverjanje prejšnje strani
                scriptNavGen++
                earlyScriptNavGen = -1
                finishedScriptNavGen = -1
                lastDashChannel.set("")
                medijskiDnevnik.set(0)
                val page = url ?: ""
                // Ko gremo na drugo stran, prejsnja seja predvajanja ne velja vec. Znotraj iste
                // strani jo obdrzimo - tam uporabnik le preklaplja med vsebinami.
                val prejsnjiIzvor = DashPrevzem.izvorStrani()
                DashPrevzem.naStrani(page)
                if (DashPrevzem.izvorStrani() != prejsnjiIzvor) {
                    DashPrevzem.resetAll()
                }
                url?.let {
                    if (!UserScriptManager.isYouTubeUrl(it)) youtubeSamodejno = false
                    val pdfMostPrej = pdfMostDodan
                    applyUserAgentForUrl(it)
                    // Testni telefon 9. 11. 2026: Nazaj na pregledovalnik PDF (zgodovina, brez loadUrl) je stran nalozil brez
                    // mostu SafeerPdf (most velja od naslednjega nalaganja) - Shrani je padel na blob: in 502. Enkrat znova nalozi.
                    if (PdfPregledovalnikPravila.ponovnoZaMost(PdfPregledovalnik.jePregledovalnik(it), pdfMostPrej)) post { reload() }
                    onUrlChanged?.invoke(javniNaslov(it))
                    novDokumentCaka = true
                    onNovDokument?.invoke(javniNaslov(it))
                    onSecurityChanged?.invoke(it.startsWith("https://", ignoreCase = true))
                }
            }

            /**
             * Navigacija znotraj strani (history.pushState, #sidro) ne sprozi onPageStarted: naslovna vrstica je
             * ostala pri starem naslovu (4. 10. 2026: »m.youtube.com/#searching« ob odprtem posnetku).
             */
            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (emudhraBlokirano(view, url)) return
                val naslov = url ?: return
                if (isReload || !naslov.startsWith("http", ignoreCase = true)) return
                onUrlChanged?.invoke(javniNaslov(naslov))
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                emudhraBlokirano(view, url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) BrskalnikPredpomnilnik.potrdi(context)
                // Prva stran aplikacije je nalozena: odslej navigacijo na naslov aplikacije vrnemo njej.
                if (izvornaAplikacija != null && AplikacijaPovezave.jeSplet(url)) izvorNalozenihStrani++
                if (emudhraBlokirano(view, url)) return
                url?.let {
                    view?.let { wv -> scheduleFakeBankCheck(wv, it) }
                    onUrlChanged?.invoke(javniNaslov(it))
                    // Naslov po preusmeritvah (youtu.be -> youtube.com/watch); samo za dokument, ki se je zacel v onPageStarted.
                    if (novDokumentCaka) {
                        novDokumentCaka = false
                        onNovDokument?.invoke(javniNaslov(it))
                    }
                    onSecurityChanged?.invoke(it.startsWith("https://", ignoreCase = true))
                    val pageTitle = title ?: ""
                    // Stran napake potrdila ne gre v zgodovino in med obiskane kot blokirana stran.
                    if (!SslNapaka.jeStran(it) && StranNapakeOmrezja.vZgodovino(it, zadnjaNapakaOmrezja)) onPageLoaded?.invoke(javniNaslov(it), pageTitle)
                    if (finishedScriptNavGen != scriptNavGen) {
                        finishedScriptNavGen = scriptNavGen
                        // Vgrajeni PDF pregledovalnik ima svoj videz in svoje tipke; skript brskalnika ne dobi.
                        if (!PdfPregledovalnik.jePregledovalnik(it)) view?.let { wv ->
                            UserScriptManager.injectOnPageFinished(wv, isDarkMode, it)
                        }
                    }
                }
            }

            // Nadaljujemo SAMO pri lastnem Hubu s pripetim odtisom (HubTls.jeZaupanjaVredenHub); vse
            // drugo se zavrne kot doslej.
            @Suppress("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                // Safeer Link: stran z lastnega Huba ima samopodpisano potrdilo, katerega odtis je
                // pripet ob seznanitvi. Sprejmemo samo natanko ta odtis na natanko tem naslovu.
                if (si.safeer.tv.cast.HubTls.jeZaupanjaVredenHub(context, error)) {
                    handler?.proceed()
                    return
                }
                onSecurityChanged?.invoke(false)
                // Prave banke: neveljaven certifikat lahko pomeni lažno banko na pravem naslovu (napad v omrežju).
                val sslHost = try { Uri.parse(error?.url ?: "").host ?: "" } catch (_: Exception) { "" }
                val pageHost = try { Uri.parse(view?.url ?: "").host ?: "" } catch (_: Exception) { "" }
                // tudi skripte in slike, ki jih naloži stran prave banke (drugače bi napadalec podtaknil kodo v pravo banko)
                if ((sslHost.isNotEmpty() && ThreatBlockEngine.isRealBankHost(sslHost)) ||
                    (pageHost.isNotEmpty() && ThreatBlockEngine.isRealBankHost(pageHost))) {
                    handler?.cancel()
                    prikaziNapakoPotrdila(view, error, sslHost.ifEmpty { pageHost })
                    return
                }
                // Neveljavno potrdilo (zunanji pregled kode 8. 10. 2026): tuj izdajatelj ali napacno ime pri javnem naslovu je
                // lahko napad v sredini - zavrnemo brez »Vseeno odpri«. Napako casa in naprave v domacem omrezju (usmerjevalnik,
                // NAS) odloci uporabnik; fokus je na »Preklici« (OK na daljincu ne sme sprejeti napadalca), odlocitev velja za
                // gostitelja IN vrata do konca seje.
                val gostitelj = (if (sslHost.isNotEmpty()) sslHost else pageHost).lowercase()
                val naslovKljuc = SpletVarnostPravila.sslKljuc(error?.url).ifEmpty { SpletVarnostPravila.sslKljuc(view?.url) }.ifEmpty { gostitelj }
                // Izjema velja samo za TO potrdilo (pregled 3. 11. 2026); ce potrdila ne moremo prebrati, izjeme ni.
                val potrdilo = try {
                    error?.certificate?.let { android.net.http.SslCertificate.saveState(it)?.getByteArray("x509-certificate") }
                } catch (_: Throwable) { null }
                val kljuc = SpletVarnostPravila.sslKljucSPotrdilom(naslovKljuc, potrdilo)
                if (kljuc == null) { handler?.cancel(); prikaziNapakoPotrdila(view, error, gostitelj); return }
                when (SpletVarnostPravila.sslOdlocitev(error?.primaryError ?: -1, gostitelj, kljuc in dovoljeniSsl)) {
                    SpletVarnostPravila.SslOdlocitev.PREKLICI -> {
                        handler?.cancel()
                        if (prikaziNapakoPotrdila(view, error, gostitelj)) return
                        if (obvescenSsl.add(kljuc)) {
                            try {
                                android.widget.Toast.makeText(context, context.getString(R.string.ui_ssl_blocked, gostitelj), android.widget.Toast.LENGTH_LONG).show()
                            } catch (_: Exception) { }
                        }
                        return
                    }
                    SpletVarnostPravila.SslOdlocitev.NADALJUJ -> { handler?.proceed(); return }
                    SpletVarnostPravila.SslOdlocitev.VPRASAJ -> { }
                }
                if (handler == null) return
                cakajociSsl.getOrPut(kljuc) { mutableListOf() }.let { cakajo ->
                    cakajo.add(handler)
                    if (cakajo.size > 1) return
                }
                fun odloci(da: Boolean) {
                    if (da) dovoljeniSsl.add(kljuc)
                    cakajociSsl.remove(kljuc)?.forEach { if (da) it.proceed() else it.cancel() }
                    // Naprava v domacem omrezju, uporabnik je izbral Preklici: zavihek pove, zakaj se stran ni odprla.
                    if (!da) prikaziNapakoPotrdila(view, error, gostitelj)
                }
                try {
                    android.app.AlertDialog.Builder(context)
                        .setMessage(context.getString(R.string.ui_ssl_vprasanje, gostitelj))
                        .setPositiveButton(R.string.ui_ssl_odpri) { _, _ -> odloci(true) }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> odloci(false) }
                        .setOnCancelListener { odloci(false) }
                        .show().getButton(android.content.DialogInterface.BUTTON_NEGATIVE)?.requestFocus()
                } catch (_: Exception) {
                    odloci(false)
                    try {
                        android.widget.Toast.makeText(context, context.getString(R.string.ui_ssl_blocked, gostitelj), android.widget.Toast.LENGTH_LONG).show()
                    } catch (_: Exception) { }
                }
            }
        }
    }

    /** gostitelj:vrata z neveljavnim potrdilom, ki jih je uporabnik v tej seji odprl; cakajoci na odlocitev; ze obvesceni. */
    private val dovoljeniSsl = mutableSetOf<String>()
    private val cakajociSsl = mutableMapOf<String, MutableList<SslErrorHandler>>()
    private val obvescenSsl = mutableSetOf<String>()

    // 🏦 BankGuard: preverjanje naložene strani (lokalno, po naložitvi, brez vpliva na hitrost nalaganja)
    private var bankCheckGeneration = 0

    // eMudhra: eno opozorilo na navigacijo (URL + števec), čeprav ga sproži več povratnih klicev
    private val emudhraZastavica = EmudhraRevocations.ZastavicaOpozorila()

    /** Naslov za naslovno vrstico: med eMudhra opozorilom naslov blokirane strani, sicer [url]. */
    fun prikazniNaslov(url: String): String =
        if (SslNapaka.jeStran(url)) SslNapaka.javniNaslov(url)
        else if (StranNapakeOmrezja.jeStran(url)) StranNapakeOmrezja.javniNaslov(url)
        else EmudhraRevocations.prikazniNaslov(url, emudhraZastavica)

    /** Naslov za zavihek in naslovno vrstico: PDF pregledovalnik in stran napake potrdila pokazeta pravi naslov. */
    private fun javniNaslov(url: String): String = StranNapakeOmrezja.javniNaslov(SslNapaka.javniNaslov(PdfPregledovalnik.javniNaslov(url)))

    /** Zadnja zahteva glavnega okvirja (shouldInterceptRequest tece na drugi niti). */
    @Volatile
    private var glavnaZahteva: String = ""

    /**
     * Neveljavno potrdilo glavnega dokumenta (TV 4. 11. 2026): po handler.cancel() je na zaslonu ostala prejsnja stran brez
     * obvestila. Zdaj zavihek pokaze stran napake (SslNapaka) z razlogom in gumbom Nazaj, brez »vseeno odpri«. Vrne false,
     * ce napaka ni v glavnem dokumentu (slika, skripta) - takrat ostane obvestilo Toast.
     */
    private fun prikaziNapakoPotrdila(view: WebView?, error: SslError?, gostitelj: String): Boolean {
        val wv = view ?: return false
        val url = error?.url ?: return false
        if (!SslNapaka.jeGlavniOkvir(url, glavnaZahteva, wv.url)) return false
        val naslov = SslNapaka.naslovStrani(url) ?: return false
        val razlog = SslNapaka.razlog(error.primaryError)
        val razlogId = when (razlog) {
            SslNapaka.Razlog.SE_NI_VELJAVNO -> R.string.ui_ssl_razlog_se_ni_veljavno
            SslNapaka.Razlog.POTEKLO -> R.string.ui_ssl_razlog_poteklo
            SslNapaka.Razlog.NAPACNO_IME -> R.string.ui_ssl_razlog_ime
            SslNapaka.Razlog.NEZAUPAN_IZDAJATELJ -> R.string.ui_ssl_razlog_izdajatelj
            SslNapaka.Razlog.NEVELJAVEN_DATUM -> R.string.ui_ssl_razlog_datum
            SslNapaka.Razlog.NEVELJAVNO -> R.string.ui_ssl_razlog_neveljavno
        }
        val html = try {
            SslNapaka.html(
                UiText.get(R.string.ui_ssl_stran_naslov), UiText.get(R.string.ui_ssl_stran_sporocilo, gostitelj),
                UiText.get(razlogId), UiText.get(R.string.ui_ssl_stran_nazaj), gostitelj, url, UiText.language, barveStraniNapake()
            )
        } catch (_: Exception) { return false }
        onSecurityChanged?.invoke(false)
        // Po cancel() WebView navigacijo se zakljucuje; stran napake nalozimo takoj za tem.
        wv.post {
            try {
                wv.loadDataWithBaseURL(naslov, html, "text/html", "UTF-8", naslov)
                wv.requestFocus()
            } catch (_: Exception) { }
        }
        return true
    }

    /** Barve strani napake iz palete Safeer OS (R.color.os_*). */
    private fun barveStraniNapake(): SslNapaka.Barve {
        fun barva(id: Int) = try { "#%06X".format(context.getColor(id) and 0xFFFFFF) } catch (_: Exception) { "" }
        return SslNapaka.Barve(barva(R.color.os_ozadje), barva(R.color.os_kartica), barva(R.color.os_besedilo),
            barva(R.color.os_umirjeno), barva(R.color.os_opozorilo), barva(R.color.os_crta),
            barva(R.color.os_mint), barva(R.color.os_mint_temna))
    }

    /** Naslov, ki se zaradi napake omrezja ni nalozil: ne gre v zgodovino ([StranNapakeOmrezja.vZgodovino]). */
    @Volatile
    private var zadnjaNapakaOmrezja: String? = null

    /** C6 (2.1.242): slovenska stran napake omrezja z gumbom »Poskusi znova«; stran se nalozi sele po koncu trenutne navigacije. */
    private fun prikaziNapakoOmrezja(view: WebView?, url: String, koda: Int) {
        val wv = view ?: return
        val naslov = StranNapakeOmrezja.naslovStrani(url) ?: return
        val gostitelj = try { Uri.parse(url).host.orEmpty() } catch (_: Exception) { "" }
        val razlogId = when (StranNapakeOmrezja.razlog(koda)) {
            StranNapakeOmrezja.Razlog.DNS -> R.string.ui_napaka_omrezja_razlog_dns
            StranNapakeOmrezja.Razlog.CAS -> R.string.ui_napaka_omrezja_razlog_cas
            else -> R.string.ui_napaka_omrezja_razlog_povezava
        }
        val html = try {
            StranNapakeOmrezja.html(
                UiText.get(R.string.ui_napaka_omrezja_naslov), UiText.get(R.string.ui_napaka_omrezja_sporocilo, gostitelj),
                UiText.get(razlogId), UiText.get(R.string.ui_napaka_omrezja_ponovi), gostitelj, url, UiText.language, barveStraniNapake()
            )
        } catch (_: Exception) { return }
        val zeton = napakaZeton.nova()
        wv.post {
            if (!napakaZeton.veljaven(zeton)) return@post
            try {
                wv.loadDataWithBaseURL(naslov, html, "text/html", "UTF-8", naslov)
                wv.requestFocus()
            } catch (_: Exception) { }
        }
    }

    /** Gumb Nazaj na strani napake potrdila: prejsnja stran, sicer domaca stran brskalnika. */
    private fun nazajZNapakePotrdila(wv: WebView) {
        if (wv.canGoBack()) wv.goBack() else wv.loadUrl(SpletDomaca.naslov(context))
    }

    private fun emudhraBlokirano(view: WebView?, url: String?): Boolean {
        if (view == null || !EmudhraOpozorilo.obravnavajKompromitiranCa(view, url, emudhraZastavica)) return false
        onSecurityChanged?.invoke(false)
        return true
    }

    // Naslov strani za pravila EasyList (shouldInterceptRequest teče na drugi niti, WebView.url tam ni dovoljen)
    @Volatile
    private var interceptPageUrl: String = ""

    private fun scheduleFakeBankCheck(wv: WebView, url: String) {
        if (!ThreatBlockEngine.isEnabled) return
        val scheme = try { Uri.parse(url).scheme?.lowercase() } catch (_: Exception) { null } ?: return
        if (scheme in ThreatBlockEngine.LOCAL_PAGE_SCHEMES) { scheduleLocalPageBankCheck(wv, url); return }
        if (scheme != "https" && scheme != "http") return
        val host = try { Uri.parse(url).host } catch (_: Exception) { null } ?: return
        if (ThreatBlockEngine.isRealBankHost(host)) return
        if (returnedFromFakeBankWarning(wv, host)) {
            wv.goBack() // "Nazaj" z opozorila preskoči lažno stran, namesto da bi znova opozorilo
            return
        }
        val generation = ++bankCheckGeneration
        val check = Runnable {
            if (generation != bankCheckGeneration || !sameHost(wv.url, host)) return@Runnable
            wv.evaluateJavascript(com.safeer.threatfeed.BankGuard.PAGE_SCRIPT) { json ->
                if (generation != bankCheckGeneration || !sameHost(wv.url, host)) return@evaluateJavascript
                val match = ThreatBlockEngine.checkFakeBankPage(url, json) ?: return@evaluateJavascript
                bankCheckGeneration++ // eno opozorilo na stran
                ThreatBlockEngine.recordBlock(match)
                ThreatBlockEngine.onThreatBlocked?.invoke(match.matchedDomain, match.category ?: "", match.sourceFeed ?: "", true)
                val html = ThreatBlockEngine.createSecurityInterstitialHtml(url, match, afterPageLoad = true)
                wv.stopLoading()
                // Nevtralen izvor (kot pri krajevni strani spodaj): opozorilo ne deli piskotkov in localStorage z lazno banko.
                wv.loadDataWithBaseURL("safeer://security-interstitial", html, "text/html", "UTF-8", ThreatBlockEngine.FAKE_BANK_HISTORY_URL)
            }
        }
        wv.post(check)
        wv.postDelayed(check, 2500L) // strani, ki obrazec za prijavo narišejo pozneje
    }

    /** Priponka HTML (file:, content:), ki se predstavlja kot banka (SI-CERT TZ009): preverjanje po vsebini, brez gostitelja. */
    private fun scheduleLocalPageBankCheck(wv: WebView, url: String) {
        val generation = ++bankCheckGeneration
        val check = Runnable {
            if (generation != bankCheckGeneration || wv.url != url) return@Runnable
            wv.evaluateJavascript(com.safeer.threatfeed.BankGuard.PAGE_SCRIPT) { json ->
                if (generation != bankCheckGeneration || wv.url != url) return@evaluateJavascript
                val match = ThreatBlockEngine.checkFakeBankPage(url, json) ?: return@evaluateJavascript
                bankCheckGeneration++
                ThreatBlockEngine.recordBlock(match)
                ThreatBlockEngine.onThreatBlocked?.invoke(match.matchedDomain, match.category ?: "", match.sourceFeed ?: "", true)
                val html = ThreatBlockEngine.createSecurityInterstitialHtml(url, match, afterPageLoad = true)
                wv.stopLoading()
                wv.loadDataWithBaseURL("safeer://security-interstitial", html, "text/html", "UTF-8", ThreatBlockEngine.FAKE_BANK_HISTORY_URL)
            }
        }
        wv.post(check)
        wv.postDelayed(check, 2500L)
    }

    private fun returnedFromFakeBankWarning(wv: WebView, host: String): Boolean = try {
        val list = wv.copyBackForwardList()
        val next = if (list.currentIndex + 1 < list.size) list.getItemAtIndex(list.currentIndex + 1) else null
        next?.url == ThreatBlockEngine.FAKE_BANK_HISTORY_URL && wv.canGoBack() && !ThreatBlockEngine.isAllowedForSession(host)
    } catch (_: Exception) {
        false
    }

    private fun sameHost(current: String?, host: String): Boolean =
        try { Uri.parse(current ?: "").host.equals(host, ignoreCase = true) } catch (_: Exception) { false }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> { zadnjeDejanje = SystemClock.uptimeMillis(); zadnjiVnos = zadnjeDejanje; zagonDejanje.oznaci(zadnjeDejanje) }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_DOWN -> zadnjiVnos = SystemClock.uptimeMillis()
        }
        return super.dispatchTouchEvent(event)
    }

    fun isFullscreenVideoActive(): Boolean = customView != null

    fun exitFullscreenVideo() {
        webChromeClient?.onHideCustomView()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(View.VISIBLE)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, View.VISIBLE)
    }

    override fun dispatchWindowVisibilityChanged(visibility: Int) {
        super.dispatchWindowVisibilityChanged(View.VISIBLE)
    }
}
