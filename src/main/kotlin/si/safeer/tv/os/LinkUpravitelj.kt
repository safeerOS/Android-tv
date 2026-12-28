package si.safeer.tv.os

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Ena povezava s srediscem za ves proces. Zasloni se prijavijo (dodaj) in odjavijo (odstrani);
 * povezava se vzpostavi ob prvem in pade sele nekaj sekund po zadnjem - prehod med zasloni
 * (dom -> datoteke -> predvajalnik) je brez ponovnega povezovanja. Zeton pride od Safeer
 * Browserja na tem televizorju (Sorodnik), brez kode.
 */
class LinkUpravitelj private constructor(private val app: Application) : LinkOdjemalec.Poslusalec {

    companion object {
        @Volatile private var primerek: LinkUpravitelj? = null

        /** Fizicna naprava za identiteto Linka: `n-<kljuc>` brez pripone (-os, -control, -player ...). */
        fun fizicnaNaprava(id: String): String {
            if (!id.startsWith("n-")) return id
            val deli = id.split("-")
            return if (deli.size >= 2) deli[0] + "-" + deli[1] else id
        }
        /** Ena povezava v Link za ves proces brskalnika (domaci zaslon, datoteke, predvajalnik). */
        /** Uporabnik je napravo seznanil na strani Safeer Linka ali s QR: nacin brez Linka (tudi po odjavi) ne velja vec. */
        fun poSeznanitvi(context: Context) { if (Nacin.jeKrajevni(context)) pridobi(context).vklopiLink() }

        fun pridobi(context: Context): LinkUpravitelj = primerek ?: synchronized(this) {
            primerek ?: LinkUpravitelj(context.applicationContext as Application).also { primerek = it }
        }
    }

    val odjemalec = LinkOdjemalec(app)
    var povezan = false
        private set
    var imeSredisca: String = ""
        private set
    var naprave: List<LinkOdjemalec.Naprava> = emptyList()
        private set
    /** Zadnje sporocilo o stanju: "povezan", "povezujem", "ni", "ni_linka", "krajevni". */
    var stanje: String = "povezujem"
        private set

    /** Brez Safeer Linka: Safeer OS dela samo z viri televizorja. */
    fun jeKrajevni(): Boolean = Nacin.jeKrajevni(app)

    /** Uporabnika je treba enkrat vprasati (sredisce ne tece in se ni izbral). */
    fun vprasamoZaNacin(): Boolean = Nacin.vprasamo(app)

    /** Uporabnik je izbral Safeer Link: ce sredisce ne tece, ga prizgemo, in se povezemo. */
    fun vklopiLink() {
        Nacin.nastavi(app, Nacin.LINK)
        tece = false
        zazeni()
    }

    /** Uporabnik je izbral krajevni nacin: povezave ni in je ne vzpostavljamo. */
    fun krajevniNacin() {
        Nacin.nastavi(app, Nacin.KRAJEVNI)
        ustaviZares()
        pozabiNaprave()
        javi(false, "krajevni")
    }

    /**
     * Host se je zamenjal (domace omrezje <-> oddaljeni streznik): staro povezavo spustimo in
     * se povezemo na novo sredisce. Seznam naprav je od prejsnjega hosta, zato ga pocistimo.
     */
    fun ponovnoPoveziSe() {
        ustaviZares()
        pozabiNaprave()
        Nacin.nastavi(app, Nacin.LINK)
        zazeni()
    }

    /** Naprave iz prejsnje povezave niso vec dosegljive: seznam pocistimo, da ga zasloni ne kazejo. */
    private fun pozabiNaprave() {
        naprave = emptyList()
        for (p in poslusalci) p.naNaprave(naprave)
    }

    private val poslusalci = CopyOnWriteArraySet<LinkOdjemalec.Poslusalec>()
    private val glavna = Handler(Looper.getMainLooper())
    private var prosimZaPoverilnice = false
    private var tece = false
    private val ustavitev = Runnable { if (poslusalci.isEmpty()) ustaviZares() }

    init { odjemalec.poslusalec = this }

    fun dodaj(p: LinkOdjemalec.Poslusalec) {
        poslusalci.add(p)
        glavna.removeCallbacks(ustavitev)
        if (!tece) zazeni() else p.naStanje(povezan, stanje)
        if (naprave.isNotEmpty()) p.naNaprave(naprave)
    }

