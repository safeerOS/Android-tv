package si.safeer.tv

/**
 * Glasba v ozadju na telefonu in tablici (lastnik 20. 12. 2026: »glasba bi morala delovati v ozadju«). Video YouTube, ki
 * igra v brskalniku, ob odhodu z zaslona (Domov, zaklep) prevzame GlasbaStoritev od istega mesta; prej ga je
 * silenceBackgroundMedia utisal. Pravilo brez Androida: PredajaGlasbiPravila.
 */
fun main() {
    val id = "dQw4w9WgXcQ"
    val zdaj = 1_000_000L

    // Odgovor skripta: "sekunde;vZivo" (evaluateJavascript ga vrne v navednicah); -1, null ali smeti = ne igra.
    val st = PredajaGlasbiPravila.izOdgovora("\"12.5;0\"", id, zdaj)
    check(st != null && st.mestoMs == 12_500L && st.id == id && !st.vZivo) { "stanje iz odgovora: $st" }
    check(PredajaGlasbiPravila.izOdgovora("12.5", id, zdaj)?.mestoMs == 12_500L) { "golo stevilo" }
    check(PredajaGlasbiPravila.izOdgovora("\"30;1\"", id, zdaj)?.vZivo == true) { "v zivo" }
    check(PredajaGlasbiPravila.izOdgovora("\"-1;0\"", id, zdaj) == null) { "-1 ne igra" }
    check(PredajaGlasbiPravila.izOdgovora("null", id, zdaj) == null) { "null ne igra" }
    check(PredajaGlasbiPravila.izOdgovora(null, id, zdaj) == null) { "brez odgovora ne igra" }
    check(PredajaGlasbiPravila.izOdgovora("\"NaN;0\"", id, zdaj) == null) { "NaN ne igra" }

    // Telefon, video igra, stanje sveze, isti video: preda.
    check(PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = false, st = st, trenutniId = id, zdajMs = zdaj + 1_000))
    // Isti v= z dodatnim parametrom (&pp=, seznam): klicatelj primerja id videa (YoutubeZvokPravila.videoId), ne naslova.
    check(PredajaGlasbiPravila.predaj(true, false, PredajaGlasbiPravila.izOdgovora("5", id, zdaj), id, zdaj + 500))
    // Televizor: ne.
    check(!PredajaGlasbiPravila.predaj(naDotik = false, aplikacijaZZvokom = false, st = st, trenutniId = id, zdajMs = zdaj + 1_000))
    // Spletna aplikacija z zvokom v ozadju igra sama naprej: ne.
    check(!PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = true, st = st, trenutniId = id, zdajMs = zdaj + 1_000))
    // Ni video YouTube: ne.
    check(!PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = false, st = st, trenutniId = null, zdajMs = zdaj + 1_000))
    // Ne igra: ne.
    check(!PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = false, st = null, trenutniId = id, zdajMs = zdaj + 1_000))
    // Staro stanje: ne.
    check(!PredajaGlasbiPravila.predaj(true, false, st, id, zdaj + PredajaGlasbiPravila.SVEZE_MS + 1))
    // Drug video: ne.
    check(!PredajaGlasbiPravila.predaj(true, false, st, "aaaaaaaaaaa", zdaj + 1_000))

    // S4 (24. 12. 2026): odprta je prepoznava govora (mikrofon v naslovni vrstici) - glasba ne sme igrati ob poslusanju.
    check(!PredajaGlasbiPravila.predaj(true, false, st, id, zdaj + 1_000, glasovniVnos = true)) { "mikrofon: brez predaje" }

    // Mesto: zadnje prebrano + pretekli cas, najvec SVEZE_MS; v zivo brez skoka (0).
    check(PredajaGlasbiPravila.mesto(st, zdaj + 1_500) == 14_000L) { "mesto po 1,5 s" }
    check(PredajaGlasbiPravila.mesto(st, zdaj - 5) == 12_500L) { "ura nazaj" }
    check(PredajaGlasbiPravila.mesto(PredajaGlasbiPravila.izOdgovora("\"30;1\"", id, zdaj)!!, zdaj + 1_000) == 0L) { "v zivo brez skoka" }

    // Vrnitev: ali stran spet igra (stanja Media3: 1 IDLE, 2 BUFFERING, 3 READY, 4 ENDED).
    check(PredajaGlasbiPravila.stranNadaljuje(imaSkladbo = false, stanje = 1, zeliIgrati = false)) { "storitev se nalaga: nadaljuj" }
    check(PredajaGlasbiPravila.stranNadaljuje(true, 1, false)) { "IDLE (tok se se razresuje): nadaljuj" }
    check(PredajaGlasbiPravila.stranNadaljuje(true, 2, false)) { "BUFFERING ni pavza" }
    check(PredajaGlasbiPravila.stranNadaljuje(true, 3, true)) { "igra" }
    check(!PredajaGlasbiPravila.stranNadaljuje(true, 3, false)) { "pavza v obvestilu: stran ostane ustavljena" }
    check(!PredajaGlasbiPravila.stranNadaljuje(true, 4, true)) { "konec" }

    // Mesto za stran: samo READY, vsaj 0,5 s, ne v zivo; sicer brez skoka (stran obdrzi svoj currentTime).
    check(PredajaGlasbiPravila.mestoZaStran(3, 154_200L, false) == 154.2) { "READY" }
    check(PredajaGlasbiPravila.mestoZaStran(1, 0L, false) == null) { "IDLE: brez skoka na 0" }
    check(PredajaGlasbiPravila.mestoZaStran(2, 90_000L, false) == null) { "BUFFERING: ne" }
    check(PredajaGlasbiPravila.mestoZaStran(3, 300L, false) == null) { "pod 0,5 s: ne" }
    check(PredajaGlasbiPravila.mestoZaStran(3, 90_000L, true) == null) { "v zivo: ne" }

    // Skok strani: prek predvajalnika YouTube (mp.seekTo). Neposreden v.currentTime na m.youtube zamrzne
    // predvajanje (OnePlus 9 in brskalnik, 20. 12. 2026: play() uspe, cas stoji, zvok po ~10 s ugasne).
    val skok = PredajaGlasbiPravila.skokJs(154.2)
    check("mp.seekTo(154.2,true)" in skok) { "skok prek predvajalnika: $skok" }
    check("currentTime" !in skok) { "brez neposrednega currentTime: $skok" }
    check(PredajaGlasbiPravila.skokJs(null) == "") { "brez mesta: brez skoka" }

    println("PredajaGlasbiPravilaTest: vse OK")
}
