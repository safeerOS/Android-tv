package si.safeer.tv

import java.io.File
import si.safeer.tv.CiscenjePodatkovPravila.Opravilo as O

/** »Počisti zgodovino« počisti tudi piškotke in lokalno shrambo (pregled 2.1.241, B7); preizkus: tests/run_brskalnik_tests.sh. */
fun main(args: Array<String>) {
    val p = CiscenjePodatkovPravila
    check(p.PRIVZETO_TUDI_PODATKE)   // skupni TV: prijave ne smejo ostati po čiščenju
    val vse = p.opravila(tudiPodatke = true)
    check(vse == listOf(O.ZGODOVINA, O.PISKOTKI, O.LOKALNA_SHRAMBA, O.SERVICE_WORKERJI, O.CACHE_STORAGE, O.PREDPOMNILNIK))
    // izvedi: vrne opravila, ki niso uspela (false ali izjema); ostala se izvedejo do konca.
    val izvedena = ArrayList<O>()
    val neuspela = p.izvedi(true) { o -> izvedena.add(o); if (o == O.PISKOTKI) throw IllegalStateException("x"); o != O.PREDPOMNILNIK }
    check(neuspela == listOf(O.PISKOTKI, O.PREDPOMNILNIK) && izvedena == vse)
    check(p.izvedi(false) { true }.isEmpty())
    check(p.oznaka(O.PREDPOMNILNIK).isNotBlank())
    check(p.opravila(tudiPodatke = false) == listOf(CiscenjePodatkovPravila.Opravilo.ZGODOVINA))
    // Staticno: MainActivity ob potrditvi res pokliče Androidove čistilce.
    val src = File(args.getOrNull(0) ?: error("pot do src/main/kotlin"))
    val ma = File(src, "si/safeer/tv/MainActivity.kt").readText()
    val zac = ma.indexOf("private fun potrdiCiscenjeZgodovine()")
    check(zac >= 0)
    val telo = ma.substring(zac, ma.indexOf("\n    }\n", zac))
    check(telo.contains("removeAllCookies") && telo.contains("deleteAllData") && telo.contains("pocistiPredpomnilnik()"))
    check(telo.contains("CiscenjePodatkovPravila.izvedi(") && telo.contains("neuspela") && telo.contains("DELETE_BROWSING_DATA"))
    // Predpomnilnik: na vse zivi pogled, ne le aktivnega (spece zavihke zajame skupni predpomnilnik procesa; zapis omejitve v TabManager).
    val tm = File(src, "si/safeer/tv/TabManager.kt").readText()
    check(tm.contains("fun pocistiPredpomnilnik(): Boolean"))
    println("CiscenjePodatkovPravilaTest: OK")
}
