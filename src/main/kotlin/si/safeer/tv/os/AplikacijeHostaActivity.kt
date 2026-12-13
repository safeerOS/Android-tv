package si.safeer.tv.os

import si.safeer.tv.R

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.util.Locale

/**
 * Aplikacije: vse, kar lahko uporabnik odpre - aplikacije televizorja, spletne aplikacije in
 * programe z racunalnika - na enem zaslonu, z istimi skupinami in istim iskanjem.
 *
 * Isti zaslon je tudi "Programi" ([EXTRA_VIR] = racunalnik): programi in aplikacije z VSEH
 * povezanih naprav (racunalniki, tablica, telefon, drug televizor), zgoraj izbira naprave. Seznam
 * pride po Safeer Linku (`apps.list`, Protocol v1 - isti ukaz na racunalniku in na Androidu), zagon
 * gre nazaj po isti poti (`apps.launch`) na napravo, ki ima program.
 *
 * Skupine (igre, pisarna, splet, predstavnost, programiranje, ucenje, orodja) so iste, kot jih
 * uporabnik pozna iz menija svojega namizja; aplikacijam televizorja jih pove sistem, spletnim jih
 * dolocimo po naslovu. Iskanje po imenu seznam ozi ze med tipkanjem.
 *
 * Program se odpre na zaslonu racunalnika. Kadar racunalnik svoj zaslon deli, Safeer OS takoj
 * preklopi nanj, da uporabnik to, kar je odprl, tudi vidi in upravlja; kadar ga ne deli, to
 * posteno pove in nicesar ne obljublja.
 */
class AplikacijeHostaActivity : OsActivity(), LinkOdjemalec.Poslusalec {

    private lateinit var mreza: GridView
    private lateinit var naslov: TextView
    private lateinit var nadnaslov: TextView
    private lateinit var znacka: TextView
    private lateinit var sporocilo: TextView
    private lateinit var iskanje: EditText
    private lateinit var skupineVrsta: LinearLayout
    private lateinit var skupineDrsnik: HorizontalScrollView
    private var viriVrsta: LinearLayout? = null

    private val link by lazy { LinkUpravitelj.pridobi(this) }
    private val prilagojevalnik = Prilagojevalnik()

    /** Kaj ta zaslon kaze: "vse", "tv", "splet" ali "racunalnik" (privzeto, kot doslej). */
    private var nacin = AppVir.RACUNALNIK.kljuc
    /** Izbrani vir v nacinu "vse"; null = vsi. */
    private var izbraniVir: AppVir? = AppVir.TV

    private var krajevni: List<SafeerApp> = emptyList()
    private var oddaljeni: List<SafeerApp> = emptyList()
    private var vidni: List<SafeerApp> = emptyList()
    /** Ikone programov racunalnika (PNG, base64) - za kartico na domacem zaslonu. */
    private val ikonePng = HashMap<String, String>()
    private var izbranaSkupina = ""          // prazno = vse skupine
    private var racunalnik: LinkOdjemalec.Naprava? = null
    /** Naprave, s katerih seznam se nalaga ali je nalozen (id), in njihova imena ter vrsta. */
    private val nalagam = HashSet<String>()
    private val nalozene = HashSet<String>()
    private val imenaNaprav = LinkedHashMap<String, String>()
    private val androidNaprave = HashSet<String>()
    /** Izbrana naprava v vrsti naprav; null = vse. */
    private var izbranaNaprava: String? = null
    /** Od kdaj izbrane naprave ni v Linku (ms); 0 = je tu. Do [POCAKAJ_NAPRAVO_MS] izbira ostane, kot je. */
    private var izbraneNiOd = 0L

    /**
     * Izbrane naprave trenutno ni med tistimi s programi (Link se povezuje znova, naprava se je za hip odklopila).
     * Vrne true, dokler jo se cakamo: cip in izbira ostaneta, seznam je prazen - pod prstom se ne pojavi program druge
     * naprave. Po izteku roka vrne false in klicatelj izbiro vrne na »Vse«.
     */
    private fun pocakajIzbrano(): Boolean {
        val id = izbranaNaprava ?: return false
        if (imenaNaprav[id].isNullOrBlank()) return false
        val zdajMs = android.os.SystemClock.elapsedRealtime()
        if (izbraneNiOd == 0L) {
            izbraneNiOd = zdajMs
            mreza.postDelayed({
                if (!isFinishing && izbraneNiOd != 0L && izbranaNaprava == id && oddaljeni.none { it.racunalnik == id }) prerisi { }
            }, POCAKAJ_NAPRAVO_MS + 300)
        }
        return zdajMs - izbraneNiOd < POCAKAJ_NAPRAVO_MS
    }


    private fun zVirom(v: AppVir) = nacin == "vse" || nacin == v.kljuc

