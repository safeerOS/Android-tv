package si.safeer.tv.cast

import android.content.Context
import android.util.Log
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Vklop in izklop Safeer Huba na televizorju.
 *
 * Hub ne tece kar sam od sebe. Stece, ko ga uporabnik v Safeer Linku prizge, in tece,
 * dokler ga ne ugasne ali dokler brskalnik ne konca. Zeljo si zapomnimo: kdor je Hub
 * enkrat prizgal, pricakuje, da bo televizor naslednjic spet dosegljiv, ne da bi moral
 * karkoli nastavljati.
 *
 * Zakaj Hub na televizorju ne ugasne, ko uporabnik zapre zaslon Safeer Linka, na telefonu
 * pa bo: televizor je zaslon, ki naj bo dosegljiv, medtem ko uporabnik gleda - ce bi Hub
 * ugasnil, bi telefon izgubil daljinca ravno takrat, ko ga potrebuje. Telefon pa je v roki
 * in ga nima smisla obremenjevati, ko brskalnik ni odprt.
 */
object HubKrmilnik {

    private const val TAG = "SafeerHubKrmilnik"
    const val PREFS = "safeer_cast_prefs"
    const val KLJUC_VKLOPLJEN = "hub_vklopljen"

    @Volatile
    private var streznik: HubStreznik? = null

    /** Spletni odjemalec (naprava brez Safeerja): goli HTTP na svojih vratih, samo domace omrezje. */
    @Volatile
    private var spletniStreznik: HubStreznik? = null

    @Volatile
    var usmerjevalnik: HubUsmerjevalnik? = null
        private set
    /** Kdaj je hub zacel teci (0 = ne tece); pospravljanje kroga caka vsaj uro po zagonu. */
    @Volatile private var zacetekHuba = 0L
    private const val KLJUC_POSPRAVLJENO = "krog_pospravljeno"

    /** Stran Safeer Linka (ce je odprta) izve za nove ali potrjene prijave. */
    @Volatile
    var naSpremembePrijav: (() -> Unit)? = null

    /**
     * Zaslon (MainActivity) pokaze kodo za seznanitev tudi takrat, ko stran Linka ni odprta -
     * naprava, ki se povezuje, kodo potrebuje TAKOJ, uporabnik pa je morda sredi filma.
     */
    @Volatile
    var naPrijavoZaZaslon: (() -> Unit)? = null

    /** Storitev v ozadju osvezi obvestilo s kodo (telefon, ko brskalnik ni v ospredju). */
    @Volatile
    var naPrijavoZaObvestilo: (() -> Unit)? = null

    /** Obramba je zaprla vir (naslov, trajanje, razlog, ime naprave, ce jo sredisce pozna): storitev pokaze obvestilo. */
    @Volatile
    var naZaporo: ((vir: String, trajanjeMs: Long, razlog: String, ime: String) -> Unit)? = null

    /** Obramba je zaznala napad (vec zaprtih virov ali vztrajen vir). */
    @Volatile
    var naNapad: ((viri: List<String>) -> Unit)? = null

    /**
     * Varovalka je zaprla povezovanje s kodo (trajanje, razlog »kode« ali »zacetki«, viri z imeni naprav, ce jih
     * sredisce pozna): storitev pokaze obvestilo.
     */
    @Volatile
    var naZaporoKode: ((trajanjeMs: Long, razlog: String, viri: List<String>) -> Unit)? = null

    /**
     * Obrambni mehanizem obeh sredisc (TLS in spletnega): steje sovrazne dogodke po viru in vir zapre. Zivi dlje kot
     * streznik - zapora velja tudi po ponovnem zagonu sredisca v istem procesu.
     */
    val obramba = HubObramba(
        obZapori = { vir, trajanjeMs, razlog ->
            val sestava = try { HubObramba.opis(obrambaSestava(vir)) } catch (_: Throwable) { "" }
            Log.w(TAG, "obramba: vir $vir zaprt za ${trajanjeMs / 1000} s (${sestava.ifEmpty { razlog }})")
            val ime = try { usmerjevalnik?.imePoNaslovu(vir).orEmpty() } catch (_: Throwable) { "" }
            try { naZaporo?.invoke(vir, trajanjeMs, razlog, ime) } catch (e: Throwable) { SafeerLog.napaka("Krmilnik", "naZaporo", e) }
        },
        obNapadu = { viri ->
            Log.w(TAG, "obramba: napad, zaprti viri: ${viri.joinToString()}")
            try { naNapad?.invoke(viri) } catch (e: Throwable) { SafeerLog.napaka("Krmilnik", "naNapad", e) }
        },
        // Vir na polovici praga: samo v dnevnik (ce je to uporabnikova naprava, se tu vidi, kaj pocne).
        obOpozorilu = { vir, vsota, sestava ->
            Log.i(TAG, "obramba: $vir na $vsota od ${HubObramba.PRAG} (${HubObramba.opis(sestava)})")
        }
    ).also { o ->
        // Zaupan je vir, ki ima pri enem od sredisc odprto povezavo - dokler je povezan.
        o.zaupan = { vir -> streznik?.imaPovezavoZ(vir) == true || spletniStreznik?.imaPovezavoZ(vir) == true }
    }

    private fun obrambaSestava(vir: String): Map<String, Int> =
        obramba.stanje().zaprti.firstOrNull { it.vir == vir }?.sestava ?: emptyMap()

    /** Uporabnik je ustavljeno napravo sprostil sam (gumb na obvestilu). */
    fun sprostiVir(vir: String): Boolean {
        val sproscen = obramba.sprosti(vir)
        Log.i(TAG, "obramba: vir $vir ${if (sproscen) "sproscen (uporabnik)" else "ni bil zaprt"}")
        return sproscen
    }

