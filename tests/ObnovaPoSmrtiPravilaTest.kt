package si.safeer.tv

/** Obnova zavihka po smrti izrisovalnika (pregled 2.1.241, A6). */
fun main() {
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
    println("ObnovaPoSmrtiPravilaTest: OK")
}