    /** Vse aplikacije tega zaslona; v nacinu "vse" po abecedi, sicer v vrstnem redu vira. */
    private val programi: List<SafeerApp>
        get() {
            val vsi = krajevni + oddaljeni
            return if (nacin == "vse") vsi.sortedBy { it.ime.lowercase(Locale.getDefault()) } else vsi
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(StranskaVrstica.ovij(this, R.layout.os_activity_programi,
            StranskaVrstica.Razdelek.PROGRAMI))
        // En zaslon za vse aplikacije: tudi kartica Programi odpre Vse aplikacije (izbira naprave je
        // v vrsti zgoraj). Dva skoraj enaka zaslona sta uporabnika samo spraševala, katerega naj odpre.
        nacin = intent.getStringExtra(EXTRA_VIR) ?: "vse"
        spremljajSpomin(applicationContext)
        mreza = findViewById(R.id.mreza)
        naslov = findViewById(R.id.naslov)
        nadnaslov = findViewById(R.id.nadnaslov)
        znacka = findViewById(R.id.racunalnik)
        sporocilo = findViewById(R.id.sporocilo)
        iskanje = findViewById(R.id.iskanje)
        skupineVrsta = findViewById(R.id.skupine)
        skupineDrsnik = findViewById(R.id.skupineDrsnik)
        prilagodiSirini()
        // Namescanje aplikacij: uporabnik izbere ponudnika (TrgovineAplikacij) - brez lastne trgovine in brez enega monopola.
        findViewById<LinearLayout>(R.id.dejanja).addView(gumb(getString(R.string.trg_gumb), false).apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = (14 * resources.displayMetrics.density).toInt()
            setOnClickListener { TrgovineAplikacij.pokazi(this@AplikacijeHostaActivity) }
        })
        // Lastnik 30. 10. 2026: »Sprosti pomnilnik« - zapre aplikacije v ozadju (ne Safeerja, tipkovnice, sistema TV).
        findViewById<LinearLayout>(R.id.dejanja).addView(gumb(getString(R.string.os_sprosti_pomnilnik), false).apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = (14 * resources.displayMetrics.density).toInt()
            val sprosca = java.util.concurrent.atomic.AtomicBoolean(false)   // dvojni klik ne sprozi dveh sprostitev (pregled D1, najdba 23)
            setOnClickListener {
                if (!sprosca.compareAndSet(false, true)) return@setOnClickListener
                val c = applicationContext
                Thread {
                    val prej = Pomnilnik.stanje(c)
                    Pomnilnik.sprosti(c)
                    Thread.sleep(1_500)
                    val po = Pomnilnik.stanje(c)
                    runOnUiThread {
                        android.widget.Toast.makeText(this@AplikacijeHostaActivity, getString(R.string.os_sproscen_pomnilnik,
                            (po.prostoMb - prej.prostoMb).coerceAtLeast(0), po.prostoMb, po.skupajMb), android.widget.Toast.LENGTH_LONG).show()
                        sprosca.set(false)
                    }
                }.apply { isDaemon = true }.start()
            }
        })
        when (nacin) {
            AppVir.RACUNALNIK.kljuc -> {
                nadnaslov.text = getString(R.string.os_programi)
                naslov.text = getString(R.string.os_programi_naslov)
            }
            else -> {
                nadnaslov.text = getString(R.string.os_vse_nadnaslov)
                naslov.text = getString(R.string.os_vse_naslov)
                findViewById<ImageView>(R.id.glavaIkona)?.setImageResource(R.drawable.os_ikona_mreza)
                znacka.visibility = View.GONE
            }
        }
        mreza.adapter = prilagojevalnik
        // Izbrani program je bil komaj viden (bled izbor) in zgornja vrsta je pod glavo bledela, kot
        // da je odrezana. Zdaj: svetel okvir cez kartico, kartica se rahlo poveca, brez bledenja.
        val d = resources.displayMetrics.density
        // Okvir kaze SAMO pravi fokus. Mreza svoj izbirnik narise vedno, ko ima izbrano mesto, ob izgubi fokusa mu le
        // odvzame stanje: navaden GradientDrawable stanja ne pozna, zato je okvir ostal na ploscici, ko je bil fokus ze
        // na cipu ali v meniju (dve oznaki hkrati), po razsiritvi menija pa celo med dvema ploscicama na stari legi
        // (lastnik, 18. 10. 2026). Zdaj je okvir viden samo s fokusom (ali ob pritisku na dotik), sicer je prozoren.
        // Pregled zaslonov 5. 11. 2026: barva okvirja iz teme (os_mint), ne trdo kodirana; polnilo je ista barva pri 13 %.
        val mint = osBarva(R.color.os_mint)
        fun okvir() = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 14 * d
            setColor((mint and 0x00FFFFFF) or 0x22000000)
            setStroke((3 * d).toInt(), mint)
        }
        mreza.selector = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), okvir())
            addState(intArrayOf(android.R.attr.state_pressed), okvir())
            addState(intArrayOf(), android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        }
        mreza.setDrawSelectorOnTop(true)
        mreza.isVerticalFadingEdgeEnabled = false
        mreza.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            private var prejsnji: View? = null
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, i: Int, id: Long) {
                prejsnji?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(100)?.start()
                // Izbira se premakne tudi brez fokusa (osvezitev seznama, druga skupina): povecana je samo ploscica s fokusom.
                if (mreza.isFocused) v?.animate()?.scaleX(1.05f)?.scaleY(1.05f)?.setDuration(100)?.start()
                prejsnji = v
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {
                prejsnji?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(100)?.start()
                prejsnji = null
            }
        }
        mreza.setOnFocusChangeListener { _, ima ->
            if (!ima) mreza.selectedView?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(100)?.start()
            else mreza.selectedView?.animate()?.scaleX(1.05f)?.scaleY(1.05f)?.setDuration(100)?.start()
        }
        // Vrsta skupin in daljinec: skupina sledi fokusu samo, ko se uporabnik premika LEVO in
        // DESNO po vrsti. Ce pride v vrsto od spodaj (iz programov) ali od iskanja, fokus pristane
        // na izbrani skupini in seznam ostane, kakrsen je - sicer bi ze en pritisk Gor sredi
        // brskanja zamenjal skupino pod prstom.
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { stari, novi ->
            if (novi == null || novi.parent !== skupineVrsta) return@addOnGlobalFocusChangeListener
            val poVrsti = stari != null && stari.parent === skupineVrsta
            if (poVrsti) {
                (novi.tag as? String)?.let { izberiSkupino(it, novi) }
            } else {
                val izbrana = (0 until skupineVrsta.childCount).map { skupineVrsta.getChildAt(it) }
                    .firstOrNull { it.isActivated }
                if (izbrana != null && izbrana !== novi) izbrana.post { izbrana.requestFocus() }
            }
        }
        mreza.setOnItemClickListener { _, v, i, _ -> vidni.getOrNull(i)?.let { zazeni(it, v) } }
        // Dolg pritisk OK: na domaci zaslon ali z njega, program z racunalnika pa se da tudi zapreti.
        mreza.setOnItemLongClickListener { _, _, i, _ ->
            vidni.getOrNull(i)?.let { moznosti(it) }
            true
        }
        pripraviIskanje()
        // Ob vstopu mora biti viden seznam, ne tipkovnica: ta se odpre sele, ko uporabnik izbere
        // iskalno polje in pritisne OK. (Mreza je ob vstopu se prazna, zato fokus pristane na
        // iskalnem polju - brez tega bi televizor takoj odprl tipkovnico cez pol zaslona.)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
    }

    /** Tablica se zasuka brez novega zaslona (configChanges): mrezo in orodja prilagodimo sami. */
    override fun onConfigurationChanged(nova: android.content.res.Configuration) {
        super.onConfigurationChanged(nova)
        prilagodiSirini()
    }

    /**
     * Stolpci po sirini zaslona, ne po usmerjenosti: kartica naj bo siroka vsaj 120 dp, da ime ne
     * razpade sredi besede. Televizor in lezeca tablica imata 6 stolpcev, pokoncna tablica 5,
     * telefon pokonci 3 (prej 4 in imena kot "AdGuar d"). Na ozkem zaslonu je iskanje cez vso
     * sirino, skupine pa v svoji vrsti pod njim - prej jih je iskanje potisnilo z zaslona.
     */
    private fun prilagodiSirini() {
        val c = resources.configuration
        val gostota = resources.displayMetrics.density
        val sirina = c.screenWidthDp - 2 * resources.getDimension(R.dimen.os_rob) / gostota
        mreza.numColumns = ((sirina + RAZMIK_DP) / (KARTICA_DP + RAZMIK_DP)).toInt().coerceIn(3, 6)
        val ozko = c.screenWidthDp < 600
        fun dp(v: Int) = (v * gostota).toInt()
        findViewById<LinearLayout>(R.id.orodja).orientation =
            if (ozko) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        iskanje.layoutParams = LinearLayout.LayoutParams(if (ozko) -1 else dp(240), -2)
        skupineDrsnik.layoutParams = LinearLayout.LayoutParams(if (ozko) -1 else 0, -2, if (ozko) 0f else 1f).apply {
            if (ozko) topMargin = dp(10) else marginStart = dp(14)
        }
        // Preverba TV 4. 11. 2026: naslov ob gumbih glave sme v dve vrstici tudi na sirokem zaslonu (prej odrezan »Vse, ...«).
        naslov.maxLines = 2
    }

    /**
     * Pregled zaslonov 5. 11. 2026: odstranjena (ali na novo namescena) aplikacija televizorja je ostala v mrezi, dokler
     * zaslon ni bil znova odprt. Kot domaci zaslon (PokrajinaActivity): prijava v onStart, odjava v onStop.
     */
    private val obSpremembiPaketov: () -> Unit = {
        android.os.Handler(android.os.Looper.getMainLooper()).post { if (!isFinishing && !isDestroyed) naloziKrajevne() }
    }

    override fun onStart() {
        super.onStart()
        Ozadje.uporabi(this, findViewById(R.id.koren))
        Aplikacije.obSpremembiPaketov.add(obSpremembiPaketov)
        link.dodaj(this)
        if (zVirom(AppVir.RACUNALNIK)) izShrambe()
        naloziKrajevne()
        if (zVirom(AppVir.RACUNALNIK)) nalozi()
    }

    override fun onDestroy() {
        pretvorbe.shutdownNow()
        super.onDestroy()
    }

    override fun onStop() {
        Aplikacije.obSpremembiPaketov.remove(obSpremembiPaketov)
        link.odstrani(this)
        // Na potrditev dostopa ne cakamo v ozadju; ob vrnitvi (onStart -> nalozi) se seznam zahteva znova.
        napravaDostopa?.let { nalozene.remove(it) }
        dostop.ustavi()
        napravaDostopa = null
        super.onStop()
    }

    private val glavnaDostop = android.os.Handler(android.os.Looper.getMainLooper())

    /** Naprava, katere potrditev dostopa cakamo (ena naenkrat); zahtevo njenega seznama ponavljamo. */
    private var napravaDostopa: String? = null
    private val dostop: DostopNaprave by lazy {
        DostopNaprave(glavnaDostop) {
            val id = napravaDostopa
            val r = if (id == null || isFinishing) null else link.naprave.firstOrNull { it.id == id }
            if (r != null && r.id !in nalagam) naloziStran(r) else if (r == null) { dostop.ustavi(); napravaDostopa = null }
        }
    }

    /** Aplikacije televizorja in spletne aplikacije: na tej napravi, zato takoj. */
    private fun naloziKrajevne() {
        // Zadnji znani seznam z diska takoj (brez ikon); svez seznam in ikone pridejo iz ozadja, seznam se
        // zamenja samo, ce se razlikuje. Prej je glavna nit ob vsakem odprtju brala vse aplikacije z ikonami.
        val zadnji = if (zVirom(AppVir.TV)) Aplikacije.zadnjiZnani(this) else null
        prikaziKrajevne(zadnji.orEmpty())
        if (zVirom(AppVir.TV)) Aplikacije.osveziVOzadju(this, zadnji) { svez ->
            if (!isFinishing && !isDestroyed) prikaziKrajevne(svez)
        }
    }

    private val osveziIkone = Runnable { if (!isFinishing && !isDestroyed) prilagojevalnik.notifyDataSetChanged() }

    private fun prikaziKrajevne(tv: List<Aplikacije.Vnos>) {
        val novi = ArrayList<SafeerApp>()
        if (zVirom(AppVir.TV)) {
            novi.addAll(SafeerAppi.naTelevizorju(this, tv, brezIkon = true))
            // Spletne aplikacije ustvarjene na TV sodijo pod televizor (brez ločene naprave). Vir ostane SPLET: zagon
            // (Brskalnik.spletnaAplikacija), priljubljene in »Odstrani« so za spletne drugacni (pregled 30. 10. 2026:
            // z virom TV se spletna aplikacija ob kliku ni odprla, ker nima namere paketa).
            novi.addAll(SafeerAppi.spletne(this))
        }
        // Aplikacije televizorja se prikažejo takoj, oddaljene naprave se nalagajo v ozadju
        prerisi { krajevni = novi }
    }

    private fun nalozi() {
        val naprave = napraveSProgrami(this)
        if (naprave.isEmpty()) {
            // Na zaslonu vseh aplikacij naprava ni nujna: brez nje so tu ostale.
            if (nacin != AppVir.RACUNALNIK.kljuc || oddaljeni.isNotEmpty()) return
            znacka.visibility = View.GONE
            pokaziOrodja(false)
            pokaziSporocilo(getString(
                if (!link.povezan) R.string.os_programi_ni_povezave else R.string.os_programi_ni_racunalnika))
            return
        }
        racunalnik = naprave.firstOrNull { it.zmoznosti.contains("apps") } ?: naprave.first()
        // Ime naprave sledi Linku tudi za ze nalozene naprave: po preimenovanju (cast.devices) cipi takoj
        // kazejo novo ime, ne sele po ponovnem zagonu aplikacije.
        var preimenovano = false
        var vrniIzShrambe = false
        for (r in naprave) {
            val ime = r.ime.ifBlank { r.id }
            if (imenaNaprav[r.id] != ime) { preimenovano = imenaNaprav.containsKey(r.id); imenaNaprav[r.id] = ime }
            if (r.id in nalagam || r.id in nalozene) continue
            if (!r.zmoznosti.contains("apps")) androidNaprave.add(r.id)
            // Seznam je svez (domaci zaslon ga je pravkar pripravil ali smo ga pravkar pokazali):
            // ne vprasamo naprave se enkrat - brez dvojnega nalaganja.
            if (jeSvez(shramba[r.id]?.cas)) {
                nalozene.add(r.id)
                // Naprava se je vrnila po kratki prekinitvi Linka: njeni programi so bili umaknjeni iz mreze, svez
                // seznam pa se imamo - vrnemo ga takoj, brez novega vprasanja napravi.
                if (oddaljeni.none { it.racunalnik == r.id } && shramba[r.id]?.aplikacije?.isNotEmpty() == true) vrniIzShrambe = true
                continue
            }
            if (programi.isEmpty()) pokaziSporocilo(getString(R.string.os_programi_nalagam))
            naloziStran(r)
        }
        if (nacin == AppVir.RACUNALNIK.kljuc) {
            znacka.text = if (imenaNaprav.size == 1) imenaNaprav.values.first()
                else getString(R.string.os_programi_naprav, imenaNaprav.size)
            znacka.visibility = View.VISIBLE
        }
        if (vrniIzShrambe) prerisi { izShrambe() }
        if (preimenovano) narisiSkupine()
    }

    /**
     * Seznam naprave (cel, tudi ce pride po kosih) gre v mrezo naenkrat. Prenos sam je v
     * [prenesi], da ga lahko domaci zaslon opravi ze v ozadju, preden uporabnik zaslon odpre.
     */
    private fun naloziStran(r: LinkOdjemalec.Naprava) {
        nalagam.add(r.id)
        prenesi(this, r) { s, napaka ->
            nalagam.remove(r.id)
            // Preverba TV 28. 10. 2026: brez zapisa ni bilo mogoce lociti »naprava ni odgovorila« od »prazen seznam«.
            android.util.Log.i("SafeerAplikacije", "apps.list ${r.id.take(14)}: " + when {
                s == null -> "napaka ${napaka.orEmpty().take(80)}"
                s.dostop != null -> "dostop ${s.dostop}"
                !s.omogoceno -> "izklopljeno"
                else -> "predmetov ${s.predmeti.size}"
            })
            if (isFinishing) return@prenesi
            nalozene.add(r.id)
            if (s?.dostop == null && napravaDostopa == r.id) { dostop.ustavi(); napravaDostopa = null }
            when {
                s != null && s.dostop != null -> {
                    // Uporabnik je sam odprl programe racunalnika: racunalnik caka na potrditev dostopa (ali ga je
                    // zavrnil). Med cakanjem prosimo znova - ko na racunalniku pritisne Dovoli, se programi pokazejo sami.
                    shramba.remove(r.id)
                    cakajoce.remove(r.id)
                    val ime = r.ime.ifBlank { r.id }
                    if (s.dostop == ProsnjaDostopa.Stanje.CAKA && (napravaDostopa == null || napravaDostopa == r.id)) {
                        napravaDostopa = r.id
                        val preostalo = dostop.cakaj()
                        if (preostalo != null) {
                            koncajSSporocilom(DostopNaprave.besediloCakanja(this, ime, preostalo))
                            return@prenesi
                        }
                    } else if (napravaDostopa == r.id) dostop.ustavi()
                    if (napravaDostopa == r.id) napravaDostopa = null
                    if (oddaljeni.any { it.racunalnik == r.id }) prerisi { oddaljeni = oddaljeni.filter { it.racunalnik != r.id } }
                    imenaNaprav.remove(r.id)
                    koncajSSporocilom(DostopNaprave.besedilo(this, s.dostop, ime, R.string.os_programi_izklopljeno))
                    if (nalagam.isEmpty()) izprazniCakajoce()
                }
                s == null -> {
                    // Napaka ene naprave ne sme prekriti ostalih.
                    if (oddaljeni.none { it.racunalnik == r.id }) {
                        imenaNaprav.remove(r.id)
                        koncajSSporocilom(getString(R.string.os_programi_napaka, napaka.orEmpty()))
                    }
                    if (nalagam.isEmpty()) izprazniCakajoce()
                }
                !s.omogoceno -> {
                    shramba.remove(r.id)
                    cakajoce.remove(r.id)
                    if (oddaljeni.any { it.racunalnik == r.id }) prerisi { oddaljeni = oddaljeni.filter { it.racunalnik != r.id } }
                    imenaNaprav.remove(r.id)
                    koncajSSporocilom(getString(R.string.os_programi_izklopljeno, r.ime.ifBlank { r.id }))
                    if (nalagam.isEmpty()) izprazniCakajoce()
                }
                else -> {
                    nalagam.add(r.id)   // dokler ikone niso dekodirane, seznam se ni prisel (mreza ne narise praznega)
                    vOzadju(r.id, s) { p ->
                        nalagam.remove(r.id)
                        ikonePng.putAll(p.ikone)
                        objavi(r.id, p.aplikacije)
                        if (programi.isEmpty() && nalagam.isEmpty()) pokaziSporocilo(getString(R.string.os_programi_prazno))
                    }
                }
            }
        }
    }

    /** Surov seznam naprave v aplikacije za mrezo; ikone dekodiramo tu, enkrat. */
    /** Seznam naprave in njene ikone (base64) - brez stanja aktivnosti, zato lahko tece v ozadju ([pretvorbe]). */
    private class Pretvorjeno(val aplikacije: List<SafeerApp>, val ikone: Map<String, String>)

    /**
     * Lastnik 28. 10. 2026 (dnevnik TV 08:51): dekodiranje ikon (do sto programov racunalnika, base64 -> slika) je teklo na
     * glavni niti - zaslon Aplikacije je stal s »Sprasujem racunalnik ...«, GC je sproscal 40-50 MB na sekundo. Zdaj v ozadju.
     */
    private val pretvorbe = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "safeer-aplikacije-ikone").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }

    private fun vOzadju(naprava: String, s: Surovo, nato: (Pretvorjeno) -> Unit) {
        try {
            pretvorbe.execute {
                val zacetek = android.os.SystemClock.uptimeMillis()
                val izid = try { pretvori(naprava, s) } catch (e: Throwable) {
                    android.util.Log.w("SafeerAplikacije", "pretvorba ${naprava.take(14)}: ${e.javaClass.simpleName} ${e.message?.take(120)}")
                    Pretvorjeno(emptyList(), emptyMap())
                }
                android.util.Log.i("SafeerAplikacije", "naprava ${naprava.take(14)}: predmetov=${s.predmeti.size}, " +
                    "programov=${izid.aplikacije.size}, ikon=${izid.ikone.size}, pretvorba ${android.os.SystemClock.uptimeMillis() - zacetek} ms")
                runOnUiThread { if (!isFinishing && !isDestroyed) nato(izid) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { }
    }

    private fun pretvori(naprava: String, s: Surovo): Pretvorjeno {
        val ikone = HashMap<String, String>()
        val novi = ArrayList<SafeerApp>()
        val videni = HashSet<String>()
        for (o in s.predmeti) {
            val id = o.optString("id"); if (id.isBlank()) continue
            val kljuc = "racunalnik:$naprava:$id"
            if (!videni.add(kljuc)) continue
            // Racunalnik: icon_png (base64); Android: icon (data URL, WebP).
            val png = o.optString("icon_png").ifBlank { o.optString("icon").substringAfter("base64,", "") }
            if (png.isNotBlank()) ikone[kljuc] = png
            val skupina = OsPravila.skupinaZaPrikaz(o.optString("group").ifBlank { if (s.android) skupinaPaketa(id) else DRUGO }, id, false)
            novi.add(SafeerApp(kljuc, o.optString("name").ifBlank { id }, o.optString("comment"),
                skupina, ikona(png), AppVir.RACUNALNIK, id, naprava))
        }
        return Pretvorjeno(novi, ikone)
    }

    /**
     * Cel seznam ene naprave gre v mrezo naenkrat. Prej je vsak kos (18 programov) mrezo na novo
     * razvrstil in na novo narisal skupine - zaslon se je nekaj sekund premikal pod uporabnikom
     * (21. 9. 2026). Enak seznam, kot ga ze kazemo (iz shrambe), mreze sploh ne premakne.
     */
    private fun objavi(naprava: String, seznam: List<SafeerApp>) {
        val predpona = "racunalnik:$naprava:"
        shramba[naprava] = Shranjeno(imenaNaprav[naprava].orEmpty(), naprava in androidNaprave,
            ArrayList(seznam), ikonePng.filterKeys { it.startsWith(predpona) }, zdaj())
        val prej = oddaljeni.filter { it.racunalnik == naprava }
        if (enako(prej, seznam)) { if (nalagam.isEmpty()) izprazniCakajoce(); return }
        cakajoce[naprava] = seznam
        if (nalagam.isEmpty()) izprazniCakajoce()
        else { mreza.removeCallbacks(izprazni); mreza.postDelayed(izprazni, CAKAJ_DRUGE_MS) }
    }

    /**
     * Seznami naprav, ki so ze prisli, medtem ko se druge se nalagajo. Vsaka naprava je mrezo
     * razvrstila na novo (racunalnik, nato tablica, nato telefon) - zaslon je poskocil enkrat za
     * vsako napravo. Zdaj gredo vse v mrezo z enim izrisom; najdlje [CAKAJ_DRUGE_MS] za pocasno.
     */
    private val cakajoce = LinkedHashMap<String, List<SafeerApp>>()
    private val izprazni = Runnable { izprazniCakajoce() }
    /** Aplikacije televizorja so nalozene, a se niso narisane (cakajo na naprave). */
    private var zadrzano = false

    private fun izprazniCakajoce() {
        mreza.removeCallbacks(izprazni)
        if ((cakajoce.isEmpty() && !zadrzano) || isFinishing) return
        zadrzano = false
        val prispele = LinkedHashMap(cakajoce)
        cakajoce.clear()
        prerisi { oddaljeni = oddaljeni.filter { it.racunalnik !in prispele.keys } + prispele.values.flatten() }
    }

    private fun enako(a: List<SafeerApp>, b: List<SafeerApp>): Boolean {
        if (a.size != b.size) return false
        val po = a.associateBy { it.kljuc }
        return b.all { n -> po[n.kljuc]?.let { it.ime == n.ime && it.skupina == n.skupina && it.opis == n.opis } == true }
    }

    /**
     * Sprememba seznama med gledanjem: izbira ostane na isti aplikaciji in fokus na istem cipu -
     * nic ne skoci pod prstom. Pred prvim premikom pa se fokus postavi na prvo aplikacijo.
     */
    private fun prerisi(spremeni: () -> Unit) {
        val bilPrazen = vidni.isEmpty()
        val izbran = if (mreza.hasFocus()) vidni.getOrNull(mreza.selectedItemPosition)?.kljuc else null
        val fokus = currentFocus
        val vrsta = fokus?.parent?.takeIf { it === skupineVrsta || it === viriVrsta } as? ViewGroup
        spremeni()
        narisiSkupine()
        osveziSeznam()
        when {
            izbran != null -> vidni.indexOfFirst { it.kljuc == izbran }.takeIf { it >= 0 }?.let { mreza.setSelection(it) }
            vrsta != null -> vrsta.post {
                // Fokus je ostal na istem cipu (zamenjava na mestu): tam naj tudi ostane - nic ne skoci pod prstom.
                if (!vrsta.hasFocus()) (0 until vrsta.childCount).map { vrsta.getChildAt(it) }.firstOrNull { it.isActivated }?.requestFocus()
            }
            bilPrazen && programi.isNotEmpty() && !premaknil -> { mreza.requestFocus(); mreza.setSelection(0) }
        }
    }

    /** Zadnji seznami naprav, ki so zdaj v Linku: mreza je ob odprtju takoj cela. */
    private fun izShrambe() {
        val naprave = napraveSProgrami(this).map { it.id }.toSet()
        for ((id, sur) in HashMap(surovi)) {
            surovi.remove(id)
            if (id !in naprave || (shramba[id]?.cas ?: -1L) >= sur.cas) continue
            vOzadju(id, sur) { p ->
                if ((shramba[id]?.cas ?: -1L) >= sur.cas) return@vOzadju
                shramba[id] = Shranjeno(sur.ime, sur.android, p.aplikacije, p.ikone, sur.cas)
                if (oddaljeni.none { it.racunalnik == id }) prerisi { izShrambe() }
            }
        }
        val iz = ArrayList<SafeerApp>()
        for ((id, s) in shramba) {
            if (id !in naprave || oddaljeni.any { it.racunalnik == id }) continue
            imenaNaprav[id] = s.ime.ifBlank { id }
            if (s.android) androidNaprave.add(id)
            ikonePng.putAll(s.ikone)
            iz.addAll(s.aplikacije)
        }
        if (iz.isNotEmpty()) oddaljeni = oddaljeni + iz
    }

    /** Napaka sredi nalaganja: ce smo kaj ze pokazali, pustimo to in samo povemo, kaj je slo narobe. */
    private fun koncajSSporocilom(b: String) {
        // Na zaslonu vseh aplikacij so ostale se tu; napaka racunalnika jih ne sme prekriti.
        if (nacin == AppVir.RACUNALNIK.kljuc || programi.isEmpty()) pokaziSporocilo(b)
    }

    // ------------------------------------------------------------------ skupine, viri in iskanje

    /** Skupine v vrstnem redu, kot jih uporabnik pricakuje; kar racunalnik doda novega, pade v "drugo". */
    private val vrstniRedSkupin = SafeerAppi.SKUPINE

    private fun imeSkupine(kljuc: String): String = when (kljuc) {
        "igre" -> getString(R.string.os_skupina_igre)
        "pisarna" -> getString(R.string.os_skupina_pisarna)
        "splet" -> getString(R.string.os_skupina_splet)
        "predstavnost" -> getString(R.string.os_skupina_predstavnost)
        "programiranje" -> getString(R.string.os_skupina_programiranje)
        "ucenje" -> getString(R.string.os_skupina_ucenje)
        "orodja" -> getString(R.string.os_skupina_orodja)
        else -> getString(R.string.os_skupina_drugo)
    }

    private fun imeVira(v: AppVir?): String = when (v) {
        null -> getString(R.string.os_vir_vse)
        AppVir.TV -> getString(R.string.os_vir_tv)
        AppVir.SPLET -> getString(R.string.os_vir_splet)
        AppVir.RACUNALNIK -> getString(R.string.os_vir_racunalnik)
    }

    /** Kljuci priljubljenih z racunalnika (zvezdica); preberemo jih enkrat na izris, ne za vsako kartico. */
    private var priljubljeni: Set<String> = emptySet()

    private fun jePriljubljena(p: SafeerApp): Boolean =
        if (p.vir == AppVir.TV) Priljubljene.je(this, p.cilj) else p.kljuc in priljubljeni

    private fun poViru(): List<SafeerApp> {
        val poVir = izbraniVir?.let { v -> programi.filter { it.vir == v || (v == AppVir.TV && it.vir == AppVir.SPLET) } } ?: programi
        return izbranaNaprava?.let { n -> poVir.filter { it.racunalnik == n } } ?: poVir
    }

    /**
     * Gumbi skupin. Pokazemo samo tiste, ki res kaj vsebujejo - prazna skupina bi obljubljala
     * programe, ki jih ni. Ob vsaki je stevilo, da se takoj vidi, kje je kaj.
     */
    private fun narisiSkupine() {
        narisiVire()
        val seznam = poViru()
        val stevila = LinkedHashMap<String, Int>()
        for (kljuc in vrstniRedSkupin) {
            val n = seznam.count { it.skupina == kljuc }
            if (n > 0) stevila[kljuc] = n
        }
        // Ena sama skupina ni razvrstitev: takrat gumbov ne kazemo, ker ne povedo nicesar.
        val kaziSkupine = stevila.size > 1
        pokaziOrodja(programi.isNotEmpty())
        skupineDrsnik.visibility = if (kaziSkupine) View.VISIBLE else View.GONE
        if (!kaziSkupine) { izbranaSkupina = ""; return }
        if (izbranaSkupina.isNotEmpty() && !stevila.containsKey(izbranaSkupina)) izbranaSkupina = ""
        val cipi = ArrayList<View>()
        cipi.add(gumbSkupine("", getString(R.string.os_skupina_vse), seznam.size))
        for ((kljuc, n) in stevila) cipi.add(gumbSkupine(kljuc, imeSkupine(kljuc), n))
        zamenjajCipe(skupineVrsta, cipi)
    }

    /**
     * Viri na zaslonu vseh aplikacij: Televizor je privzet in vedno prvi (brez "Vse" in brez ločenega "Splet",
     * saj so spletne aplikacije dodane k televizorju). Oddaljene naprave se prikažejo ob televizorju, ko so na voljo.
     */
    private fun narisiVire() {
        if (nacin == AppVir.RACUNALNIK.kljuc) { narisiNaprave(); return }
        if (nacin != "vse") return
        val izbire = ArrayList<Pair<AppVir?, String?>>()
        // Televizor je vedno prvi in privzet
        izbire.add(AppVir.TV to null)
        for (id in imenaNaprav.keys) if (oddaljeni.any { it.racunalnik == id }) izbire.add(AppVir.RACUNALNIK to id)
        val vrsta = findViewById<LinearLayout>(R.id.naprave)
        val drsnik = findViewById<View>(R.id.napraveDrsnik)
        viriVrsta = vrsta
        val cipi = ArrayList<View>()
        // Izbrana naprava je za hip izginila: njen cip ostane (0 programov), dokler se ne vrne ali ne potece rok.
        if ((izbraniVir to izbranaNaprava) in izbire) izbraneNiOd = 0L
        else if (izbraniVir == AppVir.RACUNALNIK && pocakajIzbrano()) izbire.add(AppVir.RACUNALNIK to izbranaNaprava)
        else { izbraniVir = AppVir.TV; izbranaNaprava = null; izbraneNiOd = 0L }
        drsnik.visibility = View.VISIBLE
        for ((v, id) in izbire) {
            val n = when {
                id != null -> oddaljeni.count { it.racunalnik == id }
                v == AppVir.TV -> krajevni.size
                else -> programi.count { it.vir == v }
            }
            val ime = if (id != null) imenaNaprav[id].orEmpty() else imeVira(v)
            val g = gumb(getString(R.string.os_skupina_s_stevilom, ime, n), v == izbraniVir && id == izbranaNaprava)
            g.tag = "vir:" + (v?.kljuc ?: "") + ":" + (id ?: "")
            g.setOnClickListener {
                if (izbraniVir == v && izbranaNaprava == id) return@setOnClickListener
                izbraniVir = v
                izbranaNaprava = id
                izbranaSkupina = ""
                narisiSkupine()
                osveziSeznam()
                obdrziFokusNaCipu()
            }
            // Nov cip (zamenjava na mestu) se nima mer: takrat ga na zaslon pomakne drsnik sam po postavitvi.
            g.setOnFocusChangeListener { _, ima -> if (ima && g.width > 0) (drsnik as HorizontalScrollView).requestChildRectangleOnScreen(g, android.graphics.Rect(0, 0, g.width, g.height), false) }
            cipi.add(g)
        }
        zamenjajCipe(vrsta, cipi)
    }

    /**
     * Naprave na zaslonu Programi (Vse, racunalnik, tablica ...) - v glavi, desno, kadar je naprav vec.
     * Naprava se zamenja z OK, ker zamenja celo mrezo.
     */
    private fun narisiNaprave() {
        var prisotne = imenaNaprav.keys.filter { id -> oddaljeni.any { it.racunalnik == id } }
        val vrsta = findViewById<LinearLayout>(R.id.naprave)
        val drsnik = findViewById<View>(R.id.napraveDrsnik)
        viriVrsta = vrsta
        val cipi = ArrayList<View>()
        // Izbrana naprava je za hip izginila: njen cip ostane (0 programov), dokler se ne vrne ali ne potece rok.
        val izbrana = izbranaNaprava
        if (izbrana == null || izbrana in prisotne) izbraneNiOd = 0L
        else if (pocakajIzbrano()) prisotne = prisotne + izbrana
        else { izbranaNaprava = null; izbraneNiOd = 0L }
        if (prisotne.size < 2 && izbranaNaprava == null) {
            // Pregled zaslonov 5. 11. 2026: fokus na cipu, ki izgine, prestavi na mrezo (ne pade na nakljucen pogled).
            if (vrsta.findFocus() != null) mreza.requestFocus()
            drsnik.visibility = View.GONE; vrsta.removeAllViews(); return
        }
        znacka.visibility = View.GONE
        drsnik.visibility = View.VISIBLE
        for (id in listOf<String?>(null) + prisotne) {
            val n = if (id == null) oddaljeni.size else oddaljeni.count { it.racunalnik == id }
            val ime = if (id == null) getString(R.string.os_vir_vse) else imenaNaprav[id].orEmpty()
            val g = gumb(getString(R.string.os_skupina_s_stevilom, ime, n), id == izbranaNaprava)
            g.tag = "naprava:" + (id ?: "")
            g.setOnClickListener {
                if (izbranaNaprava == id) return@setOnClickListener
                izbranaNaprava = id
                izbranaSkupina = ""
                narisiSkupine()
                osveziSeznam()
                obdrziFokusNaCipu()
            }
            // Nov cip (zamenjava na mestu) se nima mer: takrat ga na zaslon pomakne drsnik sam po postavitvi.
            g.setOnFocusChangeListener { _, ima -> if (ima && g.width > 0) (drsnik as HorizontalScrollView).requestChildRectangleOnScreen(g, android.graphics.Rect(0, 0, g.width, g.height), false) }
            cipi.add(g)
        }
        zamenjajCipe(vrsta, cipi)
    }

    /**
     * Nove cipe postavi v vrsto, ne da bi fokus izgubil tla. Prej je vrsta najprej odstranila vse cipe: cip s fokusom
     * je izginil, Android je fokus dal prvemu pogledu na zaslonu - meniju na levi -, meni se je razsiril in mreza je
     * skocila vstran, cez hip pa je fokus odsel nazaj na cip in meni se je skrcil (ob vsaki osvezitvi seznama po Safeer
     * Linku; lastnik, 18. 10. 2026). Zdaj fokus najprej preide na novi cip z isto oznako (ali na izbranega), sele nato
     * stari cipi odidejo.
     */
    private fun zamenjajCipe(vrsta: LinearLayout, novi: List<View>) {
        val stari = (0 until vrsta.childCount).map { vrsta.getChildAt(it) }
        val fokus = vrsta.focusedChild
        novi.forEach { vrsta.addView(it) }
        if (fokus != null) (novi.firstOrNull { it.tag != null && it.tag == fokus.tag }
            ?: novi.firstOrNull { it.isActivated } ?: novi.firstOrNull())?.requestFocus()
        stari.forEach { vrsta.removeView(it) }
    }

    private fun gumb(besedilo: String, aktiven: Boolean): TextView {
        val t = TextView(this)
        t.text = besedilo
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        t.setTextColor(getColorStateList(R.color.os_skupina_besedilo))
        t.setBackgroundResource(R.drawable.os_skupina)
        t.gravity = Gravity.CENTER
        val vodoravno = (16 * resources.displayMetrics.density).toInt()
        val navpicno = (9 * resources.displayMetrics.density).toInt()
        t.setPadding(vodoravno, navpicno, vodoravno, navpicno)
        t.isFocusable = true
        t.isActivated = aktiven
        // Gumb (cip) je vedno v eni vrstici: v glavi ga je stisnjen naslov prej prelomil in odrezal (preverba TV 4. 11. 2026).
        t.maxLines = 1
        val mere = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT)
        mere.marginEnd = (8 * resources.displayMetrics.density).toInt()
        t.layoutParams = mere
        return t
    }

    /**
     * Po izbiri vira ali naprave ostane fokus na izbranem cipu. Vrsta se ravnokar na novo izrise in
     * fokus je sicer skocil na prvo ploscico - ze naslednji OK je odprl aplikacijo, ki je uporabnik
     * ni izbral (21. 9. 2026: brskalnik). Zato fokus postavimo sele, ko je nova vrsta na zaslonu.
     */
    private fun obdrziFokusNaCipu() {
        val r = viriVrsta ?: return
        r.post { (0 until r.childCount).map { r.getChildAt(it) }.firstOrNull { it.isActivated }?.requestFocus() }
    }

    /** Uporabnik je ze pritisnil tipko: nalaganje mu ne sme vec premikati fokusa in izbire. */
    private var premaknil = false

    override fun dispatchKeyEvent(dogodek: KeyEvent): Boolean {
        if (dogodek.action == KeyEvent.ACTION_DOWN) premaknil = true
        return super.dispatchKeyEvent(dogodek)
    }

    private fun gumbSkupine(kljuc: String, ime: String, koliko: Int): View {
        val t = gumb(getString(R.string.os_skupina_s_stevilom, ime, koliko), kljuc == izbranaSkupina)
        t.setOnClickListener { izberiSkupino(kljuc, t) }
        t.tag = kljuc
        // Skupina, ki ima fokus, mora ostati vidna, tudi ko jih je vec, kot gre na zaslon.
        t.setOnFocusChangeListener { _, ima ->
            if (ima) skupineDrsnik.post { if (t.width > 0) skupineDrsnik.requestChildRectangleOnScreen(t,
                android.graphics.Rect(0, 0, t.width, t.height), false) }
        }
        return t
    }

    /** Skupina, ki jo uporabnik gleda: oznaci gumb in prerise seznam programov. */
    private fun izberiSkupino(kljuc: String, gumb: View) {
        if (izbranaSkupina == kljuc) return
        izbranaSkupina = kljuc
        for (i in 0 until skupineVrsta.childCount) {
            skupineVrsta.getChildAt(i).isActivated = skupineVrsta.getChildAt(i) === gumb
        }
        osveziSeznam()
    }

    private fun pripraviIskanje() {
        iskanje.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: Editable?) { osveziSeznam() }
        })
        iskanje.setOnEditorActionListener { _, _, _ ->
            skrijTipkovnico()
            if (vidni.isNotEmpty()) {
                mreza.requestFocus()
                mreza.setSelection(0)
            }
            true
        }
        // Daljinec: OK na iskalnem polju odpre tipkovnico televizorja, Dol ali Iskanje skrije tipkovnico in gre na seznam.
        iskanje.setOnKeyListener { _, koda, dogodek ->
            if (dogodek.action == KeyEvent.ACTION_DOWN) {
                when (koda) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        odpriTipkovnico(); true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_SEARCH -> {
                        skrijTipkovnico()
                        if (vidni.isNotEmpty()) {
                            mreza.requestFocus()
                            mreza.setSelection(0)
                            true
                        } else false
                    }
                    else -> false
                }
            } else false
        }
        iskanje.setOnClickListener { odpriTipkovnico() }
        // Fokus sam po sebi tipkovnice ne odpre; odpre jo sele OK (ali klik).
        iskanje.showSoftInputOnFocus = false
    }

    private fun skrijTipkovnico() {
        val upravitelj = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        upravitelj.hideSoftInputFromWindow(iskanje.windowToken, 0)
    }

    private fun odpriTipkovnico() {
        iskanje.requestFocus()
        val upravitelj = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        upravitelj.showSoftInput(iskanje, Tipkovnica.NAMIG)
    }

    private fun pokaziOrodja(vidno: Boolean) {
        findViewById<View>(R.id.orodja).visibility = if (vidno) View.VISIBLE else View.GONE
    }

    /**
     * Iskanje po imenu. Sumnike poenostavimo, da "citalnik" najde "Čitalnik" - na daljincu je
     * sumnik delo, ki ga uporabniku ni treba opraviti.
     */
    private fun poenostavi(besedilo: String): String {
        val sb = StringBuilder(besedilo.length)
        for (z in besedilo.lowercase(Locale.getDefault())) {
            sb.append(when (z) {
                'č', 'ć' -> 'c'
                'š' -> 's'
                'ž' -> 'z'
                'đ' -> 'd'
                else -> z
            })
        }
        return sb.toString()
    }

    private fun osveziSeznam() {
        priljubljeni = SafeerAppi.priljubljeni(this).map { it.kljuc }.toSet()
        val iskano = poenostavi(iskanje.text?.toString().orEmpty().trim())
        vidni = najboljsi(poViru().filter { p ->
            (izbranaSkupina.isEmpty() || p.skupina == izbranaSkupina) &&
                (iskano.isEmpty() || poenostavi(p.ime).contains(iskano) || poenostavi(p.opis).contains(iskano))
        })
        prilagojevalnik.notifyDataSetChanged()
        when {
            vidni.isNotEmpty() -> skrijSporocilo()
            programi.isEmpty() -> { }               // sporocilo o nalaganju ali napaki ostane
            iskano.isNotEmpty() -> pokaziSporocilo(getString(R.string.os_programi_ni_zadetka, iskanje.text.toString().trim()))
            izbraneNiOd != 0L && izbranaNaprava != null ->
                pokaziSporocilo(getString(R.string.os_programi_cakam_napravo, imenaNaprav[izbranaNaprava].orEmpty()))
            else -> pokaziSporocilo(getString(R.string.os_programi_prazno))
        }
    }

    /**
     * Ista aplikacija na vec napravah v Linku je ena kartica (lastnik, 21. 9. 2026: najhitrejsi in
     * najmocnejsi ima prednost). Aplikacija te naprave ostane vedno (brez omrezja, na tem zaslonu);
     * med napravami ima prednost racunalnik pred telefonom in tablico, med enakimi tista, ki je
     * hitreje odgovorila. Ko uporabnik izbere napravo v vrsti zgoraj, vidi vse njene aplikacije.
     */
    private fun najboljsi(s: List<SafeerApp>): List<SafeerApp> {
        if (izbranaNaprava != null) return s
        val tu = s.filter { it.racunalnik.isEmpty() }.map { poenostavi(it.ime) }.toSet()
        val izbrane = s.filter { it.racunalnik.isNotEmpty() && poenostavi(it.ime) !in tu }
            .groupBy { poenostavi(it.ime) }
            .mapValues { (_, g) -> g.sortedWith(compareBy({ if (it.racunalnik in androidNaprave) 1 else 0 },
                { odziv[it.racunalnik] ?: Long.MAX_VALUE })).first() }
        return s.filter { it.racunalnik.isEmpty() || izbrane[poenostavi(it.ime)] === it }
    }

    /** Ikona programa: PNG v base64 iz odgovora, oblikovan enako kot ikone spletnih aplikacij. */
    private fun ikona(base64: String): android.graphics.drawable.Drawable? {
        if (base64.isBlank()) return null
        return try {
            val bajti = Base64.decode(base64, Base64.DEFAULT)
            val slika = VarnaSlika.izBajtov(bajti) ?: return null
            SpletneAplikacije.ikonaIzSlike(this, slika)
        } catch (_: Throwable) { null }
    }

    // ------------------------------------------------------------------ zagon in moznosti

    /** Dolg pritisk: na domaci zaslon ali z njega; program z racunalnika se da tudi zapreti. */
    /**
     * Dolg pritisk: med priljubljene ali iz njih - takoj, brez okna in brez obvestila. Zvezdica na
     * kartici in kratek utrip povesta dovolj; siv zaslon z oknom za eno samo moznost je bil odvec.
     * Samo program z racunalnika ima se drugo moznost (zapri), zato tam ostane izbira.
     */
    private fun moznosti(p: SafeerApp) {
        val na = SafeerAppi.jePriljubljena(this, p)
        val preklopi = {
            val png = ikonePng[p.kljuc]?.let { try { Base64.decode(it, Base64.DEFAULT) } catch (_: Throwable) { null } }
            SafeerAppi.preklopi(this, p, png)
            priljubljeni = SafeerAppi.priljubljeni(this).map { it.kljuc }.toSet()
            prilagojevalnik.notifyDataSetChanged()
            mreza.selectedView?.let { v ->
                v.animate().scaleX(1.15f).scaleY(1.15f).setDuration(110).withEndAction {
                    v.animate().scaleX(1.05f).scaleY(1.05f).setDuration(140).start()
                }.start()
            }
            Unit
        }
        val dejanja = ArrayList<Pair<String, () -> Unit>>()
        if (p.vir != AppVir.SPLET) dejanja.add(getString(if (na) R.string.os_priljubljen_odstrani else R.string.os_priljubljen_dodaj) to preklopi)
        if (p.vir == AppVir.TV && p.cilj.isNotBlank() && p.cilj != packageName) {
            val info = try { packageManager.getApplicationInfo(p.cilj, 0) } catch (_: Throwable) { null }
            val jeSistemska = (info?.flags?.and(android.content.pm.ApplicationInfo.FLAG_SYSTEM) ?: 0) != 0
            val jePosodobljenaSistemska = (info?.flags?.and(android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) ?: 0) != 0

            for (d in AplikacijePravila.dejanjaPaketa(jeSistemska, jePosodobljenaSistemska)) dejanja.add(when (d) {
                AplikacijePravila.DejanjeOdstranitve.ONEMOGOCI -> getString(R.string.os_aplikacije_onemogoci_app) to { odpriNastavitveAplikacije(p.cilj) }
                AplikacijePravila.DejanjeOdstranitve.ODSTRANI_POSODOBITVE -> getString(R.string.os_aplikacije_odstrani_posodobitve) to { odstraniAplikacijo(p.cilj) }
                AplikacijePravila.DejanjeOdstranitve.ODSTRANI -> getString(R.string.os_aplikacije_odstrani_app) to { odstraniAplikacijo(p.cilj) }
            })
        }
        if (p.vir == AppVir.RACUNALNIK && p.racunalnik !in androidNaprave) dejanja.add(getString(R.string.os_program_zapri) to { zapri(p) })
        // Lastnik 1. 11. 2026 (rtvslo): dolg pritisk na spletno aplikacijo v Aplikacijah ni ponudil nicesar - odstranitev
        // (tudi z domacega zaslona) kot na Domov (DomovActivity.odstraniSpletno), z vprasanjem.
        if (p.vir == AppVir.SPLET && p.cilj.isNotBlank()) dejanja.add(getString(R.string.os_spletne_odstrani) to {
            android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
                .setTitle(p.ime)
                .setMessage(getString(R.string.os_spletne_odstrani_vprasanje))
                .setPositiveButton(getString(R.string.os_spletne_odstrani)) { _, _ ->
                    SpletneAplikacije.odstrani(this, p.cilj); DomacaVrsta.osvezi(this); naloziKrajevne()
                }
                .setNegativeButton(getString(R.string.os_preklici), null)
                .let { Kontroler.pokazi(it.show()) }
        })
        if (dejanja.isEmpty()) return
        android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(p.ime)
            .setItems(dejanja.map { it.first }.toTypedArray()) { _, i -> dejanja[i].second() }
            .setNegativeButton(getString(R.string.os_preklici), null)
            .let { Kontroler.pokazi(it.show()) }
    }

    private fun odstraniAplikacijo(paket: String) {
        try {
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = android.net.Uri.parse("package:$paket")
            }
            startActivity(intent)
        } catch (e: Throwable) {
            Toast.makeText(this, e.message.orEmpty(), Toast.LENGTH_SHORT).show()
        }
    }

    private fun odpriNastavitveAplikacije(paket: String) {
        try {
            val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.parse("package:$paket")
            }
            startActivity(intent)
        } catch (e: Throwable) {
            Toast.makeText(this, e.message.orEmpty(), Toast.LENGTH_SHORT).show()
        }
    }

    private fun zapri(p: SafeerApp) {
        link.ukaz(p.racunalnik, "apps.close", JSONObject().put("app", p.cilj), 10_000,
            LinkOdjemalec.Odgovor { izid, napaka ->
                if (isFinishing) return@Odgovor
                val ok = izid?.optBoolean("ok") == true
                val sporocilo = when {
                    ok -> getString(R.string.os_program_zaprt, p.ime)
                    izid?.optString("code") == "ne_tece" -> getString(R.string.os_program_ne_tece, p.ime)
                    else -> izid?.optString("message").orEmpty().ifBlank { napaka.orEmpty() }
                }
                if (sporocilo.isNotBlank()) Toast.makeText(this, sporocilo, Toast.LENGTH_LONG).show()
            })
    }

    private fun zazeni(p: SafeerApp, izvor: android.view.View? = null) {
        when (p.vir) {
            AppVir.TV -> p.namera?.let {
                odpriVarno(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), p.ime, izPloscice(izvor))
            }
            AppVir.SPLET -> {
                Nadaljuj.zapisi(this, Nadaljuj.Vnos(vrsta = Nadaljuj.SPLETNA, ime = p.ime, url = p.cilj))
                odpriVarno(Brskalnik.spletnaAplikacija(this, p.cilj, p.ime), p.ime)
            }
            AppVir.RACUNALNIK -> zazeniProgram(p)
        }
    }

    /** Odpiranje, ki ne utihne: ce ne gre, povemo zakaj in ponudimo ponovni poskus. */
    private fun odpriVarno(namera: Intent, ime: String, moznosti: android.os.Bundle? = null) {
        try {
            startActivity(namera, moznosti)
        } catch (e: Throwable) {
            val razlog = when (e) {
                is android.content.ActivityNotFoundException -> getString(R.string.os_odpri_ni_aplikacije)
                is SecurityException -> getString(R.string.os_odpri_ni_dovoljenja)
                else -> e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            }
            android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
                .setTitle(ime)
                .setMessage(getString(R.string.os_odpri_napaka, razlog))
                .setPositiveButton(getString(R.string.os_poskusi_znova)) { _, _ -> odpriVarno(namera, ime) }
                .setNegativeButton(getString(R.string.os_preklici), null)
                .let { Kontroler.pokazi(it.show()) }
        }
    }

    /**
     * Zagon programa. Program se odpre na racunalniku; kadar racunalnik deli svoj zaslon, takoj
     * preklopimo nanj, da uporabnik to, kar je odprl, vidi in upravlja tu.
     */
    private fun zazeniProgram(p: SafeerApp) {
        val r = link.naprave.firstOrNull { it.id == p.racunalnik } ?: racunalnik ?: return
        if (OzjiKrog.zavrni(this, r.id, r.ime)) return          // ni_ozji_krog: tista naprava ne dobi ukaza
        if (r.id in androidNaprave) { zazeniNaNapravi(p, r); return }
        val zaslon = link.naprave.any { it.id == r.id && it.zmoznosti.contains("desktop") }
        link.ukaz(r.id, "apps.launch", JSONObject().put("app", p.cilj), 10_000, LinkOdjemalec.Odgovor { izid, napaka ->
            if (isFinishing) return@Odgovor
            if (izid?.optBoolean("ok") != true) {
                // Zavrnitev zaradi dostopa te naprave: kje se potrdi ali dovoli (enkratno dejanje, brez ponavljanja).
                val stanje = DostopNaprave.stanje(izid)
                val besedilo = if (stanje != null && stanje != ProsnjaDostopa.Stanje.IZKLOPLJENO)
                    DostopNaprave.besedilo(this, stanje, r.ime.ifBlank { r.id }, R.string.os_programi_izklopljeno)
                else getString(R.string.os_programi_napaka, izid?.optString("message").orEmpty().ifBlank { napaka })
                Toast.makeText(this, besedilo, Toast.LENGTH_LONG).show()
                return@Odgovor
            }
            val vnos = Nadaljuj.Vnos(vrsta = Nadaljuj.PROGRAM, ime = p.ime,
                racunalnik = r.id, program = p.cilj, igra = p.skupina == "igre")
            Nadaljuj.zapisi(this, vnos)
            ikonePng[p.kljuc]?.let { png ->
                try { Nadaljuj.shraniIkono(this, vnos, Base64.decode(png, Base64.DEFAULT)) } catch (_: Throwable) { }
            }
            if (zaslon) {
                Toast.makeText(this, getString(R.string.os_programi_odpiram, p.ime), Toast.LENGTH_SHORT).show()
                startActivity(Intent(this, ZaslonActivity::class.java)
                    .putExtra(DatotekeActivity.EXTRA_RACUNALNIK, r.id)
                    .putExtra(ZaslonActivity.EXTRA_ZASLON, "apps")
                    .putExtra(ZaslonActivity.EXTRA_PROGRAM, p.cilj)
                    .putExtra(ZaslonActivity.EXTRA_IGRA, p.skupina == "igre"))
            } else {
                Toast.makeText(this, getString(R.string.os_programi_zagnan, p.ime,
                    r.ime.ifBlank { r.id }), Toast.LENGTH_LONG).show()
            }
        })
    }

    /** Aplikacija na tablici, telefonu ali drugem televizorju: odpre se na tisti napravi. */
    private fun zazeniNaNapravi(p: SafeerApp, r: LinkOdjemalec.Naprava) {
        val parametri = JSONObject().put("app", p.cilj)
        // Aplikacija z druge naprave ni samo "zazeni tam": uporabnik jo zeli gledati in upravljati
        // tukaj - v vse smeri in za vse naprave enako, kot ze deluje zaslon racunalnika (Povezani
        // zasloni). Gostitelj zato po uporabnikovi potrditvi MediaProjection deli svoj zaslon nazaj
        // na TO napravo, karkoli ze je (televizor, tablica, telefon); dotik na sliki gre nazaj
        // h gostitelju kot pravi dotik (Safeer Vnos, ce ga ima gostitelj vklopljenega).
        parametri.put("stream", true)
        link.ukaz(r.id, "apps.launch", parametri, 15_000, LinkOdjemalec.Odgovor { izid, napaka ->
            if (isFinishing) return@Odgovor
            if (izid?.optBoolean("ok") != true) {
                Toast.makeText(this, getString(R.string.os_programi_napaka,
                    izid?.optString("message").orEmpty().ifBlank { napaka }), Toast.LENGTH_LONG).show()
                return@Odgovor
            }
            Nadaljuj.zapisi(this, Nadaljuj.Vnos(vrsta = Nadaljuj.PROGRAM, ime = p.ime, racunalnik = r.id, program = p.cilj))
            Toast.makeText(this, getString(R.string.os_programi_zagnan_naprava, p.ime, r.ime.ifBlank { r.id }), Toast.LENGTH_LONG).show()
        })
    }

    /**
     * Nazaj najprej pocisti iskanje, skupino in vir: uporabnik, ki je iskal, si najbrz zeli nazaj
     * cel seznam, ne ven z zaslona. Drugi Nazaj zapre zaslon kot obicajno.
     */
    override fun onBackPressed() {
        if (iskanje.text?.isNotEmpty() == true || izbranaSkupina.isNotEmpty() || izbraniVir != AppVir.TV || izbranaNaprava != null) {
            iskanje.setText("")
            izbranaSkupina = ""
            izbraniVir = AppVir.TV
            izbranaNaprava = null
            narisiSkupine()
            osveziSeznam()
            if (vidni.isNotEmpty()) { mreza.requestFocus(); mreza.setSelection(0) }
            return
        }
        super.onBackPressed()
    }

    /** Plosek: X odpre iskanje, da uporabniku ni treba loviti polja s palico. */
    override fun plosekDejanje(koda: Int): Boolean {
        if (koda == KeyEvent.KEYCODE_BUTTON_X && iskanje.visibility == View.VISIBLE) {
            odpriTipkovnico(); return true
        }
        return false
    }

    private fun pokaziSporocilo(b: String) { sporocilo.text = b; sporocilo.visibility = View.VISIBLE }
    private fun skrijSporocilo() { sporocilo.visibility = View.GONE }

    // ------------------------------------------------------------------ Link

    override fun naNaprave(naprave: List<LinkOdjemalec.Naprava>) {
        // Nova naprava v Linku (npr. tablica se je prizgala): dodamo njene aplikacije. Naprava, ki je
        // odsla, gre s seznama - njenih aplikacij se ne da odpreti. (Prazen seznam = Link se ravno
        // povezuje; takrat ne brisemo nicesar.)
        if (!zVirom(AppVir.RACUNALNIK)) return
        if (naprave.isNotEmpty()) {
            val zdaj = napraveSProgrami(this).map { it.id }.toSet()
            nalozene.retainAll(zdaj)
            if (oddaljeni.any { it.racunalnik !in zdaj }) prerisi { oddaljeni = oddaljeni.filter { it.racunalnik in zdaj } }
        }
        nalozi()
    }

    override fun naStanje(povezan: Boolean, sporocilo: String) { }
    override fun naNaslov(url: String, naslov: String, od: String) { }
    override fun naBesedilo(besedilo: String, od: String) { }
    override fun naZavrnitev() { }

    private inner class Prilagojevalnik : BaseAdapter() {
        override fun getCount(): Int = vidni.size
        override fun getItem(i: Int): Any = vidni[i]
        override fun getItemId(i: Int): Long = i.toLong()
        override fun getView(i: Int, star: View?, roditelj: ViewGroup): View {
            val v = star ?: LayoutInflater.from(this@AplikacijeHostaActivity)
                .inflate(R.layout.os_kartica_program, roditelj, false)
            val p = vidni[i]
            // Reciklirana kartica ne sme ostati povecana od prejsnje izbire: povecana je samo izbrana s fokusom.
            v.animate().cancel()
            val povecava = if (mreza.isFocused && i == mreza.selectedItemPosition) 1.05f else 1f
            v.scaleX = povecava; v.scaleY = povecava
            val ikona = v.findViewById<ImageView>(R.id.ikona)
            val risba = p.ikona ?: if (p.vir == AppVir.TV) Aplikacije.ikonaIzPomnilnika(p.cilj) else null
            if (risba != null) ikona.setImageDrawable(risba)
            else {
                ikona.setImageResource(if (p.vir == AppVir.RACUNALNIK) R.drawable.os_ikona_racunalnik else R.drawable.os_ikona_mreza)
                // Aplikacija televizorja brez ikone v pomnilniku: ikono naloziti v ozadju, mrezo osveziti z zamikom (en izris za vec ikon).
                val namera = p.namera
                if (p.vir == AppVir.TV && namera != null) Aplikacije.ikonaLeno(this@AplikacijeHostaActivity,
                    Aplikacije.Vnos(p.cilj, p.ime, null, namera)) {
                    mreza.removeCallbacks(osveziIkone); mreza.postDelayed(osveziIkone, 120)
                }
            }
            // Zvezdica pove, da je na domacem zaslonu; z dveh metrov je vidna takoj.
            v.findViewById<TextView>(R.id.ime).text =
                if (p.vir != AppVir.SPLET && jePriljubljena(p)) "★ " + p.ime else p.ime
            // Preverba TV 5. 11. 2026 (N11): kartica mreze brez opisa - bralnik zaslona je dobil samo »LinearLayout«.
            v.contentDescription = p.ime
            return v
        }
    }

    companion object {
        /** Koliko casa izbrana naprava sme manjkati v Linku, preden se izbira vrne na »Vse«. */
        const val POCAKAJ_NAPRAVO_MS = 20_000L
        private const val KARTICA_DP = 120f
        private const val RAZMIK_DP = 12f
        /** Kaj zaslon kaze: "vse", "tv", "splet" ali "racunalnik" (privzeto). */
        const val EXTRA_VIR = "vir"
        /** Oznaka skupine za program, ki svoje kategorije nima (ista beseda kot v core/link_programi.py). */
        private const val DRUGO = "drugo"
        /** Koliko najdlje pocakamo pocasnejso napravo, preden mrezo izrisemo brez nje. */
        private const val CAKAJ_DRUGE_MS = 2000L
        /** Koliko programov (z ikonami) prosimo naenkrat; en kos mora ostati krepko pod 256 kB. */
        private const val STRAN = 18

        /**
         * Naprave, katerih programe ali aplikacije lahko pokazemo: racunalnik, ki programe deli (zmoznost
         * "apps"), in naprave z daljincem ("remote" - Android, isti ukaz `apps.list`). Brez te naprave
         * same in brez drugih procesov na njej (isti naslov IP: brskalnik na tem televizorju) - te
         * aplikacije so ze med aplikacijami televizorja.
         */
        fun napraveSProgrami(ctx: android.content.Context): List<LinkOdjemalec.Naprava> {
            val link = LinkUpravitelj.pridobi(ctx)
            val jaz = Identiteta.id(ctx)
            val mojNaslov = try { si.safeer.tv.cast.PridruzitevSredisca.krajevniNaslov() } catch (_: Throwable) { null }
            // Sredisce vsakemu odjemalcu na svoji napravi pripise 127.0.0.1: kadar sredisce tece tu, so to
            // nasi procesi (brskalnik na tem televizorju) - njegove aplikacije so ze med aplikacijami televizorja.
            val loopback = setOf("127.0.0.1", "::1", "localhost")
            // Samo ozji krog zaupanja (lastnik, 17. 10. 2026, kot na racunalniku): naprave zunaj kroga te naprave za
            // ogled programov ne vidimo in je ne vprasamo za seznam.
            return OzjiKrog.samoKrog(ctx, link.naprave.filter {
                it.id != jaz && (it.zmoznosti.contains("apps") || it.zmoznosti.contains("remote")) &&
                    (mojNaslov == null || it.naslov.isBlank() || it.naslov != mojNaslov) &&
                    !(link.odjemalec.srediceJeTu && it.naslov in loopback) && !link.jeTaNaprava(it)
            })
        }

        /** Seznam naprave, kot pride po Linku - ikone se niso dekodirane (to je delo zaslona). */
        class Surovo(val ime: String, val android: Boolean, val predmeti: List<JSONObject>, val omogoceno: Boolean,
                     val cas: Long = zdaj(), val dostop: ProsnjaDostopa.Stanje? = null)

        /** Koliko casa je seznam naprave svez: v tem casu ga ne vprasamo znova (2 min). */
        private const val SVEZE_MS = 120_000L
        private fun zdaj() = android.os.SystemClock.elapsedRealtime()
        private fun jeSvez(cas: Long?) = cas != null && zdaj() - cas < SVEZE_MS

        /**
         * Cel seznam naprave. Ikone so slike in racunalnik jih ima lahko sto: celoten odgovor bi
         * presegel omejitev sporocila v Linku (256 kB) in bi tiho padel skozi. Zato prosimo za
         * [STRAN] programov naenkrat; Android vrne cel seznam naenkrat (ikone so majhne, 48 px WebP).
         * [konec] dobi seznam ali, ob napaki, null in razlog.
         */
        fun prenesi(ctx: android.content.Context, r: LinkOdjemalec.Naprava, vOzadju: Boolean = false,
                    konec: (Surovo?, String?) -> Unit) {
            val link = LinkUpravitelj.pridobi(ctx)
            val android = !r.zmoznosti.contains("apps")
            val zbrano = ArrayList<JSONObject>()
            val ime = r.ime.ifBlank { r.id }
            val zacetek = zdaj()
            fun stran(od: Int) {
                val zahteva = JSONObject().put("offset", od).put("limit", STRAN).put("icons", true)
                // Predpomnjenje v ozadju (domaci zaslon): uporabnik ni nic zahteval - racunalnik zato ne odpre
                // obvestila »prosi za dostop« (lastnik, 15. 10. 2026; core/link_dostop.py, v_ozadju).
                if (vOzadju) zahteva.put(ProsnjaDostopa.V_OZADJU, true)
                link.ukaz(r.id, "apps.list", zahteva, 25_000, LinkOdjemalec.Odgovor { izid, napaka ->
                    // Zavrnitev zaradi dostopa te naprave (potrditev na racunalniku, zavrnjeno ...): zaslon pove, kaj storiti.
                    val dostop = DostopNaprave.stanje(izid)
                    if (dostop != null && dostop != ProsnjaDostopa.Stanje.IZKLOPLJENO) {
                        konec(Surovo(ime, android, emptyList(), false, dostop = dostop), null)
                        return@Odgovor
                    }
                    if (izid == null || !izid.optBoolean("ok")) {
                        konec(null, izid?.optString("message").orEmpty().ifBlank { napaka.orEmpty() })
                        return@Odgovor
                    }
                    if (od == 0) odziv[r.id] = zdaj() - zacetek
                    val podatki = izid.optJSONObject("data") ?: JSONObject()
                    if (!podatki.optBoolean("enabled", false)) { konec(Surovo(ime, android, emptyList(), false), null); return@Odgovor }
                    val polje = podatki.optJSONArray("items")
                    if (polje != null) for (i in 0 until polje.length()) polje.optJSONObject(i)?.let { zbrano.add(it) }
                    val skupaj = podatki.optInt("total", zbrano.size)
                    val prejeto = polje?.length() ?: 0
                    if (zbrano.size < skupaj && prejeto > 0) { stran(od + prejeto); return@Odgovor }
                    konec(Surovo(ime, android, zbrano, true), null)
                })
            }
            stran(0)
        }

        /** Koliko ms je naprava potrebovala za prvi odgovor na apps.list (hitrejsa ima prednost). */
        private val odziv = java.util.concurrent.ConcurrentHashMap<String, Long>()

        /** Seznami, ki jih je domaci zaslon prenesel v ozadju (se brez ikon v spominu kot slike). */
        private val surovi = HashMap<String, Surovo>()
        private val prenasam = HashSet<String>()
        /** Naprave, ki niso odgovorile: ne sprasujemo jih znova vsak trenutek. */
        private val neuspeli = HashMap<String, Long>()
        private const val HKRATI = 2

        /**
         * Domaci zaslon (in tablica) pripravi sezname naprav, preden uporabnik odpre Vse aplikacije:
         * zaslon je ob kliku takoj poln, brez praznega čakanja. Kar je ze pripravljeno, ne prenasamo znova.
         */
        fun predhodno(ctx: android.content.Context) {
            val c = ctx.applicationContext
            spremljajSpomin(c)
            // Najvec dve napravi naenkrat: pri petih ali vec bi hub hkrati nosil vse sezname z ikonami.
            for (r in napraveSProgrami(c)) {
                if (prenasam.size >= HKRATI) break
                if (r.id in prenasam || jeSvez(surovi[r.id]?.cas) || jeSvez(shramba[r.id]?.cas) || jeSvez(neuspeli[r.id])) continue
                prenasam.add(r.id)
                prenesi(c, r, vOzadju = true) { s, _ ->
                    prenasam.remove(r.id)
                    if (s != null && s.omogoceno) surovi[r.id] = s else neuspeli[r.id] = zdaj()
                    predhodno(c)
                }
            }
        }

        /** Zadnji cel seznam vsake naprave, dokler tece proces (nekaj MB ikon). */
        private class Shranjeno(val ime: String, val android: Boolean, val aplikacije: List<SafeerApp>,
                                val ikone: Map<String, String>, val cas: Long)
        private val shramba = HashMap<String, Shranjeno>()
        private var spominSpremljam = false

        /** Ko sistemu zmanjkuje spomina, shrambo spustimo - seznam se takrat nalozi znova. */
        private fun spremljajSpomin(ctx: android.content.Context) {
            if (spominSpremljam) return
            spominSpremljam = true
            ctx.registerComponentCallbacks(object : android.content.ComponentCallbacks2 {
                // Ravni RUNNING_* in onLowMemory so opuscene v API 35; Android 9-13 jih se posilja.
                @Suppress("DEPRECATION")
                override fun onTrimMemory(raven: Int) {
                    if (raven == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                        raven == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                        raven >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE) { shramba.clear(); surovi.clear() }
                }
                override fun onConfigurationChanged(c: android.content.res.Configuration) { }
                @Suppress("OVERRIDE_DEPRECATION")
                override fun onLowMemory() { shramba.clear(); surovi.clear() }
            })
        }

        /** Groba skupina aplikacije z Androida po imenu paketa (tuja naprava kategorije ne poslje). */
        fun skupinaPaketa(paket: String): String {
            val p = paket.lowercase(Locale.ROOT)
            return when {
                listOf("game", "igra", "games").any { it in p } -> "igre"
                listOf("youtube", "spotify", "music", "video", "player", "photo", "gallery",
                    "camera", "rtvslo", "hbo", "disney", "twitch", "radio", "netflix").any { it in p } -> "predstavnost"
                listOf("browser", "chrome", "firefox", "safeer", "mail", "gmail", "whatsapp", "viber", "messenger",
                    "telegram", "facebook", "instagram", "maps").any { it in p } -> "splet"
                listOf("docs", "sheets", "slides", "office", "word", "excel", "pdf", "calendar", "notes", "keep")
                    .any { it in p } -> "pisarna"
                listOf("settings", "files", "calculator", "clock", "manager", "launcher").any { it in p } -> "orodja"
                else -> DRUGO
            }
        }
    }
}