    fun odstrani(p: LinkOdjemalec.Poslusalec) {
        poslusalci.remove(p)
        if (poslusalci.isEmpty()) glavna.postDelayed(ustavitev, 6_000)
    }

    /**
     * Naprave v Linku, ki delijo datoteke (Safeer Control z mapami, telefon in tablica z mediji) - brez te naprave in
     * samo iz ozjega kroga zaupanja te naprave (lastnik, 17. 10. 2026; os/OzjiKrog).
     */
    fun racunalnikiZDatotekami(): List<LinkOdjemalec.Naprava> =
        OzjiKrog.samoKrog(app, naprave.filter { it.zmoznosti.contains("files") && !jeTaNaprava(it) })

    /**
     * Ali je to odjemalec na tej napravi: mi sami, brskalnik na tem televizorju (sredisce mu pripise
     * loopback naslov, kadar tece tu) ali kdorkoli z nasim naslovom v omrezju.
     */
    fun jeTaNaprava(n: LinkOdjemalec.Naprava): Boolean {
        if (n.id == Identiteta.id(app)) return true
        // Ista fizicna naprava z drugo identiteto (n-<kljuc> = sredisce/sprejemnik, n-<kljuc>-os = ta aplikacija):
        // prej se je telefon v Datotekah videl dvakrat ("Ta telefon" in "Safeer OS (WP28 S)").
        if (fizicnaNaprava(n.id) == fizicnaNaprava(Identiteta.id(app))) return true
        // Racunalnik, telefon ali tablica niso nikoli "ta naprava", tudi ce jih sredisce na tem televizorju
        // vidi prek zanke (127.0.0.1) - prej je to skrilo racunalnik v Datotekah in pri pomoci sibkejsim napravam.
        val moja = try { si.safeer.tv.cast.HubKrmilnik.platforma(app) } catch (_: Throwable) { "" }
        if (n.platforma.isNotBlank() && moja.isNotBlank() && n.platforma != moja) return false
        if (odjemalec.srediceJeTu && n.naslov in setOf("127.0.0.1", "::1", "localhost")) return true
        val moj = try { si.safeer.tv.cast.PridruzitevSredisca.krajevniNaslov() } catch (_: Throwable) { null }
        return moj != null && n.naslov.isNotBlank() && n.naslov == moj
    }

    fun ukaz(cilj: String, dejanje: String, parametri: JSONObject, potekMs: Long = 10_000, odgovor: LinkOdjemalec.Odgovor) =
        odjemalec.ukaz(cilj, dejanje, parametri, potekMs, odgovor)

    /** Novo ime naprave za vse naprave v Linku (hrani ga sredisce). */
    fun preimenuj(id: String, ime: String, naprej: (Boolean, String) -> Unit) = odjemalec.preimenuj(id, ime, naprej)
    fun odstraniNapravo(id: String, naprej: (String) -> Unit) = odjemalec.odstraniNapravo(id, naprej)

    private fun zazeni() {
        // Sredisce ze tece (uporabnik ima Safeer Link vklopljen v brskalniku): vstopimo brez vprasanja.
        // Ce ne tece, ga prizgemo samo, kadar je uporabnik Safeer Link izrecno izbral.
        if (Nacin.jeKrajevni(app)) { tece = false; pozabiNaprave(); javi(false, "krajevni"); return }
        // Oddaljeni host: sredisce je zunaj hise in poverilnice ze imamo (seznanitev s kodo).
        val oddaljen = Host.jeOddaljen(app) && !zacasnoDoma
        if (!oddaljen && !Nacin.linkZeTece() && !Nacin.jeLink(app)) { tece = false; pozabiNaprave(); javi(false, "ni_linka"); return }
        tece = true
        val shranjene = if (oddaljen) Host.poverilnice(app) else if (Nacin.linkZeTece()) Identiteta.beri(app) else null
        if (shranjene != null) {
            javi(false, "povezujem")
            odjemalec.zazeni(shranjene)
        } else {
            zahtevajPoverilnice()
        }
    }

    private fun ustaviZares() {
        tece = false
        odjemalec.ustavi()
        povezan = false
    }

