package si.safeer.tv.os

import android.content.Context
import android.os.Looper
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Most med Medijskim centrom in lastnim pogonom Usenet (lastnik 27. 10. 2026; kot core/usenet_vezava.py na Linuxu in
 * Windows naloga 44). Ponudnik iz okna »Moji viri -> Usenet ponudnik« ([UsenetPonudnik], geslo samo v Keystore), NZB od
 * indeksatorja ([Usenet.tok]), pogon Grok ([UsenetNntp] bazen, [UsenetNzb], [UsenetBralnik], [UsenetStreznik] na
 * 127.0.0.1 z zetonom). Predvajalnik dobi navaden naslov - prikaz in predvajanje ostaneta kot pri vsakem drugem filmu.
 *
 * - En film naenkrat: novo predvajanje najprej zapre prejsnji streznik in bazen, sele nato vzame mesto v meji racuna.
 * - Konec predvajanja, nedejavnost streznika ali »Pozabi« ([ustavi]) zapre streznik, bralnik in bazen ter sprosti mesto.
 * - Zapah racuna, TLS s preverbo potrdila in meja povezav so v pogonu in pravilih ponudnika - tu se nic ne obide.
 * - Nikoli na glavni niti; geslo ne gre v dnevnik, izjema samo z vrsto.
 */
object UsenetLastni {
    private const val TAG = "SafeerUsenetLastni"

    private class Seja(val ponudnik: UsenetPonudnikPravila.Ponudnik, val nntp: UsenetNntp, val meje: UsenetPonudnikPravila.MejeRacunov) {
        @Volatile var streznik: UsenetStreznik? = null
        @Volatile var tovarnaMedia3: UsenetMedia3Vir.Tovarna? = null
        /** Glasba: streznik za vsako skladbo albuma (ena seja, en bazen racuna). */
        @Volatile var strezniki: List<UsenetStreznik> = emptyList()
        val zaprta = AtomicBoolean(false)
        /** Lastnik 28. 10. 2026: seja, ki si bazen NNTP izposodi od albuma, ki igra, ga ob neuspehu ne zapre. */
        @Volatile var lastnikBazena = true
    }

    private val zaklep = Any()
    @Volatile private var seja: Seja? = null

    /** Ponudnik je vpisan, s TLS in z berljivim geslom, zapah ga ne ustavi (brez omrezja). */
    fun naVoljo(c: Context): Boolean = try {
        val s = UsenetPonudnik.get(c)
        val p = s.preberi()
        p != null && p.tls && s.zaBazen(p).first != null
    } catch (_: Throwable) { false }

    private const val KLJUC_IZBRAN = "usenet_izbran"

    /** Lastnik 27. 10. 2026: izbira v filtru »Torrenti prek« - Usenet (privzeto, ce je ponudnik vpisan) ali debrid. */
    fun izbran(c: Context): Boolean = c.getSharedPreferences("safeer_os", Context.MODE_PRIVATE).getBoolean(KLJUC_IZBRAN, true)

    fun nastaviIzbran(c: Context, da: Boolean) {
        c.getSharedPreferences("safeer_os", Context.MODE_PRIVATE).edit().putBoolean(KLJUC_IZBRAN, da).apply()
    }

    private const val KLJUC_VSI = "viri_vsi"

    /** Lastnik 27. 11. 2026: »Vsi viri« (privzeto vklopljeno) - Usenet ni edini vir; brez tega filter pokaze samo Usenet. */
    fun vsiViri(c: Context): Boolean = c.getSharedPreferences("safeer_os", Context.MODE_PRIVATE).getBoolean(KLJUC_VSI, true)

    fun nastaviVsiViri(c: Context, da: Boolean) {
        c.getSharedPreferences("safeer_os", Context.MODE_PRIVATE).edit().putBoolean(KLJUC_VSI, da).apply()
    }

    private const val KLJUC_DODATKI = "viri_samo_dodatki"

    /** Lastnik 14. 12. 2026: izbira »Stremio dodatki« - iscemo samo po dodatkih (brez Useneta in debrida). */
    fun samoDodatki(c: Context): Boolean = c.getSharedPreferences("safeer_os", Context.MODE_PRIVATE).getBoolean(KLJUC_DODATKI, false)

