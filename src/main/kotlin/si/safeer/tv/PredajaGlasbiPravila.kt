package si.safeer.tv

/**
 * Glasba v ozadju na telefonu in tablici (lastnik 20. 12. 2026). Brskalnik ob odhodu z zaslona utisa strani
 * (MainActivity.silenceBackgroundMedia); video YouTube, ki igra, zato prevzame GlasbaStoritev (storitev v ospredju z
 * obvestilom) od istega mesta. Storitev v ospredju sme zagnati samo vidna aktivnost, zato stanje beremo vnaprej (vsaki 2 s)
 * in odlocimo v onPause. Ob vrnitvi stran predvajanje vzame nazaj. Preizkus: tests/PredajaGlasbiPravilaTest.kt.
 */
object PredajaGlasbiPravila {
    /** Starejse stanje ne velja: uporabnik je medtem morda ustavil ali preskocil. */
    const val SVEZE_MS = 4_000L

    // Stanja predvajalnika Media3 (Player.STATE_*), da pravilo ostane brez Androida.
    private const val IDLE = 1
    private const val BUFFERING = 2
    private const val READY = 3

    /** [id] = id videa YouTube (YoutubeZvokPravila.videoId), ne cel naslov: &pp= ali seznam ga ne spremenita. */
    data class Stanje(val id: String, val mestoMs: Long, val casMs: Long, val vZivo: Boolean = false)

    /** Odgovor skripta »sekunde;vZivo« (lahko v navednicah; -1 ali null = ne igra) v stanje; null, ce video ne igra. */
    fun izOdgovora(odgovor: String?, id: String, zdajMs: Long): Stanje? {
        val deli = odgovor?.trim()?.removeSurrounding("\"")?.split(';') ?: return null
        val s = deli[0].trim().toDoubleOrNull() ?: return null
        if (s.isNaN() || s < 0) return null
        return Stanje(id, (s * 1000).toLong(), zdajMs, deli.getOrNull(1)?.trim() == "1")
    }

    /** [glasovniVnos]: odprta je prepoznava govora; glasba bi igrala v mikrofon (najdba S4, 24. 12. 2026). */
    fun predaj(naDotik: Boolean, aplikacijaZZvokom: Boolean, st: Stanje?, trenutniId: String?, zdajMs: Long,
               glasovniVnos: Boolean = false): Boolean =
        naDotik && !aplikacijaZZvokom && !glasovniVnos && st != null && trenutniId != null && st.id == trenutniId &&
            zdajMs - st.casMs in 0..SVEZE_MS

    /** Mesto za nadaljevanje: zadnje prebrano + cas od branja (najvec SVEZE_MS); v zivo 0 (brez skoka v toku). */
    fun mesto(st: Stanje, zdajMs: Long): Long =
        if (st.vZivo) 0L else st.mestoMs + (zdajMs - st.casMs).coerceIn(0, SVEZE_MS)

    /**
     * Ob vrnitvi: ali stran spet igra. Med nalaganjem (ni skladbe, IDLE med razresevanjem toka, BUFFERING) da, ker
     * isPlaying tam ni pavza; sicer po uporabnikovi zelji (playWhenReady: pavza v obvestilu ostane pavza).
     */
    fun stranNadaljuje(imaSkladbo: Boolean, stanje: Int, zeliIgrati: Boolean): Boolean = when {
        !imaSkladbo -> true
        stanje == IDLE || stanje == BUFFERING -> true
        stanje == READY -> zeliIgrati
        else -> false
    }

    /** Sekunde, na katere stran skoci; null = brez skoka (ni READY, pod 0,5 s ali v zivo - stran obdrzi svoj cas). */
    fun mestoZaStran(stanje: Int, pozicijaMs: Long, vZivo: Boolean): Double? =
        if (stanje == READY && pozicijaMs >= 500 && !vZivo) pozicijaMs / 1000.0 else null

    /** Kako dolgo po vrnitvi stran poskusa zaigrati (YouTube lahko predvajalnik med tem se gradi). */
    const val NADALJUJ_MS = 8_000L

    /**
     * Uporabnik je glasbo v ozadju ustavil: video ob vrnitvi ostane ustavljen. Nadzornik v UserScriptManager.BACKGROUND_PLAYBACK_JS
     * sicer v 500 ms zazene vsak ustavljen video, razen ce je pause() sledil uporabnikovemu dogodku v strani (OnePlus 9,
     * 20. 12. 2026). Kot TvTipke.PAVZA_JS: keydown, nato pause(). Nadzornik pavzo pri readyState < 2 (skok na nenalozeno
     * mesto) ali ob spremenjenem naslovu ne steje kot uporabnikovo, zato pocakamo readyState >= 2 (do NADALJUJ_MS) in
     * pause() poklicemo dvakrat (prvi klic ob spremembi naslova le posodobi naslov). Video poiscemo ob vsakem koraku (YouTube ga
     * lahko zamenja); pravi dotik ali tipka uporabnika med cakanjem zanko ustavi (njegov zagon ima prednost).
     * Preizkus: tests/predaja_ostani_ustavljen_test.js.
     */
    const val OSTANI_USTAVLJEN_JS = """(function(){var k=Date.now()+8000,konec=false;['pointerdown','touchstart','keydown'].forEach(function(t){window.addEventListener(t,function(e){if(e&&e.isTrusted)konec=true;},true);});function korak(){if(konec)return;var x=document.querySelector('video');if(x&&!x.ended&&x.readyState>=2){x._safeer_user_paused=true;window.dispatchEvent(new Event('keydown'));x.pause();x.pause();return;}if(Date.now()<k)setTimeout(korak,100);}korak();})();"""

    /**
     * Nadaljevanje po vrnitvi: vsak poskus vzame TRENUTNI <video> (YouTube ga po dolgem skoku zamenja; OnePlus 9,
     * 20. 12. 2026: stari je ostal na t=0, readyState=0), ob prvem srecanju odstrani nase utisanje (pozneje uporabnikovega ne povozi) in ga pozene (koncanega ne); neha, ko video dvakrat
     * zapored igra, ali po NADALJUJ_MS. Preizkus: tests/predaja_nadaljuj_test.js.
     */
    const val NADALJUJ_JS = """(function(){var k=Date.now()+8000,zad=null,ok=0;function korak(){var x=document.querySelector('video');if(x&&!x.ended){if(x!==zad){zad=x;ok=0;x._safeer_user_paused=false;if(x.muted)x.muted=false;if(x.volume<1)x.volume=1;}if(!x.paused&&x.readyState>=3){if(++ok>=2)return;}else{ok=0;try{var r=x.play();if(r&&r.catch)r.catch(function(){});}catch(e){}var mp=document.getElementById('movie_player')||document.querySelector('.html5-video-player');if(mp&&typeof mp.playVideo==='function'){try{mp.playVideo();}catch(e2){}}}}if(Date.now()<k)setTimeout(korak,500);}korak();})();"""

    /** Skok strani prek predvajalnika YouTube (`mp`): neposreden video.currentTime na m.youtube zamrzne MSE predvajanje. */
    fun skokJs(mesto: Double?): String =
        mesto?.let { "if(mp&&typeof mp.seekTo==='function'){try{mp.seekTo($it,true);}catch(e3){}}" } ?: ""
}
