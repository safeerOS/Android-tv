package si.safeer.tv.os

/**
 * Naloga 113: posnetek YouTube iz glasbenega seznama (npr. seznam z zalozniskimi posnetki, ki jih vgradni predvajalnik
 * zavrne) - ciste odlocitve brez Androida (preizkus: tests/YoutubeVrstaPravilaTest.kt).
 *
 * Prva pot je zvok prek nasega predvajalnika Media3 ([YoutubeZvok], odjemalec VISIONOS - ista pot kot »Predvajaj na
 * zvocniku«): ne potrebuje vgradnje (Error 150/152/153 ga ne zadeva), ne potrebuje strani m.youtube.com v WebView (ta na
 * Android TV obvisi brez sporocila) in ne odklepa DRM (posnetek z DRM ostane na spletni strani ali se preskoci).
 * Spletna stran ([SpletniIgralec]) je rezerva; ce v [ROK_ZASTOJA_MS] ne zacne igrati, gre vrsta naprej z obvestilom.
 */
object YoutubeVrstaPravila {
    enum class Pot { MEDIA3, SPLETNA_STRAN }

    /** Toliko casa ima stran (vgradni predvajalnik ali polna stran) od nalaganja, da zacne igrati. */
    const val ROK_ZASTOJA_MS = 15_000L

    /** Po toliko zaporednih zastojih vrsta obstane (ne preletimo celega seznama brez zvoka). */
    const val NAJVEC_ZAPOREDNIH_ZASTOJEV = 3

    /**
     * Kako zaceti posnetek iz vrste: posnetek YouTube gre najprej v Media3. Na zvocniku v omrezju odloca obstojeca pot
     * ([GlasbaStoritev.naZvocnikVVrsti]); posnetek, za katerega YouTube nedavno ni dal toka (DRM, ni na voljo), gre
     * naravnost na spletno stran - ne cakamo se enkrat na isti »ne«.
     */
    // Lastnik 21. 12. 2026: »Player ... da predvaja neposredni tok« - tudi video; sliko da seznam HLS (prej samo zvok, zato stran).
    fun pot(jeYoutube: Boolean, naZvocniku: Boolean, znanoNe: Boolean): Pot =
        if (jeYoutube && !naZvocniku && !znanoNe) Pot.MEDIA3 else Pot.SPLETNA_STRAN

    /**
     * Stran obvisi: od nalaganja je minil rok, predvajanje ni nikoli steklo (polozaj 0, medij ni pripravljen), uporabnik
     * pa zeli, da igra (pavza ni zastoj). Prej je tak posnetek ostal v BUFFERING za vedno, brez sporocila.
     */
    fun zastoj(odNalaganjaMs: Long, polozajMs: Long, pripravljeno: Boolean, zelja: Boolean, nepreverjenoIgra: Boolean = false,
               nepreverjenoDolgo: Boolean = false, trajanjeDolgo: Boolean = false, tekMs: Long = odNalaganjaMs,
               zvokIgra: Boolean = false): Boolean =
        zelja && !pripravljeno && polozajMs <= 0L && odNalaganjaMs >= ROK_ZASTOJA_MS &&
            // 13. 12. 2026 (TV): skladba je igrala, okvir pa prvega porocila se ni poslal - sistem javlja aktiven zvok (STREAM_MUSIC);
            // ponovno nalaganje bi jo zagnalo od zacetka. Odlog je omejen (rok + podaljsek), potem velja prejsnje pravilo.
            !(zvokIgra && odNalaganjaMs < ROK_ZASTOJA_MS + NEPREVERJENO_PODALJSEK_MS) &&
            !(nepreverjenoIgra && (
                odNalaganjaMs < ROK_ZASTOJA_MS + NEPREVERJENO_PODALJSEK_MS ||
                    // dolg posnetek (okvir javi vsaj 90 s) z enakomernim casom: brez meje (skladba, ki igra, se ne preskoci)
                    (nepreverjenoDolgo && trajanjeDolgo) ||
                    // enakomeren cas brez dolgega trajanja (11. 12.: skladba ob kratkem ali neznanem d): odlog le do zgornje meje
                    (nepreverjenoDolgo && tekMs < NEPREVERJENO_ZGORNJA_MS)))

