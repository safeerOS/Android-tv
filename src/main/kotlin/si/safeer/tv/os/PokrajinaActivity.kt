package si.safeer.tv.os
import android.content.ComponentName
import android.widget.Toast

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import si.safeer.tv.R
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.TimeZone

/**
 * Naloga 42 A: nov TV zaganjalnik Safeer OS (beta, [ZaganjalnikBeta]) s temo Pokrajina po zgledu lastnika: ozadje
 * pokrajina (izbira v Nastavitvah › Videz, privzeto gorsko jezero), levo zgoraj Safeer OS, desno vreme + ura + datum, na
 * sredini velika lupa z mikrofonom ([DomacaLupa]), vrstica priljubljenih in spletnih aplikacij in spodaj plavajoca vrstica
 * razdelkov. Barve iz teme ([Tema], ?attr/os*), fokus z daljincem je debela obroba v barvi poudarka in povecava
 * ([PokrajinaPravila.povecava]; pri zmanjsanem gibanju samo obroba). Ura in datum sta v jeziku vmesnika.
 *
 * Stari domaci zaslon (DomovActivity) ostane nespremenjen; DomovActivity sem preusmeri, kadar je beta vklopljena.
 */
class PokrajinaActivity : OsActivity(), DomacaLupa.IzbiraLupe {
    private val glavna = Handler(Looper.getMainLooper())
    private val link by lazy { LinkUpravitelj.pridobi(this) }
    private val linkPoslusalec = object : LinkOdjemalec.Poslusalec {
        override fun naStanje(povezan: Boolean, sporocilo: String) { osveziLinkPiko() }
        override fun naNaprave(naprave: List<LinkOdjemalec.Naprava>) { osveziLinkPiko() }
        override fun naNaslov(url: String, naslov: String, od: String) {}
        override fun naBesedilo(besedilo: String, od: String) {}
        override fun naZavrnitev() {}
    }
    private fun osveziLinkPiko() {
        val pika = dok.findViewWithTag<View>("link_pika") ?: return
        val vidna = link.povezan && link.naprave.any {
            !link.jeTaNaprava(it) && (OzjiKrog.vKrogu(this@PokrajinaActivity, it.id) || it.zmoznosti.contains(si.safeer.tv.link.Daljinec.ZMOZNOST_DELI_ZASLON))
        }
        pika.visibility = if (vidna) View.VISIBLE else View.GONE
    }
    private lateinit var koren: FrameLayout
    private lateinit var zatemnitevOzadja: View
    private lateinit var ura: TextView
    private lateinit var datum: TextView
    private lateinit var vreme: TextView
    /** Tedenska napoved vodoravno v glavi, levo od temperature (lastnik 30. 10. 2026). */
    private lateinit var teden: HorizontalScrollView
    private lateinit var tedenVrsta: LinearLayout
    private lateinit var vrstaAplikacij: LinearLayout
    private lateinit var dok: LinearLayout
    /** Napis med premikanjem plosce ali gumba spodnje vrstice (preverba TV 4. 11. 2026: brez njega uporabnik ni vedel, da premika). */
    private lateinit var namigPremika: TextView
    private lateinit var preliv: View
    private lateinit var zadetki: LinearLayout
    /** Drsnik zadetkov: vidnost lupe je na njem (zadetki sami so vedno vidni v njem). */
    private lateinit var zadetkiDrsnik: View
    /** Ploscice in spodnja vrstica pod plosco lupe: brez fokusa, dokler je plosca odprta (LupaPravila.ozadjeFokusno). */
    private lateinit var ozadjeLupe: ViewGroup
    private lateinit var glavaPogled: View
    private lateinit var tipkovnicaLupe: View
    private lateinit var lupaPogled: View
    private var iskalniNacin = false

    /** Iskalni nacin: odprta tipkovnica ali plosca zadetkov - glava (ura, vreme), ploscice in spodnja vrstica so skriti. */
    override fun onDestroy() {
        // Neodvisni pregled 3. 11. 2026: niti lupe ne ostanejo po dejavnosti.
        for (d in listOf(youtubeDelavecL, slikeLupeDelavecL, videoDelavecL, kakovostDelavecL, ozadjeDelavecL)) if (d.isInitialized()) try { d.value.shutdownNow() } catch (_: Throwable) { }
        // Pregled D2b 11: zakasnjeni klici (iskanje, objava, fokus menija) in odprto okno ne prezivijo dejavnosti.
        glavna.removeCallbacksAndMessages(null)
        try { odprtiMeni?.dismiss() } catch (_: Throwable) { }
        odprtiMeni = null
        super.onDestroy()
    }

    /** Najblizji zadetek nad pogledom [od] (za GOR s tipkovnice). */
    private fun najblizjiZadetekNad(od: View?): View? {
        if (od == null || !::zadetki.isInitialized) return prviVSeznamu()
        val r = android.graphics.Rect()
        od.getDrawingRect(r)
        koren.offsetDescendantRectToMyCoords(od, r)
        koren.offsetRectIntoDescendantCoords(zadetki, r)
        return android.view.FocusFinder.getInstance().findNextFocusFromRect(zadetki, r, View.FOCUS_UP) ?: prviVSeznamu()
    }

    private fun osveziIskalniNacin() {
        if (!::glavaPogled.isInitialized || !::tipkovnicaLupe.isInitialized || !::zadetkiDrsnik.isInitialized || !::lupaPogled.isInitialized) return
        val da = tipkovnicaLupe.visibility == View.VISIBLE || zadetkiDrsnik.visibility == View.VISIBLE
        if (da == iskalniNacin) return
        iskalniNacin = da
        glavaPogled.visibility = if (da) View.GONE else View.VISIBLE
        // Lastnik 19:35: med iskanjem je lupa visje (manj roba zgoraj), zadetki dobijo ta prostor.
        val rob = PokrajinaPravila.varenRob(shramba().getInt(PokrajinaPravila.KLJUC_VAREN_ROB, PokrajinaPravila.VAREN_ROB_DP))
        vsebina.setPadding(dp(rob), dp(if (da) 10 else 24), dp(rob), dp(if (da) 6 else 18))
        (lupaPogled.layoutParams as? LinearLayout.LayoutParams)?.let { it.topMargin = dp(if (da) 0 else 10); lupaPogled.layoutParams = it }
        ozadjeLupe.visibility = if (da) View.INVISIBLE else View.VISIBLE
        if (da) dock?.skrijCeOdprt()
    }
    private lateinit var vsebina: LinearLayout
    private lateinit var poljeLupe: EditText

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (DomacaLupa.naRezultat(this, requestCode, resultCode, data)) return
        // Pregled 9. 11. 2026: »Nastavi znova« po padcih odpre okno vloge - prej izida tu ni obdelal nihce.
        if (requestCode == Zaganjalnik.ZAHTEVA_VLOGE) { Zaganjalnik.obIzidVloge(this, resultCode); return }
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    /** Jezik vmesnika (JezikVmesnika je v attachBaseContext nastavil konfiguracijo virov), ne jezik televizorja. */
    private fun jezik(): Locale = resources.configuration.locales[0] ?: Locale.ENGLISH

