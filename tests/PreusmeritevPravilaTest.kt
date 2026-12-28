package si.safeer.tv.os

private var stevilo = 0
private fun preveri(pogoj: Boolean, sporocilo: String) { check(pogoj) { sporocilo }; stevilo++ }

/** Neodvisni pregled 12. 11. 2026 (S1): skrivne glave dodatka ne smejo na tujega gostitelja. */
fun main() {
    val P = PreusmeritevPravila
    // Pregled popravkov 10. 12. 2026: drugi zapisi istega naslova ne smejo mimo zapore domacega omrezja.
    for (h in listOf("[0:0:0:0:0:0:0:1]", "[::0001]", "[::ffff:c0a8:101]", "[0:0:0:0:0:ffff:7f00:1]", "[fe80::1%25wlan0]",
            "127.1", "0x7f.0.0.1", "0177.0.0.1", "%31%32%37.0.0.1", "%31%39%32.168.1.1", "\uFF11\uFF12\uFF17.0.0.1"))
        preveri(ZasebniNaslovi.jeZasebenGostitelj(h), "zaseben: $h")
    // Nenavaden zapis ne sme dobiti zaupanja domacega izvora, kot cilj pa se vedno zavrne.
    for (u in listOf("http://0x08.8.8.8/x", "http://012.0.0.1/x"))
        preveri(P.naslednji(u, "http://192.168.1.1/") == null, "nenavaden izvor: $u")
    preveri(P.naslednji("http://192.168.1.5/x", "http://012.0.0.1/") == null, "nenavaden cilj")
    preveri(ZasebniNaslovi.jeZasebenGostitelj("012.0.0.1"), "osmiski zapis")
    for (h in listOf("[2606:4700::1111]", "[::ffff:808:808]", "8.8.8.8", "a.si", "1.pool.ntp.org"))
        preveri(!ZasebniNaslovi.jeZasebenGostitelj(h), "javen: $h")
    preveri(P.jePreusmeritev(302) && P.jePreusmeritev(307) && !P.jePreusmeritev(304) && !P.jePreusmeritev(200), "kode preusmeritev")
    preveri(P.naslednji("https://a.example/m.json", "/b/m.json") == "https://a.example/b/m.json", "relativen Location")
    preveri(P.naslednji("https://a.example/m.json", "https://b.example/x") == "https://b.example/x", "tuj gostitelj se razresi (glava ga ne dobi)")
    preveri(P.naslednji("https://a.example/m.json", "http://a.example/x") == null, "https -> http se ne sledi")
    preveri(P.naslednji("http://a.example/m.json", "https://a.example/x") == "https://a.example/x", "http -> https je dovoljeno")
    preveri(P.naslednji("https://a.example/", "file:///etc/passwd") == null, "shema file")
    preveri(P.naslednji("https://a.example/", "intent://x#Intent;end") == null, "shema intent")
    preveri(P.naslednji("https://a.example/", "https://u:p@b.example/") == null, "userinfo")
    preveri(P.naslednji("https://a.example/m.json", "http://192.168.1.1/x") == null && P.naslednji("https://a.example/", "https://127.0.0.1:8990/x") == null, "V-M2: javni gostitelj nas ne preusmeri v domace omrezje")
    preveri(P.naslednji("http://192.168.1.5/m.json", "http://192.168.1.9/x") == "http://192.168.1.9/x", "V-M2: zasebni dodatek sme v zasebno omrezje")
    preveri(P.naslednji("https://a.example/", null) == null && P.naslednji("https://a.example/", " ") == null, "brez Location")
    preveri(P.glavaSmeNaprej("https://a.example/m.json", "https://A.example/drugo"), "isti gostitelj")
    preveri(!P.glavaSmeNaprej("https://a.example/m.json", "https://b.example/m.json"), "drug gostitelj brez glave")
    preveri(!P.glavaSmeNaprej("https://a.example/m.json", "https://a.example:8443/m.json"), "druga vrata brez glave")
    preveri(!P.glavaSmeNaprej("https://a.example/m.json", "http://a.example/m.json"), "druga shema brez glave")
    // Suricode 28. 12.: piskotek WebView na domaci naslov samo, ce je tudi stran, ki sliko navaja, domaca (CSRF na usmerjevalnik).
    preveri(!P.smePiskotek("http://192.168.1.1/x", null) && !P.smePiskotek("http://127.0.0.1/x", "https://a.example/"), "piskotek ne v domace omrezje")
    preveri(P.smePiskotek("http://192.168.1.9/x.jpg", "http://192.168.1.9/"), "domaca stran sme s piskotkom na domaco sliko")
    preveri(P.smePiskotek("https://a.example/x.jpg", null), "javna slika dobi piskotek")
    println("PreusmeritevPravilaTest: OK ($stevilo preverb)")
}