    /**
     * Pregled 2.1.241 (S1): okvir drugega izvora z enakomerno tekocim casom, a brez javljenega dolgega trajanja (skladba brez d,
     * oglas, zanka, promocijski video), zastoja ne odlozi za vedno - najvec do te meje od nalaganja (dolga skladba, ki bi presegla
     * mejo, ob njej poskusi znova, kot pred 11. 12.; oglas ali zanka se tako ne zadrzita neomejeno).
     */
    const val NEPREVERJENO_ZGORNJA_MS = 600_000L

    /** Odlocitev vodje 5. 11. 2026 (N4): oglasi so obicajno krajsi od 60 s; posnetek z vsaj tem trajanjem je verjetno skladba. */
    const val NEPREVERJENO_DOLGO_S = 90.0
    /** Toliko zaporednih novih porocil okvirja z enakomerno narascajocim casom (porocilo vsako sekundo). */
    const val NEPREVERJENO_ENAKOMERNIH = 3
    /** Tik po koncu enakomerne serije (skladba se je koncala, naslednja se zacenja) okvir se ne steje za zastoj: serija se obnovi v nekaj sekundah. */
    const val NEPREVERJENO_MED_SKLADBAMA_MS = 10_000L
    /** Serija enakomernega casa, krajsa od tega (s), je zanka (oglas, promocijski posnetek), ne skladba. */
    const val NEPREVERJENO_KRATKA_S = 60.0
    /** Toliko kratkih serij v [NEPREVERJENO_OKNO_KRATKIH_MS] pomeni zanko: odlog zastoja preneha (pregled 13. 12. 2026, najdba 9). */
    const val NEPREVERJENO_KRATKIH_V_OKNU = 5
    const val NEPREVERJENO_OKNO_KRATKIH_MS = 600_000L
    /** Najvecji rast casa t med dvema porociloma, ki se se steje za predvajanje (vecji skok je preskok v posnetku). */
    const val NEPREVERJENO_NAJVEC_SKOK_S = 5.0

    /**
     * Sledenje nepreverjenemu znaku okvirja drugega izvora (SpletniIgralec): [igra] = znak v zadnjih [NEPREVERJENO_ROK_MS];
     * [dolgIgra] = poleg tega cas t (trajanje d ni pogoj za odlog, 11. 12. 2026) v zadnjih [NEPREVERJENO_ENAKOMERNIH]
     * porocilih narasca enakomerno (prirastek t med 0,5- in 1,5-kratnikom casa med porociloma po uri strani, [cas] = cas
     * prejema v ms). Samo za odlog zastoja: dolgIgra ga odlozi (brez meje samo ob [trajanjeDolgo], sicer do [NEPREVERJENO_ZGORNJA_MS]), igra najvec za
     * [NEPREVERJENO_PODALJSEK_MS]. Stoji t (zamrznjen oglas, prazen predvajalnik) - stevec na 0, velja meja.
     */
    class NepreverjenoSledenje {
        private var zadnjiZnak = 0L
        private var prejT = -1.0
        private var prejCas = -1.0
        private var enakomernih = 0
        private var zadnjiD = 0.0
        /** Cas (ms), ko je enakomerna serija ([NEPREVERJENO_ENAKOMERNIH] in vec porocil) nazadnje prenehala (nova skladba v seznamu). */
        private var serijaKonec = 0L
        private val kratke = ArrayDeque<Long>()
        /** Zadnji cas (ms), ko je cas t okvirja zares napredoval (rast 0 < dt <= [NEPREVERJENO_NAJVEC_SKOK_S]); skok nazaj/naprej (preskok) se ne steje. */
        private var zadnjiNapredek = 0L

