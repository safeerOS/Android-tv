package si.safeer.tv.os

/** Pregled D1, najdba 16: migracija zetona v sifriran zapis; ob neuspehu zeton ne ostane v besedilu. */
private class Pomnilnik : ZetonPravila.Shramba {
    val m = HashMap<String, String>()
    var pisanjeUspe = true
    override fun beri(kljuc: String) = m[kljuc]
    override fun pisi(kljuc: String, vrednost: String): Boolean { if (pisanjeUspe) m[kljuc] = vrednost; return pisanjeUspe }
    override fun odstrani(kljuc: String) { m.remove(kljuc) }
}
private class Obrnjena(var deluje: Boolean = true) : ZetonPravila.Sifra {
    override fun sifriraj(ime: String, besedilo: String) = if (deluje) "k1:$ime:" + besedilo.reversed() else null
    override fun desifriraj(ime: String, sifrat: String) = if (deluje && sifrat.startsWith("k1:$ime:")) sifrat.removePrefix("k1:$ime:").reversed() else null
}

fun main() {
    // Migracija: besedilo -> sifrat, staro izbrisano, zeton se bere.
    val a = Pomnilnik(); a.m["token"] = "tajni-zeton"
    check(ZetonPravila.preberi(a, Obrnjena(), "token", "token_k") == "tajni-zeton")
    check(a.m["token"] == null && a.m["token_k"]?.contains("tajni-zeton") == false) { "zeton ne sme ostati v besedilu: ${a.m}" }
    check(ZetonPravila.preberi(a, Obrnjena(), "token", "token_k") == "tajni-zeton") { "drugo branje iz sifrata" }
    // Sifrirni kljuc ne deluje: ponovna seznanitev, ne zeton v besedilu.
    val b = Pomnilnik(); b.m["token"] = "tajni-zeton"
    check(ZetonPravila.preberi(b, Obrnjena(deluje = false), "token", "token_k") == null)
    check(b.m.isEmpty()) { "ob neuspehu migracije ne ostane nic: ${b.m}" }
    // Pisanje na disk ne uspe.
    val c = Pomnilnik(); c.m["token"] = "tajni-zeton"; c.pisanjeUspe = false
    check(ZetonPravila.preberi(c, Obrnjena(), "token", "token_k") == null && !c.m.containsKey("token"))
    // Novo shranjevanje: sifrirano, brez starega zapisa; ob neuspehu false in nic v besedilu.
    val d = Pomnilnik(); d.m["token"] = "star"
    check(ZetonPravila.shrani(d, Obrnjena(), "token", "token_k", "nov") && d.m["token"] == null && d.m["token_k"]?.contains("nov") == false)
    val e = Pomnilnik()
    check(!ZetonPravila.shrani(e, Obrnjena(deluje = false), "token", "token_k", "nov") && e.m.isEmpty())
    // Preverba po zapisu: sifrat, ki ga ni mogoce prebrati nazaj, ni sprejet.
    val f = object : ZetonPravila.Sifra {
        override fun sifriraj(ime: String, besedilo: String) = "smeti"
        override fun desifriraj(ime: String, sifrat: String): String? = null
    }
    val g = Pomnilnik(); g.m["token"] = "tajni-zeton"
    check(ZetonPravila.preberi(g, f, "token", "token_k") == null && g.m.isEmpty()) { "preverba po zapisu: ${g.m}" }
    println("ZetonPravilaTest: OK")
}
