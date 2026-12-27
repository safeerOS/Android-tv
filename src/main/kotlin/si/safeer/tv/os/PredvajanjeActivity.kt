package si.safeer.tv.os

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import si.safeer.tv.R
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Zdaj se predvaja: celozaslonski prikaz za glasbo, radio in video iz [GlasbaStoritev].
 * Zaslon predvajalniku le pripne sliko - ko ga zapustis (Nazaj, Domov), zvok igra naprej v ozadju.
 *
 * Daljinec: OK pavza/predvajaj, levo/desno 10 s, dol odpre vrsto "se za ogled" (video s tega kanala
 * in o isti temi) oziroma "v vrsti" (glasba, radio) s kartico »Vec moznosti« na zacetku, tipka Isci odpre
 * iskanje, zadrzan OK ali Stop ustavi predvajanje, Nazaj pusti predvajanje v ozadju. Pri glasbi se po 30 s brez daljinca
 * zaslon zatemni (nacin poslusanja); pri videu ne.
 *
 * Kadar glasba igra na zvocniku v omrezju, isti gumbi, drsnik, tipke in kretnja za glasnost upravljajo zvocnik
 * ([GlasbaStoritev.naZvocniku]); nad naslovom je napis »Igra na: ...« in (na dotik) gumb »Predvajaj tukaj«.
 */
class PredvajanjeActivity : OsActivity() {

    private val glavna = Handler(Looper.getMainLooper())
    private lateinit var povrsina: SurfaceView
    private lateinit var naslovnica: ImageView
    private lateinit var prekritje: LinearLayout
    private lateinit var naslov: TextView
    private lateinit var izvajalec: TextView
    private lateinit var vir: TextView
    private lateinit var cas: TextView
    private lateinit var potek: ProgressBar
    private lateinit var tema: FrameLayout
    /** Vrtavka, dokler video nima prve slike ali se polni medpomnilnik - brez nje je zacetek le crn zaslon. */
    private lateinit var nalaganje: ProgressBar
    private lateinit var namig: TextView
    private var prvaSlika = false
    private var prvaSlikaZa = ""
    private lateinit var temaUra: TextView
    private lateinit var temaNaslov: TextView
    private lateinit var predlogi: LinearLayout
    private lateinit var predlogiNaslov: TextView
    private lateinit var predlogiNiz: LinearLayout
    private var pripravaVTeKu = ""
    /** Za kateri posnetek so predlogi nalozeni (ob novem posnetku jih nalozimo znova). */
    private var predlogiZa = ""
    private val delavec = java.util.concurrent.Executors.newFixedThreadPool(3)

    private val podnapisi by lazy { Podnapisi.Prikaz(this) }
    private var gumbPodnapisi: ImageButton? = null
    private var gumbZvok: ImageButton? = null
    private var gumbPip: ImageButton? = null
    private var gumbZaklep: ImageButton? = null

    /** Vrstica »Igra na: <zvocnik>« z gumbom »Predvajaj tukaj«: vidna, dokler glasba igra na zvocniku v omrezju. */
    private var zvocnikPas: View? = null
    private var zvocnikIme: TextView? = null
    private var prikazanZvocnik: String? = null

