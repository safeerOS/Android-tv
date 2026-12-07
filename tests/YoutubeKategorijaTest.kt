import si.safeer.tv.os.YoutubeKategorija as G
import java.util.concurrent.atomic.AtomicInteger

private var napakKategorija = 0
private fun preveriKategorija(ime: String, ok: Boolean) { if (!ok) { napakKategorija++; println("FAIL $ime") } }

fun main() {
    // Primeri iz pravih podatkov (ciscenje Glasbe 7. 12. 2026)
    preveriKategorija("izobrazevanje ni glasba", !G.jeGlasba("What NASA Saw At the Edge of... Everything", "Education", true) &&
        !G.jeGlasba("What NASA Saw At the Edge of... Everything", "Education", false))
    preveriKategorija("skladba v uporabnikovem seznamu brez znacilnosti ostane", G.jeGlasba("Every Breath You Take", "Entertainment", false))
    preveriKategorija("playlist v Music", G.jeGlasba("Rock 90s 2000s Playlist - Best Rock Songs", "Music", true))
    preveriKategorija("filmski napovednik", !G.jeGlasba("Killing Castro Trailer #1 (2026)", "Film & Animation", true))
    preveriKategorija("behind the scenes v Music ni glasba", !G.jeGlasba("Back In Time (Behind The Scenes)", "Music", true) &&
        !G.jeGlasba("Back In Time (Behind The Scenes)", "Music", false))
    preveriKategorija("brez kategorije ostane", G.jeGlasba("Računajte na nas", null, true) && G.jeGlasba("Računajte na nas", "", true))
    preveriKategorija("narocnine brez glasbenega naslova", !G.jeGlasba("DEMOKRATKI", "People & Blogs", true))
    // Veje pravila
    preveriKategorija("Music z neglasbeno IN glasbeno znacilnostjo ostane", G.jeGlasba("Interview Song (Official Audio)", "Music", true))
    preveriKategorija("Music brez znacilnosti ostane", G.jeGlasba("Lithium", "Music", true))
    preveriKategorija("neglasben naslov izven Music odpade tudi z glasbeno znacilnostjo", !G.jeGlasba("Podcast - Best Songs", "Entertainment", false))
    preveriKategorija("narocnine: glasben naslov in dovoljena kategorija", G.jeGlasba("Deep House Mix 2026", "Entertainment", true))
    preveriKategorija("narocnine: glasben naslov v neglasbeni kategoriji odpade", !G.jeGlasba("Deep House Mix 2026", "Gaming", true))
    preveriKategorija("svoj seznam: glasben naslov ostane tudi v neglasbeni kategoriji", G.jeGlasba("Deep House Mix 2026", "Gaming", false))
    preveriKategorija("svoj seznam: brez znacilnosti v neglasbeni kategoriji odpade", !G.jeGlasba("DW pregled dneva", "News & Politics", false))
    preveriKategorija("velike crke in cela beseda", !G.jeGlasba("DAYTRADING v zivo", "Entertainment", false) && !G.jeGlasba("Mixer kuha", "Howto & Style", false))

    // Kategorija iz odgovora player
    val odgovor = "{\"videoDetails\":{\"category\":\"Napacna\"},\"microformat\":{\"playerMicroformatRenderer\":{" +
        "\"description\":{\"simpleText\":\"opis \\\"category\\\":\\\"Music\\\" konec\"},\"category\":\"News \\u0026 Politics\",\"publishDate\":\"2026\"}}}"
    preveriKategorija("kategorija iz microformata, odkodirana", G.izOdgovora(odgovor) == "News & Politics")
    preveriKategorija("odkodirana kategorija je v neglasbenih", G.izOdgovora(odgovor) in G.NI_GLASBA_KAT)
    preveriKategorija("brez microformata prazno", G.izOdgovora("{\"videoDetails\":{\"category\":\"Music\"}}") == "" && G.izOdgovora("") == "")
    preveriKategorija("microformat brez kategorije prazno", G.izOdgovora("{\"microformat\":{\"playerMicroformatRenderer\":{\"title\":{}}}}") == "")
    preveriKategorija("neveljaven id ne gre v omrezje", G.prenesi("ni-id") == null && G.prenesi("a\"b") == null)

    // Predpomnilnik: znano se ne vprasa znova; neuspeh in prazno se ne shranita
    val klicev = AtomicInteger(0)
    var shranjeno: Map<String, String> = emptyMap()
    var shranjevanj = 0
    val p = G.Predpomnilnik(
        nalozi = { mapOf("stari" to "Music") },
        shrani = { vse -> shranjeno = vse; shranjevanj++ },
        prenos = { id -> klicev.incrementAndGet(); when (id) { "nov" -> "Education"; "prazen" -> ""; else -> null } })
    val prvi = p.kategorije(listOf("stari", "nov", "prazen", "padel", "nov"))
    preveriKategorija("izid: znani in novi", prvi == mapOf("stari" to "Music", "nov" to "Education"))
    preveriKategorija("vprasani samo neznani, vsak enkrat", klicev.get() == 3)
    preveriKategorija("shranjena samo znana kategorija", shranjeno == mapOf("stari" to "Music", "nov" to "Education") && shranjevanj == 1)
    val drugi = p.kategorije(listOf("stari", "nov"))
    preveriKategorija("drugic brez omrezja in brez pisanja", drugi == prvi && klicev.get() == 3 && shranjevanj == 1)
    p.kategorije(listOf("padel", "prazen"))
    preveriKategorija("neuspeh in prazno se vprasata znova", klicev.get() == 5 && shranjevanj == 1)

    // Meja vnosov: stari odpadejo, novi ostanejo
    val polno = HashMap<String, String>()
    for (i in 0 until G.NAJVEC_VNOSOV) polno["s$i"] = "Music"
    var poMeji: Map<String, String> = emptyMap()
    val pm = G.Predpomnilnik(nalozi = { polno }, shrani = { vse -> poMeji = vse }, prenos = { "Gaming" })
    val noviIzid = pm.kategorije(listOf("n1", "n2", "n3"))
    preveriKategorija("meja vnosov", poMeji.size == G.NAJVEC_VNOSOV && noviIzid.size == 3 && poMeji["n1"] == "Gaming" && poMeji["n2"] == "Gaming" && poMeji["n3"] == "Gaming")

    // YouTube ne odgovarja: po nekaj zaporednih neuspehih nehamo in nekaj casa ne sprasujemo
    val neuspehov = AtomicInteger(0)
    val pn = G.Predpomnilnik(nalozi = { emptyMap() }, shrani = { }, prenos = { neuspehov.incrementAndGet(); null })
    val brez = pn.kategorije((0 until 200).map { "v$it" })
    preveriKategorija("ustavitev po zaporednih neuspehih", brez.isEmpty() && neuspehov.get() >= G.NAJVEC_ZAPOREDNIH_NAPAK &&
        neuspehov.get() < G.NAJVEC_ZAPOREDNIH_NAPAK + G.HKRATI)
    val poUstavitvi = neuspehov.get()
    pn.kategorije(listOf("x1", "x2"))
    preveriKategorija("premor po ustavitvi", neuspehov.get() == poUstavitvi)
    // Izjema v shrambi ali prenosu ne podre uvoza
    val pi = G.Predpomnilnik(nalozi = { throw IllegalStateException("shramba") }, shrani = { throw IllegalStateException("shramba") },
        prenos = { id -> if (id == "a") throw IllegalStateException("omrezje") else "Music" })
    preveriKategorija("izjeme so neuspeh, ne sesutje", pi.kategorije(listOf("a", "b")) == mapOf("b" to "Music"))

    println(if (napakKategorija == 0) "YoutubeKategorijaTest: VSE V REDU" else "YoutubeKategorijaTest: $napakKategorija napak")
    if (napakKategorija > 0) kotlin.system.exitProcess(1)
}
