package si.safeer.tv.os

import si.safeer.tv.os.GlasPravila.Izid

/**
 * Preizkus [GlasPravila] (17. 12. 2026, lastnik: glasovno iskanje na tablici »ne naredi nic«): vsak izid sistemske
 * prepoznave govora mora imeti ali izvedeno iskanje ali vidno sporocilo; samo preklic uporabnika je tih.
 * Vrednosti kod so tiste iz RecognizerIntent (RESULT_OK = -1, RESULT_CANCELED = 0, RESULT_NO_MATCH = 1,
 * RESULT_CLIENT_ERROR = 2, RESULT_SERVER_ERROR = 3, RESULT_NETWORK_ERROR = 4, RESULT_AUDIO_ERROR = 5).
 */
fun main() {
    check(GlasPravila.izid(-1, listOf("sintel na TV")) == Izid.Isci("sintel na TV")) { "uspeh: isci prvi predlog" }
    check(GlasPravila.izid(-1, listOf("  ", "vreme")) == Izid.Isci("vreme")) { "prazni predlogi se preskocijo" }
    check(GlasPravila.izid(-1, emptyList()) == Izid.NiRazumel) { "OK brez besedila: ni razumel" }
    check(GlasPravila.izid(-1, null) == Izid.NiRazumel) { "OK brez seznama: ni razumel" }
    check(GlasPravila.izid(0, listOf("x")) == Izid.Preklic) { "preklic uporabnika je tih" }
    check(GlasPravila.izid(1, null) == Izid.NiRazumel) { "NO_MATCH" }
    check(GlasPravila.izid(4, null) == Izid.Omrezje) { "NETWORK_ERROR" }
    check(GlasPravila.izid(3, null) == Izid.Omrezje) { "SERVER_ERROR: kot omrezje" }
    check(GlasPravila.izid(5, null) == Izid.Mikrofon) { "AUDIO_ERROR" }
    check(GlasPravila.izid(2, null) == Izid.Napaka) { "CLIENT_ERROR" }
    check(GlasPravila.izid(99, null) == Izid.Napaka) { "neznana koda: napaka, ne tisina" }
    // Pregled 17. 12. 2026: drug program lahko kot prepoznavalnik vrne file:///..., ki bi ga brskalnik odprl; z glasom je dovoljeno samo iskanje ali spletni naslov.
    for (nevarno in listOf("file:///etc/passwd", "FILE:///x", "about:config", "javascript:alert(1)", "content://x/y", "data:text/html,a", "intent://x", "blob:abc", "  file:///x")) {
        check(' ' in GlasPravila.zaNavigacijo(nevarno)) { "shema brez spleta gre v iskanje: $nevarno" }
    }
    // Obvod: domaca stran brskalnika odreze besedilo do »?«, zato shema v repu ne sme preziveti nikjer v nizu.
    for (obvod in listOf("file:///android_asset/splet/splet.html?file:///etc/passwd", "x android_asset/brave_home?ABOUT:config", "a file:b", "midva javascript:1")) {
        val r = GlasPravila.zaNavigacijo(obvod)
        check(!Regex("(file|about|javascript|content|data|intent|blob):", RegexOption.IGNORE_CASE).containsMatchIn(r)) { "shema ostala v nizu: $obvod -> $r" }
    }
    check(GlasPravila.zaNavigacijo("profile: x") == "profile: x") { "beseda, ki se konca na shemo, ostane" }
    check(GlasPravila.zaNavigacijo("moj file:///x") == "moj file ///x") { "shema za besedo gre v iskanje" }
    check(GlasPravila.zaNavigacijo("youtube.com") == "youtube.com") { "domena ostane" }
    check(GlasPravila.zaNavigacijo("https://safeer.si") == "https://safeer.si") { "https ostane" }
    check(GlasPravila.zaNavigacijo("sintel na TV") == "sintel na TV") { "navadno besedilo ostane" }
    println("GlasPravilaTest: OK")
}
