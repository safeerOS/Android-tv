package si.safeer.tv.os

/** Pocasen vir filma (lastnik 21. 12. 2026: »veliko zatikanja«): tok ne javi napake, film pa stoji. */
fun main() {
    val z = ZastojFilma()
    check(!z.menjaj(100_000)) { "film tece" }
    z.zacetek(100_000)
    check(!z.menjaj(114_000)) { "kratko polnjenje ni razlog" }
    check(z.menjaj(115_000)) { "15 s v enem kosu" }
    z.pocisti()
    // Vec kratkih postankov v treh minutah steje skupaj; vmesno predvajanje ne.
    z.zacetek(0); z.zacetek(3_000); z.konec(6_000)
    z.zacetek(60_000); z.konec(66_000)
    check(!z.menjaj(70_000)) { "12 s skupaj" }
    z.zacetek(100_000)
    check(z.menjaj(103_000)) { "15 s skupaj" }
    z.pocisti()
    z.zacetek(0); z.konec(14_000); z.zacetek(300_000)
    check(!z.menjaj(305_000)) { "star postanek ne steje vec" }
    z.pocisti(); check(!z.menjaj(400_000)) { "nov film: od zacetka" }
    // Po previjanju je cakanje pricakovano: prvi postanek ima 30 s odloga, naslednji spet nic.
    z.zacetek(400_000); z.previjanje(); z.zacetek(410_000)
    check(!z.menjaj(454_000)) { "44 s po previjanju" }
    check(z.menjaj(455_000)) { "45 s po previjanju" }
    z.previjanje(); z.zacetek(500_000); z.konec(520_000)
    check(!z.menjaj(520_000)) { "20 s po previjanju ne steje" }
    z.zacetek(530_000)
    check(z.menjaj(545_000)) { "naslednji postanek nima odloga" }
    // Previjanje med premorom: premor odloga ne porabi.
    z.previjanje(); z.zacetek(600_000); z.konec(601_000, premor = true); z.zacetek(700_000)
    check(!z.menjaj(744_000)) { "previjanje med premorom" }
    // Film po previjanju spet tece: odlog ne ostane za poznejsi zastoj.
    z.previjanje(); z.konec(800_000); z.zacetek(900_000)
    check(z.menjaj(915_000)) { "odlog se konca, ko film tece" }
    // Rezerva: najprej drug streznik, sicer prva po vrsti.
    val r = listOf("https://a.example/2", "https://b.example/1")
    check(ZastojFilma.rezerva("https://a.example/1", r) == 1)
    check(ZastojFilma.rezerva("https://c.example/1", r) == 0)
    check(ZastojFilma.rezerva("https://a.example/1", r.take(1)) == 0)
    check(ZastojFilma.rezerva("https://a.example/1", emptyList()) == -1)
    println("ZastojFilmaTest: OK")
}
