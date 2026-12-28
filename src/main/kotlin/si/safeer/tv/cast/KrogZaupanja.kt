package si.safeer.tv.cast

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Krog zaupanja: naprave, ki si zaupajo med seboj, ne samo hubu.
 *
 * Danes je zaupanje hubovsko: hub izda zeton, naprava si zapomni odtis huba in zeton. Drug hub
 * pomeni novo seznanitev za vsako napravo. Krog to obrne: vsaka naprava ima svoj kljuc (EC P-256,
 * na Androidu v AndroidKeyStore, na Linuxu v nastavitvah), krog pa je seznam vseh javnih kljucev,
 * ki ga hrani VSAKA naprava. Kdorkoli iz kroga lahko postane hub, ker ostale naprave preverijo
 * njegov kljuc, ne odtisa enega potrdila; in hub preveri podpis naprave, ne zetona.
 *
 * Zapis (JSON, brez seznamov - JsonLahki bere samo objekte in nize):
 *   {"v":1, "clani": {"<id>": {"kljuc": "<base64 SPKI>", "ime": "...", "platforma": "tv",
 *                               "dodano": 1758300000.0, "dodal": "<id>"}},
 *           "umiki": {"<id>": {"umaknjeno": 1758300000.0, "umaknil": "<id>"}}}
 *
 * Zdruzevanje dveh krogov je deterministicno, zato pridejo vse naprave do istega kroga ne glede
 * na vrstni red sporocil: unija clanov po id (novejsi zapis zmaga), umik ima prednost pred
 * vnosom, ki je starejsi od njega; vnos, novejsi od umika, napravo vrne (ponovna seznanitev).
 *
 * Ta razred ne pozna Androida in tece tudi v preizkusih na JVM.
 */
class KrogZaupanja(private val shramba: HubUsmerjevalnik.Shramba? = null) {

    data class Clan(
        val id: String,
        /** Javni kljuc, base64 zapisa X.509 SubjectPublicKeyInfo (DER). */
        val kljuc: String,
        val ime: String,
        val platforma: String,
        val dodano: Double,
        val dodal: String,
        /** Kdaj je uporabnik napravo nazadnje poimenoval (0 = nikoli); novejse ime zmaga, `dodano` ostane. */
        val imenovano: Double = 0.0,
        /** Podpis naprave [dodal] cez ta vnos (podatkiClana); prazno pri starih krogih. */
        val podpis: String = "",
    )

    data class Umik(val id: String, val umaknjeno: Double, val umaknil: String, val podpis: String = "")

    /** Podpisnik te naprave (KrogNaprave ga nastavi): vnose, ki jih dodamo mi, podpisemo. */
    @Volatile
    var podpisnik: ((ByteArray) -> String?)? = null

    private val kljucnica = Any()
    private val clani = LinkedHashMap<String, Clan>()
    private val umiki = LinkedHashMap<String, Umik>()
    /** Zadnji stik s clanom (id -> cas v s): prijava, sosed ali seznam soseda. Za pospravljanje kroga. */
    private val stiki = HashMap<String, Double>()
    private var stikiZapisani = 0.0
    /** Kolikokrat je bila naprava umaknjena (id ali "jedro:"+id iz kljuca). Vrnitev umik izbrise, stevec ostane ([stUmikov]). */
    private val umikov = HashMap<String, Int>()
    /**
     * Do katerega casa so umiki naprave ze urejeni (cas njenega vnosa): id in "uvedba:"+jedro = ob nadgradnji na to razlicico je bila clan, "dostop:"+jedro =
     * uporabnik ji je dostop dolocil sam ([uporabnikDolocil]). Starejsi umik, ki ga sosed poslje pozneje, teh pravic ne vzame.
     */
    private val urejeno = HashMap<String, Double>()
    /**
     * Zadnji znani umik naprave; za razliko od [umiki] ga vrnitev ne izbrise in gre s krogom naprej (`umikiPrej`). Naprava, ki je bila
     * ob umiku ugasnjena, vidi samo koncni krog, v katerem je umaknjena naprava ze vrnjena (pregled 26. 12. 2026). O clanstvu NE odloca.
     */
    private val umikiPrej = LinkedHashMap<String, Umik>()
    /**
     * Zadnji umik po napravi, ki ga je podpisala (id -> podpisnik), tudi lastna odjava: naprava, ki zadnjemu podpisniku ne priznava polnega dostopa,
     * bi sicer za prejsnjo, zanjo veljavno odstranitev nikoli ne izvedela (Linux seja 27. 12. 2026).
     */
    private val odstranitve = LinkedHashMap<String, LinkedHashMap<String, Umik>>()
    /**
     * Zadnji vnos s pravico po napravi, ki ga je podpisala (id -> podpisnik). Ko ga za odjavo prekrije vnos navadnega clana, je edini dokaz,
     * da je odstranitev koncana; naprava, ki krog dobi samo prek nas, bi jo sicer stela za odprto (`vrnitve`, 27. 12. 2026).
     */
    private val dokazi = LinkedHashMap<String, LinkedHashMap<String, Clan>>()

    /**
     * Po napravi ([naprava]): cas zadnje odstranitve, ki je ni naredila sama, in `dodano` zadnjega vnosa, sprejetega s pravico (nasa
     * seznanitev, poln dostop, jamstvo, stanje pred to razlicico). Odstranitev je odprta, dokler je novejsa ([odprtaOdstranitev]):
     * takrat napravo vrne samo poln dostop. Lastna odjava ni odstranitev, zato je ne sme prekriti (pregled 27. 12. 2026).
     */
    private val odstranjeno = HashMap<String, Double>()
    private val obOdstranitvi = HashMap<String, Clan>()
    /**
     * Po jedru: cas zadnjega umika katerega koli id-ja te naprave. Velja za vse njene id-je z zgodnejsim `dodano`: naprava z dvema
     * id-jema bi sicer pod drugim ostala clanica. Samo umiki, sprejeti s to razlicico (skupna tabela z Linuxom, 27. 12. 2026, tocka 5).
     */
    private val umikKljuca = HashMap<String, Double>()
    private val vrnjeno = HashMap<String, Double>()
    /** »id@ms« -> cas umika, ki smo ga podpisali mi, a ni odstranitev: odjava, pri kateri podpisa naprave ni, in pospravljanje po 90 dneh. */
    private val odjave = HashMap<String, Double>()

    /** Id-ji naprav, ki jim je bil dostop z umikom odvzet, tudi ce so medtem ze vrnjene: dovoljenja izpred umika gredo proc. */
    @Volatile
    var obUmiku: ((Set<String>) -> Unit)? = null
    /**
     * Vrnitev odstranjene naprave, ki jo je podpisal clan brez polnega dostopa, je samo predlog: naprava postane clanica, ko jo potrdi
     * naprava s polnim dostopom ([potrdiVrnitev]; lastnik 27. 12. 2026). Predlog o clanstvu ne odloca in ne gre v zapis kroga.
     */
    @Volatile
    var obPredlogu: ((List<Clan>) -> Unit)? = null
    /** Stari vnosi te naprave so ze podpisani ([podpisiLastne]); nova namestitev (prazna shramba) jih nima. */
    @Volatile
    private var lastniPodpisani = shramba != null && (shramba.beri(KLJUC_PODPISANI) == "1" ||
        shramba.beri(KLJUC_SHRAMBE) == null).also { if (it) shramba.pisi(KLJUC_PODPISANI, "1") }

    /** Klice se ob vsaki spremembi kroga (hub ga takrat razposlje). */
    @Volatile
    var naSpremembo: (() -> Unit)? = null

    /**
     * Lasten odziv te naprave na spremembo kroga, neodvisen od huba ([naSpremembo] je njegov): umik naprave iz kroga
     * takoj izklopi Safeer Vnos, ce v krogu ni vec naprave z upravljanjem (link/VnosVklop, lastnik 25. 10. 2026).
     */
    @Volatile
    var obSpremembi: (() -> Unit)? = null

    private fun javiSpremembo() {
        naSpremembo?.invoke()
        try { obSpremembi?.invoke() } catch (_: Throwable) { }
    }

    init {
        val zapisUmikov = shramba?.beri(KLJUC_UMIKOV)
        zapisUmikov?.let { JsonLahki.objekt(it) }?.let { o ->
            for (k in o.kljuci()) { val v = o.stevilo(k) ?: continue; when {
                k.startsWith(UREJENO) -> urejeno[k.removePrefix(UREJENO)] = v
                k.startsWith(ODSTRANJENO) -> odstranjeno[k.removePrefix(ODSTRANJENO)] = v
                k.startsWith(ODJAVA) -> odjave[k.removePrefix(ODJAVA)] = v
                k.startsWith(UMIK_KLJUCA) -> umikKljuca[k.removePrefix(UMIK_KLJUCA)] = v
                k.startsWith(VRNJENO) -> vrnjeno[k.removePrefix(VRNJENO)] = v
                else -> umikov[k] = v.toInt()
            } }
        }
        shramba?.beri(KLJUC_SHRAMBE)?.let { zdruzi(it, obvesti = false) }
        if (shramba != null && zapisUmikov == null) {
            for (c in clani()) { urejeno[c.id] = c.dodano; "uvedba:${idIzKljuca(c.kljuc)}".let { urejeno[it] = maxOf(urejeno[it] ?: 0.0, c.dodano) } }
        }
        // Sele zdaj: pri branju umikov lastniki starih id-jev se niso znani in odjava bi bila videti kot odstranitev.
        shramba?.beri(KLJUC_IMEN)?.let { json -> JsonLahki.objekt(json)?.let { o -> for (j in o.kljuci()) o.objekt(j)?.let { z ->
            obOdstranitvi[j] = Clan(j, z.nizAli("kljuc"), z.nizAli("ime"), z.nizAli("platforma"), 0.0, "") } } }
        for (u in umiki.values) zapomniOdstranitev(u)
        if (shramba != null && VRNITVE !in urejeno) {
            // Prvi zagon s to razlicico: clani, ki so ze v krogu, ostanejo; umaknjene je odstranil tisti, ki je umik podpisal.
            for (c in clani()) for (k in setOf(naprava(c.id), c.id)) vrnjeno.merge(k, c.dodano, ::maxOf)
            urejeno[VRNITVE] = 1.0
            shraniUmike()
        }
        shramba?.beri(KLJUC_STIKOV)?.let { json ->
            try {
                val o = org.json.JSONObject(json)
                for (k in o.keys()) stiki[k] = o.optDouble(k, 0.0)
            } catch (_: Throwable) { }
        }
    }

    // ------------------------------------------------------------------ stiki in pospravljanje

    /** Clan(i) se je/so oglasil(i): zapomnimo si cas (v shrambo najvec vsakih 10 min). Neznanih ne belezimo. */
    fun zabeleziStik(idji: Collection<String>, zdaj: Double = zdaj()) {
        val zapisi: String? = synchronized(kljucnica) {
            for (i in idji) if (i.isNotBlank() && clani.containsKey(i)) stiki[i] = zdaj
            if (zdaj - stikiZapisani >= STIKI_ZAPIS_S) {
                stikiZapisani = zdaj
                org.json.JSONObject(stiki.toMap()).toString()
            } else null
        }
        if (zapisi != null) try { shramba?.pisi(KLJUC_STIKOV, zapisi) } catch (_: Throwable) { }
    }

    /** Zadnji stik z napravo: vsi id-ji z istim kljucem stejejo; najvec od stika, vpisa in imenovanja. */
    fun zadnjiStik(id: String): Double = synchronized(kljucnica) {
        val c = clani[id] ?: return 0.0
        val sorodniki = clani.values.filter { it.kljuc == c.kljuc }
        (sorodniki.map { stiki[it.id] ?: 0.0 } + sorodniki.map { it.dodano } + sorodniki.map { it.imenovano }).maxOrNull() ?: 0.0
    }