    /** Uporabnik je povezovanje s kodo odprl sam (gumb na obvestilu). false = sredisce ne tece ali ni bilo zaprto. */
    fun odpriPovezovanjeSKodo(): Boolean {
        val v = usmerjevalnik?.varovalka ?: return false
        if (!v.zaprto()) return false
        v.odpri()
        Log.i(TAG, "varovalka: povezovanje s kodo odprto (uporabnik)")
        return true
    }

    @Volatile
    var tokovi: HubTokovi? = null
        private set

    /** Prijava nove naprave, ki jo je sporocil hub na DRUGI napravi (pair.code): koda se pokaze tudi tu. */
    private class Oddaljena(val prijava: HubUsmerjevalnik.CakajocaPrijava, val poteceOb: Long, val zavrni: () -> Unit)
    private val oddaljene = java.util.concurrent.ConcurrentHashMap<String, Oddaljena>()

    private fun javiPrijave() {
        try { naSpremembePrijav?.invoke() } catch (e: Throwable) { SafeerLog.napaka("Krmilnik", "naSpremembePrijav", e) }
        try { naPrijavoZaZaslon?.invoke() } catch (e: Throwable) { SafeerLog.napaka("Krmilnik", "naPrijavoZaZaslon", e) }
        try { naPrijavoZaObvestilo?.invoke() } catch (e: Throwable) { SafeerLog.napaka("Krmilnik", "naPrijavoZaObvestilo", e) }
    }

    /**
     * Sporocilo s sredisca (pair.code / pair.done), ki ga dobi odjemalec Linka na tej napravi.
     * [zavrni] poslje sredisce pair.reject (uporabnik je tu pritisnil Zavrni). Vrne true, ce je bilo nase.
     */
    fun sporociloPrijave(tip: String, tovor: org.json.JSONObject?, zavrni: (String) -> Unit): Boolean {
        val pairId = tovor?.optString("pair_id").orEmpty()
        if (pairId.isBlank()) return tip == "pair.code" || tip == "pair.done"
        when (tip) {
            "pair.code" -> {
                val koda = tovor?.optString("code").orEmpty()
                if (koda.length != 6 || !koda.all { it.isDigit() }) return true
                val velja = (tovor?.optDouble("expires_in_seconds", 300.0) ?: 300.0).coerceIn(10.0, 600.0)
                oddaljene[pairId] = Oddaljena(HubUsmerjevalnik.CakajocaPrijava(pairId, tovor?.optString("name").orEmpty().take(64), koda, "", 0),
                    System.currentTimeMillis() + (velja * 1000).toLong()) { zavrni(pairId) }
            }
            "pair.done" -> if (oddaljene.remove(pairId) == null) return true
            else -> return false
        }
        javiPrijave()
        return true
    }

    /** Cakajoce prijave za zaslon: tiste na tem sredisci in tiste, ki jih je sporocilo drugo sredisce. */
    fun cakajocePrijave(): List<HubUsmerjevalnik.CakajocaPrijava> {
        val zdaj = System.currentTimeMillis()
        oddaljene.entries.removeAll { it.value.poteceOb < zdaj }
        val tu = try { usmerjevalnik?.cakajocePrijave().orEmpty() } catch (_: Throwable) { emptyList() }
        return tu + oddaljene.values.map { it.prijava }.filter { o -> tu.none { it.pairId == o.pairId } }
    }

    fun aktivniPin(): String? = try { usmerjevalnik?.aktivniPin() } catch (_: Throwable) { null }

    fun zavrniPrijavo(pairId: String): Boolean {
        if (try { usmerjevalnik?.zavrniPrijavo(pairId) == true } catch (_: Throwable) { false }) return true
        val o = oddaljene.remove(pairId) ?: return false
        try { o.zavrni() } catch (_: Throwable) { }
        javiPrijave()
        return true
    }

    fun tece(): Boolean = streznik?.teceZdaj() == true

    fun vrata(): Int = streznik?.vrata ?: 0

    /** Vrata spletnega odjemalca (0, ce ne tece). */
    fun vrataSplet(): Int = spletniStreznik?.vrata ?: 0

    /** Ali je uporabnik Hub prizgal (tudi ce trenutno ne tece, npr. pred zagonom brskalnika). */
    fun jeZazelen(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KLJUC_VKLOPLJEN, false)

