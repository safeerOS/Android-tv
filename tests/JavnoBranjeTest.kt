package si.safeer.tv.os

import java.io.ByteArrayInputStream
import java.io.IOException

/** Pregled D1, najdba 18 (odlocitev lastnika): javni viri z mejami, preusmeritve samo https in nikoli na zasebne naslove. */
private fun lazna(vararg koraki: Pair<String, JavnoBranje.Odgovor>) =
    JavnoBranje.Odpri { n, _, _ -> koraki.firstOrNull { it.first == n }?.second ?: error("nepricakovan klic $n") }

private fun preusmeri(l: String) = JavnoBranje.Odgovor(302, mapOf("location" to l))
private fun ok(s: String) = JavnoBranje.Odgovor(200, emptyMap(), ByteArrayInputStream(s.toByteArray()))
private val JAVNI = { _: String -> listOf(byteArrayOf(8, 8, 8, 8)) }
private fun zavrnjeno(f: () -> Unit): Boolean = try { f(); false } catch (_: IOException) { true }

fun main() {
    // https -> https: sledimo.
    val a = JavnoBranje.odpri("https://a.example/x", 1000, razresi = JAVNI, povezava = lazna("https://a.example/x" to preusmeri("https://b.example/y"), "https://b.example/y" to ok("zdravo")))
    check(a.beri() == "zdravo")
    // https -> http: ne.
    check(zavrnjeno { JavnoBranje.odpri("https://a.example/x", 1000, razresi = JAVNI, povezava = lazna("https://a.example/x" to preusmeri("http://b.example/y"))) }) { "https->http" }
    // Na zasebne naslove: ne (IP, zanka, enojno ime).
    for (z in listOf("https://192.168.1.5/", "https://10.0.0.5/x", "https://127.0.0.1/", "https://nas/x", "https://localhost/x"))
        check(zavrnjeno { JavnoBranje.odpri("https://a.example/x", 1000, razresi = JAVNI, povezava = lazna("https://a.example/x" to preusmeri(z), z to ok("tajno"))) }) { "zasebni: $z" }
    // Zacetni naslov http ali zaseben: ne.
    check(zavrnjeno { JavnoBranje.odpri("http://a.example/", 1000, razresi = JAVNI, povezava = lazna()) })
    check(zavrnjeno { JavnoBranje.odpri("https://192.168.1.2/", 1000, razresi = JAVNI, povezava = lazna()) })
    // Najvec 3 skoki.
    val zanka = lazna("https://a.example/0" to preusmeri("https://a.example/1"), "https://a.example/1" to preusmeri("https://a.example/2"),
        "https://a.example/2" to preusmeri("https://a.example/3"), "https://a.example/3" to preusmeri("https://a.example/4"), "https://a.example/4" to ok("daleč"))
    check(zavrnjeno { JavnoBranje.odpri("https://a.example/0", 1000, povezava = zanka) }) { "4 skoki" }
    // Meja velikosti: radodarna, a obstaja.
    val velik = JavnoBranje.Odgovor(200, emptyMap(), ByteArrayInputStream(ByteArray(2000)))
    check(velik.beri(1000) == null) { "prevelik odgovor" }
    check(JavnoBranje.Odgovor(200, emptyMap(), ByteArrayInputStream(ByteArray(1000))).beri(1000)?.length == 1000)
    check(JavnoBranje.NAJVEC_BAJTOV >= 8L * 1024 * 1024)
    // IPTV (odlocitev lastnika): obstojeci vir http ali v domacem omrezju sme biti zacetni naslov, preusmeritev pa nikoli http/zasebna.
    check(JavnoBranje.odpri("http://tv.example/s.m3u", 1000, razresi = JAVNI, povezava = lazna("http://tv.example/s.m3u" to ok("m3u")), dovoliZacetek = true).beri() == "m3u")
    check(JavnoBranje.odpri("http://192.168.1.5/s.m3u", 1000, razresi = JAVNI, povezava = lazna("http://192.168.1.5/s.m3u" to ok("lan")), dovoliZacetek = true).beri() == "lan")
    check(JavnoBranje.odpri("http://tv.example/s", 1000, razresi = JAVNI, povezava = lazna("http://tv.example/s" to preusmeri("https://cdn.example/s"), "https://cdn.example/s" to ok("https")), dovoliZacetek = true).beri() == "https") { "http -> https" }
    check(zavrnjeno { JavnoBranje.odpri("https://tv.example/s", 1000, razresi = JAVNI, povezava = lazna("https://tv.example/s" to preusmeri("http://cdn.example/s")), dovoliZacetek = true) }) { "https -> http" }
    check(zavrnjeno { JavnoBranje.odpri("http://tv.example/s", 1000, razresi = JAVNI, povezava = lazna("http://tv.example/s" to preusmeri("https://192.168.1.9/s")), dovoliZacetek = true) }) { "zasebna preusmeritev" }
    check(zavrnjeno { JavnoBranje.odpri("ftp://tv.example/s", 1000, razresi = JAVNI, povezava = lazna(), dovoliZacetek = true) })
    // Neodvisni pregled 13. 12. 2026 (najdba 4): javno ime, ki se razresi na zasebni naslov, ne sme skozi (zacetek in preusmeritev).
    val zasebno = { _: String -> listOf(byteArrayOf(192.toByte(), 168.toByte(), 1, 5)) }
    check(zavrnjeno { JavnoBranje.odpri("https://a.example/x", 1000, razresi = zasebno, povezava = lazna("https://a.example/x" to ok("tajno"))) }) { "ime na 192.168.x" }
    check(zavrnjeno { JavnoBranje.odpri("https://a.example/x", 1000, razresi = { listOf(byteArrayOf(8, 8, 8, 8), byteArrayOf(10, 0, 0, 1)) }, povezava = lazna("https://a.example/x" to ok("t"))) }) { "eden od naslovov zaseben" }
    check(zavrnjeno { JavnoBranje.odpri("https://a.example/x", 1000, razresi = { if (it == "b.example") listOf(byteArrayOf(127, 0, 0, 1)) else listOf(byteArrayOf(8, 8, 8, 8)) },
        povezava = lazna("https://a.example/x" to preusmeri("https://b.example/y"), "https://b.example/y" to ok("t"))) }) { "preusmeritev na ime z zasebnim naslovom" }
    check(zavrnjeno { JavnoBranje.odpri("https://a.example/x", 1000, razresi = { throw java.net.UnknownHostException() }, povezava = lazna("https://a.example/x" to ok("t"))) }) { "ne razresi se" }
    // Zacetek IPTV (dovoliZacetek): domace omrezje je dovoljeno, kot doslej.
    check(JavnoBranje.odpri("http://192.168.1.9/s.m3u", 1000, dovoliZacetek = true, razresi = zasebno, povezava = lazna("http://192.168.1.9/s.m3u" to ok("m3u"))).koda == 200) { "IPTV zacetek ostane" }
    println("JavnoBranjeTest: OK")
}