    /**
     * Umakne clane, ki jih ni bilo vec kot [mejaS] (privzeto 90 dni): stare identitete naprav po ponovni namestitvi
     * (nov kljuc) bi sicer ostale v krogu za vedno. Naprava z istim kljucem kot kateri koli zivi clan ostane,
     * nase naprave ne umikamo. Ce MI nismo videli nikogar 7 dni (ugasnjena naprava), smo bili odsotni mi - nic.
     * Umik podpisemo, da ga sosedje sprejmejo. Vrne umaknjene id-je.
     */
    fun pospravi(kdo: String, zdaj: Double = zdaj(), mejaS: Double = DNI_BREZ_STIKA * 86400.0): List<String> {
        val kandidati = synchronized(kljucnica) {
            val zadnji = stiki.values.maxOrNull() ?: return emptyList()
            if (zdaj - zadnji > 7 * 86400.0) return emptyList()
            clani.values.filter { jeVeljaven(it) && !smoMi(it.id) }.map { it.id }
        }
        val umaknjeni = ArrayList<String>()
        for (id in kandidati) {
            if (zdaj - zadnjiStik(id) <= mejaS) continue
            if (umakni(id, kdo, zdaj, odjava = true) { zdaj - zadnjiStik(id) > mejaS }) umaknjeni.add(id)     // stik med pospravljanjem jo obdrzi
        }
        return umaknjeni
    }

    fun clani(): List<Clan> = synchronized(kljucnica) { clani.values.filter { jeVeljaven(it) } }

    fun clan(id: String): Clan? = synchronized(kljucnica) { clani[id]?.takeIf { jeVeljaven(it) } }

    fun jeClan(id: String): Boolean = clan(id) != null

    /** Ali prej prebrani [c] se velja: isti kljuc in ne nizji cas (umik nepotrjenemu vnosu cas zniza). */
    fun seVelja(c: Clan): Boolean = clan(c.id)?.let { it.kljuc == c.kljuc && it.dodano >= c.dodano } == true

    /**
     * Clan za [id], tudi kadar je id izpeljan iz kljuca (`n-…`, [idIzKljuca]) in je ta kljuc v krogu pod
     * drugim (starejsim) id-jem: id iz kljuca dokazuje isti kljuc, zato naprava ostane ista. Pripona za
     * sorodnika (`n-…-os`, `n-…-control`) ne moti - kljuc je isti.
     */
    fun clanZaId(id: String): Clan? {
        clan(id)?.let { return it }
        if (!jeIdIzKljuca(id)) return null
        val jedro = id.take(DOLZINA_ID_IZ_KLJUCA)
        return clani().firstOrNull { idIzKljuca(it.kljuc) == jedro }
    }

    fun stevilo(): Int = clani().size

    /**
     * Ali sme nova naprava s kljucem, ki ga ni dokazala, v krog pod [id]. Jedro dostopa je iz kljuca, zato sme id iz kljuca biti samo
     * iz TEGA kljuca, drug (star) id pa samo s kljucem, ki ga krog ne pozna pod nobenim id-jem, tudi ne umaknjenim. [vrne]: vpis sme
     * vrniti umaknjeno napravo.
     */
    fun smeVpisati(id: String, kljuc: String, vrne: Boolean): Boolean = synchronized(kljucnica) {
        val jedro = idIzKljuca(kljuc)
        val vnosi = clani.values.filter { it.kljuc == kljuc }
        val umaknjen = vnosi.none { jeVeljaven(it) } && (vnosi.isNotEmpty() || umikJedra(jedro))
        if (umaknjen && !vrne) return false
        if (jeIdIzKljuca(id)) return id.take(DOLZINA_ID_IZ_KLJUCA) == jedro
        if (vnosi.any { it.id == id && jeVeljaven(it) }) return true
        if (umaknjen && vnosi.any { it.id == id }) return true      // njeno ime; drugo ime ji je lahko pripisal kdo drug
        vnosi.all { it.id == id } && (vnosi.isNotEmpty() || !umaknjen)
    }

    /**
     * Ali je naprava izrecno umaknjena iz kroga (nadgrobnik novejsi od vpisa), tudi pod id-jem iz kljuca.
     * Naprava, ki je krog ne pozna, NI umaknjena (o njej odloca seznanitev). Pregled 29. 9. 2026, tocka 12:
     * zeton umaknjene naprave ne sme veljati naprej.
     */
    fun jeUmaknjen(id: String): Boolean {
        if (id.isBlank()) return false
        synchronized(kljucnica) {
            val u = umiki[id]
            val c = clani[id]
            // Naprava, vrnjena pod starim id-jem, svojega id-ja iz kljuca v krogu nima: umik zanj je koncan z njeno vrnitvijo.
            val vrnjena = u != null && c == null && id.length == DOLZINA_ID_IZ_KLJUCA && jeIdIzKljuca(id) &&
                clani.values.any { idIzKljuca(it.kljuc) == id && it.dodano >= u.umaknjeno && jeVeljaven(it) }
            if (vrnjena) return false
            if (u != null && (c == null || u.umaknjeno > c.dodano)) return true
            if (c != null) return !jeVeljaven(c)
            if (!jeIdIzKljuca(id)) return false
            val jedro = id.take(DOLZINA_ID_IZ_KLJUCA)
            val ujemanja = clani.values.filter { idIzKljuca(it.kljuc) == jedro }
            return ujemanja.none { jeVeljaven(it) } && (ujemanja.isNotEmpty() || umikJedra(jedro))
        }
    }

    /** Umik katerega koli id-ja s tem [jedro]m, tudi naprave, ki je v krogu nikoli nismo imeli. Klicati pod [kljucnica]. */
    private fun umikJedra(jedro: String): Boolean = umiki.keys.any { jeIdIzKljuca(it) && it.take(DOLZINA_ID_IZ_KLJUCA) == jedro }

    /**
     * Stevilo umikov naprave. Zeton seznanitve velja samo, dokler je enako kot ob izdaji: clan sme umaknjeno napravo vrniti v
     * krog, njenih starih pravic pa ne (pregled 26. 12. 2026).
     */
    fun stUmikov(id: String): Int = synchronized(kljucnica) {
        (umikov[id] ?: 0) + if (jeIdIzKljuca(id)) umikov["jedro:" + id.take(DOLZINA_ID_IZ_KLJUCA)] ?: 0 else 0
    }

    /** Naprava pod [id]: jedro njenega kljuca, za neznan star id pa id sam. Klicati pod [kljucnica]. */
    private fun naprava(id: String): String = if (jeIdIzKljuca(id)) id.take(DOLZINA_ID_IZ_KLJUCA) else clani[id]?.let { idIzKljuca(it.kljuc) } ?: id

    /** Zapise odstranitev, ki je ni naredila naprava sama; true, ce je se nismo poznali. Klicati pod [kljucnica]. */
    private fun zapomniOdstranitev(u: Umik): Boolean {
        val n = if (jeIdIzKljuca(u.id)) naprava(u.id) else u.id        // star id ostane pod imenom: izid ni odvisen od tega, kdaj izvemo kljuc
        if (u.podpis.isNotBlank()) odstranitve.getOrPut(u.id) { LinkedHashMap() }.let { po ->
            if (u.umaknjeno - (po[u.umaknil]?.umaknjeno ?: 0.0) >= ODMEV_S) po[u.umaknil] = u
        }
        if (naprava(u.umaknil) == naprava(u.id) || odjave.any { (k, v) -> k.startsWith(u.id + "@") && Math.abs(v - u.umaknjeno) < ODMEV_S } || u.umaknjeno - (odstranjeno[n] ?: 0.0) < ODMEV_S) return false
        odstranjeno[n] = u.umaknjeno
        zapomniIme(n, u.id)
        return true
    }

    /**
     * Ime in platforma naprave ob odstranitvi: to uporabnik vidi v vprasanju o vrnitvi. Vnos v krogu lahko clan pozneje se prepise
     * (ime ni podpisano), zdruzevanja pa zaradi tega ne spreminjamo - pravila so enaka kot na Linuxu.
     */
    private fun zapomniIme(n: String, id: String) {
        val c = clani.values.filter { it.id == id || idIzKljuca(it.kljuc) == n }.filter { it.ime.isNotBlank() }.maxByOrNull { it.imenovano } ?: return
        obOdstranitvi[idIzKljuca(c.kljuc)] = c
        shraniImena()
    }

    private fun shraniImena() {
        val z = JsonLahki.Zapis()
        for ((j, c) in obOdstranitvi) z.surovo(j, zapisClana(c))
        shramba?.pisi(KLJUC_IMEN, z.toString())
    }

    private fun zapomniUmikKljuca(u: Umik) { if (jeIdIzKljuca(u.id)) umikKljuca.merge(naprava(u.id), u.umaknjeno, ::maxOf) }

    private fun odprtaOdstranitev(n: String): Boolean = (odstranjeno[n] ?: 0.0) > (vrnjeno[n] ?: 0.0)

    /** Zadnja znana odstranitev naprave pod [id], njenim [jedro]m ali katerim koli id-jem istega kljuca. Klicati pod [kljucnica]. */
    private fun zadnjaOdstranitev(id: String, jedro: String): Double =
        (clani.values.filter { idIzKljuca(it.kljuc) == jedro }.map { it.id } + id + jedro).maxOf { odstranjeno[it] ?: 0.0 }

    /** Tudi pod drugim (starim) id-jem istega kljuca: starejse razlicice umaknejo samo ime. Klicati pod [kljucnica]. */
    private fun odprtaZa(id: String, jedro: String): Boolean = odprtaOdstranitev(id) || odprtaOdstranitev(jedro) ||
        clani.values.any { idIzKljuca(it.kljuc) == jedro && odprtaOdstranitev(it.id) && (odstranjeno[it.id] ?: 0.0) > (vrnjeno[jedro] ?: 0.0) }

    /** Klicati pod [kljucnica], [c] s preverjenim podpisom naprave s polnim dostopom ali nasim. */
    private fun zapomniDokaz(c: Clan) {
        val po = dokazi.getOrPut(c.id) { LinkedHashMap() }
        if ((po[c.dodal]?.dodano ?: 0.0) < c.dodano) po[c.dodal] = c
        // Velja takoj: starejsa odstranitev lahko pride sele za njim.
        for (k in setOf(c.id, idIzKljuca(c.kljuc))) vrnjeno.merge(k, c.dodano, ::maxOf)
    }

    /** Isti podpisnik je lahko isto ime potrdil dvema napravama: dokaz za drug kljuc steje posebej (zaporedje 81-297). */
    private fun dokazZnan(c: Clan): Boolean = dokazi[c.id]?.get(c.dodal)?.let { d -> d.dodano >= c.dodano &&
        (d.kljuc == c.kljuc || minOf(vrnjeno[c.id] ?: 0.0, vrnjeno[idIzKljuca(c.kljuc)] ?: 0.0) >= c.dodano) } == true

    /** Dokazi, ki jih prejemnik iz `clani` ne vidi in koncajo znano odstranitev; [vsi] = za naso shrambo tudi pred njo in ob vnosu, ki ga lahko pozneje prekrije drug. Klicati pod [kljucnica]. */
    private fun dokaziNaprej(vsi: Boolean = false): List<Clan> = dokazi.values.flatMap { it.values }.filter { c ->
        val od = zadnjaOdstranitev(c.id, idIzKljuca(c.kljuc))
        c.dodano > od && (vsi || od > 0.0 && clani[c.id].let { it == null || it.dodano != c.dodano || it.dodal != c.dodal })
    }.sortedWith(compareBy({ it.id }, { it.dodal }))

    /** Ali je napravo odstranil nekdo drug (ne le lastna odjava): vrne jo samo poln dostop. */
    fun jeOdstranjena(id: String): Boolean = jeUmaknjen(id) && synchronized(kljucnica) { odprtaZa(id, naprava(id)) }

    /** Cas zadnjega znanega umika naprave s [kljuc]em pod katerim koli id-jem: starejsi vnos je ne vrne. Klicati pod [kljucnica]. */
    private fun zadnjiUmik(id: String, kljuc: String): Double {
        val jedro = idIzKljuca(kljuc)
        return (umiki.values + umikiPrej.values).filter { it.id == id || naprava(it.id) == jedro }.maxOfOrNull { it.umaknjeno } ?: 0.0
    }