        fun znak(t: Double, d: Double, cas: Double, zdajMs: Long) {
            zadnjiZnak = zdajMs
            zadnjiD = if (d.isFinite()) d else 0.0
            if (enakomernih >= NEPREVERJENO_ENAKOMERNIH && (!t.isFinite() || t <= 0.0 || t < prejT)) {
                serijaKonec = zdajMs
                if (prejT < NEPREVERJENO_KRATKA_S) kratke.addLast(zdajMs)
            }
            while (kratke.isNotEmpty() && zdajMs - kratke.first() > NEPREVERJENO_OKNO_KRATKIH_MS) kratke.removeFirst()
            if (!t.isFinite() || t <= 0.0 || !cas.isFinite() || cas < 0.0) { enakomernih = 0; prejT = -1.0; prejCas = -1.0; return }
            if (cas == prejCas) return  // isto porocilo okvirja kot ob prejsnjem tiku
            if (prejT >= 0.0) {
                if (t > prejT && t - prejT <= NEPREVERJENO_NAJVEC_SKOK_S) zadnjiNapredek = zdajMs
                else if (t < prejT || t - prejT > NEPREVERJENO_NAJVEC_SKOK_S) zadnjiNapredek = 0L  // skok: napredek ni dokazan, dokler ne tece znova
            }
            if (prejT >= 0.0 && cas > prejCas) {
                val dt = t - prejT
                val du = (cas - prejCas) / 1000.0
                enakomernih = if (dt > 0.0 && dt >= du * 0.5 && dt <= du * 1.5) enakomernih + 1 else 0
            } else enakomernih = 0
            prejT = t
            prejCas = cas
        }

        fun igra(zdajMs: Long): Boolean = nepreverjenoIgra(zadnjiZnak, zdajMs)

        /** Okvir je javil trajanje vsaj [NEPREVERJENO_DOLGO_S] (odlocitev vodje 5. 11. 2026): verjetno skladba, ne oglas. */
        fun trajanjeDolgo(): Boolean = zadnjiD >= NEPREVERJENO_DOLGO_S

        /** Dolzina tekoce enakomerne serije v ms (cas t okvirja od zadnjega skoka nazaj): skladba, ki igra, ni vec nalozena odkar je stran. */
        fun tekMs(): Long = if (prejT >= 0.0) (prejT * 1000.0).toLong() else 0L

        // Lastnik 11. 12. 2026: trajanja ne zahtevamo vec (okvir ga pogosto ne javi ali je kratko) - skladba, ki igra, se ni
        // smela po 45 s znova nalagati. Zamrznjen oglas ali prazen predvajalnik ima t, ki stoji, in ga stevec ne sprejme.
        fun dolgIgra(zdajMs: Long): Boolean = igra(zdajMs) && kratke.size < NEPREVERJENO_KRATKIH_V_OKNU &&
            (enakomernih >= NEPREVERJENO_ENAKOMERNIH || (serijaKonec > 0L && zdajMs - serijaKonec < NEPREVERJENO_MED_SKLADBAMA_MS) ||
                // 13. 12. 2026: cas t zares napreduje (tudi ce porocila niso enakomerna): skladba igra - zastoj ob 45 s ne sme ponovno nalozit strani
                (zadnjiNapredek > 0L && zdajMs - zadnjiNapredek < NEPREVERJENO_ROK_MS))
    }

    /**
     * Peti slepi pregled 5. 11. 2026 (N4): okvir oglasa ima tudi nas posrednik s kljucem in vsako sekundo javi »igra« - zastoj
     * je bil preklican brez meje. Nepreverjen znak rok zastoja podaljsa najvec za toliko (na nalaganje strani), potem velja
     * pravi zastoj (preskok, NI_TOKA) - razen ce okvir javi dolg posnetek, ki enakomerno tece ([NepreverjenoSledenje.dolgIgra]).
     */
    const val NEPREVERJENO_PODALJSEK_MS = 30_000L

    /** Rok svezine znaka »okvir drugega izvora igra« (POSREDNIK_JS posilja vsako sekundo; STANJE_JS ga vrne do 3 s). */
    const val NEPREVERJENO_ROK_MS = 3_000L

    /**
     * Cetrti slepi pregled 5. 11. 2026 (N-E): okvir drugega izvora (predvajalnik na CDN, ni na IZVORI_PREDVAJALNIKA) je v
     * zadnjih [NEPREVERJENO_ROK_MS] javil, da igra. Uporablja se SAMO za preklic zastoja (skladba, ki igra v okvirju, ni vec
     * oznacena NI_TOKA in preskocena); nikoli za polozaj, konec ali preskok. [od] 0 = nikoli.
     */
    fun nepreverjenoIgra(od: Long, zdaj: Long): Boolean = od > 0L && zdaj >= od && zdaj - od < NEPREVERJENO_ROK_MS

    /** Po zastoju: naslednja skladba, ce obstaja in nismo ze [NAJVEC_ZAPOREDNIH_ZASTOJEV]-krat zapored obstali. */
    fun naprejPoZastoju(zaporedniZastoji: Int, imaNaslednjo: Boolean): Boolean =
        imaNaslednjo && zaporedniZastoji < NAJVEC_ZAPOREDNIH_ZASTOJEV

