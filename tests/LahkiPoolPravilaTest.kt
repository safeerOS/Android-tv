package si.safeer.tv.os

/** Zunanji pregled 3. 11. 2026: v procesu najvec en WebView, ob predvajanju Media3 nobenega ([LahkiPoolPravila]). */
fun main() {
    val P = LahkiPoolPravila
    check(!P.obdrziObNativnem(lahkaStranIgra = false)) { "polni pogon ali nic: pogled poola stran" }
    check(P.obdrziObNativnem(lahkaStranIgra = true)) { "LahkaStran igra v pogledu poola" }
    check(P.smeNajeti(zasedenPriDrugem = false, polniPogonIgra = false))
    check(!P.smeNajeti(zasedenPriDrugem = false, polniPogonIgra = true)) { "med polnim pogonom ne najemamo" }
    check(!P.smeNajeti(zasedenPriDrugem = true, polniPogonIgra = false))
    check(P.koncajIzrisovalnik(zivih = 0, api = 30))
    check(!P.koncajIzrisovalnik(zivih = 1, api = 30))
    check(!P.koncajIzrisovalnik(zivih = 0, api = 28)) { "Android 9 nima WebViewRenderProcess" }
    // Pregled D1, najdba 5: pool brise samo piskotke, ki jih je naredil sam; prijavljenega izvora ne odjavi.
    check(P.izvor("https://primer.example/pot?x=1") == "https://primer.example" && P.izvor("http://a.example:8080/x") == "http://a.example:8080")
    check(P.izvor("https://a.example:443/") == "https://a.example" && P.izvor("ftp://a.example/") == null && P.izvor(null) == null)
    check(P.imenaPiskotkov("sid=1; tema=temna;  x") == setOf("sid", "tema", "x") && P.imenaPiskotkov(null).isEmpty())
    check(P.piskotkiZaBrisanje(setOf("sid"), setOf("sid", "sledilec")) == setOf("sledilec")) { "prijavni piskotek sid ostane" }
    check(P.piskotkiZaBrisanje(emptySet(), setOf("a", "b")) == setOf("a", "b"))
    check(P.piskotkiZaBrisanje(null, setOf("sid")).isEmpty()) { "izvora ob zacetku nismo videli: ne brisemo" }
    check(P.smeBrisatiShrambo(emptySet()) && !P.smeBrisatiShrambo(setOf("sid")) && !P.smeBrisatiShrambo(null))
    println("LahkiPoolPravilaTest: OK")
}
