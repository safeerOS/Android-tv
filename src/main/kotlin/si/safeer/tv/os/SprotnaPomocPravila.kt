package si.safeer.tv.os

/**
 * Kaj sme dobiti pomocnik sprotne pretvorbe (SprotnaPomoc.prosi) - cista pravila brez Androida
 * (tests/SprotnaPomocPravilaTest.kt).
 *
 * Vodja 5. 11. 2026: prosi() je pomocniku poslal `sk.zvok` nespremenjen. Pri virih z zetonom (debrid, osebni dodatki,
 * Webtor, IPTV z racunom) je to nadomestek SkrivniDodatki (»https://<gostitelj>/safeer-skrito-<odtis>«), zato je pomocnik
 * dobil lazen naslov in pretvorba ni mogla zaceti. Pravi naslov nosi zeton uporabnikovega racuna: dobi ga SAMO naprava
 * v ozjem krogu te naprave (DostopPravila.OZJI_KROG), enako glave toka (kljuc vira API, piskotki). Napravi zunaj ozjega
 * kroga takega vira ne damo - za ta video je ne izberemo.
 *
 * Pregled 6. 11. 2026:
 * - H1: vir na napravi v Linku (racunalnik, NAS) gre pomocniku s `fp` in `token` streznika datotek - token je nosilni
 *   zeton TE naprave pri tistem strezniku (vse datoteke, ki jih ta naprava sme brati), zato velja kot skrivnost.
 * - H2: surov naslov z zetonom (ni bil zamenjan z nadomestkom, npr. tok, ki ga je dodatek vrnil sproti) prepozna
 *   SkrivnostiPravila po zgradbi - tudi tak gre samo ozjemu krogu.
 */
object SprotnaPomocPravila {
    /** Koncnica id-ja skladbe, ki igra iz sprotnega toka pomocnika. */
    const val PRIPONA = "#live"

    fun izvirniId(id: String): String = id.removeSuffix(PRIPONA)

    /**
     * Konec toka je res konec posnetka: tok se konca tudi, ko ga pomocnik ustavi (previjanje) ali odpove, takrat pa vrsta
     * ne sme na naslednji posnetek. Neznano trajanje = konec.
     */
    fun tokKoncan(polozajMs: Long, trajanjeMs: Long): Boolean = trajanjeMs <= 0L || polozajMs >= trajanjeMs - 10_000L

    enum class PoToku { CAKAJ, NAPREJ, KONEC, VPRASAJ }

    /** Tok pomocnika se je koncal: previjanje caka na novega; pred koncem posnetka pove pomocnik, ali je pretvoril vse. */
    fun poToku(previja: Boolean, polozajMs: Long, trajanjeMs: Long): PoToku = when {
        previja -> PoToku.CAKAJ
        tokKoncan(polozajMs, trajanjeMs) -> PoToku.NAPREJ
        else -> PoToku.VPRASAJ
    }

    /** Odgovor video.stream_status; [pretvorjen] null = naprava ne odgovori, toka nima ali ukaza ne pozna. */
    fun poOdgovoru(pretvorjen: Boolean?, napaka: String): PoToku =
        if (pretvorjen == true && napaka.isBlank()) PoToku.NAPREJ else PoToku.KONEC

    /** Jeziki zvoka za pomocnika: najprej ta, ki igra, nato [zeleni]. */
    fun jeziki(igra: String?, zeleni: List<String>): List<String> =
        (listOfNotNull(igra?.takeIf { it.isNotBlank() && it != "und" }) + zeleni).distinct()

    /** Pomocnik nima domacega naslova (mobilni podatki): datoteke doma ne doseze, film s spleta bi mu porabil podatke. */
    fun zdoma(url: String, brezOmrezja: String): Boolean =
        try { java.net.URI(url).host == brezOmrezja } catch (_: java.net.URISyntaxException) { false }

    /** DTS in TrueHD telefoni navadno ne znajo brati, ffmpeg na racunalniku ju zna: naprava brez njega pride na vrsto zadnja. */
    fun ocenaZvoka(ocena: Long, mime: String, ffmpeg: Boolean): Long =
        if (ocena > 1 && !ffmpeg && (mime.startsWith("audio/vnd.dts") || mime == "audio/true-hd")) 1L else ocena

    /** Razlog iz host.info ali zavrnitve toka, ki mine sam (gradnja na racunalniku, drug tok). */
    fun zacasnoZaseden(razlog: String): Boolean = razlog == "preobremenjen" || razlog == "malo_pomnilnika"

    /** Kako se je iskanje pomocnika koncalo. ODSEL = uporabnik je zapustil zaslon, ZAMENJANO = velja novejse iskanje ali izbira. */
    enum class Izid { USPEH, NIHCE, ODSEL, ZAMENJANO }

    enum class Vrnitev { NIC, PRIPRAVA, PREVIJANJE, NAPAKA, SLED }