    /**
     * Lastnik 27. 10. 2026 13:48 (testni telefon): YouTube je zvocni tok zavrnil (HTTP 403) pri VSAKI skladbi albuma,
     * predvajalnik pa je vsake ~4 s skocil na naslednjo, brez zvoka in brez konca (»ko zelim prekiniti, tudi ne gre«).
     * Zavrnjen tok (403/410) glasbe z YouTuba: skladba gre na spletno stran (rezerva, kot prej), ne na naslednjo.
     */
    // Zunanji pregled 3. 11. 2026: 403 od googlevideo pri zvoku odpre stran vedno - tudi pri posnetku, ki je video
    // (prej je sel tak na naslednjo skladbo ali obstal).
    fun tokZavrnjen(http: Int, jeYoutube: Boolean): Boolean = jeYoutube && (http == 403 || http == 410)

    /**
     * Neglasbeni deli skladbe (zacetek in konec v s, baza SponsorBlock) -> preskoki v ms, urejeni in zdruzeni. Bazo pise
     * skupnost: ce bi od posnetka ostalo manj kot desetina ali dolzine ne poznamo, se ne preskoci nic.
     */
    fun preskoki(deli: List<Pair<Double, Double>>, trajanjeMs: Long): List<Pair<Long, Long>> {
        val ven = ArrayList<Pair<Long, Long>>()
        val urejeni = deli.map { (it.first * 1000).toLong() to minOf((it.second * 1000).toLong(), trajanjeMs) }
            .filter { it.first < it.second }.sortedBy { it.first }
        for ((od, konec) in urejeni) {
            val zadnji = ven.lastOrNull()
            if (zadnji != null && od <= zadnji.second) ven[ven.lastIndex] = zadnji.first to maxOf(zadnji.second, konec)
            else ven.add(od to konec)
        }
        return if (ven.sumOf { it.second - it.first } > trajanjeMs * 9 / 10) emptyList() else ven
    }

    /** Seznam HLS, ki ga predvajalnik ne razume (3000-3999) ali ne dekodira (4000-4999), igra stran; izpad povezave (2000-2999) se ponovi. */
    fun hlsNeGre(koda: Int, bilHls: Boolean): Boolean = bilHls && koda in 3000..4999

    /** Skladba gre na stran sele, ko sta zavrnjena HLS in neposredni naslov; [video] ima samo HLS (neposredni je le zvok). */
    fun obeZavrnjeni(hls: Boolean, neposredni: Boolean, video: Boolean): Boolean = hls && (neposredni || video)

    /**
     * Lastnik 21. 12. 2026 (TV, glasba): vgradni predvajalnik (youtube.com/embed) se je sredi skladbe ustavil sam (44 s, 46 s),
     * polna stran je isti skladbi odigrala do konca. Zato je polna stran prva, vgradni predvajalnik pa rezerva v istem pogledu,
     * enkrat na skladbo; nato samo zvok ([rezervaZvok]) in sele potem naslednja ([naprejPoZastoju]).
     */
    fun poZastojuVgradna(vgradnaPoskusena: Boolean, imaVgradno: Boolean): Boolean = imaVgradno && !vgradnaPoskusena

    /** Nobena stran ne igra: posnetek YouTube, ki ni film ([GlasbaStoritev.zvokIzVidea]), gre enkrat v Media3 kot zvok. */
    fun rezervaZvok(smeKotZvok: Boolean, znanoNe: Boolean, zePoskusena: Boolean): Boolean = smeKotZvok && !znanoNe && !zePoskusena

    const val ROK_IZGINIL_MS = 3_000L

    /**
     * Medij je v tem dokumentu ze igral, nato ga na strani ni vec: ne cakamo [ROK_ZASTOJA_MS]. Zvok sistema pomeni, da manjka
     * samo porocilo okvirja, ne skladba. Nov dokument dobi poln rok nalaganja, [zadnjeMesto] pa ostane za nadaljevanje.
     */
    class Izginotje {
        var zadnjeMesto = 0L
            private set
        private var igral = false
        private var od = 0L

        fun novDokument() { igral = false; od = 0L }