    // ------------------------------------------------------------------ zaklep zaslona (kot VLC)
    /** Zaklenjen zaslon med videom: dotiki ne sprozijo nicesar (zep, otroci); odklep z gumbom ali tipko Nazaj. */
    private var zaklenjeno = false
    private val gumbOdkleni by lazy {
        android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(18), dp(10)); visibility = View.GONE
            isClickable = true; contentDescription = getString(R.string.os_odklep_zaslona)
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xCC101820.toInt()); setStroke(dp(1), 0x55FFFFFF) }
            addView(ImageView(this@PredvajanjeActivity).apply { setImageResource(R.drawable.os_ikona_odklep) }, android.widget.LinearLayout.LayoutParams(dp(26), dp(26)))
            addView(TextView(this@PredvajanjeActivity).apply {
                text = getString(R.string.os_odklep_zaslona); setTextColor(0xFFFFFFFF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(8), 0, 0, 0) })
            setOnClickListener { zakleni(false) }
            (prekritje.parent as FrameLayout).addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(24) })
        }
    }
    private val skrijOdkleni = Runnable { gumbOdkleni.visibility = View.GONE }

    private fun pokaziOdkleni() {
        gumbOdkleni.visibility = View.VISIBLE; gumbOdkleni.bringToFront()
        glavna.removeCallbacks(skrijOdkleni); glavna.postDelayed(skrijOdkleni, 2_500)
    }

    private fun zakleni(da: Boolean) {
        zaklenjeno = da
        prekritje.visibility = if (da) View.GONE else View.VISIBLE
        gumbNazaj?.visibility = if (da) View.GONE else View.VISIBLE
        if (da) gumbZvocnik?.visibility = View.GONE else GlasbaStoritev.trenutna()?.let { osveziGumbZvocnika(it) }
        if (da) { android.widget.Toast.makeText(this, R.string.os_zaslon_zaklenjen, android.widget.Toast.LENGTH_SHORT).show(); pokaziOdkleni() }
        else { glavna.removeCallbacks(skrijOdkleni); gumbOdkleni.visibility = View.GONE; zbudi() }
    }
    private var vlecenje = false
    private var pripet: Player? = null
    private var zadnjaSlika = ""
    private val poslusalec: () -> Unit = { glavna.post { SprotnaPomoc.pretvorjen?.let { preveriNaslednjo(odstej = false) }; osvezi(); if (GlasbaStoritev.ponudbaNadaljevanja != null && !isFinishing) ponudiNadaljevanje() } }

    /**
     * Zaslon je med onStart in onStop. Osvezitev, ki jo poslusalec poslje v vrsto, se lahko izvede sele po onStop (pavza v
     * onStop sama sprozi obvestilo): ustavljen ali unicen zaslon si predvajalnika ne sme znova pripeti - novemu zaslonu
     * predvajanja bi vzel sliko (zamrznjena slika ob zvoku, ki tece) in ostal prijavljen kot poslusalec predvajalnika.
     */
    private var zagnan = false

    /** [GlasbaStoritev.zagonov], ko je zaslon izgubil ospredje (onPause) - glej onStop. */
    private var zagonovObOdhodu = -1

    override fun onPause() { zagonovObOdhodu = GlasbaStoritev.zagonov; super.onPause() }

    /** Odstevanje do zatemnitve je ustavljeno, ker je nad zaslonom pogovorno okno (ali sistemska zavesa). */
    private var zatemnitevCaka = false
    /** Tipka, ki je zbudila zatemnjen zaslon: tudi njen spust pogoltnemo (sicer bi Nazaj ob spustu zapustil zaslon). */
    private var zbudilaTipka: Int? = null
    /** Cas dolgega pritiska na lunico (polna tema); 0 = ni. Glej OsPravila.polnaPogoltni. */
    private var polnaOd = 0L

    /**
     * Pod odprtim pogovornim oknom (»Vec moznosti«, izbira zvocnika, podnapisi) se zaslon ne zatemni: tipke in dotiki gredo
     * oknu, zato bi odstevanje steklo do konca in bi po zaprtju okna prva tipka samo zbudila prikaz (izmerjeno 8. 10. 2026:
     * smer se ni premaknila, naslednji OK je sprozil napacno kartico). Ko zaslon fokus dobi nazaj, steje znova. Zaslon, ki
     * je ze zatemnjen (»Zatemni zaslon«), tak ostane.
     */
    override fun onWindowFocusChanged(imaFokus: Boolean) {
        super.onWindowFocusChanged(imaFokus)
        if (!imaFokus) {
            preskokPritisk = false          // dvig OK pride v drugo okno: naslednji OK ne sme biti pogoltnjen (C6)
            if (zagnan && tema.visibility != View.VISIBLE) { zatemnitevCaka = true; glavna.removeCallbacks(zatemni) }
        } else if (zatemnitevCaka) {
            zatemnitevCaka = false
            if (zagnan && !zaklenjeno && !isInPictureInPictureMode) zbudi()
        }
    }
    private var tikov = 0
    private val tik = object : Runnable { override fun run() {
        osveziCas()
        // Napredek videa sproti (prej samo, ko je bil odprt Medijski center - med gledanjem se ni zapisal).
        if (++tikov % 5 == 0) zapisiNapredek()
        preveriNaslednjo(odstej = true)
        preveriPreskok()
        // Slepi pregled 14. 11. 2026 (S5): referenca za uskladitev je prisla, ko je bil podnapis ze prebran - ob premoru znova.
        GlasbaStoritev.predvajalnik?.let { p -> if (Podnapisi.ponovnoPrebratiZdaj(p)) GlasbaStoritev.ponovnoNaloziPodnapise() }
        prilagodiOsvezevanje()
        glavna.postDelayed(this, 1_000)
    } }

    private fun zapisiNapredek() {
        val p = GlasbaStoritev.predvajalnik ?: return
        val sk = GlasbaStoritev.trenutna() ?: return
        // Sprotni tok pomocnika: napredek velja za izvirnik (nadaljevanje ga znova odpre in po potrebi spet prosi pomocnika).
        val t = SprotnaPomoc.tokZa(sk)
        if (t != null) { if (t.izvirnik.video) MediaNapredek.zapisi(this, t.izvirnik, t.zamikMs + p.currentPosition.coerceAtLeast(0), t.trajanjeMs, t.streznikIzvirnika?.naprava.orEmpty()) }
        else if (sk.video) MediaNapredek.zapisi(this, sk, p.currentPosition.coerceAtLeast(0), p.duration.coerceAtLeast(0), GlasbaStoritev.streznikTrenutni?.naprava.orEmpty())
    }

    /**
     * Lastnik 14. 11. 2026: uporabnik je epizodo koncal (naslednja s kartice ali Nazaj pri koncu) - od tega mesta naprej
     * steje kot odgledana ([MediaNapredek.oznaciOdgledanoOd]): tudi zapisi, ki sledijo, dokler predvajalnik stoji na tem
     * mestu (ta zaslon vsakih 5 s, Medijski center vsakih 5 s), je ne vrnejo v »Nadaljuj«.
     */
    private fun oznaciOdgledano() {
        val p = GlasbaStoritev.predvajalnik ?: return
        val sk = GlasbaStoritev.trenutna() ?: return
        val t = SprotnaPomoc.tokZa(sk)
        if (t != null) MediaNapredek.oznaciOdgledanoOd(t.izvirnik, t.zamikMs + p.currentPosition.coerceAtLeast(0))
        else MediaNapredek.oznaciOdgledanoOd(sk, p.currentPosition.coerceAtLeast(0))
        zapisiNapredek()
    }

    /**
     * Polozaj in trajanje, kot ju vidi uporabnik: pri sprotnem toku pomocnika glede na izvirnik (tok tece od zamika,
     * trajanja sam ne pozna), med cakanjem na nov tok po previjanju pa ze ciljni polozaj.
     */
    private fun polozajInTrajanje(p: Player): Pair<Long, Long> {
        if (GlasbaStoritev.naZvocniku()) return GlasbaStoritev.polozajMs() to GlasbaStoritev.trajanjeMs()
        val t = GlasbaStoritev.trenutna()?.let { SprotnaPomoc.tokZa(it) }
            ?: return p.currentPosition.coerceAtLeast(0) to (p.duration.takeIf { it > 0 } ?: 0L)
        val polozaj = if (ciljSprotnega >= 0) ciljSprotnega else t.zamikMs + p.currentPosition.coerceAtLeast(0)
        return polozaj to t.trajanjeMs.coerceAtLeast(0L)
    }

    /** Ciljni polozaj previjanja v sprotnem toku, dokler pomocnik ne poslje novega toka (-1 = ni previjanja). */
    private var ciljSprotnega = -1L
    /** Zaporedna stevilka previjanja v sprotnem toku: izid starejsega previjanja ne spremeni stanja novejsega
     *  (CodeRabbit 13. 11. 2026: koncan preskok brez previjanja, izgubljen novejsi skok). */
    private var previjSt = 0
    private var skokCaka = false
    private val previjZdaj = Runnable {
        skokCaka = false
        val cilj = ciljSprotnega
        if (cilj < 0) { preskokCaka = null; return@Runnable }
        val st = previjSt
        // Medtem se predvaja kaj drugega: previjanje ne velja vec.
        if (GlasbaStoritev.trenutna()?.let { SprotnaPomoc.tokZa(it) } == null) {
            android.util.Log.i("SafeerSprotnaPomoc", "Previjanje preklicano: trenutna skladba ni vec sprotni tok (${GlasbaStoritev.trenutna()?.id})")
            ciljSprotnega = -1L; preskokCaka = null; return@Runnable
        }
        nalaganje.visibility = View.VISIBLE
        zbudi()
        SprotnaPomoc.previj(this, cilj,
            naStanje = { b -> runOnUiThread { if (!isFinishing) izvajalec.text = b } },
            obKoncu = { izid -> runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (st != previjSt) return@runOnUiThread       // izid starejsega previjanja: novejse ze tece
                if (izid == SprotnaPomocPravila.Izid.ODSEL) return@runOnUiThread       // ob vrnitvi: nadaljujIskanje
                val uspeh = izid == SprotnaPomocPravila.Izid.USPEH
                ciljSprotnega = -1L
                preskokCaka?.let { if (uspeh) preskokKoncani += it }
                preskokCaka = null
                if (!uspeh) { izvajalec.text = GlasbaStoritev.trenutna()?.izvajalec.orEmpty(); nalaganje.visibility = View.GONE }
                osveziCas()
            } })
    }

    /**
     * Skok na [ciljMs] (polozaj za uporabnika): v sprotnem toku prek pomocnika (z zamikom, da se zaporedni skoki sestejejo).
     * Pregled Grok 6: vrne, ali je skok res bil (posnetka, ki ga ni mogoce previjati, ne premakne).
     */
    private fun skociNa(ciljMs: Long): Boolean {
        val p = GlasbaStoritev.predvajalnik ?: return false
        // Na zvocniku: med premorom preskok pocaka na nadaljevanje (zaslon cilj ze kaze), glej ZvocnikPravila.
        if (GlasbaStoritev.naZvocniku()) { GlasbaStoritev.skoci(ciljMs); osveziCas(); return true }
        val t = GlasbaStoritev.trenutna()?.let { SprotnaPomoc.tokZa(it) }
        if (t == null) {
            if (!p.isCurrentMediaItemSeekable) return false
            p.seekTo(if (p.duration > 0) minOf(ciljMs, p.duration - 500).coerceAtLeast(0) else ciljMs.coerceAtLeast(0))
            osveziCas(); return true
        }
        // Nov skok (tudi rocno previjanje) razveljavi cakajoci preskok; preskoci ga po tem klicu nastavi znova.
        previjSt++
        preskokCaka = null
        ciljSprotnega = ciljMs.coerceAtLeast(0).let { if (t.trajanjeMs > 0) minOf(it, (t.trajanjeMs - 2_000).coerceAtLeast(0)) else it }
        osveziCas()
        glavna.removeCallbacks(previjZdaj); glavna.postDelayed(previjZdaj, 700); skokCaka = true
        return true
    }
    private val skrij = Runnable {
        // Dokler se video ne zacne, pas z naslovom ostane: uporabnik vidi, kaj se nalaga.
        // Lastnik 5. 11. 2026: ime ostane 3 s od zacetka predvajanja - pas se pred tem ne skrije (prej ga je preverba med
        // nalaganjem, vsako sekundo, skrila takoj po prvi sliki).
        val doImena = if (jeVideo() && videoTece()) OsPravila.preostaloImena(imeOd, android.os.SystemClock.uptimeMillis()) else 0L
        if (doImena > 0L && !seNalaga()) glavna.postDelayed(skrijRunnable(), doImena)
        else if (jeVideo() && OsPravila.pasSeSkrije(dotik, predlogiOdprti(), videoTece(), GlasbaStoritev.predvajalnik?.playerError != null) && !seNalaga()) prekritje.animate().alpha(0f).setDuration(300).start()
        // Lastnik 2. 11. 2026 16:57 (Usenet, lasten pogon): priprava traja dlje od 4 s - ob prvem preverjanju posnetka se ni
        // (trenutna() je null), nobena veja ni ponovila preverbe in naslov je ostal cez film do prve tipke.
        else if (seNalaga() || GlasbaStoritev.trenutna() == null) glavna.postDelayed(skrijRunnable(), 1_000)
    }

    private fun prikaziPripravljamStanje(pn: String) {
        prekritje.alpha = 1f
        naslov.text = pn
        posodobiIme()
        izvajalec.text = getString(R.string.os_media_pripravljam, "").trim()
        vir.text = ""
        naslovnica.visibility = View.GONE
        povrsina.visibility = View.INVISIBLE
        vrstaGumbov?.visibility = View.GONE
        cas.visibility = View.GONE
        potek.visibility = View.GONE
        namig.visibility = View.GONE
        predlogi.visibility = View.GONE
        nalaganje.visibility = View.VISIBLE
        gumbZvocnik?.visibility = View.GONE
        gumbOdkleni.visibility = View.GONE
    }

    /** Uporabnik hoce predvajanje (ni pavze), posnetek ni koncan in ni v napaki. */
    private fun videoTece(): Boolean =
        GlasbaStoritev.predvajalnik?.let { it.playWhenReady && it.playbackState != Player.STATE_ENDED && it.playerError == null } == true

    /** Zadnja sprememba je bila pavza: nadaljevanje skrije pas prej ([OsPravila.pasZamik]). */
    private var poPavzi = false
    private fun skrijRunnable(): Runnable = skrij
    private val zatemni = Runnable { if (!jeVideo() && GlasbaStoritev.igra()) tema.visibility = View.VISIBLE; osveziCas() }
    private var nacinRazmerja = 0
    private var zadnjaVelikost: VideoSize? = null
    private val velikost = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) = prilagodi(videoSize)
        override fun onRenderedFirstFrame() {
            prvaSlika = true; zacetekImena(); posodobiNalaganje()
            // Meritev »zatika« po preskoku (14. 11. 2026, ni bilo izmerjeno): cas od preskoka do prve slike na novem mestu.
            if (preskokOdMs > 0L) {
                android.util.Log.i("SafeerOsMedia", "preskok: prva slika po ${android.os.SystemClock.uptimeMillis() - preskokOdMs} ms")
                preskokOdMs = 0L
            }
        }
        override fun onPlaybackStateChanged(playbackState: Int) {
            posodobiNalaganje()
            // Lastnik 5. 11. 2026: konec epizode - kartica naslednje epizode (zaslon ostane, ceprav se storitev ustavi).
            if (playbackState == Player.STATE_ENDED) preveriNaslednjo(odstej = false)
            // Konec posnetka na dotik: pas s predlogi se vrne (med predvajanjem je bil skrit).
            if (playbackState == Player.STATE_ENDED && dotik && jeVideo() && !zaklenjeno && !isInPictureInPictureMode) zbudi()
        }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Ustavljen video ob odprtju zaslona ne sme zaceti sam: pomocnika vprasamo sele zdaj.
            if (playWhenReady && preveriSled) { preveriSled = false; GlasbaStoritev.predvajalnik?.let { preveriSledi(it.currentTracks) } }
            // Lastnik 5. 11. 2026 22:42: pavza skrije ime (pas s casom ostane), nadaljevanje ga ne pokaze znova.
            imeOd = OsPravila.imeOdObPavzi(imeOd, playWhenReady); posodobiIme()
            if (!dotik || !jeVideo()) return
            // Pavza (tudi s slusalk, iz obvestila ali z druge naprave): pas se pokaze in ostane. Nadaljevanje: pas se
            // kmalu skrije, tudi kadar je odprta vrsta kartic.
            if (!playWhenReady) { poPavzi = true; if (!zaklenjeno && !isInPictureInPictureMode) zbudi(); return }
            glavna.removeCallbacks(skrij); glavna.postDelayed(skrij, OsPravila.pasZamik(poPavzi))
            poPavzi = false
        }
        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            posodobiPodnapise()
            prilagodiOsvezevanje()
            // Sled, ki presega zmoznosti te naprave (4K na Full HD dekodirniku, nepodprt zvok): raje jo sproti
            // pretvarja naprava v Linku, kot da bi tu zatikala ali ostala brez zvoka.
            preveriSledi(tracks)
        }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) = obNapaki(error, null)
    }

    private fun preveriSledi(tracks: androidx.media3.common.Tracks) {
        val sk = GlasbaStoritev.trenutna() ?: return
        if (SprotnaPomoc.jeSprotniTok(sk) || sk.id == sprotnoPreverjeno) return
        val f = SprotnaPomoc.nepodprtaSled(tracks) ?: return
        sprotnoPreverjeno = sk.id
        prosiZaSprotniTok(sk, SprotnaPomoc.oblikaIzFormata(f))
    }

    /** Sprotni tok pomocnika [t] je odpovedal: naslednji pomocnik na istem mestu, sele nato [izvirnik]. */
    private fun zamenjajPomocnika(t: SprotnaPomoc.Tok, izvirnik: Jamendo.Skladba, ciljMs: Long?) {
        izvirnikSprotnega = null; isceDrugega = true
        val streznik = t.streznikIzvirnika
        val mesto = GlasbaStoritev.mestoVrste(izvirnik.id)
        sprotnoPreverjeno = izvirnik.id
        SprotnaPomoc.zabeleziNeuspeh(izvirnik.id, t.pomocnik)
        SprotnaPomoc.zapisiVzrok(this@PredvajanjeActivity, t)
        val pozicija = ciljMs ?: (t.zamikMs + (GlasbaStoritev.predvajalnik?.currentPosition ?: 0L).coerceAtLeast(0L))
        nalaganje.visibility = View.VISIBLE
        SprotnaPomoc.poskusi(this@PredvajanjeActivity, izvirnik, streznik, t.oblika, { pozicija }, t.trajanjeMs,
            naStanje = { b -> runOnUiThread { if (!isFinishing) izvajalec.text = b } },
            naKonec = { izid -> runOnUiThread {
                isceDrugega = false
                // Tudi po Nazaj v okence na Domu: izvirnik igra tam naprej.
                if (izid == SprotnaPomocPravila.Izid.ZAMENJANO || !GlasbaStoritev.naMestuVrste(mesto)) return@runOnUiThread
                // ODSEL: izvirnik ostane znan, da ob vrnitvi iscemo znova.
                if (izid != SprotnaPomocPravila.Izid.NIHCE) {
                    izvirnikSprotnega = izvirnik
                    // Tok, ki se je le koncal (brez napake predvajalnika), ob vrnitvi sam ne sprozi nicesar.
                    odpovedBrezZaslona = GlasbaStoritev.predvajalnik?.playerError == null
                    return@runOnUiThread
                }
                izvajalec.text = izvirnik.izvajalec
                GlasbaStoritev.zacetnoMesto = izvirnik.id to pozicija
                GlasbaStoritev.predvajaj(applicationContext, listOf(izvirnik), 0, streznik)
                GlasbaStoritev.brezPomocnika(izvirnik.id)
            } })
    }

    /** Menjavo pomocnika je prekinil odhod z zaslona: ob vrnitvi jo ponovimo. */
    private var odpovedBrezZaslona = false

    private val odpovedToka: () -> Boolean = {
        val t = GlasbaStoritev.trenutna()?.let { SprotnaPomoc.tokZa(it) }
        val izvirnik = t?.takeIf { izvirnikSprotnega != null || (it.usenet == null && !isceDrugega) }?.izvirnik
        if (t == null || izvirnik == null || isFinishing) false else { zamenjajPomocnika(t, izvirnik, null); true }
    }

    /** [ciljMs]: mesto neuspelega previjanja (null = kjer je predvajalnik). */
    private fun obNapaki(error: androidx.media3.common.PlaybackException, ciljMs: Long?) {
        val sk = GlasbaStoritev.trenutna()
        val t = sk?.let { SprotnaPomoc.tokZa(it) }
        // Previjanje je stari tok ustavilo samo in ze prosi za novega: njegova napaka ne sme zaceti iskanja od starega mesta.
        if (t != null && SprotnaPomoc.previja) return
        // Zaslon, odprt na novo med tokom, izvirnik pozna samo iz toka (Usenet brez zaslona ureja izbira vira).
        val izvirnik = t?.takeIf { izvirnikSprotnega != null || (it.usenet == null && !isceDrugega) }?.izvirnik
        if (sk != null && SpletniVir.jeEnota(sk) && !SprotnaPomoc.jeSprotniTok(sk) && sk.zvok.isNotBlank()) {
            // YouTube: izpad povezave in drugo pot resuje storitev; stran odpremo sele ob njeni koncni napaki.
            if (!(!YoutubeZvok.jeYoutube(sk) || GlasbaStoritev.koncnaNapaka?.id == sk.id)) return
            SpletniIgralec.zadnja = java.lang.ref.WeakReference(this@PredvajanjeActivity)
            GlasbaStoritev.predvajajSplet(this@PredvajanjeActivity, sk.copy(zvok = ""), dovoliPrevzem = false)
        } else if (t != null && izvirnik != null) {
            // Sprotni tok pomocnika je odpovedal (npr. tudi on ne zna prebrati izvirnika): ta pomocnik za ta video
            // odpade, prosimo naslednjega; sele ko nihce ne more, nazaj na izvirnik (morda zatika, a tece).
            zamenjajPomocnika(t, izvirnik, ciljMs)
        } else if (sk != null && SprotnaPomoc.jeNapakaDekodiranja(error) && !SprotnaPomoc.jeSprotniTok(sk) && sk.id == GlasbaStoritev.napakaPri &&
            (sk.id != sprotnoPreverjeno || (GlasbaStoritev.cakaPomoc == sk.id && isceZa != (sk.id to GlasbaStoritev.mestoVrste(sk.id))))) {
            // Ta naprava videa ne zna predvajati: naprava v Linku z boljsim kodirnikom ga sproti pretvarja za nas.
            sprotnoPreverjeno = sk.id
            prosiZaSprotniTok(sk, SprotnaPomoc.oblikaIzNapake(error))
        } else {
            // Storitev se resuje sama (rezervni tok, nazaj na zivo, drug razclenjevalnik): za uporabnika to ni napaka.
            val koncna = GlasbaStoritev.koncnaNapaka
            if (koncna == null) { posodobiNalaganje(); return }
            izvajalec.text = koncna.besedilo
            nalaganje.visibility = View.GONE
            zbudi()
        }
    }

    /** Sledi je treba preveriti brez dogodka: nov zaslon ali iskanje, ki ga je prekinil odhod. */
    private var preveriSled = true
    /** Priprava, ki jo je prekinil odhod z zaslona »Pripravljam« ([obVrnitviVPripravo]). */
    private var prekinjenaPriprava: (() -> Unit)? = null

    /** Skok, ki se caka na sestevanje pritiskov: v ozadju se ne sme izvesti, v okencu na Domu pa takoj. */
    private fun odloziPrevijanje(vOkence: Boolean) {
        if (!skokCaka) return
        glavna.removeCallbacks(previjZdaj); skokCaka = false
        if (vOkence) previjZdaj.run() else SprotnaPomoc.odloziPrevijanje(ciljSprotnega)
    }

    /** Kar je prekinil odhod z zaslona, ob vrnitvi stece znova (predvajalnik iste napake ne javi dvakrat). */
    private fun nadaljujIskanje() {
        val p = GlasbaStoritev.predvajalnik
        val e = p?.playerError
        val tok = GlasbaStoritev.trenutna()?.let { SprotnaPomoc.tokZa(it) } != null
        val cilj = SprotnaPomoc.vzemiPrekinjenCilj()
        val ponoviMenjavo = odpovedBrezZaslona && e == null
        odpovedBrezZaslona = false
        if (ponoviMenjavo && p?.playbackState == androidx.media3.common.Player.STATE_ENDED && odpovedToka()) return
        if (cilj == null && !SprotnaPomoc.previja) ciljSprotnega = -1L      // tok se je medtem zamenjal
        when (SprotnaPomocPravila.obVrnitvi(prekinjenaPriprava != null && pripravljamNaslov != null, cilj != null && pripravljamNaslov == null,
            // Med pripravo novega filma napaka prejsnjega ne steje.
            pripravljamNaslov != null || isceZa != null || isceDrugega || SprotnaPomoc.previja, e != null && (tok || SprotnaPomoc.jeNapakaDekodiranja(e)), preveriSled)) {
            SprotnaPomocPravila.Vrnitev.PRIPRAVA -> prekinjenaPriprava?.let { glavna.post(it) }
            SprotnaPomocPravila.Vrnitev.PREVIJANJE -> if (cilj != null) { ciljSprotnega = cilj; glavna.post(previjZdaj) }
            SprotnaPomocPravila.Vrnitev.NAPAKA -> e?.let { obNapaki(it, null) }
            SprotnaPomocPravila.Vrnitev.SLED -> if (p?.playWhenReady == true) { preveriSled = false; preveriSledi(p.currentTracks) }
            SprotnaPomocPravila.Vrnitev.NIC -> Unit
        }
        prekinjenaPriprava = null
    }

    /** Skladba, za katero smo ze preverili zmoznosti (da ne prosimo dvakrat). */
    private var sprotnoPreverjeno = ""
    /** Datoteka in njeno mesto v vrsti, za katera iskanje pomocnika se tece. */
    private var isceZa: Pair<String, Int?>? = null
    /** Po odpovedi toka ze iscemo naslednjega pomocnika: nova napaka istega toka iskanja ne podvoji. */
    private var isceDrugega = false
    /** Izvirnik, dokler tece sprotni tok pomocnika (ce tok odpove, se vrnemo nanj). */
    private var izvirnikSprotnega: Jamendo.Skladba? = null

    private fun prosiZaSprotniTok(sk: Jamendo.Skladba, oblika: org.json.JSONObject) {
        var pozicija = GlasbaStoritev.predvajalnik?.currentPosition?.coerceAtLeast(0L) ?: 0L
        // "Nadaljuj ogled" skoci na shranjeno mesto sele po zagonu: pomocnik naj zacne kar tam, ne od zacetka.
        if (pozicija < 1_500L) MediaNapredek.polozaj(this, sk).takeIf { it > 0 }?.let { pozicija = it }
        val trajanje = GlasbaStoritev.predvajalnik?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L
        // YouTube: jezik, ki igra, ali izvirnik (sicer bi pomocnik kot pri filmu vzel anglesko); v obliki ostane tudi ob previjanju.
        if (YoutubeZvok.jeYoutube(sk)) oblika.put("audio_langs", org.json.JSONArray(ZvocneSledi.jezikZaPomocnika(GlasbaStoritev.predvajalnik)))
        // Film: jezik sledi, ki igra (tudi rocno izbrane), nato obicajni vrstni red.
        else if (sk.video) oblika.put("audio_langs", org.json.JSONArray(SprotnaPomocPravila.jeziki(
            ZvocneSledi.jezikKiIgra(GlasbaStoritev.predvajalnik), TokIzbira.jezikiSledi(sk.language))))
        val streznik = GlasbaStoritev.streznikTrenutni
        nalaganje.visibility = View.VISIBLE
        zbudi()
        val mesto = GlasbaStoritev.mestoVrste(sk.id)
        val kljuc = sk.id to mesto
        isceZa = kljuc
        SprotnaPomoc.poskusi(this, sk, streznik, oblika,
            // Slaba sled med cakanjem igra naprej: tok naj se zacne, kjer je posnetek takrat.
            { GlasbaStoritev.predvajalnik?.takeIf { it.playerError == null && GlasbaStoritev.trenutna()?.id == sk.id }?.currentPosition?.takeIf { it >= 1_500L } ?: pozicija }, trajanje,
            naStanje = { b -> runOnUiThread { if (!isFinishing) izvajalec.text = b } },
            naKonec = { izid -> runOnUiThread {
                if (isceZa === kljuc) isceZa = null
                when (izid) {
                    SprotnaPomocPravila.Izid.USPEH -> izvirnikSprotnega = sk
                    SprotnaPomocPravila.Izid.ODSEL -> { sprotnoPreverjeno = ""; preveriSled = true }
                    SprotnaPomocPravila.Izid.NIHCE -> GlasbaStoritev.brezPomocnika(sk.id)
                    SprotnaPomocPravila.Izid.ZAMENJANO -> Unit
                }
                if (isFinishing || izid != SprotnaPomocPravila.Izid.NIHCE) return@runOnUiThread
                // Nihce ne more pomagati: ce predvajanje vseeno tece (zatikajoce), ga pustimo; sicer napaka.
                val tece = GlasbaStoritev.predvajalnik?.let { it.isPlaying || it.playbackState == Player.STATE_BUFFERING } == true
                if (!tece) izvajalec.text = getString(R.string.os_glasba_napaka_dekodirnik)
                else izvajalec.text = GlasbaStoritev.trenutna()?.izvajalec.orEmpty()
                nalaganje.visibility = View.GONE
            } }, mesto = mesto)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun besedilo(vel: Float, barva: Int, krepko: Boolean = false) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, vel); setTextColor(barva); maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        if (krepko) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }

    private var pripravljamNaslov: String? = null
    private var zagonovObOdprtju: Int = 0
    private var casOdprtjaMs: Long = 0L
    private var prikazujemNapako: Boolean = false
    /** Zaprtje 2,5 s po sporocilu o napaki; nov namen (onNewIntent) ga preklice (pregled Grok 2. 11. 2026). */
    private val zapriPoNapakiRunnable = Runnable { pripravljamNaslov = null; zaprtoSamodejno = true; finish() }
    /** Zaslon z napako se je zaprl sam (zapriPoNapakiRunnable), ne z Nazaj ali Domov ([ZasloniOsPravila.poZaprtjuNapake]). */
    private var zaprtoSamodejno = false
    /** Pregled Medijskega centra 5. 11. 2026 (8): kar se pokaze sele, ko se ta zaslon zapre (okno epizod po napaki). */
    private var poZaprtju: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instanca = java.lang.ref.WeakReference(this)
        pripravljamNaslov = intent.getStringExtra(PRIPRAVLJAM_NASLOV)
        if (pripravljamNaslov != null) {
            zagonovObOdprtju = GlasbaStoritev.zagonov
            casOdprtjaMs = android.os.SystemClock.uptimeMillis()
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val koren = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        povrsina = SurfaceView(this)
        koren.addView(povrsina, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        naslovnica = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageResource(R.drawable.os_ikona_glasba) }
        koren.addView(naslovnica, FrameLayout.LayoutParams(dp(300), dp(300), Gravity.CENTER).apply { bottomMargin = dp(90) })

        prekritje = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), dp(28), dp(56), dp(36))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE6000000.toInt(), 0x00000000))
        }
        naslov = besedilo(26f, osBarva(R.color.os_besedilo), true)
        izvajalec = besedilo(17f, osBarva(R.color.os_umirjeno))
        vir = besedilo(13f, osBarva(R.color.os_mint))
        potek = if (dotik) SeekBar(this).apply {
            max = 1000
            // Vidno drsenje po posnetku (lastnik: brez skritih kretenj) - premakne ob spustu.
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, v: Int, odUporabnika: Boolean) { if (odUporabnika) zbudi() }
                override fun onStartTrackingTouch(sb: SeekBar) { vlecenje = true }
                override fun onStopTrackingTouch(sb: SeekBar) {
                    vlecenje = false
                    GlasbaStoritev.predvajalnik?.let { p -> val (_, trajanje) = polozajInTrajanje(p); if (trajanje > 0) skociNa(trajanje * sb.progress / 1000) }
                    osveziCas()
                }
            })
        } else ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        cas = besedilo(15f, osBarva(R.color.os_umirjeno))
        namig = besedilo(12f, osBarva(R.color.os_umirjeno)).apply { text = getString(R.string.os_mediji_namig_predvajanje) }
        prekritje.addView(pasZvocnika(), LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8) })
        prekritje.addView(naslov); prekritje.addView(izvajalec); prekritje.addView(vir)
        prekritje.addView(potek, LinearLayout.LayoutParams(-1, if (dotik) -2 else dp(5)).apply { topMargin = dp(12); bottomMargin = dp(6) })
        prekritje.addView(cas); prekritje.addView(namig)
        predlogi = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        predlogiNaslov = besedilo(17f, osBarva(R.color.os_besedilo), true).apply { setPadding(0, dp(14), 0, dp(8)) }
        predlogiNiz = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        predlogi.addView(predlogiNaslov)
        // Vrsta je omejena na sirino zaslona - kartice si jo razdelijo, zadnja je »Pokazi vse« -, nic ne drsi v desno
        // (dotik in daljinec; z daljincem jo uporabnik odpre s tipko dol).
        predlogiNiz.isBaselineAligned = false
        predlogi.addView(predlogiNiz, LinearLayout.LayoutParams(-1, -2))
        prekritje.addView(predlogi)
        koren.addView(prekritje, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        // Podnapisi nad pasom z naslovom (ta na telefonu ostane viden), poravnani na spodnji rob slike.
        koren.addView(podnapisi.pogled, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(48); leftMargin = dp(32); rightMargin = dp(32) })

        tema = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        val stolpec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        temaUra = besedilo(64f, 0x66F0F4F3).apply { gravity = Gravity.CENTER }
        temaNaslov = besedilo(22f, 0x77F0F4F3).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) }
        stolpec.addView(temaUra); stolpec.addView(temaNaslov, LinearLayout.LayoutParams(-1, -2))
        // Polna sirina z robom: dolg naslov se prelomi, ne odreze levo in desno (telefon pokonci). Rob je vecji od
        // najvecjega premika stolpca ([osveziCas]: do 60 dp vodoravno) - s 24 dp je premik sirok naslov odrezal ob robu.
        tema.addView(stolpec, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = dp(64); rightMargin = dp(64) })
        koren.addView(tema, FrameLayout.LayoutParams(-1, -1))
        nalaganje = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE }
        koren.addView(nalaganje, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        korenPogled = koren
        setContentView(koren)
        if (dotik) pripraviDotik(koren)
    }

    /**
     * »Igra na: <zvocnik>« nad naslovom - uporabnik vidi, da gumbi predvajalnika zdaj upravljajo zvocnik - in ob njem
     * (na dotik) »Predvajaj tukaj«: en dotik vrne glasbo na to napravo, na istem mestu. Na ozkem zaslonu gre gumb v
     * svojo vrsto. Z daljincem je vrnitev pod »Vec moznosti« (prva kartica vrste).
     */
    private fun pasZvocnika(): View {
        val pas = OvijalnaVrsta(this).apply { visibility = View.GONE }
        val temno = 0xFF0B1418.toInt()
        val oznaka = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xCC101820.toInt()); setStroke(dp(1), osBarva(R.color.os_mint)) }
            addView(ImageView(this@PredvajanjeActivity).apply {
                setImageResource(R.drawable.os_ikona_predvajaj_na)
                imageTintList = android.content.res.ColorStateList.valueOf(osBarva(R.color.os_mint))
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            addView(besedilo(14f, osBarva(R.color.os_besedilo), true).apply { maxLines = 1; setPadding(dp(8), 0, 0, 0) }.also { zvocnikIme = it })
        }
        pas.addView(oznaka, android.view.ViewGroup.MarginLayoutParams(-2, -2).apply { rightMargin = dp(10); bottomMargin = dp(4) })
        if (dotik) pas.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(7), dp(16), dp(7)); minimumHeight = dp(48)
            isClickable = true; isFocusable = true
            contentDescription = getString(R.string.zvocnik_tukaj)
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(osBarva(R.color.os_mint)) }
            addView(ImageView(this@PredvajanjeActivity).apply {
                setImageResource(if (resources.configuration.smallestScreenWidthDp >= 600) R.drawable.os_ikona_tablica else R.drawable.os_ikona_telefon)
                imageTintList = android.content.res.ColorStateList.valueOf(temno)
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            addView(besedilo(14f, temno, true).apply { text = getString(R.string.zvocnik_tukaj); maxLines = 1; setPadding(dp(8), 0, 0, 0) })
            setOnClickListener { zbudi(); GlasbaStoritev.vrniNaNapravo() }
        }, android.view.ViewGroup.MarginLayoutParams(-2, -2).apply { bottomMargin = dp(4) })
        zvocnikPas = pas
        return pas
    }

    /** Napis »Igra na: ...« sledi temu, kje glasba igra (izbira zvocnika z daljincem je pod »Vec moznosti«). */
    private fun osveziZvocnik() {
        // Napis pove tudi, kadar se zvocnik ne odziva (seja ostane, zvocnik igra naprej).
        val ime = if (GlasbaStoritev.naZvocniku()) Zvocniki.napis(this) else null
        if (ime == prikazanZvocnik) return
        prikazanZvocnik = ime
        zvocnikPas?.visibility = if (ime == null) View.GONE else View.VISIBLE
        zvocnikIme?.text = ime.orEmpty()
    }

    /** Glasnost zvocnika za korak (tipki naprave) z izpisom nove vrednosti. */
    private fun glasnostZvocnika(navzgor: Boolean) {
        val korak = ZvocnikPravila.korakGlasnosti(Zvocniki.najGlasnost, Zvocniki.lestvicaZnana).let { if (navzgor) it else -it }
        Zvocniki.glasnostZa(korak)
        val znana = Zvocniki.glasnost
        if (znana >= 0) pokaziKazalnik(getString(R.string.zvocnik_glasnost, ZvocnikPravila.novaGlasnost(znana, korak, Zvocniki.najGlasnost, Zvocniki.lestvicaZnana)))
    }

    /** Telefon in tablica nimata daljinca: vidni gumbi (nazaj v Safeer OS, prejsnja/predvajaj/naslednja)
     *  in vedno odprta vrsta kartic namesto skritih tipk (lastnik, 29. 9. 2026: »tezava iti nazaj«). */
    private val dotik by lazy { si.safeer.tv.ChromiumEngineView.naDotik(this) }
    private var gumbPredvajaj: ImageButton? = null
    private var gumbNazaj: LinearLayout? = null
    private var gumbZvocnik: TextView? = null
    /** Naloga 104: -10 s in +10 s - pri prenosu v zivo skrita ([osveziCas]). */
    private var gumbNazaj10: View? = null
    private var gumbNaprej10: View? = null
    private var vrstaGumbov: OvijalnaVrsta? = null
    private val okrogli = mutableListOf<Pair<ImageButton, Int>>()

    private fun okroglGumb(ikona: Int, opis: Int, velikost: Int, klik: () -> Unit) = ImageButton(this).apply {
        setImageResource(ikona); contentDescription = getString(opis)
        imageTintList = android.content.res.ColorStateList.valueOf(osBarva(R.color.os_besedilo))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(10), dp(10), dp(10), dp(10))
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99101820.toInt()); setStroke(dp(1), 0x33FFFFFF) }
        layoutParams = LinearLayout.LayoutParams(dp(velikost), dp(velikost)).apply { marginEnd = dp(14) }
        setOnClickListener { zbudi(); klik() }
    }.also { okrogli.add(it to velikost) }

    private fun pripraviDotik(koren: FrameLayout) {
        namig.visibility = View.GONE
        val nazaj = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(16), dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x99101820.toInt()); setStroke(dp(1), 0x33FFFFFF) }
            isClickable = true; isFocusable = true
            contentDescription = getString(nazajBesedilo)
            setOnClickListener { @Suppress("DEPRECATION") onBackPressed() }
            addView(ImageView(this@PredvajanjeActivity).apply {
                setImageResource(si.safeer.tv.R.drawable.ic_m_back)
                imageTintList = android.content.res.ColorStateList.valueOf(osBarva(R.color.os_besedilo))
            }, LinearLayout.LayoutParams(dp(32), dp(32)))
            addView(besedilo(15f, osBarva(R.color.os_besedilo), true).apply { text = getString(nazajBesedilo); setPadding(dp(6), 0, 0, 0) })
        }
        gumbNazaj = nazaj
        // V isti vrstici kot gumbi predvajanja: ne prekrije naslova niti na nizkem zaslonu telefona.
        // Ozek pokončni telefon: gumbi se prelomijo v drugo vrsto, namesto da bi padli čez rob zaslona.
        val gumbi = OvijalnaVrsta(this)
        vrstaGumbov = gumbi
        gumbi.addView(nazaj, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(24) })
        // Pregled C1: zaslon kaze to napravo - gumbi upravljajo to napravo (drugo okno »Upravljaj napravo«).
        gumbi.addView(okroglGumb(R.drawable.os_ikona_prejsnja, R.string.os_mediji_prejsnja, 52) {
            GlasbaStoritev.prejsnjaTu()
        })
        gumbi.addView(okroglGumb(R.drawable.os_ikona_nazaj10, R.string.os_mediji_nazaj_10, 52) { premakni(-10_000) }.also { gumbNazaj10 = it })
        gumbPredvajaj = okroglGumb(R.drawable.os_ikona_pavza, R.string.os_mediji_predvajaj_pavza, 64) { preklopi() }
        gumbi.addView(gumbPredvajaj)
        gumbi.addView(okroglGumb(R.drawable.os_ikona_naprej10, R.string.os_mediji_naprej_10, 52) { premakni(10_000) }.also { gumbNaprej10 = it })
        gumbi.addView(okroglGumb(R.drawable.os_ikona_naslednja, R.string.os_mediji_naslednja, 52) {
            GlasbaStoritev.naslednjaTu()
        })
        gumbPodnapisi = okroglGumb(R.drawable.os_ikona_podnapisi, R.string.podnapisi_naslov, 52) {
            izbiraPodnapisov()
        }.also { it.visibility = View.GONE; gumbi.addView(it) }   // viden pri videu: PodnapisiPravila.gumbViden
        // Naloga 104: zvocne sledi imajo svojo ikono (oblacek), ne zvocnika - ta je za izbiro zvocnika.
        gumbZvok = okroglGumb(R.drawable.os_ikona_zvocne_sledi, R.string.os_mediji_zvocna_sled, 52) {
            izberiZvocnoSled()
        }.also { it.visibility = View.GONE; gumbi.addView(it) }
        gumbZaklep = okroglGumb(R.drawable.os_ikona_zaklep, R.string.os_zaklep_zaslona, 52) { zakleni(true) }
            .also { it.visibility = View.GONE; gumbi.addView(it) }
        gumbPip = okroglGumb(R.drawable.os_ikona_slika_v_sliki, R.string.os_mediji_slika_v_sliki, 52) { vSlikoVSliki() }
            .also { it.visibility = View.GONE; gumbi.addView(it) }
        gumbVec = okroglGumb(R.drawable.os_ikona_vec, R.string.os_vec_moznosti, 52) { pokaziDejanja() }.also { gumbi.addView(it) }
        // Izbira zvocnika je viden gumb (prej vrstica pod »Vec moznosti«). Naloga 104 (lastnik, posnetki 16:28-16:32): ikona
        // naprave (ne glasnosti ali utisanja) z vidno oznako »Zvocnik«, VEDNO zgoraj desno ([prilagodiZaslonu]); ista izbira je
        // tudi v »Vec moznosti«. Ni v seznamu [okrogli]: pripet je na koren, ne dobi mer vrste gumbov.
        gumbZvocnik = TextView(this).apply {
            text = getString(R.string.zvocnik_na_napravi); contentDescription = getString(R.string.zvocnik_na_napravi)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.os_ikona_predvajaj_na, 0, 0, 0)
            compoundDrawablePadding = dp(8)
            compoundDrawableTintList = android.content.res.ColorStateList.valueOf(osBarva(R.color.os_besedilo))
            setTextColor(osBarva(R.color.os_besedilo)); textSize = 14f; maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(16), 0)
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x99101820.toInt()); setStroke(dp(1), 0x33FFFFFF) }
            isFocusable = true; isClickable = true
            visibility = View.GONE
            setOnClickListener { zbudi(); izberiZvocnik() }
        }
        prekritje.addView(gumbi, prekritje.indexOfChild(namig), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        // Pas z naslovom in gumbi je razlicno visok (oznaka »Igra na«, naslov ali gumbi v dveh vrstah, vrsta kartic):
        // naslovnica nad njim se mu prilagodi, da je ne prekrije.
        prekritje.addOnLayoutChangeListener { _, _, vrh, _, _, _, prejVrh, _, _ -> if (vrh != prejVrh) prilagodiNaslovnico() }
        prilagodiZaslonu(prvic = true)
    }

    /**
     * Pokoncni telefon: naslovnica je toliksna, kolikor je prostora med gumbom Nazaj in pasom z naslovom (najvec 280 dp).
     * Prej je imela stalno velikost in oznaka »Igra na: …« je prekrila njen spodnji rob (izmerjeno 7. 10. 2026).
     */
    private fun prilagodiNaslovnico() {
        if (!pokoncnoDotik()) return
        val lp = naslovnica.layoutParams as? FrameLayout.LayoutParams ?: return
        val najvec = dp(minOf(resources.configuration.screenWidthDp - 48, 280).coerceAtLeast(120))
        val prostor = prekritje.top - lp.topMargin - dp(12)
        if (prostor <= 0) return                                  // pred prvo postavitvijo
        val stran = minOf(najvec, prostor).coerceAtLeast(dp(96))
        if (kotlin.math.abs(lp.width - stran) > 2) { lp.width = stran; lp.height = stran; naslovnica.layoutParams = lp }
    }

    /** Safeer Predvajalnik je samostojen program: nazaj vodi v njegovo knjiznico, ne v Safeer OS. */
    private val nazajBesedilo get() =
        if (si.safeer.tv.BuildConfig.FLAVOR == "predvajalnik") R.string.os_mediji_nazaj_v_knjiznico else R.string.os_mediji_nazaj_v_os

    /** Pokoncni telefon: dovolj prostora za naslovnico nad besedilom tudi pri odprti vrsti kartic. */
    private fun pokoncnoDotik() = dotik && resources.configuration.screenHeightDp > resources.configuration.screenWidthDp &&
        resources.configuration.screenHeightDp >= 560

    /** Nizek zaslon (telefon lezece): vse mora biti vidno brez drsenja - manjsi gumbi in kartice. */
    private fun nizekZaslon() = dotik && resources.configuration.screenHeightDp < 480

    /**
     * Postavitev za dotik glede na lego (lastnik, 1. 10. 2026: preizkus pokoncno/lezece).
     * Pokoncno: Nazaj zgoraj levo, naslovnica zgoraj, gumbi predvajanja v eni vrsti na sredini.
     * Lezece: Nazaj v vrsti z gumbi, manjsi gumbi in kartice, da vrsta "V vrsti" ni odrezana.
     */
    private fun prilagodiZaslonu(prvic: Boolean = false) {
        if (!dotik) return
        val koren = prekritje.parent as? FrameLayout ?: return
        val gumbi = vrstaGumbov ?: return
        val nazaj = gumbNazaj ?: return
        val pokoncno = pokoncnoDotik(); val nizek = nizekZaslon()
        val sirinaDp = resources.configuration.screenWidthDp
        val ozek = sirinaDp < 480
        (nazaj.parent as? android.view.ViewGroup)?.removeView(nazaj)
        // Ozek telefon pokonci: napisa Nazaj in »Predvajaj na napravi« ne gresta v isto vrsto (26. 12. 2026), ostane puscica.
        nazaj.getChildAt(1).visibility = if (pokoncno && ozek) View.GONE else View.VISIBLE
        if (pokoncno && ozek) nazaj.setPadding(dp(8), dp(8), dp(8), dp(8)) else nazaj.setPadding(dp(6), dp(6), dp(16), dp(6))
        if (pokoncno) {
            // Pod zatemnitvijo (tema), da je zatemnjen zaslon res samo ura in naslov.
            koren.addView(nazaj, koren.indexOfChild(tema).coerceAtLeast(0), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = dp(16); leftMargin = dp(16) })
        } else {
            gumbi.addView(nazaj, 0, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(24) })
        }
        val faktor = if (ozek || nizek) 0.88f else 1f
        val razmik = if (ozek) 10 else 14
        okrogli.forEach { (g, vel) ->
            g.layoutParams = LinearLayout.LayoutParams((dp(vel) * faktor).toInt(), (dp(vel) * faktor).toInt()).apply { marginEnd = dp(razmik) }
        }
        // Naloga 104: zvocnik je pokoncno in lezece na istem mestu - zgoraj desno.
        gumbZvocnik?.let { z ->
            (z.parent as? android.view.ViewGroup)?.removeView(z)
            z.maxWidth = dp(sirinaDp - 96); z.ellipsize = android.text.TextUtils.TruncateAt.END
            koren.addView(z, koren.indexOfChild(tema).coerceAtLeast(0),
                FrameLayout.LayoutParams(-2, dp(48), Gravity.TOP or Gravity.END).apply { topMargin = dp(16); rightMargin = dp(16) })
        }
        (gumbi.layoutParams as? LinearLayout.LayoutParams)?.gravity = if (pokoncno) Gravity.CENTER_HORIZONTAL else Gravity.START
        val strani = if (ozek) 20 else if (nizek) 32 else 56
        prekritje.setPadding(dp(strani), dp(if (nizek) 10 else 28), dp(strani), dp(if (nizek) 10 else 36))
        vir.visibility = if (nizek) View.GONE else View.VISIBLE
        naslov.maxLines = if (nizek) 1 else 2
        predlogiNaslov.setPadding(0, dp(if (nizek) 6 else 14), 0, dp(if (nizek) 4 else 8))
        val stranNaslovnice = minOf(sirinaDp - 48, 280).coerceAtLeast(120)
        naslovnica.layoutParams = if (pokoncno)
            FrameLayout.LayoutParams(dp(stranNaslovnice), dp(stranNaslovnice), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(76) }
        else FrameLayout.LayoutParams(dp(300), dp(300), Gravity.CENTER).apply { bottomMargin = dp(90) }
        val kartice = if (nizek) 76 else 120
        val drugaVelikost = velikostKartic != kartice
        velikostKartic = kartice
        gumbi.requestLayout()
        naslovnica.post { prilagodiNaslovnico() }
        if (prvic) return
        if (drugaVelikost && predlogiOdprti()) { predlogiZa = ""; predlogi.visibility = View.GONE; odpriPredloge() }
        else if (predlogiOdprti()) napolni(zadnjiPredlogi.first, zadnjiPredlogi.second)      // stevilo kartic sledi sirini zaslona
        if (mrezaOdprta()) { val s = mrezaSeznam; val v = mrezaVideo; zapriMrezoVrste(); odpriMrezoVrste(s, v) }
        osvezi()
        // Po zasuku se mere zaslona spremenijo sele ob naslednji postavitvi.
        povrsina.post { prilagodi() }
    }

    private var velikostKartic = 120

    override fun onConfigurationChanged(nova: android.content.res.Configuration) {
        super.onConfigurationChanged(nova)
        prilagodiZaslonu()
    }

    /**
     * Dokler je zaslon predvajanja odprt, drzimo povezavo v Safeer Link: sprotni tok pomocnika jo potrebuje za
     * previjanje (nov tok) in za zamenjavo pomocnika, povezava pa sicer pade 6 s po odhodu z zaslona Datotek.
     */
    private val linkPoslusalec = object : LinkOdjemalec.Poslusalec {
        override fun naStanje(povezan: Boolean, sporocilo: String) {}
        override fun naNaprave(naprave: List<LinkOdjemalec.Naprava>) {}
        override fun naNaslov(url: String, naslov: String, od: String) {}
        override fun naBesedilo(besedilo: String, od: String) {}
        override fun naZavrnitev() {}
    }

    override fun onStart() {
        super.onStart()
        zagnan = true; zagnanih++
        imaVirBesedil = MedijskiViri.imaBesedila(this)
        GlasbaStoritev.poslusalci.add(poslusalec)
        GlasbaStoritev.obOdpovediToka = odpovedToka
        if (!LinkUpravitelj.pridobi(this).jeKrajevni()) LinkUpravitelj.pridobi(this).dodaj(linkPoslusalec)
        if (prekinjenaPriprava != null) casOdprtjaMs = android.os.SystemClock.uptimeMillis()
        osvezi()
        glavna.post(tik)
        // E2: ce zaslon po koncu epizode se caka na seznam epizod, rok cakanja (ustavljen v onStop) znova.
        if (konecEpizode && naslednjaIscem) cakajPoKoncu()
        zbudi()
        if (dotik) glavna.post { if (!isFinishing && !predlogiOdprti()) odpriPredloge() }
        zatemniIzNamena()
        izberiNapravoIzNamena()
        // osvezi() zgoraj je povrsino ze pripel; sele zdaj play() (pregled 3. 11. 2026, MediaTek).
        nadaljevanjeIzNamena = false
        nadaljujIzNamena()
        if (!nadaljevanjeIzNamena) glavna.postDelayed({ ponudiNadaljevanje() }, 150)
        nadaljujIskanje()
    }

    private var oknoNadaljevanja: android.app.AlertDialog? = null

    /**
     * Po izbiri »Nadaljuj od …«: ce vir skoka ne omogoca (MKV brez indeksa - preverba TV 28. 10. 2026: izbrano 0:58, igralo od
     * 0:00), naslednji rezervni vir zacne na mestu ([GlasbaStoritev.drugVirOd]); najvec trikrat, nato pove, da skok ni mogoc.
     */
    private fun preveriSkok(mesto: Long, poskus: Int) {
        glavna.postDelayed({
            val q = GlasbaStoritev.predvajalnik ?: return@postDelayed
            if (isFinishing) return@postDelayed
            if (q.playbackState != androidx.media3.common.Player.STATE_READY) { if (poskus <= 6) preveriSkok(mesto, poskus + 1); return@postDelayed }
            val zgresil = q.currentPosition < mesto - 30_000
            android.util.Log.i("SafeerOsMedia", "nadaljevanje: mesto=$mesto, zdaj=${q.currentPosition}, skok=${q.isCurrentMediaItemSeekable}, poskus=$poskus")
            if (!zgresil) return@postDelayed
            if (poskus <= 3 && GlasbaStoritev.drugVirOd(this, mesto)) {
                android.widget.Toast.makeText(this, R.string.os_nadaljevanje_drug_vir, android.widget.Toast.LENGTH_SHORT).show()
                preveriSkok(mesto, poskus + 1)
            } else android.widget.Toast.makeText(this, R.string.os_nadaljevanje_ni_mogoce, android.widget.Toast.LENGTH_LONG).show()
        }, 4_000)
    }

    /**
     * Lastnik 28. 10. 2026: »Nadaljuj od 10:35« ali »Od zacetka«. Prej je Safeer sam skocil na shranjeno mesto - pri viru,
     * ki skoka ne omogoca (MKV brez indeksa), je rekel »Nadaljujem od …« in zacel na zacetku.
     */
    /** Ponudba, za katero je razlog cakanja ze zapisan (poslusalec klice pogosto - en zapis na ponudbo). */
    private var cakajocaPonudba: Any? = null

    private fun ponudiNadaljevanje() {
        if (isFinishing || oknoNadaljevanja?.isShowing == true) return
        val pn = GlasbaStoritev.ponudbaNadaljevanja ?: return
        val od = pn.od
        val p = GlasbaStoritev.predvajalnik
        val t = GlasbaStoritev.trenutna()
        // Lastnik 6. 11. 2026 17:44: nalozen je se prejsnji film (tok izbranega se pripravlja) - ne sprasuj zanj; ponudba
        // pocaka, da se izbrani nalozi (poslusalec spodaj), in velja samo zanj.
        if (p == null || t == null || !OsPravila.istaVsebina(t.id, t.imdbId, t.season, t.episode, pn.id, pn.imdbId, pn.sezona, pn.epizoda)) {
            if (cakajocaPonudba !== pn) { cakajocaPonudba = pn; android.util.Log.d("SafeerOsMediji", "nadaljuj: nalozena ${t?.naslov?.take(40)} ni izbrana vsebina - pocakam") }
            return
        }
        p.playWhenReady = false
        fun zacni(mesto: Long) {
            GlasbaStoritev.ponudbaNadaljevanja = null
            oknoNadaljevanja = null
            if (mesto > 0) {
                p.seekTo(mesto)
                preveriSkok(mesto, 1)
            } else p.seekTo(0)
            p.play()
        }
        val s = od / 1000
        val napis = if (s >= 3600) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
            else String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60)
        oknoNadaljevanja = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(GlasbaStoritev.trenutna()?.naslov.orEmpty())
            .setItems(arrayOf(getString(R.string.os_nadaljuj_od, napis), getString(R.string.os_od_zacetka))) { _, i -> zacni(if (i == 0) od else 0L) }
            // Nazaj: kot doslej - nadaljuje (najpogostejsa izbira, nic se ne izgubi).
            .setOnCancelListener { zacni(od) }
            .create().also { Kontroler.pokazi(it.apply { show() }) }
    }

    /** S plosce Safeer Media: takoj zatemni (samo zvok). Tudi ob onNewIntent - obstojeci zaslon
     *  (REORDER_TO_FRONT) dobi nov namen sele PO onStart. */
    private fun zatemniIzNamena() {
        if (!intent.getBooleanExtra(ZATEMNI, false)) return
        intent.removeExtra(ZATEMNI)
        val polno = intent.getBooleanExtra(ZATEMNI_POLNO, false)
        intent.removeExtra(ZATEMNI_POLNO)
        // Za odprtjem vrste kartic (na dotik, glavna.post v onStart), ki zaslon zbudi - sicer bi
        // zatemnitev takoj izginila (preizkus 1. 10. 2026: "Zatemni zaslon" na telefonu ni deloval).
        // Namerna zatemnitev velja tudi, ce je zaslon prej izgubil fokus okna (medijski center nad njim): vrnitev fokusa
        // je ne sme razveljaviti ([onWindowFocusChanged]).
        glavna.post { if (!isFinishing && (!jeVideo() || igraVOzadju())) { glavna.removeCallbacks(zatemni); zatemnitevCaka = false; tema.visibility = View.VISIBLE; polnaTema(polno); polnaOd = if (polno) android.os.SystemClock.uptimeMillis() else 0L; osveziCas() } }
    }

    /**
     * Polna tema: nic besedila na zaslonu (ura in naslov skrita) in osvetlitev okna na nic (BRIGHTNESS_OVERRIDE_OFF; ce televizor
     * tega ne podpira, ostane vsaj povsem crn zaslon). Vsaka tipka zaslon zbudi ([zbudi]) in vse povrne.
     */
    private fun polnaTema(vkljuci: Boolean) {
        try {
            if (::tema.isInitialized && tema.childCount > 0) tema.getChildAt(0).visibility = if (vkljuci) View.INVISIBLE else View.VISIBLE
            val lp = window.attributes
            lp.screenBrightness = if (vkljuci) android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF else android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
        } catch (_: Throwable) { }
    }

    /**
     * Nazaj vodi v Safeer Media - tudi ce je bilo predvajanje odprto s kartice na zacetnem
     * zaslonu ali iz obvestila (prej je vrglo na zacetni zaslon Safeer OS). Izjema: predvajanje,
     * odprto iz Datotek, se vrne v mapo, iz katere je uporabnik prisel (prej je bil vmes se Safeer
     * Media in je do mape potreboval dva koraka nazaj). Zvok igra naprej.
     */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (besediloOdprto()) { skrijBesedilo(); return }
        if (mrezaOdprta()) { zapriMrezoVrste(); return }
        val vMapo = intent.getBooleanExtra(IZ_DATOTEK, false) && DatotekeActivity.odprta
        nazajPriKoncuEpizode(vMedijskiCenter = !vMapo)
        if (!vMapo && !GlasbaActivity.odprta) startActivity(android.content.Intent(this, GlasbaActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
        super.onBackPressed()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Nov posnetek v istem zaslonu: prejsnje sporocilo o napaki in njegovo zaprtje ne veljata vec.
        glavna.removeCallbacks(zapriPoNapakiRunnable)
        prikazujemNapako = false
        poZaprtju = null      // pregled 5. 11. 2026 (8): okno epizod prejsnje napake se ne odpre vec
        prekinjenaPriprava = null; preveriSled = true
        pripravljamNaslov = intent.getStringExtra(PRIPRAVLJAM_NASLOV)
        if (pripravljamNaslov != null) {
            zagonovObOdprtju = GlasbaStoritev.zagonov
            casOdprtjaMs = android.os.SystemClock.uptimeMillis()
        }
        zatemniIzNamena()
        izberiNapravoIzNamena()
        // Zunanji pregled 3. 11. 2026: ob vrnitvi na obstojec zaslon pride onNewIntent PRED onStart (povrsina se ni pripeta);
        // NADALJUJ zato porabi onStart. Ce je zaslon ze zagnan (povrsina pripeta), nadaljujemo takoj.
        if (zagnan) nadaljujIzNamena()
    }

    /** Ta zagon je nadaljevanje iz mini predvajalnika ali obvestila: ponudba »Nadaljuj od …« ga ne sme ustaviti. */
    private var nadaljevanjeIzNamena = false

    /** Obvestilo »Predvajaj« pri filmu (lastnik 27. 10. 2026): predvajalnik se odpre na istem mestu in nadaljuje. */
    private fun nadaljujIzNamena() {
        if (!intent.getBooleanExtra(NADALJUJ, false)) return
        intent.removeExtra(NADALJUJ)
        nadaljevanjeIzNamena = true
        try { GlasbaStoritev.nadaljujTu() } catch (_: Throwable) { }
    }

    private fun izberiNapravoIzNamena() {
        if (!intent.getBooleanExtra(IZBERI_NAPRAVO, false)) return
        intent.removeExtra(IZBERI_NAPRAVO)
        glavna.post { if (!isFinishing) GlasbaStoritev.trenutna()?.let { ZvocnikIzbira.predvajajNaNapravi(this, it) { osvezi() } } }
    }

    // ------------------------------------------------------------------ podnapisi iz datoteke (video z naprave)
    /** Ali je video igral, preden je izbirnik datotek (onStop) ustavil predvajanje. */
    private var igraloPredIzbiro = false

    private fun izberiPodnapise() {
        igraloPredIzbiro = GlasbaStoritev.predvajalnik?.isPlaying == true
        val n = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try { @Suppress("DEPRECATION") startActivityForResult(n, IZBERI_PODNAPISE) }
        catch (_: Throwable) { android.widget.Toast.makeText(this, R.string.os_mediji_predvajalnik_ni_izbirnika, android.widget.Toast.LENGTH_LONG).show() }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(zahteva: Int, izid: Int, podatki: Intent?) {
        super.onActivityResult(zahteva, izid, podatki)
        if (zahteva != IZBERI_PODNAPISE || izid != RESULT_OK) return
        val uri = podatki?.data ?: return
        val sk = GlasbaStoritev.trenutna() ?: return
        val p = GlasbaStoritev.predvajalnik ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Throwable) { }
        val ime = try {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { k ->
                if (k.moveToFirst()) k.getString(0) else null }
        } catch (_: Throwable) { null } ?: uri.lastPathSegment.orEmpty()
        if (!Podnapisi.jePodnapis(ime)) {
            android.widget.Toast.makeText(this, R.string.os_podnapisi_ni_podnapis, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        KrajevniPodnapisi.shrani(this, sk.id, uri.toString(), ime)
        // Isti video znova, s podnapisi, na istem mestu.
        val kje = p.currentPosition
        val igra = igraloPredIzbiro || p.isPlaying
        GlasbaStoritev.predvajaj(this, listOf(sk.copy(podnapisi = KrajevniPodnapisi.za(this, sk.id))), 0)
        glavna.postDelayed({
            GlasbaStoritev.predvajalnik?.let { q -> q.seekTo(kje); if (igra) q.play() else q.pause() }
            predlogiZa = ""; if (predlogiOdprti()) { predlogi.visibility = View.GONE; odpriPredloge() }
        }, 900)
        android.widget.Toast.makeText(this, getString(R.string.os_podnapisi_dodani, ime), android.widget.Toast.LENGTH_SHORT).show()
    }

    companion object {
        /** Odtis osnove dodatka, ki je nazadnje dal podnapise (samodejno iscemo najprej pri njem). */
        private const val K_ZADNJI_PODNAPISI = "podnapisi_zadnji_dodatek"
        var instanca: java.lang.ref.WeakReference<PredvajanjeActivity>? = null
        /**
         * [prekliciPriprave] = false (pregled Medijskega centra 5. 11. 2026, 4): zaslon se zapre, priprave v GlasbaActivity
         * tecejo naprej (rocna izbira vira) - sicer onDestroy preklice vse.
         */
        fun zapriCePripravlja(prekliciPriprave: Boolean = true) {
            instanca?.get()?.let { 
                if (it.pripravljamNaslov != null) {
                    if (!prekliciPriprave) it.pripravljamNaslov = null
                    it.finish()
                }
            }
        }
        /** Stari tok je med previjanjem odpovedal (glej [obNapaki]) in novega ni: nazaj na izvirnik na ciljnem mestu. */
        fun poNeuspelemPrevijanju(ciljMs: Long) {
            val a = instanca?.get()?.takeIf { odprt && !it.isFinishing } ?: return
            GlasbaStoritev.predvajalnik?.playerError?.let { a.obNapaki(it, ciljMs) }
        }
        /** Skok iz seje sistema ali z druge naprave: odprt zaslon ga izvede sam (cilj, kazalnik). false = zaslona ni. */
        fun skociVToku(ms: Long): Boolean = instanca?.get()?.takeIf { odprt && !it.isFinishing }?.skociNa(ms) ?: false
        /** Uporabnik je sam izbral [id] v vrsti: tudi ze preverjeno vprasamo znova. true = iskanje zanjo ze tece. */
        fun rocnaIzbira(id: String): Boolean {
            val a = instanca?.get()?.takeIf { odprt && !it.isFinishing } ?: return false
            if (a.isceZa == (id to GlasbaStoritev.mestoVrste(id))) return true
            a.sprotnoPreverjeno = ""
            GlasbaStoritev.predvajalnik?.let { if (it.playerError == null) a.preveriSledi(it.currentTracks) }
            return false
        }
        /** Zaslon »Pripravljam«, ki ga je uporabnik zapustil (ne zaprl), ob vrnitvi pozene [znova]. */
        fun obVrnitviVPripravo(znova: () -> Unit) { instanca?.get()?.let { if (it.pripravljamNaslov != null && !it.isFinishing) it.prekinjenaPriprava = znova } }
        /** [potem]: izvede se, ko se zaslon z napako zapre; brez zaslona v pripravi takoj (pregled 5. 11. 2026, 8). */
        fun zapriZNapako(potem: (() -> Unit)? = null) {
            val z = instanca?.get()
            if (z == null || z.pripravljamNaslov == null || z.isDestroyed) { potem?.invoke(); return }
            if (potem != null) z.poZaprtju = potem
            z.let { 
                val naslov = it.pripravljamNaslov
                if (naslov != null && !it.prikazujemNapako) {
                    it.prikazujemNapako = true
                    it.glavna.removeCallbacks(it.osveziPripravoRunnable)
                    it.prikaziPripravljamStanje(naslov)
                    it.izvajalec.text = it.getString(R.string.os_media_ni_na_voljo, it.pripravljamNaslov ?: "")
                    it.nalaganje.visibility = View.GONE
                    it.glavna.postDelayed(it.zapriPoNapakiRunnable, 2500)
                }
            }
        }
        private const val IZBERI_PODNAPISE = 7421
        /** Razmik med karticami omejene vrste in mreze (dp). */
        private const val RAZMIK_KARTIC = 12
        const val ZATEMNI = "zatemni"
        /** Lastnik 21. 11. 2026 (dolg pritisk na lunico): povsem crn zaslon brez ure in naslova, osvetlitev na najmanj; zvok igra naprej. */
        const val ZATEMNI_POLNO = "zatemni_polno"
        /** Iz obvestila ali predvajalnika sistema: odpri izbiro naprave (zvocniki v omrezju, naprave Linka, Bluetooth). */
        const val IZBERI_NAPRAVO = "izberi_napravo"
        const val NADALJUJ = "nadaljuj"
        /** Predvajanje je odprl zaslon Datoteke: Nazaj vrne v mapo, iz katere je uporabnik prisel. */
        const val IZ_DATOTEK = "iz_datotek"
        /** Samodejno predvajanje videa: takoj odpri v stanju pripravljam, preden je predvajalnik pripravljen. */
        const val PRIPRAVLJAM_NASLOV = "pripravljam_naslov"
        /** Lastnik 5. 11. 2026: samodejne epizode zapored brez tipke daljinca ([NaslednjaEpizodaPravila.NAJVEC_ZAPOREDNIH]). */
        @Volatile var zaporednihSamodejno = 0
        const val PIP_PREKLOPI = "si.safeer.tv.os.PIP_PREKLOPI"
        /** Koliko zaslonov predvajanja je med onStart in onStop (ob zamenjavi posnetka od drugod sta kratek cas dva). */
        private var zagnanih = 0
        /** Ali je kak zaslon predvajanja odprt (med onStart in onStop) - za GlasbaActivity.vrniZaslonVidea. */
        val odprt: Boolean get() = zagnanih > 0
        /** Zaslon predvajanja je odprt cez ves zaslon; slika v sliki ni (nov zagon bi okence raztegnil cez drugo aplikacijo). */
        val cezVesZaslon: Boolean get() = odprt && instanca?.get()?.isInPictureInPictureMode != true
        /** Zaslon »Pripravljam« za vsebino, ki jo je uporabnik izbral po zadnjem zagonu predvajanja. */
        val pripravljaNovo: Boolean get() = instanca?.get()?.let { !it.isFinishing && it.pripravljamNaslov != null && it.zagonovObOdprtju == GlasbaStoritev.zagonov } == true
    }

    override fun onDestroy() {
        if (pripravljamNaslov != null) GlasbaActivity.instanca?.get()?.prekliciPriprave()
        // Drugi krog pregleda 5. 11. 2026: uporabnik je zaprl z Nazaj (ali odsel) med sporocilom o napaki - okno epizod ne.
        val potem = poZaprtju
        poZaprtju = null
        if (potem != null && ZasloniOsPravila.poZaprtjuNapake(zaprtoSamodejno)) android.os.Handler(android.os.Looper.getMainLooper()).post(potem)
        // Pregled 6. 11. 2026 (E2): rok cakanja na seznam epizod ne sme klicati finish() na unicenem zaslonu.
        glavna.removeCallbacks(naslednjaRok)
        odjaviPip(); delavec.shutdownNow(); super.onDestroy()
    }

    override fun onStop() {
        povrniOsvezevanje()
        preskokPritisk = false
        zagnan = false; zagnanih = (zagnanih - 1).coerceAtLeast(0)
        if (zagnanih == 0) GlasbaStoritev.poZaprtjuZaslonaPredvajanja()
        if (zaklenjeno) zakleni(false)
        // Video brez slike nima smisla: ko uporabnik zapusti predvajalnik (Nazaj, Domov, druga aplikacija),
        // ga ustavimo na mestu - "Nadaljuj gledanje" ga pozneje nadaljuje. Glasba in radio igrata naprej.
        // Izjema: medtem ko je ta zaslon odhajal, se je namerno zacelo novo predvajanje (posnetek, odprt od drugod,
        // sprejeta ponudba z druge naprave) ali pa video ze kaze drug zaslon predvajanja. onStop starega zaslona pride
        // sele po zagonu novega - novega posnetka ne sme ustaviti in njegovega mesta ne zapisati kot napredek.
        val novoPredvajanje = OsPravila.novoPredvajanjeObOdhodu(zagonovObOdhodu, GlasbaStoritev.zagonov, zagnanih)
        // Zakaj je zaslon odsel (iskanje »zvok brez slike«, 11. 10. 2026).
        android.util.Log.i("SafeerOsMedia", "zaslon predvajanja odhaja: video=${jeVideo()}, novo=$novoPredvajanje, " +
            "konec=$isFinishing, tece=${GlasbaStoritev.tece()}")
        if (!novoPredvajanje) zapisiNapredek()
        // Lastnik 28. 10. 2026: YouTube (glasba) igra v ozadju do pavze ali stopa v mini predvajalniku.
        // Naloga #38 (lastnik 8. 11. 2026): Nazaj na Dom Medijskega centra - video igra naprej v okencu kartice, ne pavza.
        // Samo ob Nazaj (isFinishing); ob Domov (zaslon le ustavljen) video kot doslej na pavzo.
        val vOkence = isFinishing && GlasbaActivity.okenceNaDomu()
        odloziPrevijanje(vOkence)
        if (jeVideo() && !igraVOzadju() && !isChangingConfigurations && !novoPredvajanje && !vOkence) GlasbaStoritev.predvajalnik?.pause()
        else if (vOkence) android.util.Log.i("SafeerOsMedia", "zaslon predvajanja odhaja: video naprej v okencu Doma")
        GlasbaStoritev.poslusalci.remove(poslusalec)
        if (GlasbaStoritev.obOdpovediToka === odpovedToka) GlasbaStoritev.obOdpovediToka = null
        LinkUpravitelj.pridobi(this).odstrani(linkPoslusalec)
        glavna.removeCallbacks(tik); glavna.removeCallbacks(skrij); glavna.removeCallbacks(zatemni); glavna.removeCallbacks(skrijIme)
        // E2 (pregled 6. 11. 2026): rok cakanja na seznam epizod ustavljen; onStart ga po vrnitvi postavi znova.
        glavna.removeCallbacks(naslednjaRok)
        // Sliko odpnemo, zvok igra naprej (predvajanje v ozadju).
        pripet?.let { it.clearVideoSurfaceView(povrsina); it.removeListener(velikost); it.removeListener(podnapisi) }
        (pripet as? SpletniIgralec)?.skrij()
        pripet = null
        // Naloga #38: okence na Domu sliko prevzame zdaj (ta zaslon ni vec odprt), ne sele ob naslednjem tiku kartice.
        if (vOkence) GlasbaActivity.osveziOkenceNaDomu()
        super.onStop()
    }

    private fun jeVideo() = GlasbaStoritev.trenutna()?.video == true

    /** Posnetek z YouTuba (pogosto glasba) se ob odhodu z zaslona ne ustavi - mini predvajalnik ga ustavi. */
    private fun igraVOzadju() = GlasbaStoritev.trenutna()?.let { YoutubeZvok.jeYoutube(it) } == true

    private val osveziPripravoRunnable = Runnable { osvezi() }

    private fun osvezi() {
        if (!zagnan) return
        glavna.removeCallbacks(osveziPripravoRunnable)
        if (prikazujemNapako) return
        val p = GlasbaStoritev.predvajalnik
        val sk = GlasbaStoritev.trenutna()
        val pn = pripravljamNaslov
        if (pn != null) {
            val zdajMs = android.os.SystemClock.uptimeMillis()
            if (PripravaPravila.ostaniVPripravi(zagonovObOdprtju, GlasbaStoritev.zagonov, zdajMs - casOdprtjaMs, p != null && sk != null)) {
                prikaziPripravljamStanje(pn)
                glavna.postDelayed(osveziPripravoRunnable, 1000)
                return
            } else if (PripravaPravila.jePotekelCas(zdajMs - casOdprtjaMs) || (p == null && sk == null)) {
                zapriZNapako()
                return
            } else {
                pripravljamNaslov = null
                // Obnovi vidnost elementov, ce so bili skriti v stanju "pripravljam"
                vrstaGumbov?.visibility = View.VISIBLE
                cas.visibility = View.VISIBLE
                potek.visibility = View.VISIBLE
                namig.visibility = if (dotik) View.GONE else View.VISIBLE
            }
        }
        if (p == null || sk == null) {
            // Lastnik 5. 11. 2026: po koncu epizode je storitev ze ustavljena - zaslon ostane za kartico naslednje epizode.
            if (naslednjaDrzi()) return
            android.util.Log.i("SafeerOsMedia", "zaslon predvajanja: zapiram - predvajalnik=${p != null}, skladba=${sk != null}")
            finish()
            return
        }
        if (pripet !== p) {
            pripravljamNaslov = null
            pripet?.let { it.clearVideoSurfaceView(povrsina); it.removeListener(velikost); it.removeListener(podnapisi) }
            p.setVideoSurfaceView(povrsina); p.addListener(velikost); p.addListener(podnapisi); pripet = p
            prvaSlika = p.playbackState == Player.STATE_READY && p.videoSize.width > 0
            
            // Obnovi vidnost elementov, ce so bili skriti v stanju "pripravljam"
            vrstaGumbov?.visibility = View.VISIBLE
            cas.visibility = View.VISIBLE
            potek.visibility = View.VISIBLE
            namig.visibility = if (dotik) View.GONE else View.VISIBLE
        }
        if (prvaSlikaZa != sk.id) { prvaSlikaZa = sk.id; prvaSlika = p.playbackState == Player.STATE_READY && p.videoSize.width > 0 }
        posodobiNalaganje()
        povrsina.visibility = if (sk.video) View.VISIBLE else View.INVISIBLE
        namig.setText(if (sk.video) R.string.os_mediji_namig_predvajanje_video else R.string.os_mediji_namig_predvajanje)
        posodobiPodnapise()
        (p as? SpletniIgralec)?.let { if (sk.video) it.pokazi(povrsina) else it.skrij() }
        naslovnica.visibility = if (sk.video || (predlogiOdprti() && !pokoncnoDotik())) View.GONE else View.VISIBLE
        // Na dotik je vrsta kartic vedno odprta: ob menjavi skladbe se osvezi na mestu. Prej se je zaprla in gumbi predvajanja
        // so skocili za njeno visino navzdol - izpod prsta, ki je pravkar pritisnil »naslednja« (izmerjeno 7. 10. 2026).
        // ... Enako, ce se je spremenila vrsta, skladba pa ne (dodano v vrsto od drugod).
        // Z daljincem se vrsta ob menjavi skladbe zapre - razen pod odprto mrezo »Pokazi vse«: tam se osvezi na mestu, da se
        // uporabnik iz mreze vrne v vrsto, iz katere jo je odprl (prej se je vrsta pod mrezo zaprla in izbira je po Nazaj
        // pristala na nevidni kartici: OK je mrezo odprl znova namesto premora - tretji pregled, B1).
        if (predlogiOdprti() && predlogiZa != sk.id) { if (dotik || mrezaOdprta()) osveziPredloge(sk) else zapriPredloge() }
        else if (dotik && predlogiOdprti() && !sk.video && GlasbaStoritev.vrsta().map { it.id } != oknoZa) napolni(GlasbaStoritev.vrsta(), false)
        if (mrezaOdprta()) osveziMrezoVrste()
        osveziZvocnik()
        osveziGumbZvocnika(sk)
        naslov.text = sk.naslov
        posodobiIme()
        val skritiVir = SpletniVir.jeEnota(sk)
        // Koncna napaka tega posnetka ostane napisana (osvezitev je ne sme prepisati z imenom izvajalca).
        izvajalec.text = GlasbaStoritev.koncnaNapaka?.takeIf { it.id == sk.id }?.besedilo ?: if (skritiVir) "" else sk.izvajalec
        temaNaslov.text = if (skritiVir) sk.naslov else listOf(sk.naslov, sk.izvajalec).filter { it.isNotBlank() }.joinToString(" · ")
        val stran = sk.povezava.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
        virOsnova = when {
            skritiVir -> ""
            // Dodatki: naslov toka ima lahko skrivne dele (kljuc storitve, skrivnost toka) - pokazemo le, od kod je.
            // Torrent: predvaja ga ta naprava sama, druga naprava s Safeer OS v Linku ali racunalnik.
            sk.id.startsWith("stremio|") && sk.id.contains("#t") && sk.zvok.startsWith("http://127.0.0.1:") -> getString(R.string.os_stremio_vir_tukaj)
            sk.id.startsWith("stremio|") && sk.id.contains("#tn") -> getString(R.string.os_stremio_vir_naprava)
            (sk.id.startsWith("stremio|") || sk.id.startsWith("pcprenos|")) && sk.id.contains("#t") -> getString(R.string.os_stremio_vir_racunalnik)
            // Krajevni streznik te naprave (lasten pogon Usenet, prevzem DASH): »127.0.0.1« uporabniku ne pove nicesar.
            sk.id.startsWith("stremio|") -> android.net.Uri.parse(sk.zvok).host.orEmpty().takeUnless { it == "127.0.0.1" || it == "localhost" }.orEmpty()
            // Naloga 97: kanal seznama IPTV - naslov toka ima lahko zeton ali geslo ponudnika (».../play/<zeton>«): samo ime seznama.
            IptvSeznami.jeKanal(sk) -> KanaliPravila.imeSeznama(sk.streznik).ifBlank { getString(R.string.os_mediji_tv_v_zivo) }
            sk.zvok.startsWith("https://prod-1.storage.jamendo.com") || sk.povezava.contains("jamen") -> getString(R.string.os_glasba_vir, stran)
            // Naloga 112: vir toka samo z gostiteljem (pot in poizvedba imata lahko zeton); brez gostitelja kot doslej.
            else -> Zasebno.prikaz(sk.povezava).ifBlank { stran }
        }
        nastaviVir()
        if (!sk.video && sk.slika != zadnjaSlika) {
            zadnjaSlika = sk.slika
            naslovnica.setImageResource(R.drawable.os_ikona_glasba)
            if (sk.slika.startsWith("https://")) Thread {
                val b = (SpletniVir.bajtiSlike(this, sk.slika) ?: Jamendo.bajti(sk.slika))?.let { VarnaSlika.izBajtov(it, 600) }
                if (b != null) glavna.post { if (zadnjaSlika == sk.slika) naslovnica.setImageBitmap(b) }
            }.start()
        }
        osveziCas()
    }

    /** Vrstica vira brez dodatka o zvoku in dodatek, ki je zdaj prikazan ([GlasbaStoritev.zvocniIzhod]). */
    private var virOsnova = ""
    private var prikazanIzhod = ""

    /** Vir in, kadar je vredno povedati, kaj gre iz zvocnikov: »streznik.example · Dolby Atmos«, »… · 5.1 → stereo«. */
    private fun nastaviVir() {
        prikazanIzhod = GlasbaStoritev.zvocniIzhod
        vir.text = listOf(virOsnova, prikazanIzhod).filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun osveziCas() {
        val p = GlasbaStoritev.predvajalnik ?: return
        if (GlasbaStoritev.zvocniIzhod != prikazanIzhod) nastaviVir()
        val (polozaj, trajanje) = polozajInTrajanje(p)
        val igra = GlasbaStoritev.igra()          // ta naprava ali zvocnik v omrezju
        // Naloga 104: radio in kanal v zivo - »V zivo« namesto drsnika in casa, brez -10/+10 s.
        val sk = GlasbaStoritev.trenutna()
        val vZivo = GlasbaStoritev.vZivo()
        val vidno = if (vZivo) View.GONE else View.VISIBLE
        if (potek.visibility != vidno) { potek.visibility = vidno; gumbNazaj10?.visibility = vidno; gumbNaprej10?.visibility = vidno }
        cas.text = (if (igra) "▶  " else "❚❚  ") + when {
            vZivo -> getString(R.string.os_media_v_zivo)
            trajanje > 0 -> "${oblikuj(polozaj)} / ${oblikuj(trajanje)}"
            else -> oblikuj(polozaj)
        }
        if (!vlecenje && !vZivo) potek.progress = if (trajanje > 0) (polozaj * 1000 / trajanje).toInt() else 0
        gumbPredvajaj?.setImageResource(if (igra) R.drawable.os_ikona_pavza else R.drawable.os_ikona_predvajaj)
        if (tema.visibility == View.VISIBLE) {
            temaUra.text = DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault()).format(Date())
            val minuta = (System.currentTimeMillis() / 60_000).toInt()
            tema.getChildAt(0).translationX = ((minuta * 37) % 121 - 60) * resources.displayMetrics.density
            tema.getChildAt(0).translationY = ((minuta * 53) % 81 - 40) * resources.displayMetrics.density
        }
    }

    private fun oblikuj(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
        else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    private fun prilagodi(v: VideoSize? = zadnjaVelikost) {
        val velikost = v ?: zadnjaVelikost ?: return
        if (velikost.width <= 0 || velikost.height <= 0) return
        zadnjaVelikost = velikost
        val stars = povrsina.parent as? View ?: return
        val sirina = stars.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val visina = stars.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val razmerje = (velikost.width * velikost.pixelWidthHeightRatio / velikost.height).takeIf { it > 0f } ?: (16f / 9f)
        val (w, h) = when (nacinRazmerja) {
            1 -> {
                // Fill (zoom): zapolni celoten zaslon brez robov
                var wFill = sirina; var hFill = (sirina / razmerje).toInt()
                if (hFill < visina) { hFill = visina; wFill = (visina * razmerje).toInt() }
                wFill to hFill
            }
            2 -> {
                // Raztegni na celoten zaslon
                sirina to visina
            }
            else -> {
                // Fit (privzeto): ohrani izvirno razmerje
                var wFit = sirina; var hFit = (sirina / razmerje).toInt()
                if (hFit > visina) { hFit = visina; wFit = (visina * razmerje).toInt() }
                wFit to hFit
            }
        }
        // Telefon pokonci (kot VLC): video zgoraj pod gumbom Nazaj, gumbi in vrsta pod njim - ne cez sliko.
        val vrh = dp(76)
        val zgoraj = nacinRazmerja == 0 && pokoncnoDotik() && h + vrh < visina
        povrsina.layoutParams = if (zgoraj) FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = vrh }
            else FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        (podnapisi.pogled.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.bottomMargin = if (zgoraj) visina - (vrh + h) + dp(10)
                else maxOf(0, (visina - minOf(h, visina)) / 2) + dp(if (dotik) 10 else 40)
            podnapisi.pogled.layoutParams = lp
        }
    }

    // ------------------------------------------------------------------ predlogi in iskanje

    private fun predlogiOdprti() = predlogi.visibility == View.VISIBLE

    /** Dol: vrsta s karticami pod posnetkom. Z daljincem je prva »Vec moznosti« (iskanje in druga dejanja). */
    private fun odpriPredloge() {
        val sk = GlasbaStoritev.trenutna() ?: return
        predlogi.visibility = View.VISIBLE
        // Naslovnica bi prekrila besedilo nad vrsto; ko se vrsta zapre, jo osvezi() vrne.
        // Pokoncni telefon jo ima zgoraj, nad besedilom - tam ostane.
        if (!pokoncnoDotik()) naslovnica.visibility = View.GONE
        zbudi()
        if (predlogiZa != sk.id) {
            predlogiZa = sk.id
            if (sk.video) {
                predlogiNaslov.text = getString(R.string.os_mediji_se_za_ogled)
                napolni(emptyList(), true)
                delavec.execute {
                    val seznam = try { PeerTube.predlogi(sk) } catch (_: Exception) { emptyList() }
                    glavna.post { if (!isFinishing && predlogiZa == sk.id) napolni(seznam, true) }
                }
            } else {
                predlogiNaslov.text = getString(R.string.os_mediji_v_vrsti)
                napolni(GlasbaStoritev.vrsta(), false)
            }
        }
        prvaKartica()
    }

    private fun zapriPredloge() {
        predlogi.visibility = View.GONE
        osvezi()
        zbudi()
    }

    /**
     * Odprta vrsta kartic za novo skladbo, ne da bi se zaprla (dotik): ista vrsta predvajanja ostane, kot je (kartice in
     * mesto v vrsti); predlogi videa se zamenjajo, ko pridejo novi - do takrat ostanejo stari, da se zaslon ne premakne.
     */
    private fun osveziPredloge(sk: Jamendo.Skladba) {
        predlogiZa = sk.id
        if (sk.video) {
            predlogiNaslov.text = getString(R.string.os_mediji_se_za_ogled)
            delavec.execute {
                val seznam = try { PeerTube.predlogi(sk) } catch (_: Exception) { emptyList() }
                glavna.post { if (!isFinishing && predlogiZa == sk.id) napolni(seznam, true) }
            }
        } else {
            predlogiNaslov.text = getString(R.string.os_mediji_v_vrsti)
            // Omejena vrsta oznaci skladbo, ki igra, in se premakne, ko te ni vec v njej: napolnimo jo znova (slike so v
            // predpomnilniku, visina vrste se ne spremeni).
            napolni(GlasbaStoritev.vrsta(), false)
        }
    }

    private var zadnjiPredlogi: Pair<List<Jamendo.Skladba>, Boolean> = emptyList<Jamendo.Skladba>() to false

    private fun posljiNaNapravo() {
        val cilji = Predaja.cilji(this)
        if (cilji.isEmpty()) { android.widget.Toast.makeText(this, R.string.os_predaja_ni_naprav, android.widget.Toast.LENGTH_SHORT).show(); return }
        android.app.AlertDialog.Builder(this).setTitle(R.string.os_predaja_poslji)
            .setItems(cilji.map { DatotekeActivity.lepoIme(it.ime) }.toTypedArray()) { _, i ->
                val c = cilji[i]
                val ime = DatotekeActivity.lepoIme(c.ime)
                Predaja.poslji(this, c) { koda ->
                    if (isFinishing) return@poslji
                    // Naloga 117: od tu naprej ta naprava upravlja predvajanje tam (ko tu nic ne igra, gumbi veljajo tam).
                    if (koda == "ok" || koda == "ok_odpri") OddaljenoPredvajanje.zacni(this, c)
                    val b = when (koda) {
                        "ok" -> getString(R.string.os_predaja_poslano, ime)
                        "ok_odpri" -> getString(R.string.os_predaja_poslano_odpri, ime)
                        "ni_deljeno" -> getString(R.string.os_predaja_poslji_ni_deljeno)
                        "stara" -> getString(R.string.os_predaja_poslji_stara, ime)
                        "izklopljeno" -> getString(R.string.os_predaja_poslji_izklopljeno, ime)
                        else -> getString(R.string.os_predaja_poslji_napaka, ime)
                    }
                    android.widget.Toast.makeText(this, b, android.widget.Toast.LENGTH_LONG).show()
                }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    /**
     * Dejanja (Isci, Poslji na napravo, Priljubljeno, razmerje slike, hitrost ...) in vrsta kartic z vsebino (vrsta
     * predvajanja, predlogi). Dejanja so pod »Vec moznosti« ([pokaziDejanja]): na dotik je to gumb ⋮ ob gumbih predvajanja
     * (kartice z dejanji so med gledanjem prekrivale sliko - Lastnik, 3. 10. 2026), z daljincem prva kartica vrste, ki jo
     * uporabnik odpre sam (dol). Vrsta je omejena na sirino zaslona, zadnja kartica je »Pokazi vse« ([napolniOmejeno]) -
     * z daljincem je bila prej polica kartic dejanj in vse vrste, ki je drsela v desno (lastnik, 7. 10. 2026: prikaz kot v
     * medijskem centru velja za vse predvajalnike).
     */
    private fun napolni(vsi: List<Jamendo.Skladba>, video: Boolean, fokusNa: Int = -1) {
        // Naloga 121: nedelujocega kanala ali postaje ni v vrsti in predlogih (razen tistega, ki ravno igra).
        val zdajId = GlasbaStoritev.trenutna()?.id
        val seznam = vsi.filterNot { it.id != zdajId && MrtviKanali.skrij(this, it) }
        zadnjiPredlogi = seznam to video
        val fokus = predlogiNiz.findFocus() != null
        predlogiNiz.removeAllViews()
        dejanjaMeni.clear()
        @Suppress("UNUSED_PARAMETER")       // ikona: seznam dejanj je besedilen; ostane ob klicih, kjer pove, kaj dejanje je
        fun dejanje(naslov: String, podnaslov: String, ikona: Int, klik: () -> Unit) { dejanjaMeni += Triple(naslov, podnaslov, klik) }
        dejanje(getString(R.string.os_mediji_isci_kartica), getString(R.string.os_mediji_isci_kartica_opis), R.drawable.os_ikona_isci) { odpriIskanje() }
        // Gumb [gumbZvok] je v vrsti za dotik, ki je z daljincem ni: tam je izbira v seznamu dejanj.
        if (!dotik && ZvocneSledi.imaIzbiro(GlasbaStoritev.predvajalnik)) dejanje(getString(R.string.os_mediji_zvocna_sled),
            ZvocneSledi.trenutna(this, GlasbaStoritev.predvajalnik), R.drawable.os_ikona_zvocne_sledi) { izberiZvocnoSled() }
        val vrsta = GlasbaStoritev.vrsta()
        val zdaj = GlasbaStoritev.trenutna()
        // Zvocnik v omrezju (DLNA): zvocnik vir potegne sam, ta naprava je le daljinec.
        val naZvocniku = Zvocniki.aktivni
        // Naloga 104: izbira zvocnika je v »Vec moznosti« na vseh napravah (na dotik tudi viden gumb [gumbZvocnik]), ob »Poslji na napravo«.
        if (naZvocniku != null) {
            val i = predlogiNiz.childCount
            dejanje(getString(R.string.zvocnik_na, naZvocniku.ime), Zvocniki.aktivnaSkladba?.naslov ?: "", R.drawable.os_ikona_predvajaj_na) { ZvocnikIzbira.upravljaj(this) { napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, i) } }
        } else if (zdaj != null && (!video || GlasbaStoritev.zvokIzVidea(zdaj)) && GlasbaStoritev.zaZvocnikPonudba(this, zdaj) { if (!isFinishing) napolni(zadnjiPredlogi.first, zadnjiPredlogi.second) }) {
            val i = predlogiNiz.childCount
            dejanje(getString(R.string.zvocnik_predvajaj_na), zdaj.naslov, R.drawable.os_ikona_predvajaj_na) { ZvocnikIzbira.izberi(this, zdaj) { napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, i) } }
        }
        // Naloga 117: seja daljinca - upravljanje predvajanja na drugi napravi.
        OddaljenoPredvajanje.cilj?.let { n ->
            val i = predlogiNiz.childCount
            dejanje(getString(R.string.naprava_upravljaj, DatotekeActivity.lepoIme(n.ime)), OddaljenoPredvajanje.stanje.naslov, R.drawable.os_ikona_link) {
                ZvocnikIzbira.upravljajNapravo(this) { napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, i) }
            }
        }
        // "Poslji na napravo": kar igra tu, drugi napravi v Linku - tam caka tiho Sprejmi/Zavrni, tu igra naprej (pravila 28. 9.).
        if (zdaj != null && Predaja.cilji(this).isNotEmpty()) {
            dejanje(getString(R.string.os_predaja_poslji), getString(R.string.os_predaja_poslji_opis), R.drawable.os_ikona_link) { posljiNaNapravo() }
        }
        if (zdaj != null && MedijskiViri.shranljiva(zdaj)) {
            val je = MedijskiViri.jePriljubljena(this, zdaj)
            dejanje(getString(if (je) R.string.os_mediji_odstrani_prilj else R.string.os_mediji_dodaj_prilj), zdaj.naslov, R.drawable.os_ikona_srce) {
                val da = MedijskiViri.preklopiPriljubljeno(this, zdaj)
                android.widget.Toast.makeText(this, if (da) R.string.os_mediji_dodano_prilj else R.string.os_mediji_odstranjeno_prilj, android.widget.Toast.LENGTH_SHORT).show()
                napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, 0)
            }
        }
        // Svoj seznam predvajanja nastaja med poslusanjem: trenutno skladbo dodas na obstojecega ali novega.
        if (zdaj != null && !zdaj.radio && SeznamOkno.mozno(zdaj)) {
            dejanje(getString(R.string.os_seznam_dodaj), zdaj.naslov, R.drawable.os_ikona_plus) { SeznamOkno.dodaj(this, zdaj) }
        }
        if (!video && vrsta.count { MedijskiViri.shranljiva(it) } > 1) {
            dejanje(getString(R.string.os_mediji_shrani_vrsto), getString(R.string.os_mediji_shrani_vrsto_opis), R.drawable.os_ikona_plus) {
                val ime = vrsta.map { it.izvajalec }.distinct().singleOrNull()?.takeIf { it.isNotBlank() } ?: getString(R.string.os_mediji_moja_vrsta)
                MedijskiViri.shraniSeznam(this, ime, vrsta)?.let {
                    android.widget.Toast.makeText(this, getString(R.string.os_mediji_seznam_shranjen, it.ime), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        val p = GlasbaStoritev.predvajalnik
        if (!video && p != null && vrsta.size > 1) {
            val i = predlogiNiz.childCount
            dejanje(getString(R.string.os_mediji_nakljucno),
                getString(if (p.shuffleModeEnabled) R.string.os_mediji_vklopljeno else R.string.os_mediji_izklopljeno), R.drawable.os_ikona_nakljucno) {
                p.shuffleModeEnabled = !p.shuffleModeEnabled
                povejStanje(getString(R.string.os_mediji_nakljucno), getString(if (p.shuffleModeEnabled) R.string.os_mediji_vklopljeno else R.string.os_mediji_izklopljeno))
                napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, i)
            }
        }
        // Lastnik 27. 10. 2026: samodejno naslednja skladba in samodejno naprej po koncu albuma (privzeto vklopljeno).
        if (!video && p != null && zdaj?.radio != true) {
            val iN = predlogiNiz.childCount
            val naslednja = GlasbaStoritev.samodejnoNaslednja(this)
            dejanje(getString(R.string.os_samodejno_naslednja),
                getString(if (naslednja) R.string.os_mediji_vklopljeno else R.string.os_mediji_izklopljeno), R.drawable.os_ikona_naslednja) {
                GlasbaStoritev.nastaviSamodejnoNaslednja(this, !naslednja)
                povejStanje(getString(R.string.os_samodejno_naslednja), getString(if (!naslednja) R.string.os_mediji_vklopljeno else R.string.os_mediji_izklopljeno))
                napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, iN)
            }
            val iA = predlogiNiz.childCount
            val album = GlasbaStoritev.samodejnoAlbum(this)
            dejanje(getString(R.string.os_samodejno_album),
                getString(if (album) R.string.os_mediji_vklopljeno else R.string.os_mediji_izklopljeno), R.drawable.os_ikona_glasba) {
                GlasbaStoritev.nastaviSamodejnoAlbum(this, !album)
                povejStanje(getString(R.string.os_samodejno_album), getString(if (!album) R.string.os_mediji_vklopljeno else R.string.os_mediji_izklopljeno))
                napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, iA)
            }
        }
        if (!video && p != null && zdaj?.radio != true) {
            val i = predlogiNiz.childCount
            dejanje(getString(R.string.os_mediji_ponavljanje), getString(when (p.repeatMode) {
                    androidx.media3.common.Player.REPEAT_MODE_ALL -> R.string.os_mediji_ponavljaj_vse
                    androidx.media3.common.Player.REPEAT_MODE_ONE -> R.string.os_mediji_ponavljaj_eno
                    else -> R.string.os_mediji_izklopljeno }), R.drawable.os_ikona_ponavljaj) {
                // Izklopljeno -> vse -> ena skladba -> izklopljeno
                p.repeatMode = when (p.repeatMode) {
                    androidx.media3.common.Player.REPEAT_MODE_OFF -> androidx.media3.common.Player.REPEAT_MODE_ALL
                    androidx.media3.common.Player.REPEAT_MODE_ALL -> androidx.media3.common.Player.REPEAT_MODE_ONE
                    else -> androidx.media3.common.Player.REPEAT_MODE_OFF
                }
                povejStanje(getString(R.string.os_mediji_ponavljanje), getString(when (p.repeatMode) {
                    androidx.media3.common.Player.REPEAT_MODE_ALL -> R.string.os_mediji_ponavljaj_vse
                    androidx.media3.common.Player.REPEAT_MODE_ONE -> R.string.os_mediji_ponavljaj_eno
                    else -> R.string.os_mediji_izklopljeno }))
                napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, i)
            }
        }
        if (video) {
            val i = predlogiNiz.childCount
            val opis = when (nacinRazmerja) {
                1 -> getString(R.string.os_media_razmerje_fill)
                2 -> getString(R.string.os_media_razmerje_stretch)
                else -> getString(R.string.os_media_razmerje_fit)
            }
            dejanje(getString(R.string.os_media_razmerje), opis, R.drawable.os_ikona_video) {
                nacinRazmerja = (nacinRazmerja + 1) % 3
                prilagodi()
                povejStanje(getString(R.string.os_media_razmerje), getString(when (nacinRazmerja) {
                    1 -> R.string.os_media_razmerje_fill
                    2 -> R.string.os_media_razmerje_stretch
                    else -> R.string.os_media_razmerje_fit }))
                napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, i)
            }
        }
        // Hitrost, casovnik izklopa in podnapisi tudi tu, ne le na Domov (lastnik: "kot VLC").
        // Hitrosti zvocnik v omrezju ne zna spremeniti: med predvajanjem na njem je ne ponujamo.
        if (dotik && p != null && zdaj?.radio != true && !GlasbaStoritev.naZvocniku()) {
            val i = predlogiNiz.childCount
            val hitrost = p.playbackParameters.speed.toString().removeSuffix(".0") + "×"
            dejanje(getString(R.string.os_kartica_hitrost), hitrost, R.drawable.os_ikona_hitrost) {
                val h = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 2f)
                val nova = h.firstOrNull { it > p.playbackParameters.speed + 0.01f } ?: h.first()
                p.setPlaybackSpeed(nova)
                povejStanje(getString(R.string.os_kartica_hitrost), nova.toString().removeSuffix(".0") + "×")
                napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, i)
            }
        }
        if (dotik) {
            val i = predlogiNiz.childCount
            val min = GlasbaStoritev.casovnikMinut()
            dejanje(getString(R.string.os_kartica_casovnik),
                if (min > 0) getString(R.string.os_casovnik_cez, min) else getString(R.string.os_mediji_izklopljeno), R.drawable.os_ikona_casovnik) {
                val c = intArrayOf(15, 30, 60, 90)
                val nov = c.firstOrNull { it > GlasbaStoritev.casovnikMinut() } ?: 0
                GlasbaStoritev.nastaviCasovnik(nov)
                povejStanje(getString(R.string.os_kartica_casovnik), if (nov > 0) getString(R.string.os_casovnik_cez, nov) else getString(R.string.os_mediji_izklopljeno))
                napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, i)
            }
        }
        // Naloga 72: podnapisi iz uporabnikovega dodatka (OpenSubtitles v3 ...) - jeziki in izklop.
        if (video && zdaj != null && imaDodatekPodnapisov()) {
            val jezik = Podnapisi.jezikDodatka(this)
            dejanje(getString(R.string.podnapisi_iz_dodatka),
                if (jezik.isEmpty()) getString(R.string.podnapisi_izklop) else Podnapisi.imeJezika(this, jezik), R.drawable.os_ikona_podnapisi) { izbiraPodnapisov() }
        }
        // Naloga 89: besedilo pesmi (LRCLIB), ce je uporabnik dodal vir - samo pri pesmih.
        if (zdaj != null && besediloMogoce(zdaj)) {
            dejanje(getString(R.string.os_besedila_naslov),
                getString(if (besediloOdprto()) R.string.os_besedila_skrij else R.string.os_besedila_opis), R.drawable.os_ikona_podnapisi) { preklopiBesedilo() }
        }
        if (dotik && video && zdaj != null && zdaj.id.startsWith("krajevno:")) {
            dejanje(getString(R.string.os_podnapisi_dodaj),
                zdaj.podnapisi.firstOrNull()?.ime ?: getString(R.string.os_podnapisi_dodaj_opis), R.drawable.os_ikona_podnapisi) { izberiPodnapise() }
        }
        // Na dotik je Isci zadnji v meniju (med gledanjem je najmanj pomemben).
        if (dotik && dejanjaMeni.size > 1) dejanjaMeni.add(dejanjaMeni.removeAt(0))
        gumbVec?.visibility = if (dejanjaMeni.isEmpty()) View.GONE else View.VISIBLE
        napolniOmejeno(seznam, video)
        // Brez vsebine v vrsti (film brez predlogov) ni niti njenega naslova: cez sliko ostanejo samo gumbi predvajanja.
        predlogiNaslov.visibility = if (karticVsebine == 0) View.GONE else View.VISIBLE
        if (fokusNa >= 0) { if (predlogiOdprti()) predlogiNiz.getChildAt(fokusNa)?.requestFocus() }
        else if (fokus) prvaKartica()
    }

    /** Dejanje iz »Vec moznosti« okno zapre: novo stanje (nakljucno, ponavljanje, hitrost ...) pove kratko obvestilo. */
    private fun povejStanje(dejanje: String, stanje: String) =
        android.widget.Toast.makeText(this, "$dejanje · $stanje", android.widget.Toast.LENGTH_SHORT).show()

    /** Dejanja med predvajanjem na dotik (glej [napolni]). */
    private val dejanjaMeni = mutableListOf<Triple<String, String, () -> Unit>>()
    private var gumbVec: ImageButton? = null

    private fun pokaziDejanja() {
        // Seznam dejanj s svezim stanjem (nakljucno, ponavljanje ...); z daljincem fokus ostane na kartici »Vec moznosti«.
        napolni(zadnjiPredlogi.first, zadnjiPredlogi.second, if (dotik) -1 else 0)
        val d = dejanjaMeni.toList()
        if (d.isEmpty()) return
        // Podnaslov pove stanje (hitrost, razmerje ...); naslova posnetka, ki je ze na zaslonu, ne ponavljamo.
        val posnetek = GlasbaStoritev.trenutna()?.naslov.orEmpty()
        android.app.AlertDialog.Builder(this).setTitle(R.string.os_vec_moznosti)
            .setItems(d.map { (n, p, _) -> if (p.isBlank() || p == n || p == posnetek) n else "$n · $p" }.toTypedArray()) { _, i -> zbudi(); d[i].third() }
            .show()
    }

    /** Stevilo kartic pred vsebino (z daljincem »Vec moznosti«) in stevilo kartic vsebine v vrsti. */
    private var dejanj = 0
    private var karticVsebine = 0

    /** Kartica skladbe, ki igra, in kartica »Pokazi vse« v vrsti (za fokus z daljincem); null, ce ju v vrsti ni. */
    private var karticaTekoce: View? = null
    private var karticaVse: View? = null

    /** Fokus na skladbo, ki igra; ce je ni v vrsti, na prvo kartico vsebine, sicer na prvo kartico. */
    private fun prvaKartica() = (karticaTekoce ?: predlogiNiz.getChildAt(dejanj)?.takeIf { it.isFocusable } ?: predlogiNiz.getChildAt(0))?.requestFocus()

    // ------------------------------------------------------------------ omejena vrsta in vsa vrsta kot mreza

    /** Kje se zacne okno vrste, ki je zdaj v omejeni vrsti, in za kateri seznam velja. */
    private var oknoZacetek = -1
    private var oknoZa: List<String> = emptyList()

    /** Slike kartic vrste: ob ponovni napolnitvi (nova skladba, drsenje mreze) so takoj tu, brez utripa ikone. */
    // Naloga 77: omejeno v bajtih (prej 48 kosov do 320x320 ARGB = do ~19 MB); 6 MB je ~50 kartic 320x180 v RGB_565.
    private val slikeKartic = object : android.util.LruCache<String, android.graphics.Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int = value.allocationByteCount
    }

    private class DrzaloKartice(val koren: LinearLayout, val slika: ImageView, val naslov: TextView, val podnaslov: TextView)

    /** Sirina, ki jo ima vrsta kartic (zaslon brez robov pasu). Iz nastavitve zaslona, zato velja takoj po zasuku. */
    private fun sirinaVrste() = (dp(resources.configuration.screenWidthDp) - prekritje.paddingLeft - prekritje.paddingRight).coerceAtLeast(dp(120))

    private fun mestVVrsti(video: Boolean, sirina: Int = sirinaVrste()) =
        OsPravila.karticVVrsti(sirina, dp((if (video) velikostKartic * 5 / 3 else velikostKartic) + 10), dp(RAZMIK_KARTIC))

    /** Mesto skladbe, ki igra, v [seznam] (vrsta predvajanja); -1, ce je v njem ni. */
    private fun tekociVVrsti(seznam: List<Jamendo.Skladba>): Int {
        val zdaj = GlasbaStoritev.trenutna() ?: return -1
        val i = GlasbaStoritev.predvajalnik?.currentMediaItemIndex ?: -1
        return if (seznam.getOrNull(i)?.id == zdaj.id) i else seznam.indexOfFirst { it.id == zdaj.id }
    }

    /** Prazna kartica, ki zapolni sirino, ki ji jo da vrsta ali mreza: slika je kvadrat (video 16:9) te sirine. */
    private fun novaKartica(video: Boolean): DrzaloKartice {
        val slika = SlikaKartice(this).also { it.video = video; it.setBackgroundColor(osBarva(R.color.os_kartica)) }
        val naslov = besedilo(13f, osBarva(R.color.os_besedilo), true).apply { maxLines = 1; setPadding(dp(2), dp(6), 0, 0) }
        val podnaslov = besedilo(11f, osBarva(R.color.os_umirjeno)).apply { maxLines = 1; setPadding(dp(2), 0, 0, 0) }
        val koren = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(6))
            setBackgroundResource(R.drawable.os_ploscica_app)
            addView(slika, LinearLayout.LayoutParams(-1, -2))
            addView(naslov, LinearLayout.LayoutParams(-1, -2))
            addView(podnaslov, LinearLayout.LayoutParams(-1, -2))
        }
        return DrzaloKartice(koren, slika, naslov, podnaslov).also { koren.tag = it }
    }

    /**
     * Kartica dobi vsebino; [igra] oznaci skladbo, ki zdaj igra: naslov v barvi poudarka, na dotik tudi obroba (z daljincem
     * obroba pomeni fokus, zato je tam ni).
     */
    private fun veziKartico(d: DrzaloKartice, naslov: String, podnaslov: String, slika: String, ikona: Int, igra: Boolean) {
        d.naslov.text = naslov; d.podnaslov.text = podnaslov
        d.naslov.setTextColor(osBarva(if (igra) R.color.os_mint else R.color.os_besedilo))
        d.koren.foreground = if (igra && dotik) GradientDrawable().apply {
            cornerRadius = resources.getDimension(R.dimen.os_kot_ploscica); setColor(Color.TRANSPARENT); setStroke(dp(2), osBarva(R.color.os_mint))
        } else null
        // Ista slika je ze na kartici (osvezitev mreze): nicesar ne nalagamo znova.
        if (d.slika.tag == slika && slika.isNotEmpty() && d.slika.drawable is android.graphics.drawable.BitmapDrawable) return
        d.slika.tag = slika
        val znana = if (slika.startsWith("https://")) slikeKartic.get(slika) else null
        if (znana != null) { d.slika.scaleType = ImageView.ScaleType.CENTER_CROP; d.slika.setImageBitmap(znana); return }
        // Ikona v sredini kartice na polovici njene sirine; slika jo prekrije, ko pride.
        d.slika.scaleType = ImageView.ScaleType.FIT_CENTER
        d.slika.setImageDrawable(android.graphics.drawable.InsetDrawable(getDrawable(ikona), 0.25f))
        if (!slika.startsWith("https://")) return
        try {
            delavec.execute {
                if (d.slika.tag != slika) return@execute          // kartica medtem kaze drugo skladbo (mreza jih uporablja znova)
                val b = (SpletniVir.bajtiSlike(this, slika) ?: Jamendo.bajti(slika))?.let { VarnaSlika.izBajtov(it, 320) }?.let { MedijskiPredpomnilnik.zaPomnilnik(it) } ?: return@execute
                glavna.post {
                    slikeKartic.put(slika, b)
                    if (d.slika.tag == slika) { d.slika.scaleType = ImageView.ScaleType.CENTER_CROP; d.slika.setImageBitmap(b) }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { }   // zaslon se zapira
    }

    private fun karticaSkladbe(d: DrzaloKartice, sk: Jamendo.Skladba, igra: Boolean) = veziKartico(d, sk.naslov,
        if (SpletniVir.jeEnota(sk)) "" else sk.izvajalec, sk.slika, if (sk.video) R.drawable.os_ikona_video else R.drawable.os_ikona_glasba, igra)

    /**
     * Vrsta kartic je omejena na sirino zaslona - toliko kartic, kolikor jih gre vanjo, zadnja je »Pokazi vse«, ki odpre
     * ves seznam kot mrezo ([odpriMrezoVrste]). Prej je bila polica, ki drsi v desno (lastnik, 7. 10. 2026: prikaz kot v
     * medijskem centru velja za vse predvajalnike). Z daljincem je prva kartica »Vec moznosti« (dejanja). Skladba, ki igra,
     * je oznacena; okno vrste se premakne sele, ko je v njem ni vec ([OsPravila.oknoVrste]).
     */
    private fun napolniOmejeno(seznam: List<Jamendo.Skladba>, video: Boolean) {
        val mest = mestVVrsti(video)
        val meni = !dotik && dejanjaMeni.isNotEmpty()
        val oznake = seznam.map { it.id }
        if (oznake != oknoZa) { oknoZa = oznake; oknoZacetek = -1 }
        val tekoci = if (video) -1 else tekociVVrsti(seznam)
        val okno = OsPravila.oknoVrste(seznam.size, tekoci, if (meni) mest - 1 else mest, oknoZacetek)
        oknoZacetek = okno.zacetek
        karticaTekoce = null; karticaVse = null
        var mesto = 0
        fun dodaj(v: View) {
            predlogiNiz.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (mesto < mest - 1) marginEnd = dp(RAZMIK_KARTIC) })
            mesto++
        }
        fun zaVrsto(klik: () -> Unit) = novaKartica(video).also { d ->
            d.koren.isFocusable = true; d.koren.isClickable = true
            d.koren.setOnClickListener { zbudi(); klik() }
        }
        if (meni) {
            val d = zaVrsto { pokaziDejanja() }
            veziKartico(d, getString(R.string.os_vec_moznosti), "", "", R.drawable.os_ikona_vec, false)
            dodaj(d.koren)
        }
        dejanj = mesto
        for (j in 0 until okno.stevilo) {
            val i = okno.zacetek + j
            val sk = seznam[i]
            val d = zaVrsto { izberiIzVrste(sk, i, video) }
            karticaSkladbe(d, sk, i == tekoci)
            if (i == tekoci) karticaTekoce = d.koren
            dodaj(d.koren)
        }
        if (okno.pokaziVse) {
            val d = zaVrsto { odpriMrezoVrste() }
            veziKartico(d, getString(R.string.os_media_pokazi_vse),
                resources.getQuantityString(R.plurals.os_stevilo_posnetkov, seznam.size, seznam.size), "", R.drawable.os_ikona_mreza, false)
            karticaVse = d.koren
            dodaj(d.koren)
        }
        karticVsebine = okno.stevilo
        // Prazna mesta: kartice ostanejo enako velike, tudi ko jih je manj kot mest.
        if (mesto > 0) while (mesto < mest) dodaj(android.widget.Space(this))
    }

    /** Dotik kartice iz vrste ali mreze: skladba iz vrste predvajanja (na zvocniku, ce igra zvocnik) ali predlagan video. */
    private fun izberiIzVrste(sk: Jamendo.Skladba, i: Int, video: Boolean) {
        if (video) { predvajajVideo(sk); return }
        val vrsta = GlasbaStoritev.vrsta()
        val cilj = if (vrsta.getOrNull(i)?.id == sk.id) i else vrsta.indexOfFirst { it.id == sk.id }
        if (cilj >= 0) GlasbaStoritev.predvajajIzVrste(cilj)
    }

    private var mrezaVrste: View? = null
    private var mrezaPogled: android.widget.GridView? = null
    private var mrezaSeznam: List<Jamendo.Skladba> = emptyList()
    private var mrezaVideo = false
    private var mrezaTekoci = -1

    private fun mrezaOdprta() = mrezaVrste != null

    private inner class VrstaAdapter(val seznam: List<Jamendo.Skladba>, val video: Boolean) : android.widget.BaseAdapter() {
        override fun getCount() = seznam.size
        override fun getItem(i: Int): Any = seznam[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, stari: View?, stars: android.view.ViewGroup?): View {
            val d = (stari?.tag as? DrzaloKartice) ?: novaKartica(video)
            karticaSkladbe(d, seznam[i], !video && i == mrezaTekoci)
            return d.koren
        }
    }

    /**
     * »Pokazi vse«: vsa vrsta (ali vsi predlogi) kot mreza cez ves zaslon. Dotik kartice (z daljincem OK) jo predvaja in
     * mrezo zapre, Nazaj jo zapre. Mreza kartice uporablja znova, zato dolg seznam ne nalozi vseh slik hkrati. Odpre se
     * pri skladbi, ki igra.
     */
    private fun odpriMrezoVrste(seznam: List<Jamendo.Skladba> = zadnjiPredlogi.first, video: Boolean = zadnjiPredlogi.second) {
        if (mrezaOdprta() || seznam.isEmpty()) return
        val koren = prekritje.parent as? FrameLayout ?: return
        val rob = dp(if (resources.configuration.screenWidthDp < 480) 16 else 28)
        mrezaSeznam = seznam; mrezaVideo = video; mrezaTekoci = if (video) -1 else tekociVVrsti(seznam)
        val mreza = android.widget.GridView(this).apply {
            numColumns = mestVVrsti(video, dp(resources.configuration.screenWidthDp) - 2 * rob)
            horizontalSpacing = dp(RAZMIK_KARTIC); verticalSpacing = dp(RAZMIK_KARTIC)
            stretchMode = android.widget.GridView.STRETCH_COLUMN_WIDTH
            // Z daljincem je izbrana kartica obrobljena (kot fokus drugod); na dotik izbire ni.
            selector = if (dotik) android.graphics.drawable.ColorDrawable(Color.TRANSPARENT) else GradientDrawable().apply {
                cornerRadius = resources.getDimension(R.dimen.os_kot_ploscica); setColor(Color.TRANSPARENT); setStroke(dp(3), osBarva(R.color.os_mint))
            }
            setDrawSelectorOnTop(true)
            // Izbira je vidna samo, dokler ima mreza fokus (sicer bi bili oznaceni dve stvari: gumb »Nazaj« in kartica).
            setOnFocusChangeListener { _, ima -> selector?.alpha = if (ima) 255 else 0; invalidate() }
            isVerticalScrollBarEnabled = false
            clipToPadding = false; setPadding(0, 0, 0, dp(24))
            adapter = VrstaAdapter(seznam, video)
            setOnItemClickListener { _, _, i, _ ->
                zbudi()
                val sk = mrezaSeznam.getOrNull(i) ?: return@setOnItemClickListener
                val v = mrezaVideo
                zapriMrezoVrste()
                izberiIzVrste(sk, i, v)
            }
        }
        val plosca = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0B1418.toInt())
            isClickable = true                                          // dotik ne pade skozi na gumbe pod mrezo
            setPadding(rob, dp(16), rob, 0)
        }
        val glava = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        glava.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(16), dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x99101820.toInt()); setStroke(dp(1), 0x33FFFFFF) }
            isClickable = true; isFocusable = true
            contentDescription = getString(R.string.btn_back)
            setOnClickListener { zapriMrezoVrste() }
            // Z daljincem: fokus na gumbu je obroba v barvi poudarka (kot pri karticah).
            val fokusGumbaNazaj = View.OnFocusChangeListener { v, ima ->
                (v.background as? GradientDrawable)?.setStroke(dp(if (ima) 2 else 1), if (ima) osBarva(R.color.os_mint) else 0x33FFFFFF)
            }
            onFocusChangeListener = fokusGumbaNazaj
            addView(ImageView(this@PredvajanjeActivity).apply {
                setImageResource(R.drawable.ic_m_back)
                imageTintList = android.content.res.ColorStateList.valueOf(osBarva(R.color.os_besedilo))
            }, LinearLayout.LayoutParams(dp(32), dp(32)))
            addView(besedilo(15f, osBarva(R.color.os_besedilo), true).apply { text = getString(R.string.btn_back); maxLines = 1; setPadding(dp(6), 0, 0, 0) })
        })
        glava.addView(besedilo(20f, osBarva(R.color.os_besedilo), true).apply { text = predlogiNaslov.text; maxLines = 1; setPadding(dp(14), 0, dp(10), 0) },
            LinearLayout.LayoutParams(0, -2, 1f))
        glava.addView(besedilo(14f, osBarva(R.color.os_umirjeno)).apply {
            text = resources.getQuantityString(R.plurals.os_stevilo_posnetkov, seznam.size, seznam.size); maxLines = 1 })
        plosca.addView(glava, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        plosca.addView(mreza, LinearLayout.LayoutParams(-1, 0, 1f))
        // Pod zatemnitvijo (kot gumb Nazaj), nad vsem drugim.
        koren.addView(plosca, koren.indexOfChild(tema).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1))
        mrezaVrste = plosca; mrezaPogled = mreza
        fokusPodMrezo(false)
        mreza.requestFocus()
        if (mrezaTekoci > 0 || !dotik) mreza.setSelection(mrezaTekoci.coerceAtLeast(0))
        zbudi()
    }

    private fun zapriMrezoVrste() {
        val m = mrezaVrste ?: return
        (m.parent as? android.view.ViewGroup)?.removeView(m)
        mrezaVrste = null; mrezaPogled = null; mrezaSeznam = emptyList()
        fokusPodMrezo(true)
        // Izbira samo na vidno kartico (kartica v skriti vrsti bi tipke dobivala nevidna).
        if (!dotik && predlogiOdprti()) (karticaVse ?: predlogiNiz.getChildAt(0))?.requestFocus()
        zbudi()
    }

    /** Dokler je mreza odprta, tipke (tipkovnica, daljinec prek Safeer Link) in bralnik zaslona ne dosezejo gumbov pod njo. */
    private fun fokusPodMrezo(dovoljen: Boolean) {
        prekritje.descendantFocusability = if (dovoljen) android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS else android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        prekritje.importantForAccessibility = if (dovoljen) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        gumbNazaj?.isFocusable = dovoljen; gumbZvocnik?.isFocusable = dovoljen
    }

    /** Odprta mreza vrste sledi predvajanju: oznaka skladbe, ki igra, in spremenjena vrsta. */
    private fun osveziMrezoVrste() {
        val m = mrezaPogled ?: return
        if (mrezaVideo) return                                          // predlogi se pod prstom ne menjajo
        val vrsta = GlasbaStoritev.vrsta()
        if (vrsta.isEmpty() || jeVideo()) { zapriMrezoVrste(); return }
        val prej = mrezaTekoci
        mrezaTekoci = tekociVVrsti(vrsta)
        if (vrsta.map { it.id } != mrezaSeznam.map { it.id }) { mrezaSeznam = vrsta; m.adapter = VrstaAdapter(vrsta, false) }
        else if (prej != mrezaTekoci) (m.adapter as? android.widget.BaseAdapter)?.notifyDataSetChanged()
    }

    // ------------------------------------------------------------------ gumb zvocnika (dotik)

    /** Gumb zvocnika: viden, kadar glasba ze igra na zvocniku ali jo je nanj mogoce poslati; na zvocniku je obarvan. */
    private fun osveziGumbZvocnika(sk: Jamendo.Skladba) {
        val g = gumbZvocnik ?: return
        val na = GlasbaStoritev.naZvocniku()
        // Gumb »Predvajaj na napravi«: vedno, ko je zaslon odklenjen (naprave Linka in Bluetooth ne rabijo toka za zvocnik).
        // Razresevanje toka za zvocnik (YouTube) zacnemo vnaprej, da je zvocnik v izbiri, ko jo uporabnik odpre.
        if (!na && (!sk.video || GlasbaStoritev.zvokIzVidea(sk))) GlasbaStoritev.zaZvocnikPonudba(this, sk) {}
        g.visibility = if (!zaklenjeno) View.VISIBLE else View.GONE
        val barva = osBarva(if (na) R.color.os_mint else R.color.os_besedilo)
        g.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(barva)
        g.setTextColor(barva)
        g.contentDescription = (if (na) Zvocniki.napis(this) else null) ?: getString(R.string.zvocnik_na_napravi)
    }

    /** Glasba ze igra na zvocniku: upravljanje (glasnost, premor, nazaj na to napravo); sicer izbira zvocnika. */
    private fun izberiZvocnik() {
        val zdaj = GlasbaStoritev.trenutna() ?: return
        // Lastnik 27. 10. 2026: en gumb za zvocnike v omrezju, naprave Linka in Bluetooth (ZvocnikIzbira.predvajajNaNapravi).
        ZvocnikIzbira.predvajajNaNapravi(this, zdaj) { osvezi() }
    }

    /** Video iz predlogov: razresimo datoteko in ga predvajamo tu - zaslon ostane odprt. */
    private fun predvajajVideo(sk: Jamendo.Skladba) {
        val kljuc = sk.id.ifBlank { sk.povezava.ifBlank { sk.naslov } }
        // Novejsa izbira ima prednost: priprava prejsnje se po koncu zavrze. Prej se je druga izbira med pripravo tiho izgubila
        // (na dotik vrsta med pripravo ostane odprta - cetrti pregled, R6-B3).
        pripravaVTeKu = kljuc
        android.widget.Toast.makeText(this, getString(R.string.os_media_pripravljam, sk.naslov), android.widget.Toast.LENGTH_SHORT).show()
        // Na dotik vrsta ostane odprta in se osvezi na mestu, ko novi video stece ([osvezi]). Prej se je zaprla (gumbi so
        // skocili navzdol), ob naslednjem dotiku pa se je vrnila prazna in kartice so prisle pod prst sele z omrezja.
        if (!dotik) zapriPredloge()
        naslov.text = sk.naslov; izvajalec.text = getString(R.string.os_glasba_nalagam)
        if (SpletniVir.jeEnota(sk)) {
            SpletniVir.razresi(this, sk) { r ->
                if (pripravaVTeKu != kljuc) return@razresi                  // prehitela jo je novejsa izbira
                pripravaVTeKu = ""
                if (isFinishing) return@razresi
                if (r == null) {
                    SpletniIgralec.zadnja = java.lang.ref.WeakReference(this)
                    GlasbaStoritev.predvajajSplet(this, sk)
                    return@razresi
                }
                GlasbaStoritev.predvajaj(this, listOf(r), 0)
            }
        } else {
            delavec.execute {
                val r = try {
                    when {
                        JavnaLast.jeEnota(sk) -> JavnaLast.razresi(sk)
                        TuneIn.jeEnota(sk) -> TuneIn.razresi(sk)
                        else -> PeerTube.razresi(sk, MedijskiViri.streznikiPeerTube(this))
                    }
                } catch (_: Exception) { null }
                glavna.post {
                    if (pripravaVTeKu != kljuc) return@post                  // prehitela jo je novejsa izbira
                    pripravaVTeKu = ""
                    if (isFinishing) return@post
                    if (r == null) {
                        izvajalec.text = getString(R.string.os_glasba_napaka)
                        android.widget.Toast.makeText(this, getString(R.string.os_media_priprava_napaka, sk.naslov), android.widget.Toast.LENGTH_LONG).show()
                        return@post
                    }
                    GlasbaStoritev.predvajaj(this, listOf(r), 0)
                }
            }
        }
    }

    /** Iskanje v Medijih; predvajanje igra naprej v ozadju. */
    private fun odpriIskanje() {
        startActivity(Intent(this, GlasbaActivity::class.java).putExtra(GlasbaActivity.ISKANJE_BESEDA, "")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    /** Pokaze podatke in odmakne zatemnitev. */
    /** Od kdaj je predvajalnik pripravljen brez prve slike (0 = ni tako): zvok tece, slike pa dekodirnik ne da. */
    private var brezSlikeOd = 0L

    private fun seNalaga(): Boolean {
        val p = GlasbaStoritev.predvajalnik ?: return false
        // Zvocnik skladbo sele nalaga (od ukaza do zvoka mine sekunda ali vec).
        if (GlasbaStoritev.naZvocniku()) return Zvocniki.stanje.let { it.zeliIgrati && !it.igral }
        if (p.playbackState == Player.STATE_ENDED || p.playerError != null) return false
        if (p.playbackState == Player.STATE_BUFFERING) return true
        // Spletni igralec (WebView) ne javlja prve slike: zanj velja le polnjenje medpomnilnika.
        val caka = jeVideo() && p !is SpletniIgralec && !prvaSlika && p.playWhenReady
        if (!caka || p.playbackState != Player.STATE_READY || !p.isPlaying) { brezSlikeOd = 0L; return caka }
        // Pripravljen in igra, slike pa po 4 s se ni: video brez slike (npr. ta naprava zna le zvok) - ne vrtimo se v nedogled.
        if (brezSlikeOd == 0L) { brezSlikeOd = System.currentTimeMillis(); glavna.postDelayed({ posodobiNalaganje() }, 4_200) }
        if (System.currentTimeMillis() - brezSlikeOd < 4_000) return true
        if (GlasbaStoritev.trenutna()?.let { SprotnaPomoc.tokZa(it) } == null && izvajalec.text != getString(R.string.os_glasba_napaka_dekodirnik))
            izvajalec.text = getString(R.string.os_glasba_napaka_dekodirnik)
        return false
    }

    // ------------------------------------------------------------------ podnapisi iz dodatkov (naloga 72)

    /** Naslov, ki igra, za /subtitles/ dodatka: (tip, id) po IMDb; null = ni video ali ni IMDb. */
    private fun idPodnapisov(): Pair<String, String>? {
        val sk = GlasbaStoritev.trenutna()?.takeIf { it.video } ?: return null
        return OsPravila.idPodnapisov(sk.imdbId, sk.season, sk.episode)
    }

    private fun dodatkiStremio() = MedijskiViri.vsi(this).filter { it.jeStremio }.map { it.naslov }

    /** Ali kateri dodatek uporabnika daje podnapise za ta naslov (brez omrezja; brez dodatka ni nobene zahteve). */
    private fun imaDodatekPodnapisov(): Boolean = idPodnapisov()?.let { (tip, id) -> Stremio.imaPodnapise(dodatkiStremio(), tip, id) } == true

    /** Posnetek, za katerega smo podnapise iz dodatka ze dodali ali poiskali v zapomnjenem jeziku (enkrat na posnetek). */
    private var podnapisiDodatkaZa = ""

    private fun izberiZvocnoSled() { GlasbaStoritev.predvajalnik?.let { p -> ZvocneSledi.izberi(this, p) { posodobiPodnapise() } } }

    /** Gumb podnapisov, tipka gor in »Vec moznosti«: brez dodatka kot doslej, z dodatkom tudi jeziki iz dodatka. */
    private fun izbiraPodnapisov() {
        val p = GlasbaStoritev.predvajalnik ?: return
        val id = idPodnapisov()
        if (id == null || !imaDodatekPodnapisov()) { Podnapisi.izberi(this, p) { posodobiPodnapise() }; return }
        android.widget.Toast.makeText(this, R.string.podnapisi_iscem, android.widget.Toast.LENGTH_SHORT).show()
        val naslovi = dodatkiStremio()
        val sk = GlasbaStoritev.trenutna()
        val urlToka = sk?.zvok.orEmpty()
        val glaveToka = SpletniVir.glaveToka(urlToka)
        val imeDatoteke = sk?.imeDatoteke
        delavec.execute {
            val odtis = if (urlToka.isNotEmpty()) Podnapisi.odtisToka(urlToka, glaveToka) else null
            val najdeni = try { Stremio.podnapisi(naslovi, id.first, id.second, odtis?.first, odtis?.second, imeDatoteke) } catch (_: Exception) { emptyList() }
            android.util.Log.i("SafeerOsMedia", "podnapisi iz dodatkov: ${najdeni.size} v ${najdeni.map { it.jezik }.distinct().size} jezikih za ${id.first}/${id.second}")
            runOnUiThread { if (!isFinishing && idPodnapisov() == id) pokaziJezikePodnapisov(najdeni) }
        }
    }

    /** Izklopljeno, podnapisi videa (ce jih ima) in jeziki iz dodatka: jezik vmesnika, anglescina, ostali po abecedi. */
    private fun pokaziJezikePodnapisov(najdeni: List<Stremio.PodnapisDodatka>) {
        val p = GlasbaStoritev.predvajalnik ?: return
        val jeziki = OsPravila.jezikiPodnapisov(najdeni.map { it.jezik }, resources.configuration.locales[0].language)
        val videa = Podnapisi.imaPodnapise(p)
        if (jeziki.isEmpty() && !videa) {
            // Meni se vseeno odpre: vrstica »Izklopljeno« mora biti dosegljiva tudi brez najdenih podnapisov.
            android.widget.Toast.makeText(this, R.string.podnapisi_ni_najdenih, android.widget.Toast.LENGTH_LONG).show()
        }
        val zamik = if (videa) 2 else 1
        val imena = listOf(getString(R.string.podnapisi_izklop)) + (if (videa) listOf(getString(R.string.podnapisi_videa)) else emptyList()) +
            jeziki.map { Podnapisi.imeJezika(this, it).ifBlank { it } }
        // Zamik je PRVA vrstica (lastnik 14. 11. 2026: gumba ni nasel - bil je zadnji, pod 23 jeziki), zato se vse vrstice premaknejo za 1.
        val trenutni = when {
            !Podnapisi.vklopljeni(p) -> 1
            else -> jeziki.indexOf(Podnapisi.jezikDodatka(this)).let { if (it >= 0) it + zamik + 1 else -1 }
        }
        android.app.AlertDialog.Builder(this).setTitle(R.string.podnapisi_naslov)
            .setSingleChoiceItems((listOf(Podnapisi.vrsticaZamika(this, p)) + imena).toTypedArray(), trenutni) { d, izbira ->
                d.dismiss()
                val k = izbira - 1
                when {
                    izbira == 0 -> Podnapisi.pokaziZamik(this)
                    // CodeRabbit 14. 11. 2026: izklop ali podnapisi videa razveljavita izbiro jezika, ki se caka na referenco.
                    k == 0 -> { izbiraPodnapisa++; Podnapisi.izklopiDodatek(this, p); posodobiPodnapise() }
                    videa && k == 1 -> { izbiraPodnapisa++; Podnapisi.izberi(this, p) { posodobiPodnapise() } }
                    else -> naloziPodnapis(najdeni, jeziki[k - zamik])
                }
            }.show()
    }

    /**
     * Podnapis v [jezik] z izdajo, ki se z videom ujema najbolje, gre v tok na istem mestu; jezik si zapomnimo. Ce je iz druge
     * izdaje, se pred tem v ozadju pripravi samodejna uskladitev ([Podnapisi.pripraviUskladitev], 14. 11. 2026).
     */
    /** Zeton zadnje izbire podnapisa v meniju ([naloziPodnapis]). */
    private var izbiraPodnapisa = 0

    private fun naloziPodnapis(najdeni: List<Stremio.PodnapisDodatka>, jezik: String) {
        val p0 = GlasbaStoritev.predvajalnik ?: return
        val sk = GlasbaStoritev.trenutna()
        val imeDatoteke = sk?.imeDatoteke
        val visina = Podnapisi.visinaVidea(p0)
        val prvi = Podnapisi.najboljsi(najdeni, jezik, imeDatoteke, visina) ?: return
        val kljuc = sk?.id
        // Slepi pregled 14. 11. 2026 (S5): uporabnik izbere znova, preden se prenese referenca - velja zadnja izbira.
        val zeton = ++izbiraPodnapisa
        delavec.execute {
            Podnapisi.pripraviUskladitev(prvi, najdeni, imeDatoteke, visina)
            runOnUiThread {
                if (isFinishing || GlasbaStoritev.trenutna()?.id != kljuc || zeton != izbiraPodnapisa) return@runOnUiThread
                val p = GlasbaStoritev.predvajalnik ?: return@runOnUiThread
                if (!GlasbaStoritev.dodajPodnapise(listOf(Podnapisi.izDodatka(this, prvi)))) {
                    android.widget.Toast.makeText(this, R.string.podnapisi_ne_gre, android.widget.Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                podnapisiDodatkaZa = GlasbaStoritev.trenutna()?.id.orEmpty()
                Podnapisi.vklopiJezik(this, p, jezik)
                posodobiPodnapise()
            }
        }
    }

    /** Zapomnjen jezik (uporabnik ga je enkrat izbral): ob novem filmu z dodatkom podnapise poiscemo in vklopimo sami. */
    /** Zunanji pregled 3. 11. 2026: od kdaj je predvajalnik za [pripravljenZa] v STATE_READY (0 = ni). */
    private var pripravljenOd = 0L
    private var pripravljenZa = ""
    /** Najdeni podnapis, ki caka na naslednji premor ([OsPravila.podnapisZdajAliObPremoru]). */
    private var podnapisObPremoru: Pair<String, Stremio.PodnapisDodatka>? = null

    private var zadnjiRazlogPodnapisovZa = ""

    private fun razlogPodnapisov(kljuc: String, razlog: String) {
        if (zadnjiRazlogPodnapisovZa != kljuc) {
            zadnjiRazlogPodnapisovZa = kljuc
            android.util.Log.d("SafeerPodnapisi", razlog)
        }
    }

    private fun samodejniPodnapisi() {
        val skTrenutna = GlasbaStoritev.trenutna()
        val kljuc = skTrenutna?.id
        if (kljuc == null) {
            razlogPodnapisov("null", "trenutna null")
            return
        }
        val p0 = GlasbaStoritev.predvajalnik ?: return
        // Najden podnapis caka na premor: med predvajanjem nova priprava vira za hip prekine sliko in zvok (MediaTek).
        podnapisObPremoru?.let { (k, prvi) ->
            // TV 6. 11. 16:09: med zatikom isPlaying=false - ni premor (39 s). Izklop uporabnika cakajocega pocisti (2.1.242).
            when (PodnapisiPravila.cakajoci(k, kljuc, OsPravila.podnapisZdajAliObPremoru(p0.playWhenReady), Podnapisi.jeIzklopljen(this))) {
                PodnapisiPravila.ObPremoru.POCISTI -> podnapisObPremoru = null
                PodnapisiPravila.ObPremoru.DODAJ -> { podnapisObPremoru = null; dodajSamodejno(prvi) }
                PodnapisiPravila.ObPremoru.CAKAJ -> {}
            }
        }
        val jezik = Podnapisi.jezikZaSamodejno(this)
        if (jezik == null) {
            razlogPodnapisov(kljuc, "jezik prazen")
            return
        }
        if (kljuc == podnapisiDodatkaZa) {
            razlogPodnapisov(kljuc, "kljuc == podnapisiDodatkaZa")
            return
        }
        // Iscemo sele, ko slika tece (STATE_READY vsaj 1 s) - ne med zagonom slike.
        val zdaj = android.os.SystemClock.uptimeMillis()
        val pripravljen = p0.playbackState == androidx.media3.common.Player.STATE_READY
        // CodeRabbit 4. 11. 2026: prvi klic med nalaganjem je postavil 0, naslednji v STATE_READY ga ni vec nastavil -
        // samodejni podnapisi se niso iskali (OsPravila.pripravljenOd).
        pripravljenOd = OsPravila.pripravljenOd(pripravljenZa, pripravljenOd, kljuc, pripravljen, zdaj)
        pripravljenZa = kljuc
        if (!OsPravila.podnapisiZdaj(pripravljen, pripravljenOd, zdaj)) {
            if (pripravljen) glavna.postDelayed({ if (!isFinishing) samodejniPodnapisi() }, OsPravila.PODNAPISI_PO_READY_MS + 50)
            return
        }
        // Tocka 17: vdelana mehka sled v jeziku uporabnika ima prednost; zunanjih podnapisov ne dodajamo.
        val vdelani = Podnapisi.posnetki(p0).filter { (g, i) -> g.getTrackFormat(i).selectionFlags and androidx.media3.common.C.SELECTION_FLAG_FORCED == 0 }.map { (g, i) -> g.getTrackFormat(i).language.orEmpty() }
        if (OsPravila.vdelanVJeziku(vdelani, jezik)) {
            podnapisiDodatkaZa = kljuc
            Podnapisi.vklopiJezik(this, p0, jezik)
            razlogPodnapisov(kljuc, "vdelana sled v jeziku $jezik (${vdelani.size} sledi), zunanjih ne iscemo")
            return
        }
        val id = idPodnapisov()
        if (id == null) {
            razlogPodnapisov(kljuc, "idPodnapisov null (id=${skTrenutna.id} imdbId=${skTrenutna.imdbId} video=${skTrenutna.video})")
            return
        }
        if (!imaDodatekPodnapisov()) {
            razlogPodnapisov(kljuc, "!imaDodatekPodnapisov")
            return
        }
        podnapisiDodatkaZa = kljuc
        // HLS podnapisov iz dodatka ne sprejme: dodatkov ne sprasujemo (gumb podnapisov to pove).
        if (GlasbaStoritev.jeHls()) { 
            razlogPodnapisov(kljuc, "HLS")
            android.util.Log.i("SafeerOsMedia", "podnapisi iz dodatkov: tok HLS, ne iscemo")
            return 
        }
        val prefs = getSharedPreferences("safeer_mediji", MODE_PRIVATE)
        val vsi = dodatkiStremio()
        val naslovi = OsPravila.dodatkiZaPodnapise(vsi, prefs.getString(K_ZADNJI_PODNAPISI, "").orEmpty()) { SkrivnostiPravila.odtis(Stremio.osnova(it)) }
        val sk = skTrenutna
        val urlToka = sk.zvok
        val glaveToka = SpletniVir.glaveToka(urlToka)
        val imeDatoteke = sk.imeDatoteke
        val visina = Podnapisi.visinaVidea(p0)
        delavec.execute {
            val odtis = if (urlToka.isNotEmpty()) Podnapisi.odtisToka(urlToka, glaveToka) else null
            // 14. 11. 2026: podnapis izdaje, ki se z videom ujema najbolje (ne prvi po dodatku); iz druge izdaje ga poravnamo.
            fun isci(d: List<String>): Stremio.PodnapisDodatka? {
                val najdeni = try { Stremio.podnapisi(d, id.first, id.second, odtis?.first, odtis?.second, imeDatoteke) } catch (_: Exception) { emptyList() }
                val izbran = Podnapisi.najboljsi(najdeni, jezik, imeDatoteke, visina) ?: return null
                Podnapisi.pripraviUskladitev(izbran, najdeni, imeDatoteke, visina)
                return izbran
            }
            // Neodvisni pregled 4. 11. 2026: zadnji dodatek, ki je zadel, podnapisov v tem jeziku nima - v istem opravilu
            // vprasamo se ostale (prej je podnapisiDodatkaZa ponovno iskanje za ta naslov zaprl).
            val prvi = isci(naslovi) ?: OsPravila.ostaliZaPodnapise(vsi, naslovi).takeIf { it.isNotEmpty() }?.let { isci(it) }
            android.util.Log.i("SafeerOsMedia", "podnapisi iz dodatkov samodejno ($jezik, dodatkov ${naslovi.size}): ${if (prvi != null) "najdeni" else "ni"} za ${id.first}/${id.second}")
            if (prvi != null) runOnUiThread {
                if (isFinishing || GlasbaStoritev.trenutna()?.id != kljuc) return@runOnUiThread
                if (prvi.osnova.isNotEmpty()) prefs.edit().putString(K_ZADNJI_PODNAPISI, SkrivnostiPravila.odtis(prvi.osnova)).apply()
                val p = GlasbaStoritev.predvajalnik ?: return@runOnUiThread
                if (OsPravila.podnapisZdajAliObPremoru(p.playWhenReady)) dodajSamodejno(prvi)
                else {
                    podnapisObPremoru = kljuc to prvi
                }
            }
        }
    }

    private fun dodajSamodejno(prvi: Stremio.PodnapisDodatka) {
        val p = GlasbaStoritev.predvajalnik ?: return
        // Iskanje je lahko teklo, ko je uporabnik podnapise izklopil: vklopiJezik bi izklop razveljavil.
        if (!PodnapisiPravila.samodejniDovoljen(Podnapisi.jeIzklopljen(this))) return
        if (GlasbaStoritev.dodajPodnapise(listOf(Podnapisi.izDodatka(this, prvi)))) Podnapisi.vklopiJezik(this, p, prvi.jezik)
    }

    // ------------------------------------------------------------------ besedilo pesmi (naloga 89)

    /** Panel besedila (cez ves zaslon, zatemnjeno ozadje); nastane ob prvem odprtju. */
    private var panelBesedila: FrameLayout? = null
    private var besediloNaslov: TextView? = null
    private var besediloStanje: TextView? = null
    private val besediloVrstice = ArrayList<TextView>()
    private var besediloNavadno: android.widget.ScrollView? = null
    private var besediloNavadnoBesedilo: TextView? = null
    /** Za katero skladbo je besedilo nalozeno in katere so vrstice (prazno = navadno ali ga ni). */
    private var besediloZa = ""
    private var besediloVrst: List<BesedilaPravila.Vrstica> = emptyList()
    private var besediloZadnja = Int.MIN_VALUE
    /** Ali je vir besedil dodan - prebrano ob odprtju zaslona (branje nastavitev ne na vsako osvezitev). */
    private var imaVirBesedil = false

    private fun besediloOdprto() = panelBesedila?.visibility == View.VISIBLE

    /**
     * Gumb za besedilo pri vsaki pesmi ([BesedilaPravila.smiselno]). Naloga 90a: tudi brez vira LRCLIB - prej gumba sploh ni bilo
     * in uporabnik ni vedel, zakaj; brez vira panel pove, kako ga dodati, zahteva pa ne gre nikamor ([Besedila.poisci]).
     */
    private fun besediloMogoce(sk: Jamendo.Skladba): Boolean = BesedilaPravila.smiselno(
        radio = sk.radio,
        vZivo = sk.id.startsWith("tv:") || Stremio.jeVZivo(sk) || IptvSeznami.jeKanal(sk),
        filmAliSerija = sk.mediaType == "movie" || sk.mediaType == "tvseries" || (Stremio.jeEnota(sk) && Stremio.razredEnote(sk) in setOf(Stremio.FILM, Stremio.SERIJA)))

    private fun preklopiBesedilo() { if (besediloOdprto()) skrijBesedilo() else pokaziBesedilo() }

    private fun skrijBesedilo() {
        panelBesedila?.visibility = View.GONE
        glavna.removeCallbacks(osveziBesedilo)
        gumbVec?.requestFocus()
    }

    private fun pokaziBesedilo() {
        val sk = GlasbaStoritev.trenutna() ?: return
        val panel = panelBesedila ?: ustvariPanelBesedila() ?: return
        panel.visibility = View.VISIBLE
        panel.requestFocus()
        if (besediloZa != sk.id) naloziBesedilo(sk) else glavna.post(osveziBesedilo)
    }

    private fun ustvariPanelBesedila(): FrameLayout? {
        val koren = prekritje.parent as? FrameLayout ?: return null
        val velika = if (dotik) 22f else 34f
        val mala = if (dotik) 16f else 22f
        val panel = FrameLayout(this).apply {
            setBackgroundColor(0xE6000000.toInt()); visibility = View.GONE; isClickable = true; isFocusable = true
            setOnClickListener { skrijBesedilo() }
        }
        val stolpec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        besediloNaslov = besedilo(mala, osBarva(R.color.os_umirjeno)).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(18)) }
        stolpec.addView(besediloNaslov, LinearLayout.LayoutParams(-1, -2))
        besediloStanje = besedilo(mala, osBarva(R.color.os_umirjeno)).apply { gravity = Gravity.CENTER }
        stolpec.addView(besediloStanje, LinearLayout.LayoutParams(-1, -2))
        // Sedem vrstic: tri pred, vrstica, ki se poje (velika, svetla, na sredini), tri za njo.
        besediloVrstice.clear()
        for (i in 0 until 7) {
            val t = besedilo(if (i == 3) velika else mala, if (i == 3) osBarva(R.color.os_besedilo) else 0x99F0F4F3.toInt(), krepko = i == 3)
                .apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(6)) }
            besediloVrstice += t
            stolpec.addView(t, LinearLayout.LayoutParams(-1, -2))
        }
        panel.addView(stolpec, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = dp(48); rightMargin = dp(48) })
        val navadno = besedilo(mala, osBarva(R.color.os_besedilo)).apply { gravity = Gravity.CENTER; setPadding(dp(48), dp(48), dp(48), dp(48)) }
        besediloNavadnoBesedilo = navadno
        besediloNavadno = android.widget.ScrollView(this).apply { visibility = View.GONE; addView(navadno) }
        panel.addView(besediloNavadno, FrameLayout.LayoutParams(-1, -1))
        koren.addView(panel, FrameLayout.LayoutParams(-1, -1))
        panelBesedila = panel
        return panel
    }

    private fun naloziBesedilo(sk: Jamendo.Skladba) {
        besediloZa = sk.id
        besediloVrst = emptyList(); besediloZadnja = Int.MIN_VALUE
        besediloNaslov?.text = listOf(sk.naslov, sk.izvajalec).filter { it.isNotBlank() }.joinToString(" · ")
        besediloStanje?.text = getString(R.string.os_besedila_iscem); besediloStanje?.visibility = View.VISIBLE
        besediloVrstice.forEach { it.text = "" }
        besediloNavadno?.visibility = View.GONE
        if (!imaVirBesedil) {
            android.util.Log.i("SafeerOsGlasba", "besedilo: \"${sk.naslov.take(40)}\" - vir LRCLIB ni dodan, zahteva ne gre nikamor")
            besediloStanje?.setText(R.string.os_besedila_ni_vira)
            return
        }
        val trajanje = GlasbaStoritev.predvajalnik?.let { polozajInTrajanje(it).second } ?: 0L
        val naslov = sk.naslov; val izvajalec = sk.izvajalec; val id = sk.id
        try { delavec.execute {
            val izid = try { Besedila.poisci(this, naslov, izvajalec, trajanje) } catch (_: Exception) { Besedila.Izid(null, "napaka") }
            runOnUiThread { if (!isFinishing && besediloZa == id) prikaziBesedilo(izid) }
        } } catch (_: java.util.concurrent.RejectedExecutionException) { }
    }

    private fun prikaziBesedilo(izid: Besedila.Izid) {
        val b = izid.besedilo
        android.util.Log.i("SafeerOsGlasba", "besedilo: " + if (b == null) "ni najdeno (${izid.razlog})"
            else "najdeno (sinhronizirano=${b.vrstice.isNotEmpty()}, navadno=${b.navadno.isNotBlank()}, instrumentalno=${b.instrumentalno})")
        when {
            b == null -> besediloStanje?.setText(if (izid.razlog == "napaka") R.string.os_besedila_napaka else R.string.os_besedila_ni)
            b.vrstice.isNotEmpty() -> { besediloStanje?.visibility = View.GONE; besediloVrst = b.vrstice; glavna.post(osveziBesedilo) }
            b.navadno.isNotBlank() -> {
                besediloStanje?.visibility = View.GONE
                besediloVrstice.forEach { it.text = "" }
                besediloNavadnoBesedilo?.text = b.navadno
                besediloNavadno?.visibility = View.VISIBLE
                besediloNavadno?.scrollTo(0, 0)
            }
            b.instrumentalno -> besediloStanje?.setText(R.string.os_besedila_instrumentalno)
            else -> besediloStanje?.setText(R.string.os_besedila_ni)
        }
    }

    /** Vrstica, ki se poje, ostane na sredini; osvezitev na cetrt sekunde, dokler je panel odprt. */
    private val osveziBesedilo = object : Runnable {
        override fun run() {
            if (!besediloOdprto() || isFinishing) return
            val sk = GlasbaStoritev.trenutna()
            // Nova skladba (naslednja v vrsti): besedilo zanjo.
            if (sk != null && sk.id != besediloZa) { naloziBesedilo(sk); return }
            val p = GlasbaStoritev.predvajalnik
            if (p != null && besediloVrst.isNotEmpty()) {
                val i = BesedilaPravila.trenutna(besediloVrst, polozajInTrajanje(p).first)
                if (i != besediloZadnja) {
                    besediloZadnja = i
                    besediloVrstice.forEachIndexed { k, t -> t.text = besediloVrst.getOrNull(i - 3 + k)?.besedilo?.ifBlank { "♪" } ?: "" }
                }
            }
            glavna.postDelayed(this, 250)
        }
    }

    /** Gumb in namig za podnapise samo, kadar jih video ima (ali jih da dodatek uporabnika - naloga 72). */
    private fun posodobiPodnapise() {
        samodejniPodnapisi()
        val ima = PodnapisiPravila.gumbViden(jeVideo(), Podnapisi.imaPodnapise(GlasbaStoritev.predvajalnik), imaDodatekPodnapisov())
        GlasbaStoritev.predvajalnik?.let { p -> android.util.Log.d("SafeerPodnapisi", "Posnetki: " + Podnapisi.posnetki(p).joinToString { (g, i) -> "${g.getTrackFormat(i).sampleMimeType}/${g.getTrackFormat(i).language}/${g.isTrackSelected(i)}" }) }
        gumbPodnapisi?.visibility = if (ima) View.VISIBLE else View.GONE
        // Zunanji pregled 3. 11. 2026: pri toku HLS gumb pove, da podnapisov iz dodatka ni mogoce dodati (prej tiho).
        gumbPodnapisi?.contentDescription = getString(if (GlasbaStoritev.jeHls() && imaDodatekPodnapisov()) R.string.podnapisi_ne_gre else R.string.podnapisi_naslov)
        gumbZvok?.visibility = if (ZvocneSledi.imaIzbiro(GlasbaStoritev.predvajalnik)) View.VISIBLE else View.GONE
        gumbPip?.visibility = if (jeVideo() && pipMogoc()) View.VISIBLE else View.GONE
        gumbZaklep?.visibility = if (jeVideo()) View.VISIBLE else View.GONE
        posodobiPip()
        if (!dotik && ::namig.isInitialized && jeVideo()) {
            val osnova = getString(R.string.os_mediji_namig_predvajanje_video)
            namig.text = if (ima) osnova + " · " + getString(R.string.podnapisi_namig) else osnova
        }
        if (!jeVideo()) podnapisi.pogled.visibility = View.GONE
    }

    private fun posodobiNalaganje() {
        if (!::nalaganje.isInitialized) return
        val da = seNalaga()
        nalaganje.visibility = if (da) View.VISIBLE else View.GONE
        if (da) { prekritje.animate().cancel(); prekritje.alpha = 1f }
        // Lastnik 6. 11. 2026 14:34 (Usenet, The Prestige): pas je ostal ves film - nalaganje ga je pokazalo, po koncu
        // nalaganja pa ga nihce vec ni skril (skrij se je zagnal samo ob tipki). Po koncu nalaganja: skrij cez PAS_SKRIJ_MS.
        if (OsPravila.skrijPoNalaganju(nalagaloPrej, da)) {
            android.util.Log.d("SafeerOsPredvajanje", "nalaganje koncano: pas se skrije cez ${OsPravila.PAS_SKRIJ_MS} ms")
            glavna.removeCallbacks(skrij); glavna.postDelayed(skrij, OsPravila.PAS_SKRIJ_MS)
        }
        nalagaloPrej = da
    }
    private var nalagaloPrej = false

    // ------------------------------------------------------------------ preskok uvoda, povzetka, odjavne (lastnik 13. 11. 2026)

    /** Posnetek, za katerega veljajo [preskokOdseki] (kljuc posnetka); odseki pridejo iz TheIntroDB v ozadju. */
    private var preskokZa: String? = null
    private var preskokOdseki: List<PreskokPravila.Odsek> = emptyList()
    private var preskokTrenutni: PreskokPravila.Odsek? = null
    /** Odseki tega posnetka, ki jih ne ponudimo vec (pretekel cas gumba ali ze preskoceni): odprto okno ali premor
     *  jih ne obudi znova (slepi pregled 13. 11. C7). */
    private val preskokKoncani = mutableSetOf<PreskokPravila.Odsek>()
    /** Preskok v sprotnem toku pomocnika caka na uspeh previjanja (CodeRabbit 13. 11.): koncan je sele po uspehu. */
    private var preskokCaka: PreskokPravila.Odsek? = null
    /** Odsek in posnetek ob spustu OK: odloca spust, ne stanje gumba ob dvigu (C6). */
    private var preskokPritiskOdsek: PreskokPravila.Odsek? = null
    private var preskokPritiskZa: String? = null
    private var gumbPreskoka: TextView? = null
    /** Spust OK je bil, ko je bil gumb viden (zadrzan OK = ustavi, kratek = preskok). */
    private var preskokPritisk = false
    /** Koliko je bil gumb za odsek ze prikazan (ms) in cas zadnjega tika: viden najvec [PreskokPravila.GUMB_VIDEN_MS]. */
    private val preskokPrikazano = mutableMapOf<PreskokPravila.Odsek, Long>()
    private var preskokZadnjiTik = 0L

    private fun skrijPreskok() {
        preskokTrenutni = null
        gumbPreskoka?.let { if (it.visibility != View.GONE) it.visibility = View.GONE }
    }

    /** Vsako sekundo (tik): ob novem posnetku poizvedba (enkrat), nato gumb samo med odsekom in brez drugih oken. */
    private fun preveriPreskok() {
        if (isFinishing || isDestroyed) return
        val p = GlasbaStoritev.predvajalnik
        val sk = GlasbaStoritev.trenutna()
        if (p == null || sk == null) { skrijPreskok(); return }
        val vklop = GlasbaStoritev.preskokOdsekov(this)
        val kljuc = kljucPosnetka(sk) + "|" + vklop
        if (kljuc != preskokZa) {
            preskokZa = kljuc; preskokOdseki = emptyList(); preskokKoncani.clear(); preskokPrikazano.clear(); preskokCaka = null; skrijPreskok()
            val vZivo = GlasbaStoritev.vZivo()
            val naslov = PreskokPravila.poizvedba(vklop, sk.video, vZivo, sk.imdbId, sk.season, sk.episode)
            val ref = java.lang.ref.WeakReference(this)
            if (naslov != null) TheIntroDb.pridobi(naslov) { odseki ->
                val a = ref.get() ?: return@pridobi
                a.runOnUiThread {
                    if (a.preskokZa == kljuc && !a.isDestroyed) {
                        a.preskokOdseki = odseki
                        android.util.Log.i("SafeerOsMedia", "preskok: ${odseki.size} odsekov (${odseki.joinToString { it.vrsta.name }})")
                    }
                }
            }
        }
        val drugoOdprto = zaklenjeno || isInPictureInPictureMode || karticaOdprta() || mrezaOdprta() ||
            (!dotik && predlogiOdprti()) || pripravljamNaslov != null || p.playerError != null || !GlasbaStoritev.igra() ||
            (!GlasbaStoritev.naZvocniku() && p.playbackState == androidx.media3.common.Player.STATE_BUFFERING)
        // Posnetek, ki ga ni mogoce previjati (razen sprotnega toka in zvocnika), gumba ne dobi (N7).
        val previjljiv = p.isCurrentMediaItemSeekable || SprotnaPomoc.tokZa(sk) != null || GlasbaStoritev.naZvocniku()
        val (polozaj, trajanje) = polozajInTrajanje(p)
        val o = if (drugoOdprto || !previjljiv || preskokOdseki.isEmpty()) null else PreskokPravila.aktiven(preskokOdseki, polozaj, trajanje, preskokKoncani)
        val zdaj = android.os.SystemClock.uptimeMillis()
        val pretekel = if (preskokZadnjiTik == 0L) 0L else (zdaj - preskokZadnjiTik).coerceIn(0L, 1_500L)
        preskokZadnjiTik = zdaj
        if (o == null || o in preskokKoncani) { skrijPreskok(); return }
        // Gumb je viden skupaj najvec GUMB_VIDEN_MS na odsek: steje samo cas, ko je bil res prikazan (premor, okno ali
        // medpomnjenje ga ne podaljsajo do neskoncnosti in ga ne obnovijo - drugi slepi pregled 13. 11.).
        val prikazano = (preskokPrikazano[o] ?: 0L) + (if (preskokTrenutni == o) pretekel else 0L)
        preskokPrikazano[o] = prikazano
        if (!PreskokPravila.gumbViden(0L, prikazano)) { preskokKoncani += o; skrijPreskok(); return }
        val g = gumbPreskoka ?: ustvariGumbPreskoka() ?: return
        preskokTrenutni = o
        val napis = getString(when (o.vrsta) {
            PreskokPravila.Vrsta.UVOD -> R.string.os_preskoci_uvod
            PreskokPravila.Vrsta.POVZETEK -> R.string.os_preskoci_povzetek
            PreskokPravila.Vrsta.ODJAVNA -> R.string.os_preskoci_odjavno
            PreskokPravila.Vrsta.NAPOVED -> R.string.os_preskoci_napoved
        })
        // Na TV napis pove tipko (»OK: Preskoci uvod«); na dotik je navaden gumb.
        g.text = if (dotik) napis else getString(R.string.os_preskok_tipka_ok, napis)
        postaviGumbPreskoka()
        if (g.visibility != View.VISIBLE) {
            g.visibility = View.VISIBLE
            android.util.Log.i("SafeerOsMedia", "preskok: gumb ${o.vrsta.name} ($polozaj ms)")
        }
    }

    /** Fokus je na kontroli v vidnem pasu (podnapisi, zaklep ...): OK je njen, ne preskok (drugi slepi pregled 13. 11.). */
    private fun fokusVPasu(): Boolean {
        if (prekritje.visibility != View.VISIBLE || prekritje.alpha < 0.05f) return false
        var v: View? = currentFocus
        while (v != null) {
            if (v === prekritje) return true
            v = v.parent as? View
        }
        return false
    }

    private fun ustvariGumbPreskoka(): TextView? {
        val koren = korenPogled ?: return null
        val g = gumbKartice(R.string.os_preskoci_uvod) { preskoci() }.apply { visibility = View.GONE }
        // Na TV se gumb ne fokusira (OK ga pritisne prek dispatchKeyEvent): fokus ostane, kjer je bil, previjanje dela naprej.
        if (!dotik) {
            g.isFocusable = false
            // Lastnik 14. 11. 2026 (gumba ni nasel): na TV je bil v barvah nefokusiranega gumba (temen na temni sliki, 16 sp).
            // Zdaj v barvah poudarka kot fokusiran gumb (kontrast iz os_colors / tokens) in vecji; napis pove tipko (OK).
            (g.background as? GradientDrawable)?.let { it.setColor(osBarva(R.color.os_mint)); it.setStroke(dp(1), osBarva(R.color.os_mint)) }
            g.setTextColor(osBarva(R.color.os_ozadje))
            g.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            g.setOnFocusChangeListener(null)
        }
        // Desno spodaj nad pasom z imenom in casom - in nad podnapisi, ce so vidni (PreskokPravila.odmikGumba).
        koren.addView(g, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { bottomMargin = dp(132); rightMargin = dp(48) })
        gumbPreskoka = g
        // Slepi pregled 14. 11. 2026 (N5): ne med postavitvijo (requestLayout v onLayoutChange) - po njej; skrite podnapise
        // (GONE, listener se ne sprozi) ujame tik preskoka ([postaviGumbPreskoka] ob vsakem tiku z vidnim gumbom).
        podnapisi.pogled.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> glavna.post { postaviGumbPreskoka() } }
        return g
    }

    /** Gumb za preskok nad vidnimi podnapisi (nov napis spremeni velikost pogleda podnapisov). */
    private fun postaviGumbPreskoka() {
        val g = gumbPreskoka ?: return
        val koren = korenPogled ?: return
        val p = podnapisi.pogled
        val vrh = if (p.visibility == View.VISIBLE && p.height > 0 && koren.height > 0 && p.parent === koren) koren.height - p.top else null
        val odmik = PreskokPravila.odmikGumba(dp(132), vrh, dp(12))
        (g.layoutParams as? FrameLayout.LayoutParams)?.let { lp -> if (lp.bottomMargin != odmik) { lp.bottomMargin = odmik; g.layoutParams = lp } }
    }

    /** Uptime preskoka (za meritev casa do prve slike na novem mestu); 0 = ni preskoka v teku. */
    private var preskokOdMs = 0L

    private fun preskoci(odsek: PreskokPravila.Odsek? = preskokTrenutni, za: String? = preskokZa) {
        val o = odsek ?: return
        val p = GlasbaStoritev.predvajalnik ?: return
        val sk = GlasbaStoritev.trenutna() ?: return
        // Posnetek se je zamenjal med tikoma ali med spustom in dvigom OK: odsek starega posnetka ne velja (CodeRabbit).
        if (za == null || za != preskokZa || !za.startsWith(kljucPosnetka(sk) + "|")) { skrijPreskok(); return }
        val (_, trajanje) = polozajInTrajanje(p)
        val cilj = PreskokPravila.cilj(o, trajanje) ?: return
        val sprotno = !GlasbaStoritev.naZvocniku() && SprotnaPomoc.tokZa(sk) != null
        if (skociNa(cilj)) {
            preskokOdMs = android.os.SystemClock.uptimeMillis()
            android.util.Log.i("SafeerOsMedia", "preskok: ${o.vrsta.name} -> $cilj ms${if (sprotno) " (caka pomocnika)" else ""}")
            // Sprotni tok: previjanje pomocnika se lahko ne posreci - odsek je koncan sele ob uspehu (previjZdaj).
            if (sprotno) preskokCaka = o else preskokKoncani += o
            skrijPreskok()
        }
    }

    // ------------------------------------------------------------------ ujemanje osvezevanja zaslona (lastnik 13. 11. 2026)

    /** Posnetek in hitrost slik, za katero je nacin ze izbran (da preklopa ne ponavljamo vsako sekundo). */
    private var osvezevanjeZa: String? = null

    /** Samo TV (na dotik nacinov zaslona ne menjamo): nacin zaslona z isto locljivostjo in frekvenco, ki ustreza filmu. */
    // videoFormat.frameRate je v Media3 @UnstableApi; samo branje frekvence filma.
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun prilagodiOsvezevanje() {
        if (dotik || isFinishing || isDestroyed || isInPictureInPictureMode) return
        val p = GlasbaStoritev.predvajalnik ?: return
        val sk = GlasbaStoritev.trenutna() ?: return
        // Zvok ali stikalo izklopljeno: zaslon nazaj na svoj nacin (neodvisni pregled N3).
        if (!sk.video || !GlasbaStoritev.ujemanjeOsvezevanja(this)) { povrniOsvezevanje(); return }
        // Odlocitev enkrat na posnetek (slepi pregled 13. 11. C1, C2): menjava kakovosti (ABR) ali trenutno neznana hitrost
        // (nov vir, previjanje sprotnega toka) ne preklaplja zaslona sem in tja - vsak preklop je crn zaslon.
        val kljuc = kljucPosnetka(sk)
        if (kljuc == osvezevanjeZa) return
        // Hitrost iz izbranih sledi TRENUTNEGA posnetka: Tracks se ob menjavi posnetka izpraznijo, videoFormat pa lahko se
        // nosi prejsnji posnetek (drugi slepi pregled 13. 11.). Neznana hitrost: zaslon nazaj na svoj nacin (prejsnji film
        // ne sme ostati v 24 Hz), odlocitev za ta posnetek pocaka na znano hitrost.
        val fps = hitrostIzSledi(p)
        if (fps == null) { povrniNacinZaslona(); return }
        osvezevanjeZa = kljuc
        @Suppress("DEPRECATION")
        val zaslon = (if (android.os.Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay) ?: return
        val t = zaslon.mode
        val zdaj = OsvezevanjePravila.Nacin(t.modeId, t.physicalWidth, t.physicalHeight, t.refreshRate)
        val nacini = zaslon.supportedModes.map { OsvezevanjePravila.Nacin(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }
        // Izvirni nacin za proces: ob hitri vrnitvi zaslon se tece v nasem 24 Hz (to ni izvirni nacin, C3). Osvezimo ga,
        // kadar zaslon ni v nacinu, ki smo ga izbrali mi (sprememba v nastavitvah, drug TV), in zavrzemo, ce ga ni vec.
        if (window.attributes.preferredDisplayModeId == 0 && zdaj.id != IzvirniZaslon.nasIzbran) IzvirniZaslon.nacin = zdaj
        if (IzvirniZaslon.nacin?.let { i -> nacini.none { it.id == i.id } } == true) IzvirniZaslon.nacin = zdaj
        val izvirni = IzvirniZaslon.nacin ?: zdaj
        val izbran = OsvezevanjePravila.izberi(nacini, izvirni, fps)
        android.util.Log.i("SafeerOsMedia", "osvezevanje: film $fps fps, izvirni ${izvirni.hz} Hz, zdaj ${zdaj.hz} Hz -> ${izbran?.hz ?: "izvirni"}")
        val lp = window.attributes
        val zelen = izbran?.id ?: 0
        if (lp.preferredDisplayModeId != zelen) {
            lp.preferredDisplayModeId = zelen
            window.attributes = lp
            if (izbran != null) IzvirniZaslon.nasIzbran = izbran.id
        }
    }

    /** Najvisja veljavna hitrost izbranih video sledi trenutnega posnetka (ABR: vse stopnice so izbrane) ali null. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun hitrostIzSledi(p: androidx.media3.common.Player): Float? =
        p.currentTracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO && it.isSelected }
            .flatMap { g -> (0 until g.length).filter { g.isTrackSelected(it) }.map { g.getTrackFormat(it).frameRate } }
            .filter { OsvezevanjePravila.veljavnaHitrost(it) }
            .maxOrNull()

    private fun povrniNacinZaslona() {
        if (window.attributes.preferredDisplayModeId != 0) {
            val lp = window.attributes
            lp.preferredDisplayModeId = 0
            window.attributes = lp
        }
    }

    /** Ob odhodu iz predvajalnika (in ko stikalo ni vklopljeno) zaslon dobi nazaj svoj nacin. */
    private fun povrniOsvezevanje() {
        osvezevanjeZa = null
        povrniNacinZaslona()
    }

    // ------------------------------------------------------------------ ime posnetka in naslednja epizoda (lastnik 5. 11. 2026)

    /** Od kdaj se kaze ime (uptime; -1 = ne kaze) in za kateri posnetek se je ze pokazalo ob prvi sliki. */
    private var imeOd = -1L
    private var imeZa: String? = null
    private val skrijIme = Runnable { posodobiIme() }

    private fun kljucPosnetka(sk: Jamendo.Skladba) = sk.id + "|" + sk.season + "|" + sk.episode

    /** Vrstica z imenom (naslov) se skrije sama; vrstica pod njo ostane, ker kaze tudi stanje (nalagam, napaka, pomocnik). */
    private fun posodobiIme() {
        if (!::naslov.isInitialized) return
        val zdaj = android.os.SystemClock.uptimeMillis()
        val vednoVidno = !prvaSlika || pripravljamNaslov != null || GlasbaStoritev.predvajalnik?.playerError != null
        val vidno = OsPravila.imeVidno(jeVideo(), vednoVidno, videoTece(), imeOd, zdaj)
        val v = if (vidno) View.VISIBLE else View.GONE
        if (naslov.visibility != v) naslov.visibility = v
        glavna.removeCallbacks(skrijIme)
        val ostane = OsPravila.preostaloImena(imeOd, zdaj)
        if (vidno && ostane > 0L) glavna.postDelayed(skrijIme, ostane)
    }

    /** Prva slika NOVEGA posnetka (film, epizoda, Nadaljuj, samodejna naslednja): ime za 3 s. */
    private fun zacetekImena() {
        val k = GlasbaStoritev.trenutna()?.let { kljucPosnetka(it) }
        if (!OsPravila.imeObPrviSliki(k, imeZa)) return
        imeZa = k
        imeOd = android.os.SystemClock.uptimeMillis()
        if (!zaklenjeno && !isInPictureInPictureMode) zbudi() else posodobiIme()
    }

    /** Stanje za epizodo [naslednjaZa] (kljuc posnetka); ob drugem posnetku se ponastavi. */
    private var naslednjaZa: String? = null
    private var naslednjaEp: Stremio.Epizoda? = null
    /** Naslednja epizoda s potrjenim tokom (GlasbaActivity.pripraviNaslednjoEpizodo); brez nje kartice ni. */
    private var naslednjaPrip: GlasbaActivity.NaslednjaPripravljena? = null
    private var naslednjaIscem = false
    /** Priprave za to epizodo ne bo vec (izid brez ponovitve ali ni Medijskega centra). */
    private var naslednjaNi = false
    /** Lastnik 14. 11. 2026: poskusi priprave za to epizodo (najvec [NaslednjaEpizodaPravila.NAJVEC_POSKUSOV]), cas zadnjega
     *  neuspeha (uptime) in zeton poskusa - izid poskusa, ki je presegel rok, ne velja vec. */
    private var naslednjaPoskusov = 0
    private var naslednjaNeuspehMs = 0L
    /** Uptime zacetka poskusa, ki tece (rok cakanja po koncu, [NaslednjaEpizodaPravila.cakajPoKoncuMs]), in razlog zadnjega neuspeha. */
    private var naslednjaPoskusOdMs = 0L
    private var naslednjaRazlog = NaslednjaEpizodaPravila.Razlog.NAPAKA
    private var naslednjaZeton = 0
    private var rokPoskusa: Runnable? = null
    private var konecEpizode = false
    /** Epizoda, ki se predvaja (posnetek, sezona, epizoda), in njeno trajanje: za Nazaj po koncu, ko je storitev ze ustavljena. */
    private var epizodaTu: Triple<Jamendo.Skladba, Int, Int>? = null
    private var trajanjeTu = 0L
    private var karticaPreklicana = false
    private var karticaVrsta = NaslednjaEpizodaPravila.NIC
    private var odstetoMs = 0L
    /** Odprtje vprasanja »Se gledas?« ali zadnja tipka/dotik med njim (uptime; E1, pregled 6. 11. 2026). */
    private var vprasanjeOdMs = 0L
    private var korenPogled: FrameLayout? = null
    private var kartica: LinearLayout? = null
    private var karticaNaslov: TextView? = null
    private var karticaBesedilo: TextView? = null
    private var gumbZdaj: TextView? = null
    /** Po koncu epizode zaslon na seznam epizod caka najvec [NaslednjaEpizodaPravila.CAKAJ_SEZNAM_MS], nato se zapre kot prej. */
    private val naslednjaRok = Runnable {
        if (naslednjaIscem && konecEpizode && GlasbaStoritev.predvajalnik == null) { naslednjaIscem = false; naslednjaNi = true; finish() }
    }

    private fun karticaOdprta() = kartica?.visibility == View.VISIBLE

    /** Rok cakanja po koncu epizode znova: dokler poskus, ki tece, ne doseze roka (slepi pregled 14. 11. 2026, V1). */
    private fun cakajPoKoncu() {
        glavna.removeCallbacks(naslednjaRok)
        glavna.postDelayed(naslednjaRok, NaslednjaEpizodaPravila.cakajPoKoncuMs(android.os.SystemClock.uptimeMillis(),
            if (naslednjaIscem) naslednjaPoskusOdMs else null))
    }

    /** Storitev je po koncu epizode ustavljena, zaslon pa caka na seznam epizod ali na izbiro na kartici. */
    private fun naslednjaDrzi(): Boolean = konecEpizode && !karticaPreklicana && (naslednjaIscem || karticaOdprta())

    private fun ponastaviNaslednjo(kljuc: String) {
        naslednjaZa = kljuc; naslednjaEp = null; naslednjaPrip = null; naslednjaIscem = false; naslednjaNi = false
        naslednjaPoskusov = 0; naslednjaNeuspehMs = 0L; naslednjaZeton++
        epizodaTu = null; trajanjeTu = 0L
        rokPoskusa?.let { glavna.removeCallbacks(it) }; rokPoskusa = null
        konecEpizode = false; karticaPreklicana = false; karticaVrsta = NaslednjaEpizodaPravila.NIC; odstetoMs = 0L
        glavna.removeCallbacks(naslednjaRok)
        kartica?.visibility = View.GONE
    }

    /** Vsako sekundo (tik) in ob koncu posnetka: poisci naslednjo epizodo, pokazi kartico, odstevaj. */
    private fun preveriNaslednjo(odstej: Boolean) {
        if (isFinishing || isDestroyed) return
        val odprtaPrej = karticaOdprta()
        val p = GlasbaStoritev.predvajalnik
        val sk = GlasbaStoritev.trenutna()
        if (p != null && sk != null) {
            val kljuc = kljucPosnetka(sk)
            if (kljuc != naslednjaZa) ponastaviNaslednjo(kljuc)
            if (pripravljamNaslov != null) return
            val ep = SerijePravila.epizodaZaNadaljevanje(Stremio.razstavi(sk)?.second, sk.season, sk.episode, sk.naslov)
            val vZivo = p.isCurrentMediaItemLive && SprotnaPomoc.tokZa(sk) == null || Stremio.jeVZivo(sk)
            if (ep == null || !NaslednjaEpizodaPravila.jeEpizoda(sk.video, vZivo, ep.second) || PreizkusPravila.jePreizkus(sk.id)) return
            val (polozaj, trajanje) = polozajInTrajanje(p)
            if (epizodaTu?.first !== sk) epizodaTu = Triple(sk, ep.first, ep.second)
            if (trajanje > 0) trajanjeTu = trajanje
            // Prekinjen tok pomocnika ali previjanje ni konec epizode: naslednja se ne sme zaceti sama.
            val koncano = p.playbackState == Player.STATE_ENDED && SprotnaPomoc.tokZa(sk)?.let {
                SprotnaPomocPravila.posnetekKoncan(SprotnaPomoc.previja, polozaj, trajanje, SprotnaPomoc.pretvorjen == it.id) } != false
            if (koncano && !konecEpizode) {
                konecEpizode = true
                // CodeRabbit 8. 11.: rok ponujene epizode tece od konca epizode, ne od odprtja kartice med predvajanjem.
                // 14. 11. 2026: enako vprasanje »Se gledas?« - kartica je zdaj vidna ze zadnjih 60 s ali od zacetka odjavne.
                if (karticaOdprta() && NaslednjaEpizodaPravila.rokBrezOdziva(karticaVrsta, true)) vprasanjeOdMs = android.os.SystemClock.uptimeMillis()
                cakajPoKoncu()
            }
            // Lastnik 14. 11. 2026: priprava 5 min pred koncem ali pri 90 %; po neuspehu en ponovni poskus cez minuto (ali ob koncu).
            // Slepi pregled 14. 11. 2026 (N2): izid, starejsi od 15 min (dolga pavza pred koncem), se poisce znova.
            naslednjaPrip?.let { n ->
                if (!karticaOdprta() && !NaslednjaEpizodaPravila.izidSvez(n.pripravljenoMs, android.os.SystemClock.elapsedRealtime())) {
                    android.util.Log.i("SafeerOsMedia", "naslednja epizoda: pripravljen izid je zastarel - iscem znova")
                    naslednjaPrip = null; naslednjaEp = null; naslednjaPoskusov = 0; naslednjaNi = false
                }
            }
            val vOknu = NaslednjaEpizodaPravila.iskati(trajanje, polozaj)
            val zacni = if (naslednjaPoskusov == 0) koncano || vOknu
                else NaslednjaEpizodaPravila.zdajPonoviti(naslednjaNeuspehMs, android.os.SystemClock.uptimeMillis(), koncano, vOknu, naslednjaRazlog)
            if (!naslednjaIscem && naslednjaEp == null && !naslednjaNi && zacni) isciNaslednjo(sk, ep.first, ep.second, kljuc)
            // Kartica ob zacetku odjavne spice, ce ga TheIntroDB pozna za ta posnetek (odseki so samo v pomnilniku).
            val odjavna = if (preskokZa?.startsWith("$kljuc|") == true) NaslednjaEpizodaPravila.odjavnaOd(preskokOdseki, trajanje) else null
            val zdajPokazi = NaslednjaEpizodaPravila.pokazi(trajanje, polozaj, koncano, odjavna)
            // Uporabnik je previl nazaj (dotik, drsnik): kartica gre stran, odstevanje znova, ko pride spet do konca.
            if (karticaOdprta() && !zdajPokazi) { kartica?.visibility = View.GONE; karticaVrsta = NaslednjaEpizodaPravila.NIC; odstetoMs = 0L }
            if (naslednjaEp != null && !karticaPreklicana && !karticaOdprta() && zdajPokazi) pokaziKartico()
        } else if (konecEpizode && naslednjaEp != null && !karticaPreklicana && !karticaOdprta()) pokaziKartico()
        if (NaslednjaEpizodaPravila.odstejZdaj(odstej, odprtaPrej, karticaOdprta())) odstevaj(p)
        // CodeRabbit 8. 11.: tudi ponujena epizoda (samodejno izklopljeno) po koncu brez odziva ne drzi zaslona prizganega.
        if (odstej && karticaOdprta() && NaslednjaEpizodaPravila.rokBrezOdziva(karticaVrsta, konecEpizode) &&
            NaslednjaEpizodaPravila.vprasanjeBrezOdziva(vprasanjeOdMs, android.os.SystemClock.uptimeMillis())) vprasanjeBrezOdziva()
    }

    /**
     * Pregled 6. 11. 2026 (E1): »Se gledas?« brez odziva - zaslon se sme ugasniti (brez KEEP_SCREEN_ON), kartica gre stran,
     * zaslon predvajanja se zapre kot ob koncu epizode (onStop ustavi video na mestu in zapise napredek).
     */
    private fun vprasanjeBrezOdziva() {
        android.util.Log.i("SafeerOsMedia", "naslednja epizoda: brez odziva ${NaslednjaEpizodaPravila.VPRASANJE_ROK_MS / 1000} s - zapiram")
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        karticaPreklicana = true; karticaVrsta = NaslednjaEpizodaPravila.NIC
        kartica?.visibility = View.GONE
        glavna.removeCallbacks(naslednjaRok)
        finish()
    }

    /** Tipka ali dotik med vprasanjem »Se gledas?«: rok brez odziva znova. */
    private fun odzivNaVprasanje() {
        if (karticaOdprta() && (karticaVrsta == NaslednjaEpizodaPravila.VPRASAJ || karticaVrsta == NaslednjaEpizodaPravila.PONUDI))
            vprasanjeOdMs = android.os.SystemClock.uptimeMillis()
    }

    /**
     * Lastnik 14. 11. 2026: Nazaj pri koncu epizode (>= 90 % ali po zacetku znane odjavne spice,
     * [NaslednjaEpizodaPravila.odgledanaObNazaj]) pomeni, da jo je uporabnik koncal: steje kot odgledana, Medijski center pa ob
     * vrnitvi odpre okno serije s fokusom na naslednji epizodi ([GlasbaActivity.poNazaj]). Samodejnega zagona ni (Nazaj
     * pomeni »ven«); odprta kartica naslednje epizode ima svoj Nazaj (preklic kartice). Vrnitev v mapo Datotek
     * ([vMedijskiCenter] = false) epizodo samo oznaci.
     */
    private fun nazajPriKoncuEpizode(vMedijskiCenter: Boolean) {
        if (pripravljamNaslov != null) return
        val p = GlasbaStoritev.predvajalnik
        if (p == null) {
            // Slepi pregled 14. 11. 2026 (N1): po koncu epizode je storitev ustavljena (napredek je ze zapisan do konca) -
            // okno serije s fokusom na naslednji tudi, ce kartice ni (priprava se tece ali je bila preklicana z gumbom).
            val tu = epizodaTu
            if (konecEpizode && vMedijskiCenter && tu != null) {
                val t = trajanjeTu.coerceAtLeast(1L)
                GlasbaActivity.poNazaj = GlasbaActivity.PoNazaj(tu.first, tu.second, tu.third, t, t, android.os.SystemClock.uptimeMillis())
            }
            return
        }
        val sk = GlasbaStoritev.trenutna() ?: return
        val ep = SerijePravila.epizodaZaNadaljevanje(Stremio.razstavi(sk)?.second, sk.season, sk.episode, sk.naslov) ?: return
        val vZivo = p.isCurrentMediaItemLive && SprotnaPomoc.tokZa(sk) == null || Stremio.jeVZivo(sk)
        if (!NaslednjaEpizodaPravila.jeEpizoda(sk.video, vZivo, ep.second) || PreizkusPravila.jePreizkus(sk.id)) return
        val (polozaj, trajanje) = polozajInTrajanje(p)
        val kljuc = kljucPosnetka(sk)
        val odjavna = if (preskokZa?.startsWith("$kljuc|") == true) NaslednjaEpizodaPravila.odjavnaOd(preskokOdseki, trajanje) else null
        if (!NaslednjaEpizodaPravila.odgledanaObNazaj(trajanje, polozaj, odjavna)) return
        oznaciOdgledano()
        if (vMedijskiCenter) GlasbaActivity.poNazaj = GlasbaActivity.PoNazaj(sk, ep.first, ep.second, polozaj, trajanje, android.os.SystemClock.uptimeMillis())
    }

    private fun isciNaslednjo(sk: Jamendo.Skladba, sezona: Int, epizoda: Int, kljuc: String) {
        val g = GlasbaActivity.instanca?.get()
        if (g == null || g.isFinishing || g.isDestroyed) {
            // Prej tiho (brez zapisa): ce Medijskega centra ni, priprava ne more teci - zdaj je razlog v dnevniku.
            neuspehNaslednje(sk, sezona, epizoda, kljuc, NaslednjaEpizodaPravila.Razlog.NI_MEDIJSKEGA_CENTRA)
            return
        }
        naslednjaIscem = true
        naslednjaPoskusov++
        naslednjaPoskusOdMs = android.os.SystemClock.uptimeMillis()
        val zeton = ++naslednjaZeton
        android.util.Log.i("SafeerOsMedia", "naslednja epizoda: poskus $naslednjaPoskusov za S${sezona}E$epizoda")
        // Rok poskusa tudi na tej strani: poskus, ki caka v vrsti Medijskega centra ali obvisi, ne zapre ponovitve.
        rokPoskusa?.let { glavna.removeCallbacks(it) }
        val rok = Runnable {
            if (!isFinishing && !isDestroyed && naslednjaZa == kljuc && naslednjaZeton == zeton && naslednjaIscem)
                neuspehNaslednje(sk, sezona, epizoda, kljuc, NaslednjaEpizodaPravila.Razlog.ROK)
        }
        rokPoskusa = rok
        glavna.postDelayed(rok, NaslednjaEpizodaPravila.ROK_POSKUSA_MS)
        g.pripraviNaslednjoEpizodo(sk, sezona, epizoda) { n, razlog ->
            if (isFinishing || isDestroyed || naslednjaZa != kljuc || naslednjaZeton != zeton) return@pripraviNaslednjoEpizodo
            glavna.removeCallbacks(rok)
            naslednjaIscem = false
            glavna.removeCallbacks(naslednjaRok)
            // Brez naslednje epizode ali brez potrjenega toka: en ponovni poskus, nato kartice ni (brez »ni na voljo«).
            if (n == null) { neuspehNaslednje(sk, sezona, epizoda, kljuc, razlog); return@pripraviNaslednjoEpizodo }
            naslednjaPrip = n
            naslednjaEp = n.epizoda
            preveriNaslednjo(odstej = false)
        }
    }

    /**
     * Poskus priprave brez izida: po [NaslednjaEpizodaPravila.ponoviti] se en poskus cez minuto (tik v [preveriNaslednjo])
     * ali takoj, ce je epizoda ze koncana (storitev je ustavljena, tika s predvajalnikom ni); sicer kartice ni.
     */
    private fun neuspehNaslednje(sk: Jamendo.Skladba, sezona: Int, epizoda: Int, kljuc: String, razlog: NaslednjaEpizodaPravila.Razlog) {
        naslednjaIscem = false
        naslednjaZeton++                       // pozen izid tega poskusa ne velja
        rokPoskusa?.let { glavna.removeCallbacks(it) }; rokPoskusa = null
        naslednjaNeuspehMs = android.os.SystemClock.uptimeMillis()
        naslednjaRazlog = razlog
        // Po koncu epizode (storitev ustavljena) kvote indeksatorja ne ponavljamo takoj (N4): zaslon bi cakal na nov neuspeh.
        val obKoncu = konecEpizode && GlasbaStoritev.predvajalnik == null
        val znova = NaslednjaEpizodaPravila.ponoviti(razlog, naslednjaPoskusov) && (!obKoncu || NaslednjaEpizodaPravila.ponovitiObKoncu(razlog))
        android.util.Log.i("SafeerOsMedia", "naslednja epizoda: za S${sezona}E$epizoda ni potrjenega toka ($razlog, poskus $naslednjaPoskusov) - " +
            if (znova) "ponovim" else "brez kartice")
        if (!znova) {
            naslednjaNi = true
            if (konecEpizode && GlasbaStoritev.predvajalnik == null) finish()
        } else if (konecEpizode && GlasbaStoritev.predvajalnik == null) {
            isciNaslednjo(sk, sezona, epizoda, kljuc)
            if (naslednjaIscem) cakajPoKoncu()
            else if (GlasbaStoritev.predvajalnik == null) finish()
        }
    }

    private fun odstevaj(p: Player?) {
        if (karticaVrsta != NaslednjaEpizodaPravila.ODSTEVAJ) return
        // Pavza med odstevanjem ga ustavi: uporabnik bere ali je odsel po pijaco.
        val pavza = p != null && !p.playWhenReady && p.playbackState != Player.STATE_ENDED
        odstetoMs = NaslednjaEpizodaPravila.odsteto(odstetoMs, 1_000L, pavza)
        // Lastnik 14. 11. 2026: samodejni zacetek sele ob naravnem koncu epizode (kartica je vidna ze prej).
        if (NaslednjaEpizodaPravila.zacniZdaj(odstetoMs, preostaloPredvajanja(p), konecEpizode, pavza)) zacniNaslednjo(samodejno = true) else osveziKartico()
    }

    /** Preostanek predvajanja za kartico (0 = konec); brez znanega trajanja toliko, da se sama ne zacne pred koncem. */
    private fun preostaloPredvajanja(p: Player?): Long {
        if (p == null || konecEpizode) return 0L
        val (polozaj, trajanje) = polozajInTrajanje(p)
        return if (trajanje > 0) (trajanje - polozaj).coerceAtLeast(0L) else NaslednjaEpizodaPravila.ODSTEVANJE_MS
    }

    private fun pokaziKartico() {
        if (naslednjaEp == null || zaklenjeno || isInPictureInPictureMode) return
        val vrsta = NaslednjaEpizodaPravila.vrsta(zaporednihSamodejno, tokPotrjen = naslednjaPrip != null,
            samodejno = GlasbaStoritev.samodejnoEpizoda(this))
        if (vrsta == NaslednjaEpizodaPravila.NIC) return
        val k = kartica ?: ustvariKartico() ?: return
        karticaVrsta = vrsta
        odstetoMs = 0L
        vprasanjeOdMs = android.os.SystemClock.uptimeMillis()
        k.visibility = View.VISIBLE
        osveziKartico()
        gumbZdaj?.requestFocus()
        android.util.Log.i("SafeerOsMedia", "naslednja epizoda: kartica (vrsta $karticaVrsta, zapored $zaporednihSamodejno)")
    }

    private fun gumbKartice(besedilo: Int, klik: () -> Unit) = TextView(this).apply {
        id = View.generateViewId()
        text = getString(besedilo)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        isFocusable = true; isClickable = true
        setPadding(dp(20), dp(10), dp(20), dp(10))
        val ozadje = GradientDrawable().apply { cornerRadius = dp(22).toFloat() }
        background = ozadje
        // Fokus: polna barva poudarka in temno besedilo (kontrast); brez animacije (zmanjsano gibanje velja samo od sebe).
        val barve = { f: Boolean ->
            ozadje.setColor(osBarva(if (f) R.color.os_mint else R.color.os_kartica))
            ozadje.setStroke(dp(1), osBarva(if (f) R.color.os_mint else R.color.os_kartica_obroba))
            setTextColor(osBarva(if (f) R.color.os_ozadje else R.color.os_besedilo))
        }
        barve(false)
        setOnFocusChangeListener { _, f -> barve(f) }
        setOnClickListener { klik() }
    }

    private fun ustvariKartico(): LinearLayout? {
        val koren = korenPogled ?: return null
        val k = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(osBarva(R.color.os_kartica_dvignjena)); setStroke(dp(1), osBarva(R.color.os_kartica_obroba))
            }
            isClickable = true      // dotik na prazen del kartice ne gre videu pod njo
            visibility = View.GONE
        }
        val nas = besedilo(18f, osBarva(R.color.os_besedilo), true).apply { maxWidth = dp(460) }
        val bes = besedilo(15f, osBarva(R.color.os_umirjeno)).apply { maxWidth = dp(460) }
        k.addView(nas); k.addView(bes, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        val zdaj = gumbKartice(R.string.os_naslednja_zdaj) { zacniNaslednjo(samodejno = false) }
        val preklici = gumbKartice(R.string.os_naslednja_preklici) { preklicKartice() }
        // Fokus ostane na kartici: levo od prvega in desno od zadnjega gumba ni nicesar.
        zdaj.nextFocusRightId = preklici.id; zdaj.nextFocusLeftId = zdaj.id
        preklici.nextFocusLeftId = zdaj.id; preklici.nextFocusRightId = preklici.id
        zdaj.nextFocusUpId = zdaj.id; zdaj.nextFocusDownId = zdaj.id; preklici.nextFocusUpId = preklici.id; preklici.nextFocusDownId = preklici.id
        val vrsta = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        vrsta.addView(zdaj); vrsta.addView(preklici, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
        k.addView(vrsta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
        // Zgoraj desno: pas z imenom in casom je spodaj, kartica ga ne prekrije.
        koren.addView(k, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(40); rightMargin = dp(48); leftMargin = dp(16) })
        kartica = k; karticaNaslov = nas; karticaBesedilo = bes; gumbZdaj = zdaj
        return k
    }

    private fun osveziKartico() {
        val e = naslednjaEp ?: return
        val ime = getString(R.string.os_naslednja_epizoda, NaslednjaEpizodaPravila.oznaka(e.sezona, e.epizoda, e.ime))
        if (karticaVrsta == NaslednjaEpizodaPravila.PONUDI) {
            karticaNaslov?.text = ime   // brez odstevanja: zacne se samo z gumbom
            karticaBesedilo?.visibility = View.GONE
        } else if (karticaVrsta == NaslednjaEpizodaPravila.VPRASAJ) {
            karticaNaslov?.text = getString(R.string.os_naslednja_se_gledate)
            karticaBesedilo?.text = ime
            karticaBesedilo?.visibility = View.VISIBLE
        } else {
            karticaNaslov?.text = getString(R.string.os_naslednja_cez, ime,
                NaslednjaEpizodaPravila.preostaloSekund(odstetoMs, preostaloPredvajanja(GlasbaStoritev.predvajalnik)))
            karticaBesedilo?.visibility = View.GONE
        }
    }

    private fun preklicKartice() {
        karticaPreklicana = true; karticaVrsta = NaslednjaEpizodaPravila.NIC
        kartica?.visibility = View.GONE
        if (konecEpizode && GlasbaStoritev.predvajalnik == null) finish()
    }

    /**
     * Slepi pregled 14. 11. 2026 (S2): Nazaj pri odprti kartici je en pritisk - kartica gre stran (brez zagona) in zaslon
     * naredi, kar naredi Nazaj ([onBackPressed]: oznaka odgledano in okno serije s fokusom na naslednji epizodi, Medijski
     * center se odpre, ce ni odprt). Prej je pred koncem le skril kartico, po koncu pa Medijskega centra ni odprl.
     */
    private fun nazajSKartice() {
        karticaPreklicana = true; karticaVrsta = NaslednjaEpizodaPravila.NIC
        kartica?.visibility = View.GONE
        @Suppress("DEPRECATION") onBackPressed()
    }

    /**
     * Naslednja epizoda z isto potjo kot »Nadaljuj« v Medijskem centru (ista pravila in filter izbire toka). Zaslon do
     * novega posnetka kaze »Pripravljam« z imenom nove epizode.
     */
    private fun zacniNaslednjo(samodejno: Boolean) {
        val n = naslednjaPrip ?: return
        val e = n.epizoda
        kartica?.visibility = View.GONE
        karticaVrsta = NaslednjaEpizodaPravila.NIC
        karticaPreklicana = true        // ta epizoda je obdelana: kartica se ne vrne
        zaporednihSamodejno = NaslednjaEpizodaPravila.zaporednihPo(zaporednihSamodejno, samodejno)
        val g = GlasbaActivity.instanca?.get()
        if (g == null || g.isFinishing || g.isDestroyed) {
            android.widget.Toast.makeText(this, R.string.os_naslednja_ni, android.widget.Toast.LENGTH_LONG).show()
            if (GlasbaStoritev.predvajalnik == null) finish()
            return
        }
        val naslovNovi = n.naslov
        android.util.Log.i("SafeerOsMedia", "naslednja epizoda: S${e.sezona}E${e.epizoda} (${if (samodejno) "samodejno" else "rocno"}, zapored $zaporednihSamodejno)")
        // Mesto te epizode se zapise kot odgledano (kartica je lahko ze ob zacetku odjavne), predvajanje pred koncem se ustavi.
        oznaciOdgledano()
        GlasbaStoritev.predvajalnik?.let { if (it.playbackState != Player.STATE_ENDED) GlasbaStoritev.premorTu() }
        pripravljamNaslov = naslovNovi
        zagonovObOdprtju = GlasbaStoritev.zagonov
        casOdprtjaMs = android.os.SystemClock.uptimeMillis()
        g.predvajajNaslednjoEpizodo(n)
        osvezi()
    }

    /** Pripravljeni tok naslednje epizode je odpovedal tudi z rezervami (GlasbaActivity): zaslon ne caka 45 s. */
    fun koncajCakanjeNaslednje() {
        if (isFinishing || isDestroyed || pripravljamNaslov == null) return
        pripravljamNaslov = null
        finish()
    }

    private fun zbudi() {
        tema.visibility = View.GONE
        polnaTema(false)
        prekritje.animate().cancel(); prekritje.alpha = 1f
        posodobiIme()
        glavna.removeCallbacks(skrij); glavna.postDelayed(skrij, OsPravila.PAS_SKRIJ_MS)
        glavna.removeCallbacks(zatemni); glavna.postDelayed(zatemni, 30_000)
    }

    private fun preklopi() {
        if (GlasbaStoritev.predvajalnik == null) return
        GlasbaStoritev.preklopiTu()
        osveziCas()
        glavna.postDelayed({ posodobiPip() }, 150)
    }

    /**
     * ±10 s (gumbi, D-pad, FF/RW, L1/R1, dvojni dotik). Pregled C5: v zivo ne previja; vrne, ali je previl. Pregled Grok 6:
     * tudi posnetek, ki ga ni mogoce previjati, vrne false (prej true - dvojni dotik je kazal »± 10 s«, ceprav se ni premaknil).
     */
    private fun premakni(ms: Long): Boolean {
        val p = GlasbaStoritev.predvajalnik ?: return false
        if (GlasbaStoritev.vZivo()) return false
        val (polozaj, _) = polozajInTrajanje(p)
        return skociNa((polozaj + ms).coerceAtLeast(0))
    }

    // ------------------------------------------------------------------ slika v sliki (telefon, tablica)
    private fun pipMogoc(): Boolean = dotik && packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun pipParametri(): android.app.PictureInPictureParams {
        val v = zadnjaVelikost
        val razmerje = if (v != null && v.width > 0 && v.height > 0) android.util.Rational(v.width, v.height) else android.util.Rational(16, 9)
        // Android dovoli razmerja med 1:2,39 in 2,39:1.
        val r = razmerje.toFloat().coerceIn(0.4185f, 2.39f)
        val b = android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational((r * 1000).toInt(), 1000))
        val igra = GlasbaStoritev.igra()
        val dejanje = android.app.RemoteAction(
            android.graphics.drawable.Icon.createWithResource(this, if (igra) R.drawable.os_ikona_pavza else R.drawable.os_ikona_predvajaj),
            getString(R.string.os_mediji_predvajaj_pavza), getString(R.string.os_mediji_predvajaj_pavza),
            android.app.PendingIntent.getBroadcast(this, 1, Intent(PIP_PREKLOPI).setPackage(packageName),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE))
        b.setActions(listOf(dejanje))
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(jeVideo() && igra)
        return b.build()
    }

    /** Posodobi parametre (samodejni vstop ob tipki Domov na Androidu 12+, gumb predvajaj/premor v oknu). */
    private fun posodobiPip() {
        if (!pipMogoc() || !jeVideo()) return
        try { setPictureInPictureParams(pipParametri()) } catch (_: Throwable) { }
    }

    private fun vSlikoVSliki() {
        if (!pipMogoc() || !jeVideo()) return
        try { enterPictureInPictureMode(pipParametri()) } catch (e: Throwable) { android.util.Log.w("SafeerPiP", "vstop ni uspel: $e") }
    }

    /** Android 8-11: tipka Domov med videom -> slika v sliki (na 12+ to naredi setAutoEnterEnabled). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (android.os.Build.VERSION.SDK_INT < 31 && pipMogoc() && jeVideo() && GlasbaStoritev.predvajalnik?.isPlaying == true) vSlikoVSliki()
    }

    private var pipSprejemnikPrijavljen = false
    private fun odjaviPip() { if (pipSprejemnikPrijavljen) { pipSprejemnikPrijavljen = false; try { unregisterReceiver(pipSprejemnik) } catch (_: Throwable) { } } }

    private val pipSprejemnik = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context?, i: Intent?) { if (i?.action == PIP_PREKLOPI) { preklopi(); posodobiPip() } }
    }

    override fun onPictureInPictureModeChanged(vPip: Boolean, novaKonfiguracija: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(vPip, novaKonfiguracija)
        if (vPip) povrniOsvezevanje() else osvezevanjeZa = null   // po vrnitvi odlocimo znova
        // V majhnem oknu le slika (in podnapisi); pas z naslovom in kartice se skrijejo.
        prekritje.visibility = if (vPip) View.GONE else View.VISIBLE
        if (vPip) zapriMrezoVrste()
        if (vPip) { prekritje.animate().cancel(); prekritje.alpha = 1f } else zbudi()
        if (vPip) {
            val filter = android.content.IntentFilter(PIP_PREKLOPI)
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(pipSprejemnik, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(pipSprejemnik, filter)
            pipSprejemnikPrijavljen = true
        } else odjaviPip()
    }

    // ------------------------------------------------------------------ kretnje (kot VLC, samo na prostem delu)
    private var kretnjaX = 0f
    private var kretnjaY = 0f
    private var kretnjaNacin = 0          // 0 nic, 1 svetlost, 2 glasnost, -1 dotik ni v obmocju kretenj
    private var kretnjaZacetek = 0f
    /** Kretnja za glasnost nastavlja zvocnik v omrezju (glasba igra tam); zadnja poslana vrednost. */
    private var kretnjaNaZvocniku = false
    private var kretnjaZadnja = -1
    private var kretnjaStevec = 0
    /** Zadnji polozaj prsta med kretnjo za glasnost zvocnika (-1 = se ni premika): od tam steje, ko pride sveza glasnost. */
    private var zadnjiY = -1f
    private var zadnjiDotikCas = 0L
    private var zadnjiDotikLevo = false
    private val kazalnik by lazy {
        TextView(this).apply {
            setTextColor(osBarva(R.color.os_besedilo)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(dp(22), dp(12), dp(22), dp(12)); visibility = View.GONE
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xCC101820.toInt()) }
            (prekritje.parent as FrameLayout).addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
    }
    private val skrijKazalnik = Runnable { kazalnik.visibility = View.GONE }

    private fun pokaziKazalnik(besedilo: String) {
        kazalnik.text = besedilo; kazalnik.visibility = View.VISIBLE; kazalnik.bringToFront()
        glavna.removeCallbacks(skrijKazalnik); glavna.postDelayed(skrijKazalnik, 900)
    }

    /** Dotik na prostem delu (slika/naslovnica): nad pasom z gumbi ali kjerkoli, ko je pas skrit. */
    private fun vObmocjuKretenj(e: MotionEvent, budna: Boolean): Boolean {
        if (tema.visibility == View.VISIBLE || isInPictureInPictureMode) return false
        if (budna && e.y >= prekritje.top) return false
        for (g in listOfNotNull(gumbNazaj, gumbZvocnik)) if (budna && g.isShown) {
            val r = android.graphics.Rect(); g.getGlobalVisibleRect(r); if (r.contains(e.rawX.toInt(), e.rawY.toInt())) return false
        }
        return true
    }

    private fun trenutnaSvetlost(): Float = window.attributes.screenBrightness.takeIf { it >= 0f }
        ?: try { android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f } catch (_: Throwable) { 0.5f }

    /** Vrne true, ce je dogodek porabila kretnja (takrat ga gumbi ne dobijo). */
    private fun kretnje(e: MotionEvent, budna: Boolean): Boolean {
        val zvok = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val najvec = zvok.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                kretnjaNacin = if (vObmocjuKretenj(e, budna)) 0 else -1
                kretnjaX = e.x; kretnjaY = e.y
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (kretnjaNacin == -1) return false
                val dy = e.y - kretnjaY
                if (kretnjaNacin == 0) {
                    if (kotlin.math.abs(dy) < dp(24) || kotlin.math.abs(dy) < 1.5f * kotlin.math.abs(e.x - kretnjaX)) return false
                    kretnjaNacin = if (kretnjaX < (prekritje.parent as View).width / 2f) 1 else 2
                    kretnjaNaZvocniku = kretnjaNacin == 2 && GlasbaStoritev.naZvocniku()
                    kretnjaZadnja = -1
                    zadnjiY = -1f
                    kretnjaZacetek = if (kretnjaNacin == 1) trenutnaSvetlost() else if (kretnjaNaZvocniku) -1f
                        else zvok.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / najvec
                    if (kretnjaNaZvocniku) {
                        // Izhodisce je glasnost, ki jo zvocnik javi TA HIP (zadnja znana je lahko stara: kdo jo je medtem
                        // spremenil na zvocniku samem). Do odgovora (nekaj stotink) kretnja ne nastavlja nicesar.
                        val moja = ++kretnjaStevec
                        val odY = e.y
                        Zvocniki.preberiGlasnost { g -> if (moja == kretnjaStevec && kretnjaNacin == 2) { kretnjaZacetek = g.toFloat(); kretnjaY = zadnjiY.takeIf { it >= 0f } ?: odY } }
                    }
                    kretnjaY = e.y
                    // Gumbi in kartice pod prstom ne smejo dobiti klika.
                    val preklic = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(preklic); preklic.recycle()
                }
                val visina = (prekritje.parent as View).height.coerceAtLeast(1) * 0.6f
                if (kretnjaNacin == 2 && kretnjaNaZvocniku) {
                    // Glasnost zvocnika: poteg jo spremeni za del lestvice, ne za vso (zvocnik je glasnejsi od telefona);
                    // dokler njegove glasnosti ne poznamo, je ne nastavljamo na slepo.
                    zadnjiY = e.y
                    if (kretnjaZacetek >= 0f) {
                        val v = ZvocnikPravila.glasnostIzKretnje(kretnjaZacetek.toInt(), -(e.y - kretnjaY) / visina, Zvocniki.najGlasnost, Zvocniki.lestvicaZnana)
                        if (v != kretnjaZadnja) { kretnjaZadnja = v; Zvocniki.glasnostNa(v) }
                        pokaziKazalnik(getString(R.string.zvocnik_glasnost, v))
                    }
                    return true
                }
                val vrednost = (kretnjaZacetek - (e.y - kretnjaY) / visina).coerceIn(0f, 1f)
                if (kretnjaNacin == 1) {
                    window.attributes = window.attributes.apply { screenBrightness = vrednost.coerceAtLeast(0.01f) }
                    pokaziKazalnik(getString(R.string.os_kretnja_svetlost, (vrednost * 100).toInt()))
                } else {
                    zvok.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (vrednost * najvec).toInt(), 0)
                    pokaziKazalnik(getString(R.string.os_kretnja_glasnost, (vrednost * 100).toInt()))
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (kretnjaNacin > 0) { kretnjaNacin = 0; return true }
                if (kretnjaNacin == -1 || e.actionMasked == MotionEvent.ACTION_CANCEL) return false
                // Dvojni dotik levo/desno: previjanje za 10 s (samo video, kot VLC).
                if (!jeVideo() || kotlin.math.abs(e.x - kretnjaX) > dp(20) || kotlin.math.abs(e.y - kretnjaY) > dp(20)) return false
                val levo = e.x < (prekritje.parent as View).width / 2f
                val zdaj = android.os.SystemClock.uptimeMillis()
                if (zdaj - zadnjiDotikCas < 320 && levo == zadnjiDotikLevo) {
                    zadnjiDotikCas = 0L
                    if (premakni(if (levo) -10_000 else 10_000)) pokaziKazalnik(if (levo) "− 10 s" else "+ 10 s")
                    return true
                }
                zadnjiDotikCas = zdaj; zadnjiDotikLevo = levo
                return false
            }
        }
        return false
    }

    override fun dispatchTouchEvent(dogodek: MotionEvent): Boolean {
        if (zaklenjeno) {
            // Samo gumb Odkleni; vse drugo le pokaze ta gumb.
            if (gumbOdkleni.visibility == View.VISIBLE) {
                val r = android.graphics.Rect(); gumbOdkleni.getGlobalVisibleRect(r)
                if (r.contains(dogodek.rawX.toInt(), dogodek.rawY.toInt())) { pokaziOdkleni(); return super.dispatchTouchEvent(dogodek) }
            }
            if (dogodek.actionMasked == MotionEvent.ACTION_UP) pokaziOdkleni()
            return true
        }
        if (dogodek.actionMasked == MotionEvent.ACTION_DOWN) {
            zaporednihSamodejno = 0
            imeOd = OsPravila.imeOdPoTipki(imeOd, android.os.SystemClock.uptimeMillis(), videoTece())
            odzivNaVprasanje()
        }
        // Kartica naslednje epizode: dotik nanjo gre njenim gumbom.
        if (karticaOdprta()) {
            val r = android.graphics.Rect(); kartica?.getGlobalVisibleRect(r)
            if (r.contains(dogodek.rawX.toInt(), dogodek.rawY.toInt())) return super.dispatchTouchEvent(dogodek)
        }
        if (mrezaOdprta()) {
            // Mreza vrste je svoja stran: dotiki gredo njej (drsenje, izbira), ne kretnjam za svetlost in glasnost.
            // Zatemnjen zaslon prvi dotik samo zbudi.
            val temno = tema.visibility == View.VISIBLE
            zbudi()
            return if (temno) true else super.dispatchTouchEvent(dogodek)
        }
        val budna = tema.visibility != View.VISIBLE && prekritje.alpha > 0.5f
        if (dotik && kretnje(dogodek, budna)) { zbudi(); return true }
        zbudi()
        if (dotik) {
            // Prvi dotik le zbudi prikaz; nato delujejo vidni gumbi in kartice (brez skritih kretenj).
            if (!budna) return true
            if (dogodek.action == MotionEvent.ACTION_UP && !predlogiOdprti()) odpriPredloge()
            return super.dispatchTouchEvent(dogodek)
        }
        if (predlogiOdprti()) return super.dispatchTouchEvent(dogodek)
        if (!budna) return true
        // Dotik spodnje cetrtine odpre predloge (tablica nima tipke dol).
        if (dogodek.action == MotionEvent.ACTION_UP && dogodek.y > resources.displayMetrics.heightPixels * 0.75f) { odpriPredloge(); return true }
        if (dogodek.action == MotionEvent.ACTION_UP) preklopi()
        return true
    }

    override fun dispatchKeyEvent(dogodek: KeyEvent): Boolean {
        // Lastnik 5. 11. 2026: tipka pomeni, da kdo gleda - stevec samodejnih epizod gre na nic. Tipka med predvajanjem
        // pokaze tudi ime (izgine 3 s po zadnji tipki), med pavzo ne (pavza -> play brez imena).
        if (dogodek.action == KeyEvent.ACTION_DOWN) {
            zaporednihSamodejno = 0
            imeOd = OsPravila.imeOdPoTipki(imeOd, android.os.SystemClock.uptimeMillis(), videoTece())
            odzivNaVprasanje()
        }
        // Glasba igra na zvocniku: tipki za glasnost nastavljata zvocnik (tudi med premorom, ko sistem tega ne naredi sam).
        if ((dogodek.keyCode == KeyEvent.KEYCODE_VOLUME_UP || dogodek.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && GlasbaStoritev.naZvocniku()) {
            if (dogodek.action == KeyEvent.ACTION_DOWN) glasnostZvocnika(dogodek.keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            return true
        }
        // Naloga 89: odprto nesinhronizirano besedilo - gor in dol ga premikata (daljinec).
        if (besediloOdprto() && besediloNavadno?.visibility == View.VISIBLE &&
            (dogodek.keyCode == KeyEvent.KEYCODE_DPAD_UP || dogodek.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)) {
            if (dogodek.action == KeyEvent.ACTION_DOWN) besediloNavadno?.let { sv ->
                sv.smoothScrollBy(0, (if (dogodek.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1) * sv.height / 3)
            }
            return true
        }
        if (zaklenjeno) {
            // Nazaj odklene (nikoli ne ujamemo uporabnika); glasnost dela, ostale tipke ne.
            if (dogodek.keyCode == KeyEvent.KEYCODE_BACK) { if (dogodek.action == KeyEvent.ACTION_UP) zakleni(false); return true }
            if (dogodek.keyCode == KeyEvent.KEYCODE_VOLUME_UP || dogodek.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(dogodek)
            return true
        }
        if (polnaOd != 0L) {
            val ok = dogodek.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || dogodek.keyCode == KeyEvent.KEYCODE_ENTER
            val spust = dogodek.action == KeyEvent.ACTION_UP
            if (OsPravila.polnaPogoltni(polnaOd, android.os.SystemClock.uptimeMillis(), ok, spust, dogodek.action == KeyEvent.ACTION_DOWN && dogodek.repeatCount > 0)) {
                if (spust) polnaOd = 0L
                return true
            }
            if (dogodek.action == KeyEvent.ACTION_DOWN) polnaOd = 0L
        }
        val budna = tema.visibility != View.VISIBLE
        zbudi()
        // Lastnik 28. 10. 2026: zatemnjen zaslon zbudi katerakoli tipka daljinca in nic drugega ne naredi - tudi Nazaj (prej je
        // hkrati zapustil zaslon). Glasnost deluje takoj (glasba igra naprej). Pogoltnemo tudi spust tipke, ki je zbudila.
        when (OsPravila.tipkaNaTemnem(budna, dogodek.keyCode == KeyEvent.KEYCODE_VOLUME_UP || dogodek.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                dogodek.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE, dogodek.action == KeyEvent.ACTION_DOWN, zbudilaTipka == dogodek.keyCode)) {
            OsPravila.TEMNO_ZBUDI -> { zbudilaTipka = dogodek.keyCode; return true }
            OsPravila.TEMNO_POGOLTNI -> { zbudilaTipka = null; return true }
            else -> {}
        }
        // Gumb »Preskoci uvod/odjavno ...« (lastnik 13. 11. 2026): OK ga pritisne, kot pri vecini storitev; ostale tipke
        // delajo kot prej. Na dotik je gumb navaden gumb.
        // Preskok velja samo, ce je bil gumb viden ze ob spustu tipke in ni odprto drugo okno (neodvisni pregled N2, N6);
        // zadrzan OK ustavi predvajanje kot prej (onKeyLongPress tu ne pride, ker spust porabimo).
        if (!dotik && (dogodek.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || dogodek.keyCode == KeyEvent.KEYCODE_ENTER)) {
            val gumbTu = gumbPreskoka?.visibility == View.VISIBLE && !karticaOdprta() && !mrezaOdprta() && !predlogiOdprti() &&
                !isInPictureInPictureMode && GlasbaStoritev.igra() && pripravljamNaslov == null &&
                GlasbaStoritev.predvajalnik?.playerError == null && !fokusVPasu()
            when {
                dogodek.action == KeyEvent.ACTION_DOWN && dogodek.repeatCount == 0 && gumbTu -> {
                    preskokPritisk = true; preskokPritiskOdsek = preskokTrenutni; preskokPritiskZa = preskokZa
                    return true
                }
                dogodek.action == KeyEvent.ACTION_DOWN && preskokPritisk && dogodek.repeatCount > 0 -> {
                    if (dogodek.isLongPress || dogodek.repeatCount > 0) { preskokPritisk = false; GlasbaStoritev.ustavi(this); finish() }
                    return true
                }
                dogodek.action == KeyEvent.ACTION_UP && preskokPritisk -> {
                    preskokPritisk = false
                    // Odloca spust: gumb je lahko izginil med spustom in dvigom (15 s), pritisk se ne izgubi (C6).
                    if (!dogodek.isCanceled) preskoci(preskokPritiskOdsek, preskokPritiskZa)
                    preskokPritiskOdsek = null; preskokPritiskZa = null
                    return true
                }
            }
        }
        if (karticaOdprta()) {
            // Kartica naslednje epizode ([NaslednjaEpizodaPravila.odzivKartice]): pred koncem previjanje dela, OK zacne naslednjo,
            // Nazaj je en pritisk »ven«; po koncu gresta smerni tipki in OK gumboma.
            val tipka = when (dogodek.keyCode) {
                KeyEvent.KEYCODE_BACK -> NaslednjaEpizodaPravila.TipkaKartice.NAZAJ
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> NaslednjaEpizodaPravila.TipkaKartice.GOR_DOL
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> NaslednjaEpizodaPravila.TipkaKartice.LEVO_DESNO
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> NaslednjaEpizodaPravila.TipkaKartice.OK
                else -> null
            }
            if (tipka != null) when (NaslednjaEpizodaPravila.odzivKartice(tipka, konecEpizode)) {
                NaslednjaEpizodaPravila.OdzivKartice.NAZAJ_VEN -> { if (dogodek.action == KeyEvent.ACTION_UP) nazajSKartice(); return true }
                NaslednjaEpizodaPravila.OdzivKartice.POGOLTNI -> return true
                NaslednjaEpizodaPravila.OdzivKartice.ZACNI -> {
                    if (dogodek.action == KeyEvent.ACTION_UP && !dogodek.isCanceled) zacniNaslednjo(samodejno = false)
                    return true
                }
                NaslednjaEpizodaPravila.OdzivKartice.GUMBOM -> {
                    if (kartica?.findFocus() == null) gumbZdaj?.requestFocus()
                    return window.superDispatchKeyEvent(dogodek)
                }
                NaslednjaEpizodaPravila.OdzivKartice.PREDVAJALNIKU -> Unit   // naprej: previjanje kot brez kartice
            }
        }
        if (mrezaOdprta()) when (dogodek.keyCode) {
            // Mreza vrste: Nazaj jo zapre (pred vrsto pod njo); smerne tipke in OK gredo mrezi, ne previjanju pod njo.
            KeyEvent.KEYCODE_BACK -> { if (dogodek.action == KeyEvent.ACTION_UP) zapriMrezoVrste(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> return window.superDispatchKeyEvent(dogodek)
        }
        if (predlogiOdprti() && !dotik) when (dogodek.keyCode) {
            KeyEvent.KEYCODE_BACK -> { if (dogodek.action == KeyEvent.ACTION_UP) zapriPredloge(); return true }
            // V vrsti predlogov gredo tipke naravnost zaslonu (fokus, OK izbere kartico), mimo pavze in previjanja.
            KeyEvent.KEYCODE_DPAD_UP -> { if (dogodek.action == KeyEvent.ACTION_DOWN) zapriPredloge(); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> return window.superDispatchKeyEvent(dogodek)
        }
        return super.dispatchKeyEvent(dogodek)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val p = GlasbaStoritev.predvajalnik
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event?.repeatCount == 0) event.startTracking()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { preklopi(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { GlasbaStoritev.nadaljujTu(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { GlasbaStoritev.premorTu(); return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { GlasbaStoritev.ustavi(this); finish(); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { GlasbaStoritev.naslednjaTu(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { GlasbaStoritev.prejsnjaTu(); return true }
            // Pregled Grok 6: smerna tipka, ki ne previje (v zivo, posnetek brez previjanja), gre naprej - fokus se premakne na
            // gumbe (prej jo je zaslon pojedel in do ostalih gumbov z daljincem ni bilo mogoce).
            KeyEvent.KEYCODE_DPAD_LEFT -> if (premakni(-10_000)) return true
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (premakni(10_000)) return true
            KeyEvent.KEYCODE_MEDIA_REWIND -> { premakni(-10_000); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { premakni(10_000); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { odpriPredloge(); return true }
            KeyEvent.KEYCODE_DPAD_UP -> { if (jeVideo() && p != null) izbiraPodnapisov(); return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> { izberiZvocnoSled(); return true }
            KeyEvent.KEYCODE_CAPTIONS -> { p?.let { Podnapisi.preklopi(this, it); posodobiPodnapise() }; return true }
            KeyEvent.KEYCODE_SEARCH -> { odpriIskanje(); return true }
            KeyEvent.KEYCODE_WINDOW, KeyEvent.KEYCODE_PROG_GREEN -> {
                if (jeVideo()) {
                    nacinRazmerja = (nacinRazmerja + 1) % 3
                    prilagodi()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    /** Zadrzan OK ustavi predvajanje (daljinci televizorjev pogosto nimajo tipke Stop). */
    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            GlasbaStoritev.ustavi(this); finish(); return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) && event?.isCanceled == false && event.isTracking) {
            preklopi(); return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun plosekDejanje(koda: Int): Boolean = when (koda) {
        KeyEvent.KEYCODE_BUTTON_A -> { preklopi(); true }
        KeyEvent.KEYCODE_BUTTON_L1 -> { premakni(-10_000); true }
        KeyEvent.KEYCODE_BUTTON_R1 -> { premakni(10_000); true }
        KeyEvent.KEYCODE_BUTTON_Y -> {
            if (jeVideo()) {
                nacinRazmerja = (nacinRazmerja + 1) % 3
                prilagodi()
                true
            } else false
        }
        else -> false
    }
}

/** Slika kartice, ki zapolni sirino, ki ji jo da postavitev: kvadrat, pri videu 16:9. */
private class SlikaKartice(c: android.content.Context) : ImageView(c) {
    var video = false
    override fun onMeasure(sirinaSpec: Int, visinaSpec: Int) {
        val s = MeasureSpec.getSize(sirinaSpec)
        super.onMeasure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(if (video) s * 9 / 16 else s, MeasureSpec.EXACTLY))
    }
}

/** Nacin zaslona pred prvim preklopom osvezevanja v tem procesu (TV). Okno ob hitri vrnitvi se vidi nacin prejsnjega
 *  filma, zato izvirnega ne beremo vsakic znova (slepi pregled 13. 11. 2026, C3). */
private object IzvirniZaslon {
    var nacin: OsvezevanjePravila.Nacin? = null
    /** Zadnji nacin, ki smo ga izbrali mi: zaslon v tem nacinu ni izvirni. */
    var nasIzbran: Int = -1
}