    /** Kaj zaslon ob vrnitvi nadaljuje; [isce] = iskanje se tece, [napaka] = predvajalnik stoji zaradi dekodiranja ali toka pomocnika. */
    fun obVrnitvi(priprava: Boolean, previjanje: Boolean, isce: Boolean, napaka: Boolean, prekinjenaSled: Boolean): Vrnitev = when {
        priprava -> Vrnitev.PRIPRAVA
        previjanje -> Vrnitev.PREVIJANJE
        isce -> Vrnitev.NIC
        napaka -> Vrnitev.NAPAKA
        prekinjenaSled -> Vrnitev.SLED
        else -> Vrnitev.NIC
    }

    /** S poizvedbami vred priblizno minuta. */
    const val PREMOR_MS = 10_000L
    const val NAJVEC_POSKUSOV = 5
    /** Nihce ni odgovoril: mrtvo povezavo s srediscem Link zazna sele po 15 s (WP28 S 26. 12. 2026), dlje pa ne cakamo zaman. */
    const val NAJVEC_MOLKOV = 2

    /** Nihce ni prevzel, a kdo je samo zacasno zaseden. Brez znanega [mesto] ne: pozen tok bi zacel igrati sam od sebe. */
    fun vprasajZnova(zaseden: Boolean, poskus: Int, mesto: Int?, molk: Boolean = false): Boolean =
        mesto != null && (zaseden && poskus < NAJVEC_POSKUSOV || molk && poskus < NAJVEC_MOLKOV)

    /**
     * Seznam ob datoteki, ki je ta naprava ne zna predvajati: pred preskokom na naslednjo pocaka, da odprt zaslon vprasa
     * pomocnike ([brezPomoci] = za to datoteko ne more pomagati nihce).
     */
    fun cakajPomoc(imaNaslednjo: Boolean, zaslonOdprt: Boolean, sprotniTok: Boolean, napakaDekodiranja: Boolean, brezPomoci: Boolean): Boolean =
        imaNaslednjo && zaslonOdprt && !sprotniTok && napakaDekodiranja && !brezPomoci

    /** Ali je z zaustavljenim tokom koncan tudi posnetek; [pretvorjen] = pomocnik je potrdil, da je pretvoril vse. */
    fun posnetekKoncan(previja: Boolean, polozajMs: Long, trajanjeMs: Long, pretvorjen: Boolean): Boolean =
        when (poToku(previja, polozajMs, trajanjeMs)) { PoToku.NAPREJ -> true; PoToku.VPRASAJ -> pretvorjen; else -> false }

    enum class Seznam { ODLOZI, OHRANI, OBNOVI, POCISTI }

    /**
     * Seznam datotek (iz mape) ob zagonu predvajanja [id]: ko eno prevzame pomocnik, seznam pocaka in se nadaljuje po njej
     * ali ob vrnitvi na izvirnik. [odlozen] in [trenutni] sta id-ja datoteke cakajocega seznama in tega, kar igra.
     */
    fun seznam(id: String, velikost: Int, odlozen: String?, trenutni: String?, velikostTrenutnega: Int): Seznam {
        val izvirnik = izvirniId(id)
        return when {
            velikost != 1 -> Seznam.POCISTI
            odlozen == izvirnik -> if (id == izvirnik) Seznam.OBNOVI else Seznam.OHRANI
            id != izvirnik && trenutni == izvirnik && velikostTrenutnega > 1 -> Seznam.ODLOZI
            else -> Seznam.POCISTI
        }
    }

    /** Naslov sam nosi skrivnost: nadomestek SkrivniDodatki ali po zgradbi skrivni naslov (dodatek, tok, zeton v poizvedbi). */
    fun skrivnostVNaslovu(zvok: String): Boolean =
        SkrivnostiPravila.jeNadomestek(zvok) || SkrivnostiPravila.jeSkrivenNaslov(zvok) || !SkrivnostiPravila.smeMedVseNaprave(zvok)

    /** Vir nosi skrivnost: naslov ([skrivnostVNaslovu]), glave toka (proxyHeaders) ali zeton streznika datotek ([imaStreznik]). */
    fun nosiSkrivnost(zvok: String, imaGlave: Boolean, imaStreznik: Boolean = false): Boolean =
        imaGlave || imaStreznik || skrivnostVNaslovu(zvok)

    /** Ali sme pomocnik dobiti ta vir: brez skrivnosti vsak, s skrivnostjo samo ozji krog. */
    fun sme(nosiSkrivnost: Boolean, vOzjemKrogu: Boolean): Boolean = !nosiSkrivnost || vOzjemKrogu

    /**
     * Naslov za pomocnika: pravi ([dejanski]) samo napravi v ozjem krogu, ce je [zvok] nadomestek; brez nadomestka
     * nespremenjen. null = te naprave za ta vir ne prosimo.
     */
    fun naslov(zvok: String, vOzjemKrogu: Boolean, dejanski: (String) -> String): String? = when {
        !SkrivnostiPravila.jeNadomestek(zvok) -> if (vOzjemKrogu || !skrivnostVNaslovu(zvok)) zvok else null
        !vOzjemKrogu -> null
        else -> dejanski(zvok).takeIf { !SkrivnostiPravila.jeNadomestek(it) }
    }

    /** Glave toka samo napravi v ozjem krogu (prazno, ce jih ni). */
    fun glave(glave: Map<String, String>, vOzjemKrogu: Boolean): Map<String, String> = if (vOzjemKrogu) glave else emptyMap()
}