    /** Zapise umik kot zadnji znani; false, ce ga ze poznamo (cas v krogu je zaokrozen na 3 decimalke, tudi navzgor: [ODMEV_S]). */
    private fun zapomniUmik(u: Umik): Boolean {
        umikiPrej[u.id]?.let { if (u.umaknjeno - it.umaknjeno < ODMEV_S) return false }
        umikiPrej[u.id] = u
        return true
    }

    /**
     * Vnos [id], starejsi od umika, ki ga ze poznamo, je umaknjen tudi, ce je umik prisel pred vnosom (pregled 27. 12. 2026).
     * Brez vnosa umik ostane kot spomin: poznejsi vnos je vrnitev ([biObudil]).
     * Vrne true, ce se je krog spremenil. Klicati pod [kljucnica].
     */
    private fun uveljaviPrej(id: String): Boolean {
        val u = umikiPrej[id] ?: return false
        val dodano = clani[id]?.dodano ?: 0.0
        if (Math.round(dodano * 1000) >= Math.round(u.umaknjeno * 1000) || (umiki[id]?.umaknjeno ?: 0.0) >= u.umaknjeno) return false
        umiki[id] = u
        return true
    }

    /**
     * Klicati pod [kljucnica], ko je krog ze v koncnem stanju. Umik katerega koli id-ja velja za celo napravo (jedro): sorodni id z
     * zgodnjim casom, ki ga podpise clan, bi sicer ohranil zetone in dovoljenja izpred umika (pregled 27. 12. 2026). Napravo, ki smo jo po umiku znova seznanili MI, umik, ki pride za tem, ne razveljavi: njen zeton je nov
     * ([HubUsmerjevalnik.vpisiZeton] starega zavrze). Vrne id-je, ki jim dovoljenja izpred umika ne veljajo vec.
     */
    private fun zabeleziUmik(u: Umik): Set<String> {
        fun nasPoUmiku(c: Clan) = c.dodano >= u.umaknjeno && c.podpis.isNotBlank() && smoMi(c.dodal)
        fun jeUrejeno(kaj: String) = urejeno[kaj]?.let { u.umaknjeno <= it + 0.0005 } == true
        val c = clani[u.id]
        if (c != null && c.dodano >= u.umaknjeno && jeUrejeno(u.id)) return emptySet()
        if (c == null || !nasPoUmiku(c)) umikov[u.id] = (umikov[u.id] ?: 0) + 1
        val jedro = c?.let { idIzKljuca(it.kljuc) } ?: u.id.takeIf { jeIdIzKljuca(it) }?.take(DOLZINA_ID_IZ_KLJUCA) ?: return setOf(u.id)
        val id = clani.values.filter { idIzKljuca(it.kljuc) == jedro && jeVeljaven(it) }
        if (id.isNotEmpty() && jeUrejeno("uvedba:$jedro")) return setOf(u.id)
        if (id.none { nasPoUmiku(it) }) umikov["jedro:$jedro"] = (umikov["jedro:$jedro"] ?: 0) + 1
        return if (id.isNotEmpty() && jeUrejeno("dostop:$jedro")) emptySet<String>().also { shraniUmike() } else setOf(u.id, jedro)
    }

    /** Uporabnik je na tej napravi sam dolocil dostop naprave s tem [jedro]m: umik izpred njenega sedanjega vnosa ga ne zapre. */
    fun uporabnikDolocil(jedro: String) {
        synchronized(kljucnica) { urejeno["dostop:$jedro"] = clani().filter { idIzKljuca(it.kljuc) == jedro }.maxOfOrNull { it.dodano } ?: return }
        shraniUmike()
    }

    private fun javiUmik(idji: Set<String>) {
        if (idji.isEmpty()) return
        try { obUmiku?.invoke(idji) } catch (_: Throwable) { }
        shraniUmike()
    }

    private fun shraniUmike() {
        val shramba = this.shramba ?: return
        val o = JsonLahki.Zapis()
        synchronized(kljucnica) { for ((k, n) in umikov) o.stevilo(k, n.toDouble()); for ((k, v) in urejeno) o.stevilo(UREJENO + k, v)
            for ((k, v) in odstranjeno) o.stevilo(ODSTRANJENO + k, v); for ((k, v) in vrnjeno) o.stevilo(VRNJENO + k, v)
            for ((k, v) in odjave) o.stevilo(ODJAVA + k, v)
            for ((k, v) in umikKljuca) o.stevilo(UMIK_KLJUCA + k, v) }
        shramba.pisi(KLJUC_UMIKOV, o.toString())
    }

    /**
     * Doda ali osvezi clana. Vrne true, ce se je krog spremenil. Vnos, ki ga dodamo mi, podpisemo.
     * [vrnitev] = false: vnos ne vrne umaknjene naprave, tudi ce umik pride med samim vpisom. [velja] = na cem vpis sloni (prebran clan,
     * zeton); preverimo pod kljucnico, ker lahko umik pride med branjem in vpisom (najdba Linuxa 27. 12. 2026).
     */
    fun dodaj(prejet: Clan, vrnitev: Boolean = true, velja: () -> Boolean = { true }): Boolean {
        // Seznanitev pri nas je novejsa od umika, ki ga ze poznamo, tudi ce ura naprave, ki je umaknila, prehiteva (do meje, ki jo sosedje sprejmejo).
        if (dekodirajKljuc(prejet.kljuc) == null) return false      // idIzKljuca spodaj bi ob neveljavnem Base64 vrgel
        val umik = synchronized(kljucnica) { zadnjiUmik(prejet.id, prejet.kljuc) }
        val vnos = if (vrnitev && prejet.podpis.isBlank() && prejet.dodano <= umik && umik <= zdaj() + NAJVEC_PRIHODNJE_S - 1 && smoMi(prejet.dodal))
            prejet.copy(dodano = umik + 0.002) else prejet
        val clan = if (vnos.podpis.isNotBlank()) vnos else podpisiVnos(vnos)
        if (clan.id.isBlank() || clan.kljuc.isBlank() || dekodirajKljuc(clan.kljuc) == null || !ustreza(clan.id, clan.kljuc)) return false
        val spremenjeno = synchronized(kljucnica) {
            if (!velja() || !vrnitev && zadnjiUmik(clan.id, clan.kljuc) > clan.dodano) return@synchronized false
            val obstojeci = clani[clan.id]
            if (obstojeci != null && obstojeci.kljuc == clan.kljuc && obstojeci.dodano >= clan.dodano
                && umiki[clan.id]?.let { it.umaknjeno > obstojeci.dodano } != true) {
                // Ista naprava, isti kljuc: osvezimo le ime, ce se je spremenilo.
                if (obstojeci.ime == clan.ime) return@synchronized false
                clani[clan.id] = obstojeci.copy(ime = clan.ime)
                return@synchronized true
            }
            // Vnos, ze priznan s pravico, ostane dokaz tudi po zagonu (nezapisani dokazi se z njim izgubijo).
            if (obstojeci != null && obstojeci.kljuc == clan.kljuc && obstojeci.podpis.isNotBlank() && obstojeci.dodano == vrnjeno[obstojeci.id]) zapomniDokaz(obstojeci)
            clani[clan.id] = clan
            // Nov vnos, novejsi od umika, napravo vrne.
            umiki[clan.id]?.let { if (clan.dodano > it.umaknjeno) umiki.remove(clan.id) }
            uveljaviPrej(clan.id)       // izid je viden takoj, ne sele ob naslednjem krogu ali zagonu
            if (smoMi(clan.dodal) && clan.podpis.isNotBlank()) zapomniDokaz(clan)
            if (smoMi(clan.dodal) && jeVeljaven(clan)) for (k in setOf(naprava(clan.id), clan.id)) vrnjeno.merge(k, clan.dodano, ::maxOf)
            true
        }
        if (spremenjeno) { shraniUmike(); shrani(); javiSpremembo() }
        return spremenjeno
    }

    /** Strogo manj od [x] tudi po zapisu na 3 decimalke (JsonLahki.stevilo): sama nextDown bi se ob zapisu zaokrozila nazaj na [x]. */
    private fun nizje(x: Double): Double = minOf(Math.nextDown(x), x - 0.001)

    /** Umakne napravo iz kroga (nadgrobnik ostane, da umik preide na vse naprave). Naprava, ki je
     *  ni v krogu, ne spremeni nicesar - sicer bi vsak tuj id pustil nadgrobnik in razposlal krog. */
    fun umakni(id: String, kdo: String, ob: Double = zdaj(), odjava: Boolean = false, velja: () -> Boolean = { true }): Boolean {
        if (cas(ob) == null || ob <= 0.0) return false
        var odvzeti = emptySet<String>()
        val spremenjeno = synchronized(kljucnica) {
            val c = clani[id] ?: return@synchronized false
            if (!velja() || umiki[id]?.let { it.umaknjeno > c.dodano } == true) return@synchronized false
            // Umik, ki ga naredimo zdaj, velja za vnos, ki ga vidimo zdaj - tudi ce ga je dodala ura, ki prehiteva.
            val novejsi = maxOf(ob, c.dodano + 0.001)
            // Nepotrjenemu casu sledimo samo do polovice meje: sicer bi umik in nato posten ponoven (potrjen) vpis
            // segla do meje, kjer se vpisa ne bi dalo vec umakniti.
            val obUmika = naMs(if (potrjen(c) || novejsi <= NAJVEC_CAS / 2) novejsi else ob)
            if (c.dodano >= obUmika) {
                // Nepotrjen `dodano` (si ga je lahko izbrala naprava sama) umiku ne uide: znizamo ga pod umik.
                clani[id] = c.copy(dodano = nizje(obUmika))
            }
            fun zapisi(kaj: String) {
                val podpis = if (smoMi(kdo)) podpisnik?.invoke(podatkiUmika(kaj, obUmika, kdo)).orEmpty() else ""
                val u = Umik(kaj, obUmika, kdo, podpis)
                if (odjava) odjave["$kaj@${Math.round(obUmika * 1000)}"] = obUmika
                umiki[kaj] = u; zapomniUmik(u); zapomniOdstranitev(u); zapomniUmikKljuca(u)
                odvzeti = odvzeti + zabeleziUmik(u)
            }
            zapisi(id)
            // Star id ne pove, cigav je: umik podpisemo se za id iz kljuca, sicer bi napravo pod njim vrnil vsak clan (najdba Linuxa 27. 12. 2026).
            val jedro = idIzKljuca(c.kljuc)
            if (kdo != jedro && !jeIdIzKljuca(id) && clani.values.none { it.kljuc == c.kljuc && jeVeljaven(it) }) zapisi(jedro)
            // Uspeh samo, ce naprava po umiku res ni vec clan.
            !jeVeljaven(clani.getValue(id))
        }
        javiUmik(odvzeti)
        if (spremenjeno) { shrani(); javiSpremembo() }
        return spremenjeno
    }

    /**
     * Umik naprave z vsemi imeni njenega kljuca, ki ga podpise [kdo] (ta naprava). [jedro] in [dodatni] doda sredisce iz
     * zetonov. Najprej clani, sele nato nagrobniki za id brez vnosa (ti bi sicer umiku clana vzeli vnos). Sebe ne umakne.
     */
    fun umakniNapravo(deviceId: String, kdo: String, jedro: String = "", dodatni: Set<String> = emptySet()): Set<String> {
        fun izKljuca(id: String) = clanZaId(id)?.let { idIzKljuca(it.kljuc) } ?: id.takeIf { jeIdIzKljuca(it) }?.take(DOLZINA_ID_IZ_KLJUCA).orEmpty()
        val j = jedro.ifEmpty { izKljuca(deviceId) }
        if (deviceId == kdo || j.isNotEmpty() && j == izKljuca(kdo)) return emptySet()
        val idji = LinkedHashSet<String>()
        idji.add(deviceId)
        idji.addAll(dodatni)
        if (j.isNotEmpty()) for (c in clani()) if (idIzKljuca(c.kljuc) == j) idji.add(c.id)
        if (jeIdIzKljuca(j)) idji.add(j)
        idji.remove(kdo)
        val brezVnosa = ArrayList<String>()
        for (id in idji) {
            val c = clan(id)
            if (c == null) { brezVnosa.add(id); continue }
            // Staro ime, ki ga v krogu zdaj drzi druga naprava (drug kljuc), ostane njej.
            if (j.isNotEmpty() && idIzKljuca(c.kljuc) != j) continue
            umakni(id, kdo, maxOf(zdaj(), c.dodano + 0.001))
        }
        for (id in brezVnosa) umakniNeznano(id, kdo)
        return idji
    }

