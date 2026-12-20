package si.safeer.tv

/**
 * Glasba v ozadju na telefonu in tablici (lastnik 20. 12. 2026: »glasba bi morala delovati v ozadju«). Video YouTube, ki
 * igra v brskalniku, ob odhodu z zaslona (Domov, zaklep) prevzame GlasbaStoritev od istega mesta; prej ga je
 * silenceBackgroundMedia utisal. Pravilo brez Androida: PredajaGlasbiPravila.
 */
fun main() {
    val url = "https://m.youtube.com/watch?v=7aNW6LEmK5Y"
    val zdaj = 1_000_000L

    // Odgovor skripta: sekunde predvajanja; -1, null ali smeti = ne igra.
    val st = PredajaGlasbiPravila.izOdgovora("12.5", url, zdaj)
    check(st != null && st.mestoMs == 12_500L && st.url == url) { "stanje iz odgovora: $st" }
    check(PredajaGlasbiPravila.izOdgovora("-1", url, zdaj) == null) { "-1 ne igra" }
    check(PredajaGlasbiPravila.izOdgovora("null", url, zdaj) == null) { "null ne igra" }
    check(PredajaGlasbiPravila.izOdgovora(null, url, zdaj) == null) { "brez odgovora ne igra" }
    check(PredajaGlasbiPravila.izOdgovora("NaN", url, zdaj) == null) { "NaN ne igra" }

    // Telefon, video igra, stanje sveze, isti naslov: preda.
    check(PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = false, jeVideoYoutube = true, st = st, trenutniUrl = url, zdajMs = zdaj + 1_000))
    // Televizor: ne (tam velja svoja pot in pomnilnik).
    check(!PredajaGlasbiPravila.predaj(naDotik = false, aplikacijaZZvokom = false, jeVideoYoutube = true, st = st, trenutniUrl = url, zdajMs = zdaj + 1_000))
    // Spletna aplikacija z zvokom v ozadju (vir iz Medijev) igra sama naprej: ne predajamo.
    check(!PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = true, jeVideoYoutube = true, st = st, trenutniUrl = url, zdajMs = zdaj + 1_000))
    // Ni video YouTube: ne.
    check(!PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = false, jeVideoYoutube = false, st = st, trenutniUrl = url, zdajMs = zdaj + 1_000))
    // Ne igra: ne.
    check(!PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = false, jeVideoYoutube = true, st = null, trenutniUrl = url, zdajMs = zdaj + 1_000))
    // Staro stanje (vec kot SVEZE_MS): uporabnik je morda medtem ustavil - ne.
    check(!PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = false, jeVideoYoutube = true, st = st, trenutniUrl = url,
        zdajMs = zdaj + PredajaGlasbiPravila.SVEZE_MS + 1))
    // Medtem drug naslov (drug video ali stran): ne.
    check(!PredajaGlasbiPravila.predaj(naDotik = true, aplikacijaZZvokom = false, jeVideoYoutube = true, st = st,
        trenutniUrl = "https://m.youtube.com/watch?v=drugi", zdajMs = zdaj + 1_000))

    // Mesto: zadnje prebrano + pretekli cas, a najvec SVEZE_MS naprej.
    check(PredajaGlasbiPravila.mesto(st, zdaj + 1_500) == 14_000L) { "mesto po 1,5 s" }
    check(PredajaGlasbiPravila.mesto(st, zdaj - 5) == 12_500L) { "ura nazaj: ne pred zadnjim mestom" }

    println("PredajaGlasbiPravilaTest: vse OK")
}