    fun nastaviSamoDodatki(c: Context, da: Boolean) {
        c.getSharedPreferences("safeer_os", Context.MODE_PRIVATE).edit().putBoolean(KLJUC_DODATKI, da).apply()
    }

    /** Izrecno izbran samo Usenet (ne »Vsi viri«). */
    fun samo(c: Context): Boolean = izbran(c) && !vsiViri(c)

    /** Filmi in serije gredo prek lastnega ponudnika: vpisan in izbran v filtru. Glasba uporablja [naVoljo]. */
    fun vUporabi(c: Context): Boolean = naVoljo(c) && izbran(c)

    /** »Preveri« v oknu ponudnika: ena prijava z odklepom zapaha (uporabnikov klik) in mestom v meji racuna. Delovna nit. */
    fun prijava(c: Context, p: UsenetPonudnikPravila.Ponudnik, geslo: UsenetPonudnikPravila.Geslo,
                meje: UsenetPonudnikPravila.MejeRacunov): UsenetPonudnikPravila.Prijava {
        if (!meje.zasedi(p)) return UsenetLastniPravila.prijavaIz(UsenetNntp.Vrsta.ZASEDEN)
        return try {
            UsenetZapahShramba.namesti(c)
            UsenetNntp(UsenetNntp.Nastavitve(p.gostitelj, p.uporabnik, geslo.vrednost(), p.vrata, 1)).use { it.preveri(odkleni = true) }
            UsenetLastniPravila.prijavaIz(null)
        } catch (e: UsenetNntp.NapakaNntp) {
            UsenetLastniPravila.prijavaIz(e.vrsta)
        } catch (e: Throwable) {
            Log.i(TAG, "preveri: ${e.javaClass.simpleName}")
            UsenetLastniPravila.prijavaIz(UsenetNntp.Vrsta.OMREZJE)
        } finally {
            meje.sprosti(p)
        }
    }