    /**
     * Nagrobnik za napravo, ki je ni v krogu (npr. dodana z vabilom brez vnosa): sicer bi jo drugo sredisce se sprejelo.
     * Samo id iz kljuca - pri starem id-ju ne vemo, cigav je (enako kot Linux, umakni_neznano).
     */
    fun umakniNeznano(id: String, kdo: String, ob: Double = zdaj()): Boolean {
        if (!jeIdIzKljuca(id) || cas(ob) == null || ob <= 0.0) return false
        var odvzeti = emptySet<String>()
        val zapisan = synchronized(kljucnica) {
            if (clani[id] != null || umiki[id] != null) return@synchronized false
            if (lastniKljuc?.takeIf { it.isNotEmpty() }?.let { id.startsWith(idIzKljuca(it)) } == true) return@synchronized false
            val obUmika = naMs(ob)
            val podpis = if (smoMi(kdo)) podpisnik?.invoke(podatkiUmika(id, obUmika, kdo)).orEmpty() else ""
            if (podpis.isEmpty()) return@synchronized false
            val u = Umik(id, obUmika, kdo, podpis)
            umiki[id] = u; zapomniUmik(u); zapomniOdstranitev(u); zapomniUmikKljuca(u)
            odvzeti = zabeleziUmik(u)
            true
        }
        javiUmik(odvzeti)
        if (zapisan) { shrani(); javiSpremembo() }
        return zapisan
    }

    /** Stevec odjav te naprave: krog s povezave ali prijave, zacete pred poznejso odjavo, ne velja ([zdruzi], enako na Linuxu). */
    @Volatile
    var oznakaOdjave: Long = shramba?.beri(KLJUC_ODJAV)?.toLongOrNull() ?: 0L
        private set

    /**
     * »Pozabi to napravo«: odjavljena naprava ne pozna vec naprav, s katerimi je bila povezana, in nobena nima vec dostopa do nje
     * (lastnik 12. 10. 2026). Druge o odhodu obvesti [umikiOdhoda], ki ga je treba pripraviti PRED tem.
     */
    fun pozabi(pocisti: () -> Unit = {}) {
        val vsi = synchronized(odjavaKljucnica) { val vsi = synchronized(kljucnica) {
            val vsi = clani.values.flatMap { listOf(it.id, idIzKljuca(it.kljuc)) }.toSet()
            oznakaOdjave++
            shramba?.pisi(KLJUC_ODJAV, oznakaOdjave.toString())
            for (m in listOf<MutableMap<String, *>>(clani, umiki, stiki, umikov, urejeno, umikiPrej, odstranitve, dokazi, odstranjeno, umikKljuca, vrnjeno, odjave, obOdstranitvi)) m.clear()
            shraniImena()
            stikiZapisani = 0.0
            urejeno[VRNITVE] = 1.0
            shraniUmike(); shrani()
            shramba?.pisi(KLJUC_STIKOV, "{}")
            vsi
        }; pocisti(); vsi }
        try { obUmiku?.invoke(vsi) } catch (_: Throwable) { }
        javiSpremembo()
    }

    private val odjavaKljucnica = Any()

    /** Zapis pod [oznaka]; odjava ([pozabi]) ne more priti med preverbo in zapis. False = po odjavi, [delo] ni teklo. */
    fun zaOznako(oznaka: Long, delo: () -> Unit): Boolean = synchronized(odjavaKljucnica) {
        if (oznaka != oznakaOdjave) false else { delo(); true }
    }

    /** Naprava s tem [kljuc]em je odsla sama: njen podpisan umik velja za vse njene vnose, tudi za id-je, ki jih sama ne pozna. */
    fun odslaSama(kljuc: String): Boolean = synchronized(kljucnica) {
        val j = idIzKljuca(kljuc)
        clani.values.none { it.kljuc == kljuc && jeVeljaven(it) } && umiki.values.any { it.podpis.isNotBlank() && it.umaknil == j &&
            jeIdIzKljuca(it.id) && naprava(it.id) == j && Math.abs(it.umaknjeno - (umikKljuca[j] ?: 0.0)) < ODMEV_S }
    }

    /**
     * Podpisani umiki vseh id-jev te naprave (JSON »umiki«) za odhod iz Linka: na drugih napravah velja odhod samo z njenim podpisom
     * ali podpisom naprave s polnim dostopom, sredisce, prek katerega odhaja, pa ga tam morda nima. Kroga ne spremeni.
     */
    fun umikiOdhoda(): String {
        val z = JsonLahki.Zapis()
        val kljuc = lastniKljuc ?: return z.toString()
        val kdo = idIzKljuca(kljuc)
        for (c in clani()) if (c.kljuc == kljuc) {
            val ob = naMs(maxOf(zdaj(), c.dodano + 0.001))
            val podpis = podpisnik?.invoke(podatkiUmika(c.id, ob, kdo)) ?: continue
            z.surovo(c.id, JsonLahki.Zapis().stevilo("umaknjeno", ob).niz("umaknil", kdo).niz("podpis", podpis).toString())
        }
        return z.toString()
    }

    /** Cas iz kroga: koncno stevilo med 0 in [NAJVEC_CAS], sicer null. */
    private fun cas(v: Double?): Double? = v?.takeIf { it.isFinite() && it >= 0.0 && it <= NAJVEC_CAS }

    /** Vnos clana je podpisal drug veljaven clan (ne naprava sama): njegovemu `dodano` verjamemo pred umikom. */
    private fun potrjen(c: Clan): Boolean = c.podpis.isNotBlank() && podpisVrnitve(c)

    /**
     * Zdruzi tuj krog s svojim. Vrne true, ce se je nas krog spremenil. Neveljavne vnose (brez
     * kljuca, nerazumljiv kljuc) preskoci - pokvarjen zapis ne sme pokvariti kroga.
     */
    /** Ali je ta id nasa naprava (isti kljuc)? Samo zase lahko podpisujemo. */
    private fun smoMi(id: String): Boolean {
        if (id.isBlank() || podpisnik == null) return false
        val nas = lastniKljuc ?: return false
        // Vpisan id je nas samo z nasim kljucem: clan si je sicer dal id z nasim jedrom in dobil nas podpis (pregled 26. 12. 2026).
        return (clani[id] ?: return idIzKljuca(nas) == id.take(DOLZINA_ID_IZ_KLJUCA)).kljuc == nas
    }

    /** Javni kljuc te naprave; KrogNaprave ga nastavi skupaj s podpisnikom. */
    @Volatile
    var lastniKljuc: String? = null

    private fun podpisiVnos(vnos: Clan): Clan {
        if (!smoMi(vnos.dodal)) return vnos
        val clan = vnos.copy(dodano = naMs(vnos.dodano))
        val podpis = podpisnik?.invoke(podatkiClana(clan.id, clan.kljuc, clan.platforma, clan.dodano, clan.dodal)).orEmpty()
        return if (podpis.isBlank()) clan else clan.copy(podpis = podpis)
    }

    /**
     * Podpise vnose, ki jih je dodala ta naprava, a so bili shranjeni brez podpisa (hub pred 2.1.143 ni imel
     * podpisnika). Brez podpisa jih sosedje v mesh zavrnejo in nov clan ostane znan samo temu hubu.
     * Vrne true, ce se je krog spremenil (takrat ga je treba razposlati).
     *
     * Podpis vnosu odpre dostop povsod, kjer ga imamo mi (pregled 26. 12. 2026), zato podpisemo samo svoje: prejeti vnos brez
     * podpisa nasega id-ja nikoli ne ohrani ([zdruzi]), stari id-ji te naprave (niso iz kljuca) pa veljajo samo prvic.
     */
    fun podpisiLastne(): Boolean {
        if (podpisnik == null) return false
        val nas = idIzKljuca(lastniKljuc ?: return false)
        var vsi = true
        val spremenjeno = synchronized(kljucnica) {
            var sp = false
            for ((id, c) in clani.toMap()) {
                if (c.podpis.isNotBlank() || !smoMi(c.dodal)) continue
                if (lastniPodpisani && c.dodal.take(DOLZINA_ID_IZ_KLJUCA) != nas) continue
                val podpisan = podpisiVnos(c)
                if (podpisan.podpis.isBlank()) { vsi = false; continue }   // kljuc zdaj ne podpisuje: poskusimo ob naslednjem zagonu
                clani[id] = podpisan; sp = true
            }
            sp
        }
        if (spremenjeno) { shrani(); javiSpremembo() }
        if (vsi && !lastniPodpisani) { lastniPodpisani = true; shramba?.pisi(KLJUC_PODPISANI, "1") }
        return spremenjeno
    }

    /** Prejet vnos brez podpisa, ki trdi, da smo ga dodali mi (ali tega ne moremo izkljuciti, ker svojega kljuca nimamo). */
    private fun pripisanNam(c: Clan): Boolean {
        if (c.podpis.isNotBlank() || podpisnik == null) return false
        val nas = lastniKljuc ?: return true
        return smoMi(c.dodal) || c.dodal.take(DOLZINA_ID_IZ_KLJUCA) == idIzKljuca(nas)
    }

    /**
     * Vnos clana [id] in ali ga je res podpisal clan [Clan.dodal] (ki je v krogu in ni umaknjen). Za »porocitev« polnega
     * dostopa (DostopPravila.poroceno): samo podpis, ki ga preveri kljuc porocevalca, ne besedilo sporocila.
     * Vrne par (dodal, podpisan) ali null, ce clana ni ali je umaknjen.
     */
    fun vnosZPodpisom(id: String): Pair<String, Boolean>? = synchronized(kljucnica) {
        val c = clani[id]?.takeIf { jeVeljaven(it) } ?: return null
        if (c.podpis.isBlank() || c.dodal.isBlank()) return c.dodal to false
        val porocevalec = clanZaId(c.dodal) ?: return c.dodal to false
        c.dodal to preveriPodpisSKljucem(porocevalec.kljuc, podatkiClana(c.id, c.kljuc, c.platforma, c.dodano, c.dodal), c.podpis)
    }

    /** Javni kljuc clana (tudi prek id-ja iz kljuca) za preverjanje podpisa vnosa; prazno, ce ga ne poznamo. */
    private fun kljucClana(id: String): String = clanZaId(id)?.kljuc.orEmpty()

    /**
     * Ali bi vnos [nov] vrnil napravo, ki je pri nas umaknjena: isti id z nadgrobnikom, starejsim od vnosa, ali kljuc
     * umaknjenega clana pod drugim id-jem (sorodnik `n-…-os`, ki nadgrobnika nima in bi jedru vrnil veljavnost). Drugo
     * ni vezano na cas: cas nepodpisanega vnosa izbere tisti, ki ga poslje.
     */
    private fun biObudil(nov: Clan): Boolean {
        val u = umiki[nov.id]
        val c = clani[nov.id]
        if (u != null && (c == null || u.umaknjeno > c.dodano)) return nov.dodano >= u.umaknjeno
        // Kljuc ima se veljavnega clana (umaknjen je le en od njegovih id-jev): nov sorodnik nicesar ne vrne.
        val istiKljuc = clani.values.filter { it.kljuc == nov.kljuc }
        return istiKljuc.none { jeVeljaven(it) } && (istiKljuc.isNotEmpty() || umikJedra(idIzKljuca(nov.kljuc)))
    }

    /**
     * Vrnitev umaknjene naprave velja samo s podpisom VELJAVNEGA clana z drugim kljucem (sredisce, ki jo je znova
     * seznanilo): naprava se ne vrne sama in ne z vnosom brez podpisa.
     */
    private fun podpisVrnitve(nov: Clan): Boolean {
        val podpisnik = clanZaId(nov.dodal) ?: return false
        if (podpisnik.kljuc == nov.kljuc) return false
        return preveriPodpisSKljucem(podpisnik.kljuc, podatkiClana(nov.id, nov.kljuc, nov.platforma, nov.dodano, nov.dodal), nov.podpis)
    }

