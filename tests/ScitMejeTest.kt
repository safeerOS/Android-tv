// F3 (29. 11. 2026): meja mest za cakajoce poizvedbe na domeno (enako kot Linux core/os_scit.py). tests/run_scit_tests.sh
package si.safeer.tv.scit

import java.io.File
import kotlin.system.exitProcess

private var padloMeje = 0

private fun preveriMeje(pogoj: Boolean, opis: String) {
    if (pogoj) println("OK   $opis") else { padloMeje++; println("PADE $opis") }
}

fun main(args: Array<String>) {
    val M = ScitMeje
    preveriMeje(M.kljucDomene("a.b.example.com") == "example.com", "kljuc: zadnji dve oznaki")
    preveriMeje(M.kljucDomene("www.Example.COM.") == "example.com", "kljuc: male crke, brez koncne pike")
    preveriMeje(M.kljucDomene("a.bbc.co.uk") == "bbc.co.uk", "kljuc: co.uk ima tri oznake")
    preveriMeje(M.kljucDomene("x.firma.com.si") == "firma.com.si", "kljuc: com.si ima tri oznake")
    preveriMeje(M.kljucDomene("localhost") == "localhost" && M.kljucDomene("") == "", "kljuc: ena oznaka in prazno ime")
    // Prazen Scit: domena sme do NAJVEC_NA_DOMENO.
    preveriMeje(M.sme(M.NAJVEC_NA_DOMENO - 1, 100, 1024), "ni polno: domena pod mejo sme")
    preveriMeje(!M.sme(M.NAJVEC_NA_DOMENO, 100, 1024), "ni polno: domena na meji ne sme")
    // Polno (75 %): stroga meja.
    val polno = (1024 * M.POLNO_DELEZ).toInt()
    preveriMeje(M.sme(M.NAJVEC_NA_DOMENO_POLNO - 1, polno, 1024), "polno: domena pod strogo mejo sme")
    preveriMeje(!M.sme(M.NAJVEC_NA_DOMENO_POLNO, polno, 1024), "polno: domena na strogi meji ne sme")
    preveriMeje(M.sme(M.NAJVEC_NA_DOMENO_POLNO - 1, polno - 1, 1024) && M.sme(M.NAJVEC_NA_DOMENO - 1, polno - 1, 1024), "tik pod 75 %: se velja siroka meja")
    // Simulacija poplave: ena domena poskusa 1024 poizvedb, druge domene potem se pridejo na vrsto.
    var skupaj = 0; var poplava = 0
    repeat(1024) { if (M.sme(poplava, skupaj, 1024)) { poplava++; skupaj++ } }
    preveriMeje(poplava == M.NAJVEC_NA_DOMENO, "poplava ene domene zasede najvec $poplava = NAJVEC_NA_DOMENO")
    var druge = 0
    repeat(200) { if (skupaj < 1024 && M.sme(0, skupaj, 1024)) { druge++; skupaj++ } }
    preveriMeje(druge == 200, "po poplavi druge domene dobijo mesta ($druge od 200)")
    // Storitev mora mejo res uporabiti (ScitStoritev je odvisna od Androida: preverba izvorne kode).
    val storitev = File(args[0], "si/safeer/tv/scit/ScitStoritev.kt").readText()
    val dodeli = storitev.substringAfter("private fun dodeliId(").substringBefore("/** Poslji cakajoco")
    preveriMeje(dodeli.contains("ScitMeje.sme(naDomeno, cakajoce.size, NAJVEC_CAKAJOCIH)"), "dodeliId uporablja ScitMeje.sme")
    preveriMeje(storitev.contains("val domena: String = ScitMeje.kljucDomene(q.ime)"), "Cakajoca hrani kljuc domene (enkrat izracunan)")
    if (padloMeje > 0) { println("ScitMeje: $padloMeje padloMeje"); exitProcess(1) }
    println("ScitMeje: vse v redu")
}
