package si.safeer.tv.os

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import org.json.JSONObject
import si.safeer.tv.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Zakon solidarnosti, korak 5 (odjemalec): ta naprava videa ne zna predvajati (ni dekodirnika za obliko,
 * locljivost ali zvok) - namesto napake prosi napravo v Safeer Linku z najboljsim strojnim kodirnikom, da ga
 * sproti pretvarja v H.264/AAC in nam poslje kot tok (`video.stream`, Pretok na pomocniku).
 *
 * Nadzornik: vse naprave vprasa hkrati (host.info, 2,5 s), izbere tisto, ki sme pomagati, ima strojni kodirnik
 * za 1080p, zna prebrati izvirnik in ni ta naprava; ce zavrne (medtem ni vec moci), vzame naslednjo.
 */
object SprotnaPomoc {
    private const val TAG = "SafeerSprotnaPomoc"
    const val PRIPONA = SprotnaPomocPravila.PRIPONA

    /** Napake, pri katerih pomaga pretvorba: dekodirnik (video ali zvok) manjka, odpove ali oblike ne podpira. */
    fun jeNapakaDekodiranja(e: PlaybackException): Boolean = e.errorCode in setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)

    /** Oblika, ki je ta naprava ni zmogla (iz napake upodabljalnika): {mime, width, height} ali prazno. */
    @OptIn(UnstableApi::class)
    fun oblikaIzNapake(e: PlaybackException): JSONObject {
        val f = (e as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }?.rendererFormat ?: return JSONObject()
        return oblikaIzFormata(f)
    }

    fun oblikaIzFormata(f: androidx.media3.common.Format): JSONObject {
        val o = JSONObject()
        f.sampleMimeType?.let { o.put("mime", it) }
        if (f.width > 0 && f.height > 0) o.put("width", f.width).put("height", f.height)
        return o
    }

    /**
     * Sled, ki je ta naprava ne zmore: za vsako vrsto (video, zvok) gledamo samo IZBRANO sled. Tezava je,
     * ce izbrana video sled presega dekodirnik (4K na napravi s Full HD dekodirnikom se vrti, a zatika) ali
     * ce za vrsto ni izbrana nobena sled, ceprav obstajajo (noben zvok ni podprt -> film brez zvoka).
     * Neizbrane skupine (druga zvocna sled v DTS ob podprti AAC) NISO tezava - predvajanje tece in ga ne
     * smemo prekiniti (Stremio tok na tablici, 1. 10. 2026). Vrne obliko te sledi ali null.
     */
    @OptIn(UnstableApi::class)
    fun nepodprtaSled(tracks: androidx.media3.common.Tracks): androidx.media3.common.Format? {
        for (vrsta in intArrayOf(androidx.media3.common.C.TRACK_TYPE_VIDEO, androidx.media3.common.C.TRACK_TYPE_AUDIO)) {
            var obstaja = false
            var izbranaPodprta = false
            var izbranaNepodprta: androidx.media3.common.Format? = null
            var prvaNepodprta: androidx.media3.common.Format? = null
            for (g in tracks.groups) {
                if (g.type != vrsta) continue
                obstaja = true
                for (i in 0 until g.length) {
                    val podprta = g.getTrackSupport(i) == androidx.media3.common.C.FORMAT_HANDLED
                    if (g.isTrackSelected(i)) { if (podprta) izbranaPodprta = true else izbranaNepodprta = g.getTrackFormat(i) }
                    else if (!podprta && prvaNepodprta == null) prvaNepodprta = g.getTrackFormat(i)
                }
            }
            if (!obstaja || izbranaPodprta) continue
            if (izbranaNepodprta != null) {
                // Izbrana, a presega zmoznosti: pri videu stejemo le, ce dekodirnika za to velikost res ni
                // (raven/profil cez deklarirano se navadno predvaja); zvok, ki presega, ostane.
                if (vrsta == androidx.media3.common.C.TRACK_TYPE_VIDEO && !znaDekodirati(izbranaNepodprta)) return izbranaNepodprta
                continue
            }
            // Nobena sled te vrste ni izbrana (predvajalnik je ni mogel): vzrok je prva nepodprta.
            if (prvaNepodprta != null) return prvaNepodprta
        }
        return null
    }

    /** Ali ima ta naprava dekodirnik za obliko v njeni velikosti (brez podatkov: da). */
    fun znaDekodirati(f: androidx.media3.common.Format): Boolean {
        val mime = f.sampleMimeType ?: return true
        if (f.width <= 0 || f.height <= 0) return true
        return try {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
                .findDecoderForFormat(android.media.MediaFormat.createVideoFormat(mime, f.width, f.height)) != null
        } catch (_: Throwable) { true }
    }

    /** Vir, ki ga lahko bere le ta naprava (krajevni torrent motor 127.0.0.1): pomocnik ga ne doseze. */
    fun jeKrajevniVir(url: String): Boolean {
        val g = runCatching { android.net.Uri.parse(url).host.orEmpty() }.getOrDefault("").lowercase()
        return g.isBlank() || g == "localhost" || g == "::1" || g.startsWith("127.") || g.startsWith("[::1")
    }

    /** Ta skladba je ze sprotni tok pomocnika: ce ne gre niti ta, ne prosimo naprej. */
    fun jeSprotniTok(sk: Jamendo.Skladba): Boolean = sk.id.endsWith(PRIPONA)

    /**
     * Sprotni tok, ki ga ta naprava gleda: izvirnik (zanj se zapisuje napredek), pomocnik in zamik - tok tece od
     * [zamikMs] izvirnika naprej, zato je polozaj za uporabnika zamik + polozaj v toku, trajanje pa trajanje izvirnika.
     */
    class Tok(val izvirnik: Jamendo.Skladba, val streznikIzvirnika: DatotekeActivity.Streznik?, val oblika: JSONObject,
              val pomocnik: String, val imePomocnika: String, val id: String, val zamikMs: Long, val trajanjeMs: Long,
              /** Izdaja Usenet, ki jo pomocnik bere sam ({guid, name, ix}); null = pomocnik bere [izvirnik].zvok. */
              val usenet: JSONObject? = null)

    @Volatile var tok: Tok? = null
        private set

    /** Pomocniki, katerih tok je za izvirnik ze odpovedal (zacel se je, a umrl): naslednjic jih preskocimo. */
    private val neuspesni = ConcurrentHashMap<String, MutableSet<String>>()

    fun zabeleziNeuspeh(izvirnikId: String, pomocnik: String) {
        neuspesni.getOrPut(izvirnikId) { ConcurrentHashMap.newKeySet() }.add(pomocnik)
        Log.i(TAG, "Pomocnik $pomocnik za $izvirnikId ni uspel; naslednjic ga preskocim")
    }

    /** Tok pomocnika za [sk], ce je [sk] prav ta sprotni tok (sicer null - navadno predvajanje). */
    fun tokZa(sk: Jamendo.Skladba): Tok? = tok?.takeIf { jeSprotniTok(sk) && sk.id == it.izvirnik.id + PRIPONA }

    private val previjanj = java.util.concurrent.atomic.AtomicInteger()
    /** Previjanje caka na nov tok; stari se medtem konca, posnetek pa ne. */
    val previja: Boolean get() = previjanj.get() > 0

    /**
     * Previjanje v sprotnem toku: pomocnik tok pise sproti in ga ni mogoce previjati, zato ga prosimo za NOV tok
     * od [ciljMs] izvirnika naprej (stari tok prej ustavimo - pomocnik pretvarja le en video naenkrat). Ce isti
     * pomocnik ne more vec, isce drugega kot ob prvem predvajanju. [naKonec] true = nov tok se predvaja.
     */
    fun previj(ctx: Context, ciljMs: Long, naStanje: (String) -> Unit, obKoncu: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val t = tok ?: run { Log.i(TAG, "Previjanje: ni sprotnega toka"); obKoncu(false); return }
        previjanj.incrementAndGet()
        val naKonec = { uspeh: Boolean -> previjanj.decrementAndGet(); if (!uspeh && !previja) GlasbaStoritev.poNeuspelemPrevijanju(); obKoncu(uspeh) }
        val mesto = GlasbaStoritev.mestoVrste(t.izvirnik.id)
        val link = LinkUpravitelj.pridobi(app)
        val cilj = ciljMs.coerceAtLeast(0L).let { if (t.trajanjeMs > 0) minOf(it, (t.trajanjeMs - 2_000L).coerceAtLeast(0L)) else it }
        // Povezava s srediscem se morda ravno vzpostavlja (zaslon predvajanja jo je pravkar zahteval): pocakamo nanjo.
        koPovezan(link, 4_000) {
            val n = link.naprave.firstOrNull { it.id == t.pomocnik }
            Log.i(TAG, "Previjanje na $cilj ms: pomocnik ${t.pomocnik} ${if (n == null) "ni v Linku" else "je v Linku"}, povezan=${link.povezan}")
            if (!link.povezan || n == null) {
                poskusi(app, t.izvirnik, t.streznikIzvirnika, t.oblika, cilj, t.trajanjeMs, naStanje, naKonec, mesto); return@koPovezan
            }
            naStanje(app.getString(R.string.os_sprotno_pretvarja, t.imePomocnika))
            link.ukaz(n.id, "video.stream_stop", JSONObject().put("id", t.id), 5_000, LinkOdjemalec.Odgovor { _, _ ->
                prosi(app, link, listOf(n), 0, t.izvirnik, t.streznikIzvirnika, t.oblika, cilj, t.trajanjeMs, naStanje, t.usenet, mesto) { uspeh ->
                    if (uspeh) naKonec(true)
                    else poskusi(app, t.izvirnik, t.streznikIzvirnika, t.oblika, cilj, t.trajanjeMs, naStanje, naKonec, mesto)
                }
            })
        }
    }

    /** Id toka, za katerega je pomocnik potrdil, da je pretvoril ves posnetek. */
    @Volatile var pretvorjen: String? = null

    /** Tok se je koncal pred koncem posnetka: ali ga je pomocnik pretvoril do konca (trajanje vira je napacno) ali prekinil. */
    fun vprasajKonec(ctx: Context, t: Tok, odgovor: (SprotnaPomocPravila.PoToku) -> Unit) {
        LinkUpravitelj.pridobi(ctx.applicationContext).ukaz(t.pomocnik, "video.stream_status", JSONObject().put("id", t.id), 5_000,
            LinkOdjemalec.Odgovor { izid, _ ->
                val d = izid?.optJSONObject("data")
                odgovor(SprotnaPomocPravila.poOdgovoru(d?.takeIf { it.has("done") }?.optBoolean("done"), d?.optString("error").orEmpty()))
            })
    }

    /** Zakaj je tok odpovedal, ve samo pomocnik (TV vidi le prazen tok): vzrok gre v dnevnik. */
    fun zapisiVzrok(ctx: Context, t: Tok) {
        LinkUpravitelj.pridobi(ctx.applicationContext).ukaz(t.pomocnik, "video.stream_status", JSONObject().put("id", t.id), 5_000,
            LinkOdjemalec.Odgovor { izid, napaka ->
                val vzrok = izid?.optJSONObject("data")?.optString("error").orEmpty().ifBlank { izid?.optString("code").orEmpty() }.ifBlank { napaka.orEmpty() }
                Log.i(TAG, "Vzrok pri ${t.pomocnik}: ${vzrok.filter { it.isLetterOrDigit() || it in "_- ." }.take(80)}")
            })
    }

    /** Ali je naprava [id] v ozjem krogu TE naprave (DostopPravila.OZJI_KROG); napaka = ne. */
    private fun vOzjemKrogu(app: Context, id: String): Boolean = try {
        si.safeer.tv.cast.Dostop.zmoznosti(app, id).containsAll(si.safeer.tv.cast.DostopPravila.OZJI_KROG)
    } catch (_: Throwable) { false }

    /** Poklice [nato] takoj, ko je Link povezan in pozna naprave, najpozneje pa po [najvecMs] (tudi brez povezave). */
    private fun koPovezan(link: LinkUpravitelj, najvecMs: Long, nato: () -> Unit) {
        val glavna = android.os.Handler(android.os.Looper.getMainLooper())
        val zacetek = System.currentTimeMillis()
        glavna.post(object : Runnable {
            override fun run() {
                if ((link.povezan && link.naprave.isNotEmpty()) || System.currentTimeMillis() - zacetek >= najvecMs) nato()
                else glavna.postDelayed(this, 250)
            }
        })
    }

    /**
     * Ocena pomocnika (0 = ne pride v postev): strojni kodirnik pred programskim (racunalnik s ffmpeg brez
     * VAAPI), nato najvecja sirina H.264 kodirnika, nato jedra.
     */
    fun ocena(info: JSONObject, oblika: JSONObject): Long {
        if (info.optJSONObject("pomoc")?.optBoolean("lahko", true) == false) return 0
        val gpu = info.optJSONObject("gpu") ?: return 0
        val strojno = gpu.optBoolean("strojno")
        if (!strojno && !gpu.optBoolean("ffmpeg")) return 0
        var sirina = 0
        val k = gpu.optJSONArray("kodirniki")
        for (i in 0 until (k?.length() ?: 0)) {
            val e = k!!.optJSONObject(i) ?: continue
            if (e.optString("vrsta") in setOf("avc", "h264")) sirina = maxOf(sirina, e.optInt("sirina", 1920))
        }
        if (sirina < 1920) return 0
        // Ali zna prebrati izvirnik (dekodirniki, kot jih javi host.info); brez podatkov preveri pomocnik sam.
        val mime = oblika.optString("mime").removePrefix("video/")
        val dek = gpu.optJSONArray("dekodirniki")
        if (mime.isNotBlank() && oblika.optInt("width") > 0 && dek != null) {
            val w = maxOf(oblika.optInt("width"), oblika.optInt("height")); val h = minOf(oblika.optInt("width"), oblika.optInt("height"))
            var zna = false
            for (i in 0 until dek.length()) {
                val d = dek.optJSONObject(i) ?: continue
                if (d.optString("vrsta") != mime) continue
                val dw = maxOf(d.optInt("sirina"), d.optInt("visina")); val dh = minOf(d.optInt("sirina"), d.optInt("visina"))
                if (w <= dw && h <= dh) { zna = true; break }
            }
            if (!zna) return 0
        }
        val o = (if (strojno) 1_000_000_000L else 0L) + sirina.toLong() * 1000 + (info.optJSONObject("cpu")?.optInt("jedra") ?: 0)
        return SprotnaPomocPravila.ocenaZvoka(o, oblika.optString("mime"), gpu.optBoolean("ffmpeg"))
    }

    /**
     * Poskusi predvajati [sk] prek pomocnika. [naStanje] dobi sporocilo za zaslon, [naKonec] true, ce je
     * pomocnik prevzel (predvajanje se je znova zacelo), sicer false (prikazi navadno napako).
     */
    fun poskusi(ctx: Context, sk: Jamendo.Skladba, streznik: DatotekeActivity.Streznik?, oblika: JSONObject,
                pozicijaMs: Long, trajanjeMs: Long, naStanje: (String) -> Unit, naKonec: (Boolean) -> Unit,
                /** Mesto vrste ob zacetku: iskanje traja sekunde, uporabnik gre lahko medtem naprej. */
                mesto: Int? = GlasbaStoritev.mestoVrste(sk.id)) {
        val app = ctx.applicationContext
        val link = LinkUpravitelj.pridobi(app)
        // Lastnik 5. 11. 2026: Usenet (krajevni streznik lastnega pogona ali izdaja, ki je TV sploh ne bere) - pomocnik
        // ne dobi naslova 127.0.0.1, ampak identiteto izdaje in jo prebere sam s svojim racunom.
        val usenet = UsenetPomocniki.identitetaVira(sk.zvok)
        if (usenet != null && !link.jeKrajevni() && !jeSprotniTok(sk)) {
            koPovezan(link, 4_000) { poskusiPovezan(app, link, sk, null, oblika, pozicijaMs, trajanjeMs, naStanje, naKonec, usenet, mesto) }
            return
        }
        if (link.jeKrajevni() || jeSprotniTok(sk) || !(sk.zvok.startsWith("http://") || sk.zvok.startsWith("https://"))
            || jeKrajevniVir(sk.zvok)) {
            Log.i(TAG, "Pomocnika ne iscem: krajevni=${link.jeKrajevni()} sprotni=${jeSprotniTok(sk)} vir=${Zasebno.zaDnevnik(sk.zvok)}")
            naKonec(false); return
        }
        // Povezava s srediscem se morda ravno vzpostavlja (zaslon predvajanja jo je pravkar zahteval): pocakamo nanjo.
        koPovezan(link, 4_000) { poskusiPovezan(app, link, sk, streznik, oblika, pozicijaMs, trajanjeMs, naStanje, naKonec, null, mesto) }
    }

    private fun poskusiPovezan(app: Context, link: LinkUpravitelj, sk: Jamendo.Skladba, streznik: DatotekeActivity.Streznik?, oblika: JSONObject,
                               pozicijaMs: Long, trajanjeMs: Long, naStanje: (String) -> Unit, naKonec: (Boolean) -> Unit,
                               usenet: JSONObject?, mesto: Int?) {
        if (!link.povezan) { Log.i(TAG, "Pomocnika ne iscem: Link ni povezan"); naKonec(false); return }
        // Tudi racunalnik (Safeer Control s ffmpeg) je pomocnik: host.info pove gpu.kodirniki, sicer ocena 0.
        val ze = neuspesni[sk.id].orEmpty()
        // Vodja 5. 11. 2026: vir z zetonom (nadomestek SkrivniDodatki, glave toka) in Usenet (racun lastnika) samo ozjemu krogu.
        // Pregled 6. 11. 2026 (H1): tudi zeton streznika datotek (vir na napravi v Linku) je skrivnost.
        val skrivnost = usenet != null || SprotnaPomocPravila.nosiSkrivnost(sk.zvok, SpletniVir.glaveToka(sk.zvok).isNotEmpty(),
            imaStreznik = streznik != null)
        val kandidati = link.naprave.filter { n -> !link.jeTaNaprava(n) && "files" in n.zmoznosti && n.id !in ze &&
            SprotnaPomocPravila.sme(skrivnost, vOzjemKrogu(app, n.id)) }
        if (kandidati.isEmpty()) { Log.i(TAG, "Pomocnika ni: nobene naprave z datotekami (ze odpovedali: $ze)"); naKonec(false); return }
        naStanje(app.getString(R.string.os_sprotno_iscem))
        val ocene = ConcurrentHashMap<String, Long>()
        var cakam = kandidati.size
        val glavna = android.os.Handler(android.os.Looper.getMainLooper())
        fun izberi() {
            val vrsta = kandidati.filter { (ocene[it.id] ?: 0L) > 0 }.sortedByDescending { ocene[it.id] }
            if (vrsta.isEmpty()) { Log.i(TAG, "Nobena naprava ne more pomagati: $ocene"); naKonec(false); return }
            prosi(app, link, vrsta, 0, sk, streznik, oblika, pozicijaMs, trajanjeMs, naStanje, usenet, mesto, naKonec)
        }
        for (n in kandidati) {
            link.ukaz(n.id, "host.info", JSONObject(), 2_500, LinkOdjemalec.Odgovor { izid, _ ->
                izid?.optJSONObject("data")?.let { info ->
                    val o = ocena(info, oblika)
                    // Usenet: samo pomocnik s svojim Usenetom pri istem indeksatorju (guid velja samo tam).
                    ocene[n.id] = if (usenet == null || UsenetPomocniki.ustreza(info, o, usenet.optString("ix"))) o else 0L
                }
                glavna.post { if (--cakam == 0) izberi() }
            })
        }
    }

    private fun prosi(app: Context, link: LinkUpravitelj, vrsta: List<LinkOdjemalec.Naprava>, k: Int, sk: Jamendo.Skladba,
                      streznik: DatotekeActivity.Streznik?, oblika: JSONObject, pozicijaMs: Long, trajanjeMs: Long,
                      naStanje: (String) -> Unit, usenet: JSONObject?, mesto: Int?, naKonec: (Boolean) -> Unit) {
        if (!GlasbaStoritev.naMestuVrste(mesto)) { naKonec(true); return }
        if (k >= vrsta.size) { naKonec(false); return }
        val n = vrsta[k]
        val ime = DatotekeActivity.lepoIme(n.ime).ifBlank { n.id }
        val ozji = vOzjemKrogu(app, n.id)
        // Vodja 5. 11. 2026: pravi naslov vira z zetonom (ne nadomestek SkrivniDodatki) samo napravi v ozjem krogu; naslov
        // ne gre v dnevnik. Usenet: brez naslova - pomocnik izdajo prenese sam (polje usenet).
        val naslov = if (usenet != null) null else SprotnaPomocPravila.naslov(sk.zvok, ozji) { SkrivniDodatki.dejanski(app, it) }
        // Pregled 6. 11. 2026 (H1): fp+token streznika datotek (nosilni zeton te naprave) samo ozjemu krogu - tudi ob
        // previjanju (previj prosi istega pomocnika, ne glede na to, ali je medtem izpadel iz ozjega kroga).
        val zeton = streznik != null && usenet == null
        if ((usenet == null && naslov == null) || !SprotnaPomocPravila.sme(zeton, ozji)) {
            Log.i(TAG, "${n.id}: vir z zetonom samo ozjemu krogu - naslednji")
            prosi(app, link, vrsta, k + 1, sk, streznik, oblika, pozicijaMs, trajanjeMs, naStanje, usenet, mesto, naKonec); return
        }
        naStanje(app.getString(R.string.os_sprotno_pretvarja, ime))
        val p = JSONObject().put("name", sk.naslov.ifBlank { "video" }).put("seek_ms", pozicijaMs)
        if (usenet != null) p.put("usenet", usenet) else p.put("url", naslov)
        // Trajanje pove pomocniku, koliko prostora bo tok vzel in s kaksno bitno hitrostjo naj kodira.
        if (trajanjeMs > 0) p.put("duration_ms", trajanjeMs)
        // Zeleni jezik zvoka (film v anglescini, slovenski v slovenscini): pomocnik izbere to sled, ne privzete vira.
        if (sk.video) p.put("audio_langs", org.json.JSONArray(TokIzbira.jezikiSledi(sk.language)))
        if (streznik != null && usenet == null) p.put("fp", streznik.odtis).put("token", streznik.zeton)
        // Glave toka (Stremio proxyHeaders): brez njih pomocnik izvirnika ne bi dobil (403) - samo ozjemu krogu.
        if (usenet == null) SprotnaPomocPravila.glave(SpletniVir.glaveToka(sk.zvok), ozji).takeIf { it.isNotEmpty() }?.let { p.put("headers", JSONObject(it)) }
        for (kljuc in oblika.keys()) p.put(kljuc, oblika.get(kljuc))
        link.ukaz(n.id, "video.stream", p, 30_000, LinkOdjemalec.Odgovor { izid, napaka ->
            val d = izid?.takeIf { it.optBoolean("ok") }?.optJSONObject("data")
            val url = d?.optString("url").orEmpty()
            if (d == null || !url.startsWith("https://")) {
                Log.i(TAG, "${n.id} ne more: ${izid?.optString("code") ?: napaka}")
                prosi(app, link, vrsta, k + 1, sk, streznik, oblika, pozicijaMs, trajanjeMs, naStanje, usenet, mesto, naKonec)
                return@Odgovor
            }
            if (SprotnaPomocPravila.zdoma(url, si.safeer.tv.link.DatotekeStreznik.NASLOV_BREZ_OMREZJA)) {
                Log.i(TAG, "${n.id} ni v domacem omrezju - naslednji")
                link.ukaz(n.id, "video.stream_stop", JSONObject().put("id", d.optString("id")), 5_000, LinkOdjemalec.Odgovor { _, _ -> })
                prosi(app, link, vrsta, k + 1, sk, streznik, oblika, pozicijaMs, trajanjeMs, naStanje, usenet, mesto, naKonec)
                return@Odgovor
            }
            // Medtem je uporabnik v vrsti izbral drug posnetek ali predvajanje ustavil: pozen tok ga ne prekine.
            if (!GlasbaStoritev.naMestuVrste(mesto)) {
                link.ukaz(n.id, "video.stream_stop", JSONObject().put("id", d.optString("id")), 5_000, LinkOdjemalec.Odgovor { _, _ -> })
                naKonec(true)
                return@Odgovor
            }
            val s = DatotekeActivity.Streznik(url.substringBeforeLast("/live/"), d.optString("fp"), d.optString("token"), n.id)
            val zivi = sk.copy(id = sk.id + PRIPONA, zvok = url, povezava = url, mime = "video/mp4", video = true,
                izvajalec = app.getString(R.string.os_sprotno_vir, ime))
            Log.i(TAG, "Sprotni tok z ${n.id} od ${pozicijaMs} ms: ${Zasebno.zaDnevnik(url)}")
            tok = Tok(sk, streznik, oblika, n.id, ime, d.optString("id"), pozicijaMs, trajanjeMs, usenet)
            GlasbaStoritev.predvajaj(app, listOf(zivi), 0, s)
            naKonec(true)
        })
    }
}