    /**
     * Ali nov clan [nov] brez preverljivega podpisa pride v krog na jamstvo soseda (lastnik 26. 12. 2026: televizor z novo
     * identiteto ni videl racunalnika, ki je bil v krogu prenosnika - v verigi podpisov je bil star vnos brez podpisa). Jamci
     * samo prijavljen sosed, ki mu je uporabnik na TEJ napravi sam odprl poln dostop: ta lahko clana (in to s polnim dostopom)
     * doda ze s svojim podpisom. Id mora biti iz kljuca, podpis znanega clana ne sme biti napacen, kljuc pa ne umaknjen pod
     * nobenim id-jem, ne pri nas ne pri sosedu ([umaknjeni] = id-ji in jedra) - ne glede na cas, ki ga izbere posiljatelj.
     */
    private fun jamciSosed(nov: Clan, umaknjeni: Set<String>, prejeti: List<Clan>): Boolean {
        val jedro = idIzKljuca(nov.kljuc)
        if (!jeIdIzKljuca(nov.id) || nov.id.take(DOLZINA_ID_IZ_KLJUCA) != jedro) return false
        // Podpisnik je lahko tudi v istem krogu, za tem vnosom: odgovor ne sme biti odvisen od vrstnega reda.
        val podpisnik = clanZaId(nov.dodal)?.kljuc ?: prejeti.firstOrNull { it.id == nov.dodal }?.kljuc
            ?: prejeti.firstOrNull { jeIdIzKljuca(nov.dodal) && idIzKljuca(it.kljuc) == nov.dodal.take(DOLZINA_ID_IZ_KLJUCA) }?.kljuc
        if (nov.podpis.isNotBlank() && podpisnik != null && !preveriPodpisSKljucem(podpisnik,
                podatkiClana(nov.id, nov.kljuc, nov.platforma, nov.dodano, nov.dodal), nov.podpis)) return false
        return jedro !in umaknjeni
    }

