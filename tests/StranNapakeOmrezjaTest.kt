package si.safeer.tv

/** Stran napake omrezja (pregled 2.1.241, C6): slovenska stran z »Poskusi znova«, brez vpisa v zgodovino. */
fun main(args: Array<String>) {
    val p = StranNapakeOmrezja
    // Kode WebViewClient.ERROR_*: HOST_LOOKUP -2, CONNECT -6, IO -7, TIMEOUT -8.
    check(p.razlog(-2) == StranNapakeOmrezja.Razlog.DNS)
    check(p.razlog(-6) == StranNapakeOmrezja.Razlog.POVEZAVA)
    check(p.razlog(-7) == StranNapakeOmrezja.Razlog.POVEZAVA)
    check(p.razlog(-8) == StranNapakeOmrezja.Razlog.CAS)
    // Prekinjeno nalaganje (-1 neznano), shema, datoteka, TLS (drugo pravilo): brez nase strani.
    check(p.razlog(-1) == null && p.razlog(-10) == null && p.razlog(-14) == null && p.razlog(-11) == null)
    // Samo glavni okvir http(s).
    check(p.pokazi(-2, glavniOkvir = true, url = "https://primer.si/x"))
    check(!p.pokazi(-2, glavniOkvir = false, url = "https://primer.si/x"))
    check(!p.pokazi(-2, glavniOkvir = true, url = "file:///x"))
    check(!p.pokazi(-1, glavniOkvir = true, url = "https://primer.si/"))
    // Naslov strani napake in nazaj do naslova.
    val url = "https://primer.si/pot?a=1&b=2"
    val s = p.naslovStrani(url)!!
    check(p.jeStran(s) && p.jeStran(p.STRAN_URL) && !p.jeStran("safeer://napaka-omrezja-x") && !p.jeStran(null))
    check(p.blokiraniNaslov(s) == url)
    check(p.javniNaslov(s) == url && p.javniNaslov("https://a.si/") == "https://a.si/")
    check(p.naslovStrani("javascript:alert(1)") == null && p.naslovStrani("file:///etc/passwd") == null)
    check(p.blokiraniNaslov(p.STRAN_URL + "?u=javascript%3Aalert(1)") == null)
    // Gumb »Poskusi znova« nosi naslov; sprejme samo http(s).
    val ponovi = p.ponoviNaslov(url)!!
    check(p.jePonovi(ponovi) && !p.jePonovi(s) && p.ponovniNaslov(ponovi) == url)
    check(p.ponovniNaslov(p.PONOVI_URL + "?u=javascript%3Aalert(1)") == null)
    // V zgodovino ne gre ne stran napake ne naslov, ki je napako povzrocil.
    check(!p.vZgodovino(s, null))
    check(!p.vZgodovino(url, url))
    check(p.vZgodovino(url, "https://druga.si/"))
    check(p.vZgodovino(url, null))
    // HTML: kodiran, en gumb, gumb vodi na ponovni poskus, besedilo v jeziku.
    val b = SslNapaka.Barve("#090D15", "#101821", "#F0F4F3", "#B0BDC4", "#F2B45C", "#29333D", "#57D6AD", "#101821")
    val zlo = "https://a.si/\"><script>alert(1)</script>"
    val html = p.html("Strani ni mogoče odpreti", "Povezava s stranjo a.si ni uspela", "Razlog", "Poskusi znova", "a.si", zlo, "sl", b)
    check(!html.contains("<script>alert(1)"))
    check(Regex("<button").findAll(html).count() == 1)
    val dober = p.html("Strani ni mogoče odpreti", "Povezava s stranjo a.si ni uspela", "Razlog", "Poskusi znova", "a.si", url, "sl", b)
    check(dober.contains("location.href='" + p.ponoviNaslov(url) + "'") && dober.contains("Poskusi znova"))
    // Generacijski zeton (C6): stran napake, nalozena po novi navigaciji, ne sme povoziti nove strani.
    val z = StranNapakeOmrezja.Zeton()
    val t1 = z.nova()
    check(z.veljaven(t1))
    val t2 = z.nova()
    check(!z.veljaven(t1) && z.veljaven(t2))
    // Staticno: pogled zeton poveca ob vsaki navigaciji in ga preveri pred nalaganjem strani napake.
    val cev = java.io.File(args.getOrNull(0) ?: error("pot do src/main/kotlin"), "si/safeer/tv/ChromiumEngineView.kt").readText()
    val k = cev.indexOf("private fun prikaziNapakoOmrezja(")
    check(k >= 0 && cev.substring(k, cev.indexOf("\n    }\n", k)).contains("veljaven("))
    check(cev.contains("napakaZeton.nova()"))
    println("StranNapakeOmrezjaTest: OK")
}
