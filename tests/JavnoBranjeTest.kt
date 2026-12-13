package si.safeer.tv.os

import java.io.ByteArrayInputStream
import java.io.IOException

/** Pregled D1, najdba 18 (odlocitev lastnika): javni viri z mejami, preusmeritve samo https in nikoli na zasebne naslove. */
private fun lazna(vararg koraki: Pair<String, JavnoBranje.Odgovor>) =
    JavnoBranje.Odpri { n, _, _ -> koraki.firstOrNull { it.first == n }?.second ?: error("nepricakovan klic $n") }

private fun preusmeri(l: String) = JavnoBranje.Odgovor(302, mapOf("location" to l))
private fun ok(s: String) = JavnoBranje.Odgovor(200, emptyMap(), ByteArrayInputStream(s.toByteArray()))
private fun zavrnjeno(f: () -> Unit): Boolean = try { f(); false } catch (_: IOException) { true }

fun main() {
    // https -> https: sledimo.
    val a = JavnoBranje.odpri("https://a.example/x", 1000, povezava = lazna("https://a.example/x" to preusmeri("https://b.example/y"), "https://b.example/y" to ok("zdravo")))
    check(a.beri() == "zdravo")
    // https -> http: ne.
    check(zavrnjeno { JavnoBranje.odpri("https://a.example/x", 1000, povezava = lazna("https://a.example/x" to preusmeri("http://b.example/y"))) }) { "https->http" }
    // Na zasebne naslove: ne (IP, zanka, enojno ime).
    for (z in listOf("https://192.168.1.5/", "https://10.0.0.5/x", "https://127.0.0.1/", "https://nas/x", "https://localhost/x"))
        check(zavrnjeno { JavnoBranje.odpri("https://a.example/x", 1000, povezava = lazna("https://a.example/x" to preusmeri(z), z to ok("tajno"))) }) { "zasebni: $z" }
    // Zacetni naslov http ali zaseben: ne.
    check(zavrnjeno { JavnoBranje.odpri("http://a.example/", 1000, povezava = lazna()) })
    check(zavrnjeno { JavnoBranje.odpri("https://192.168.1.2/", 1000, povezava = lazna()) })
    // Najvec 3 skoki.
    val zanka = lazna("https://a.example/0" to preusmeri("https://a.example/1"), "https://a.example/1" to preusmeri("https://a.example/2"),
        "https://a.example/2" to preusmeri("https://a.example/3"), "https://a.example/3" to preusmeri("https://a.example/4"), "https://a.example/4" to ok("daleč"))
    check(zavrnjeno { JavnoBranje.odpri("https://a.example/0", 1000, povezava = zanka) }) { "4 skoki" }
    // Meja velikosti: radodarna, a obstaja.
    val velik = JavnoBranje.Odgovor(200, emptyMap(), ByteArrayInputStream(ByteArray(2000)))
    check(velik.beri(1000) == null) { "prevelik odgovor" }
    check(JavnoBranje.Odgovor(200, emptyMap(), ByteArrayInputStream(ByteArray(1000))).beri(1000)?.length == 1000)
    check(JavnoBranje.NAJVEC_BAJTOV >= 8L * 1024 * 1024)
    println("JavnoBranjeTest: OK")
}