    /**
     * [varujUmike] (krog s sredisca: trust.update, odgovor na prijavo; pregled 10. 11. 2026, najdba A): vnos, ki bi
     * vrnil pri nas umaknjeno napravo, sprejmemo samo podpisan ([podpisVrnitve]). Prej je sredisce (ali sosednje
     * sredisce po mesh.route) z NEPODPISANIM novejsim vnosom izbrisalo umik in naprava je dobila nazaj prej odprte
     * zmoznosti. Vseh podpisov tu ne preverjamo: nova naprava dobi ob prvi prijavi cel krog od sredisca in kljucev
     * podpisnikov se ne pozna, starejsa sredisca vnosov niso podpisovala, umik pa podpise samo naprava, ki umika sama.
     * Isto varovalo velja pri [preveriPodpise] (sosedje): tam vnos z ISTIM kljucem podpisa prej ni potreboval.
     *
     * [sosedJamci]: krog posilja sosed s polnim dostopom, ki ga je dal uporabnik te naprave ([jamciSosed]).
     * KDO SME KAJ (edina odlocitev je [vpisi] spodaj; pravice veljajo po stanju PRED zdruzevanjem, isti krog si jih ne da sam):
     * | sprememba                              | sosed                                  | sredisce, na katero smo prijavljeni |
     * | nov clan                               | podpis clana ali [sosedJamci]          | brez podpisa (prva prijava)         |
     * | star id: drug kljuc ali [zaseden] brez kljuca | podpis [porok]a; dosedanji kljuc ne sme | enako                       |
     * | vrnitev odstranjene naprave            | podpis [porok]a ali te naprave         | enako                               |
     * | vrnitev naprave, ki se je odjavila sama | podpis veljavnega clana z drugim kljucem | enako                            |
     * | umik (`umiki`, `umikiPrej`, `odstranitve`) | podpis [porok]a, te naprave ali naprave, ki odhaja sama | enako              |
     * Lastnik 27. 12. 2026: drugo napravo odstrani in odstranjeno vrne samo naprava s polnim dostopom. Enako na Linuxu (link_krog._umik_velja).
     * Vrnjena naprava je kot nova: zetoni izpred umika ne veljajo ([stUmikov]), dovoljenja zbrise [obUmiku]. Oboje velja za vsak
     * umik, ki ga se nismo poznali, tudi ce ga izvemo sele po vrnitvi; o clanstvu odloca samo zadnji vnos.
     * [zaseden] in [porok] klicemo PRED zaklepom kroga: vprasata usmerjevalnik in dostop, ki pod svojim zaklepom vprasata krog.
     */
    fun zdruzi(json: String, obvesti: Boolean = true, preveriPodpise: Boolean = false, varujUmike: Boolean = false,
               sosedJamci: Boolean = false, zaseden: (String) -> Boolean = { false }, porok: (String) -> Boolean = { false }, oznaka: Long? = null): Boolean {
        val pogled = JsonLahki.objekt(json) ?: return false
        var spremenjeno = false
        val novi = ArrayList<Umik>()
        val odvzeti = HashSet<String>()
        val varujKljuce = preveriPodpise || varujUmike
        val stari = if (!varujKljuce) emptyList() else pogled.objekt("clani")?.let { c -> c.kljuci().filter { !jeIdIzKljuca(it) }.map { it to c.objekt(it)?.nizAli("dodal").orEmpty() } }.orEmpty()
        val zasedeni = stari.map { it.first }.filter(zaseden).toSet()
        val poroki = stari.map { it.second }.distinct().associateWith { kljucClana(it) }.filter { (id, kljuc) -> kljuc.isNotEmpty() && porok(id) }
        // Podpisniki umikov in vrnitev po stanju PRED zdruzevanjem: isti krog jim pravic ne da in ne vzame.
        fun polje(ime: String, kdo: String) = pogled.objekt(ime)?.let { o -> o.kljuci().map { o.objekt(it)?.nizAli(kdo).orEmpty() } }.orEmpty()
        val podpisniki = if (!varujKljuce) emptyMap() else (polje("umiki", "umaknil") + polje("umikiPrej", "umaknil") + polje("clani", "dodal") +
            listOf("odstranitve", "vrnitve").flatMap { p -> pogled.objekt(p)?.let { o -> o.kljuci().flatMap { o.objekt(it)?.kljuci().orEmpty() } }.orEmpty() } +
            synchronized(kljucnica) { clani.values.map { it.dodal } }).distinct().associateWith { kljucClana(it) }
        val polnDostop = podpisniki.filter { (id, kljuc) -> kljuc.isNotEmpty() && (kljuc == lastniKljuc || porok(id)) }.keys
        /** Vnos je podpisala naprava s polnim dostopom ali mi; svojo novo seznanitev prizna tudi naprava sama. */
        fun sPravico(c: Clan) = potrjen(c) && (c.kljuc == lastniKljuc || c.dodal in polnDostop && podpisniki[c.dodal] == kljucClana(c.dodal))
        var stevciSpremenjeni = false
        /** Kljuc je iz VNOSA (pod starim id-jem je lahko se drug); odstranitev imena konca samo poln dostop. */
        fun priznaj(c: Clan) {
            for (k in setOfNotNull(idIzKljuca(c.kljuc), c.id.takeIf { jeIdIzKljuca(it) || c.dodal in polnDostop }))
                if ((vrnjeno[k] ?: 0.0) < c.dodano) { vrnjeno[k] = c.dodano; stevciSpremenjeni = true }
        }
        /** Id, umaknjen, se preden smo poznali njegov kljuc, je zapisan pod seboj. */
        fun odprta(c: Clan) = odprtaZa(c.id, idIzKljuca(c.kljuc))
        /** Odstranjeno napravo vrne samo poln dostop, odjavljeno pa vsak clan (lastnik 27. 12. 2026); star vnos nobene. */
        fun smeVrniti(c: Clan) = Math.round(c.dodano * 1000) >= Math.round(zadnjiUmik(c.id, c.kljuc) * 1000) &&
            (sPravico(c) || potrjen(c) && !odprta(c))
        /** Vrnitev, ki smo jo videli pred umikom [u]: vrstni red ne odloca. */
        fun vrnitevOstane(c: Clan, u: Umik): Boolean {
            if (sPravico(c)) { priznaj(c); return true }
            return c.dodano <= (vrnjeno[if (jeIdIzKljuca(u.id)) naprava(u.id) else u.id] ?: 0.0) + 0.0005 ||     // vrnitev tistega, kar je umik odstranil
                potrjen(c) && !odprta(c)
        }
        /** Nov umik velja za vse id-je naprave: novejsi sorodni vnos ostane samo, ce bi tudi sam veljal kot vrnitev. */
        fun znizajSorodne(u: Umik) {
            if (!jeIdIzKljuca(u.id)) return         // star id je samo ime: umik velja le zanj
            zapomniUmikKljuca(u); stevciSpremenjeni = true
            val n = naprava(u.id)
            val sorodni = clani.values.filter { it.dodano >= u.umaknjeno && idIzKljuca(it.kljuc) == n }
            for (c in sorodni) if (sPravico(c)) priznaj(c)          // najprej vrnitev s pravico: konca odstranitev za vse id-je
            for (c in sorodni) if (!vrnitevOstane(c, u)) { clani[c.id] = c.copy(dodano = nizje(u.umaknjeno)); spremenjeno = true }
        }
        fun umikVelja(u: Umik): Boolean {
            if (!varujKljuce) return true       // nas shranjen krog
            // Odjava ze odstranjene naprave: njen kljuc poznamo, clanica pa ni vec; tretji, ki odstranitve ne priznava, jo mora izvedeti.
            val kljuc = podpisniki[u.umaknil].orEmpty().ifEmpty { clani.values.firstOrNull { idIzKljuca(it.kljuc) == u.umaknil.take(DOLZINA_ID_IZ_KLJUCA) }?.kljuc ?: return false }
            val sama = if (jeIdIzKljuca(u.id)) idIzKljuca(kljuc) == u.id.take(DOLZINA_ID_IZ_KLJUCA) else clani[u.id]?.kljuc == kljuc
            // Lastni umik dalec v prihodnosti (napacna ura) bi napravo za ves ta cas zaklenil iz Linka: meja je kot pri vnosu.
            return (if (sama) u.umaknjeno <= zdaj() + NAJVEC_PRIHODNJE_S - 1 else u.umaknil in polnDostop) && preveriPodpisSKljucem(kljuc, podatkiUmika(u.id, u.umaknjeno, u.umaknil), u.podpis)
        }
        val predlogi = ArrayList<Clan>()
        val zavrnjeni = HashMap<String, Double>()
        val zavrnjenaJedra = HashSet<String>()
        /** Tudi pred umikom: pozneje je podpisnik lahko ze zunaj kroga. Podpis vsakega vnosa preverimo enkrat. */
        fun dokaz(c: Clan) {
            if (varujKljuce && c.dodal in polnDostop && !dokazZnan(c) && sPravico(c)) { zapomniDokaz(c); stevciSpremenjeni = true }
        }
        /** Vnosi umaknjene naprave [id], preden jih umik zniza ali poznejsi vpis prekrije. */
        fun zajemi(id: String) { if (varujKljuce) for (c in clani.values) if (c.id == id || naprava(c.id) == naprava(id)) dokaz(c) }
        synchronized(kljucnica) {
            if (oznaka != null && oznaka != oznakaOdjave) return false
            val dokaziPrej = dokaziNaprej(); val shranjeniPrej = dokaziNaprej(true)
            val znaniKljuci = if (varujKljuce) clani.values.map { it.kljuc }.toSet() else emptySet()
            val izrinjeni = HashMap<String, Clan?>()        // staro ime -> komu ga je ta krog vzel (null = prosto)
            val zavrnjeniVnosi = ArrayList<Clan>()
            pogled.objekt("umiki")?.let { u ->
                for (id in u.kljuci()) {
                    val z = u.objekt(id) ?: continue
                    val ob = cas(z.stevilo("umaknjeno")) ?: continue
                    if (ob < 0.001) continue          // nizje(ob) bi bil negativen in zapis clana bi ob nalaganju izginil
                    if (ob <= 0.0) continue
                    val umaknil = z.nizAli("umaknil")
                    val podpis = z.nizAli("podpis")
                    val u1 = Umik(id, ob, umaknil, podpis)
                    if (!umikVelja(u1)) { zavrnjeni[id] = ob; continue }
                    val zdajClan = clani[id]
                    if (varujKljuce && zdajClan != null && zdajClan.dodano >= ob && zdajClan.dodal !in podpisniki) continue   // vpisan po izracunu pravic: umik pride znova
                    val neznan = zapomniUmik(u1)
                    if (neznan) zajemi(id)
                    val pred = odstranitve[id]?.get(umaknil)
                    val odstranitev = varujKljuce && zapomniOdstranitev(u1)
                    if (odstranitve[id]?.get(umaknil) != pred) spremenjeno = true
                    if (odstranitev) stevciSpremenjeni = true
                    if (varujKljuce && (neznan || odstranitev)) znizajSorodne(u1)
                    if (neznan) spremenjeno = true
                    if (neznan && varujKljuce) novi.add(u1)     // shranjen krog ob zagonu ni nov umik
                    if (zdajClan != null && clani.getValue(id).dodano >= ob) {
                        // Vrnitev vedno podpise drug clan: tak vnos umik ze razveljavi (pregled 17, M2). Umik, ki ga ze poznamo, sprejete
                        // vrnitve ne presoja znova; nov umik velja, ce je napravo vrnil nekdo brez pravice (vrstni red ne odloca).
                        if (if (varujKljuce && (neznan || odstranitev)) vrnitevOstane(zdajClan, u1) else potrjen(zdajClan)) continue
                        // Novejsi `dodano`, ki ga ni potrdil drug clan, si je lahko naprava izbrala sama: umik velja.
                        clani[id] = zdajClan.copy(dodano = nizje(ob))
                        spremenjeno = true
                    }
                    val obstojeci = umiki[id]
                    if (obstojeci == null || obstojeci.umaknjeno < ob) {
                        umiki[id] = u1
                        if (varujKljuce && !neznan && (obstojeci == null || ob - obstojeci.umaknjeno >= ODMEV_S)) novi.add(u1)
                        spremenjeno = true
                    }
                }
            }
            fun vpisi(nov: Clan) {
                val id = nov.id
                val obstojeci = clani[id]
                if (obstojeci != null && obstojeci.kljuc == nov.kljuc && potrjen(obstojeci) && !potrjen(nov)) {
                    // Nepotrjen vnos ne zamenja vpisa, ki ga je potrdil drug clan; ime pride po svoji poti.
                    if (nov.imenovano > obstojeci.imenovano && nov.imenovano <= zdaj() + 86400.0 && nov.ime.isNotBlank()) {   // brez zaklepa imena z imenovano v daljni prihodnosti
                        clani[id] = obstojeci.copy(ime = nov.ime, imenovano = nov.imenovano)
                        spremenjeno = true
                    }
                    return
                }
                // Vrnitve s pravico ne zamenja vnos navadnega clana: naprava, ki krog dobi za nami, bi izgubila dokaz (tabela, tocka 2).
                if (varujKljuce && obstojeci != null && obstojeci.kljuc == nov.kljuc && jeVeljaven(obstojeci) && !sPravico(nov) && sPravico(obstojeci)) {
                    if (nov.dodano > obstojeci.dodano && potrjen(nov)) stiki.merge(id, nov.dodano, ::maxOf)     // za pospravljanje je naprava dejavna
                    if (nov.imenovano > obstojeci.imenovano && nov.ime.isNotBlank()) { clani[id] = obstojeci.copy(ime = nov.ime, imenovano = nov.imenovano); spremenjeno = true }
                    return
                }
                val prevzame = !jeIdIzKljuca(id) && if (obstojeci == null) id in zasedeni else obstojeci.kljuc != nov.kljuc
                if (varujKljuce && prevzame && poroki[nov.dodal] != kljucClana(nov.dodal).ifEmpty { "-" }) return
                if ((preveriPodpise || varujUmike && prevzame) && (obstojeci == null || obstojeci.kljuc != nov.kljuc) &&
                    !preveriPodpisSKljucem(kljucClana(nov.dodal), podatkiClana(nov.id, nov.kljuc, nov.platforma, nov.dodano, nov.dodal), nov.podpis)) return
                if (obstojeci != null && obstojeci.kljuc == nov.kljuc) dokaz(obstojeci)
                if (obstojeci == null || obstojeci.dodano < nov.dodano
                    || (obstojeci.dodano == nov.dodano && obstojeci.kljuc != nov.kljuc && obstojeci.kljuc < nov.kljuc)) {
                    if (!jeIdIzKljuca(id) && obstojeci?.kljuc != nov.kljuc && id !in izrinjeni) izrinjeni[id] = obstojeci
                    // Novejsi vnos iste naprave ne izgubi imena, ki ga je dal uporabnik.
                    clani[id] = if (obstojeci != null && obstojeci.kljuc == nov.kljuc && obstojeci.imenovano > nov.imenovano)
                        nov.copy(ime = obstojeci.ime, imenovano = obstojeci.imenovano) else nov
                    spremenjeno = true
                } else if (obstojeci.kljuc == nov.kljuc && nov.imenovano > obstojeci.imenovano && nov.ime.isNotBlank()) {
                    clani[id] = obstojeci.copy(ime = nov.ime, imenovano = nov.imenovano)
                    spremenjeno = true
                }
                uveljaviPrej(id)        // takoj: umaknjena naprava ne sme biti podpisnik drugih vnosov iz istega kroga
            }
            pogled.objekt("vrnitve")?.let { v -> for (id in v.kljuci()) v.objekt(id)?.let { po -> for (kdo in po.kljuci()) {
                val z = po.objekt(kdo) ?: continue
                val dodano = cas(z.stevilo("dodano")) ?: continue
                val c = Clan(id, z.nizAli("kljuc"), id, z.nizAli("platforma"), dodano, kdo, 0.0, z.nizAli("podpis"))
                if (dekodirajKljuc(c.kljuc) == null || !ustreza(id, c.kljuc) || dodano > zdaj() + NAJVEC_PRIHODNJE_S) continue
                if (!varujKljuce) { zapomniDokaz(c); continue }       // nas shranjen krog
                if (kdo !in polnDostop || dokazZnan(c) || !sPravico(c)) continue
                zapomniDokaz(c)
                stevciSpremenjeni = true
            } } }
            // Pretekli umiki: nas vnos, starejsi od umika, je umaknjen; novejsi je vrnjen in ostane clan, njegove stare pravice pa ne.
            fun pretekli(id: String, z: JsonLahki.Pogled, umaknil: String) {
                val ob = cas(z.stevilo("umaknjeno"))?.takeIf { it >= 0.001 } ?: return
                val u = Umik(id, ob, umaknil, z.nizAli("podpis"))
                if (!umikVelja(u)) return
                val c = clani[id]
                if (varujKljuce && c != null && c.dodano >= ob && c.dodal !in podpisniki) return
                val pred = odstranitve[id]?.get(umaknil)
                val neznan = zapomniUmik(u)
                if (neznan) zajemi(id)
                val odstranitev = zapomniOdstranitev(u) && varujKljuce
                if (odstranitve[id]?.get(umaknil) != pred) spremenjeno = true
                if (!neznan && !odstranitev) return
                spremenjeno = true; stevciSpremenjeni = true
                if (varujKljuce) znizajSorodne(u)
                val pade = varujKljuce && c != null && c.dodano >= ob && clani.getValue(id).dodano >= ob && !vrnitevOstane(c, u)
                if (pade) clani[id] = c!!.copy(dodano = nizje(ob))
                if (varujKljuce) { if (neznan || pade || c != null && clani.getValue(id) != c) novi.add(u) }     // shranjen krog ob zagonu ni nov umik
            }
            // Pred vpisi: neznana naprava, ki jo je odstranil poln dostop, v istem krogu ne potrdi vec nikogar (enako na Linuxu, seme 401).
            // Lastna odjava pod starim id-jem pocaka na vpise: cigav je, pove sele vnos.
            if (varujKljuce) {
                val znana = clani.values.map { idIzKljuca(it.kljuc) }.toSet()
                fun prej(id: String, z: JsonLahki.Pogled, kdo: String) {
                    if (kdo !in polnDostop || clani[id] != null || naprava(id) in znana) return
                    if (pogled.objekt("clani")?.objekt(id)?.niz("kljuc")?.let { dekodirajKljuc(it) != null && idIzKljuca(it) == naprava(kdo) } == true) return
                    pretekli(id, z, kdo); uveljaviPrej(id)
                }
                pogled.objekt("umikiPrej")?.let { p -> for (id in p.kljuci()) p.objekt(id)?.let { prej(id, it, it.nizAli("umaknil")) } }
                pogled.objekt("odstranitve")?.let { p -> for (id in p.kljuci()) p.objekt(id)?.let { o -> for (kdo in o.kljuci()) o.objekt(kdo)?.let { prej(id, it, kdo) } } }
            }
            // Vnosi, ki bi vrnili umaknjeno napravo, pridejo na vrsto zadnji: podpisnik (sredisce) je lahko v istem krogu.
            val vrnitve = ArrayList<Clan>()
            val prejeti = ArrayList<Clan>()
            pogled.objekt("clani")?.let { c ->
                for (id in c.kljuci()) {
                    val z = c.objekt(id) ?: continue
                    val kljuc = z.niz("kljuc") ?: continue
                    if (dekodirajKljuc(kljuc) == null || !ustreza(id, kljuc)) continue
                    // Pregled 12. 11. 2026 (S1): prihodnji "dodano" bi vnos naredil novejsi od vsakega poznejsega umika
                    // (clan s predpripravljenim casom bi preprecil svoj umik); cas naprave se ne razlikuje za vec kot 5 min.
                    val dodanoVnosa = cas(z.stevilo("dodano") ?: 0.0) ?: continue
                    if (dodanoVnosa > zdaj() + NAJVEC_PRIHODNJE_S) continue
                    // Posiljatelj jo steje za odstranjeno: umika ne sprejmemo, nove naprave iz istega kroga pa tudi ne (prva prijava).
                    if ((zavrnjeni[id] ?: 0.0) > dodanoVnosa && clan(id) == null) { zavrnjenaJedra.add(idIzKljuca(kljuc)); continue }
                    // Ime in imenovano nista v podpisu: oddaljen vnos z imenovano vec kot dan v prihodnosti ne zaklene imena (ostane dosedanje).
                    val imenovanoVnosa = (cas(z.stevilo("imenovano") ?: 0.0) ?: 0.0).takeIf { it <= zdaj() + 86400.0 } ?: 0.0
                    val nov0 = Clan(id, kljuc, z.nizAli("ime", id), z.nizAli("platforma"), dodanoVnosa, z.nizAli("dodal"),
                        imenovanoVnosa, z.nizAli("podpis"))
                    // Nepotrjen vnos tik pod umikom (nextafter) bi se ob zapisu na 3 decimalke zaokrozil na cas umika in po zagonu
                    // vrnil napravo: znizamo ga tako, da ostane pod umikom tudi po zaokrozitvi.
                    val nov1 = umiki[id]?.takeIf { u -> nov0.dodano < u.umaknjeno && Math.round(nov0.dodano * 1000.0) / 1000.0 >= u.umaknjeno && !potrjen(nov0) }
                        ?.let { u -> nov0.copy(dodano = nizje(u.umaknjeno), podpis = "") } ?: nov0     // podpis za spremenjen cas ne velja vec
                    val nov = if (pripisanNam(nov1)) nov1.copy(dodal = "") else nov1
                    // Vnos s pravico konca odstranitev tudi, ce ga je pozneje prekrila lastna odjava: po njej napravo spet vrne vsak clan.
                    // Zapomnimo si jo tudi, ce odstranitve se ne poznamo ali ne vemo, da je njena.
                    if (varujKljuce && nov.dodano > minOf(vrnjeno[id] ?: 0.0, vrnjeno[idIzKljuca(kljuc)] ?: 0.0) && sPravico(nov)) priznaj(nov)
                    dokaz(nov)
                    if ((varujUmike || preveriPodpise) && biObudil(nov)) { vrnitve.add(nov); continue }
                    if (sosedJamci) prejeti.add(nov)
                    vpisi(nov)
                }
            }
            for (nov in vrnitve) if (smeVrniti(nov)) {
                vpisi(nov)
                if (sPravico(nov) && clan(nov.id) != null) priznaj(nov)
            } else if (potrjen(nov)) {
                predlogi.add(nov)
                if (!jeIdIzKljuca(nov.id)) zavrnjeniVnosi.add(nov)
            }
            if (sosedJamci) {
                // Drugi prehod: umiki in vsi preverljivi vnosi so ze vpisani, ostanejo clani, ki jih poznamo samo po sosedu.
                val umaknjeni = HashSet<String>(zavrnjenaJedra)
                val umikiSoseda = pogled.objekt("umiki")?.kljuci()?.toSet().orEmpty()
                for (id in umiki.keys + umikiSoseda) if (jeIdIzKljuca(id)) umaknjeni.add(id.take(DOLZINA_ID_IZ_KLJUCA))
                for (c in clani.values) if (c.id in umiki) umaknjeni.add(idIzKljuca(c.kljuc))
                for (c in prejeti) if (c.id in umiki || c.id in umikiSoseda) umaknjeni.add(idIzKljuca(c.kljuc))
                for (nov in prejeti) {
                    if (clani[nov.id] != null) continue
                    if (preveriPodpisSKljucem(kljucClana(nov.dodal), podatkiClana(nov.id, nov.kljuc, nov.platforma, nov.dodano, nov.dodal), nov.podpis)) {
                        if (!biObudil(nov)) vpisi(nov)
                    } else if (jamciSosed(nov, umaknjeni, prejeti)) {
                        // Brez podpisa tudi brez dodajalca: naprava s starejso razlicico, ki ji je pripisan, bi ga sicer podpisala.
                        clani[nov.id] = if (nov.podpis.isBlank()) nov.copy(dodal = "") else nov
                        uveljaviPrej(nov.id)
                        if (clan(nov.id) != null) priznaj(nov)
                        spremenjeno = true
                    }
                }
            }
            pogled.objekt("umikiPrej")?.let { p -> for (id in p.kljuci()) p.objekt(id)?.let { pretekli(id, it, it.nizAli("umaknil")) } }
            pogled.objekt("odstranitve")?.let { p -> for (id in p.kljuci()) p.objekt(id)?.let { o -> for (kdo in o.kljuci()) o.objekt(kdo)?.let { pretekli(id, it, kdo) } } }
            for (id in umikiPrej.keys) if (uveljaviPrej(id)) spremenjeno = true
            // Naprava, ki je prej nismo poznali in jo je v istem krogu odstranil kdo drug (ne lastna odjava): njeno staro ime ostane
            // prejsnjemu ali prosto, sicer bi ga neclanica drzala. Znana naprava ga je imela, preden je bila umaknjena (enako na Linuxu).
            for ((id, prejsnji) in izrinjeni) {
                val c = clani[id] ?: continue
                if (!varujKljuce || jeVeljaven(c) || c.kljuc in znaniKljuci || (umiki[id]?.umaknjeno ?: 0.0) > c.dodano ||
                    (odstranjeno[idIzKljuca(c.kljuc)] ?: 0.0) <= c.dodano) continue
                if (prejsnji == null) { clani.remove(id); continue }
                // Umik imena iz istega kroga je presojal vnos, ki ga vec ni.
                val u = umikiPrej[id]
                clani[id] = if (u != null && prejsnji.dodano >= u.umaknjeno && !vrnitevOstane(prejsnji, u)) prejsnji.copy(dodano = nizje(u.umaknjeno)) else prejsnji
                uveljaviPrej(id)
            }
            // Zavrnjen vnos ostane samo pod imenom, ki je odstranjeno samo: ime je zaprto ze z umikom, vnos pa pove, cigavo je bilo (seme 83).
            for (nov in zavrnjeniVnosi) if (clani[nov.id] == null && (umiki[nov.id] ?: umikiPrej[nov.id])?.let { it.umaknjeno > nov.dodano } == true && !jeVeljaven(nov)) {
                vpisi(nov)
            }
            // Vnos, novejsi od umika, napravo vrne; umik brez clana ostane kot spomin.
            for ((id, u) in umiki.toMap()) {
                val c = clani[id] ?: continue
                if (c.dodano >= u.umaknjeno) { umiki.remove(id); spremenjeno = true }
            }
            for (u in novi) odvzeti += zabeleziUmik(u)
            predlogi.removeAll { !cakaPotrditev(it) }
            if (dokaziNaprej() != dokaziPrej) spremenjeno = true
            else if (!spremenjeno && dokaziNaprej(true) != shranjeniPrej) shrani()
        }
        javiUmik(odvzeti)
        if (stevciSpremenjeni) shraniUmike()
        if (spremenjeno) { shrani(); if (obvesti) javiSpremembo() }
        if (predlogi.isNotEmpty()) try { obPredlogu?.invoke(predlogi) } catch (_: Throwable) { }
        return spremenjeno
    }

