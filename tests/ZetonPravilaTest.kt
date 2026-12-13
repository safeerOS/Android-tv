package si.safeer.tv.os

/** Pregled D1, najdba 16: migracija zetona v sifriran zapis; ob neuspehu zeton ne ostane v besedilu. */
private class Pomnilnik : ZetonPravila.Shramba {
    val m = HashMap<String, String>()
    var pisanjeUspe = true
    override fun beri(kljuc: String) = m[kljuc]
    override fun pisi(kljuc: String, vrednost: String): Boolean { if (pisanjeUspe) m[kljuc] = vrednost; return pisanjeUspe }
    override fun odstrani(kljuc: String) { m.remove(kljuc) }
}
private class Obrnjena(var deluje: Boolean = true, var kaj: ZetonPravila.Napaka = ZetonPravila.Napaka.TRAJNA) : ZetonPravila.Sifra {
    override fun napaka() = kaj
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
        override fun napaka() = ZetonPravila.Napaka.TRAJNA
    }
    val g = Pomnilnik(); g.m["token"] = "tajni-zeton"
    check(ZetonPravila.preberi(g, f, "token", "token_k") == null && g.m.isEmpty()) { "preverba po zapisu: ${g.m}" }
    // 13. 12. 2026 (odlocitev lastnika): ZACASNA napaka ohrani seznanitev; trajna jo izbrise; uspeh pocisti staro mesto.
    val z = Pomnilnik(); z.m["token"] = "tajni-zeton"; val dn = ArrayList<String>(); ZetonPravila.dnevnik = { dn.add(it) }
    ZetonPravila.novZagon()
    check(ZetonPravila.preberi(z, Obrnjena(deluje = false, kaj = ZetonPravila.Napaka.ZACASNA), "token", "token_k") == "tajni-zeton") { "zacasna napaka: zeton se uporablja" }
    check(z.m["token"] == "tajni-zeton" && !z.m.containsKey("token_k")) { "zacasna napaka: ostane na starem mestu: ${z.m}" }
    check(dn.size == 1 && dn[0].contains("odlozena") && dn.none { it.contains("tajni-zeton") }) { "dnevnik brez zetona: $dn" }
    // Isti zagon: brez ponavljanja v zanki (stevec se ne poveca).
    check(ZetonPravila.preberi(z, Obrnjena(deluje = false, kaj = ZetonPravila.Napaka.ZACASNA), "token", "token_k") == "tajni-zeton" && z.m["token_odlozeno_k"] == null && z.m["token_k_odlozeno"] == "1")
    // Naslednji zagon: uspesen ponovni poskus pocisti staro mesto in stevec.
    ZetonPravila.novZagon()
    check(ZetonPravila.preberi(z, Obrnjena(), "token", "token_k") == "tajni-zeton")
    check(z.m["token"] == null && z.m["token_k_odlozeno"] == null && z.m["token_k"]?.contains("tajni-zeton") == false) { "uspeh pocisti: ${z.m}" }
    // Trije zagoni zapored odpovejo: ponovna seznanitev, zeton ne ostane v besedilu.
    val t = Pomnilnik(); t.m["token"] = "tajni-zeton"
    for (zagon in 1..2) { ZetonPravila.novZagon(); check(ZetonPravila.preberi(t, Obrnjena(deluje = false, kaj = ZetonPravila.Napaka.ZACASNA), "token", "token_k") == "tajni-zeton") { "zagon $zagon" } }
    ZetonPravila.novZagon()
    check(ZetonPravila.preberi(t, Obrnjena(deluje = false, kaj = ZetonPravila.Napaka.ZACASNA), "token", "token_k") == null && t.m.isEmpty()) { "po 3 zagonih: ${t.m}" }
    // Trajna napaka (privzeto): takoj izbrisano, brez odlaganja.
    val tr = Pomnilnik(); tr.m["token"] = "tajni-zeton"; ZetonPravila.novZagon()
    check(ZetonPravila.preberi(tr, Obrnjena(deluje = false, kaj = ZetonPravila.Napaka.TRAJNA), "token", "token_k") == null && tr.m.isEmpty())
    // Stevca ni mogoce zapisati: ni omejitve, zato trajna pot.
    val sz = Pomnilnik(); sz.m["token"] = "tajni-zeton"; sz.pisanjeUspe = false; ZetonPravila.novZagon()
    check(ZetonPravila.preberi(sz, Obrnjena(deluje = false, kaj = ZetonPravila.Napaka.ZACASNA), "token", "token_k") == null && !sz.m.containsKey("token"))
    // Razvrstitev napak (odlocitev lastnika 13. 12. 2026): brez besedila izjem; znana trajna -> trajna; neznana -> zacasna (omejeno).
    class RazveljavljenKljuc : Exception("x"); class Neznana(m: String, c: Throwable? = null) : Exception(m, c)
    val znak = { e: Throwable -> e is RazveljavljenKljuc }
    val brez: (Throwable) -> Boolean? = { null }
    check(ZetonPravila.razvrsti(RazveljavljenKljuc(), znak, brez) == ZetonPravila.Napaka.TRAJNA) { "razveljavljen kljuc" }
    check(ZetonPravila.razvrsti(Neznana("a", Neznana("b", RazveljavljenKljuc())), znak, brez) == ZetonPravila.Napaka.TRAJNA) { "znak v verigi vzrokov" }
    check(ZetonPravila.razvrsti(Neznana("Keystore je trajno razveljavljen"), znak, brez) == ZetonPravila.Napaka.ZACASNA) { "besedila izjem se ne razclenjuje" }
    check(ZetonPravila.razvrsti(null, znak, brez) == ZetonPravila.Napaka.ZACASNA) { "brez izjeme = neznano = zacasna" }
    check(ZetonPravila.razvrsti(Neznana("s"), znak) { false } == ZetonPravila.Napaka.TRAJNA) { "sistem (API 33+): ni zacasna" }
    check(ZetonPravila.razvrsti(Neznana("s"), znak) { true } == ZetonPravila.Napaka.ZACASNA) { "sistem (API 33+): zacasna" }
    // Neznana napaka: zagon 1 in 2 odlozi, zagon 3 brise; uspeh po odlozitvi pocisti staro mesto in stevec (preizkus zgoraj, zagon 1 do 3).
    // Pregled 13. 12. 2026 (najdba 2): neberljiv obstojec zapis - nov kljuc samo ob trajni napaki ali 3. zagonu.
    val nb = Pomnilnik(); nb.m["iptv_k"] = "k1:iptv_k:x"; ZetonPravila.novZagon()
    val neznana = Obrnjena(deluje = false, kaj = ZetonPravila.Napaka.ZACASNA)
    check(!ZetonPravila.smemObnoviti(nb, neznana, "iptv_k") && nb.m.containsKey("iptv_k")) { "1. zagon: zapis ostane" }
    check(!ZetonPravila.smemObnoviti(nb, neznana, "iptv_k") && nb.m["iptv_k_neberljivo"] == "1") { "isti zagon: brez stetja" }
    ZetonPravila.novZagon(); check(!ZetonPravila.smemObnoviti(nb, neznana, "iptv_k") && nb.m["iptv_k_neberljivo"] == "2") { "2. zagon" }
    ZetonPravila.novZagon(); check(ZetonPravila.smemObnoviti(nb, neznana, "iptv_k") && nb.m.isEmpty()) { "3. zagon: obnova, zapis in stevec izbrisana: ${nb.m}" }
    val tj = Pomnilnik(); tj.m["iptv_k"] = "k1:iptv_k:x"; ZetonPravila.novZagon()
    check(ZetonPravila.smemObnoviti(tj, Obrnjena(deluje = false, kaj = ZetonPravila.Napaka.TRAJNA), "iptv_k") && tj.m.isEmpty()) { "trajna: takoj" }
    println("ZetonPravilaTest: OK")
}
