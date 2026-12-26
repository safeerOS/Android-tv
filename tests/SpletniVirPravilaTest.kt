package si.safeer.tv.os

import java.io.ByteArrayInputStream
import java.io.File

private var stevilo = 0
private fun preveri(pogoj: Boolean, sporocilo: String) { check(pogoj) { sporocilo }; stevilo++ }

/** Pregled TV 242 (D3): popravki cistih pravil spletnega vira. */
fun main(args: Array<String>) {
    val P = SpletniVirPravila
    // #1: \b v navadnem nizu je backspace; kakovost HD/SD se ni nikoli prepoznala.
    preveri(P.kakovost("film hd") == 720, "1: HD brez 720 je 720")
    preveri(P.kakovost("film sd") == 480, "1: SD brez 480 je 480")
    preveri(P.kakovost("shd") == 0 && P.kakovost("hdr") == 0, "1: hd/sd samo kot cela beseda")
    preveri(P.kakovost("film 720p") == 720 && P.kakovost("film 4k") == 2160 && P.kakovost("x") == 0, "1: ostale stopnje")
    // #2: co.uk ni domena
    preveri(P.domena("a.example.co.uk") == "example.co.uk", "2: co.uk")
    preveri(P.domena("b.drugo.co.uk") == "drugo.co.uk", "2: dva vira na co.uk se ne mešata")
    preveri(P.domena("x.example.com.au") == "example.com.au", "2: com.au")
    preveri(P.domena("cdn.example.com") == "example.com" && P.domena("example.com") == "example.com", "2: navadna domena")
    preveri(P.domena("192.0.2.7") == "192.0.2.7" && P.domena("localhost") == "localhost", "2: IP in localhost cel")
    // #4/#12: omejeno branje
    val veliko = ByteArray(5_000_000) { 65 }
    preveri(P.beriDo(ByteArrayInputStream(veliko), 1_000).size == 1_000, "4: najvec meja bajtov")
    preveri(P.beriDo(ByteArrayInputStream(ByteArray(10) { 66 }), 1_000).size == 10, "4: kratek odgovor cel")
    // #15: visina ikone nikoli 0
    preveri(P.visinaIkone(256, 4000, 10) == 1, "15: sirok pas dobi visino 1")
    preveri(P.visinaIkone(256, 100, 100) == 256, "15: kvadrat")
    // Vir: SpletniVir res uporablja pravila
    val os = File(args.firstOrNull() ?: ".", "si/safeer/tv/os")
    val vir = File(os, "SpletniVir.kt").readText()
    preveri("SpletniVirPravila.kakovost(vse)" in vir, "1: ocenaKandidata uporablja pravilo")
    preveri("SpletniVirPravila.domena(" in vir, "2: domena() uporablja pravilo")
    preveri("SpletniVirPravila.beriDo(" in vir && ".readText().take(1_000_000)" !in vir, "4: beri() bere omejeno")
    preveri("SpletniVirPravila.beriDo(" in File(os, "TmdbDodatek.kt").readText(), "12: TMDB bere omejeno")
    preveri("SpletniVirPravila.visinaIkone(" in File(os, "SpletneAplikacije.kt").readText(), "15: ikona uporablja pravilo")
    // Kanal YouTuba ni posnetek: odprl se je kot film s crno sliko, ki se nikoli ne zacne (WP28 S, 26. 12. 2026, iskanje »Sintel«).
    for (h in listOf("https://m.youtube.com/channel/UC0123456789012345678901", "https://m.youtube.com/@Sintel", "https://www.youtube.com/@Sintel/videos",
        "https://youtube.com/c/Sintel/", "https://m.youtube.com/user/Sintel?app=m", "https://m.youtube.com/@livefilm"))
        preveri(!P.predvajljivZadetek(h), "kanal ni zadetek: $h")
    for (h in listOf("https://m.youtube.com/watch?v=eRsGyueVLvQ&pp=x", "https://m.youtube.com/watch?v=eRsGyueVLvQ&list=PL0123456789", "https://www.youtube.com/shorts/eRsGyueVLvQ",
        "https://youtu.be/eRsGyueVLvQ", "https://www.youtube.com/live/eRsGyueVLvQ", "https://www.youtube.com/@Sintel/live", "https://www.youtube.com/playlist?list=PL0123456789",
        "https://music.youtube.com/watch?v=eRsGyueVLvQ", "https://music.youtube.com/channel/UC0123456789012345678901", "https://music.youtube.com/browse/MPREb_0123",
        "https://peertube.example/w/abc", "https://example.com/@film", "https://notyoutube.com/@film"))
        preveri(P.predvajljivZadetek(h), "posnetek, seznam in drug vir ostanejo: $h")
    preveri(".filter { SpletniVirPravila.predvajljivZadetek(it.optString(\"h\")) }" in vir.substringAfter("private fun pretvori(").substringBefore("\n    }\n"), "pretvori() izpusti kanale")
    println("SpletniVirPravilaTest: OK ($stevilo preverb)")
}
