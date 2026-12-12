package si.safeer.tv

import java.io.File

/** »Počisti zgodovino« počisti tudi piškotke in lokalno shrambo (pregled 2.1.241, B7); preizkus: tests/run_brskalnik_tests.sh. */
fun main(args: Array<String>) {
    val p = CiscenjePodatkovPravila
    check(p.PRIVZETO_TUDI_PODATKE)   // skupni TV: prijave ne smejo ostati po čiščenju
    val vse = p.opravila(tudiPodatke = true)
    check(vse == listOf(CiscenjePodatkovPravila.Opravilo.ZGODOVINA, CiscenjePodatkovPravila.Opravilo.PISKOTKI, CiscenjePodatkovPravila.Opravilo.LOKALNA_SHRAMBA, CiscenjePodatkovPravila.Opravilo.PREDPOMNILNIK))
    check(p.opravila(tudiPodatke = false) == listOf(CiscenjePodatkovPravila.Opravilo.ZGODOVINA))
    // Staticno: MainActivity ob potrditvi res pokliče Androidove čistilce.
    val src = File(args.getOrNull(0) ?: error("pot do src/main/kotlin"))
    val ma = File(src, "si/safeer/tv/MainActivity.kt").readText()
    val zac = ma.indexOf("private fun potrdiCiscenjeZgodovine()")
    check(zac >= 0)
    val telo = ma.substring(zac, ma.indexOf("\n    }\n", zac))
    check(telo.contains("removeAllCookies") && telo.contains("deleteAllData") && telo.contains("clearCache(true)"))
    check(telo.contains("CiscenjePodatkovPravila.opravila("))
    println("CiscenjePodatkovPravilaTest: OK")
}
