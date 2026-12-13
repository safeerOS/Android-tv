package si.safeer.tv.os

fun main() {
    val p = PredvajalnikPravila
    // Najdba C1: po Domov/vrnitvi se video nadaljuje, ne zacne od 0.
    check(p.polozajPoVrnitvi(120_000, 3_600_000) == 120_000L) { "sredina: nadaljuj" }
    check(p.polozajPoVrnitvi(0, 3_600_000) == 0L && p.polozajPoVrnitvi(-1, 0) == 0L) { "brez polozaja: 0" }
    check(p.polozajPoVrnitvi(3_598_000, 3_600_000) == 0L) { "tik pred koncem: od zacetka" }
    check(p.polozajPoVrnitvi(50_000, 0) == 50_000L) { "neznano trajanje: polozaj ostane" }
    // Najdba C20: kratek medij, preskok nazaj ne sme dati negativnega cilja.
    check(p.ciljPremika(100, 10_000, 300) == 0L) { "medij < 500 ms: cilj 0, ne -200" }
    check(p.ciljPremika(5_000, -10_000, 60_000) == 0L) { "preskok pred zacetek: 0" }
    check(p.ciljPremika(5_000, 10_000, 60_000) == 15_000L) { "navaden preskok" }
    check(p.ciljPremika(59_000, 10_000, 60_000) == 59_500L) { "preskok ob koncu: trajanje - 500" }
    check(p.ciljPremika(5_000, 10_000, 0) == 15_000L) { "neznano trajanje" }
    println("PredvajalnikPravilaTest: ok")
}
