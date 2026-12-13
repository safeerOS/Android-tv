package si.safeer.tv.os

import java.util.Locale
import java.util.TimeZone

private var napak = 0

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) =
    if (pricakovano == dobljeno) println("  ok  $opis") else { napak++; println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno") }

/** Naloga 42 A: tema Pokrajina novega TV zaganjalnika ([PokrajinaPravila]) in vreme ([VremePravila]). */
private fun preveriSirinoDoka() {
    // Fokus-straza 5. 11. 2026 05:03: DESNO po spodnji vrstici (7 gumbov) gre na naslednjega, nobenega ne preskoci.
    val n = 7
    var i = 0
    val pot = mutableListOf(i)
    repeat(n + 2) { i = PokrajinaPravila.sosedaDoka(i, n).second; pot += i }
    check(pot == listOf(0, 1, 2, 3, 4, 5, 6, 6, 6, 6)) { "DESNO: $pot" }          // zadnji ostane na sebi
    check(PokrajinaPravila.sosedaDoka(0, n).first == 0)                         // N3 (TV 5. 11.): prvi LEVO ostane na sebi
    check((1 until n).all { PokrajinaPravila.sosedaDoka(it, n).first == it - 1 })
    println("  ok  pot po spodnji vrstici")
}

/** Sklop 4 (2.1.242): stalna ploscica Safeer Store v vrstici doma. */
private fun preveriTrgovino() {
    val t = Sosed.TRGOVINA
    preveriEnako("trgovina: TV + Safeer OS + ni pripeta -> ploscica", true, PokrajinaPravila.trgovinaPloscica(true, true, listOf("yt")))
    preveriEnako("trgovina: prazna vrstica -> ploscica", true, PokrajinaPravila.trgovinaPloscica(true, true, emptyList()))
    preveriEnako("trgovina: ze pripeta -> brez podvojene", false, PokrajinaPravila.trgovinaPloscica(true, true, listOf("yt", t)))
    preveriEnako("trgovina: telefon/tablica -> brez", false, PokrajinaPravila.trgovinaPloscica(false, true, emptyList()))
    preveriEnako("trgovina: ne smo Safeer OS (TV brskalnik) -> brez", false, PokrajinaPravila.trgovinaPloscica(true, false, emptyList()))
    val K = object { val ODPRI = PokrajinaPravila.TrgovinaKlik.ODPRI; val NAMESTI = PokrajinaPravila.TrgovinaKlik.NAMESTI; val POSODOBI = PokrajinaPravila.TrgovinaKlik.POSODOBI; val NEZAUPANA = PokrajinaPravila.TrgovinaKlik.NEZAUPANA; val BREZ_ZAGONA = PokrajinaPravila.TrgovinaKlik.BREZ_ZAGONA }
    val lastnik = setOf(PokrajinaPravila.TRGOVINA_PODPIS_SHA256)
    val tuj = setOf("00".repeat(32))
    preveriEnako("trgovina: klik, namescena 77 + lastnikov podpis -> odpri", K.ODPRI, PokrajinaPravila.trgovinaKlik(true, 77, lastnik, true))
    preveriEnako("trgovina: klik, ni namescena -> ponudi namestitev", K.NAMESTI, PokrajinaPravila.trgovinaKlik(false, 0, emptySet(), false))
    preveriEnako("trgovina: starejsa od 77 -> posodobitev", K.POSODOBI, PokrajinaPravila.trgovinaKlik(true, 76, lastnik, true))
    preveriEnako("trgovina: novejsa od 77 -> odpri", K.ODPRI, PokrajinaPravila.trgovinaKlik(true, 90, lastnik, true))
    preveriEnako("trgovina: tuj podpis -> ne odpri", K.NEZAUPANA, PokrajinaPravila.trgovinaKlik(true, 77, tuj, true))
    preveriEnako("trgovina: tuj podpis in stara -> ne posodabljaj, opozori", K.NEZAUPANA, PokrajinaPravila.trgovinaKlik(true, 10, tuj, true))
    preveriEnako("trgovina: podpisa ni mogoce prebrati -> ne odpri", K.NEZAUPANA, PokrajinaPravila.trgovinaKlik(true, 77, emptySet(), true))
    preveriEnako("trgovina: eden tujih med podpisniki -> ne odpri", K.NEZAUPANA, PokrajinaPravila.trgovinaKlik(true, 77, lastnik + tuj, true))
    preveriEnako("trgovina: brez zaganjalne dejavnosti -> sporocilo", K.BREZ_ZAGONA, PokrajinaPravila.trgovinaKlik(true, 77, lastnik, false))
    preveriEnako("trgovina: odtis z dvopicji in velikimi crkami", true, PokrajinaPravila.podpisLastnikov(listOf("e7808780c6f492adc60036be680667cf74bde44164b5c63179e1d0f7bdfd7e16".uppercase().chunked(2).joinToString(":"))))
    preveriEnako("trgovina: prazen odtis ni zaupan", false, PokrajinaPravila.podpisLastnikov(emptyList()))
}

fun main() {
    preveriSirinoDoka()
    preveriTrgovino()
    // Lastnik 5. 11. 2026 05:24: shranjen »razdelek:« se ne pokaze vec (podvojen v spodnji vrstici).
    check(PokrajinaPravila.vrstaPriljubljenih(listOf("razdelek:mediji", "com.netflix.ninja"), listOf("com.netflix.ninja")) == listOf("com.netflix.ninja"))
    println("Preizkus zaganjalnika Pokrajina")
    val utc = TimeZone.getTimeZone("UTC")
    // torek, 27. 10. 2026, 03:29 UTC
    val t = 1_793_071_740_000L

    println("\n== ura in datum v jeziku vmesnika ==")
    preveriEnako("ura 24h", "03:29", PokrajinaPravila.ura(t, Locale("sl"), utc, true))
    preveriEnako("ura 12h", "3:29 AM", PokrajinaPravila.ura(t, Locale("en"), utc, false))
    preveriEnako("datum sl", "Tor., 27. okt.", PokrajinaPravila.datum(t, Locale("sl"), utc))
    preveriEnako("datum en (napaka zgleda: EN vmesnik, SL datum)", "Tue, 27 Oct", PokrajinaPravila.datum(t, Locale("en"), utc))
    preveriEnako("datum de", "Di., 27. Okt.", PokrajinaPravila.datum(t, Locale("de"), utc))
    preveriEnako("datum es", "Mar, 27 oct", PokrajinaPravila.datum(t, Locale("es"), utc))
    preveriEnako("datum fr", "Mar. 27 oct.", PokrajinaPravila.datum(t, Locale("fr"), utc))
    preveriEnako("datum it", "Mar 27 ott", PokrajinaPravila.datum(t, Locale("it"), utc))
    preveriEnako("datum ne sledi privzetemu jeziku JVM", "Tue, 27 Oct",
        Locale.getDefault().let { prej -> Locale.setDefault(Locale("sl")); try { PokrajinaPravila.datum(t, Locale("en"), utc) } finally { Locale.setDefault(prej) } })
    preveriEnako("do naslednje minute", 20_000L, PokrajinaPravila.doNaslednjeMinute(t + 40_000L))
    preveriEnako("na polni minuti cela minuta", 60_000L, PokrajinaPravila.doNaslednjeMinute(t))

    println("\n== tema ==")
    preveriEnako("nov zaganjalnik brez izbire: Pokrajina", "pokrajina", PokrajinaPravila.tema(null, true))
    preveriEnako("stari zaganjalnik brez izbire: prejsnja privzeta", "namizje", PokrajinaPravila.tema(null, false))
    preveriEnako("izbrana ostane pri novem", "nord", PokrajinaPravila.tema("nord", true))
    preveriEnako("izbrana Pokrajina ostane pri starem", "pokrajina", PokrajinaPravila.tema("pokrajina", false))
    preveriEnako("prazna izbira = ni izbire", "namizje", PokrajinaPravila.tema(" ", false))
    preveriEnako("vrstica razdelkov po zgledu", listOf("mediji", "splet", "link", "sporocila", "aplikacije", "datoteke", "nastavitve"), PokrajinaPravila.DOK)
    preveriEnako("spodnja vrstica vrstni red shrani", listOf("nastavitve", "splet", "mediji", "link", "sporocila", "aplikacije", "datoteke"), PokrajinaPravila.dokVrstniRed("nastavitve, splet"))

    println("\n== zmanjsano gibanje in fokus ==")
    preveriEnako("navadno", 200L, PokrajinaPravila.trajanje(200, 1f, false))
    preveriEnako("Android brez animacij", 0L, PokrajinaPravila.trajanje(200, 0f, false))
    preveriEnako("izbira zmanjsano", 0L, PokrajinaPravila.trajanje(200, 1f, true))
    preveriEnako("pocasnejse animacije sistema", 400L, PokrajinaPravila.trajanje(200, 2f, false))
    preveriEnako("brez povecave pri zmanjsanem", 1f, PokrajinaPravila.povecava(true))
    preveriEnako("povecava sicer", true, PokrajinaPravila.povecava(false) > 1f)
    preveriEnako("fokus desno", 3, PokrajinaPravila.naslednji(2, 1, 7))
    preveriEnako("fokus na desnem robu ostane", 6, PokrajinaPravila.naslednji(6, 1, 7))
    preveriEnako("fokus na levem robu ostane", 0, PokrajinaPravila.naslednji(0, -1, 7))
    preveriEnako("prazna vrstica", -1, PokrajinaPravila.naslednji(0, 1, 0))

    println("\n== kontrast ==")
    preveriEnako("belo na crnem 21", 21.0, Math.round(PokrajinaPravila.kontrast(0xFFFFFFFF.toInt(), 0xFF000000.toInt()) * 10) / 10.0)
    preveriEnako("ista barva 1", 1.0, PokrajinaPravila.kontrast(0xFF336699.toInt(), 0xFF336699.toInt()))
    preveriEnako("simetricno", PokrajinaPravila.kontrast(0xFF101A2B.toInt(), 0xFFEAF2FF.toInt()), PokrajinaPravila.kontrast(0xFFEAF2FF.toInt(), 0xFF101A2B.toInt()))
    preveriEnako("50 % belo cez crno", 0xFF808080.toInt(), PokrajinaPravila.cez(0x80FFFFFF.toInt(), 0xFF000000.toInt()))
    preveriEnako("neprosojno cez karkoli", 0xFF123456.toInt(), PokrajinaPravila.cez(0xFF123456.toInt(), 0xFFFFFFFF.toInt()))

    println("\n== vreme ==")
    val teden = VremePravila.razcleniTeden(
        "{\"daily\":{\"time\":[\"2026-10-30\",\"2026-10-31\",\"2026-11-01\"]," +
            "\"weather_code\":[3,61,0],\"temperature_2m_max\":[6.4,4.6,-1.2],\"temperature_2m_min\":[1.2,-0.6,-5.6]}}"
    )
    preveriEnako("teden: trije dnevi", 3, teden.size)
    preveriEnako("teden: prvi dan", VremePravila.Dan("2026-10-30", 6, 1, 3), teden[0])
    preveriEnako("teden: napis z minusom", "−1° / −6°", VremePravila.napisDneva(teden[2]))
    preveriEnako("teden: pokvarjen odgovor", 0, VremePravila.razcleniTeden("{\"daily\":{}}").size)
    preveriEnako("teden: naslov", true, VremePravila.naslovTedna(VremePravila.Kraj("Ljubljana", "", 46.05, 14.51))
        .contains("daily=weather_code,temperature_2m_max,temperature_2m_min") )
    preveriEnako("jasno", "jasno", VremePravila.vrsta(0))
    preveriEnako("delno oblacno", "delno", VremePravila.vrsta(2))
    preveriEnako("megla", "megla", VremePravila.vrsta(45))
    preveriEnako("prsi", "dez", VremePravila.vrsta(61))
    preveriEnako("plohe", "dez", VremePravila.vrsta(81))
    preveriEnako("sneg", "sneg", VremePravila.vrsta(73))
    preveriEnako("nevihta", "nevihta", VremePravila.vrsta(95))
    preveriEnako("neznana koda: oblacno", "oblacno", VremePravila.vrsta(42))
    preveriEnako("brez kraja ni zahteve", null, VremePravila.naslovIskanja(" ", "sl"))
    preveriEnako("iskanje kraja v jeziku vmesnika, kodirano",
        "https://geocoding-api.open-meteo.com/v1/search?name=Novo+mesto&count=1&language=sl&format=json", VremePravila.naslovIskanja(" Novo   mesto ", "sl"))
    preveriEnako("neveljaven jezik -> en", true, VremePravila.naslovIskanja("Ljubljana", "x&y")!!.contains("language=en"))
    preveriEnako("vbrizg v ime je kodiran", true, VremePravila.naslovIskanja("a&count=99", "sl")!!.contains("name=a%26count%3D99&count=1"))
    val kraj = VremePravila.razcleniKraj("""{"results":[{"name":"Ljubljana","latitude":46.05108,"longitude":14.50513,"country":"Slovenija"}],"generationtime_ms":0.5}""")
    preveriEnako("kraj", VremePravila.Kraj("Ljubljana", "Slovenija", 46.05108, 14.50513), kraj)
    preveriEnako("ni zadetka", null, VremePravila.razcleniKraj("""{"generationtime_ms":0.5}"""))
    preveriEnako("koordinate zunaj obsega", null, VremePravila.razcleniKraj("""{"results":[{"name":"X","latitude":123,"longitude":1}]}"""))
    preveriEnako("pokvarjen odgovor", null, VremePravila.razcleniKraj("<html>"))
    preveriEnako("napoved na dve decimalki (kraj, ne naslov)",
        "https://api.open-meteo.com/v1/forecast?latitude=46.05&longitude=14.51&current=temperature_2m,weather_code&timezone=auto",
        VremePravila.naslovNapovedi(kraj!!))
    val v = VremePravila.razcleniVreme("""{"latitude":46.06,"current_units":{"temperature_2m":"°C"},"current":{"time":"2026-10-27T03:15","temperature_2m":19.6,"weather_code":1}}""")
    preveriEnako("trenutno vreme", VremePravila.Vreme(20, 1), v)
    preveriEnako("napis", "20 °C", VremePravila.napis(v!!))
    preveriEnako("napis pod nic s pravim minusom", "−4 °C", VremePravila.napis(VremePravila.Vreme(-4, 71)))
    preveriEnako("brez temperature", null, VremePravila.razcleniVreme("""{"current":{"weather_code":1}}"""))
    preveriEnako("nesmiselna temperatura", null, VremePravila.razcleniVreme("""{"current":{"temperature_2m":999,"weather_code":1}}"""))
    preveriEnako("sveze", true, VremePravila.svezo(1_000L, 1_000L + 60_000L))
    preveriEnako("zastarelo 3 h", false, VremePravila.svezo(1_000L, 1_000L + 3 * 3_600_000L))
    preveriEnako("nikoli: ni sveze", false, VremePravila.svezo(0L, 5_000L))
    preveriEnako("ura nazaj: ni sveze", false, VremePravila.svezo(10_000L, 5_000L))
    preveriEnako("osvezi po 30 min", true, VremePravila.osvezi(1_000L, 1_000L + 30 * 60_000L))
    preveriEnako("ne osvezi po 5 min", false, VremePravila.osvezi(1_000L, 1_000L + 5 * 60_000L))

    // Lastnik 27. 10. 2026: ena vrstica priljubljenih (spletne in namescene), vse aplikacije za gumbom Aplikacije
    val vse = listOf("a", "netflix", "b", "yt", "splet:https://primer.si")
    preveriEnako("samo priljubljene, v vrstnem redu uporabnika", listOf("yt", "splet:https://primer.si", "netflix"),
        PokrajinaPravila.vrstaPriljubljenih(listOf("yt", "splet:https://primer.si", "netflix"), vse))
    preveriEnako("nepriljubljene aplikacije niso v vrstici", false, "a" in PokrajinaPravila.vrstaPriljubljenih(listOf("yt"), vse))
    preveriEnako("odstranjena priljubljena se ne pokaze", listOf("b"), PokrajinaPravila.vrstaPriljubljenih(listOf("izbrisana", "b"), vse))
    preveriEnako("ponovitve samo enkrat", listOf("b"), PokrajinaPravila.vrstaPriljubljenih(listOf("b", "b"), vse))
    preveriEnako("brez priljubljenih prazno (ostane samo + Dodaj)", emptyList<String>(), PokrajinaPravila.vrstaPriljubljenih(emptyList(), vse))
    preveriEnako("sest plosc v vrsti", 6, PokrajinaPravila.STOLPCEV)

    println("\n== vrstni red in premikanje (lastnik 28. 10.) ==")
    val vseD = setOf("yt", "netflix", "splet:https://a.si", "splet:https://b.si")
    preveriEnako("brez shranjenega reda: privzeti", listOf("yt", "netflix", "splet:https://a.si"),
        PokrajinaPravila.vrstaDomov(emptyList(), listOf("yt", "netflix", "splet:https://a.si"), vseD))
    preveriEnako("shranjen red: spletna pred namesceno", listOf("splet:https://a.si", "yt", "netflix"),
        PokrajinaPravila.vrstaDomov(listOf("splet:https://a.si", "yt"), listOf("yt", "netflix", "splet:https://a.si"), vseD))
    preveriEnako("odstranjena izpade, nova na konec", listOf("netflix", "yt", "splet:https://b.si"),
        PokrajinaPravila.vrstaDomov(listOf("izbrisana", "netflix"), listOf("yt", "netflix", "splet:https://b.si"), vseD))
    preveriEnako("nepriljubljena iz reda se ne pokaze", listOf("yt"),
        PokrajinaPravila.vrstaDomov(listOf("netflix", "yt"), listOf("yt"), vseD))
    preveriEnako("premik desno", listOf("b", "a", "c"), PokrajinaPravila.premakni(listOf("a", "b", "c"), "a", 1))
    preveriEnako("premik levo", listOf("a", "c", "b"), PokrajinaPravila.premakni(listOf("a", "b", "c"), "c", -1))
    preveriEnako("na levem robu ni spremembe", null, PokrajinaPravila.premakni(listOf("a", "b"), "a", -1))
    preveriEnako("na desnem robu ni spremembe", null, PokrajinaPravila.premakni(listOf("a", "b"), "b", 1))
    preveriEnako("ni v vrstici", null, PokrajinaPravila.premakni(listOf("a"), "x", 1))
    preveriEnako("tipke: levo, desno, OK, Nazaj, drugo", listOf(-1, 1, 0, 0, null),
        listOf(21, 22, 23, 4, 19).map { PokrajinaPravila.tipkaPremikanja(it) })
    preveriEnako("med premikom GOR/DOL pogoltneta, levo/desno/OK ne", listOf(true, true, false, false, false),
        listOf(19, 20, 21, 22, 23).map { PokrajinaPravila.pogoltneMedPremikanjem(it) })
    preveriEnako("napis pod vrstico ploscic", 110, PokrajinaPravila.vrhNamigaPremika(20, 100, 40, 10, false, 600))
    preveriEnako("napis nad spodnjo vrstico", 450, PokrajinaPravila.vrhNamigaPremika(500, 560, 40, 10, true, 600))
    preveriEnako("napis ostane v okvirju (zgoraj)", 0, PokrajinaPravila.vrhNamigaPremika(20, 60, 40, 10, true, 600))
    preveriEnako("napis ostane v okvirju (spodaj)", 560, PokrajinaPravila.vrhNamigaPremika(500, 590, 40, 10, false, 600))

    println("\n== mirovanje (po zgledu tv-simple-home) ==")
    preveriEnako("pred mejo ne miruje", false, PokrajinaPravila.mirujePo(0, PokrajinaPravila.MIROVANJE_MS - 1))
    preveriEnako("ob meji miruje", true, PokrajinaPravila.mirujePo(0, PokrajinaPravila.MIROVANJE_MS))
    preveriEnako("do mirovanja", 10_000L, PokrajinaPravila.doMirovanja(0, PokrajinaPravila.MIROVANJE_MS - 10_000))
    preveriEnako("do mirovanja najmanj 1 s", 1_000L, PokrajinaPravila.doMirovanja(0, PokrajinaPravila.MIROVANJE_MS + 5))

    println("\n== lupa: Nazaj in Domov jo zapreta (vodja 27. 10.) ==")
    preveriEnako("besedilo v lupi: zapri", true, PokrajinaPravila.zapriLupo("test", zadetkiVidni = true, fokusVLupi = true))
    preveriEnako("predlogi vidni brez fokusa: zapri", true, PokrajinaPravila.zapriLupo("", zadetkiVidni = true, fokusVLupi = false))
    preveriEnako("prazna lupa s fokusom (daljinec): fokus na ploscice", true, PokrajinaPravila.zapriLupo("", zadetkiVidni = false, fokusVLupi = true))
    preveriEnako("lupa zaprta, fokus drugje: Nazaj gre naprej", false, PokrajinaPravila.zapriLupo(null, zadetkiVidni = false, fokusVLupi = false))

    println("\n== prileganje in preliv (po zgledu tv-simple-home) ==")
    preveriEnako("TV 1080p: polna visina plosce", true, PokrajinaPravila.visinaPlosce(150) == 118)
    preveriEnako("tocno dovolj prostora", true, PokrajinaPravila.visinaPlosce(118) == 118)
    preveriEnako("nizji zaslon: plosca nizja", true, PokrajinaPravila.visinaPlosce(90) == 90)
    preveriEnako("nikoli nizja od 72 dp", true, PokrajinaPravila.visinaPlosce(10) == 72 && PokrajinaPravila.visinaPlosce(-40) == 72)
    preveriEnako("brez zatemnitve: preliv 45 %", true, PokrajinaPravila.alfaPreliva(0) == 114)
    preveriEnako("delna zatemnitev: samo kar manjka", true, PokrajinaPravila.alfaPreliva(30) == 38)
    preveriEnako("dovolj zatemnjeno: brez preliva", true, PokrajinaPravila.alfaPreliva(45) == 0 && PokrajinaPravila.alfaPreliva(80) == 0)
    println("\n== tipka menija in nastavitev na daljincu ==")
    preveriEnako("KEYCODE_MENU (82)", true, PokrajinaPravila.jeTipkaMenija(82))
    preveriEnako("KEYCODE_SETTINGS (176)", true, PokrajinaPravila.jeTipkaMenija(176))
    preveriEnako("KEYCODE_PROG_RED / Philips rdeči gumb (183)", true, PokrajinaPravila.jeTipkaMenija(183))
    preveriEnako("KEYCODE_FAC_FAC / Philips MENU (602)", true, PokrajinaPravila.jeTipkaMenija(602))
    preveriEnako("KEYCODE_WINDOW (171)", true, PokrajinaPravila.jeTipkaMenija(171))
    preveriEnako("gamepad select (109)", true, PokrajinaPravila.jeTipkaMenija(109))
    preveriEnako("gamepad X/Y (99, 100)", false, PokrajinaPravila.jeTipkaMenija(99) || PokrajinaPravila.jeTipkaMenija(100))
    preveriEnako("navadna smerna tipka ni meni", false, PokrajinaPravila.jeTipkaMenija(21))

    println("\n== Nove tipke (naloga 45) ==")
    preveriEnako("tipka 1 -> 0", 0, PokrajinaPravila.indeksPloscice(8))
    preveriEnako("tipka 6 -> 5", 5, PokrajinaPravila.indeksPloscice(13))
    preveriEnako("numpad 3 -> 2", 2, PokrajinaPravila.indeksPloscice(147))
    preveriEnako("kanal gor -> -1", -1, PokrajinaPravila.smerStran(166))
    preveriEnako("kanal dol -> 1", 1, PokrajinaPravila.smerStran(167))
    preveriEnako("medijska tipka play", true, PokrajinaPravila.jeMedijska(126))
    preveriEnako("navadna tipka ni medijska", false, PokrajinaPravila.jeMedijska(21))

    preveriEnako("dodaj na dom: tretji zagon", true, PokrajinaPravila.dodajNaDomDialog(3, false, false))
    preveriEnako("dodaj na dom: ze na domu", false, PokrajinaPravila.dodajNaDomDialog(3, false, true))
    preveriEnako("dodaj na dom: ze vprasan", false, PokrajinaPravila.dodajNaDomDialog(3, true, false))
    preveriEnako("dodaj na dom: prvi zagon", false, PokrajinaPravila.dodajNaDomDialog(1, false, false))

    preveriEnako("zagon: takoj drugi blokiran", false, PokrajinaPravila.dovoljenZagon(1000L, 1100L))
    preveriEnako("zagon: po 1,5s dovoljen", true, PokrajinaPravila.dovoljenZagon(1000L, 2501L))
    preveriEnako("zagon: prvi vedno dovoljen", true, PokrajinaPravila.dovoljenZagon(0L, 1000L))

    val dvojniki = PokrajinaPravila.deduplicirajSpletne(listOf("com.google.android.youtube.tv", "splet:https://www.youtube.com/tv", "splet:https://ostalo.com"))
    preveriEnako("dedupliciraj: yt", listOf("com.google.android.youtube.tv", "splet:https://ostalo.com"), dvojniki)

    println("\n== pregled 2. 11. 2026 ==")
    preveriEnako("dedupliciraj: google.com ostane ob aplikaciji com.google.*", listOf("com.google.android.youtube.tv", "splet:https://news.google.com/"),
        PokrajinaPravila.deduplicirajSpletne(listOf("com.google.android.youtube.tv", "splet:https://news.google.com/")))
    preveriEnako("dedupliciraj: netflix", listOf("com.netflix.ninja"),
        PokrajinaPravila.deduplicirajSpletne(listOf("com.netflix.ninja", "splet:https://www.netflix.com/")))
    preveriEnako("dedupliciraj: podniz ni dovolj (tube v youtube)", listOf("com.google.android.youtube.tv", "splet:https://tube.si/"),
        PokrajinaPravila.deduplicirajSpletne(listOf("com.google.android.youtube.tv", "splet:https://tube.si/")))
    preveriEnako("varen rob privzeto 40 kot prej", 40, PokrajinaPravila.VAREN_ROB_DP)
    preveriEnako("varen rob pod mejo -> 40", 40, PokrajinaPravila.varenRob(0))
    preveriEnako("varen rob nad mejo -> 96", 96, PokrajinaPravila.varenRob(500))
    preveriEnako("varen rob vmes", 60, PokrajinaPravila.varenRob(60))
    preveriEnako("teden najvec 5 dni", 5, PokrajinaPravila.DNI_TEDNA)
    preveriEnako("plosck X ni meni", false, PokrajinaPravila.jeTipkaMenija(99))
    // Preverba TV 4. 11. 2026: Nazaj iz Aplikacij (gumb spodnje vrstice) - fokus na gumb, ne na zadnjo ploscico.
    val naZaslonu = setOf("dok:aplikacije", "splet:https://facebook.com")
    preveriEnako("vrnitev na gumb spodnje vrstice", "dok:aplikacije",
        PokrajinaPravila.oznakaFokusaPoVrnitvi("dok:aplikacije", { it in naZaslonu }, "splet:https://facebook.com"))
    preveriEnako("gumba ni vec: zadnja ploscica", "splet:https://facebook.com",
        PokrajinaPravila.oznakaFokusaPoVrnitvi("dok:link", { it in naZaslonu }, "splet:https://facebook.com"))
    preveriEnako("nic znanega: prva ploscica (null)", null,
        PokrajinaPravila.oznakaFokusaPoVrnitvi(null, { it in naZaslonu }, "com.izbrisana"))

    // Pregled lupe 5. 11. 2026.
    preveriEnako("(11) fokus v lupi ob odhodu: zadnja ploscica", "splet:https://facebook.com",
        PokrajinaPravila.oznakaObOdhodu("stran_https://rtvslo.si", true, "splet:https://facebook.com"))
    preveriEnako("(11) fokus v lupi brez zadnje ploscice: prva (null)", null,
        PokrajinaPravila.oznakaObOdhodu("cip_sintel", true, null))
    preveriEnako("(11) fokus na gumbu spodnje vrstice ostane", "dok:aplikacije",
        PokrajinaPravila.oznakaObOdhodu("dok:aplikacije", false, "splet:https://facebook.com"))
    preveriEnako("(9) brez tipke se fokus obnovi", true, PokrajinaPravila.obnoviFokus(true, false))
    preveriEnako("(9) po tipki uporabnika se fokus ne premakne", false, PokrajinaPravila.obnoviFokus(true, true))
    preveriEnako("(9) obnova ze koncana", false, PokrajinaPravila.obnoviFokus(false, false))
    // Tocka 28 (7. 11. 2026): tudi zaprta pilula je dosegljiva z daljincem (prej se je preskocila).
    preveriEnako("(28) DOL na zaprto, vidno pilulo", true, PokrajinaPravila.dolNaMini(false, true))
    preveriEnako("(28) skrit mini: DOL ne gre nanj", false, PokrajinaPravila.dolNaMini(false, false))
    preveriEnako("(10) odprt in viden mini", true, PokrajinaPravila.dolNaMini(true, true))

    // Pregled doma 5. 11. 2026.
    preveriEnako("dom (5) Meni, Nastavitve, rdeca, INFO koncajo premik", listOf(0, 0, 0, 0),
        listOf(82, 176, 183, 165).map { PokrajinaPravila.tipkaPremikanja(it) })
    preveriEnako("dom (5) GOR ostane brez premika (pogoltne se posebej)", null, PokrajinaPravila.tipkaPremikanja(19))
    val m = PokrajinaPravila.MIROVANJE_MS
    preveriEnako("dom (12) okno/lupa/premik: preverba se ne ponavlja", null,
        PokrajinaPravila.zamikPreverbeMirovanja(0L, 5 * m, m, zadrzano = true))
    preveriEnako("dom (12) rok mimo (predvajanje zadrzi zatemnitev): cez minuto, ne vsako sekundo", m,
        PokrajinaPravila.zamikPreverbeMirovanja(0L, 5 * m, m, zadrzano = false))
    preveriEnako("dom (12) do roka", 20_000L, PokrajinaPravila.zamikPreverbeMirovanja(0L, 40_000L, m, zadrzano = false))
    preveriEnako("dom (12) vsaj 1 s", 1_000L, PokrajinaPravila.zamikPreverbeMirovanja(0L, m - 10L, m, zadrzano = false))
    preveriEnako("dom (10) razdelki iz shrambe", listOf("com.netflix.ninja", "splet:https://rtvslo.si"),
        PokrajinaPravila.brezRazdelkov(listOf("razdelek:mediji", "com.netflix.ninja", "razdelek:link", "splet:https://rtvslo.si")))
    preveriEnako("dom (7) prvi, ki sprejme fokus (napis preskoci)", 1, PokrajinaPravila.prviZaFokus(listOf(false, true, true)))
    preveriEnako("dom (7) nobenega", -1, PokrajinaPravila.prviZaFokus(listOf(false)))
    preveriEnako("dom (15) polna plosca: ikona 64 dp kot prej", 64, PokrajinaPravila.velikostIkonePloscice(118, 18))
    // Ime (13 sp, 1,3x pisava ~ 23 dp) mora na vsaki visini plosce (72-118 dp) ostati cele v plosci.
    for (imeDp in listOf(18, 23)) for (h in PokrajinaPravila.NAJNIZJA_PLOSCA_DP..PokrajinaPravila.VISINA_PLOSCE_DP) {
        val ikona = PokrajinaPravila.velikostIkonePloscice(h, imeDp)
        if (ikona + 26 + imeDp > h) preveriEnako("dom (15) ime ni obrezano pri $h dp (ime $imeDp dp)", true, false)
    }
    println("  ok  dom (15) ime cele na vseh visinah plosce")

    // Preverba TV 5. 11. 2026 (N1): okno po dolgem OK pozre ponovitve in spust; nov pritisk ali druga tipka velja.
    val dolgi = PokrajinaPravila.DolgiOk()
    preveriEnako("N1 ponovitev drzanega OK se pozre", true, dolgi.pozre(jeOk = true, dol = true, ponovitev = 3))
    preveriEnako("N1 spust drzanega OK se pozre", true, dolgi.pozre(jeOk = true, dol = false, ponovitev = 0))
    preveriEnako("N1 nov pritisk OK velja", false, dolgi.pozre(jeOk = true, dol = true, ponovitev = 0))
    preveriEnako("N1 spust novega pritiska velja", false, dolgi.pozre(jeOk = true, dol = false, ponovitev = 0))
    val dolgi2 = PokrajinaPravila.DolgiOk()
    preveriEnako("N1 smerna tipka velja", false, dolgi2.pozre(jeOk = false, dol = true, ponovitev = 0))
    preveriEnako("N1 po drugi tipki OK spet velja", false, dolgi2.pozre(jeOk = true, dol = false, ponovitev = 0))
    preveriEnako("N1 prvi fokus: Premakni (neskodljiva)", 0, PokrajinaPravila.prviFokusMenija(listOf(false, false, true)))
    preveriEnako("N1 prvi fokus: preskoci Odstrani", 1, PokrajinaPravila.prviFokusMenija(listOf(true, false)))
    preveriEnako("N1 samo Odstrani (USB): fokus na Preklici", -1, PokrajinaPravila.prviFokusMenija(listOf(true)))
    // N4: DOL iz lupe na izvorno ploscico, ce je se vidna.
    preveriEnako("N4 DOL na izvorno ploscico", "com.netflix.ninja", PokrajinaPravila.dolIzLupe("com.netflix.ninja") { true })
    preveriEnako("N4 izvorna ni vec vidna", null, PokrajinaPravila.dolIzLupe("com.netflix.ninja") { false })
    preveriEnako("N4 brez izvorne", null, PokrajinaPravila.dolIzLupe(null) { true })

    // Lastnik 8. 11. 2026: meni ploscice je po padcu zagnane aplikacije ostal odprt brez fokusa (Nazaj ni deloval).
    preveriEnako("meni odprt, fokus na glavnem oknu = sirota", true, PokrajinaPravila.meniBrezFokusa(true, true))
    preveriEnako("meni odprt s svojim fokusom ni sirota", false, PokrajinaPravila.meniBrezFokusa(false, true))
    preveriEnako("brez menija ni sirote", false, PokrajinaPravila.meniBrezFokusa(true, false))

    // Revizija RAM/CPU 8. 11. 2026 (#3): po neuspelem poskusu vremena najvec vsakih 5 min, ne vsako minuto.
    val ura = 100L * 60 * 60 * 1000
    preveriEnako("vreme: brez zapisa in brez poskusa gre", true, VremePravila.osvezi(0L, ura))
    preveriEnako("vreme: neuspel poskus pred 1 min zadrzi", false, VremePravila.osvezi(0L, ura, ura - 60_000L))
    preveriEnako("vreme: neuspel poskus pred 5 min spusti", true, VremePravila.osvezi(0L, ura, ura - VremePravila.PONOVNI_POSKUS_MS))
    preveriEnako("vreme: svez zapis zadrzi ne glede na poskus", false, VremePravila.osvezi(ura - 60_000L, ura, 0L))
    preveriEnako("vreme: star zapis in star poskus gre", true, VremePravila.osvezi(ura - VremePravila.OSVEZI_MS, ura, ura - VremePravila.OSVEZI_MS))
    preveriEnako("vreme: ura nazaj (poskus v prihodnosti) ne zadrzi", true, VremePravila.osvezi(0L, ura, ura + 60_000L))

    if (napak == 0) println("PokrajinaPravilaTest: OK") else { println("Napak: $napak"); System.exit(1) }
}