    private fun zahtevajPoverilnice() {
        if (prosimZaPoverilnice) return
        prosimZaPoverilnice = true
        javi(false, "povezujem")
        val oznaka = si.safeer.tv.cast.KrogNaprave.oznakaOdjave(app)
        Sorodnik.zahtevaj(app, dovoliZagon = Nacin.jeLink(app), prezriHost = zacasnoDoma) { p ->
            prosimZaPoverilnice = false
            // Odjava med cakanjem: stari odgovor ne velja; ce je medtem nova seznanitev (tece), prosimo znova.
            if (si.safeer.tv.cast.KrogNaprave.oznakaOdjave(app) != oznaka) { if (tece) zahtevajPoverilnice(); return@zahtevaj }
            if (p == null) { javi(false, if (Nacin.linkZeTece()) "ni" else "ni_linka"); return@zahtevaj }
            if (!si.safeer.tv.cast.KrogNaprave.zaOznako(app, oznaka) { Identiteta.shrani(app, p) }) return@zahtevaj
            if (tece) odjemalec.zazeni(p)
        }
    }

    private fun javi(povezan: Boolean, stanje: String) {
        this.povezan = povezan
        this.stanje = stanje
        for (p in poslusalci) p.naStanje(povezan, stanje)
    }

    // -------------------------------------------------------------- iz odjemalca (glavna nit)

    override fun naStanje(povezan: Boolean, sporocilo: String) {
        if (povezan) zavrnitev = 0
        imeSredisca = odjemalec.imeSredisca
        javi(povezan, if (povezan) "povezan" else "povezujem")
    }

    override fun naNaprave(naprave: List<LinkOdjemalec.Naprava>) {
        imeSredisca = odjemalec.imeSredisca
        this.naprave = naprave
        for (p in poslusalci) p.naNaprave(naprave)
        // Naloga 116: izbrisi na vseh napravah, ki jih sredisce ob brisanju ni sprejelo (brez povezave), gredo zdaj.
        if (naprave.isNotEmpty()) Thread { KlepetLinka.posljiCakajocaBrisanja(app) }.start()
    }

    override fun naNaslov(url: String, naslov: String, od: String) { for (p in poslusalci) p.naNaslov(url, naslov, od) }

    override fun naBesedilo(besedilo: String, od: String) { for (p in poslusalci) p.naBesedilo(besedilo, od) }

    override fun naZavrnitev() {
        // Sredisce je bilo ponastavljeno ali je Safeer OS odstranjen s seznama: vstopimo znova brez kode.
        Identiteta.pozabi(app)
        znovaPoPremoru()
    }

    /**
     * Shranjeni oddaljeni host ni dosegljiv, na tej napravi pa tece sredisce: do konca procesa se povezemo
     * nanj (Link te naprave dela naprej). Izbire hosta ne pozabimo - ko bo spet dosegljiv, velja ob
     * naslednjem zagonu.
     */
    private var zacasnoDoma = false

    override fun naIzgubo() {
        if (!zacasnoDoma && Host.jeOddaljen(app) && (Nacin.linkZeTece() || si.safeer.tv.cast.HubKrmilnik.jeZazelen(app))) {
            android.util.Log.i("SafeerLinkUpravitelj", "Oddaljeni host ni dosegljiv; povezujem se na sredisce te naprave.")
            zacasnoDoma = true
            ustaviZares()
            // Tudi shranjene poverilnice vodijo tja: nove da sredisce te naprave (Sorodnik).
            Identiteta.pozabi(app)
            zazeni()
            return
        }
        // Sredisca ni vec: lastni hub se je morda umaknil izvoljenemu (drug clan kroga) - poverilnice
        // vzamemo znova, Sorodnik nas takrat usmeri tja, s podpisom kljuca.
        Identiteta.pozabi(app)
        znovaPoPremoru()
    }

    /** Koliko zapored nas je sredisce zavrnilo; premor med poskusi raste (2 s -> 1 min). */
    private var zavrnitev = 0

    /**
     * Sredisce nas je zavrnilo. Brez premora bi tekla zanka - poverilnice, zavrnitev, spet poverilnice -
     * nekajkrat na sekundo (tako je telefon po izgubljenem zetonu obremenjeval sebe in sredisce).
     */
    private fun znovaPoPremoru() {
        zavrnitev++
        val zamik = si.safeer.tv.link.GlobalLinkPravila.razprsen(minOf(60_000L, 2_000L * (1L shl minOf(zavrnitev, 5))))
        javi(false, "povezujem")
        glavna.postDelayed({ if (tece) zahtevajPoverilnice() }, zamik)
    }
}