        fun porocilo(polozajMs: Long, zelja: Boolean, zdaj: Long) {
            if (polozajMs > 0L) { zadnjeMesto = polozajMs; igral = true }
            if (polozajMs > 0L || !zelja) od = 0L else if (igral && od == 0L) od = zdaj
        }

        fun velja(zdaj: Long, zvokIgra: Boolean): Boolean = od > 0L && !zvokIgra && zdaj - od >= ROK_IZGINIL_MS
    }

    /**
     * Zacetek rezerve (s): zadnje mesto, ki ga je stran javila; ce ga ni, vsota zvoka ([nadaljujOdSek]). [cakajoceMs] = mesto,
     * na katero stran se ni prisla (tok zavrnjen sredi skladbe).
     */
    fun nadaljujSek(zadnjeMestoMs: Long, zvokMs: Long, cakajoceMs: Long = 0L): Int =
        nadaljujOdSek(maxOf(if (zadnjeMestoMs > 0L) zadnjeMestoMs else zvokMs, cakajoceMs))

    /**
     * 13. 12. 2026 (TV, 16:52 in 17:01): vgrajeni predvajalnik je skladbo ustavil sredi predvajanja (zvok ~45 s), stran pa ni javila
     * polozaja, zato je ponovno nalaganje polne strani skladbo zagnalo od zacetka. Stran dobi kot zacetek (`&t=Ns`) vsoto
     * SAMO tistih intervalov, ko je sistem javil aktiven zvok in uporabnik zeli predvajanje ([aktivniMs]); pavze, oglas in tuj zvok
     * (neaktiven tik) ne napihnejo pozicije (neodvisni pregled 13. 12. 2026). Manj kot 5 s: od zacetka. Meja 4 h.
     */
    fun nadaljujOdSek(aktivniMs: Long): Int {
        val s = (aktivniMs.coerceAtLeast(0L) / 1000L).coerceAtMost(4 * 3600L).toInt()
        return if (s < 5) 0 else s
    }

    /** Toliko casa po odhodu z zaslona predvajanja mora polozaj strani narasti, sicer stran v ozadju stoji. */
    const val ROK_OZADJA_MS = 5_000L

    /**
     * Zunanji pregled 3. 11. 2026 (Philips, Android 11): stran, odpeta z zaslona predvajanja (pogled 1x1,
     * RENDERER_PRIORITY_WAIVED), WebView na nekaterih napravah ustavi, stanje pa je kazalo, da igra. Ce je ob odhodu igrala,
     * uporabnik zeli igrati, polozaj pa v [ROK_OZADJA_MS] ni narasel: posten premor (gumb Predvajaj v docku odpre cel zaslon
     * in sele tam play). Kjer stran v ozadju igra (zvok), igra naprej - lastnik 28. 10. 2026: YouTube igra v ozadju.
     */
    fun ozadjeStoji(zelja: Boolean, igralObOdhodu: Boolean, polozajObOdhodu: Long, polozajZdaj: Long, odOdhodaMs: Long): Boolean =
        zelja && igralObOdhodu && odOdhodaMs >= ROK_OZADJA_MS && polozajZdaj <= polozajObOdhodu

    /** Toliko casa po zavrnitvi toka gre ta posnetek (ob drugi zavrnitvi drugega posnetka vsi) naravnost na stran (vsak bi sicer izgubil ~4 s). */
    const val ZAVRNJEN_VELJA_MS = 30 * 60_000L

    /**
     * Pregled TV 242 (B1): ko skladba sredi predvajanja preide z Media3 na stran (403/410), mora stran nadaljevati na istem
     * mestu, ne od 0. Vrne mesto (ms) za nadaljevanje ali null (zacetek skladbe / neznan polozaj).
     */
    fun mestoZaStran(trenutnoMs: Long, zacetekPoskusaMs: Long): Long? = maxOf(trenutnoMs, zacetekPoskusaMs).takeIf { it > 0L }

    /**
     * Pregled TV 242 (B3): kratek izpad omrezja (koda 2xxx) sredi skladbe, ki je ze igrala, se najprej poskusi znova na
     * istem mestu (najvec enkrat na 15 s); sele nato preskok. Samo ce uporabnik zeli igrati.
     */
    fun ponoviNaMestu(zacelo: Boolean, zeliIgrati: Boolean, koda: Int, mestoMs: Long, zdajMs: Long, zadnjaMs: Long): Boolean =
        zacelo && zeliIgrati && koda in 2000..2999 && mestoMs > 5_000L && zdajMs - zadnjaMs > 15_000L

