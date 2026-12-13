package si.safeer.tv

/** Obnova zavihka po smrti izrisovalnika (pregled 2.1.241, A6). */
fun main(args: Array<String>) {
    val p = ObnovaPoSmrtiPravila
    // Aktivni zavihek: fokus na novem pogledu, zgodovina iz starega pogleda, stran se nalozi enkrat.
    val a = p.odlocitev(bilAktiven = true, ponovitev = false)
    check(a.fokus && a.zgodovinaIzStarega && !a.pocistiShranjeno)
    // Ista stran je pogled ubila ze zadnjic: domaca stran, zgodovine ne obnavljamo (sicer se stran spet nalozi in zanka).
    val ap = p.odlocitev(bilAktiven = true, ponovitev = true)
    check(ap.fokus && !ap.zgodovinaIzStarega)
    // Ozadni zavihek: brez fokusa, shranjeno stanje (restoreState nalozi stran, ki je podrla izrisovalnik) se zavrze.
    val o = p.odlocitev(bilAktiven = false, ponovitev = false)
    check(!o.fokus && o.pocistiShranjeno && !o.zgodovinaIzStarega)
    val op = p.odlocitev(bilAktiven = false, ponovitev = true)
    check(op.pocistiShranjeno && !op.fokus)
    // (b) prazen restoreState (seznam brez vnosov ali null) -> loadUrl; (c) domaca stran, ki se sesuje, ne vodi v zanko.
    check(p.trebaNaloziti(null) && p.trebaNaloziti(0) && !p.trebaNaloziti(3))
    val D = "https://domaca.si/"; val P = "about:blank"
    check(p.cilj("https://a.si/", false, D, P) == "https://a.si/")
    check(p.cilj("https://a.si/", true, D, P) == D)
    check(p.cilj("", false, D, P) == D && p.cilj(P, false, D, P) == D)
    check(p.cilj(D, true, D, P) == P)   // domaca se je sesula ze drugic: ne nalagaj je spet
    check(p.cilj(P, true, D, P) == P)
    // Staticno: TabManager.obnoviPoSmrti ne odstrani skritih pojavnih oken, ne zapise surovega naslova in uporabi pravila.
    val src = java.io.File(args.getOrNull(0) ?: error("pot do src/main/kotlin"))
    val tm = java.io.File(src, "si/safeer/tv/TabManager.kt").readText()
    val z = tm.indexOf("private fun obnoviPoSmrti(")
    check(z >= 0)
    val telo = tm.substring(z, tm.indexOf("\n    }\n", z))
    check(!telo.contains("removeAllViews"))
    check(!telo.contains("naslov.take(60)") && telo.contains("Zasebno.zaDnevnik(naslov)"))
    check(telo.contains("ObnovaPoSmrtiPravila.cilj(") && telo.contains("trebaNaloziti("))
    println("ObnovaPoSmrtiPravilaTest: OK")
}
