package si.safeer.tv.link

/** Preizkus [KrogVrnitevPravila]: eno vprasanje na predlog, mir po zavrnitvi, omejeno stevilo. */
fun main() {
    val p = KrogVrnitevPravila<String>(); val t = 1_800_000_000_000L; val dan = KrogVrnitevPravila.MIR_PO_ZAVRNITVI_MS
    check(p.prejmi("x|h", "prvi", { 0L }, t)) { "nov predlog vprasa" }
    check(!p.prejmi("x|h", "drugi", { 0L }, t + 1)) { "isti predlog ne vprasa znova" }
    check(p.naslednji { true } == "drugi") { "velja zadnji zapis predloga" }
    p.odlocen("x|h"); check(p.naslednji { true } == null) { "odlocen predlog ne caka vec" }
    check(!p.prejmi("x|h", "tretji", { t }, t + dan - 1)) { "po Zavrni je dan mir" }
    check(p.prejmi("x|h", "tretji", { t }, t + dan)) { "naslednji dan sme vprasati" }
    check(!p.prejmi("q|h", "q", { t }, t + 10, odstranjenoOb = t - 5)) { "odstranitev pred zavrnitvijo miru ne konca" }
    check(p.prejmi("q|h", "q", { t }, t + 10, odstranjenoOb = t + 5)) { "nova odstranitev konca mir" }
    p.odlocen("q|h")
    for (i in 0 until 20) p.prejmi("y$i|h", "y$i", { 0L }, t + dan + 1 + i)
    var n = 0; while (true) { val a = p.naslednji { true } ?: break; p.odlocen(if (a == "tretji") "x|h" else "$a|h"); n++ }
    check(n == KrogProsnjaPravila.NAJVEC_CAKAJOCIH) { "zasipanje je omejeno: $n" }
    p.prejmi("z|h", "z", { 0L }, t); check(p.naslednji { false } == null && p.naslednji { true } == null) { "neveljaven predlog izgine" }
    val c = KrogVrnitevPravila.cistoIme("TV\n\n  Dovoli \u202Eigrod\u200B " + "x".repeat(100))
    check(c.length == 40 && c.startsWith("TV Dovoli igrod x") && '\n' !in c) { "ime ne sme premakniti gumbov: $c" }
    check(KrogVrnitevPravila.cistoIme("Dnevna soba 📺") == "Dnevna soba 📺" && KrogVrnitevPravila.cistoIme("\n\t").isEmpty()) { "obicajno ime ostane" }
    // Cas zavrnitve se bere pod kljucavnico: Zavrni (odlocen) med prejemom istega predloga pocaka in ga nato umakne.
    var zavrni: Thread? = null
    p.prejmi("h|h", "h", { zavrni = Thread { p.odlocen("h|h") }.also { it.start(); it.join(300) }; 0L }, t)
    zavrni!!.join(); check(p.naslednji { true } == null) { "zavrnjen predlog se vrne v vrsto" }
    println("KrogVrnitevPravilaTest: VSE V REDU")
}