    /** Zmanjsano gibanje: Android brez animacij ali izbira v Nastavitvah ([KLJUC_ZMANJSANO]). */
    private fun zmanjsano(): Boolean =
        getSharedPreferences("safeer_os", Context.MODE_PRIVATE).getBoolean(KLJUC_ZMANJSANO, false) ||
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) <= 0f

    private val tikUre = object : Runnable {
        override fun run() {
            val zdaj = System.currentTimeMillis()
            ura.text = PokrajinaPravila.ura(zdaj, jezik(), TimeZone.getDefault(), android.text.format.DateFormat.is24HourFormat(this@PokrajinaActivity))
            datum.text = PokrajinaPravila.datum(zdaj, jezik(), TimeZone.getDefault())
            // Lastnik 27. 10. 2026: vreme vsaj priblizno sveze tudi, ko je domaci zaslon ves vecer na TV - prej samo ob
            // odprtju zaslona. Klic gre na splet najvec na VremePravila.OSVEZI_MS (30 min), sicer nic.
            osveziVreme()
            glavna.postDelayed(this, PokrajinaPravila.doNaslednjeMinute(zdaj))
        }
    }

    @android.annotation.SuppressLint("InlinedApi")   // CATEGORY_SECONDARY_HOME je samo niz
    override fun onCreate(savedInstanceState: Bundle?) {
        // Zunanji pregled 3. 11. 2026: alias Domov kaze naravnost sem - varnostna vrata in lovilec padcev sta PRVO dejanje.
        val domovNamera = intent?.let { it.hasCategory(Intent.CATEGORY_HOME) || it.hasCategory(Intent.CATEGORY_SECONDARY_HOME) } == true
        val vrnjen = domovNamera && Zaganjalnik.preveriObZagonu(this)
        Zaganjalnik.namestiZascito(this)
        if (vrnjen) { super.onCreate(savedInstanceState); finish(); return }
        // Neodvisni pregled 3. 11. 2026: padec doma v onCreate/onStart/onResume se mora steti - zastavica »dom spredaj« se
        // postavi ob nameri HOME takoj, ne sele v onResume (sicer zanke padcev varnostna vrata ne ujamejo).
        if (domovNamera) Zaganjalnik.domNaZaslonu(this, true)
        super.onCreate(savedInstanceState)
        // Pregled 3. 11. 2026: alias Domov kaze sem (ne vec na DomovActivity) - predgretje Medijskega centra kot prej.
        Predgretje.zazeni(this)
        // Pregled doma 5. 11. 2026 (10): shranjene ploscice »razdelek:« enkrat iz shrambe (prej jih je skrival samo filter).
        Priljubljene.pocistiRazdelke(this)
        koren = FrameLayout(this)
        zatemnitevOzadja = View(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            alpha = 0f
        }
        koren.addView(zatemnitevOzadja, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        vsebina = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        uporabiVarenRob()
        glavaPogled = glava()
        vsebina.addView(glavaPogled, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        lupaPogled = lupa()
        vsebina.addView(lupaPogled, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val rob = (resources.displayMetrics.widthPixels * 0.2f).toInt()
            marginStart = rob; marginEnd = rob; topMargin = dp(10)
        })
        // Lastnik 3. 11. 2026 17:40 + svetovalec arena.ai: iskalni nacin cez ves zaslon - zadetki pod lupo, tipkovnica spodaj; ura, vreme, ploscice in spodnja vrstica so med iskanjem skriti (prej so zadetki prekrili ploscice).
        val tipkovnica = object : LinearLayout(this) {
            override fun setVisibility(v: Int) { super.setVisibility(v); glavna.post { osveziIskalniNacin() } }

            // GOR z zgornje vrste tipk: na najblizji zadetek nad tipkovnico ali na izbrani filter, ne na geometrijsko
            // najblizji filter (preverba TV 19:30: GOR je pristal na »Datoteke«).
            override fun focusSearch(focused: View?, direction: Int): View? {
                val n = super.focusSearch(focused, direction)
                if (direction != View.FOCUS_UP || n == null || jePotomec(n, this)) return n
                return najblizjiZadetekNad(focused) ?: izbranGumb() ?: poljeLupe
            }
        }.apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; tag = "lupaTipkovnica"
        }
        tipkovnicaLupe = tipkovnica

        val okvirVsebine = FrameLayout(this)
        val spodnjiDel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ozadjeLupe = spodnjiDel

        // Lastnik 2. 11. 2026 16:43 (fotografija TV): vrsta »Nadaljuj« (naloga 49) je spodnjo vrstico stisnila na 18 px
        // in gumb predvajalnika postavila cez ploscice; dom ostane ENA vrstica (lastnik 27. 10.). Nedavno je v lupi.
        // Lastnik 27. 10. 2026: ENA vrstica - priljubljene spletne in namescene aplikacije in »+ Dodaj«, plosce po zgledu
        // (zaobljene, brez obrobe; obroba samo s fokusom). Vse aplikacije so za gumbom Aplikacije v spodnji vrstici.
        vrstaAplikacij = object : LinearLayout(this) {
            // Pregled lupe 5. 11. 2026 (10): starsu Android klice focusSearch(focused, direction) - prepis
            // focusSearch(direction) se ni nikoli izvedel. DOL na mini samo, ko je odprt (kot dispatchKeyEvent).
            override fun focusSearch(focused: View?, direction: Int): View? {
                if (direction == View.FOCUS_UP) {
                    // Preverba TV 5. 11. 2026 (N4): ploscica, s katere gre fokus GOR v lupo - DOL iz lupe se vrne nanjo.
                    val n = super.focusSearch(focused, direction)
                    if (n != null && ::lupaPogled.isInitialized && jePotomec(n, lupaPogled)) ploscicaPredLupo = focused?.tag as? String
                    return n
                }
                if (direction == View.FOCUS_DOWN) {
                    val mini = dock?.aktivniPogledZaFokus
                    if (mini != null && PokrajinaPravila.dolNaMini(dock?.jeOdprt == true, mini.isShown && mini.isFocusable)) return mini
                    if (::dok.isInitialized) {
                        najblizjiPogledX(dok, focused ?: findFocus())?.let { return it }
                    }
                }
                return super.focusSearch(focused, direction)
            }
        }.apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(4), dp(10), dp(4), dp(10)) }
        val drsnik = object : HorizontalScrollView(this) {
            override fun requestChildRectangleOnScreen(child: View, rectangle: android.graphics.Rect, immediate: Boolean): Boolean {
                val rob = dp(48 + 12)
                rectangle.left -= rob
                rectangle.right += rob
                return super.requestChildRectangleOnScreen(child, rectangle, immediate)
            }
        }.apply {
            isHorizontalScrollBarEnabled = false; clipToPadding = false; clipChildren = false
            isHorizontalFadingEdgeEnabled = true; setFadingEdgeLength(dp(48))
            addView(vrstaAplikacij)
        }
        val okvirDrsnika = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        okvirDrsnika.addView(drsnik, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val puscica = TextView(this).apply {
            text = "›"
            textSize = 24f
            setTextColor(osBarva(R.color.os_besedilo))
            contentDescription = getString(R.string.pk_vec)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        okvirDrsnika.addView(puscica, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END))
        
        val osveziPuscico = {
            val vidno = drsnik.width > 0 && drsnik.scrollX < (drsnik.getChildAt(0)?.width ?: 0) - drsnik.width - dp(10)
            val zadnjaSFokusom = vrstaAplikacij.childCount > 0 && vrstaAplikacij.getChildAt(vrstaAplikacij.childCount - 1).hasFocus()
            puscica.visibility = if (vidno && !zadnjaSFokusom) View.VISIBLE else View.GONE
        }
        drsnik.setOnScrollChangeListener { _, _, _, _, _ -> osveziPuscico() }
        vrstaAplikacij.viewTreeObserver.addOnGlobalFocusChangeListener { _, _ -> osveziPuscico() }
        vrstaAplikacij.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> osveziPuscico() }

        // Lastnik 28. 10. 2026: vrstica pod iskalno lupo - mini predvajalnik (nad spodnjo vrstico) je ne prekriva vec.
        spodnjiDel.addView(okvirDrsnika, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
        spodnjiDel.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        dok = plavajocaVrstica()
        dok.addOnLayoutChangeListener { _, _, t, _, b, _, st, _, sb -> if (t != st || b != sb) { robDocka(); prilagodiVisinoPlosc(); glavna.post { prilagodiPloscoZadetkov() } } }
        spodnjiDel.addView(dok, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        okvirVsebine.addView(spodnjiDel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Naloga 42 E: zadetki lupe kot na racunalniku (programi, datoteke, nastavitve, mediji, splet) - samo med iskanjem.
        zadetki = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = steklo(20, fokusMogoc = false)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        // Seznam drsi sam (visina je stalna: MATCH_PARENT v okvirju nad ploscicami), spodnja vrstica se ne skrci (lastnik
        // 2. 11. 2026: odstranjena vrstica »Nadaljuj« jo je stisnila na 18 px). GOR s prvega zadetka gre na izbrani filter.
        val seznam = object : android.widget.ScrollView(this) {
            override fun focusSearch(focused: View?, direction: Int): View? {
                // Najprej vrstica v seznamu (iskanje samo v njem): iskanje po celem oknu je izbralo ploscico za plosco in
                // fokus je obstal, ceprav je bila vrstica tik pod njim (lovec napak 3. 11. 2026).
                val vSeznamu = android.view.FocusFinder.getInstance().findNextFocus(this, focused, direction)
                LupaPravila.ciljVPlosci(vSeznamu, null, false)?.let { return it }
                // Preverba TV 19:43: iz odprte plosce fokus nikoli ne uide na ploscice za njo. GOR s prve vrstice gre na
                // izbrani filter (zadetki) ali na polje (zgodovina), drugam ostane.
                if (direction == View.FOCUS_UP) return when (LupaPravila.gorIzSeznama(vrstaIzbire.visibility == View.VISIBLE)) {
                    LupaPravila.Fokus.FILTER -> izbranGumb() ?: poljeLupe
                    else -> poljeLupe
                }
                // Tipkovnica je pod zadetki (lastnik 17:54): DOL z zadnje vrstice gre na najblizjo tipko pod njo.
                if (direction == View.FOCUS_DOWN && focused != null && ::tipkovnicaLupe.isInitialized && tipkovnicaLupe.visibility == View.VISIBLE) {
                    val r = android.graphics.Rect()
                    focused.getDrawingRect(r)
                    koren.offsetDescendantRectToMyCoords(focused, r)
                    koren.offsetRectIntoDescendantCoords(tipkovnicaLupe, r)
                    android.view.FocusFinder.getInstance().findNextFocusFromRect(tipkovnicaLupe as ViewGroup, r, View.FOCUS_DOWN)?.let { return it }
                }
                return focused
            }

            // ScrollView GOR brez vrstice nad fokusom porabi za drsenje (arrowScroll), ce je seznam podrsan - fokus je
            // obstal na prvi vrstici. Tako GOR gre naprej v focusSearch (filter ali polje); seznam se vrne na vrh (glava).
            override fun executeKeyEvent(e: KeyEvent): Boolean {
                // Lastnik 4. 11. 2026 05:18: pod »Vse« seznam ne drsi (LupaPravila.seznamDrsi). Tipke gredo v focusSearch
                // zgoraj (tipkovnica, filter, polje), ScrollView jih ne porabi za drsenje v skrite vrstice.
                if (!LupaPravila.seznamDrsi(izbiraLupe) && e.action == KeyEvent.ACTION_DOWN && e.keyCode in TIPKE_DRSENJA) {
                    if (scrollY != 0) scrollTo(0, 0)
                    return false
                }
                if (e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_DPAD_UP && !e.isAltPressed) {
                    val f = findFocus()?.takeIf { it !== this }
                    val nad = f != null && android.view.FocusFinder.getInstance().findNextFocus(this, f, View.FOCUS_UP) != null
                    if (f != null && !LupaPravila.seznamPorabiGor(nad)) { scrollTo(0, 0); return false }
                }
                return super.executeKeyEvent(e)
            }

            // Fokus na vrstici ne podrsa seznama pod »Vse« (vse vidne vrstice so ze cele v plosci), podrsan se vrne na vrh.
            override fun computeScrollDeltaToGetChildRectOnScreen(r: android.graphics.Rect): Int =
                if (LupaPravila.seznamDrsi(izbiraLupe)) super.computeScrollDeltaToGetChildRectOnScreen(r) else -scrollY

            // Miska (kolesce) in dotik pod »Vse« ne drsita v prazen prostor; klik na vrstico ostane.
            override fun onGenericMotionEvent(e: android.view.MotionEvent): Boolean =
                if (LupaPravila.seznamDrsi(izbiraLupe)) super.onGenericMotionEvent(e) else false

            override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean =
                if (LupaPravila.seznamDrsi(izbiraLupe)) super.onInterceptTouchEvent(e) else false
        }.apply {
            // Lastnik 3. 11. 2026 18:12 (fotografija TV): brez obrezovanja je seznam risal cez tipkovnico pod njim. Seznam
            // obreze svojo vsebino; rob 6 dp ostane za poudarek fokusa.
            clipToPadding = true; clipChildren = true
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(zadetki, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> glavna.post { obreziPlosco() } }
        }
        zadetki.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> glavna.post { obreziPlosco() } }
        vrstaIzbire = vrstaFiltrov()
        // Filtri so ena vrstica nad seznamom, sirsa od seznama (80 % zaslona), da gre vseh sedem brez drsenja (lastnik 19:03).
        zadetkiDrsnik = object : LinearLayout(this) {
            // Odprta plosca je modalna: ploscice in spodnja vrstica za njo so brez fokusa (lovec napak 3. 11. 2026: DESNO s
            // polja je pristal na ploscici RTV SLO pod plosco). Vse poti, ki plosco odprejo ali zaprejo, gredo cez to.
            override fun setVisibility(v: Int) {
                super.setVisibility(v)
                if (::ozadjeLupe.isInitialized) ozadjeLupe.descendantFocusability =
                    if (LupaPravila.ozadjeFokusno(v == View.VISIBLE)) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
                glavna.post { osveziIskalniNacin() }
            }

            // Dotik ali miska na praznem delu plosce ne zadene ploscice pod njo: vrstice in filtri dobijo dotik prvi, ostanek
            // porabi plosca. Ni klikljiva (TalkBack je ne najavi kot gumb), zato ni performClick ne opisa.
            override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
                super.dispatchTouchEvent(e)
                return true
            }
        }.apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; tag = "zadetkiDrsnik"
            clipChildren = false; clipToPadding = false
            // Zunanji pregled 3. 11. 2026: na ozkem zaslonu (ali vecji pisavi) sedem filtrov ne gre v vrstico - Nastavitve so
            // padle z zaslona. Vrstica zdaj drsi, gumb s fokusom se sam premakne v pogled (HorizontalScrollView).
            addView(android.widget.HorizontalScrollView(this@PokrajinaActivity).apply {
                isHorizontalScrollBarEnabled = false; isFillViewport = true; clipChildren = false; clipToPadding = false
                isFocusable = false
                addView(vrstaIzbire, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
            addView(seznam, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        // Lastnik 3. 11. 2026 17:54: sprotni zadetki takoj pod iskalno lupo (iste sirine kot lupa), tipkovnica nizje na dnu.
        val telo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // Brez zadetkov (prazna lupa brez zgodovine) ostane tipkovnica spodaj, ne skoci pod polje.
            gravity = Gravity.BOTTOM
            clipChildren = false; clipToPadding = false
            // Lastnik 19:32: tipkovnica malo nizje, plosca toliko visja, da so naslovnice cele.
            setPadding(0, dp(6), 0, dp(2))
        }
        // Lastnik 19:38: plosca zadetkov sirsa od lupe, da je vseh 8 naslovnic vidnih brez drsenja levo in desno.
        val robLupe = (resources.displayMetrics.widthPixels * 0.07f).toInt()
        telo.addView(zadetkiDrsnik, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            marginStart = robLupe; marginEnd = robLupe
        })
        telo.addView(tipkovnica, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(6)
        })
        okvirVsebine.addView(telo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Preverba TV 4. 11. 2026: dolg pritisk OK je zacel premik brez napisa, levo/desno je nato nehote premaknil Splet na
        // konec vrstice. Isto besedilo kot premik priljubljenih (DomovActivity), lebdi nad vsebino in ne premakne vrstic.
        namigPremika = TextView(this).apply {
            text = getString(R.string.os_premakni_namig)
            textSize = 18f
            setTextColor(osBarva(R.color.os_opozorilo))
            background = steklo(14, fokusMogoc = false)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            visibility = View.GONE
            // Bralnik zaslona dobi napis z najavo ob zacetku premika (pokaziNamigPremika), ne se enkrat ob fokusu.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        okvirVsebine.addView(namigPremika, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        okvirVsebine.addOnLayoutChangeListener { _, _, t, _, b, _, st, _, sb -> if (b - t != sb - st) glavna.post { prilagodiPloscoZadetkov() } }
        vsebina.addView(okvirVsebine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        koren.setOnLongClickListener { menijOzadja(); true }

        preliv = View(this)
        koren.addView(preliv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        koren.addView(vsebina, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(koren)
        DomacaLupa.pozabiStaroIzbiro(this)
        if (intent?.categories?.contains(Intent.CATEGORY_HOME) == true) Zaganjalnik.zabeleziZagonDomov(this)
        if (Zaganjalnik.vrnjenPoPadcu(this)) pokaziVrnjenPoPadcu()
    }

    /** Naloga 49 I: dolg pritisk na ozadje (miska ali dotik) - Videz in, ce sme, vrnitev prejsnjega zaganjalnika. */
    private fun menijOzadja() {
        val dejanja = mutableListOf(
            getString(R.string.os_videz) to { odpri(Intent(this, VidezActivity::class.java)) },
            getString(R.string.os_skrite_naslov) to { SkriteAplikacijeMeni.pokazi(this) { narisiAplikacije() } }
        )
        if (Zaganjalnik.smeOpustiti(this)) {
            dejanja.add(getString(R.string.pk_zaganjalnik_opusti) to { Zaganjalnik.vrniTovarniskega(this) })
        }
        val okno = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setItems(dejanja.map { it.first }.toTypedArray()) { _, i -> dejanja[i].second() }
            .setNegativeButton(getString(R.string.os_preklici), null)
            .create()
        Kontroler.pokazi(okno)
        okno.show()
    }

    /** Varen rob (Videz, privzeto 40 dp kot prej); ob vsakem onStart, da sprememba v Videzu velja brez ponovnega zagona. */
    private fun uporabiVarenRob() {
        val rob = PokrajinaPravila.varenRob(shramba().getInt(PokrajinaPravila.KLJUC_VAREN_ROB, PokrajinaPravila.VAREN_ROB_DP))
        vsebina.setPadding(dp(rob), dp(24), dp(rob), dp(18))
    }

    private fun pokaziVrnjenPoPadcu() {
        android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(R.string.zg_padec_naslov)
            .setMessage(R.string.nz_padec_opis)
            .setPositiveButton(R.string.zg_padec_znova) { _, _ -> if (!Zaganjalnik.zahtevajVlogo(this)) Zaganjalnik.pokaziNavodila(this) }
            .setNegativeButton(android.R.string.ok, null)
            .let { Kontroler.pokazi(it.show()) }
    }

    /**
     * Lastnik 1. 11. 2026: Claude je ostal v pomnilniku (170 MB), ceprav ga ze ure ni uporabljal - zapiranje ob menjavi
     * zajame samo aplikacijo, ki jo uporabnik ravnokar zapusti. Ob vrnitvi na domaci zaslon zato pocistimo vse
     * aplikacije v ozadju (kot DomovActivity); glasba, ki igra, ostane (Pomnilnik.pocistiOzadje meri zvok).
     */
    override fun onResume() {
        super.onResume()
        Zaganjalnik.domNaZaslonu(this, true)
        // Tipka Viri (21. 11. 2026): pravi domaci zaslon TV je ta (ZaganjalnikAlias kaze sem), DomovActivity se na TV
        // skoraj nikoli ne odpre - zato alias zaslona virov ni bil nikoli vklopljen in tipka SOURCES ni pokazala nicesar.
        ViriActivity.uskladi(this)
        // Zunanji pregled 3. 11. 2026: komentar zgoraj je to obljubljal, klic pa je bil samo po minuti mirovanja in brez
        // nalozenega posnetka (po filmu v pavzi nikoli). Kot DomovActivity: ob vsaki vrnitvi domov, cez 3 s;
        // pocistiOzadje samo preveri, ali zvok res igra (pavza ni zvok v ozadju).
        Pomnilnik.vrnitevDomov()   // nazadnje zagnana aplikacija je bila v rabi do zdaj (lastni zapis uporabe)
        Pomnilnik.pocistiObVrnitviDomov(this)
        // Naloga 45 G: ponudba »Dodam na dom?« sele ob vrnitvi domov - zagon aplikacije ni nikoli cakal na okno.
        // Ponudba se ob prikazu pobrise, zato je najvec enkrat.
        glavna.post { if (!isFinishing && !isDestroyed) Priljubljene.ponudiCakajoco(this) { narisiAplikacije() } }
        if (vrniFokus) koren.post { postaviVrnjeniFokus(false) }
    }

    private val usbSprejemnik = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            narisiAplikacije()
        }
    }


    private var zadnjiFokusPogled: View? = null
    /** Oznaka pogleda, ki je imel fokus ob odhodu (gumb spodnje vrstice »dok:...« ali ploscica); preverba TV 4. 11. 2026. */
    private var oznakaFokusa: String? = null
    /** Fokus po vrnitvi se postavi enkrat - tudi po tem, ko okno spet dobi fokus (sistem ga sicer da drugam). */
    private var vrniFokus = false
    /** Pregled lupe 5. 11. 2026 (9): od onStart je prisla tipka - fokus je uporabnikov, vrnitev ga ne premakne vec. */
    private var tipkaPoVrnitvi = false

    private fun postaviVrnjeniFokus(koncno: Boolean) {
        if (isFinishing) return
        if (!PokrajinaPravila.obnoviFokus(vrniFokus, tipkaPoVrnitvi)) { vrniFokus = false; return }
        if (koncno) vrniFokus = false
        // Zadnji pogled s fokusom (ce je se na zaslonu in ni bil po oznaki), sicer pogled po oznaki ali prva ploscica.
        val f = zadnjiFokusPogled?.takeIf { oznakaFokusa == null && it.isAttachedToWindow && it.isShown }
        val oznaka = PokrajinaPravila.oznakaFokusaPoVrnitvi(oznakaFokusa,
            { koren.findViewWithTag<View>(it)?.let { v -> v.isShown && v.isFocusable } == true }, zadnjaPloscica)
        val v = f ?: oznaka?.let { koren.findViewWithTag<View>(it) }
            ?: (0 until vrstaAplikacij.childCount).map { vrstaAplikacij.getChildAt(it) }.firstOrNull { it.isFocusable }
        if (v != null && !v.isFocused) v.requestFocus()
    }
    private val posodobiZnacke = { osveziDokZnacke() }

    /** Namestitev ali odstranitev aplikacije, medtem ko je dom odprt: vrstica se takoj nariše znova. */
    private val obSpremembiPaketov: () -> Unit = { glavna.post { if (!isFinishing && !isDestroyed) narisiAplikacije() } }

    override fun onStart() {
        super.onStart()
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addDataScheme("file")
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(usbSprejemnik, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(usbSprejemnik, filter)
        link.dodaj(linkPoslusalec)
        Aplikacije.obSpremembiPaketov.add(obSpremembiPaketov)
        osveziLinkPiko()
        uporabiVarenRob()
        Ozadje.uporabi(this, koren)
        // Po zgledu tv-simple-home (Scrim): ura zgoraj in spodnja vrstica ostaneta berljivi tudi na svetli sliki.
        val alfa = PokrajinaPravila.alfaPreliva(Ozadje.zatemnitev(this))
        preliv.background = if (alfa == 0) null else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(alfa shl 24, 0, 0, alfa shl 24))
        glavna.post(tikUre)
        
        tipkaPoVrnitvi = false
        narisiAplikacije()
        // Naloga 49 D: zadnji fokus (ploscica, spodnji gumb), ce pogled se obstaja; sicer ista ploscica po oznaki.
        // Preverba TV 4. 11. 2026: gumb spodnje vrstice po oznaki (PokrajinaPravila.oznakaFokusaPoVrnitvi), znova tudi
        // po onResume in ko okno dobi fokus - prej je fokus pristal na zadnji ploscici. Pregled lupe 5. 11. 2026 (9): vse
        // tri poti gredo skozi postaviVrnjeniFokus in nobena ne premakne fokusa po prvi tipki uporabnika.
        vrniFokus = true
        koren.post { postaviVrnjeniFokus(false) }
        zbudi(animiraj = false)
        prikaziVreme()
        osveziVreme()
        // Naloga 42 B: mini predvajalnik kot na racunalniku - kaj igra, premor/naprej/nazaj/glasnost, odpri - brez
        // zapuscanja domacega zaslona (isti dock kot na starem domacem zaslonu, MiniPredvajalnik.naOknu).
        if (dock == null) dock = MiniPredvajalnik.naOknu(this) { odpri(GlasbaStoritev.namenKartice(this)) }
        // Vodja 27. 10. 2026 (TV beta 14): dock je bil cez spodnjo vrstico (med »Safeer Media« in »Settings« ikone niso bile
        // vidne) - pusti ji prostor; ob vsaki postavitvi vrstice znova (zasuk, velikost pisave).
        dok.post { robDocka() }
        GlasbaStoritev.poslusalci.add(medijiPoslusalec)
        OddaljenoPredvajanje.poslusalci.add(medijiPoslusalec)
        TujePredvajanje.poslusalci.add(medijiPoslusalec)
        TujePredvajanje.zagotovi(this)
        ZnackeObvestil.poslusalci.add(posodobiZnacke)
        osveziDokZnacke()   // ob vrnitvi iz Sporocil (prebrano, izbrisano) takoj, ne sele ob naslednjem obvestilu
        Posodobitve.preveri(this) { _, _ -> if (!isFinishing) osveziDokZnacke() }
        dock?.osvezi()
    }


    override fun onPause() {
        Zaganjalnik.domNaZaslonu(this, false)
        // Lastnik 8. 11. 2026: dolg OK, ki se je zacel pred odhodom (zagon aplikacije), je ob vrnitvi odprl meni ploscice.
        if (::koren.isInitialized) koren.cancelPendingInputEvents()
        super.onPause()
    }

    override fun onStop() {
        // Zunanji pregled 3. 11. 2026: ob odhodu doma (zagon aplikacije) prost WebView poola stran - zagnana aplikacija
        // dobi vec pomnilnika.
        try { LahkiWebViewPool.sprostiProstega() } catch (_: Throwable) { }
        ZnackeObvestil.poslusalci.remove(posodobiZnacke)
        // Pregled doma 5. 11. 2026 (5): odhod z doma (zagon aplikacije, okno druge aplikacije) konca premik ploscice ali
        // gumba - prej je po vrnitvi levo/desno se premikalo, napis premika pa je izginil sele s tipko.
        koncajPremikanje(); koncajPremikanjeDok()
        // Pregled lupe 5. 11. 2026 (11): lupa se spodaj zapre (zadetki izginejo) - fokus v lupi se zapomni kot zadnja
        // ploscica, sicer je po vrnitvi pristal na lupi.
        val f = currentFocus
        val vLupi = f != null && ((::lupaPogled.isInitialized && jePotomec(f, lupaPogled)) ||
            (::zadetkiDrsnik.isInitialized && jePotomec(f, zadetkiDrsnik)) || (::tipkovnicaLupe.isInitialized && jePotomec(f, tipkovnicaLupe)))
        zadnjiFokusPogled = if (vLupi) null else f
        oznakaFokusa = PokrajinaPravila.oznakaObOdhodu(
            f?.let { v -> generateSequence(v) { it.parent as? View }.firstOrNull { it.tag is String }?.tag as? String }, vLupi, zadnjaPloscica)
        try { unregisterReceiver(usbSprejemnik) } catch (_: Throwable) { }
        link.odstrani(linkPoslusalec)
        Aplikacije.obSpremembiPaketov.remove(obSpremembiPaketov)
        zbudi(animiraj = false)
        ustaviPreverboMirovanja()
        GlasbaStoritev.poslusalci.remove(medijiPoslusalec)
        OddaljenoPredvajanje.poslusalci.remove(medijiPoslusalec)
        TujePredvajanje.poslusalci.remove(medijiPoslusalec)
        dock?.ustavi()
        glavna.removeCallbacks(tikUre)
        // Medijski center ali drug program iz lupe: ob vrnitvi domaci zaslon brez starega iskanja (vodja 27. 10. 2026).
        zapriLupo()
        super.onStop()
    }

    private var dock: MiniPredvajalnik? = null

    /** Prostor pod dockom: od vrha spodnje vrstice do roba zaslona in se malo razmika. */
    /**
     * Preverba TV 2. 11. 2026 19:31: plosca zadetkov je s tremi skupinami segla cez spodnjo vrstico (ikone so se videle
     * skozi vrstice). Spodnji rob plosce je vsaj 16 dp nad IZMERJENIM vrhom vrstice (njen polozaj v postavitvi, brez
     * zamika animacije); seznam drsi v tej visini, vrstica obdrzi svojo visino.
     */
    private fun prilagodiPloscoZadetkov() {
        if (!::dok.isInitialized || !::zadetkiDrsnik.isInitialized) return
        val okvir = zadetkiDrsnik.parent as? View ?: return
        if (okvir.height == 0 || dok.height == 0) return
        var vrh = dok.top
        var p = dok.parent as? View
        while (p != null && p !== okvir) { vrh += p.top; p = p.parent as? View }
        if (p == null) return
        val lp = zadetkiDrsnik.layoutParams as? FrameLayout.LayoutParams ?: return
        val rob = LupaPravila.spodnjiRobPlosce(okvir.height, vrh, dp(16))
        if (lp.bottomMargin != rob) { lp.bottomMargin = rob; zadetkiDrsnik.layoutParams = lp }
    }

    private fun robDocka() {
        if (!::koren.isInitialized || dok.height == 0) return
        // Zunanji pregled 3. 11. 2026: dok je otrok spodnjega dela, ne korena - top je glede na starsa. Vrh doka v
        // koordinatah korena dobimo s sprehodom po starsih (kot prilagodiPloscoZadetkov).
        var vrh = dok.top
        var p = dok.parent as? View
        while (p != null && p !== koren) { vrh += p.top; p = p.parent as? View }
        if (p == null) return
        dock?.nastaviRob(koren.height - vrh + dp(8))
    }
    private val medijiPoslusalec: () -> Unit = { runOnUiThread { dock?.osvezi() } }

    /**
     * Preverba TV 28. 10. 2026 (beta 30): po tipki Domov je tipkovnica ostala odprta iz prejsnjega okna, fokus pa je bil na
     * iskalni lupi. Domaci zaslon tipkovnice nikoli ne pokaze sam (manifest stateAlwaysHidden); odpre jo samo OK na lupi.
     */
    override fun onWindowFocusChanged(imaFokus: Boolean) {
        super.onWindowFocusChanged(imaFokus)
        // Lastnik 8. 11. 2026: meni ploscice, odprt med zagonom aplikacije, je po njenem padcu ostal na zaslonu brez fokusa
        // (fokus je imelo glavno okno) - Nazaj in Domov nista delovala. Okno, ki je odprto, ko ima fokus glavno okno, zapremo.
        if (imaFokus) glavna.postDelayed({
            val m = odprtiMeni
            if (m != null && PokrajinaPravila.meniBrezFokusa(hasWindowFocus(), m.isShowing)) { odprtiMeni = null; try { m.dismiss() } catch (_: Throwable) { } }
        }, 800)   // pocasen prenos fokusa na okno menija (TV) ne sme zapreti pravkar odprtega menija
        if (imaFokus && vrniFokus) koren.post { postaviVrnjeniFokus(true) }
        // Pregled doma 5. 11. 2026 (4, 12): tipke v oknu (meni, potrditev) gredo oknu, ne dispatchKeyEvent - zadnjiVnos je
        // ostal star in zaslon je takoj po zaprtju okna zbledel (naslednja tipka pozrta). Vrnitev fokusa je vnos in znova
        // nastavi preverbo, ki med oknom ne tece. Ce zaslon miruje (fokus je vzelo sistemsko obvestilo), ga ne zbudimo.
        if (imaFokus && ::koren.isInitialized) {
            if (!mirujem) zbudi(animiraj = false)
            else if (!zaslonZatemnjen) nastaviPreverboMirovanja(PokrajinaPravila.zamikPreverbeMirovanja(zadnjiVnos,
                android.os.SystemClock.uptimeMillis(), PokrajinaPravila.MIROVANJE_MS * 2, false) ?: PokrajinaPravila.MIROVANJE_MS)
        }
        if (imaFokus && ::poljeLupe.isInitialized && !poljeLupe.showSoftInputOnFocus)
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Tipka Domov na domacem zaslonu (vodja 27. 10. 2026): razprta lupa se zapre in pokaze se domaci zaslon - prej je
        // Domov fokus namenoma vrnil v lupo in lupe z daljincem ni bilo mogoce zapreti.
        // Lastnik 1. 11. 2026: tipko Domov sistem ne poslje v dispatchKeyEvent, ampak kot namero HOME - tudi ta mora
        // zbuditi zaslon iz mirovanja (prvi pritisk samo zbudi, kot pri drugih tipkah).
        setIntent(intent)
        // Zunanji pregled 3. 11. 2026: dokaz, da smo domaci zaslon, tudi ob Domov v ze odprti Pokrajini (singleTask) -
        // sicer je Nazaj po zagonu z ikone zapustil dom (televizorji vrnejo svoj prestreznik Domov).
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) Zaganjalnik.zabeleziZagonDomov(this)
        // Pregled doma 5. 11. 2026 (11): dodatek os_vrni=naprave je prek izvozenega aliasa doma lahko poslala katerakoli
        // aplikacija in odprla neizvozeno NapraveActivity. Nasa pot (brskalnik po zaprtju Linka -> DomovActivity) seznam
        // naprav odpre sama in dodatka domu ne preda (DomovActivity.EXTRA_VRNI) - tu se dodatek samo zavrze.
        intent?.removeExtra("os_vrni")
        // Pregled Grok 2. 11. 2026: Domov konca tudi premikanje ploscice (prej je levo/desno po Domov se premikalo).
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) { koncajPremikanje(); koncajPremikanjeDok() }
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true && mirujem) { zbudi(); return }
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) zapriLupo()
    }

    /** Nazaj, Domov, odhod z zaslona: besedilo, predlogi in tipkovnica stran, fokus s polja navzdol na ploscice. */
    private fun zapriLupo(): Boolean {
        if (!::poljeLupe.isInitialized) return false
        // Preverba TV 28. 10. 2026 (beta 29): po OK v lupi je ostalo showSoftInputOnFocus = true, tudi ko lupa ni bila odprta -
        // ob tipki Domov je polje dobilo fokus in tipkovnica se je odprla sama. Fokus spet ne odpre tipkovnice, OK jo odpre.
        poljeLupe.showSoftInputOnFocus = false
        val tipkovnica = DomacaLupa.tipkovnicaOdprta(this)
        val vLupi = poljeLupe.hasFocus() || zadetkiDrsnik.hasFocus() || tipkovnica
        if (!PokrajinaPravila.zapriLupo(poljeLupe.text, zadetkiDrsnik.visibility == View.VISIBLE || tipkovnica, vLupi)) return false
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(poljeLupe.windowToken, 0)
        DomacaLupa.zapriTipkovnico(this)
        // Pregled 2. 11. 2026: setText("") sprozi TextWatcher - zamik odstranimo PO njem, sicer se je 250 ms pozneje
        // zgodovina iskanja spet pokazala cez ploscice.
        poljeLupe.setText("")
        glavna.removeCallbacks(iskanjeZamik)
        iskanjeSt++
        iskanjePoizvedba = ""
        // Lastnik 19:03: novo iskanje zacne na Vse (izbira velja samo v tej lupi).
        izbiraLupe = LupaPravila.obsegPo(izbiraLupe, lupaZaprta = true)
        osveziFiltre()
        zadetki.removeAllViews(); zadetkiDrsnik.visibility = View.GONE
        // Lastnik 3. 11. 2026 (TV): Domov v iskalnem nacinu ni naredil nic - ploscice so bile se skrite (nacin se osvezi
        // sele z zamikom), fokus je padel nazaj v prazno polje in to je znova pokazalo zgodovino. Nacin osvezimo takoj in
        // fokus damo prvi ploscici.
        osveziIskalniNacin()
        if (vLupi) {
            val prva = (0 until vrstaAplikacij.childCount).map { vrstaAplikacij.getChildAt(it) }.firstOrNull { it.isFocusable && it.visibility == View.VISIBLE }
            val dol = prva ?: poljeLupe.focusSearch(View.FOCUS_DOWN)?.takeIf { it !== poljeLupe }
            if (dol?.requestFocus() != true) { poljeLupe.clearFocus(); koren.requestFocus() }
        }
        return true
    }

    /** Domaci zaslon nima kam nazaj (kot pri zaganjalniku televizorja); razprta lupa se zapre. */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        // Nazaj zapira plasti od zgoraj: najprej vrstica znakov (fokus nazaj v polje), nato lupa.
        if (DomacaLupa.zapriTipkovnico(this)) { poljeLupe.requestFocus(); return }
        if (zapriLupo()) return
        if (DomacaLupa.nazaj(this)) return
        if (dock?.skrijCeOdprt() == true) return
        if (Zaganjalnik.jeIzbran(this)) return
        super.onBackPressed()
    }

    override fun dispatchKeyEvent(dogodek: KeyEvent): Boolean {
        val izvirnaKoda = dogodek.keyCode
        if (dogodek.action == KeyEvent.ACTION_DOWN) { tipkaPoVrnitvi = true; Pomnilnik.vnos() }   // ustavi ciscenje ozadja
        // Plosck A/B kot OK/Nazaj; ponovitev in cas ostaneta (dolg pritisk A odpre meni ploscice kot dolg OK).
        fun kot(koda: Int) = KeyEvent(dogodek.downTime, dogodek.eventTime, dogodek.action, koda, dogodek.repeatCount,
            dogodek.metaState, dogodek.deviceId, dogodek.scanCode, dogodek.flags, dogodek.source)
        val pretvorjen = if (izvirnaKoda == KeyEvent.KEYCODE_BUTTON_A) kot(KeyEvent.KEYCODE_DPAD_CENTER)
            else if (izvirnaKoda == KeyEvent.KEYCODE_BUTTON_B) kot(KeyEvent.KEYCODE_BACK)
            else dogodek
        
        // Pregled Grok 2. 11. 2026: v mirovanju prvi Nazaj najprej zbudi zaslon, tedenska napoved se skrije sele z naslednjim.
        if (!mirujem && pretvorjen.keyCode == KeyEvent.KEYCODE_BACK && ::teden.isInitialized && teden.visibility == View.VISIBLE) {
            zabeleziVnos()
            if (pretvorjen.action == KeyEvent.ACTION_UP) skrijTeden()
            return true
        }
        // Mirovanje: prvi pritisk samo zbudi vmesnik (tudi njegov ACTION_UP ne naredi nicesar).
        if (pretvorjen.action == KeyEvent.ACTION_DOWN) {
            zabeleziVnos()
            if (mirujem) { zbudi(); pogoltnjene.add(pretvorjen.keyCode); return true }
            if (pretvorjen.repeatCount > 0 && pretvorjen.keyCode in pogoltnjene) return true
        } else if (pretvorjen.action == KeyEvent.ACTION_UP && pogoltnjene.remove(pretvorjen.keyCode)) return true
        // Nacin premikanja plosce (lastnik 28. 10. 2026): levo/desno premika, OK/Nazaj konca.
        premikam?.let { id ->
            val t = PokrajinaPravila.tipkaPremikanja(pretvorjen.keyCode)
            if (t != null) {
                // Ponovitve drzanega OK (dolg pritisk, ki je premikanje zacel) premikanja ne koncajo.
                if (pretvorjen.action == KeyEvent.ACTION_DOWN && !(t == 0 && pretvorjen.repeatCount > 0)) {
                    if (t == 0) koncajPremikanje() else premakniPloscico(id, t)
                }
                return true
            }
            // GOR/DOL med premikom ne odneseta fokusa iz vrstice (prej je premik ostal vklopljen in je kasnejsi levo/desno
            // premaknil plosco, ki ni bila vec v fokusu). Enako kot premik priljubljenih v DomovActivity.
            if (PokrajinaPravila.pogoltneMedPremikanjem(pretvorjen.keyCode)) return true
        }
        premikamDok?.let { id ->
            val t = PokrajinaPravila.tipkaPremikanja(pretvorjen.keyCode)
            if (t != null) {
                if (pretvorjen.action == KeyEvent.ACTION_DOWN && !(t == 0 && pretvorjen.repeatCount > 0)) {
                    if (t == 0) koncajPremikanjeDok() else premakniDok(id, t)
                }
                return true
            }
            if (PokrajinaPravila.pogoltneMedPremikanjem(pretvorjen.keyCode)) return true
        }
        
        val koda = pretvorjen.keyCode
        if (PokrajinaPravila.jeMedijska(koda)) {
            val igra = try { GlasbaStoritev.trenutna() != null || GlasbaStoritev.tece() } catch (_: Throwable) { false }
            if (igra) {
                if (pretvorjen.action == KeyEvent.ACTION_DOWN) {
                    try {
                        when (koda) {
                            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                // Zunanji pregled 3. 11. 2026: video na pavzi ne zacne brez zaslona (zvok brez slike) - odpre
                                // celozaslonski predvajalnik, ki predvaja po pripeti povrsini.
                                val tipka = if (koda == KeyEvent.KEYCODE_MEDIA_PLAY) MiniPredvajalnikPravila.TIPKA_PLAY else MiniPredvajalnikPravila.TIPKA_PREKLOPI
                                if (MiniPredvajalnikPravila.tipkaNaDomu(tipka, GlasbaStoritev.trenutna()?.video == true, GlasbaStoritev.igra(),
                                        GlasbaStoritev.naZvocniku(), PredvajanjeActivity.odprt) == MiniPredvajalnikPravila.ODPRI_PREDVAJALNIK)
                                    MiniPredvajalnik.odpriCelZaslon(this)
                                else if (koda == KeyEvent.KEYCODE_MEDIA_PLAY) GlasbaStoritev.nadaljujTu()
                                else GlasbaStoritev.preklopiTu()
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> GlasbaStoritev.premorTu()
                            KeyEvent.KEYCODE_MEDIA_NEXT -> GlasbaStoritev.naslednjaTu()
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> GlasbaStoritev.prejsnjaTu()
                        }
                    } catch (_: Throwable) {}
                }
                return true
            }
        }
        if (koda == KeyEvent.KEYCODE_VOLUME_UP || koda == KeyEvent.KEYCODE_VOLUME_DOWN || koda == KeyEvent.KEYCODE_VOLUME_MUTE) {
            val naZvocniku = try { GlasbaStoritev.naZvocniku() && GlasbaStoritev.trenutna() != null } catch (_: Throwable) { false }
            if (naZvocniku) {
                if (pretvorjen.action == KeyEvent.ACTION_DOWN) {
                    val smer = if (koda == KeyEvent.KEYCODE_VOLUME_UP) 1 else if (koda == KeyEvent.KEYCODE_VOLUME_DOWN) -1 else 0
                    if (smer != 0) try {
                        si.safeer.tv.os.Zvocniki.glasnostZa(smer * si.safeer.tv.os.ZvocnikPravila.korakGlasnosti(si.safeer.tv.os.Zvocniki.najGlasnost, si.safeer.tv.os.Zvocniki.lestvicaZnana))
                    } catch (_: Throwable) {}
                }
                return true
            }
        }

        val tipkovnicaOdprta = ::poljeLupe.isInitialized && poljeLupe.hasFocus() && poljeLupe.showSoftInputOnFocus
        val lupaImaFokus = ::poljeLupe.isInitialized && poljeLupe.hasFocus()
        val lupaImaBesedilo = ::poljeLupe.isInitialized && poljeLupe.text?.isNotEmpty() == true

        // Zunanji pregled 3. 11. 2026: dokler je plosca zadetkov odprta, stevilke in kanal gor/dol ostanejo v lupi.
        val ploscaOdprta = ::zadetkiDrsnik.isInitialized && zadetkiDrsnik.visibility == View.VISIBLE
        if (pretvorjen.action == KeyEvent.ACTION_DOWN && !tipkovnicaOdprta && pretvorjen.repeatCount == 0 &&
            !LupaPravila.tipkaOstaneVLupi(koda, ploscaOdprta)) {
            // Zunanji pregled 3. 11. 2026: stevilke in kanal gor/dol veljajo samo, ko je fokus v vrstici ploscic; stejejo le
            // ploscice, ki so v celoti v oknu; prvi pritisk da fokus, drugi (na isti ploscici) odpre; brez ploscice tipke ne pojemo.
            val vVrstici = ::vrstaAplikacij.isInitialized && vrstaAplikacij.hasFocus()
            val drsnik = if (vVrstici) vrstaAplikacij.parent as? android.widget.HorizontalScrollView else null
            fun celeVOknu(): List<View> {
                val x = drsnik?.scrollX ?: 0
                val w = drsnik?.width ?: 0
                return (0 until vrstaAplikacij.childCount).map { vrstaAplikacij.getChildAt(it) }
                    .filter { it.isFocusable && it.isShown && it.left >= x && it.right <= x + w }
            }
            val indeks = PokrajinaPravila.indeksPloscice(koda)
            if (indeks != null && vVrstici && !lupaImaBesedilo && !lupaImaFokus) {
                val v = celeVOknu().getOrNull(indeks)
                if (v != null) {
                    if (v.hasFocus()) v.performClick() else v.requestFocus()
                    return true
                }
            }
            if (drsnik != null) PokrajinaPravila.smerStran(koda)?.let { smer ->
                drsnik.scrollBy(if (smer > 0) drsnik.width else -drsnik.width, 0)
                val vidne = celeVOknu()
                (if (smer > 0) vidne.firstOrNull() else vidne.lastOrNull())?.requestFocus()
                return true
            }
        }

        if (pretvorjen.action == KeyEvent.ACTION_DOWN && currentFocus !is android.widget.EditText) {
            if (DomacaLupa.znakTipke(pretvorjen) || pretvorjen.keyCode == KeyEvent.KEYCODE_DEL) {
                if (::poljeLupe.isInitialized) {
                    poljeLupe.requestFocus()
                    if (pretvorjen.keyCode != KeyEvent.KEYCODE_DEL) {
                        poljeLupe.append(String(Character.toChars(pretvorjen.unicodeChar)))
                    } else if (poljeLupe.text.isNotEmpty()) {
                        poljeLupe.text.delete(poljeLupe.text.length - PokrajinaPravila.dolzinaZadnjegaZnaka(poljeLupe.text), poljeLupe.text.length)
                    }
                    return true
                }
            }
        }

        // Tipka Meni / Nastavitve na daljincu (Menu, Settings, rdeči gumb na Philips TV): odpre možnosti nastavitev
        if (PokrajinaPravila.jeTipkaMenija(pretvorjen.keyCode)) {
            val tag = currentFocus?.tag as? String
            val naPloscici = tag != null && (tag.startsWith("splet:") || tag.startsWith("dok:") || tag.contains("."))
            if (naPloscici && super.dispatchKeyEvent(pretvorjen)) return true
            
            // Pregled Grok 2. 11. 2026: drzana tipka poslje vec ACTION_DOWN - nastavitve odpremo samo enkrat.
            if (pretvorjen.action == KeyEvent.ACTION_DOWN && pretvorjen.repeatCount == 0) {
                odpriNastavitveTv()
            }
            return true
        }

        // Možnost 1 (daljinec TV): navigacija med vrstico aplikacij, mini predvajalnikom in spodnjo vrstico
        if (pretvorjen.action == KeyEvent.ACTION_DOWN) {
            val mini = dock?.aktivniPogledZaFokus?.takeIf { it.isShown && it.isFocusable }
            val dockImaFokus = dock?.imaFokus == true || (mini != null && mini.hasFocus())
            // Zunanji pregled 3. 11. 2026: LEVO na prvi in DESNO na zadnji ploscici ostaneta (prej je fokus padel v prazno);
            // sicer naslednja ploscica, ki jo vrstica pomakne cisto v okno (tudi s povecavo ob fokusu).
            if ((pretvorjen.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || pretvorjen.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) &&
                ::vrstaAplikacij.isInitialized && vrstaAplikacij.hasFocus() && premikam == null) {
                val ploscice = (0 until vrstaAplikacij.childCount).map { vrstaAplikacij.getChildAt(it) }.filter { it.isFocusable && it.isShown }
                val zdaj = ploscice.indexOfFirst { it.hasFocus() }
                if (zdaj >= 0) {
                    val nasl = zdaj + if (pretvorjen.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                    val cilj = ploscice.getOrNull(nasl) ?: return true
                    if (cilj.requestFocus()) {
                        val r = android.graphics.Rect(0, 0, cilj.width, cilj.height)
                        val rob = dp(16)
                        r.inset(-rob, 0)
                        cilj.requestRectangleOnScreen(r, false)
                        return true
                    }
                }
            }
            if (pretvorjen.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (::vrstaAplikacij.isInitialized && vrstaAplikacij.hasFocus()) {
                    // Zunanji pregled 3. 11. 2026: tipko pojemo samo, ce fokus res pride na rocico (sicer obtici); DOL s ploscic
                    // gre na mini predvajalnik samo, ko je odprt - sicer naravnost na spodnjo vrstico pod isto X.
                    if (mini != null && PokrajinaPravila.dolNaMini(dock?.jeOdprt == true, true) && mini.requestFocus()) {
                        return true
                    } else if (::dok.isInitialized) {
                        // Lastnik 18. 11. 2026: pilula nedosegljiva - dnevnik razkrije, ali je pogleda ni ali requestFocus pade.
                        android.util.Log.i("SafeerPokrajina", "DOL na mini: mini=${mini != null} ${dock?.diagnostika()}")
                        val cilj = najblizjiPogledX(dok, vrstaAplikacij.findFocus())
                        if (cilj != null && cilj.requestFocus()) return true
                    }
                } else if (dockImaFokus) {
                    if (::dok.isInitialized) {
                        val cilj = najblizjiPogledX(dok, mini ?: currentFocus)
                        if (cilj != null && cilj.requestFocus()) return true
                    }
                }
            } else if (pretvorjen.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (::dok.isInitialized && dok.hasFocus()) {
                    // Gor z doka na mini samo, ce je odprt; sicer naravnost na ploscico (pregled 3. 11. 2026).
                    if (mini != null) {   // tocka 28: tudi zaprta pilula (prej samo odprt dock)
                        if (dock?.fokusiraj() == true || mini.requestFocus()) return true
                        android.util.Log.w("SafeerPokrajina", "GOR na mini: requestFocus ni uspel")
                    } else android.util.Log.i("SafeerPokrajina", "GOR na mini: pogleda ni ${dock?.diagnostika()}")
                    if (::vrstaAplikacij.isInitialized) {
                        val cilj = najblizjiPogledX(vrstaAplikacij, dok.findFocus())
                            ?: (zadnjaPloscica?.let { vrstaAplikacij.findViewWithTag<View>(it) })
                            ?: vrstaAplikacij.getChildAt(0)
                        if (cilj != null && cilj.requestFocus()) return true
                    }
                } else if (dockImaFokus) {
                    if (::vrstaAplikacij.isInitialized) {
                        val cilj = najblizjiPogledX(vrstaAplikacij, mini ?: currentFocus)
                            ?: (zadnjaPloscica?.let { vrstaAplikacij.findViewWithTag<View>(it) })
                            ?: vrstaAplikacij.getChildAt(0)
                        if (cilj != null && cilj.requestFocus()) return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(pretvorjen)
    }

    /** Poišče otroka v vsebniku, ki je vodoravno (X) najbližje sredini referenčnega pogleda. */
    private fun najblizjiPogledX(vsebnik: ViewGroup, vir: View?): View? {
        if (vsebnik.childCount == 0) return null
        val dejanskiVir = if (vir != null && vir !== vsebnik) (vir.findFocus() ?: vir) else null
        if (dejanskiVir == null || !dejanskiVir.isShown) {
            return (0 until vsebnik.childCount).map { vsebnik.getChildAt(it) }.firstOrNull { it.isFocusable && it.isShown }
        }
        val virLokacija = IntArray(2).also { dejanskiVir.getLocationOnScreen(it) }
        val virSredinaX = virLokacija[0] + dejanskiVir.width / 2

        var najboljsi: View? = null
        var najmanjsaRazdalja = Int.MAX_VALUE
        val lokacija = IntArray(2)

        for (i in 0 until vsebnik.childCount) {
            val otrok = vsebnik.getChildAt(i)
            if (!otrok.isShown || !otrok.isFocusable) continue
            otrok.getLocationOnScreen(lokacija)
            val otrokSredinaX = lokacija[0] + otrok.width / 2
            val razdalja = kotlin.math.abs(virSredinaX - otrokSredinaX)
            if (razdalja < najmanjsaRazdalja) {
                najmanjsaRazdalja = razdalja
                najboljsi = otrok
            }
        }
        return najboljsi ?: (0 until vsebnik.childCount).map { vsebnik.getChildAt(it) }.firstOrNull { it.isFocusable && it.isShown }
    }

    // ------------------------------------------------------------------ videz (barve iz teme)

    /** Steklena plosca nad ozadjem; s fokusom obroba v barvi poudarka (na TV mora biti fokus viden z dveh metrov). */
    private fun steklo(polmerDp: Int, fokusMogoc: Boolean = true): StateListDrawable {
        fun plosca(obroba: Int, debelina: Int, ozadje: Int) = GradientDrawable().apply {
            setColor(osBarva(ozadje)); cornerRadius = dp(polmerDp).toFloat(); setStroke(dp(debelina), osBarva(obroba))
        }
        fun ploscaFokus(polmerDp: Int): android.graphics.drawable.Drawable {
            val spodaj = GradientDrawable().apply {
                setColor(osBarva(R.color.os_kartica_steklo_fokus))
                cornerRadius = dp(polmerDp).toFloat()
                setStroke(dp(5), osBarva(R.color.os_mint))
            }
            val zgoraj = GradientDrawable().apply {
                setColor(android.graphics.Color.TRANSPARENT)
                cornerRadius = dp(polmerDp).toFloat()
                setStroke(dp(2), osBarva(R.color.os_ozadje))
            }
            return android.graphics.drawable.LayerDrawable(arrayOf(spodaj, zgoraj))
        }
        return StateListDrawable().apply {
            if (fokusMogoc) addState(intArrayOf(android.R.attr.state_focused), ploscaFokus(polmerDp))
            addState(intArrayOf(), plosca(R.color.os_kartica_obroba, 1, R.color.os_kartica_steklo))
        }
    }

    /** Povecava ob fokusu (brez nje pri zmanjsanem gibanju); obroba je v [steklo]. */
    private fun poudariFokus(v: View) {
        val prej = v.onFocusChangeListener
        v.setOnFocusChangeListener { p, ima ->
            prej?.onFocusChange(p, ima)
            val cilj = if (ima) PokrajinaPravila.povecava(zmanjsano()) else 1f
            val cas = PokrajinaPravila.trajanje(150, Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f), zmanjsano())
            if (cas == 0L) { p.scaleX = cilj; p.scaleY = cilj } else p.animate().scaleX(cilj).scaleY(cilj).setDuration(cas).start()
        }
    }

    private fun besedilo(niz: String, sp: Float, barva: Int = R.color.os_besedilo, krepko: Boolean = false) = TextView(this).apply {
        text = niz; setTextColor(osBarva(barva)); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (krepko) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
    }

    // ------------------------------------------------------------------ glava

    private fun glava(): View {
        val g = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        // Lastnik 27. 10. 2026: brez oznake »Safeer OS« levo zgoraj - glava ima samo vreme in uro.
        g.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        // Vreme: brez izbranega kraja ga ni (ne nadomestka). Lastnik 27. 10. 2026: kraj se izbere v Nastavitvah, ne s klikom
        // na uro (VremeKraj) - ura je samo prikaz.
        teden = object : HorizontalScrollView(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
                    skrijTeden()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            visibility = View.GONE
            isHorizontalScrollBarEnabled = false
        }
        tedenVrsta = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        teden.addView(tedenVrsta, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        g.addView(teden, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        // Lastnik 30. 10. 2026: klik na temperaturo pokaze tedensko napoved v zgornjem pasu (ne cez vsebino).
        vreme = besedilo("", 26f).apply {
            visibility = View.INVISIBLE
            id = View.generateViewId()
            isFocusable = true; isClickable = true
            setBackgroundResource(R.drawable.os_meni_postavka)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener { preklopiTeden() }
        }
        g.addView(vreme, LinearLayout.LayoutParams(dp(140), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(22) })
        val cas = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.END
            // Zgled lastnika 27. 10. 2026: ura v stekleni tabletki desno zgoraj (fokus doda obrobo iz [steklo]).
            // Lastnik 27. 10. 2026: ura brez okvirja in ni gumb (ni fokusa ne klika).
            setPadding(dp(18), dp(6), dp(18), dp(6))
            isFocusable = false; isClickable = false
        }
        ura = besedilo("", 34f, krepko = true).apply { gravity = Gravity.END }
        datum = besedilo("", 16f, R.color.os_umirjeno).apply { gravity = Gravity.END }
        cas.addView(ura); cas.addView(datum)
        g.addView(cas)
        return g
    }

    // ------------------------------------------------------------------ lupa

    private fun lupa(): View {
        val okvir = object : LinearLayout(this) {
            // Z vpisanim besedilom fokus iz polja ostane v plosci (filtri, seznam, vrstica znakov) - ne na glavo, mini
            // predvajalnik ali ploscice (lovec napak 3. 11. 2026: DESNO s polja na RTV SLO za plosco). Brez stranskih
            // ucinkov: TextView ob vezavi tipkovnice (onCreateInputConnection) klice focusSearch(GOR/DOL) samo za oznake -
            // ce bi tu zaprli plosco, se zgodovina ob fokusu na praznem polju sploh ne bi pokazala (TV 3. 11. 2026, 04:13).
            // Zapiranje plosce s praznega polja je v tipki polja (setOnKeyListener).
            override fun focusSearch(focused: View?, direction: Int): View? {
                val odprta = ::zadetkiDrsnik.isInitialized && zadetkiDrsnik.visibility == View.VISIBLE
                when (LupaPravila.izPolja(odprta, poljeLupe.text.isNullOrBlank(), direction == View.FOCUS_DOWN)) {
                    LupaPravila.IzPolja.PRIVZETO, LupaPravila.IzPolja.ZAPRI_PLOSCO -> {
                        // Preverba TV 5. 11. 2026 (N4): DOL na ploscico, s katere je uporabnik prisel GOR (prej najblizja SmartTube).
                        if (direction == View.FOCUS_DOWN && ::vrstaAplikacij.isInitialized) {
                            PokrajinaPravila.dolIzLupe(ploscicaPredLupo) { o ->
                                vrstaAplikacij.findViewWithTag<View>(o)?.let { it.isShown && it.isFocusable } == true
                            }?.let { o -> return vrstaAplikacij.findViewWithTag(o) }
                        }
                        return super.focusSearch(focused, direction)
                    }
                    LupaPravila.IzPolja.V_PLOSCI -> {
                        val n = super.focusSearch(focused, direction)
                        val tipkovnica = window.decorView.findViewWithTag<View>("lupaTipkovnica")
                        val vPlosci = n != null && (jePotomec(n, this) || jePotomec(n, zadetkiDrsnik) || (tipkovnica != null && jePotomec(n, tipkovnica)))
                        return LupaPravila.ciljVPlosci(null, n, vPlosci) ?: focused
                    }
                }
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = steklo(36)
            setAddStatesFromChildren(true)
            setPadding(dp(22), dp(6), dp(10), dp(6))
            minimumHeight = dp(64)
        }
        okvir.addView(ImageView(this).apply { setImageResource(R.drawable.os_ikona_isci); setColorFilter(osBarva(R.color.os_besedilo)) },
            LinearLayout.LayoutParams(dp(30), dp(30)))
        val polje = EditText(this).apply {
            setSingleLine(); background = null
            imeOptions = EditorInfo.IME_ACTION_SEARCH; inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(osBarva(R.color.os_besedilo)); setHintTextColor(osBarva(R.color.os_umirjeno))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setPadding(dp(16), dp(10), dp(8), dp(10))
            isFocusable = true; isFocusableInTouchMode = true
            // Daljinec: fokus tipkovnice ne odpre (sicer bi zakrila zaslon ob vsakem prehodu), OK jo odpre.
            showSoftInputOnFocus = false
            setOnKeyListener { v, koda, d ->
                // Pregled lupe 5. 11. 2026 (7): tudi Enter stevilcnice (sicer TextView naredi focusSearch DOL).
                val ok = LupaPravila.jeOkTipka(koda)
                // Pregled Grok 2. 11. 2026: na TV je OK skoraj vedno DPAD_CENTER - z vpisanim besedilom isce v izbranem obsegu
                // (prej je OK odprl samo tipkovnico, iskanje pa je sprozil le gumb tipkovnice).
                val niz = (v as EditText).text?.toString()?.trim().orEmpty()
                // Lastnik 19:03: DOL s polja gre na IZBRANI filter (ne na najblizji gumb); brez filtrov (zgodovina pod prazno
                // lupo) na prvo vrstico - preverba TV 19:43: prej je DOL zgodovino preskocil in pristal na ploscici zadaj.
                val dol = if (koda == KeyEvent.KEYCODE_DPAD_DOWN && d.action == KeyEvent.ACTION_DOWN)
                    LupaPravila.dolSPolja(zadetkiDrsnik.visibility == View.VISIBLE, vrstaIzbire.visibility == View.VISIBLE, prviVSeznamu() != null)
                else LupaPravila.Fokus.OSTANE
                val stran = when (koda) {
                    KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
                    KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
                    KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
                    else -> null
                }
                if (dol == LupaPravila.Fokus.FILTER || dol == LupaPravila.Fokus.PRVI) {
                    (if (dol == LupaPravila.Fokus.FILTER) izbranGumb() else prviVSeznamu())?.requestFocus()
                    true
                } else if (stran != null && d.action == KeyEvent.ACTION_DOWN && LupaPravila.izPolja(zadetkiDrsnik.visibility == View.VISIBLE,
                        niz.isEmpty(), false) == LupaPravila.IzPolja.ZAPRI_PLOSCO) {
                    // Prazno polje (samo zgodovina) ni past: plosca se zapre PRED iskanjem cilja (ploscice spet fokusne),
                    // fokus gre s polja kot pred 320c1ed8. Brez cilja zunaj polja zgodovina ostane odprta.
                    zadetkiDrsnik.visibility = View.GONE
                    val n = v.focusSearch(stran)
                    if (n != null && n !== v && !jePotomec(n, zadetkiDrsnik) && n.requestFocus()) iskanjeSt++
                    else zadetkiDrsnik.visibility = View.VISIBLE
                    true
                } else if (d.action == KeyEvent.ACTION_DOWN && d.repeatCount == 0 && ok) {
                    // Zunanji pregled 3. 11. 2026: vedno nasa vrstica znakov (sistemske zaslon ne pokaze - stateAlwaysHidden,
                    // daljinec Philips se javi kot tipkovnica); iskanje na tipki Isci v vrstici ali Enter prave tipkovnice.
                    when (LupaPravila.okTipkaNaPolju(koda, niz, DomacaLupa.obseg(this@PokrajinaActivity), DomacaLupa.tipkovnicaOdprta(this@PokrajinaActivity))) {
                        LupaPravila.OkTipka.ODPRI_VRSTICO -> {
                            DomacaLupa.odpriTipkovnico(this@PokrajinaActivity, v)
                            // Zgodovina pod prazno lupo sele ob OK (prej ob fokusu, lastnik 5. 11. 2026 05:04).
                            if (niz.isEmpty() && LupaPravila.odpriPlosco(LupaPravila.DogodekLupe.OK)) narisiZadetke("", vsili = true)
                        }
                        LupaPravila.OkTipka.ISCI -> DomacaLupa.izvedi(this@PokrajinaActivity, niz)
                        LupaPravila.OkTipka.NIC -> Unit
                    }
                    true
                } else if (ok && d.action == KeyEvent.ACTION_UP) {
                    // Spust OK/Enter ostane tu: TextView bi ob spustu Enter sam premaknil fokus navzdol (pregled lupe 5. 11. 2026, 7).
                    true
                } else false
            }
        }
        okvir.addView(polje, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        poljeLupe = polje
        polje.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                glavna.removeCallbacks(iskanjeZamik)
                glavna.postDelayed(iskanjeZamik, 250)
            }
        })
        polje.setOnFocusChangeListener { _, ima ->
            // Lastnik 5. 11. 2026 05:04: fokus sam iskalnega nacina ne odpre (LupaPravila.odpriPlosco), samo OK ali tipkanje.
            if (ima && polje.text.isNullOrBlank() && LupaPravila.odpriPlosco(LupaPravila.DogodekLupe.FOKUS)) narisiZadetke("", vsili = true)
            // Zgodovina (prazno polje) ne ostane cez ploscice, ko gre fokus z lupe drugam.
            else if (!ima && polje.text.isNullOrBlank()) polje.post {
                if (!polje.hasFocus() && !zadetkiDrsnik.hasFocus()) { zadetkiDrsnik.visibility = View.GONE; iskanjeSt++ }
            }
        }
        // Ista lupa kot na starem domacem zaslonu: »… na TV«, spletni naslov, iskanje v Medijih; brez mikrofona (lastnik 29. 10. 2026).
        DomacaLupa.prevzemi(this, polje, okvir, zMikrofonom = false) { }
        return okvir
    }

    // ------------------------------------------------------------------ zadetki lupe (naloga 42 E)

    private val iskanjeZamik = Runnable { if (!isFinishing && !isDestroyed) narisiZadetke(poljeLupe.text?.toString().orEmpty()) }
    /** Stevec iskanja: odgovor iskalnika za staro poizvedbo ne prepise novejsih zadetkov. */
    @Volatile private var iskanjeSt = 0

    /** Sprotni predlogi iz spleta (iskalnik uporabnika, isti kot v brskalniku); izklop v Nastavitvah novega zaganjalnika. */
    private fun spletniPredlogi(): Boolean = shramba().getBoolean(KLJUC_SPLET_PREDLOGI, SPLET_PREDLOGI_PRIVZETO)

    private fun vrsticaZadetka(ikona: Int, napis: String, zapre: Boolean = true, klik: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        isFocusable = true; isClickable = true
        background = steklo(12).apply { alpha = 0 }
        setOnFocusChangeListener { v, ima -> v.background.alpha = if (ima) 255 else 0 }
        setPadding(dp(10), dp(7), dp(10), dp(7))
        minimumHeight = dp(48)
        setOnClickListener { klik(); if (zapre) zapriLupo() }
        // Preverba TV 5. 11. 2026 (N11): opis na vozliscu s fokusom (prej samo besedilo v otroku, npr. »Isci v spletu: ...«).
        contentDescription = napis
        addView(ImageView(this@PokrajinaActivity).apply { setImageResource(ikona); setColorFilter(osBarva(R.color.os_mint)) },
            LinearLayout.LayoutParams(dp(22), dp(22)))
        addView(besedilo(napis, 16f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
    }

    /** Najvec filmov in serij v lupi (vrsta kartic); polna vrsta pomeni »vec« (stevilo s plusom). */
    private val NAJVEC_VIDEO = 8

    /** Kartice filmov in serij: naslovnica 2:3 in naslov v eni vrstici; vrsta drsi z fokusom. */
    private fun vrstaKartic(naslovi: List<Pair<String, String>>): View = vrstaKarticSSlikami(
        naslovi.map { (n, slika) -> Triple("video_$n", n, slika) }, dp(64), dp(96), znacka = { n -> znackaKakovostiLupe(n) }) { n, _ ->
        // Isto kot »Prikazi na TV«: film ali serija s tem naslovom se v Medijskem centru odpre sama.
        startActivity(Intent(this, GlasbaActivity::class.java).putExtra(GlasbaActivity.ISKANJE_BESEDA, n)
            .putExtra(GlasbaActivity.ISKANJE_NATANCNO, true))
    }

    /** Videi YouTube s predogledom 16:9 (lastnik 19:40); OK odpre video v aplikaciji za YouTube na TV. */
    private fun vrstaKarticYoutube(videi: List<Triple<String, String, String>>): View = vrstaKarticSSlikami(
        videi.map { (id, n, slika) -> Triple("yt_video_$id", n, slika) }, dp(112), dp(63)) { _, oznaka ->
        val id = oznaka.removePrefix("yt_video_")
        odpri(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Vodoravna vrsta kartic s sliko in naslovom v eni vrstici; vrsta drsi s fokusom. [kartice] = (oznaka, naslov, slika). */
    private fun vrstaKarticSSlikami(kartice: List<Triple<String, String, String>>, sirina: Int, visina: Int,
                                    znacka: ((String) -> Pair<String, String>?)? = null, klik: (String, String) -> Unit): View {
        val vrsta = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(2), dp(4), dp(2), dp(4)) }
        for ((oznaka, n, slika) in kartice) {
            val kartica = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true; isClickable = true
                tag = oznaka; contentDescription = n
                background = steklo(12).apply { alpha = 0 }
                setOnFocusChangeListener { v, ima -> v.background.alpha = if (ima) 255 else 0 }
                setPadding(dp(4), dp(4), dp(4), dp(4))
                setOnClickListener { klik(n, oznaka); zapriLupo() }
            }
            val slikaV = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(osBarva(R.color.os_kartica_steklo))
            }
            kartica.addView(slikaV, LinearLayout.LayoutParams(sirina, visina))
            kartica.addView(besedilo(n, 12f).apply { maxLines = 1; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END },
                LinearLayout.LayoutParams(sirina, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
            znacka?.invoke(n)?.let { (idZnacke, napis) ->
                kartica.addView(TextView(this).apply {
                    tag = "kakovost:$idZnacke"; text = napis; textSize = 10f; maxLines = 1; isSingleLine = true
                    setTextColor(if (napis.startsWith("⚠")) 0xFFFFB74D.toInt() else 0xFF1CE6F2.toInt())
                    visibility = if (napis.isBlank()) View.GONE else View.VISIBLE
                }, LinearLayout.LayoutParams(sirina, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            vrsta.addView(kartica, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
            if (slika.isNotBlank()) slikaLupe(slika, slikaV)
        }
        return android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; isFocusable = false
            addView(vrsta)
        }
    }

    /** Iskanje YouTube v ozadju: ena nit, zastarelo iskanje se preskoci pred omrezjem. */
    /**
     * Skupen OMEJEN izvajalec za drobno delo v ozadju (predlogi, vreme, znacka sporocil): 2 niti, vrsta 8, ob polni vrsti se
     * zavrze NAJSTAREJSE (zastarela poizvedba) - hitro tipkanje ne nabere niti (lastnik 13. 12. 2026, pregled D2b 5).
     */
    private val ozadjeDelavecL = lazy {
        java.util.concurrent.ThreadPoolExecutor(2, 2, 10, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue<Runnable>(8), { r -> Thread(r, "safeer-pokrajina-ozadje").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy()).apply { allowCoreThreadTimeOut(true) }
    }
    private val ozadjeDelavec by ozadjeDelavecL

    /** Kakovost znack lupe na LASTNI niti: iskanje videa (videoDelavec) ne caka za njo (lastnik 13. 12. 2026, pregled D2b 1). */
    private val kakovostDelavecL = lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "safeer-lupa-kakovost").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    }
    private val kakovostDelavec by kakovostDelavecL

    private val youtubeDelavecL = lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "safeer-lupa-youtube").apply { isDaemon = true } }
    }
    private val youtubeDelavec by youtubeDelavecL

    /** Naslovnice v lupi: majhen predpomnilnik v pomnilniku, ena nit, enaka varna pot kot v Medijskem centru. */
    private val slikeLupe = android.util.LruCache<String, android.graphics.Bitmap>(16)
    private val slikeLupeDelavecL = lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "safeer-lupa-slike").apply { isDaemon = true } }
    }
    private val slikeLupeDelavec by slikeLupeDelavecL

    private fun slikaLupe(url: String, v: ImageView) {
        slikeLupe.get(url)?.let { v.setImageBitmap(it); return }
        val shema = runCatching { android.net.Uri.parse(url).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        if (shema != "https" && shema != "http") return
        v.tag = url
        slikeLupeDelavec.execute {
            if (isFinishing || isDestroyed || v.tag != url) return@execute
            val px = MedijskiPredpomnilnik.NASLOVNICA_PX
            val b = try {
                (MedijskiPredpomnilnik.naslovnica(this, url) ?: SpletniVir.bajtiSlike(this, url))
                    ?.let { VarnaSlika.izBajtov(it, px) }?.let { MedijskiPredpomnilnik.zaPomnilnik(MedijskiPredpomnilnik.pomanjsaj(it, px)) }
            } catch (_: Throwable) { null }
            if (b != null) glavna.post {
                slikeLupe.put(url, b)
                if (!isFinishing && !isDestroyed && v.tag == url) v.setImageBitmap(b)
            }
        }
    }

    /** Nastavitve, ki jih najde lupa (nase zaslone in najpogostejse sistemske). */
    private fun nastavitveLupe(): List<Pair<String, Intent>> = listOf(
        getString(R.string.os_meni_nastavitve) to Intent(this, NastavitveActivity::class.java),
        getString(R.string.os_videz) to Intent(this, VidezActivity::class.java),
        getString(R.string.dov_naslov) to Intent(this, DovoljenjaActivity::class.java),
        getString(R.string.os_meni_naprave) to Intent(this, NapraveActivity::class.java),
        // Lastnik 3. 11. 2026 18:10 (nasvet): sistemske nastavitve, ki jih na TV iscejo najpogosteje; imeni sta
        // enaki v vseh jezikih.
        "Wi-Fi" to Intent(Settings.ACTION_WIFI_SETTINGS),
        "Bluetooth" to Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
    )

    /** Stevila zadetkov na filtrih (samo tocna; neznano = brez stevila). Na novo za vsako poizvedbo. */
    private val stevilaFiltrov = HashMap<String, String>()

    /**
     * Tocna stevila za filtre, ki iscejo samo na napravi (aplikacije, datoteke, nastavitve; videoteke so del »Video
     * vsebine«). Splet in YouTube nimata stevila (odprt splet), Video vsebine ga dobijo sele z odgovorom Medijskega centra.
     */
    private fun prestejKrajevne(q: String) {
        val vse = (Aplikacije.zadnjiZnani(this) ?: emptyList()).map { ZadetekAplikacije(it.ime, it, null) } +
            SpletneAplikacije.seznam(this).map { ZadetekAplikacije(it.ime.ifBlank { SpletneAplikacije.gostitelj(it.url) }, null, it) }
        val poSkupinah = LupaPravila.aplikacijePoSkupinah(vse, q, Int.MAX_VALUE, { it.ime }) { vrstaZadetka(it) }
        stevilaFiltrov[LupaPravila.OBSEG_APLIKACIJE] = poSkupinah.values.sumOf { it.size }.toString()
        stevilaFiltrov[LupaPravila.SKUPINA_VIDEOTEKE] = (poSkupinah[LupaPravila.SKUPINA_VIDEOTEKE]?.size ?: 0).toString()
        stevilaFiltrov[LupaPravila.OBSEG_DATOTEKE] = LupaPravila.najboljsi(
            Nadaljuj.seznam(this).filter { it.vrsta in ZaganjalnikPravila.VRSTE_DATOTEK }, q, Int.MAX_VALUE) { it.ime }.size.toString()
        stevilaFiltrov[LupaPravila.OBSEG_NASTAVITVE] = LupaPravila.najboljsi(nastavitveLupe(), q, Int.MAX_VALUE) { it.first }.size.toString()
    }

    /** Predlog iskanja kot cip: ena vrstica, celo besedilo ali tri pike na koncu, nikoli lom sredi besede. */
    private fun cipIskanja(niz: String, klik: () -> Unit): View = TextView(this).apply {
        text = niz; tag = "cip_$niz"
        isSingleLine = true; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        isFocusable = true; isClickable = true
        gravity = Gravity.CENTER
        minHeight = dp(40); minimumHeight = dp(40)
        setPadding(dp(16), 0, dp(16), 0)
        background = ozadjeFiltra()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(osBarva(R.color.os_besedilo))
        setOnClickListener { klik() }
    }

    /**
     * Lastnik 3. 11. 2026 18:30: pod »Vse« ni napol odrezanih vrstic - kar ne gre celo v ploscio, je skrito (filter
     * pokaze vse). Glava skupine brez vidne vrstice pod njo se skrije. INVISIBLE ne spremeni postavitve, zato brez zank.
     */
    private fun obreziPlosco() {
        val okno = zadetki.parent as? View ?: return
        val visina = okno.height - okno.paddingTop - okno.paddingBottom
        if (visina <= 0) return
        val vrste = ArrayList<Triple<View, Int, Boolean>>()
        fun zberi(g: ViewGroup, odmik: Int) {
            for (i in 0 until g.childCount) {
                val o = g.getChildAt(i)
                if (o.visibility == View.GONE) continue
                when {
                    o is VrsticeCipov -> for (j in 0 until o.childCount) o.getChildAt(j).let { c -> if (c.width > 0) vrste.add(Triple(c, odmik + o.top + c.bottom, false)) }
                    o is LinearLayout && o.orientation == LinearLayout.VERTICAL && !o.isFocusable && o.tag == null -> zberi(o, odmik + o.top)
                    else -> vrste.add(Triple(o, odmik + o.bottom, o.isAccessibilityHeading))
                }
            }
        }
        zberi(zadetki, 0)
        val vse = izbiraLupe == LupaPravila.OBSEG_VSE
        // Lastnik 4. 11. 2026 05:18: pod »Vse« seznam vedno zacne na vrhu (ne ostane podrsan od prejsnjega iskanja).
        if (!LupaPravila.seznamDrsi(izbiraLupe) && okno.scrollY != 0) okno.scrollTo(0, 0)
        for ((v, dno, _) in vrste) v.visibility = if (!vse || dno <= visina) View.VISIBLE else View.INVISIBLE
        if (!vse) return
        for (i in vrste.indices) {
            val (v, _, glava) = vrste[i]
            if (!glava || v.visibility != View.VISIBLE) continue
            val naslednja = vrste.getOrNull(i + 1)
            if (naslednja == null || naslednja.third || naslednja.first.visibility != View.VISIBLE) v.visibility = View.INVISIBLE
        }
    }

    /** Napis filtra (in ime skupine v praznem stanju). */
    private fun napisObsega(o: String): String = getString(when (o) {
        LupaPravila.OBSEG_VSE -> R.string.pk_lupa_obseg_vse
        LupaPravila.OBSEG_VIDEO -> R.string.pk_lupa_obseg_video
        LupaPravila.OBSEG_YOUTUBE -> R.string.pk_lupa_obseg_youtube
        LupaPravila.OBSEG_APLIKACIJE -> R.string.pk_lupa_programi
        LupaPravila.OBSEG_DATOTEKE -> R.string.os_meni_datoteke
        LupaPravila.OBSEG_NASTAVITVE -> R.string.os_meni_nastavitve
        else -> R.string.pk_lupa_obseg_splet
    })

    /** Izbira filtra v tej lupi; ni shranjena - vsako novo iskanje zacne na Vse (lastnik 19:03, LupaPravila.obsegPo). */
    private var izbiraLupe = LupaPravila.OBSEG_VSE
    private lateinit var vrstaIzbire: LinearLayout

    override fun obsegLupe(): String = izbiraLupe

    private fun izbranGumb(): View? =
        if (::vrstaIzbire.isInitialized && vrstaIzbire.visibility == View.VISIBLE) vrstaIzbire.findViewWithTag("obseg_$izbiraLupe") else null

    /** Prva vrstica seznama, na katero gre fokus (DOL s filtrov, OK na polju). */
    private fun prviVSeznamu(): View? {
        // Rekurzivno: predlogi so v mrezi znotraj skupine (zadetki -> skupina -> VrsticeCipov -> predlog).
        fun prvi(g: ViewGroup): View? {
            for (i in 0 until g.childCount) {
                val v = g.getChildAt(i)
                if (v.visibility != View.VISIBLE) continue
                if (v.isFocusable) return v
                if (v is ViewGroup) prvi(v)?.let { return it }
            }
            return null
        }
        prvi(zadetki)?.let { return it }
        return null
    }

    /** V seznamu je vsaj ena vidna vrstica za fokus, ki ni »Isci v spletu« (tag isci_splet). */
    private fun imaPravZadetek(): Boolean {
        fun ima(g: ViewGroup): Boolean {
            for (i in 0 until g.childCount) {
                val v = g.getChildAt(i)
                if (v.visibility != View.VISIBLE) continue
                if (v.isFocusable) { if (v.tag != "isci_splet") return true else continue }
                if (v is ViewGroup && ima(v)) return true
            }
            return false
        }
        return ima(zadetki)
    }

    /**
     * Ozadje filtra (lastnik 19:03): izbran = poln, z mint barvo in krepko; fokus = obroba v barvi besedila (tudi okrog
     * izbranega). Razlika ni samo v barvi (poln/obroba, krepko). Brez povecave ob fokusu.
     */
    private fun ozadjeFiltra(): StateListDrawable {
        val polmer = dp(24).toFloat()
        fun plosca(polnilo: Int, obroba: Int, debelina: Int) = GradientDrawable().apply {
            setColor(osBarva(polnilo)); cornerRadius = polmer; setStroke(dp(debelina), osBarva(obroba))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected, android.R.attr.state_focused), plosca(R.color.os_mint, R.color.os_besedilo, 3))
            addState(intArrayOf(android.R.attr.state_focused), plosca(R.color.os_kartica_steklo_fokus, R.color.os_besedilo, 3))
            addState(intArrayOf(android.R.attr.state_selected), plosca(R.color.os_mint, R.color.os_mint, 1))
            addState(intArrayOf(), plosca(R.color.os_kartica_steklo, R.color.os_umirjeno, 1))
        }
    }

    /**
     * ENA vrstica filtrov »Vse · Splet · Video vsebine · YouTube · Aplikacije · Datoteke · Nastavitve« (lastnik 2. 11. 2026,
     * 18:37-19:03): izbira pove, katere zadetke lupa prikaze in kaj naredi OK na polju. OK na filtru ga izbere in takoj
     * pokaze njegove zadetke; poizvedba in fokus na filtru ostaneta (gumbi se ne risejo znova). Vseh sedem je vidnih hkrati:
     * velikost crk se prilagodi sirini ([prilagodiFiltre]), brez drsenja in brez druge vrstice. LEVO/DESNO po filtrih (brez
     * kroga), DOL na prvi zadetek, GOR na polje.
     */
    private fun vrstaFiltrov(): LinearLayout {
        val vrsta = object : LinearLayout(this) {
            override fun focusSearch(focused: View?, direction: Int): View? {
                val n = super.focusSearch(focused, direction)
                return when (direction) {
                    View.FOCUS_DOWN -> prviVSeznamu() ?: focused
                    View.FOCUS_UP -> poljeLupe
                    // Brez kroga in brez skoka na ploscice pod seznamom: na robu vrstice fokus ostane. Sosed se isce samo v
                    // vrstici - iskanje po oknu je iz Datotek izbralo ploscico za plosco in Nastavitve niso bile dosegljive.
                    View.FOCUS_LEFT, View.FOCUS_RIGHT -> LupaPravila.ciljVPlosci(
                        android.view.FocusFinder.getInstance().findNextFocus(this, focused, direction), n, n != null && jePotomec(n, this)) ?: focused
                    else -> n
                }
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            clipChildren = false; clipToPadding = false
            visibility = View.GONE
            background = steklo(26, fokusMogoc = false)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            contentDescription = getString(R.string.pk_lupa_obseg)
        }
        for (o in redLupe()) {
            vrsta.addView(TextView(this).apply {
                text = napisObsega(o)
                tag = "obseg_$o"
                isFocusable = true; isClickable = true
                gravity = Gravity.CENTER
                maxLines = 1
                minHeight = dp(48); minimumHeight = dp(48)
                setPadding(dp(12), 0, dp(12), 0)
                background = ozadjeFiltra()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
                    intArrayOf(osBarva(R.color.os_ozadje), osBarva(R.color.os_besedilo))))
                // Lastnik 3. 11. 2026 18:02: uporabnik sam razvrsti filtre (in skupine pod Vse) - dolg pritisk OK na filtru.
                if (o != LupaPravila.OBSEG_VSE) setOnLongClickListener { razvrstiFilter(o); true }
                setOnClickListener {
                    if (izbiraLupe == o) return@setOnClickListener
                    izbiraLupe = LupaPravila.obsegPo(o, lupaZaprta = false)
                    osveziFiltre()
                    narisiZadetke(poljeLupe.text?.toString().orEmpty(), vsili = true)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(RAZMIK_FILTROV_DP); marginEnd = dp(RAZMIK_FILTROV_DP)
            })
        }
        vrsta.addOnLayoutChangeListener { _, l, _, r, _, sl, _, sr, _ -> if (r - l != sr - sl) prilagodiFiltre() }
        return vrsta
    }

    /** Vrstni red filtrov, ki ga je izbral uporabnik (LupaPravila.vrstniRed: Vse prvi, nov filter na konec). */
    private fun redLupe(): List<String> = LupaPravila.vrstniRed(
        getSharedPreferences("safeer_os", Context.MODE_PRIVATE).getString(KLJUC_RED_LUPE, "").orEmpty().split(",").filter { it.isNotBlank() })

    private fun razvrstiFilter(o: String) {
        fun premakni(smer: Int) {
            val red = LupaPravila.premakni(redLupe(), o, smer)
            getSharedPreferences("safeer_os", Context.MODE_PRIVATE).edit().putString(KLJUC_RED_LUPE, red.joinToString(",")).apply()
            // Gumbi v novem vrstnem redu; isti pogledi, zato fokus ostane na premaknjenem filtru.
            val gumbi = red.mapNotNull { vrstaIzbire.findViewWithTag<View>("obseg_$it") }
            val lp = gumbi.map { it.layoutParams }
            vrstaIzbire.removeAllViews()
            gumbi.forEachIndexed { i, g -> vrstaIzbire.addView(g, lp[i]) }
            vrstaIzbire.findViewWithTag<View>("obseg_$o")?.requestFocus()
            narisiZadetke(poljeLupe.text?.toString().orEmpty(), vsili = true)
        }
        val dejanja = listOf(getString(R.string.os_spletne_levo) to { premakni(-1) }, getString(R.string.os_spletne_desno) to { premakni(1) })
        val okno = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(napisObsega(o))
            .setItems(dejanja.map { it.first }.toTypedArray()) { _, i -> dejanja[i].second() }
            .setNegativeButton(getString(R.string.os_preklici), null)
            .create()
        Kontroler.pokazi(okno)
        okno.show()
    }

    /** Izbran filter: poln in krepko; TalkBack: »<ime>, filter, izbran / ni izbran«. */
    private fun osveziFiltre() {
        if (!::vrstaIzbire.isInitialized) return
        for (o in LupaPravila.OBSEGI) {
            val g = vrstaIzbire.findViewWithTag<TextView>("obseg_$o") ?: continue
            val da = o == izbiraLupe
            // Lastnik 3. 11. 2026 (slika TV 17:59): stevilo zadetkov ob filtru, ce je znano.
            g.text = stevilaFiltrov[o]?.let { "${napisObsega(o)} ($it)" } ?: napisObsega(o)
            g.isSelected = da
            g.typeface = if (da) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.DEFAULT
            g.contentDescription = getString(if (da) R.string.pk_lupa_filter_izbran else R.string.pk_lupa_filter_ni_izbran, napisObsega(o))
        }
    }

    /**
     * Sedem filtrov v eni vrstici: najvecja velikost crk (15 do 12 sp), pri kateri gredo vsi v sirino vrstice. Merjeno s
     * krepko pisavo (izbran filter je krepak in sirsi). Ce ne gre niti 12 sp, ostane 12 sp in zapis v dnevnik.
     */
    private fun prilagodiFiltre() {
        val prostor = (vrstaIzbire.width - vrstaIzbire.paddingLeft - vrstaIzbire.paddingRight).toFloat()
        if (prostor <= 0f) return
        val merilo = android.text.TextPaint().apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
        }
        val sirine = LupaPravila.OBSEGI.map { merilo.measureText(napisObsega(it)) }
        val dodatek = (dp(12) * 2 + dp(RAZMIK_FILTROV_DP) * 2).toFloat()
        val velikost = LupaPravila.velikostGumbov(sirine, dodatek, prostor)
            ?: 12f.also { Log.w(TAG, "Filtri lupe ne gredo v eno vrstico niti pri 12 sp (${prostor.toInt()} px)") }
        for (o in LupaPravila.OBSEGI) vrstaIzbire.findViewWithTag<TextView>("obseg_$o")?.setTextSize(TypedValue.COMPLEX_UNIT_SP, velikost)
    }

    /**
     * OK na polju (lastnik 19:03, LupaPravila.okNaPolju): Vse/Aplikacije/Datoteke/Nastavitve premaknejo fokus na prvi
     * zadetek (nic se ne zazene), Splet odpre neposredno stran, ce je; drugo isce izvedi(). Zadetki se risejo 250 ms po
     * zadnji crki: ce je OK prisel prej, se najprej narisejo za vpisano besedilo.
     */
    override fun okNaPolju(niz: String, naprave: List<Pair<String, String>>, tipkaIsci: Boolean): Boolean {
        if (!::poljeLupe.isInitialized || niz.isBlank()) return false
        // Zgodovina in predlogi (drug niz kot v polju) niso zadetek tega seznama - gredo v iskanje.
        if (niz.trim() != poljeLupe.text?.toString()?.trim()) return false
        if (niz.trim() != iskanjePoizvedba || zadetkiDrsnik.visibility != View.VISIBLE) narisiZadetke(niz, vsili = true)
        val prvi = prviVSeznamu()
        // Pod Vse je vrstica »Isci v spletu« vedno tu - ni zadetek; z njo samo OK isce v spletu (preverba TV 4. 11. 15:17).
        val imaZadetek = if (LupaPravila.obseg(izbiraLupe) == LupaPravila.OBSEG_VSE) imaPravZadetek() else prvi != null
        // Pregled lupe 5. 11. 2026 (4): s tipke »Iskanje« vrstice znakov vedno iskanje, nikoli samo premik fokusa.
        return when (LupaPravila.okNaPolju(izbiraLupe, niz, imaZadetek, prvaStran != null, naprave, tipkaIsci)) {
            LupaPravila.OkPolja.FOKUS_NA_PRVI -> if (prvi == null) false else { DomacaLupa.zapriTipkovnico(this); prvi.requestFocus(); true }
            LupaPravila.OkPolja.ODPRI_STRAN -> prvaStran?.let { it.performClick(); true } ?: false
            else -> false
        }
    }

    private fun naslovSkupine(napis: Int) = besedilo(getString(napis), 13f, R.color.os_umirjeno).apply {
        setPadding(dp(4), dp(6), 0, dp(2))
        isAccessibilityHeading = true
    }

    /**
     * Zadetki med tipkanjem: programi televizorja, nedavne datoteke, nastavitve, iskanje v Medijih, »Isci v spletu« in
     * sprotni predlogi iskalnika. Enter ali OK na polju izvede ukaz (DomacaLupa.izvedi: »… na TV«, vreme, naslov).
     */
    private var iskanjePoizvedba = ""

    /** Je [v] ([v] sam ali njegov prednik) v [vsebnik]? */
    private fun jePotomec(v: View?, vsebnik: View): Boolean {
        var p: Any? = v
        while (p is View) { if (p === vsebnik) return true; p = p.parent }
        return false
    }

    /** Prva neposredna stran v skupini Splet (OK na polju v izbiri Splet jo odpre - lastnik 18:47, 19:03). */
    private var prvaStran: View? = null

    /** Zadnje objavljeno stevilo zadetkov (TalkBack): enkrat, ko se zadetki umirijo, ne ob vsaki crki. */
    private var zadnjaObjava = -1
    private var steviloZaObjavo = 0
    private val objavaZamik = Runnable {
        if (isFinishing || isDestroyed || zadetkiDrsnik.visibility != View.VISIBLE || steviloZaObjavo == zadnjaObjava) return@Runnable
        val am = getSystemService(ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
        if (am?.isEnabled != true) return@Runnable
        zadnjaObjava = steviloZaObjavo
        @Suppress("DEPRECATION")
        zadetkiDrsnik.announceForAccessibility(getString(R.string.pk_lupa_st_zadetkov, steviloZaObjavo))
    }

    /** Zadetek aplikacije: namescena ([namescena]) ali spletna aplikacija uporabnika ([spletna]). */
    private class ZadetekAplikacije(val ime: String, val namescena: Aplikacije.Vnos?, val spletna: SpletneAplikacije.Aplikacija?)

    /** Kategorija paketa (ApplicationInfo.category) za ze prebrane pakete - ne bere se znova ob vsaki crki. */
    private val vrstePaketov = HashMap<String, String>()

    private fun vrstaZadetka(z: ZadetekAplikacije): String {
        z.spletna?.let { return LupaPravila.vrstaSpletne(it.url, z.ime) }
        val a = z.namescena ?: return LupaPravila.OBSEG_APLIKACIJE
        return vrstePaketov.getOrPut(a.paket) {
            val kat = try { packageManager.getApplicationInfo(a.paket, 0).category } catch (_: Throwable) { android.content.pm.ApplicationInfo.CATEGORY_UNDEFINED }
            LupaPravila.vrstaAplikacije(a.paket, a.ime, kat == android.content.pm.ApplicationInfo.CATEGORY_VIDEO,
                kat == android.content.pm.ApplicationInfo.CATEGORY_NEWS)
        }
    }

    private fun vrsticaAplikacije(z: ZadetekAplikacije): View {
        val a = z.namescena
        val s = z.spletna
        return vrsticaZadetka(if (s != null) R.drawable.os_ikona_splet else R.drawable.os_ikona_aplikacije, z.ime) {
            if (a != null) Priljubljene.preveriZagonInZazeni(this, a.paket, a.ime) {
                odpri(Intent(a.namera).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else if (s != null) {
                // Isto kot plosca spletne aplikacije na domacem zaslonu.
                Nadaljuj.zapisi(this, Nadaljuj.Vnos(vrsta = Nadaljuj.SPLETNA, ime = z.ime, url = s.url))
                odpri(Brskalnik.tuja(this, s.url) ?: Brskalnik.namera(this).putExtra("spletna_aplikacija", s.url).putExtra("aplikacija_ime", z.ime)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }.apply { tag = if (s != null) "splet:" + s.url else z.ime }
    }

    /**
     * Predlogi iskalnika ali YouTuba v ozadju; odgovor za staro poizvedbo ([st]) se zavrze. null = splet ni odgovoril
     * (»Splet trenutno ni dosegljiv«), prazen seznam = ni predlogov.
     */
    private fun predlogiVOzadju(url: String, q: String, st: Int, nato: (List<String>?) -> Unit) {
        ozadjeDelavec.execute {
            val seznam = beri(url)?.let { LupaPravila.predlogi(it, q) }
            glavna.post { if (!isFinishing && !isDestroyed && st == iskanjeSt) nato(seznam) }
        }, "safeer-lupa-predlogi").start()
    }

    /**
     * Video vsebine: filmi in serije iz dodatkov uporabnika (isto iskanje kot v Medijskem centru, Stremio.isci). ENA nit:
     * hitro tipkanje ne nabere kupa poizvedb - zastarelo iskanje se preskoci, preden gre v omrezje.
     */
    private val videoDelavecL = lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "safeer-lupa-video").apply { isDaemon = true } }
    }
    private val videoDelavec by videoDelavecL

    /** Naslov kartice lupe -> (tip, id, serija) za znacko kakovosti. */
    private val videoEnote = java.util.concurrent.ConcurrentHashMap<String, Triple<String, String, Boolean>>()
    private val kakovostLupeZahtevana = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Znacka kakovosti za kartico z [naslov]: (id, napis) ali null, ce enota ni film/serija; napis je prazen, dokler kakovost ni znana. */
    private fun znackaKakovostiLupe(naslov: String): Pair<String, String>? {
        val (_, id, _) = videoEnote[naslov] ?: return null
        val o = try { KakovostZnane.oznaka(this, id) } catch (_: Throwable) { null }
        return id to (o?.let { KakovostPravila.napisKartice(it) } ?: "")
    }

    /**
     * Kakovost iz tokov dodatkov za prvih nekaj kartic lupe (isto kot v Medijskem centru, skupna shramba KakovostZnane): ena enota
     * naenkrat v ozadju, znacka se dopolni na mestu. Ze znanih ne sprasujemo znova. Samo dodatki Stremio (brez Usenet poti).
     */
    private fun predpripraviKakovostLupe(naslovi: List<String>, imena: List<String>) {
        val naVrsti = imena.mapNotNull { ime ->
            val (tip, id, serija) = videoEnote[ime] ?: return@mapNotNull null
            if (KakovostZnane.oznaka(this, id) != null || id in kakovostLupeZahtevana) return@mapNotNull null
            Triple(tip, id, serija)
        }.take(NAJVEC_VIDEO).filter { KakovostZnane.smemPoizvedovati(this, it.second) }
        if (naVrsti.isEmpty()) return
        for (x in naVrsti) kakovostLupeZahtevana.add(x.second)   // »zahtevan« so samo id-ji, ki res gredo v vrsto (ne tisti, ki jih je take/filter odrezal)
        try {
            kakovostDelavec.execute {
                for ((tip, id, serija) in naVrsti) {
                    if (isFinishing || isDestroyed) { for (x in naVrsti) kakovostLupeZahtevana.remove(x.second); return@execute }
                    try {
                        val t = Stremio.tokoviZOdzivom(naslovi, tip, if (serija) "$id:1:1" else id).tokovi
                        val nova = KakovostZnane.zabelezi(applicationContext, id, t.map { it.ime + " " + it.opis }, serija) ?: continue
                        val napis = KakovostPravila.napisKartice(nova)
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            fun obisci(v: View) {
                                if (v is TextView && v.tag == "kakovost:$id") { v.text = napis; v.visibility = View.VISIBLE }
                                if (v is ViewGroup) for (i in 0 until v.childCount) obisci(v.getChildAt(i))
                            }
                            obisci(window.decorView)
                        }
                    } catch (_: Exception) { kakovostLupeZahtevana.remove(id) }   // neuspel (izjema) ali prekinjen id se v seji poskusi znova
                }
            }
        } catch (_: Exception) { for (x in naVrsti) kakovostLupeZahtevana.remove(x.second) }
    }

    /** Vrne false, ce uporabnik nima dodatkov (iskanja ni - nic se ne caka). */
    private fun isciVideo(q: String, st: Int, nato: (List<Pair<String, String>>) -> Unit): Boolean {
        val naslovi = try { MedijskiViri.vsi(this).filter { it.jeStremio }.map { it.naslov } } catch (_: Throwable) { emptyList() }
        if (naslovi.isEmpty()) return false
        videoDelavec.execute {
            // Zastarelo iskanje (uporabnik je medtem tipkal naprej) ne gre v omrezje; novejse ima svoje stanje.
            if (st != iskanjeSt) return@execute
            val enote = try {
                Stremio.isci(Stremio.zKatalogom(naslovi), q, samoIskanje = false)
                    .filter { Stremio.razredEnote(it) == Stremio.FILM || Stremio.razredEnote(it) == Stremio.SERIJA }
                    .filter { it.naslov.isNotBlank() }.distinctBy { it.naslov }.take(NAJVEC_VIDEO)
            } catch (_: Throwable) { emptyList() }
            val zadetkiVidea = enote.map { it.naslov to it.slika }
            // Lastnik 21. 11. 2026: kakovost (4K, Full HD ...) tudi na karticah lupe; id-ji za znacko in predpripravo v ozadju.
            for (sk in enote) {
                val r = Stremio.razstavi(sk) ?: continue
                if (r.second == "movie" || r.second == "series") videoEnote[sk.naslov] = Triple(r.second, r.third, Stremio.jeSerija(sk))
            }
            glavna.post {
                if (!isFinishing && !isDestroyed && st == iskanjeSt) {
                    nato(zadetkiVidea)
                    predpripraviKakovostLupe(naslovi, enote.map { it.naslov })
                }
            }
        }
        return true
    }

    private fun narisiZadetke(poizvedba: String, vsili: Boolean = false) {
        val q = poizvedba.trim()
        // Naloga 49 C: ista poizvedba se ne rise znova (fokus v seznamu ostane).
        if (!vsili && q == iskanjePoizvedba) return
        iskanjePoizvedba = q
        val st = ++iskanjeSt

        // Tipkanje fokusa ne premakne (lastnik 19:03): fokus v seznamu se vrne na isto vrstico po oznaki; filtri se ne
        // risejo znova, zato fokus na njih ostane sam.
        val stariFokus = currentFocus
        val imelFokus = jePotomec(stariFokus, zadetki)
        val fokusTag = stariFokus?.tag ?: (stariFokus as? TextView)?.text?.toString()

        zadetki.removeAllViews()
        prvaStran = null
        val drsnik = zadetkiDrsnik
        stevilaFiltrov.clear()
        if (q.isEmpty()) {
            vrstaIzbire.visibility = View.GONE
            // Lastnik 3. 11. 2026 18:32-18:34: prazna lupa pokaze 6 najpogostejsih iskanj uporabnika (3 vrste po 2).
            val pogosta = LupaPravila.pogosta(DomacaLupa.beriStetje(this), DomacaLupa.beriZgodovino(this), "", 6)
            if (pogosta.isEmpty()) {
                drsnik.visibility = View.GONE
            } else {
                zadetki.addView(naslovSkupine(R.string.menu_history))
                val mreza = VrsticeCipov(this, dp(8)).apply { setPadding(dp(4), dp(2), dp(4), dp(8)); tag = "lupa_cipi" }
                for (z in pogosta) mreza.addView(cipIskanja(z) {
                    // Preverba TV 19:43: OK vpise iskanje v polje in pokaze zadetke na »Vse« (lupa ostane odprta).
                    izbiraLupe = LupaPravila.OBSEG_VSE
                    poljeLupe.setText(z)
                    poljeLupe.setSelection(poljeLupe.text?.length ?: 0)
                    narisiZadetke(z, vsili = true)
                    (izbranGumb() ?: prviVSeznamu())?.requestFocus()
                }.apply { contentDescription = getString(R.string.pk_lupa_zgodovina_opis, z) })
                zadetki.addView(mreza)
                drsnik.visibility = View.VISIBLE
            }
        } else {
            vrstaIzbire.visibility = View.VISIBLE
            prestejKrajevne(q)
            osveziFiltre()
            val obseg = izbiraLupe
            val skupine = LupaPravila.skupine(obseg, redLupe())
            val ena = obseg != LupaPravila.OBSEG_VSE
            // V pogledu ene skupine je prostora vec (seznam drsi, spodnja vrstica se ne skrci - lastnik 2. 11. 2026).
            val najvec = if (ena) 8 else 4
            var stevilo = 0
            var cakam = 0
            fun dodaj(v: View, kam: LinearLayout = zadetki) { kam.addView(v); stevilo++ }
            /** Sprotni zadetki pridejo kasneje: lastno mesto v pravem vrstnem redu (prazno, dokler ne pridejo). */
            fun mesto(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { zadetki.addView(it) }

            /** Stanje na koncu seznama: »Iscem …« ali prazno stanje; z zadetki nic. TalkBack dobi stevilo, ko se umiri. */
            fun stanje() {
                zadetki.findViewWithTag<View>("lupa_stanje")?.let { zadetki.removeView(it) }
                when (LupaPravila.stanje(stevilo, cakam)) {
                    LupaPravila.Stanje.ISCEM -> zadetki.addView(besedilo(getString(R.string.pk_lupa_iscem), 15f, R.color.os_umirjeno).apply {
                        setPadding(dp(4), dp(8), 0, dp(4)); tag = "lupa_stanje"
                    })
                    LupaPravila.Stanje.PRAZNO -> zadetki.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; tag = "lupa_stanje"
                        addView(besedilo(if (ena) getString(R.string.pk_lupa_ni_zadetkov_za, q, napisObsega(obseg))
                            else getString(R.string.pk_lupa_ni_zadetkov_za_vse, q), 15f, R.color.os_umirjeno).apply { setPadding(dp(4), dp(8), 0, dp(4)) })
                        // Ozka izbira: ena tipka razsiri na Vse, poizvedba ostane (lastnik 19:03).
                        if (LupaPravila.ponudiVse(obseg)) addView(vrsticaZadetka(R.drawable.os_ikona_isci, getString(R.string.pk_lupa_isci_v_vse), zapre = false) {
                            izbiraLupe = LupaPravila.OBSEG_VSE
                            osveziFiltre()
                            narisiZadetke(q, vsili = true)
                            izbranGumb()?.requestFocus()
                        }.apply { tag = "lupa_isci_v_vse" })
                    })
                    LupaPravila.Stanje.ZADETKI -> {}
                }
                if (cakam == 0) {
                    steviloZaObjavo = stevilo
                    glavna.removeCallbacks(objavaZamik)
                    glavna.postDelayed(objavaZamik, 800)
                }
            }
            /** Odgovor sprotnega iskanja: vrstice na njihovo mesto (glava skupine, ce je se ni) in novo stanje. */
            fun naMesto(kam: LinearLayout, naslov: Int, vrstice: List<View>?) {
                if (isFinishing || isDestroyed || st != iskanjeSt) return
                cakam--
                if (vrstice == null) {
                    // Splet ni odgovoril: krajevni zadetki ostanejo, ena vrstica pove zakaj ni spletnih.
                    if (zadetki.findViewWithTag<View>("lupa_splet_ni") == null)
                        kam.addView(besedilo(getString(R.string.pk_lupa_splet_ni), 14f, R.color.os_umirjeno).apply {
                            setPadding(dp(4), dp(6), 0, dp(4)); tag = "lupa_splet_ni"
                        })
                } else if (vrstice.isNotEmpty()) {
                    if (kam.childCount == 0) kam.addView(naslovSkupine(naslov))
                    vrstice.forEach { kam.addView(it) }
                    stevilo += vrstice.size
                    if (imelFokus) zadetki.post { zadetki.findViewWithTag<View>(fokusTag)?.requestFocus() }
                }
                stanje()
            }
            val vklopljeno = spletniPredlogi()
            val iskalnik = si.safeer.tv.SmartOmnibox.iskalnik(this)
            val google = iskalnik == si.safeer.tv.SmartOmnibox.Iskalnik.GOOGLE

            // Aplikacije uporabnika (namescene in njegove spletne), razvrscene v aplikacije, videoteke in novice; znani
            // seznami samo razvrscajo (LupaPravila.aplikacijePoSkupinah - lastnik 18:44-18:48).
            val potrebneAplikacije = skupine.any { it == LupaPravila.OBSEG_APLIKACIJE || it == LupaPravila.SKUPINA_VIDEOTEKE || it == LupaPravila.SKUPINA_NOVICE }
            val spletneUporabnika = if (potrebneAplikacije || LupaPravila.OBSEG_SPLET in skupine) SpletneAplikacije.seznam(this) else emptyList()
            val poSkupinah: Map<String, List<ZadetekAplikacije>> = if (!potrebneAplikacije) emptyMap() else {
                val vse = (Aplikacije.zadnjiZnani(this) ?: emptyList()).map { ZadetekAplikacije(it.ime, it, null) } +
                    spletneUporabnika.map { ZadetekAplikacije(it.ime.ifBlank { SpletneAplikacije.gostitelj(it.url) }, null, it) }
                LupaPravila.aplikacijePoSkupinah(vse, q, najvec, { it.ime }) { vrstaZadetka(it) }
            }

            for (skupina in skupine) when (skupina) {
                LupaPravila.OBSEG_APLIKACIJE, LupaPravila.SKUPINA_NOVICE, LupaPravila.SKUPINA_VIDEOTEKE -> {
                    val seznam = poSkupinah[skupina].orEmpty()
                    if (seznam.isNotEmpty()) {
                        zadetki.addView(naslovSkupine(when (skupina) {
                            LupaPravila.SKUPINA_NOVICE -> R.string.pk_lupa_novice
                            LupaPravila.SKUPINA_VIDEOTEKE -> R.string.pk_lupa_videoteke
                            else -> R.string.pk_lupa_programi
                        }))
                        for (z in seznam) dodaj(vrsticaAplikacije(z))
                    }
                }
                LupaPravila.OBSEG_DATOTEKE -> {
                    val datoteke = LupaPravila.najboljsi(Nadaljuj.seznam(this).filter { it.vrsta in ZaganjalnikPravila.VRSTE_DATOTEK }, q, if (ena) 8 else 3) { it.ime }
                    if (datoteke.isNotEmpty()) {
                        zadetki.addView(naslovSkupine(R.string.os_meni_datoteke))
                        val link = LinkUpravitelj.pridobi(this)
                        for (n in datoteke) dodaj(vrsticaZadetka(R.drawable.os_ikona_datoteka, n.ime) {
                            NadaljujOdpri.datoteka(this, link, n) { _ -> android.widget.Toast.makeText(this, getString(R.string.os_nadaljuj_ni_vec, n.ime),
                                android.widget.Toast.LENGTH_LONG).show() }
                        }.apply { tag = n.ime })
                    }
                }
                LupaPravila.OBSEG_NASTAVITVE -> {
                    val nastavitve = nastavitveLupe()
                    val zadetkiNastavitev = LupaPravila.najboljsi(nastavitve, q, 3) { it.first }
                    if (zadetkiNastavitev.isNotEmpty()) {
                        zadetki.addView(naslovSkupine(R.string.os_meni_nastavitve))
                        for ((ime, namera) in zadetkiNastavitev) dodaj(vrsticaZadetka(R.drawable.os_ikona_nastavitve, ime) { odpri(namera) }.apply { tag = ime })
                    }
                }
                LupaPravila.OBSEG_VIDEO -> {
                    val kam = mesto()
                    if (LupaPravila.vrsticaIskanja(obseg) && LupaPravila.okIsce(q, LupaPravila.OBSEG_VIDEO)) {
                        kam.addView(naslovSkupine(R.string.pk_lupa_obseg_video))
                        dodaj(vrsticaZadetka(R.drawable.os_ikona_isci, getString(R.string.pk_lupa_isci_video, q)) {
                            startActivity(Intent(this, GlasbaActivity::class.java).putExtra(GlasbaActivity.ISKANJE_BESEDA, q))
                        }.apply { tag = "isci_video" }, kam)
                    }
                    if (LupaPravila.zivo(skupina, obseg, q, vklopljeno, google) && isciVideo(q, st) { naslovi ->
                        // Lastnik 3. 11. 2026 (slika TV 17:59): filmi in serije kot kartice z naslovnico v eni vodoravni vrsti.
                        if (st == iskanjeSt) stevilaFiltrov[LupaPravila.OBSEG_VIDEO] = LupaPravila.napisStevila(
                            (stevilaFiltrov[LupaPravila.SKUPINA_VIDEOTEKE]?.toIntOrNull() ?: 0) + naslovi.size, naslovi.size >= NAJVEC_VIDEO)
                        osveziFiltre()
                        naMesto(kam, R.string.pk_lupa_obseg_video, if (naslovi.isEmpty()) emptyList() else listOf(vrstaKartic(naslovi)))
                    }) cakam++
                }
                LupaPravila.OBSEG_YOUTUBE -> {
                    val kam = mesto()
                    if (LupaPravila.vrsticaIskanja(obseg)) {
                        kam.addView(naslovSkupine(R.string.pk_lupa_obseg_youtube))
                        dodaj(vrsticaZadetka(R.drawable.os_ikona_isci, getString(R.string.pk_lupa_isci_youtube, q)) {
                            DomacaLupa.isciNaYoutubu(this, q)
                        }.apply { tag = "isci_youtube" }, kam)
                    }
                    if (LupaPravila.youtubeVideo(obseg, q, vklopljeno, google)) {
                        cakam++
                        youtubeDelavec.execute {
                            val videi = if (st != iskanjeSt) null else try {
                                UvozSeznama.iskanjeYoutube(q)?.let { YoutubeMixPravila.izIskanja(org.json.JSONObject(it), NAJVEC_VIDEO) }
                            } catch (_: Throwable) { null }
                            glavna.post {
                                if (isFinishing || isDestroyed || st != iskanjeSt) return@post
                                if (videi != null) {
                                    stevilaFiltrov[LupaPravila.OBSEG_YOUTUBE] = LupaPravila.napisStevila(videi.size, videi.size >= NAJVEC_VIDEO)
                                    osveziFiltre()
                                }
                                naMesto(kam, R.string.pk_lupa_obseg_youtube, videi?.let { if (it.isEmpty()) emptyList() else listOf(vrstaKarticYoutube(it)) })
                            }
                        }
                    }
                    if (LupaPravila.zivo(skupina, obseg, q, vklopljeno, google)) {
                        cakam++
                        predlogiVOzadju(LupaPravila.youtubePredlogi(q), q, st) { seznam ->
                            naMesto(kam, R.string.pk_lupa_obseg_youtube, seznam?.map { p ->
                                vrsticaZadetka(R.drawable.os_ikona_isci, p) { DomacaLupa.isciNaYoutubu(this, p) }.apply { tag = "yt_$p" }
                            })
                        }
                    }
                }
                LupaPravila.OBSEG_SPLET -> {
                    val kam = mesto()
                    // Neposredne strani (»rtv slo« -> rtvslo.si) nad splosnim iskanjem: spletne aplikacije uporabnika in znane strani.
                    val strani = LupaPravila.strani(q, spletneUporabnika.map { it.ime.ifBlank { SpletneAplikacije.gostitelj(it.url) } to it.url })
                    // Lastnik 20:53: pod »Vse« je »Isci v spletu« vedno na voljo (prej je ostalo samo »Ni zadetkov«).
                    val iskanjeVSpletu = LupaPravila.vrsticaIskanja(obseg) || obseg == LupaPravila.OBSEG_VSE
                    if (strani.isNotEmpty() || iskanjeVSpletu) kam.addView(naslovSkupine(R.string.pk_lupa_predlogi))
                    for ((ime, url) in strani) dodaj(vrsticaZadetka(R.drawable.os_ikona_splet, ime) {
                        odpri(Brskalnik.iskanje(this, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.apply { tag = "stran_$url"; if (prvaStran == null) prvaStran = this }, kam)
                    if (iskanjeVSpletu) dodaj(vrsticaZadetka(R.drawable.os_ikona_isci, getString(R.string.pk_lupa_isci_splet, q)) {
                        // Iskanje gre v brskalnik, ki ga je uporabnik izbral za Splet (lastnik 4. 11. 2026).
                        odpri(Brskalnik.iskanje(this, si.safeer.tv.SmartOmnibox.iskanje(this, q)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.apply { tag = "isci_splet" }, kam)
                    // Lastnik 3. 11. 2026 18:30/18:32: pod splosnim iskanjem 6 predlogov najpogostejsih iskanj, 3 vrste po 2,
                    // brez loma besed (VrsticeCipov). Najprej uporabnikova zgodovina (brez omrezja), od
                    // SPLET_OD_ZNAKOV znakov se predlogi iskalnika (vsaka crka ne gre iskalniku).
                    val cipi = VrsticeCipov(this, dp(8)).apply { setPadding(dp(4), dp(2), dp(4), dp(8)); tag = "lupa_cipi" }
                    fun pripniCipe() {
                        if (cipi.parent != null || cipi.childCount == 0) return
                        if (kam.childCount == 0) kam.addView(naslovSkupine(R.string.pk_lupa_predlogi))
                        kam.addView(cipi)
                    }
                    val izZgodovine = LupaPravila.pogosta(DomacaLupa.beriStetje(this), DomacaLupa.beriZgodovino(this), q, cipi.najvec)
                    for (z in izZgodovine) cipi.addView(cipIskanja(z) {
                        izbiraLupe = LupaPravila.OBSEG_VSE
                        poljeLupe.setText(z)
                        poljeLupe.setSelection(poljeLupe.text?.length ?: 0)
                        narisiZadetke(z, vsili = true)
                        (izbranGumb() ?: prviVSeznamu())?.requestFocus()
                    })
                    stevilo += cipi.childCount
                    pripniCipe()
                    val predloge = iskalnik.predlogi
                    if (predloge != null && LupaPravila.zivo(skupina, obseg, q, vklopljeno, google)) {
                        cakam++
                        predlogiVOzadju(predloge + java.net.URLEncoder.encode(q, "UTF-8"), q, st) { seznam ->
                            if (!isFinishing && !isDestroyed && st == iskanjeSt && seznam != null) {
                                var novih = 0
                                for (p in seznam) if (cipi.childCount < cipi.najvec && cipi.findViewWithTag<View>("cip_$p") == null) {
                                    // Zunanji pregled 3. 11. 2026: predlog odpre iskanje tega niza v spletu, ne ukaza.
                                    cipi.addView(cipIskanja(p) {
                                        odpri(Brskalnik.iskanje(this, si.safeer.tv.SmartOmnibox.iskanje(this, p)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        zapriLupo()
                                    })
                                    novih++
                                }
                                stevilo += novih
                                pripniCipe()
                            }
                            naMesto(kam, R.string.pk_lupa_predlogi, seznam?.let { emptyList() })
                        }
                    }
                }
            }
            stanje()
            drsnik.visibility = View.VISIBLE
            prilagodiPloscoZadetkov()
        }

        if (imelFokus) {
            zadetki.post { zadetki.findViewWithTag<View>(fokusTag)?.requestFocus() }
        } else if (stariFokus != null && stariFokus != poljeLupe) {
            stariFokus.requestFocus()
        }
    }

    // ------------------------------------------------------------------ priljubljene in spletne aplikacije

    /**
     * Plosca aplikacije v mrezi: zaobljena, velika ikona na sredini, kratko ime spodaj. Lastnik 27. 10. 2026: brez obrobe -
     * obroba (in povecava) samo na plosci s fokusom, da je na TV z daljincem vidno, kje si.
     */
    private fun kartica(ikona: android.graphics.drawable.Drawable?, ikonaRes: Int, ime: String, klik: (View) -> Unit): View {
        val v = LayoutInflater.from(this).inflate(R.layout.os_kartica_ikona, vrstaAplikacij, false)
        val slika = v.findViewById<ImageView>(R.id.ikona)
        if (ikona != null) slika.setImageDrawable(ikona) else slika.setImageResource(ikonaRes)
        v.findViewById<TextView>(R.id.ime).apply { text = ime; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f) }
        nastaviIkonoPloscice(v)
        v.background = StateListDrawable().apply {
            val spodaj = GradientDrawable().apply {
                setColor(osBarva(R.color.os_kartica_steklo_fokus))
                cornerRadius = dp(22).toFloat()
                setStroke(dp(5), osBarva(R.color.os_mint))
            }
            val zgoraj = GradientDrawable().apply {
                setColor(android.graphics.Color.TRANSPARENT)
                cornerRadius = dp(22).toFloat()
                setStroke(dp(2), osBarva(R.color.os_ozadje))
            }
            addState(intArrayOf(android.R.attr.state_focused), android.graphics.drawable.LayerDrawable(arrayOf(spodaj, zgoraj)))
            addState(intArrayOf(), GradientDrawable().apply { setColor(osBarva(R.color.os_kartica_steklo)); cornerRadius = dp(22).toFloat() })
        }
        v.contentDescription = ime
        v.setOnClickListener { klik(v) }
        poudariFokus(v)
        return v
    }

    /**
     * Pregled doma 5. 11. 2026 (15): ikona je bila vedno 64 dp - na nizji plosci (72-118 dp: telefon lezece, vecja pisava)
     * je odrinila ime cez spodnji rob. Velikost iz visine plosce in izmerjene visine imena (PokrajinaPravila.velikostIkonePloscice).
     */
    private fun nastaviIkonoPloscice(v: View) {
        val slika = v.findViewById<ImageView>(R.id.ikona) ?: return
        val ime = v.findViewById<TextView>(R.id.ime)
        val imePx = if (ime == null || ime.visibility == View.GONE) 0 else ime.paint.fontMetricsInt.let { it.descent - it.ascent }
        val imeDp = Math.ceil(imePx / resources.displayMetrics.density.toDouble()).toInt()
        val s = dp(PokrajinaPravila.velikostIkonePloscice(visinaPlosceDp, imeDp))
        val lp = slika.layoutParams
        if (lp.width != s || lp.height != s) { lp.width = s; lp.height = s; slika.layoutParams = lp }
    }

    /** Sirina plosce: sest v vrsti cez vsebino zaslona; vec plosc je za drsenjem desno. */
    /** Visina plosc po prostoru na zaslonu ([PokrajinaPravila.visinaPlosce]); na TV 1080p ostane 118 dp. */
    private var visinaPlosceDp = PokrajinaPravila.VISINA_PLOSCE_DP

    /** Po postavitvi: prostor od vrha vrste do spodnje vrstice; ce plosce ne gredo, jih znizamo (in nazaj, ko gredo). */
    private fun prilagodiVisinoPlosc() {
        val drsnik = vrstaAplikacij.parent as? View ?: return
        if (dok.height == 0 || drsnik.height == 0) return
        val gostota = resources.displayMetrics.density
        // Prostor za plosco: od vrha drsnika do vrha spodnje vrstice brez njenega odmika (14) in notranjega roba vrste (2 x 10).
        val prostorPx = dok.top - dp(14) - drsnik.top - vrstaAplikacij.paddingTop - vrstaAplikacij.paddingBottom
        // Spodnja vrstica je pod robom zaslona (vsebina ne gre): manjka toliko, kolikor je je zunaj.
        val zunajPx = (dok.bottom - (koren.height - dp(18))).coerceAtLeast(0)
        val nova = PokrajinaPravila.visinaPlosce(((prostorPx - zunajPx) / gostota).toInt())
        if (nova == visinaPlosceDp) return
        visinaPlosceDp = nova
        for (i in 0 until vrstaAplikacij.childCount) {
            val v = vrstaAplikacij.getChildAt(i)
            (v.layoutParams as? LinearLayout.LayoutParams)?.let { it.height = dp(nova); v.layoutParams = it }
            nastaviIkonoPloscice(v)
        }
    }

    private fun sirinaPlosce(): Int = ((resources.displayMetrics.widthPixels - dp(88)) / PokrajinaPravila.STOLPCEV - dp(20)).coerceAtLeast(dp(110))

    private fun dodajVVrsto(v: View, sirina: Int = sirinaPlosce()) {
        vrstaAplikacij.addView(v, LinearLayout.LayoutParams(sirina, dp(visinaPlosceDp)).apply { marginStart = dp(10); marginEnd = dp(10) })
    }



    private fun narisiAplikacije(): Boolean {
        // Zunanji pregled 3. 11. 2026: Pokrajina ni nikoli osvezila seznama (namestitev/odstranitev ni bila vidna) in je
        // brez predpomnilnika brala vse aplikacije z ikonami na glavni niti. Zdaj zadnji znani + osvezitev v ozadju.
        val znani = Aplikacije.zadnjiZnani(this)
        Aplikacije.osveziVOzadju(this, znani, brezIkon = true) { if (!isFinishing && !isDestroyed) narisiAplikacije() }
        val vsi = znani ?: emptyList()
        val poPaketu = vsi.associateBy { it.paket }
        val spletne = SpletneAplikacije.seznam(this).associateBy { "splet:" + it.url }
        val zacetnaVrsta = PokrajinaPravila.vrstaDomov(Priljubljene.redDomov(this), Priljubljene.seznam(this) + spletne.keys,
            poPaketu.keys + spletne.keys)
        var vrsta = PokrajinaPravila.deduplicirajSpletne(zacetnaVrsta)
        
        var nicPripetega = false
        if (vrsta.isEmpty()) {
            nicPripetega = true
            vrsta = vsi.take(6).map { it.paket }
        }
        
        // Naloga 49 D: brez sprememb se vrstica ne rise znova (fokus ostane). Podpis zajame tudi USB, imena in
        // zatemnitev spletnih - prej priklop USB ali novo ime spletne aplikacije nista bila vidna do spremembe vrste.
        val usbs = usbNosilci()
        val podpis = vrsta + usbs.map { "usb:" + (it.uuid ?: it.getDescription(this)) } +
            spletne.values.map { "s:" + it.url + "|" + it.ime + "|" + it.zadnjaNapaka }
        if (podpis == podpisVrste && vrstaAplikacij.childCount > 0) return false
        podpisVrste = podpis

        val stare = vrstaDomov.toSet()
        // Zunanji pregled 3. 11. 2026: ob USB ali novem imenu spletne aplikacije se vrsta narise znova - fokus ostane na isti ploscici.
        // Pregled lupe 5. 11. 2026 (9): fokus se na isto ploscico vrne takoj na koncu risanja (spodaj), ne s postom -
        // poznejsi post je uporabnika, ki je medtem pritisnil GOR ali DESNO, vrnil na staro ploscico.
        val fokusTag = vrstaAplikacij.findFocus()?.let { f -> generateSequence(f) { it.parent as? View }.firstOrNull { it.parent === vrstaAplikacij }?.tag }
        vrstaAplikacij.removeAllViews()
        vrstaDomov = vrsta
        vrstaJePrivzeta = nicPripetega
        
        val nove = vrsta.filter { it !in stare }
        if (stare.isNotEmpty() && nove.isNotEmpty()) {
            zadnjaPloscica = nove.first()
        }
        
        // Lastnik 21. 11. 2026: napisa »Dodaj, kar gledas« na domacem zaslonu ni vec (ob prazni vrsti ostane samo gumb za dodajanje).

        for (id in vrsta) {
            val a = poPaketu[id]
            if (a != null) {
                val v = kartica(Aplikacije.ikonaIzPomnilnika(a.paket), R.drawable.os_ikona_mreza, a.ime) { k ->
                    if (premikam != null) { koncajPremikanje(); return@kartica }
                    zadnjaPloscica = id
                    preveriInOdpri(id, Intent(a.namera).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), izPloscice(k))
                }
                if (Aplikacije.ikonaIzPomnilnika(a.paket) == null)
                    Aplikacije.ikonaLeno(this, a) { Aplikacije.ikonaIzPomnilnika(a.paket)?.let { v.findViewById<ImageView>(R.id.ikona).setImageDrawable(it) } }
                v.tag = id
                // Preverba TV 5. 11. 2026 (N1): dolg OK odpre meni ploscice (Premakni, ...), ne zacne premika brez besede.
                v.setOnLongClickListener { moznostiPloscice(id, a.ime, splet = false); true }
                v.setOnKeyListener { _, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN && (keyCode == 165 || PokrajinaPravila.jeTipkaMenija(keyCode))) {
                        moznostiPloscice(id, a.ime, splet = false); true
                    } else false
                }
                dodajVVrsto(v)
                continue
            }
            val s = spletne[id] ?: continue
            val ime = s.ime.ifBlank { SpletneAplikacije.gostitelj(s.url) }
            val v = kartica(SpletneAplikacije.ikona(this, s), R.drawable.os_ikona_splet, ime) { _ ->
                if (premikam != null) { koncajPremikanje(); return@kartica }
                zadnjaPloscica = id
                Nadaljuj.zapisi(this, Nadaljuj.Vnos(vrsta = Nadaljuj.SPLETNA, ime = ime, url = s.url))
                preveriInOdpri(id, Brskalnik.tuja(this, s.url) ?: Brskalnik.namera(this).putExtra("spletna_aplikacija", s.url).putExtra("aplikacija_ime", ime)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            if (s.zadnjaNapaka) {
                v.alpha = 0.5f
            }
            v.tag = id
            v.setOnLongClickListener { moznostiPloscice(id, ime, splet = true); true }
            v.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && (keyCode == 165 || PokrajinaPravila.jeTipkaMenija(keyCode))) {
                    moznostiPloscice(id, ime, splet = true); true
                } else false
            }
            dodajVVrsto(v)
        }
        
        // Sklop 4 (2.1.242): stalna ploscica Safeer Store (ni v vrstaDomov: se ne premika in ne odstrani).
        if (PokrajinaPravila.trgovinaPloscica(Sosed.jeTelevizor(this), Sosed.smoOs(this), vrsta)) {
            val v = kartica(Aplikacije.ikonaIzPomnilnika(Sosed.TRGOVINA), R.drawable.os_ikona_mreza, getString(R.string.os_trgovina_ime)) { _ ->
                if (premikam != null) { koncajPremikanje(); return@kartica }
                // Pregled 12. 12. 2026: nameščena trgovina se ne odpre kar tiho - preveri podpis, razlicico in zaganjalno dejavnost.
                val zagon = packageManager.getLeanbackLaunchIntentForPackage(Sosed.TRGOVINA) ?: packageManager.getLaunchIntentForPackage(Sosed.TRGOVINA)
                val koda = try { packageManager.getPackageInfo(Sosed.TRGOVINA, 0).longVersionCode } catch (_: Throwable) { 0L }
                val odtisi = NamestitevSeja.podpisnikiPaketa(this, Sosed.TRGOVINA).orEmpty()
                val prisotna = try { packageManager.getPackageInfo(Sosed.TRGOVINA, 0); true } catch (_: Throwable) { false }
                when (PokrajinaPravila.trgovinaKlik(prisotna, koda, odtisi, zagon != null)) {
                    PokrajinaPravila.TrgovinaKlik.ODPRI -> if (zagon != null) preveriInOdpri(Sosed.TRGOVINA, zagon.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    PokrajinaPravila.TrgovinaKlik.NAMESTI, PokrajinaPravila.TrgovinaKlik.POSODOBI -> KompletNamestitev.namesti(this, listOf(Sosed.TRGOVINA))
                    PokrajinaPravila.TrgovinaKlik.NEZAUPANA -> android.app.AlertDialog.Builder(this).setTitle(R.string.os_trgovina_ime)
                        .setMessage(R.string.pk_trgovina_nezaupana).setPositiveButton(android.R.string.ok, null).show()
                    PokrajinaPravila.TrgovinaKlik.BREZ_ZAGONA -> Toast.makeText(this, R.string.pk_trgovina_brez_zagona, Toast.LENGTH_LONG).show()
                }
            }
            v.tag = "trgovina"
            dodajVVrsto(v)
        }

        // Naloga 48 E: zacasna ploscica USB - ni v vrstaDomov, zato se ne premika in ne shrani v vrstni red.
        try {
            for (usb in usbs) {
                val ime = usb.getDescription(this) ?: "USB"
                val v = kartica(null, R.drawable.os_ikona_datoteke, ime) { _ ->
                    if (premikam != null) { koncajPremikanje(); return@kartica }
                    // Zunanji pregled 3. 11. 2026: sistemski izbirnik (createOpenDocumentTreeIntent) je okno za misko - z
                    // daljincem se v njem ni dalo premikati. Vedno nas brskalnik datotek (USB je v njem na seznamu nosilcev).
                    odpriKrajevneDatoteke()
                }
                v.tag = "usb:" + (usb.uuid ?: ime)
                // Lastnik 3. 11. 2026: ploscice USB ni narocil in je ni mogel odstraniti. Dolg pritisk ali tipka menija jo
                // odstrani z domacega zaslona (zapomnjeno za ta kljuc); kljuc ostane dosegljiv v Datotekah.
                val kljucUsb = usb.uuid ?: ime
                fun ponudiOdstranitev() {
                    // N1: edina postavka je Odstrani - prvi fokus na Preklici, dolg OK, ki je okno odprl, se pozre.
                    val odstrani = getString(R.string.os_priljubljen_odstrani)
                    pokaziMeni(ime, listOf(odstrani to { skrijUsb(kljucUsb) }), nevarne = setOf(odstrani))
                }
                v.setOnLongClickListener { ponudiOdstranitev(); true }
                v.setOnKeyListener { _, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN && (keyCode == 165 || PokrajinaPravila.jeTipkaMenija(keyCode))) { ponudiOdstranitev(); true } else false
                }
                dodajVVrsto(v)
            }
        } catch (_: Throwable) { }

        // Zadnja plosca: uporabnik si sam doda aplikacijo s televizorja ali spletno aplikacijo.
        val gumbDodaj = kartica(null, R.drawable.os_ikona_plus, getString(R.string.os_spletne_dodaj)) { dodajAplikacijo() }
        gumbDodaj.findViewById<TextView>(R.id.ime).visibility = View.GONE
        nastaviIkonoPloscice(gumbDodaj)
        dodajVVrsto(gumbDodaj, dp(visinaPlosceDp))
        if (fokusTag != null) vrstaAplikacij.findViewWithTag<View>(fokusTag)?.requestFocus()
        return true
    }

    private fun skriteUsb(): Set<String> = try {
        getSharedPreferences("safeer_pokrajina", Context.MODE_PRIVATE).getStringSet("usb_skriti", emptySet()).orEmpty()
    } catch (_: Throwable) { emptySet() }

    private fun skrijUsb(kljuc: String) {
        try {
            val p = getSharedPreferences("safeer_pokrajina", Context.MODE_PRIVATE)
            p.edit().putStringSet("usb_skriti", skriteUsb() + kljuc).apply()
        } catch (_: Throwable) { }
        narisiAplikacije()
        prvaZaFokus()?.requestFocus()
    }

    private fun usbNosilci(): List<android.os.storage.StorageVolume> = try {
        val skriti = skriteUsb()
        getSystemService(android.os.storage.StorageManager::class.java)?.storageVolumes
            ?.filter { it.isRemovable && it.state == android.os.Environment.MEDIA_MOUNTED && (it.uuid ?: it.getDescription(this)) !in skriti }.orEmpty()
    } catch (_: Throwable) { emptyList() }

    /** Vrstni red, kot je trenutno narisan (za premik in shranjevanje). */
    private var vrstaDomov: List<String> = emptyList()
    /** Vrsta kaze prvih nekaj aplikacij, ker ni nic pripetega (zunanji pregled 3. 11. 2026: teh ni mogoce premikati ali odstraniti). */
    private var vrstaJePrivzeta = false
    private var podpisVrste: List<String> = emptyList()
    // ------------------------------------------------------------------ mirovanje (po zgledu tv-simple-home)
    private var zadnjiVnos = 0L
    private var mirujem = false
    private val pogoltnjene = HashSet<Int>()
    private var zaslonZatemnjen = false
    /** Preverba mirovanja je nastavljena (Handler.hasCallbacks je sele od API 29). */
    private var preverbaMirovanjaCaka = false

    private fun nastaviPreverboMirovanja(zamikMs: Long) {
        glavna.removeCallbacks(preveriMirovanje)
        glavna.postDelayed(preveriMirovanje, zamikMs)
        preverbaMirovanjaCaka = true
    }

    private fun ustaviPreverboMirovanja() {
        glavna.removeCallbacks(preveriMirovanje)
        preverbaMirovanjaCaka = false
    }

    /** Tipka daljinca: cas zadnjega vnosa; preverba, ki med oknom/lupo/premikom ni tekla, se znova nastavi. */
    private fun zabeleziVnos() {
        zadnjiVnos = android.os.SystemClock.uptimeMillis()
        if (!preverbaMirovanjaCaka && !mirujem) nastaviPreverboMirovanja(PokrajinaPravila.MIROVANJE_MS)
    }

    private fun lestvicaAnimacij(): Float =
        android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

    private val preveriMirovanje = object : Runnable {
        override fun run() {
            preverbaMirovanjaCaka = false
            val zdaj = android.os.SystemClock.uptimeMillis()
            // Pregled 2. 11. 2026: vidnost je na drsniku - zadetki so bili vedno VISIBLE in zaslon ni nikoli miroval.
            val lupa = ::poljeLupe.isInitialized && (poljeLupe.hasFocus() || zadetkiDrsnik.visibility == View.VISIBLE ||
                DomacaLupa.tipkovnicaOdprta(this@PokrajinaActivity))
            // Mini predvajalnik (tudi predvajanje na drugi napravi): ne ciscenja ozadja ne zatemnitve.
            val predvaja = try {
                GlasbaStoritev.trenutna() != null || GlasbaStoritev.tece() ||
                    (OddaljenoPredvajanje.cilj != null && OddaljenoPredvajanje.stanje.kajIgra)
            } catch (_: Throwable) { false }
            // Pregled doma 5. 11. 2026 (12): okno, lupa ali premik zadrzijo mirovanje - preverba se ne ponavlja vsako sekundo,
            // znova jo nastavijo vrnitev fokusa (onWindowFocusChanged) ali naslednja tipka (zabeleziVnos).
            val zadrzano = !hasWindowFocus() || lupa || premikam != null || premikamDok != null

            if (!mirujem && !zadrzano && PokrajinaPravila.mirujePo(zadnjiVnos, zdaj)) {
                mirujem = true
                val cas = PokrajinaPravila.trajanje(600, lestvicaAnimacij(), zmanjsano())
                for (i in 0 until koren.childCount) koren.getChildAt(i).let {
                    if (it !== zatemnitevOzadja) {
                        if (cas == 0L) it.alpha = 0f else it.animate().alpha(0f).setDuration(cas).start()
                    }
                }
                // Pregled doma 5. 11. 2026 (9): tudi rocica mini predvajalnika (dock je na korenu okna, ne v vsebini).
                dock?.nastaviProsojnost(0f, cas)
                dock?.let { glavna.post { it.skrijCeOdprt() } }
                if (!predvaja) Pomnilnik.pocistiOzadje(this@PokrajinaActivity, false, 0L)
            }
            if (mirujem && !zaslonZatemnjen && hasWindowFocus() && !predvaja && PokrajinaPravila.mirujePo(zadnjiVnos, zdaj, PokrajinaPravila.MIROVANJE_MS * 2)) {
                zaslonZatemnjen = true
                val cas = PokrajinaPravila.trajanje(1000, lestvicaAnimacij(), zmanjsano())
                if (cas == 0L) zatemnitevOzadja.alpha = 0.85f else zatemnitevOzadja.animate().alpha(0.85f).setDuration(cas).start()
            }
            if (!zaslonZatemnjen) {
                val meja = if (!mirujem) PokrajinaPravila.MIROVANJE_MS else PokrajinaPravila.MIROVANJE_MS * 2
                PokrajinaPravila.zamikPreverbeMirovanja(zadnjiVnos, zdaj, meja, zadrzano)?.let { nastaviPreverboMirovanja(it) }
            }
        }
    }

    private fun zbudi(animiraj: Boolean = true) {
        zadnjiVnos = android.os.SystemClock.uptimeMillis()
        if (mirujem) {
            mirujem = false
            zaslonZatemnjen = false
            // Zmanjsano gibanje velja tudi za prebujenje; tekoce bledenje se prekine (sicer bi pogled za prebujenjem zbledel).
            val cas = if (animiraj) PokrajinaPravila.trajanje(300, lestvicaAnimacij(), zmanjsano()) else 0L
            for (i in 0 until koren.childCount) koren.getChildAt(i).let {
                it.animate().cancel()
                if (it === zatemnitevOzadja) it.alpha = 0f
                else if (cas == 0L) it.alpha = 1f else it.animate().alpha(1f).setDuration(cas).start()
            }
            dock?.nastaviProsojnost(1f, cas)
        }
        nastaviPreverboMirovanja(PokrajinaPravila.MIROVANJE_MS)
    }

    /** Dotik ali klik miske, ki je zbudil zaslon (njegov ACTION_UP ne sme odpreti ploscice). */
    private var dotikZbudil = false
    private var dotikZacetek = 0L

    override fun dispatchTouchEvent(dogodek: android.view.MotionEvent): Boolean {
        when (dogodek.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                dotikZbudil = mirujem
                dotikZacetek = dogodek.eventTime
                zbudi()
                return true
            }
            android.view.MotionEvent.ACTION_UP -> {
                // Pregled 2. 11. 2026: prej je ACTION_UP po dotiku, ki je zbudil, vseeno poslal OK (odprl ploscico).
                if (dotikZbudil) { dotikZbudil = false; return true }
                // Naloga 49 I: dolg pritisk (miska, dotik) odpre meni ozadja; kratek je OK na fokusu (bcec519e).
                // Lastnik 13. 12. 2026 (DODATEK, daljinec ostane glavni): dotik/miska zadene pogled POD kazalcem - dolg pritisk odpre
                // njegov meni, kratek mu da fokus in OK po isti poti kot D-pad; brez pogleda pod kazalcem ostane prejsnje vedenje.
                val pod = try { pogledPodKazalcem(window.decorView, dogodek.rawX, dogodek.rawY) } catch (_: Throwable) { null }
                if (dogodek.eventTime - dotikZacetek >= android.view.ViewConfiguration.getLongPressTimeout()) {
                    if (pod == null || !pod.isLongClickable || !pod.performLongClick()) menijOzadja()
                } else {
                    if (pod != null && pod.isFocusable && !pod.hasFocus()) pod.requestFocus()
                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
                }
                return true
            }
        }
        return super.dispatchTouchEvent(dogodek)
    }

    /** Najgloblji viden pogled, ki ga je mogoce izbrati (fokus ali dolg klik), na zaslonskih koordinatah; null = nobenega. */
    private fun pogledPodKazalcem(v: View, x: Float, y: Float): View? {
        if (!v.isShown) return null
        val l = IntArray(2); v.getLocationOnScreen(l)
        if (x < l[0] || x >= l[0] + v.width || y < l[1] || y >= l[1] + v.height) return null
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) pogledPodKazalcem(v.getChildAt(i), x, y)?.let { return it }
        return if (v.isFocusable || v.isLongClickable) v else null
    }

    private var zadnjiXMis = 0f

    override fun dispatchGenericMotionEvent(dogodek: android.view.MotionEvent): Boolean {
        // Premik miske ali kolescek: v mirovanju prvi dogodek samo zbudi (kot prva tipka), ne premakne fokusa.
        if (mirujem) { zbudi(); zadnjiXMis = dogodek.x; return true }
        zbudi()
        if (dogodek.action == android.view.MotionEvent.ACTION_SCROLL) {
            val os = dogodek.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL).takeIf { it != 0f }
                ?: dogodek.getAxisValue(android.view.MotionEvent.AXIS_HSCROLL)
            if (os < 0f) {
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
            } else if (os > 0f) {
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
            }
            return true
        }
        if (dogodek.action == android.view.MotionEvent.ACTION_HOVER_MOVE) {
            val dx = dogodek.x - zadnjiXMis
            if (Math.abs(dx) > 40f) {
                val koda = if (dx > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, koda))
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, koda))
                zadnjiXMis = dogodek.x
            }
            return true
        }
        return super.dispatchGenericMotionEvent(dogodek)
    }

    /** Plosca aplikacije, ki jo je uporabnik nazadnje odprl (fokus ob vrnitvi). */
    private var zadnjaPloscica: String? = null
    /** Plosca, ki jo uporabnik premika z levo/desno (OK, Nazaj ali Domov konca); null = ne premika. */
    private var premikam: String? = null

    /** Preverba TV 5. 11. 2026 (N4): ploscica (oznaka), s katere je fokus sel GOR v lupo. */
    private var ploscicaPredLupo: String? = null

    /**
     * Lastnik 28. 10. 2026: dolg pritisk (OK na daljincu, desni klik ali dolg dotik) na plosci - premakni (levo/desno z
     * daljincem), premik za eno mesto, odstrani iz priljubljenih. Spletna aplikacija je samo v tej vrstici: odstranitev
     * jo odstrani.
     */
    private fun moznostiPloscice(id: String, ime: String, splet: Boolean) {
        // Privzeta vrsta (nic pripetega): ploscice niso priljubljene - premik in odstranitev bi le izginila ob osvezitvi.
        val dejanja: MutableList<Pair<String, () -> Unit>> = if (vrstaJePrivzeta && !splet) mutableListOf() else mutableListOf(
            getString(R.string.pk_premakni) to { zacniPremikanje(id) },
            getString(R.string.os_spletne_levo) to { premakniPloscico(id, -1) },
            getString(R.string.os_spletne_desno) to { premakniPloscico(id, 1) },
            getString(R.string.os_priljubljen_odstrani) to { odstraniPloscico(id, splet) }
        )
        if (splet) {
            val url = id.removePrefix("splet:")
            val s = SpletneAplikacije.seznam(this).find { it.url == url }
            if (s != null) {
                dejanja.add(getString(R.string.pk_uredi_ime) to { SpletnaDodaj.urediIme(this, s) { narisiAplikacije() } })
            }
        } else {
            val vsi = Aplikacije.zadnjiZnani(this) ?: Aplikacije.seznam(this)
            val a = vsi.find { it.paket == id }
            if (a != null) {
                dejanja.add(getString(R.string.zg_podatki_aplikacije) to {
                    odpri(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(android.net.Uri.parse("package:$id")))
                })
                // Zunanji pregled 3. 11. 2026: zastavice iz PackageManager, ne iz predpomnilnika (tam a.info manjka in
                // sistemska aplikacija je dobila »Odstrani z naprave«). Neznano = ne ponudimo.
                val zastavice = try { packageManager.getApplicationInfo(id, 0).flags } catch (_: Throwable) { null }
                val jeSistemska = zastavice == null || zastavice and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
                val posodobitevSistemske = zastavice != null && zastavice and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
                if (!jeSistemska && !posodobitevSistemske && id != packageName) {
                    dejanja.add(getString(R.string.pk_odstrani_z_naprave) to {
                        odpri(Intent(Intent.ACTION_DELETE).setData(android.net.Uri.parse("package:$id")))
                    })
                }
            }
        }
        // Lastnik 20. 11. 2026: vsako aplikacijo je mogoce odstraniti z domacega zaslona (tudi v privzeti vrsti).
        // Aplikacija ostane namescena; vrnitev: dolg pritisk na ozadje, »Skrite aplikacije«.
        if (!splet && id != packageName) dejanja.add(getString(R.string.os_skrij_z_domacega) to {
            Aplikacije.skrij(this, id)
            Priljubljene.odstrani(this, id)
            Priljubljene.shraniRedDomov(this, vrstaDomov.filterNot { it == id })
            narisiAplikacije()
            prvaZaFokus()?.requestFocus()
            Toast.makeText(this, getString(R.string.os_skrito_sporocilo, ime), Toast.LENGTH_SHORT).show()
        })
        dejanja.add(getString(R.string.os_meni_nastavitve) to { odpri(Intent(this, NastavitveActivity::class.java)) })
        dejanja.add(getString(R.string.nast_sk_tv) to { odpriNastavitveTv() })
        pokaziMeni(ime, dejanja, nevarne = setOf(getString(R.string.os_priljubljen_odstrani), getString(R.string.pk_odstrani_z_naprave)))
    }

    /**
     * Preverba TV 5. 11. 2026 (N1): meni ploscice ali gumba (dolg OK, Meni, Info). Ponovitve in spust dolgega OK, ki je
     * okno odprl, se pozrejo (Kontroler.pokazi); prvi fokus na prvi neskodljivi postavki, nikoli na [nevarne] (Odstrani) -
     * ce so vse nevarne, na Preklici.
     */
    /** Odprti meni ploscice ali gumba (za zaprtje, ce ostane brez fokusa - onWindowFocusChanged). */
    private var odprtiMeni: android.app.AlertDialog? = null

    private fun pokaziMeni(ime: String, dejanja: List<Pair<String, () -> Unit>>, nevarne: Set<String> = emptySet()) {
        val okno = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(ime)
            .setItems(dejanja.map { it.first }.toTypedArray()) { _, i -> dejanja[i].second() }
            .setNegativeButton(getString(R.string.os_preklici), null)
            .create()
        Kontroler.pokazi(okno, pozriDolgiOk = true)
        okno.setOnDismissListener { if (odprtiMeni === okno) odprtiMeni = null }
        odprtiMeni = okno
        okno.show()
        val prvi = PokrajinaPravila.prviFokusMenija(dejanja.map { it.first in nevarne })
        val seznam = okno.listView
        if (prvi >= 0 && seznam != null) { seznam.requestFocus(); seznam.setSelection(prvi) }
        else okno.getButton(android.content.DialogInterface.BUTTON_NEGATIVE)?.requestFocus()
    }

    private fun premakniPloscico(id: String, korak: Int): Boolean {
        if (vrstaJePrivzeta) return false
        val pogled = vrstaAplikacij.findViewWithTag<View>(id) ?: return false
        val i = vrstaAplikacij.indexOfChild(pogled)
        if (i < 0) return false
        val nova = PokrajinaPravila.premakni(vrstaDomov, id, korak) ?: return false
        // Zunanji pregled 3. 11. 2026: indeks pogleda iz ploscic z oznako (tag), ne iz seznama - preskocena spletna
        // ploscica ali dodatni pogledi (USB, + Dodaj) sicer razdruzijo zaslon in shrambo.
        val ploscice = (0 until vrstaAplikacij.childCount).map { vrstaAplikacij.getChildAt(it) }.filter { (it.tag as? String) in vrstaDomov }
        // Prva naslednja ploscica v novem redu, ki ima pogled: pred njo vstavimo premaknjeno.
        val sosed = nova.drop(nova.indexOf(id) + 1).firstNotNullOfOrNull { sid -> ploscice.firstOrNull { it.tag == sid } }
        val j0 = if (sosed != null) vrstaAplikacij.indexOfChild(sosed) else (ploscice.lastOrNull()?.let { vrstaAplikacij.indexOfChild(it) + 1 } ?: -1)
        val j = if (j0 > i) j0 - 1 else j0
        if (j < 0 || j == i) return false

        vrstaDomov = nova
        Priljubljene.shraniRedDomov(this, nova)

        vrstaAplikacij.removeViewAt(i)
        vrstaAplikacij.addView(pogled, j)
        pogled.requestFocus()
        return true
    }

    private fun zacniPremikanje(id: String) {
        if (vrstaJePrivzeta) return
        koncajPremikanjeDok()
        premikam = id
        osveziStanjePremikanja(vrstaAplikacij, id, dp(10))
        vrstaAplikacij.findViewWithTag<View>(id)?.requestFocus()
        pokaziNamigPremika(vrstaAplikacij, nadVrsto = false)
    }

    private fun koncajPremikanje() {
        val id = premikam ?: return
        premikam = null
        osveziStanjePremikanja(vrstaAplikacij, null, dp(10))
        vrstaAplikacij.findViewWithTag<View>(id)?.requestFocus()
        skrijNamigPremika()
    }

    private fun odstraniPloscico(id: String, splet: Boolean) {
        if (splet) SpletneAplikacije.odstrani(this, id.removePrefix("splet:")) else Priljubljene.odstrani(this, id)
        Priljubljene.shraniRedDomov(this, vrstaDomov.filterNot { it == id })
        narisiAplikacije()
        // Pregled doma 5. 11. 2026 (7): po zadnji ploscici je prvi otrok napis (ne sprejme fokusa) - fokus na »+ Dodaj«.
        prvaZaFokus()?.requestFocus()
    }

    /** Prvi pogled vrstice, ki sprejme fokus in je viden (PokrajinaPravila.prviZaFokus), ali null. */
    private fun prvaZaFokus(): View? {
        val otroci = (0 until vrstaAplikacij.childCount).map { vrstaAplikacij.getChildAt(it) }
        return otroci.getOrNull(PokrajinaPravila.prviZaFokus(otroci.map { it.isFocusable && it.isShown }))
    }

    /** Nas brskalnik krajevnih datotek (tudi USB) - deluje na vseh podprtih Androidih. */
    private fun odpriKrajevneDatoteke() {
        odpri(Intent(this, DatotekeActivity::class.java).putExtra(DatotekeActivity.EXTRA_KRAJEVNO, true))
    }

    /** »+ Dodaj«: aplikacija s televizorja (seznam vseh, dolg pritisk doda) ali spletna aplikacija (kot na starem zaslonu). */
    private fun dodajAplikacijo() {
        val okno = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(R.string.pk_dodaj_naslov)
            // Lastnik 5. 11. 2026 05:24: »Razdelek Safeer OS« odstranjen (ni ga narocil, vsi razdelki so v spodnji vrstici,
            // izbira ni dodala ploscice). Okno je AlertDialog v slogu Os_Okno: Nazaj ga zapre (Kontroler.pokazi BACK ne porabi).
            .setItems(arrayOf(getString(R.string.pk_dodaj_tv), getString(R.string.pk_dodaj_splet))) { _, i ->
                when (i) {
                    0 -> odpri(Intent(this, AplikacijeTvActivity::class.java).putExtra(AplikacijeTvActivity.IZBIRA_ZA_DOMOV, true))
                    1 -> SpletnaDodaj.izberi(this) { narisiAplikacije() }
                }
            }
            .setNegativeButton(getString(R.string.os_preklici), null)
            .create()
        Kontroler.pokazi(okno)
        okno.show()
    }

    // ------------------------------------------------------------------ plavajoca vrstica

    private var vrstaDok: List<String> = emptyList()

    private fun plavajocaVrstica(): LinearLayout {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = steklo(26, fokusMogoc = false)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        narisiDok(v)
        return v
    }

    private fun narisiDok(v: LinearLayout) {
        v.removeAllViews()
        vrstaDok = PokrajinaPravila.dokVrstniRed(shramba().getString("pk_dok", ""))
        for (r in vrstaDok) {
            val (ikona, napis) = when (r) {
                // Preverba TV 4. 11. 2026: »Safeer Media Center« je bil v gumbu spodnje vrstice odrezan - kratko »Medijski center«.
                PokrajinaPravila.MEDIJI -> StranskaVrstica.IKONA_MEDIJSKEGA_CENTRA to R.string.os_mediji_kartica
                PokrajinaPravila.SPLET -> R.drawable.os_ikona_splet to R.string.os_meni_splet
                PokrajinaPravila.LINK -> R.drawable.os_ikona_link to R.string.os_meni_naprave
                PokrajinaPravila.SPOROCILA -> R.drawable.os_ikona_sporocila to R.string.os_meni_sporocila
                PokrajinaPravila.APLIKACIJE -> R.drawable.os_ikona_aplikacije to R.string.pk_aplikacije
                PokrajinaPravila.DATOTEKE -> R.drawable.os_ikona_datoteke to R.string.os_meni_datoteke
                else -> R.drawable.os_ikona_nastavitve to R.string.os_meni_nastavitve
            }
            // Lastnik 4. 11. 2026 23:39: napis vedno v eni vrstici, mesto zanj vedno rezervirano (INVISIBLE, ne GONE) - vrstica
            // ob fokusu ne poskoci. Fokus-straza 5. 11. 05:03: sirina gumba se ne spremeni (sicer DESNO preskakuje gumbe);
            // napis je sirok kot besedilo in sme cez rob gumba (clipChildren=false), zato ni odrezan.
            val bes = besedilo(getString(napis), 15f).apply {
                gravity = Gravity.CENTER; maxLines = 1; isSingleLine = true; ellipsize = null
                visibility = View.INVISIBLE
            }
            val gumb = object : LinearLayout(this) {
                override fun focusSearch(direction: Int): View? {
                    if (direction == View.FOCUS_UP) {
                        // Pregled doma 5. 11. 2026 (8): GOR na mini predvajalnik samo, ko je odprt (kot dispatchKeyEvent) - prej je
                        // vrnil rocico tudi pri zaprtem docku. Brez ploscic (napis) prvi pogled, ki sprejme fokus.
                        val mini = dock?.aktivniPogledZaFokus?.takeIf { it.isShown && it.isFocusable }
                        if (mini != null && PokrajinaPravila.dolNaMini(dock?.jeOdprt == true, true)) return mini
                        if (::vrstaAplikacij.isInitialized) {
                            najblizjiPogledX(vrstaAplikacij, this)?.let { return it }
                            zadnjaPloscica?.let { vrstaAplikacij.findViewWithTag<View>(it) }?.takeIf { it.isFocusable && it.isShown }?.let { return it }
                            prvaZaFokus()?.let { return it }
                        }
                    }
                    return super.focusSearch(direction)
                }
            }.apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                isFocusable = true; isClickable = true
                background = steklo(18).apply { alpha = 0 }
                setPadding(dp(8), dp(8), dp(8), dp(6))
                tag = "dok:$r"
                contentDescription = getString(napis)
                setOnFocusChangeListener { p, ima ->
                    p.background.alpha = if (ima) 255 else 0
                    bes.visibility = if (ima) View.VISIBLE else View.INVISIBLE
                }
                setOnClickListener { odpriRazdelek(r) }
                setOnLongClickListener { moznostiDokGumba(r, getString(napis)); true }
                setOnKeyListener { _, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN && (keyCode == 165 || PokrajinaPravila.jeTipkaMenija(keyCode))) {
                        moznostiDokGumba(r, getString(napis)); true
                    } else false
                }
                val ikonaOkvir = FrameLayout(this@PokrajinaActivity)
                ikonaOkvir.addView(ImageView(this@PokrajinaActivity).apply { setImageResource(ikona); setColorFilter(osBarva(R.color.os_mint)) },
                    FrameLayout.LayoutParams(dp(34), dp(34)))
                if (r == PokrajinaPravila.LINK) {
                    val pika = View(this@PokrajinaActivity).apply {
                        setBackgroundResource(R.drawable.os_pika)
                        visibility = View.GONE
                        tag = "link_pika"
                    }
                    ikonaOkvir.addView(pika, FrameLayout.LayoutParams(dp(8), dp(8)).apply { gravity = Gravity.TOP or Gravity.END; topMargin = dp(2); marginEnd = dp(2) })
                }
                if (r == PokrajinaPravila.SPOROCILA) {
                    val znacka = TextView(this@PokrajinaActivity).apply {
                        gravity = Gravity.CENTER
                        setTextColor(osBarva(R.color.os_ozadje)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                        typeface = Typeface.DEFAULT_BOLD
                        minWidth = dp(18); setPadding(dp(4), 0, dp(4), 0)
                        background = GradientDrawable().apply { cornerRadius = dp(9).toFloat(); setColor(osBarva(R.color.os_mint)) }
                        visibility = View.GONE
                        tag = "znacka_sporocila"
                    }
                    ikonaOkvir.addView(znacka, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(18), Gravity.TOP or Gravity.END).apply { topMargin = 0; marginEnd = 0 })
                }
                if (r == PokrajinaPravila.NASTAVITVE) {
                    val pika = View(this@PokrajinaActivity).apply {
                        setBackgroundResource(R.drawable.os_pika)
                        backgroundTintList = android.content.res.ColorStateList.valueOf(osBarva(R.color.os_mint))
                        visibility = View.GONE
                        tag = "nastavitve_pika"
                    }
                    ikonaOkvir.addView(pika, FrameLayout.LayoutParams(dp(8), dp(8)).apply { gravity = Gravity.TOP or Gravity.END; topMargin = dp(2); marginEnd = dp(2) })
                }
                addView(ikonaOkvir, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                clipChildren = false
                val sirinaNapisa = Math.ceil(bes.paint.measureText(bes.text.toString()).toDouble()).toInt() + dp(4)
                addView(bes, LinearLayout.LayoutParams(sirinaNapisa, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
            }
            poudariFokus(gumb)
            gumb.id = View.generateViewId()
            v.addView(gumb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
        v.clipChildren = false
        v.clipToPadding = false
        // Izrecna pot LEVO/DESNO po vrstnem redu (PokrajinaPravila.sosedaDoka): brez preskakovanja, zadnji ne pobegne v drugo vrsto.
        val n = v.childCount
        for (i in 0 until n) {
            val (levo, desno) = PokrajinaPravila.sosedaDoka(i, n)
            val g = v.getChildAt(i)
            g.nextFocusRightId = v.getChildAt(desno).id
            if (levo >= 0) g.nextFocusLeftId = v.getChildAt(levo).id
        }
    }

    private var rodZnackeSporocil = 0

    private fun osveziDokZnacke() {
        val gumb = dok.findViewWithTag<View>("dok:" + PokrajinaPravila.SPOROCILA)
        if (gumb != null) {
            val znacka = gumb.findViewWithTag<TextView>("znacka_sporocila")
            if (znacka != null) {
                // Lastnik 8. 11. 2026: znacka nad Sporocili steje SAMO neprebrana sporocila (prej vsa obvestila drugih
                // aplikacij, ki cakajo na cloveka - po vklopu »Dostop do obvestil« je kazala 4 brez enega sporocila).
                // CodeRabbit 8. 11.: vec zaporednih osvezitev - velja samo zadnja (rod), pocasnejsa nit ne prepise novejse.
                val rod = ++rodZnackeSporocil
                ozadjeDelavec.execute {
                    val b = ZaganjalnikPravila.besediloZnacke(SporocilaZnak.steviloNeprebranih(this))
                    glavna.post {
                        if (isFinishing || isDestroyed || rod != rodZnackeSporocil) return@post
                        znacka.text = b
                        znacka.visibility = if (b.isNotEmpty()) View.VISIBLE else View.GONE
                    }
                }
            }
        }
        val nastavitve = dok.findViewWithTag<View>("dok:" + PokrajinaPravila.NASTAVITVE)
        if (nastavitve != null) {
            val pika = nastavitve.findViewWithTag<View>("nastavitve_pika")
            if (pika != null) {
                pika.visibility = if (Posodobitve.shranjena(this) != null) View.VISIBLE else View.GONE
            }
        }
    }

    private fun moznostiDokGumba(id: String, ime: String) {
        val dejanja: List<Pair<String, () -> Unit>> = listOf(
            getString(R.string.pk_premakni) to { zacniPremikanjeDok(id) },
            getString(R.string.os_spletne_levo) to { premakniDok(id, -1) },
            getString(R.string.os_spletne_desno) to { premakniDok(id, 1) }
        )
        pokaziMeni(ime, dejanja)
    }

    private var premikamDok: String? = null

    private fun zacniPremikanjeDok(id: String) {
        koncajPremikanje()
        premikamDok = id
        osveziStanjePremikanja(dok, "dok:$id", dp(4))
        dok.findViewWithTag<View>("dok:$id")?.requestFocus()
        pokaziNamigPremika(dok, nadVrsto = true)
    }

    private fun koncajPremikanjeDok() {
        val id = premikamDok ?: return
        premikamDok = null
        osveziStanjePremikanja(dok, null, dp(4))
        dok.findViewWithTag<View>("dok:$id")?.requestFocus()
        skrijNamigPremika()
    }

    /** Napis med vrsticama: pod ploscicami ali nad spodnjo vrstico, da ne prekrije gumba, ki ga uporabnik premika. */
    private fun pokaziNamigPremika(vrsta: View, nadVrsto: Boolean) {
        if (!::namigPremika.isInitialized) return
        val n = namigPremika
        n.visibility = View.VISIBLE
        @Suppress("DEPRECATION") n.announceForAccessibility(n.text)
        n.post {
            val okvir = n.parent as? ViewGroup ?: return@post
            if (!vrsta.isAttachedToWindow || n.visibility != View.VISIBLE) return@post
            val r = android.graphics.Rect(0, 0, vrsta.width, vrsta.height)
            okvir.offsetDescendantRectToMyCoords(vrsta, r)
            n.translationY = PokrajinaPravila.vrhNamigaPremika(r.top, r.bottom, n.height, dp(6), nadVrsto, okvir.height).toFloat()
        }
    }

    private fun skrijNamigPremika() {
        if (::namigPremika.isInitialized && premikam == null && premikamDok == null) namigPremika.visibility = View.GONE
    }

    private fun osveziStanjePremikanja(vrsta: LinearLayout, aktivenTag: String?, osnovniRob: Int) {
        val zmanjsano = zmanjsano()
        for (i in 0 until vrsta.childCount) {
            val v = vrsta.getChildAt(i)
            val params = v.layoutParams as ViewGroup.MarginLayoutParams
            if (aktivenTag != null && v.tag == aktivenTag) {
                v.scaleX = if (zmanjsano) 1f else 1.1f
                v.scaleY = if (zmanjsano) 1f else 1.1f
                v.elevation = dp(8).toFloat()
                params.marginStart = osnovniRob + dp(14)
                params.marginEnd = osnovniRob + dp(14)
            } else {
                v.scaleX = 1f
                v.scaleY = 1f
                v.elevation = 0f
                params.marginStart = osnovniRob
                params.marginEnd = osnovniRob
            }
            v.layoutParams = params
        }
    }

    private fun premakniDok(id: String, korak: Int): Boolean {
        val nova = PokrajinaPravila.premakni(vrstaDok, id, korak) ?: return false
        vrstaDok = nova
        shramba().edit().putString("pk_dok", nova.joinToString(",")).apply()
        narisiDok(dok)
        // Pregled doma 5. 11. 2026 (6): narisiDok zgradi gumbe znova - povecava premikanega gumba, znacka Sporocil, pika
        // posodobitve in pika Linka so se izgubile do naslednje osvezitve.
        osveziStanjePremikanja(dok, premikamDok?.let { "dok:$it" }, dp(4))
        osveziDokZnacke()
        osveziLinkPiko()
        dok.findViewWithTag<View>("dok:$id")?.requestFocus()
        return true
    }

    private fun odpriAplikacije() =
        odpri(Intent(this, AplikacijeHostaActivity::class.java).putExtra(AplikacijeHostaActivity.EXTRA_VIR, "vse"))

    private fun odpriRazdelek(r: String) {
        when (r) {
            PokrajinaPravila.MEDIJI -> odpri(Intent(this, GlasbaActivity::class.java))
            // Lastnik 4. 11. 2026: Splet = domaca stran izbranega brskalnika, ne zadnje brskanje.
            PokrajinaPravila.SPLET -> odpri(Brskalnik.splet(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            PokrajinaPravila.LINK -> odpri(Intent(this, NapraveActivity::class.java))
            PokrajinaPravila.SPOROCILA -> odpri(Intent(this, SporocilaActivity::class.java))
            PokrajinaPravila.APLIKACIJE -> odpriAplikacije()
            PokrajinaPravila.DATOTEKE -> odpri(Intent(this, DatotekeActivity::class.java))
            else -> odpri(Intent(this, NastavitveActivity::class.java))
        }
    }

    /**
     * Naloga 42 D: Safeer Link -> povezane naprave ozjega kroga (druge naprave zunaj kroga se ne pokazejo). Klik na
     * napravo: gledanje zaslona in upravljanje z daljincem po isti poti kot kartica Zaslon na starem domacem zaslonu.
     * Zadnja vrstica odpre celoten Safeer Link (naprave, krog, nastavitve).
     */

    /** Odpiranje, ki ne utihne: napaka se pokaze (kot na starem domacem zaslonu), ne izgine. */
    private fun odpri(namera: Intent, moznosti: Bundle? = null): Boolean {
        return try {
            Pomnilnik.vnos()   // zagon aplikacije ustavi ciscenje ozadja (tudi s kazalcem, brez tipke)
            Pomnilnik.zagnano(namera)   // lastni zapis uporabe (statistika uporabe na TV ni dostopna)
            startActivity(namera, moznosti)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "Odpiranje ni uspelo: ${e.javaClass.simpleName}")
            android.widget.Toast.makeText(this, getString(R.string.os_odpri_napaka, getString(
                if (e is android.content.ActivityNotFoundException) R.string.os_odpri_ni_aplikacije else R.string.os_odpri_ni_dovoljenja)),
                android.widget.Toast.LENGTH_LONG).show()
            false
        }
    }

    private val zadnjiZagoni = mutableMapOf<String, Long>()

    private fun preveriInOdpri(id: String, namera: Intent, moznosti: Bundle? = null) {
        val zdaj = android.os.SystemClock.uptimeMillis()
        val zadnji = zadnjiZagoni[id] ?: 0L
        if (!PokrajinaPravila.dovoljenZagon(zadnji, zdaj)) return
        
        if (odpri(namera, moznosti)) {
            zadnjiZagoni[id] = zdaj
            android.widget.Toast.makeText(this, R.string.pk_odpiram, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Tipka Menu na daljincu (ali rdeči gumb / Settings): odpre možnosti nastavitev televizorja.
     * Na Philips TV odpre »Pogoste nastavitve« (Quick Settings stranski meni); če teh ni, sistemske
     * nastavitve Androida ali nastavitve Safeer OS.
     */
    private fun odpriNastavitveTv() {
        // 1. Philips Quick Settings (Pogoste nastavitve)
        try {
            val quickIntent = Intent().setClassName("org.droidtv.settings", "org.droidtv.settings.quicksettings.QuickSettingsActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(quickIntent)
            return
        } catch (_: Throwable) { }

        // 2. Sistemske nastavitve Android TV
        try {
            val sysIntent = Intent(android.provider.Settings.ACTION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(sysIntent)
            return
        } catch (_: Throwable) { }

        // 3. Nastavitve Safeer OS
        odpri(Intent(this, NastavitveActivity::class.java))
    }

    // ------------------------------------------------------------------ vreme (samo za kraj, ki ga izbere uporabnik)

    private fun shramba() = getSharedPreferences("safeer_os", Context.MODE_PRIVATE)

    private fun kraj(): VremePravila.Kraj? {
        val s = shramba()
        val ime = s.getString(KLJUC_KRAJ_IME, null)?.takeIf { it.isNotBlank() } ?: return null
        val sirina = s.getString(KLJUC_KRAJ_SIRINA, null)?.toDoubleOrNull() ?: return null
        val dolzina = s.getString(KLJUC_KRAJ_DOLZINA, null)?.toDoubleOrNull() ?: return null
        return VremePravila.Kraj(ime, "", sirina, dolzina)
    }

    @Volatile private var vremeNapaka = false
    /** Revizija 8. 11. 2026 (#3): kdaj smo nazadnje sli po vreme (tudi neuspesno) - VremePravila.osvezi. */
    @Volatile private var vremePoskusMs = 0L
    /** Neuspeh zadnjega branja vremena je bil povezava (true) ali streznik vremena (false). */
    @Volatile private var vremeBrezPovezave = true

    private fun prikaziVreme() {
        val s = shramba()
        val k = kraj()
        val cas = s.getLong(KLJUC_VREME_CAS, 0L)
        if (k == null || cas == 0L) { vreme.visibility = View.INVISIBLE; return }
        val v = VremePravila.Vreme(s.getInt(KLJUC_VREME_STOPINJ, 0), s.getInt(KLJUC_VREME_KODA, 0))
        val osnovno = ikona(VremePravila.vrsta(v.koda)) + "  " + VremePravila.napis(v)
        
        val podnaslov = if (vremeNapaka || !VremePravila.svezo(cas, System.currentTimeMillis())) {
            getString(if (vremeNapaka && !vremeBrezPovezave) si.safeer.tv.R.string.pk_vreme_ni_na_voljo
                      else si.safeer.tv.R.string.pk_ni_povezave)
        } else {
            k.ime
        }

        val izpis = android.text.SpannableString("$osnovno\n$podnaslov").apply {
            setSpan(android.text.style.RelativeSizeSpan(0.6f), osnovno.length + 1, length, 0)
            setSpan(android.text.style.ForegroundColorSpan(osBarva(R.color.os_umirjeno)), osnovno.length + 1, length, 0)
        }
        vreme.text = izpis
        vreme.contentDescription = getString(R.string.pk_vreme_opis, k.ime, VremePravila.napis(v))
        vreme.visibility = View.VISIBLE
        if (::poljeLupe.isInitialized) {
            if (poljeLupe.id == View.NO_ID) poljeLupe.id = View.generateViewId()
            poljeLupe.nextFocusUpId = vreme.id
            vreme.nextFocusDownId = poljeLupe.id
        }
    }

    /** Skrije tedensko napoved; fokus, ki je bil v njej, se vrne na temperaturo (sicer bi ostal na skritem pogledu). */
    private fun skrijTeden() {
        val imel = teden.hasFocus()
        teden.visibility = View.GONE
        if (imel) vreme.requestFocus()
    }

    private fun preklopiTeden() {
        if (teden.visibility == View.VISIBLE) { skrijTeden(); return }
        val k = kraj() ?: return
        ozadjeDelavec.execute {
            val dni = beri(VremePravila.naslovTedna(k))?.let { VremePravila.razcleniTeden(it) }.orEmpty()
            glavna.post {
                if (isFinishing || isDestroyed || dni.isEmpty()) return@post
                narisiTeden(dni)
            }
        }, "safeer-vreme-teden").start()
    }

    /**
     * Naloga 49 E: najvec [PokrajinaPravila.DNI_TEDNA] dni, vodoravno drsno, prvi dan v fokusu, levo/desno premika, Nazaj
     * zapre. Pregled 2. 11. 2026: prej so sli stolpci neposredno v HorizontalScrollView, ki sprejme samo enega otroka -
     * drugi dan je sesul domaci zaslon (IllegalStateException).
     */
    private fun narisiTeden(dni: List<VremePravila.Dan>) {
        tedenVrsta.removeAllViews()
        val vhod = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
        val izhod = java.text.SimpleDateFormat("EEE", jezik())   // jezik vmesnika, kot ura in datum (pravilo 27. 10. 2026)
        for (d in dni.take(PokrajinaPravila.DNI_TEDNA)) {
            val dan = try { vhod.parse(d.datum)?.let { izhod.format(it) } } catch (_: Exception) { null } ?: d.datum.takeLast(5)
            val stolpec = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(2), dp(8), dp(2))
                isFocusable = true
                background = steklo(12).apply { alpha = 0 }
                setOnFocusChangeListener { v, ima -> v.background.alpha = if (ima) 255 else 0 }
                setOnClickListener { skrijTeden() }
            }
            stolpec.addView(besedilo(dan, 13f, R.color.os_umirjeno).apply { gravity = Gravity.CENTER })
            stolpec.addView(besedilo(ikona(VremePravila.vrsta(d.koda)), 18f).apply { gravity = Gravity.CENTER })
            stolpec.addView(besedilo(VremePravila.napisDneva(d), 13f).apply { gravity = Gravity.CENTER })
            stolpec.contentDescription = dan + " " + VremePravila.napisDneva(d)
            tedenVrsta.addView(stolpec)
        }
        teden.visibility = View.VISIBLE
        teden.scrollTo(0, 0)
        tedenVrsta.getChildAt(0)?.let { prvi -> prvi.post { prvi.requestFocus() } }
    }

    private fun ikona(vrsta: String): String = when (vrsta) {
        VremePravila.JASNO -> "☀️"
        VremePravila.DELNO -> "⛅"
        VremePravila.MEGLA -> "🌫️"
        VremePravila.DEZ -> "🌧️"
        VremePravila.SNEG -> "❄️"
        VremePravila.NEVIHTA -> "⛈️"
        else -> "☁️"
    }

    private fun osveziVreme(prisilno: Boolean = false) {
        val k = kraj() ?: return
        if (!prisilno && !VremePravila.osvezi(shramba().getLong(KLJUC_VREME_CAS, 0L), System.currentTimeMillis(), vremePoskusMs)) return
        vremePoskusMs = System.currentTimeMillis()
        ozadjeDelavec.execute {
            val json = beri(VremePravila.naslovNapovedi(k))
            val v = json?.let { VremePravila.razcleniVreme(it) }
            if (v != null) {
                shramba().edit().putInt(KLJUC_VREME_STOPINJ, v.stopinj).putInt(KLJUC_VREME_KODA, v.koda)
                    .putLong(KLJUC_VREME_CAS, System.currentTimeMillis()).apply()
                vremeNapaka = false
            } else {
                vremeBrezPovezave = VremeKraj.zadnjaNapakaPovezave
                vremeNapaka = true
            }
            glavna.post { if (!isFinishing && !isDestroyed) prikaziVreme() }
        }, "safeer-vreme").start()
    }

    /** GET za vreme in predloge lupe (VremeKraj.beri: rok, brez preusmeritev, najvec 64 KiB). */
    private fun beri(naslov: String): String? = VremeKraj.beri(naslov)

    companion object {
        /** Tipke, s katerimi ScrollView drsi (arrowScroll, pageScroll, fullScroll). */
        private val TIPKE_DRSENJA = setOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_SPACE)
        private const val TAG = "SafeerPokrajina"
        /** Razmik ob vsakem filtru lupe (levo in desno). */
        private const val RAZMIK_FILTROV_DP = 3
        const val KLJUC_ZMANJSANO = "pokrajina_zmanjsano_gibanje"
        /** Vrstni red filtrov lupe, ki ga izbere uporabnik (vejica med imeni, LupaPravila.vrstniRed). */
        const val KLJUC_RED_LUPE = "lupa_vrstni_red"
        const val KLJUC_SPLET_PREDLOGI = "pokrajina_splet_predlogi"
        /** Lastnik 3. 11. 2026 20:54: sprotni predlogi iskalnika so privzeto vklopljeni (od 3 znakov); izklop v Nastavitvah. */
        const val SPLET_PREDLOGI_PRIVZETO = true
        private const val KLJUC_KRAJ_IME = VremeKraj.KLJUC_IME
        private const val KLJUC_KRAJ_SIRINA = VremeKraj.KLJUC_SIRINA
        private const val KLJUC_KRAJ_DOLZINA = VremeKraj.KLJUC_DOLZINA
        private const val KLJUC_VREME_CAS = VremeKraj.KLJUC_CAS
        private const val KLJUC_VREME_STOPINJ = "vreme_stopinj"
        private const val KLJUC_VREME_KODA = "vreme_koda"
    }
}