    /**
     * Uporabnik te naprave je potrdil predlagano vrnitev [p] ([obPredlogu]): vpisemo jo s svojim podpisom. Drugje velja samo tam, kjer
     * ima ta naprava poln dostop. Odstranitev, novejsa od predloga, predlog razveljavi. Vpis je vedno pod id-jem iz kljuca: predlagano
     * staro ime je lahko ime druge naprave, ki bi jo potrditev izrinila. Tudi ime izberemo iz svojega kroga, ne iz predloga.
     */
    fun potrdiVrnitev(p: Clan): Boolean {
        val nas = lastniKljuc?.let { idIzKljuca(it) } ?: return false
        val id = idIzKljuca(p.kljuc)
        val z = znanaNaprava(p)
        return dodaj(Clan(id, p.kljuc, z?.ime ?: id.take(8), z?.platforma ?: p.platforma, zdaj(), nas)) { cakaPotrditev(p) } && jeClan(id)
    }

    /** Nas vnos naprave s kljucem predloga [p]; ime in platformo v predlogu izbere predlagatelj. */
    fun znanaNaprava(p: Clan): Clan? = synchronized(kljucnica) {
        obOdstranitvi[idIzKljuca(p.kljuc)]?.takeIf { it.kljuc == p.kljuc } ?: clani.values.filter { it.kljuc == p.kljuc && it.ime.isNotBlank() }.maxByOrNull { it.imenovano }
    }?.let { it.copy(ime = it.ime.take(64)) }

    /** Kdaj (ms) je bila naprava iz predloga [p] nazadnje odstranjena; 0 = nikoli. */
    fun casOdstranitve(p: Clan): Long = synchronized(kljucnica) { Math.round(zadnjaOdstranitev(p.id, idIzKljuca(p.kljuc)) * 1000) }

    /** Ali vrnitev [v] se ni presezena: podpisnik je clan, naprava pa po njej ni bila znova umaknjena. */
    fun vrnitevVelja(v: Clan): Boolean = synchronized(kljucnica) {
        clanZaId(v.dodal) != null && v.dodano >= maxOf(zadnjiUmik(v.id, v.kljuc), zadnjaOdstranitev(v.id, idIzKljuca(v.kljuc)))
    }

    /** Ali je predlagana vrnitev [p] se odprta: naprava je odstranjena, predlog ni starejsi od odstranitve, predlagatelj je se clan. */
    fun cakaPotrditev(p: Clan): Boolean = synchronized(kljucnica) {
        val jedro = idIzKljuca(p.kljuc)
        clanZaId(p.dodal) != null && odprtaZa(p.id, jedro) && p.dodano >= zadnjaOdstranitev(p.id, jedro) && clani.values.none { it.kljuc == p.kljuc && jeVeljaven(it) }
    }

    /**
     * Uporabnik je napravo [id] poimenoval [ime] ob [ob]. Samo ime in cas imena - `dodano` ostane, zato
     * preimenovanje ne more obuditi umaknjene naprave. Vrne true, ce se je krog spremenil.
     */
    fun preimenuj(id: String, ime: String, ob: Double = zdaj()): Boolean {
        val cisto = ime.trim().take(64)
        if (cisto.isEmpty()) return false
        val spremenjeno = synchronized(kljucnica) {
            val c = clani[id]?.takeIf { jeVeljaven(it) } ?: return@synchronized false
            // Enako ime brez casa imena (star vnos) potrdimo, da ga hub sprejme kot uporabnikovo.
            if (cas(ob) == null) return@synchronized false
            if ((c.ime == cisto && c.imenovano > 0) || ob <= c.imenovano) return@synchronized false
            clani[id] = c.copy(ime = cisto, imenovano = ob)
            true
        }
        if (spremenjeno) { shrani(); javiSpremembo() }
        return spremenjeno
    }

    /**
     * Imena, ki jih ponudi naprava (trust.names): sprejmemo samo ime clanov, ki jih ze poznamo z ISTIM kljucem
     * in niso umaknjeni, in samo novejse (imenovano). Nov clan, drug kljuc ali umik po tej poti ne pride - to
     * sme le hub z zdruzi(). Ura iz prihodnosti (vec kot dan) ne sme za vedno zakleniti imena.
     */
    fun zdruziImena(json: String): Boolean {
        val c = JsonLahki.objekt(json)?.objekt("clani") ?: return false
        val meja = zdaj() + 86_400.0
        var spremenjeno = false
        synchronized(kljucnica) {
            for (id in c.kljuci()) {
                val z = c.objekt(id) ?: continue
                val obstojeci = clani[id]?.takeIf { jeVeljaven(it) } ?: continue
                val ob = cas(z.stevilo("imenovano")) ?: continue
                val ime = z.niz("ime")?.trim()?.take(64).orEmpty()
                if (z.niz("kljuc") != obstojeci.kljuc || ime.isEmpty() || ob <= obstojeci.imenovano || ob > meja) continue
                clani[id] = obstojeci.copy(ime = ime, imenovano = ob)
                spremenjeno = true
            }
        }
        if (spremenjeno) { shrani(); javiSpremembo() }
        return spremenjeno
    }

    /**
     * Potrjene vrnitve iz kroga, ki ga ponudi prijavljena naprava (trust.names): samo podpisani vnosi naprav, ki jih krog ze pozna
     * (clan ali odstranjena), novejsi od nasega. Vnos [porok]a pod id-jem iz kljuca zdruzimo; druge vrnemo, ker jih naprava, ki
     * podpisniku priznava poln dostop, lahko presodi drugace (trust.proposal). Nove naprave in umiki po tej poti ne pridejo.
     */
    fun zdruziVrnitve(json: String, porok: (String) -> Boolean): List<Clan> {
        val c = JsonLahki.objekt(json)?.objekt("clani") ?: return emptyList()
        // Meja pred podpisi: pripona id-ja je poljubna, zato bi ena znana naprava lahko prinesla neomejeno vnosov.
        val vnosi = c.kljuci().asSequence().mapNotNull { id ->
            val z = c.objekt(id) ?: return@mapNotNull null
            val v = Clan(id, z.nizAli("kljuc"), z.nizAli("ime").take(64), z.nizAli("platforma"), cas(z.stevilo("dodano")) ?: return@mapNotNull null,
                z.nizAli("dodal"), 0.0, z.nizAli("podpis"))
            val znan = (jeIdIzKljuca(id) || !porok(v.dodal)) && dekodirajKljuc(v.kljuc) != null && ustreza(id, v.kljuc) && v.dodano <= zdaj() + NAJVEC_PRIHODNJE_S &&
                synchronized(kljucnica) { (clani[id]?.kljuc == v.kljuc || odprtaZa(id, idIzKljuca(v.kljuc))) && (clani[id]?.dodano ?: 0.0) < v.dodano }
            v.takeIf { znan && idIzKljuca(v.kljuc) != synchronized(kljucnica) { naprava(v.dodal) } }
        }.take(NAJVEC_VRNITEV).filter { v ->
                preveriPodpisSKljucem(kljucClana(v.dodal), podatkiClana(v.id, v.kljuc, v.platforma, v.dodano, v.dodal), v.podpis)
        }.toList()
        val (nasi, tuji) = vnosi.partition { porok(it.dodal) }
        if (nasi.isNotEmpty()) zdruzi(krogIz(nasi), preveriPodpise = true, porok = porok)
        return tuji
    }