    /**
     * Film iz [nzb] (izdaja [ime]) z lastnim ponudnikom: naslov http://127.0.0.1:<vrata>/<zeton>/video.<koncnica> ali napaka
     * [UsenetLastniPravila.NAPAKA] (samodejna izbira gre naprej). Prvi segment pove, ali izdajo lahko predvajamo (stisnjen
     * ali sifriran RAR, luknje - napaka pred predvajalnikom).
     */
    fun predvajaj(c: Context, nzb: ByteArray, ime: String): TorBox.Izid {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Usenet ne sme teci na glavni niti" }
        val shramba = UsenetPonudnik.get(c)
        val p = shramba.preberi() ?: return napaka("ni_ponudnika")
        val (geslo, ovira) = shramba.zaBazen(p)
        if (geslo == null) return napaka(ovira ?: "ni_gesla")
        ustavi()   // en film naenkrat: prejsnji streznik in bazen se zapreta, preden vzamemo mesto v meji racuna
        val meje = shramba.meje
        if (!meje.zasedi(p)) return napaka("zaseden")
        var nova: Seja? = null
        return try {
            UsenetZapahShramba.namesti(c)
            val nntp = UsenetNntp(UsenetNntp.Nastavitve(p.gostitelj, p.uporabnik, geslo.vrednost(), p.vrata, p.najvecPovezav))
            nova = Seja(p, nntp, meje)
            val razclenjen = UsenetNzb.razcleni(nzb)
            val odtisIzdaje = java.security.MessageDigest.getInstance("SHA-256").digest(nzb).joinToString("") { "%02x".format(it) }.take(16)
            // Lastnik 28. 10. 2026: clanki prek predpomnilnika na USB (ce je v uporabi).
            val telo = UsenetUsb.ovij(c, odtisIzdaje, nntp::body)
            val (vir, _) = UsenetBralnik.pripravi(razclenjen, telo)
            // Lastnik 29. 11. 2026: manjkajoc clanek sredi filma ga je ustavil (NI_CLANKA, ExoPlayer 2000) - vse segmente
            // preverimo PRED predvajanjem; luknja = napaka »luknja« in samodejna izbira vzame naslednjo izdajo.
            val pr = UsenetBralnik.preveriSegmente(razclenjen, nntp::stat, vzporedno = p.najvecPovezav.coerceIn(2, 12))
            Log.i(TAG, "preverba segmentov: ${pr.preverjenih}/${pr.vseh}" + if (pr.rokPretekel) " (rok pretekel)" else "")
            // Del D (7. 11. 2026 19:36): mapa() vzpostavi stanje (preveri USB), a veliko okno dovoli SAMO odstranljiv in
            // priklopljen USB - prej je `mapa(...) != null` veljalo tudi za notranji predpomnilnik.
            UsbPredpomnilnik.mapa(c, PredpomnilnikPravila.USENET)
            val naUsb = UsbPredpomnilnik.naUsb()
            val rt = Runtime.getRuntime()
            val prostiHeap = rt.maxMemory() - rt.totalMemory() + rt.freeMemory()
            val segment = UsenetBralnik.velikostSegmenta(vir)
            val profil = UsenetBralnik.meritevPreglasi(
                UsenetBralnik.profilVidea(UsenetBralnik.PROFILI.getValue(if (Naprava.jeTelevizor(c)) "tv" else "telefon"), naUsb, vir.velikost, null, prostiHeap),
                sistemska("debug.safeer.usenet.vzporedno"), sistemska("debug.safeer.usenet.okno_mib"), segment)
            Log.i(TAG, "profil: okno=${profil.okno / (1024 * 1024)} MiB lru=${profil.lru / (1024 * 1024)} MiB vzporedno=${profil.vzporedno} " +
                "segment=${segment / 1024} KiB prosti_heap=${prostiHeap / (1024 * 1024)} MiB usb=$naUsb")
            if (naUsb) {
                val mejaUsenet = PredpomnilnikPravila.delitevUsb(UsbPredpomnilnik.mejaUsb()).usenet
                val potrebno = minOf(vir.velikost, profil.okno + 512L * 1024 * 1024)
                UsenetUsb.prostoraZaNovFilm(c, odtisIzdaje, potrebno, mejaUsenet)
            }
            val s = nova
            val b = UsenetBralnik.Bralnik(telo, vir, profil, naUsb)
            val streznik = UsenetStreznik(b, obKoncu = { koncaj(s) })
            s.streznik = streznik
            // Seja postane last predvajalnika, ko ta prvic odpre neposreden vir (Cast/druga naprava bere samo prek HTTP in je ne drzi:
            // zanjo ostane varuh nedejavnosti). Pavza potem seje ne zapre (tocka 16); zapre jo konec predvajanja.
            s.tovarnaMedia3 = UsenetMedia3Vir.Tovarna(b) { streznik.dejavnost(); streznik.drziPredvajalnik = true }
            zadnjiUrlFilma = streznik.url
            synchronized(zaklep) { seja = s }
            Log.i(TAG, "lasten pogon: pripravljen (${vir.velikost / (1024 * 1024)} MiB)")   // brez imena, poti in zetona
            TorBox.Izid(url = streznik.url, ponudnik = UsenetLastniPravila.PONUDNIK)
        } catch (e: Throwable) {
            if (e is InterruptedException || e is java.io.InterruptedIOException) Thread.currentThread().interrupt()
            // Vrsta in koda (NapakaNntp.message: »NNTP NAPAKA_PROTOKOLA 222«) brez gesla, imena in id-ja clanka.
            Log.i(TAG, "lasten pogon: ${e.javaClass.simpleName}" + ((e as? UsenetNntp.NapakaNntp)?.let { " (${it.vrsta}${if (it.koda > 0) " " + it.koda else ""})" } ?: ""))   // vrsta brez gesla in imena (preverba 28. 10.)
            val s = nova
            if (s != null) koncaj(s) else meje.sprosti(p)
            napaka(razlog(e))
        }
    }

    /** Album za predvajalnik: (ime skladbe, naslov 127.0.0.1) po vrsti, ali [napaka] (stalen niz). */
    class Album(val skladbe: List<Pair<String, String>>, val napaka: String = "")