    private fun zapomniZeljo(context: Context, vklopljen: Boolean) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KLJUC_VKLOPLJEN, vklopljen).apply()
        } catch (e: Throwable) {
            Log.w(TAG, "Nastavitve ni bilo mogoce zapisati: ${e.message}")
        }
    }

    /** Ob zagonu brskalnika: Hub stece samo, ce ga je uporabnik ze prej prizgal. */
    fun samodejniZagon(context: Context) {
        if (jeZazelen(context) && !tece()) zazeni(context, zapomni = false)
    }

    /**
     * Zazene Hub: streznik, usmerjevalnik in objavo v omrezju. Vrne true, ce tece.
     */
    @Synchronized
    fun zazeni(context: Context, zapomni: Boolean = true): Boolean {
        val app = context.applicationContext
        if (tece()) {
            if (zapomni) zapomniZeljo(app, true)
            return true
        }
        val lastnik = si.safeer.tv.os.Sosed.lastnikLinka(app)
        if (lastnik != null && lastnik != app.packageName) {
            // Na tej napravi Safeer Link vodi druga Safeer aplikacija: drugo sredisce bi bilo "se ena naprava".
            Log.i(TAG, "Sredisca ne zaganjam: Safeer Link te naprave vodi $lastnik.")
            return false
        }

        val u = HubUsmerjevalnik(NastavitveShramba(app), krogZaupanja = KrogNaprave.krog(app),
            // Zasebne oddaje starejsih naprav (brez seznama `allow`): samo znotraj ozjega kroga te naprave.
            ozjiKrog = { jedro, zahteva -> Dostop.sme(app, jedro, zahteva) },
            // Seznam naprav: spremembe v oknu gredo kot eno sporocilo (val prijav v podjetju).
            oknoSeznamaMs = SeznamSprememb.OKNO_MS)
        // TLS: kljuc Huba iz Android KeyStore; odtis potrdila je vpleten v seznanjanje.
        val tls = try { HubTls.streznik() } catch (e: Throwable) {
            Log.w(TAG, "TLS Huba ni bilo mogoce pripraviti: ${e.message}")
            return false
        }
        u.lastniOdtis = HubTls.lastniOdtis()
        // Viri naprave (ViriNaprave): clane ustavijo samo ti - pomnilnik po sistemu (lowMemory, prag), ob pomanjkanju
        // obvestilo v jeziku uporabnika; odjemalec dobi odgovor ni_virov z imenom te naprave.
        ViriNaprave.pomnilnikNadPragom = { pomnilnikNadPragom(app) }
        ViriNaprave.naPomanjkanje = { razlog, _, zavrnjenih -> HubStoritev.obvestiOVirih(app, razlog, zavrnjenih) }
        u.besediloBrezVirov = { app.getString(si.safeer.tv.R.string.link_viri_zaseden, imeHuba(app)) }
        u.imeTeNaprave = { imeHuba(app) }
        u.sosedJamci = { id -> KrogNaprave.imaPolnDostop(app, id) }
        u.imaDostop = { id -> KrogNaprave.imaDostop(app, id) }
        // Vnose, ki jih v krog doda ta hub (nova naprava s kodo), podpisemo s kljucem huba: sosedje v mesh
        // (racunalnik, tablica, telefoni) sprejmejo nov clan samo s podpisom. Brez tega je novo napravo
        // poznal samo hub, ki jo je sprejel, druge pa so jo zavracale (401), dokler se niso znova povezale.
        u.krog.lastniKljuc = try { HubTls.javniKljucB64() } catch (_: Throwable) { null }
        u.krog.podpisnik = { podatki -> try { HubTls.podpisi(podatki) } catch (_: Throwable) { null } }
        // Hub je prvi clan kroga zaupanja: njegov kljuc je kljuc potrdila TLS.
        try { u.vpisiLastniKljuc(lastniId(), imeHuba(app), HubTls.javniKljucB64(), platforma(app)) } catch (e: Throwable) {
            Log.w(TAG, "Kljuca huba ni bilo mogoce vpisati v krog: ${e.message}")
        }
        // Starejsi nepodpisani vnosi tega huba: podpisemo jih, da jih sosedje sprejmejo.
        try { if (u.krog.podpisiLastne()) Log.i(TAG, "Krog: podpisani starejsi vnosi tega huba") } catch (e: Throwable) {
            Log.w(TAG, "Podpis starejsih vnosov: ${e.message}")
        }
        u.naZaporoKode = { zapora ->
            val viri = zapora.viri.map { (vir, _) ->
                val ime = try { u.imePoNaslovu(vir).trim().take(40) } catch (_: Throwable) { "" }
                if (ime.isNotEmpty()) "$ime ($vir)" else vir
            }
            Log.w(TAG, "varovalka: povezovanje s kodo zaprto za ${zapora.trajanjeMs / 1000} s (${zapora.razlog}; viri: ${zapora.viri.joinToString { it.first }})")
            try { naZaporoKode?.invoke(zapora.trajanjeMs, zapora.razlog, viri) } catch (e: Throwable) { SafeerLog.napaka("Krmilnik", "naZaporoKode", e) }
        }
        u.naSpremembePrijav = {
            javiPrijave()
            try { u.razposljiKode() } catch (e: Throwable) { SafeerLog.napaka("Krmilnik", "razposljiKode", e) }
        }
        // Vsebina (zaslon, datoteke) gre mimo usmerjevalnika, po loceni zahtevi HTTP;
        // usmerjevalnik le pove ciljni napravi, kje jo dobi.
        val t = HubTokovi(
            mapaPrenosov = { mapaZaPrejete(app) },
            mapaZacasna = { File(app.cacheDir, "safeer-link").apply { mkdirs() } },
            jeVeljavenZeton = { zeton -> u.jeVeljavenZeton(zeton) },
            lastniId = { lastniId() },
            naPrejetoDatoteko = { _, _ -> Log.i(TAG, "Prejeta datoteka") }
        )
        u.tokovi = t
        t.teloBrezVirov = { u.odgovorBrezVirov() }
        // Dotik gledalca (stran /cast/screen/{id}/view) gre nazaj h gostitelju kot control.command
        // input.* - ista pot, kot bi ukaz poslala seznanjena naprava (Daljinec ga ze zna izvesti).
        t.naVnosGledalca = { posiljatelj, akcija, parametriJson ->
            u.posredujDeljenje("control.command", "gledalec", posiljatelj,
                JsonLahki.Zapis().niz("action", akcija).surovo("params", parametriJson).toString())
        }
        val s = HubStreznik(
            naZahtevo = { zahteva -> u.odgovori(zahteva) },
            preveriVstopnico = { zahteva -> u.preveriVstopnico(zahteva) },
            naPovezavo = { povezava -> povezi(u, povezava) },
            naTok = { zahteva, vhod, izhod, vticnica -> t.obdelaj(zahteva, vhod, izhod, vticnica) },
            tlsTovarna = tls,
            obramba = obramba
        )
        s.teloBrezVirov = { u.odgovorBrezVirov() }
        if (!s.zazeni()) {
            Log.w(TAG, "Huba ni bilo mogoce zagnati.")
            return false
        }
        streznik = s
        usmerjevalnik = u
        zacetekHuba = System.currentTimeMillis()
        tokovi = t
        // Link Mesh: naslov soseda si zapomnimo; ko sosed odide, ga hitro poiscemo znova.
        u.naSosedu = { id, naslov ->
            // Sosed je tu (nas je poklical ali smo ga mi): morebitni premor po neuspelih klicih zanj ne velja vec.
            HubMesh.sosedTu(id)
            if (naslov.isNotBlank()) HubMesh.zapomni(app, id, naslov)
            else glavna.post { if (tece() && HubMesh.vklopljen(app)) { meshIskanjeMs = MeshIskanjePravila.ZACETNO_MS; nacrtujIzvolitev(app, 2_000L) } }
        }
        // »Pomagaj drugim napravam v Linku pri povezavi« (link/PomocLinka): privzeto da; izklop velja takoj.
        u.pomaga = { si.safeer.tv.link.PomocLinka.vklopljena(app) }
        si.safeer.tv.link.PomocLinka.naSpremembo = { usmerjevalnik?.osveziPomoc() }
        // Televizor v pripravljenosti: njegovi programi v Linku nosijo »standby«; ob vklopu takoj nov seznam
        // (racunalnik ve, kdaj je televizor prizgan - core/zvok_na_zvocnik.py).
        u.vPripravljenosti = { si.safeer.tv.os.VklopTelevizorja.vPripravljenosti() }
        si.safeer.tv.os.VklopTelevizorja.naSpremembo = { usmerjevalnik?.osveziStanjeZaslona() }
        // Naslov za QR kodo, ki jo pokaze DRUGA naprava v Linku (televizor, tablica): brez njega bi
        // naprava, ki se pridruzuje, imela le odtis in ne bi vedela, kam naj se poveze.
        u.naslovZaQr = try { krajevniNaslov()?.let { "$it:${s.vrata}" }.orEmpty() } catch (_: Throwable) { "" }

        // Spletni odjemalec: ista logika huba, goli HTTP na svojih vratih (brskalnik na telefonu brez
        // Safeerja ne sprejme nasega samopodpisanega potrdila); samo krajevno omrezje in ozek izbor poti.
        u.beriSredstvo = { ime ->
            try { app.assets.open("link-web/$ime").bufferedReader(Charsets.UTF_8).use { it.readText() } } catch (_: Throwable) { null }
        }
        val w = HubStreznik(
            zeljenaVrata = HubUsmerjevalnik.SPLETNA_VRATA,
            naZahtevo = { zahteva -> u.odgovoriSplet(zahteva) },
            preveriVstopnico = { zahteva -> u.preveriVstopnico(zahteva) },
            naPovezavo = { povezava -> povezi(u, povezava) },
            tlsTovarna = null,
            obramba = obramba
        )
        w.teloBrezVirov = { u.odgovorBrezVirov() }
        if (w.zazeni()) { spletniStreznik = w; u.spletnaVrata = w.vrata } else Log.w(TAG, "Spletnih vrat ni bilo mogoce odpreti; spletni odjemalec ni na voljo.")

        // Televizor, ki gosti, je hkrati zaslon: sprejemnik se priklopi na lastni Hub, da ga
        // druge naprave vidijo kot "zaslon" in mu lahko posljejo stran. Brez tega je Hub
        // sredisce, na katerega ni mogoce nicesar poslati.
        poveziLastniZaslon(app, u, s.vrata)

        HubObjava.objavi(app, s.vrata, imeHuba(app), prioriteta(app), lastniId()) { uspelo ->
            if (!uspelo) {
                // Brez oglasa Hub se vedno dela; naprava, ki ga je ze videla, pozna naslov.
                Log.i(TAG, "Hub tece, oglas v omrezju pa ni uspel.")
            }
        }
        if (zapomni) zapomniZeljo(app, true)
        pozabiIzvoljeni(app)
        Log.i(TAG, "Safeer Hub tece na ${naslov()} (prioriteta ${prioriteta(app)})")
        // Izvolitev: ce v hisi ze gosti boljsi clan kroga, se mu umaknemo. Poteka v ozadju, hub
        // medtem tece - naprave, ki so pripete nanj, ob umiku najdejo izvoljenega prek mDNS.
        meshIskanjeMs = MeshIskanjePravila.ZACETNO_MS
        meshSosedjePrej = emptySet()
        nacrtujIzvolitev(app, PRVA_IZVOLITEV_MS)
        return true
    }

    // ------------------------------------------------------------------ izvolitev huba

    const val KLJUC_PRIORITETA = "hub_prioriteta"
    const val KLJUC_IZVOLJENI_URL = "izvoljeni_hub_url"
    const val KLJUC_IZVOLJENI_ODTIS = "izvoljeni_hub_fp"
    const val KLJUC_IZVOLJENI_ID = "izvoljeni_hub_id"
    private const val PRVA_IZVOLITEV_MS = 1_500L
    private const val PONOVNA_IZVOLITEV_MS = 90_000L
    /** Link Mesh: kako pogosto iscemo nove sosede. */
    /** Revizija 8. 11. 2026 (#2): presledek iskanja sosedov mesh (MeshIskanjePravila); ob zagonu huba zacetni. */
    @Volatile private var meshIskanjeMs = MeshIskanjePravila.ZACETNO_MS
    @Volatile private var meshSosedjePrej: Set<String> = emptySet()

    private val glavna by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private var izvolitevNacrtovana: Runnable? = null

    /** Platforma te naprave v krogu zaupanja: tablica ali TV (isti Gradle projekt, razlicna okusa). */
    fun platforma(context: Context): String = when {
        context.packageName.endsWith(".phone") -> "phone"
        context.packageName.endsWith(".tablet") -> "tablet"
        else -> "tv"
    }

    /** Prioriteta pri izvolitvi: uporabnikova (nastavitev hub_prioriteta) ali privzeta po platformi. */
    fun prioriteta(context: Context): Int {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KLJUC_PRIORITETA, 0)
        return if (p > 0) p else IzvolitevHuba.privzetaPrioriteta(platforma(context))
    }

    /** Razlicica te aplikacije (versionName) ali prazno. */
    fun razlicica(context: Context): String =
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() } catch (_: Throwable) { "" }

    /**
     * Protocol v1: model naprave v tovoru cast.register (protocol, platform, kind, version, priority).
     * [vrsta] pove, kaj ta odjemalec je: "screen" (zaslon, ki lahko gosti hub), "os" (Safeer OS),
     * "handheld", "computer". Prioriteto poslje le, kdor lahko gosti hub (drugi 0 = izpusceno).
     */
    fun poljaV1(context: Context, vrsta: String, tovor: org.json.JSONObject, prioriteta: Int = 0): org.json.JSONObject {
        tovor.put("protocol", HubUsmerjevalnik.PROTOKOL_V1)
            .put("platform", platforma(context))
            .put("kind", vrsta)
        razlicica(context).takeIf { it.isNotBlank() }?.let { tovor.put("version", it) }
        if (prioriteta > 0) tovor.put("priority", prioriteta)
        return tovor
    }

    /** Hub, ki smo se mu umaknili (naslov, odtis, id), ali null, ce gostimo sami oz. nismo v Linku. */
    fun izvoljeniHub(context: Context): HubDiscovery.NajdeniHub? {
        // Link Mesh: izvoljenega huba ni vec - vsaka naprava gosti svojega, odjemalci gredo na lastnega.
        if (HubMesh.vklopljen(context)) return null
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val naslov = p.getString(KLJUC_IZVOLJENI_URL, "") ?: ""
        val id = p.getString(KLJUC_IZVOLJENI_ID, "") ?: ""
        if (naslov.isBlank() || id.isBlank()) return null
        return HubDiscovery.NajdeniHub(naslov, p.getString(KLJUC_IZVOLJENI_ODTIS, "") ?: "", id, 0, "")
    }

    /**
     * Kljuc izvoljenega huba za pripenjanje, ali null. Ko preklop (HubDiscovery) pripne drug odtis, kljuc starega
     * huba ne velja vec; vloga odjemalca (izvoljeniHub) ostane, da naprava ob izpadu spet gosti sama.
     */
    fun kljucIzvoljenega(context: Context): String? {
        val hub = izvoljeniHub(context) ?: return null
        val pripeti = HubTls.pripetiOdtis(context)
        if (hub.odtis.isNotBlank() && pripeti != null && !hub.odtis.equals(pripeti, ignoreCase = true)) return null
        return KrogNaprave.kljucHuba(context, hub.id)
    }

    private fun pozabiIzvoljeni(app: Context) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KLJUC_IZVOLJENI_URL).remove(KLJUC_IZVOLJENI_ODTIS).remove(KLJUC_IZVOLJENI_ID).apply()
    }

    private fun nacrtujIzvolitev(app: Context, cez: Long) {
        izvolitevNacrtovana?.let { glavna.removeCallbacks(it) }
        val r = Runnable { izvolitevNacrtovana = null; if (tece()) izvolitev(app) }
        izvolitevNacrtovana = r
        glavna.postDelayed(r, cez)
    }

    /**
     * Pogleda, kdo v hisi gosti, in se umakne boljsemu clanu kroga (IzvolitevHuba). Tuj oglas brez
     * mesta v krogu zaupanja ne steje. Ce ostanemo hub, preverimo znova cez nekaj minut.
     */
    /** Enkrat na dan (ko hub tece vsaj uro) umakne clane kroga brez stika 90 dni (stare identitete naprav). */
    private fun pospraviKrogObCasu(app: Context, u: HubUsmerjevalnik) {
        val zdaj = System.currentTimeMillis()
        if (zacetekHuba == 0L || zdaj - zacetekHuba < 3_600_000L) return
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (zdaj - p.getLong(KLJUC_POSPRAVLJENO, 0L) < 86_400_000L) return
        p.edit().putLong(KLJUC_POSPRAVLJENO, zdaj).apply()
        try { u.pospraviKrog() } catch (e: Throwable) { Log.w(TAG, "Pospravljanje kroga: ${e.message}") }
    }

    fun izvolitev(app: Context) {
        val oznaka = KrogNaprave.oznakaOdjave(app)
        // Po zagonu: sosede iz prejsnjega teka poklicemo takoj, tudi ce imajo manjsi id, in brez cakanja na oglase
        // mDNS (do 4 s) - sosed za nas ponovni zagon ne ve in bi nas nasel sele v svojem naslednjem krogu iskanja.
        usmerjevalnik?.let { u ->
            if (tece() && HubMesh.vklopljen(app)) {
                val poZagonu = HubMesh.vzemiPoZagonu(app)
                if (poZagonu.isNotEmpty()) {
                    val znani = HubMesh.kandidati(app, u, HubMesh.zDopolnitvijo(app, emptyList()), poZagonu = poZagonu)
                    for (h in znani) HubMesh.poklici(app, u, h)
                    Log.i(TAG, "Mesh po zagonu: klicem znanih ${znani.size}")
                }
            }
        }
        HubDiscovery.poisciVse(app) { hubi ->
            if (!tece()) return@poisciVse
            val u = usmerjevalnik
            if (HubMesh.vklopljen(app) && u != null) {
                // Link Mesh: nihce se ne umika - vsak Hub se poveze s sosedi (clani kroga z mesh1).
                val kandidati = HubMesh.kandidati(app, u, HubMesh.zDopolnitvijo(app, hubi), mdnsIdji = hubi.map { it.id }.toSet())
                for (h in kandidati) HubMesh.poklici(app, u, h)
                val sosedje = u.sosedjeIdji().toSet()
                meshIskanjeMs = MeshIskanjePravila.naslednje(meshIskanjeMs, MeshIskanjePravila.sprememba(meshSosedjePrej, sosedje, kandidati.size))
                meshSosedjePrej = sosedje
                // 21. 11. 2026: skrajsane oznake v dnevniku (OznakaDnevnik, brez imen in naslovov), da se vidi, KDO je sosed in koga klicemo - brez tega se
                // »racunalnik vidi TV, TV ne vidi racunalnika« iz dnevnika ni dalo razloziti.
                val kdoSosed = sosedje.map { s -> OznakaDnevnik.oznaka(s) }
                val kogaKlicem = kandidati.map { h -> OznakaDnevnik.oznaka(h.id) }
                Log.i(TAG, "Mesh: sosedov ${sosedje.size} $kdoSosed, klicem ${kandidati.size} $kogaKlicem, oglasov ${hubi.size}, naslednje iskanje cez ${meshIskanjeMs / 1000} s")
                pospraviKrogObCasu(app, u)
                nacrtujIzvolitev(app, meshIskanjeMs)
                return@poisciVse
            }
            val krog = KrogNaprave.krog(app)
            val jaz = IzvolitevHuba.Kandidat(lastniId(), prioriteta(app))
            // Clan kroga: po id-ju ali - pri id-ju iz kljuca - po kljucu (id, ki ga se nismo videli, a kljuc poznamo).
            val zavrnili = zavrnjeniHubi()
            val kandidati = hubi.filter { it.id.isNotBlank() && it.id != jaz.id && krog.clanZaId(it.id) != null && it.id !in zavrnili }
                .map { IzvolitevHuba.Kandidat(it.id, it.prioriteta, it.naslov, it.odtis, it.ime) }
            val tuji = hubi.filter { it.id.isBlank() || (it.id != jaz.id && krog.clanZaId(it.id) == null) }
            if (tuji.isNotEmpty()) Log.i(TAG, "Izvolitev: ${tuji.size} hub(ov) zunaj kroga zaupanja ne steje.")
            if (zavrnili.isNotEmpty()) Log.i(TAG, "Izvolitev: hub(i), ki nas ne sprejmejo, ne stejejo: $zavrnili")
            val umik = IzvolitevHuba.komuSeUmaknem(jaz, kandidati)
            if (umik == null) {
                Log.i(TAG, "Izvolitev: ostajam hub (${jaz.id}, prioriteta ${jaz.prioriteta}; drugih v krogu: ${kandidati.size}).")
                nacrtujIzvolitev(app, PONOVNA_IZVOLITEV_MS)
                return@poisciVse
            }
            Log.i(TAG, "Izvolitev: umikam se hubu ${umik.id} (prioriteta ${umik.prioriteta} > ${jaz.prioriteta}) na ${umik.naslov}.")
            umakniSe(app, umik, oznaka)
        }
    }

    /** Ugasne lastni hub in televizor priklopi na izvoljenega kot odjemalca (prijava s podpisom, zaupanje po krogu). */
    @Synchronized
    private fun umakniSe(app: Context, hub: IzvolitevHuba.Kandidat, oznaka: Long) {
        if (KrogNaprave.oznakaOdjave(app) != oznaka) return      // odjava med iskanjem: ne povezemo nazaj
        ustavi(app, zapomni = false)
        val zapisano = KrogNaprave.zapisiPovezavo(app, oznaka) {
            Seznanitve.zapomniTrenutno(app)
            putString(KLJUC_IZVOLJENI_URL, hub.naslov).putString(KLJUC_IZVOLJENI_ODTIS, hub.odtis).putString(KLJUC_IZVOLJENI_ID, hub.id)
            .putString("hub_url", hub.naslov).putString("hub_ticket_path", "/cast/ticket")
            .putString(HubTls.KEY_HUB_FP, hub.odtis)
            // Zeton velja samo za lastni hub; pri izvoljenem se prijavimo s podpisom kljuca (krog zaupanja).
            .putString("control_token", Seznanitve.zeton(app, hub.odtis) ?: "")
        }
        if (!zapisano) return
        try { CastReceiverService.start(app, hub.naslov, imeHuba(app)) } catch (e: Throwable) {
            Log.w(TAG, "Sprejemnika ni bilo mogoce priklopiti na izvoljeni hub: ${e.message}")
        }
    }

    /**
     * Izvoljeni hub nas je zavrnil (401: nase naprave nima v svojem krogu - npr. seznanitev se ni zakljucila).
     * Takemu hubu se 10 minut ne umikamo vec: sicer bi se naprava umikala, bila zavrnjena in spet gostila v
     * zanki na nekaj sekund. Uporabnik se mu medtem lahko pridruzi s kodo (Pridruzi se).
     */
    private val zavrnitve = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun hubNasJeZavrnil(context: Context) {
        val hub = izvoljeniHub(context.applicationContext) ?: return
        zavrnitve[hub.id] = System.currentTimeMillis()
        Log.i(TAG, "Izvoljeni hub ${hub.id} nas ne sprejme; 10 minut se mu ne umikamo.")
        izvoljeniHubIzgubljen(context)
    }

    private fun zavrnjeniHubi(): Set<String> {
        val meja = System.currentTimeMillis() - 600_000L
        zavrnitve.entries.removeAll { it.value < meja }
        return zavrnitve.keys.map { it }.toSet()
    }

    /**
     * Izvoljenega huba ni vec (sprejemnik ga ne doseze): ce je uporabnik Link prizgal, spet gostimo
     * sami - izvolitev po zagonu pove, ali je medtem prevzel kdo drug.
     */
    @Synchronized
    fun izvoljeniHubIzgubljen(context: Context) {
        val app = context.applicationContext
        if (izvoljeniHub(app) == null || tece() || !jeZazelen(app)) return
        Log.i(TAG, "Izvoljeni hub se ne oglasa; gostim spet sam.")
        pozabiIzvoljeni(app)
        zazeni(app, zapomni = false)
    }

    /**
     * Po ponovnem zagonu (namestitev, vklop naprave), ko smo se ze prej umaknili izvoljenemu hubu:
     * huba ne zaganjamo, zaslon pa priklopimo na izvoljenega. Ce se ta ne oglasi, sprejemnik po
     * treh neuspehih poklice izvoljeniHubIzgubljen in naprava spet gosti sama.
     */
    fun poveziNaIzvoljeni(context: Context) {
        val app = context.applicationContext
        val hub = izvoljeniHub(app) ?: return
        if (tece() || CastReceiverService.povezan) return
        try { CastReceiverService.start(app, hub.naslov, imeHuba(app)) } catch (e: Throwable) {
            Log.w(TAG, "Sprejemnika ni bilo mogoce priklopiti na izvoljeni hub: ${e.message}")
        }
    }

    /**
     * Safeer Link te naprave vodi druga Safeer aplikacija (na televizorju Safeer OS): nase sredisce in
     * nas sprejemnik ugasnemo, da je televizor v Linku ena naprava. Zelje uporabnika ne spremenimo.
     */
    fun predajLinkLastniku(context: Context) {
        val app = context.applicationContext
        if (tece()) ustavi(app, zapomni = false)
        try { app.stopService(android.content.Intent(app, CastReceiverService::class.java)) } catch (_: Throwable) { }
    }

    /** Ugasne Hub. `zapomni` naj bo true samo, kadar je tako odlocil uporabnik. */
    @Synchronized
    fun ustavi(context: Context?, zapomni: Boolean = true) {
        izvolitevNacrtovana?.let { glavna.removeCallbacks(it) }
        izvolitevNacrtovana = null
        HubObjava.umakni()
        streznik?.ustavi()
        streznik = null
        spletniStreznik?.ustavi()
        spletniStreznik = null
        // Cakajoca objava seznama naprav ne gre vec v zaprte povezave; nit casovnika se konca.
        usmerjevalnik?.ustaviObjave()
        usmerjevalnik = null
        zacetekHuba = 0L
        tokovi = null
        if (context != null) odklopiLastniZaslon(context.applicationContext)
        if (zapomni && context != null) zapomniZeljo(context.applicationContext, false)
        Log.i(TAG, "Safeer Hub ustavljen.")
    }

    private const val LASTNI_NASLOV_PREDPONA = "wss://127.0.0.1:"

    /**
     * Id te naprave: iz njenega kljuca (`n-…`, KrogNaprave.lastniId) - isti na vseh hubih in po menjavi
     * huba. Isti id uporabi sprejemnik (CastReceiverService), oglas mDNS in sorodniki (`-os`). Stari id
     * po modelu (`tv-…`) ostane v krogih kot alias; hub ga ob prvi prijavi s podpisom sam poveze z novim.
     */
    fun lastniId(): String = KrogNaprave.lastniId(nadomestni = { stariId() })

    /** Id po modelu naprave, kot je veljal pred prehodom na id iz kljuca (samo se kot nadomestek in alias). */
    fun stariId(): String = "tv-" + android.os.Build.MODEL.replace(Regex("\\s+"), "-").lowercase()

    /**
     * Mapa za datoteke, ki jih televizor prejme prek Safeer Linka: ista, kot jo je uporabnik
     * izbral za prenose. Ce vanjo ni mogoce pisati (novejsi Android brez dovoljenja), gre v
     * mapo aplikacije za prenose, ki je vedno na voljo.
     */
    fun mapaZaPrejete(app: Context): File {
        val izbrana = try { si.safeer.tv.PrenosiMapa.ciljnaMapa(app) } catch (_: Throwable) { null }
        if (izbrana != null && (izbrana.isDirectory || izbrana.mkdirs()) && izbrana.canWrite()) return izbrana
        val nadomestna = app.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: File(app.filesDir, "prenosi")
        nadomestna.mkdirs()
        return nadomestna
    }

    /** Sprejemnik televizorja se priklopi na lastni Hub z zetonom, ki ga Hub izda sam sebi. */
    private fun poveziLastniZaslon(app: Context, u: HubUsmerjevalnik, vrata: Int) {
        try {
            val zeton = u.zagotoviLastniZeton(lastniId(), imeHuba(app))
            val naslov = LASTNI_NASLOV_PREDPONA + vrata + "/cast/ws"
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("hub_url", naslov)
                .putString("control_token", zeton)
                .putString("hub_ticket_path", "/cast/ticket")
                // Lastnemu Hubu zaupamo po istem pravilu kot vsakemu drugemu: po odtisu.
                .putString(HubTls.KEY_HUB_FP, HubTls.lastniOdtis())
                .apply()
            CastReceiverService.start(app, naslov, imeHuba(app))
            Log.i(TAG, "Televizor je priklopljen na lastni Hub kot zaslon.")
        } catch (e: Throwable) {
            Log.w(TAG, "Lastnega zaslona ni bilo mogoce priklopiti: ${e.message}")
        }
    }

    /** Ob izklopu Huba pospravimo samo to, kar je kazalo nanj; tuje seznanitve pustimo pri miru. */
    private fun odklopiLastniZaslon(app: Context) {
        try {
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val naslov = prefs.getString("hub_url", "") ?: ""
            if (!naslov.startsWith(LASTNI_NASLOV_PREDPONA)) return
            try {
                app.stopService(android.content.Intent(app, CastReceiverService::class.java))
            } catch (_: Throwable) { }
            prefs.edit().remove("hub_url").remove("control_token").remove("hub_ticket_path").remove(HubTls.KEY_HUB_FP).apply()
        } catch (e: Throwable) {
            Log.w(TAG, "Lastnega zaslona ni bilo mogoce odklopiti: ${e.message}")
        }
    }

    private fun povezi(u: HubUsmerjevalnik, povezava: HubStreznik.Povezava) {
        val odjemalec = object : HubUsmerjevalnik.Odjemalec {
            override val naslov: String = povezava.naslov
            override val vstopnica: String? = povezava.zahteva.poizvedba["ticket"]
            override fun poslji(besedilo: String) = povezava.poslji(besedilo)
            override fun posljiNadomestljivo(besedilo: String, kljuc: String) = povezava.poslji(besedilo, kljuc)
            override fun zapri(koda: Int, razlog: String) = povezava.zapri(koda, razlog)
        }
        povezava.naSporocilo = { sporocilo -> u.obdelaj(odjemalec, sporocilo) }
        povezava.naZaprtje = { u.odklopi(odjemalec) }
    }

    /**
     * Pomnilnik nad sistemskim pragom (ActivityManager.MemoryInfo): ko je sistem v »low memory«, negativno - novih clanov
     * takrat ne sprejmemo, ker bi sistem sicer ubil Safeer OS. Null, ce sistem ne pove.
     */
    private fun pomnilnikNadPragom(app: Context): Long? = try {
        val am = app.getSystemService(android.app.ActivityManager::class.java)
        if (am == null) null else {
            val mi = android.app.ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            if (mi.lowMemory) -1L else mi.availMem - mi.threshold
        }
    } catch (_: Throwable) { null }

    internal fun imeHuba(context: Context): String =
        context.getString(si.safeer.tv.R.string.os_ime_vrste) + " (" + android.os.Build.MODEL + ")"

    /** Naslov, na katerem je Hub dosegljiv; prazen, ce ne tece ali ce ni omrezja. */
    fun naslov(): String {
        val vrata = vrata()
        if (vrata == 0) return ""
        val ip = krajevniNaslov() ?: return ""
        return "https://$ip:$vrata"
    }

    /**
     * Prvi krajevni naslov IPv4 te naprave. Televizor ima navadno enega samega, a na
     * napravah z vec vmesniki izberemo tistega, ki je res v hisnem omrezju.
     */
    fun krajevniNaslov(): String? = try {
        val vmesniki = NetworkInterface.getNetworkInterfaces()
        var najdeno: String? = null
        while (vmesniki.hasMoreElements() && najdeno == null) {
            val vmesnik = vmesniki.nextElement()
            if (!vmesnik.isUp || vmesnik.isLoopback) continue
            val naslovi = vmesnik.inetAddresses
            while (naslovi.hasMoreElements()) {
                val naslov = naslovi.nextElement()
                if (naslov is Inet4Address && naslov.isSiteLocalAddress) {
                    najdeno = naslov.hostAddress
                    break
                }
            }
        }
        najdeno
    } catch (e: Exception) {
        Log.w(TAG, "Naslova ni bilo mogoce ugotoviti: ${e.message}")
        null
    }

    /** Stanje za stran Safeer Linka. */
    fun stanjeJson(context: Context): String {
        val u = usmerjevalnik
        return JsonLahki.Zapis()
            .logicno("tece", tece())
            .logicno("zazelen", jeZazelen(context))
            .niz("naslov", naslov())
            .niz("ime", if (HubObjava.objavljenoIme.isNotBlank()) HubObjava.objavljenoIme else imeHuba(context))
            .logicno("objavljen", HubObjava.jeObjavljen())
            .stevilo("naprav", (u?.steviloNaprav() ?: 0).toDouble())
            .stevilo("cakajocih", (u?.cakajocePrijave()?.size ?: 0).toDouble())
            .stevilo("seznanjenih", (u?.seznanjeneNaprave()?.size ?: 0).toDouble())
            // Umaknili smo se izvoljenemu hubu: Safeer Link je vklopljen, tece pa na tej napravi (id).
            .niz("izvoljeni", if (tece()) "" else izvoljeniHub(context)?.id.orEmpty())
            .toString()
    }

    /** Zetoni seznanjenih naprav v zasebnih nastavitvah brskalnika. */
    private class NastavitveShramba(private val context: Context) : HubUsmerjevalnik.Shramba {
        override fun beri(kljuc: String): String? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(kljuc, null)

        override fun pisi(kljuc: String, vrednost: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(kljuc, vrednost).apply()
        }
    }
}