    /**
     * Pregled TV 242 (B4): ena zavrnitev (potekel naslov enega posnetka) ne sme poslati VSEH skladb na stran. Za vse
     * velja sele zavrnitev DRUGEGA posnetka v [ZAVRNJEN_VELJA_MS] po prejsnji; ista skladba gre na stran vedno.
     */
    fun zavrnitevZaVse(prejsnjiId: String?, prejsnjiMs: Long, idZdaj: String?, zdajMs: Long): Boolean =
        prejsnjiId != null && idZdaj != null && prejsnjiId != idZdaj && zdajMs - prejsnjiMs < ZAVRNJEN_VELJA_MS

    /** Najvec napak predvajalnika zapored, nato predvajanje obstane z razlogom (ne preleti cele vrste brez zvoka). */
    const val NAJVEC_ZAPOREDNIH_NAPAK = 3

    /**
     * Po napaki predvajalnika naprej na naslednjo samo, ce naslednja obstaja, uporabnik ni ustavil ali dal na premor
     * ([zeliIgrati]) in ni bilo ze [NAJVEC_ZAPOREDNIH_NAPAK] napak zapored (stejejo se, dokler kaj ne zaigra).
     */
    fun naprejPoNapaki(zaporedneNapake: Int, imaNaslednjo: Boolean, zeliIgrati: Boolean): Boolean =
        imaNaslednjo && zeliIgrati && zaporedneNapake < NAJVEC_ZAPOREDNIH_NAPAK

    /**
     * Lastnik 27. 10. 2026 (testni telefon): posnetek YouTube, izbran na polici ali v zadetkih (ne iz seznama), je sel
     * mimo vrste naravnost na spletno stran (POLNI_POGON youtube.com, »stopnja=3«): sam v vrsti, zato Naprej ni delal in
     * ob koncu se je predvajalnik ugasnil. Glasba z YouTuba (ne video) zato igra kot vrsta posnetkov z zaslona - prek
     * Media3 kot seznami (naloga 113), z naslednjo skladbo ob koncu. Video ostane na strani (slika).
     */
    fun kotVrsta(jeYoutube: Boolean, video: Boolean): Boolean = jeYoutube && !video

    /**
     * Posamezen posnetek (nadaljuj, deljena povezava, predlogi), tudi video: z YouTuba gre najprej v Media3 (vrsta z enim
     * posnetkom), stran ostane rezerva. [dovoliPrevzem] false je ze rezerva po napaki Media3 - takrat stran, brez zanke.
     */
    fun posameznoPrekMedia3(jeYoutube: Boolean, dovoliPrevzem: Boolean): Boolean = dovoliPrevzem && jeYoutube
}

/**
 * Znak zavrnitve toka YouTube (pregled TV 242 B4, lastnik 13. 12. 2026): zavrnjena skladba gre na stran, vse ostale sele ob
 * zavrnitvi DRUGEGA posnetka v [YoutubeVrstaPravila.ZAVRNJEN_VELJA_MS]; uspesno predvajanje ([uspeh]) stevec ponastavi.
 */
class ZnakZavrnitve {
    private var prviId: String? = null
    private var prviMs = 0L
    private var zadnjiId: String? = null
    private var zadnjiMs = 0L
    private var vseMs = 0L

    @Synchronized fun zavrni(id: String?, zdajMs: Long) {
        if (YoutubeVrstaPravila.zavrnitevZaVse(prviId, prviMs, id, zdajMs)) vseMs = zdajMs
        prviId = id; prviMs = zdajMs; zadnjiId = id; zadnjiMs = zdajMs
    }

    /** Tok je uspesno zaigral: stevec in znak za vse odpadeta; ze zavrnjena skladba ostane na strani do izteka. */
    @Synchronized fun uspeh() { prviId = null; vseMs = 0L }

    @Synchronized fun velja(id: String, zdajMs: Long): Boolean {
        val rok = YoutubeVrstaPravila.ZAVRNJEN_VELJA_MS
        return (vseMs != 0L && zdajMs - vseMs < rok) || (zadnjiId == id && zadnjiMs != 0L && zdajMs - zadnjiMs < rok)
    }
}