    /**
     * Lastnik 27. 10. 2026 (glasba): album iz [nzb] - zvocne datoteke (UsenetGlasbaPravila.skladbe), vsaka svoj streznik
     * na 127.0.0.1 z zetonom, ena seja in en bazen racuna (meja povezav velja za ves album). Prejsnji film ali album se
     * najprej zapre. Album v RAR store (vodja 27. 10. 2026) gre skozi [UsenetBralnik.pripraviAlbum]; stisnjen ali sifriran
     * arhiv = napaka »stisnjen«/»sifriran«, izdaja brez zvocnih datotek = »ni_skladb«.
     */
    fun predvajajAlbum(c: Context, nzb: ByteArray): Album {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Usenet ne sme teci na glavni niti" }
        val shramba = UsenetPonudnik.get(c)
        val p = shramba.preberi() ?: return Album(emptyList(), "ni_ponudnika")
        val (geslo, ovira) = shramba.zaBazen(p)
        if (geslo == null) return Album(emptyList(), ovira ?: "ni_gesla")
        val meje = shramba.meje
        // Lastnik 28. 10. 2026: album, ki igra, ostane, dokler nov ni pripravljen - nov se pripravi v njegovem bazenu (isti
        // racun, brez dodatnih povezav). Film ali drug racun: kot prej, najprej zapri.
        val stara = synchronized(zaklep) { seja }?.takeIf {
            !it.zaprta.get() && it.streznik == null && it.ponudnik.kljucRacuna == p.kljucRacuna && it.ponudnik.vrata == p.vrata
        }
        if (stara == null) {
            ustavi()
            if (!meje.zasedi(p)) return Album(emptyList(), "zaseden")
        }
        var nova: Seja? = null
        return try {
            UsenetZapahShramba.namesti(c)
            val nntp = stara?.nntp ?: UsenetNntp(UsenetNntp.Nastavitve(p.gostitelj, p.uporabnik, geslo.vrednost(), p.vrata, p.najvecPovezav))
            val s = Seja(p, nntp, meje).apply { lastnikBazena = stara == null }
            nova = s
            val razclenjen = UsenetNzb.razcleni(nzb)
            val izbrane = UsenetGlasbaPravila.skladbe(razclenjen.datoteke.map { it.ime })
            // Lastnik 27. 10. 2026: skladba se pripravi sele ob prvi zahtevi predvajalnika (AlbumIzvor); luknja da 502 in
            // predvajalnik gre na naslednjo.
            val viri: List<Pair<String?, () -> UsenetBralnik.Vir>> = if (izbrane.isNotEmpty()) izbrane.map { i ->
                val d = razclenjen.datoteke[i]
                d.ime to { UsenetBralnik.pripraviDatoteko(d, nntp::body) }
            } else {
                // Vodja 27. 10. 2026: albumi so vecinoma v RAR - skladbe iz zvezkov (prej vedno »ni_skladb«).
                val rar = try { UsenetBralnik.pripraviAlbum(razclenjen, nntp::body) }
                    catch (e: UsenetRar.NapakaRar) { koncaj(s); return Album(emptyList(), UsenetLastniPravila.napakaAlbumaRar(e.izid.name)) }
                    catch (e: UsenetBralnik.NapakaIzdaje) { koncaj(s); return Album(emptyList(), e.izid) }
                if (rar.isEmpty()) { koncaj(s); return Album(emptyList(), "ni_skladb") }
                Log.i(TAG, "glasba: album iz RAR (${rar.size} skladb)")   // brez imen
                rar.map { (ime, vir) -> ime to { vir } }
            }
            val profil = UsenetBralnik.profilAlbuma(UsenetBralnik.PROFILI.getValue(if (Naprava.jeTelevizor(c)) "tv" else "telefon"))
            val odtisIzdaje = java.security.MessageDigest.getInstance("SHA-256").digest(nzb).joinToString("") { "%02x".format(it) }.take(16)
            // En streznik za cel album (lastnik 27. 10. 2026): v pomnilniku najvec AlbumIzvor.NAJVEC_ODPRTIH skladb; skladba,
            // ki se ni na vrsti, ne potece (rok nedejavnosti za album, prej 5 min - album je obstal po 4 skladbah).
            val izvor = AlbumIzvor(viri, UsenetUsb.ovij(c, odtisIzdaje, nntp::body), profil)
            val st = UsenetStreznik(izvor, nedejavnostMs = UsenetLastniPravila.NEDEJAVNOST_ALBUMA_MS)
            izvor.pripraviVnaprej(0)    // povezava NNTP in prva skladba med pripravo predvajalnika
            s.strezniki = listOf(st)
            val skladbe = viri.mapIndexed { i, (ime, _) -> UsenetGlasbaPravila.imeSkladbe(ime) to st.urlSkladbe(i) }
            if (skladbe.isEmpty()) { koncaj(s); return Album(emptyList(), "luknja") }
            if (stara != null) {
                // Bazen preide na nov album; star album zapre samo svoj streznik.
                stara.lastnikBazena = false
                s.lastnikBazena = true
                koncaj(stara)
            }
            synchronized(zaklep) { seja = s }
            Log.i(TAG, "glasba: album pripravljen (${skladbe.size} skladb)${if (stara != null) ", prejsnji zaprt" else ""}")   // brez imen
            Album(skladbe)
        } catch (e: Throwable) {
            if (e is InterruptedException || e is java.io.InterruptedIOException) Thread.currentThread().interrupt()
            Log.i(TAG, "glasba: ${e.javaClass.simpleName}")
            val s = nova
            if (s != null) koncaj(s) else if (stara == null) meje.sprosti(p)
            Album(emptyList(), razlog(e))
        }
    }