    /** trust.proposal s sredisca: v krog gre samo vrnitev s podpisom [porok]a, za predlog navadnega clana le vprasamo ([obPredlogu]). */
    fun sprejmiPredlog(json: String, oznaka: Long? = null, porok: (String) -> Boolean) {
        if (json.length > NAJVEC_PREDLOG || oznaka != null && oznaka != oznakaOdjave) return
        val cakajo = zdruziVrnitve(json, porok).filter { cakaPotrditev(it) }
        if (cakajo.isNotEmpty()) try { obPredlogu?.invoke(cakajo) } catch (_: Throwable) { }
    }

    /** Zapis kroga; clani in umiki po id, da je isti krog na vsaki napravi tudi isti niz. */
    fun json(): String = zapis(false)

    private fun zapis(zase: Boolean): String = synchronized(kljucnica) {
        val c = JsonLahki.Zapis()
        for (clan in clani.values.sortedBy { it.id }) {
            c.surovo(clan.id, zapisClana(clan))
        }
        fun zapis(vsi: Collection<Umik>): String {
            val u = JsonLahki.Zapis()
            for (umik in vsi.sortedBy { it.id }) {
                val zu = JsonLahki.Zapis().stevilo("umaknjeno", umik.umaknjeno).niz("umaknil", umik.umaknil)
                if (umik.podpis.isNotBlank()) zu.niz("podpis", umik.podpis)
                u.surovo(umik.id, zu.toString())
            }
            return u.toString()
        }
        val z = JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", c.toString()).surovo("umiki", zapis(umiki.values))
        // Samo umiki vrnjenih naprav: drugi so ze v `umiki`. Starejse razlicice polja ne poznajo in ga ne prenesejo naprej.
        umikiPrej.values.filter { it.id !in umiki }.takeIf { it.isNotEmpty() }?.let { z.surovo("umikiPrej", zapis(it)) }
        // Samo odstranitve, ki jih v `umiki` in `umikiPrej` ni: {id: {podpisnik: {umaknjeno, podpis}}}.
        val o = JsonLahki.Zapis()
        var vec = false
        for ((id, po) in odstranitve.toSortedMap()) {
            val druge = po.values.filter { it != (umiki[id] ?: umikiPrej[id]) }.sortedBy { it.umaknil }
            if (druge.isEmpty()) continue
            val zo = JsonLahki.Zapis()
            for (u in druge) zo.surovo(u.umaknil, JsonLahki.Zapis().stevilo("umaknjeno", u.umaknjeno).niz("podpis", u.podpis).toString())
            o.surovo(id, zo.toString()); vec = true
        }
        if (vec) z.surovo("odstranitve", o.toString())
        // {id: {podpisnik: {kljuc, platforma, dodano, podpis}}}; starejse razlicice polja ne poznajo.
        dokaziNaprej(zase).groupBy { it.id }.takeIf { it.isNotEmpty() }?.let { poId ->
            val v = JsonLahki.Zapis()
            for ((id, po) in poId) {
                val zv = JsonLahki.Zapis()
                for (c in po) zv.surovo(c.dodal, JsonLahki.Zapis().niz("kljuc", c.kljuc).niz("platforma", c.platforma).stevilo("dodano", c.dodano).niz("podpis", c.podpis).toString())
                v.surovo(id, zv.toString())
            }
            z.surovo("vrnitve", v.toString())
        }
        z.toString()
    }

    /**
     * Ali je [podpisB64] podpis [podatkov] s kljucem naprave [id] (SHA256withECDSA, DER podpis).
     * Naprava, ki ni v krogu ali je umaknjena, nima veljavnega podpisa.
     */
    fun preveriPodpis(id: String, podatki: ByteArray, podpisB64: String): Boolean {
        val clan = clan(id) ?: return false
        // Izrecno funkcija spremljevalca: ta metoda ima isti podpis in bi sicer poklicala samo sebe
        // (kljuc kot id -> ni clana -> false). Zato je JVM preizkus nekoc padel s 401.
        return preveriPodpisSKljucem(clan.kljuc, podatki, podpisB64)
    }

    private fun jeVeljaven(c: Clan): Boolean = umiki[c.id]?.let { it.umaknjeno > c.dodano } != true &&
        (umikKljuca.isEmpty() || Math.round((umikKljuca[idIzKljuca(c.kljuc)] ?: 0.0) * 1000) <= Math.round(c.dodano * 1000))

    private fun shrani() {
        shramba?.pisi(KLJUC_SHRAMBE, zapis(true))
    }

    companion object {
        private fun zapisClana(clan: Clan): String {
            val z = JsonLahki.Zapis()
                .niz("kljuc", clan.kljuc).niz("ime", clan.ime).niz("platforma", clan.platforma)
                .stevilo("dodano", clan.dodano).niz("dodal", clan.dodal)
            if (clan.imenovano > 0) z.stevilo("imenovano", clan.imenovano)
            if (clan.podpis.isNotBlank()) z.niz("podpis", clan.podpis)
            return z.toString()
        }

        /** Krog samo z danimi vnosi (predlagane vrnitve), brez umikov. */
        fun krogIz(vnosi: List<Clan>): String {
            val c = JsonLahki.Zapis()
            for (v in vnosi) c.surovo(v.id, zapisClana(v))
            return JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", c.toString()).surovo("umiki", "{}").toString()
        }

        const val KLJUC_SHRAMBE = "cast_krog"
        const val KLJUC_STIKOV = "cast_krog_stiki"
        const val KLJUC_ODJAV = "cast_krog_odjav"
        const val KLJUC_IMEN = "cast_krog_imena_odstranjenih"
        const val KLJUC_UMIKOV = "cast_krog_umikov"
        private const val UREJENO = "urejeno:"
        private const val ODSTRANJENO = "odstranjeno:"
        private const val VRNJENO = "vrnjeno:"
        private const val ODJAVA = "odjava:"
        private const val UMIK_KLJUCA = "umikKljuca:"
        private const val VRNITVE = "vrnitve"
        const val KLJUC_PODPISANI = "cast_krog_lastni_podpisani"
        /** Clan brez stika toliko dni gre iz kroga (pospravi); stiki v shrambo najvec vsakih 10 min. */
        const val DNI_BREZ_STIKA = 90
        const val STIKI_ZAPIS_S = 600.0

        /** Najvec, koliko v prihodnosti sme biti cas vnosa v krogu (razlika ur med napravami). */
        const val NAJVEC_PRIHODNJE_S = 300.0
        /** Isti umik v zapisu druge naprave se zaradi zaokrozitve razlikuje za najvec 1 ms (Linux: ODMEV_S). */
        const val ODMEV_S = 0.0015
        private const val NAJVEC_VRNITEV = 64
        private const val NAJVEC_PREDLOG = 128 * 1024

        /** Ena trdna meja casa za vse poti, pod 2^43, kjer je +0.001 se vecje stevilo (link_krog.NAJVEC_CAS). */
        const val NAJVEC_CAS = 1e12

        fun zdaj(): Double = System.currentTimeMillis() / 1000.0

        /** Cas, ki ga podpisemo, je na celo ms: podpis (%.3f) in zapis (HALF_UP) polovico ms zaokrozita razlicno. */
        private fun naMs(x: Double): Double = Math.round(x * 1000) / 1000.0

        /** Samo obicajni zapis base64: isti kljuc v drugem zapisu (brez =) bi obsel vse primerjave kljucev (pregled 26. 12. 2026). */
        fun dekodirajKljuc(b64: String): java.security.PublicKey? = try {
            val bajti = Base64.getDecoder().decode(b64)
            if (Base64.getEncoder().encodeToString(bajti) != b64) null
            else KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bajti))
        } catch (_: Throwable) { null }

        /** Ali je [podpisB64] podpis [podatkov] z javnim kljucem [kljucB64] (SHA256withECDSA, DER podpis). */
        /**
         * Kar podpise naprava, ki v krog doda drugo napravo. Podpis je vezan na id, kljuc, platformo,
         * cas in podpisnika: vnosa ni mogoce spremeniti ne prestaviti k drugemu clanu. Isti zapis kot
         * link_krog.podatki_clana na racunalniku.
         */
        fun podatkiClana(id: String, kljuc: String, platforma: String, dodano: Double, dodal: String): ByteArray =
            "safeer-krog-clan-v1\n$id\n$kljuc\n$platforma\n${String.format(java.util.Locale.ROOT, "%.3f", dodano)}\n$dodal".toByteArray(Charsets.UTF_8)

        /** Kar podpise naprava, ki clana umakne (link_krog.podatki_umika). */
        fun podatkiUmika(id: String, umaknjeno: Double, umaknil: String): ByteArray =
            "safeer-krog-umik-v1\n$id\n${String.format(java.util.Locale.ROOT, "%.3f", umaknjeno)}\n$umaknil".toByteArray(Charsets.UTF_8)

        fun preveriPodpisSKljucem(kljucB64: String, podatki: ByteArray, podpisB64: String): Boolean {
            val kljuc = dekodirajKljuc(kljucB64) ?: return false
            return try {
                val s = Signature.getInstance("SHA256withECDSA")
                s.initVerify(kljuc)
                s.update(podatki)
                s.verify(Base64.getDecoder().decode(podpisB64))
            } catch (_: Throwable) { false }
        }

        /** Id naprave iz javnega kljuca: prvih 16 sestnajstiskih znakov SHA-256 zapisa SPKI. */
        fun idIzKljuca(kljucB64: String): String {
            val izvlecek = java.security.MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(kljucB64))
            return "n-" + izvlecek.joinToString("") { "%02x".format(it) }.take(16)
        }

        /**
         * Krog (trust.update) velja samo od sredisca, na katero smo povezani: to posiljatelja ne vpise. Sporocilo s
         * posiljateljem je po mesh.route poslalo sosednje sredisce v imenu svoje naprave - mimo preverbe podpisov, ki
         * za sosede velja pri mesh.trust (pregled 10. 11. 2026, najdba A). [posiljatelj]: null, ce polja ni ali je null.
         */
        fun krogOdSredisca(posiljatelj: String?): Boolean = posiljatelj.isNullOrEmpty()

        /** Dolzina id-ja iz kljuca brez pripone sorodnika: "n-" + 16 znakov. */
        const val DOLZINA_ID_IZ_KLJUCA = 18

        /** Id iz kljuca pripada samo temu kljucu; stari id-ji (ime naprave) niso vezani. */
        fun ustreza(id: String, kljuc: String): Boolean = !jeIdIzKljuca(id) || id.take(DOLZINA_ID_IZ_KLJUCA) == idIzKljuca(kljuc)

        /**
         * Ali je [id] izpeljan iz kljuca: `n-<16 hex>`, po zelji s pripono programa (`-os`, `-control` ...) iz crk, stevk,
         * pike, podcrtaja in vezaja, skupaj najvec 128 znakov. Id z drugimi znaki (presledek, prelom vrstice ...) NI id iz
         * kljuca in kljuca po jedru ne dobi: z njim je sredisce sejo zascite ene naprave prevezalo na drugo (drugi
         * neodvisni pregled, 7. 10. 2026). Isto pravilo kot DostopPravila.jeIdIzKljuca in core/link_krog.py.
         */
        fun jeIdIzKljuca(id: String): Boolean {
            if (id.length < DOLZINA_ID_IZ_KLJUCA || id.length > 128 || !id.startsWith("n-")) return false
            if (!id.substring(2, DOLZINA_ID_IZ_KLJUCA).all { it in '0'..'9' || it in 'a'..'f' }) return false
            if (id.length == DOLZINA_ID_IZ_KLJUCA) return true
            return id[DOLZINA_ID_IZ_KLJUCA] == '-' && id.substring(DOLZINA_ID_IZ_KLJUCA + 1).all {
                it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '_' || it == '-'
            }
        }
    }
}