    /** Konec predvajanja ali »Pozabi«: zapre streznik, bralnik in bazen trenutnega filma. Varno veckrat in iz katerekoli niti. */
    fun ustavi() {
        val s = synchronized(zaklep) { seja.also { seja = null } } ?: return
        koncaj(s)
    }

    private fun koncaj(s: Seja) {
        if (!s.zaprta.compareAndSet(false, true)) return
        synchronized(zaklep) { if (seja === s) seja = null }
        try { s.streznik?.close() } catch (_: Throwable) { }
        try { s.tovarnaMedia3?.close() } catch (_: Throwable) { }
        s.strezniki.forEach { try { it.close() } catch (_: Throwable) { } }
        if (!s.lastnikBazena) return   // bazen je izposojen (album, ki igra) ali predan novemu albumu
        try { s.nntp.close() } catch (_: Throwable) { }
        s.meje.sprosti(s.ponudnik)
    }

    /** Razlog za dnevnik in okno: stalen niz brez message-id, imen datotek ali gostitelja. */
    private fun razlog(e: Throwable): String = when (e) {
        is UsenetNntp.NapakaNntp -> e.vrsta.name.lowercase()
        is UsenetRar.NapakaRar -> e.izid.name.lowercase()
        is UsenetTok.NapakaToka -> e.izid.name.lowercase()
        is UsenetNzb.NapakaNzb -> "nzb"
        else -> "omrezje"
    }

    private fun napaka(opis: String) = TorBox.Izid(napaka = UsenetLastniPravila.NAPAKA, opis = opis, ponudnik = UsenetLastniPravila.PONUDNIK)

    /** URL zadnje seje filma (tudi zaprte): IzbirniVir z njim loci »seja zaprta« od tujega naslova. */
    @Volatile private var zadnjiUrlFilma: String? = null
    fun zadnjiUrl(): String? = zadnjiUrlFilma

    /** URL trenutnega streznika in tovarna Media3 za neposredno predvajanje (GEMINI-US-1). */
    fun trenutnaSeja(): Pair<String?, UsenetMedia3Vir.Tovarna?>? {
        val s = synchronized(zaklep) { seja } ?: return null
        val url = s.streznik?.url ?: s.strezniki.firstOrNull()?.url
        return url to s.tovarnaMedia3
    }
}

/** Celostevilska sistemska lastnost (samo stikala za meritev, nastavljena z adb); null, ce je ni ali ni stevilo. */
private fun sistemska(ime: String): Int? = try {
    val c = Class.forName("android.os.SystemProperties")
    (c.getMethod("get", String::class.java).invoke(null, ime) as? String)?.trim()?.toIntOrNull()
} catch (_: Exception) {
    null
}
