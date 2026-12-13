package si.safeer.tv.os

import java.io.File

private var napak = 0

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) =
    if (pricakovano == dobljeno) println("  ok  $opis") else { napak++; println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno") }

private fun preveri(opis: String, pogoj: Boolean) = preveriEnako(opis, true, pogoj)

/**
 * Mreza Filmi/Serije (TV 2.1.242, lastnik 12. 12. 2026): veljavna je odlocitev 10. 11. 2026 (AGENTS.md), ne 28. 10. -
 * stroga mreza, rok dodatka = »ne vemo«, 3D ni »na voljo«, pri izbiri »samo dodatki Stremio« se Usenet in TorBox ne preverjata.
 * Pravila so cista; mesta uporabe v Androidu (Stremio, DomPreverjanje, GlasbaActivity) preveri izvorna koda (argument: src/main/kotlin).
 */
fun main(args: Array<String>) {
    println("Preizkus mreze medijskega centra (sklop 1, 2.1.242)")

    // (e) Samo dodatki Stremio: ne Usenet, ne debrid -> Usenet in TorBox se ne preverjata.
    preveriEnako("samo Stremio: Usenet ni izbran, debrida ni", true, MrezaPravila.samoStremio(usenetIzbran = false, debridAktiven = false))
    preveriEnako("Usenet izbran -> ni samo Stremio", false, MrezaPravila.samoStremio(usenetIzbran = true, debridAktiven = false))
    preveriEnako("debrid (TorBox) aktiven -> ni samo Stremio", false, MrezaPravila.samoStremio(usenetIzbran = false, debridAktiven = true))
    preveriEnako("Vsi viri (Usenet + debrid) -> ni samo Stremio", false, MrezaPravila.samoStremio(usenetIzbran = true, debridAktiven = true))

    // (a) Stroga mreza: naslov, ki ga ni mogoce predvajati, se ne prikaze; dokaz zahtevamo samo, kjer smemo preverjati.
    preveriEnako("stroga: naslovi so, preverjati smemo, brez filtra vira", true, MrezaPravila.stroga(naslovov = 40, smemPreverjati = true, filterVira = false))
    preveriEnako("stroga: brez dodatkov (nic za preverjati) ni stroga", false, MrezaPravila.stroga(naslovov = 0, smemPreverjati = true, filterVira = false))
    preveriEnako("stroga: mobilni podatki (ne smemo preverjati) -> pokazemo vse, kar ni znano kot nepredvajljivo", false,
        MrezaPravila.stroga(naslovov = 40, smemPreverjati = false, filterVira = false))
    preveriEnako("stroga: filter vira (Usenet/TorBox) preverja SAM svoj vir - dokaza dodatkov ne zahteva", false,
        MrezaPravila.stroga(naslovov = 40, smemPreverjati = true, filterVira = true))

    // (c) TorBox v mrezi: pripravljeni in »takoj drugje« naslovi so v mrezi; »priprava« samo z oznako in potrditvijo (ni v tem koraku).
    for (s in FilterTorBoxPravila.Stanje.values()) {
        val pricakovano = s == FilterTorBoxPravila.Stanje.TAKOJ || s == FilterTorBoxPravila.Stanje.TAKOJ_DRUGJE
        preveriEnako("TorBox vMrezi($s)", pricakovano, FilterTorBoxPravila.vMrezi(s))
    }
    val izidiTorBox = mapOf(FilterTorBoxPravila.Stanje.TAKOJ to FilterViraPravila.Izid.NA_VOLJO, FilterTorBoxPravila.Stanje.TAKOJ_DRUGJE to FilterViraPravila.Izid.NA_VOLJO,
        FilterTorBoxPravila.Stanje.PRIPRAVA to FilterViraPravila.Izid.NE_VEMO, FilterTorBoxPravila.Stanje.NI to FilterViraPravila.Izid.NI,
        FilterTorBoxPravila.Stanje.NE_VEMO to FilterViraPravila.Izid.NE_VEMO)
    for ((s, i) in izidiTorBox) preveriEnako("TorBox izid zapisa za $s", i, FilterTorBoxPravila.izid(s))

    // Mesta uporabe v kodi (Android; v tem skripta se ne prevaja): kdor jih pokvari, pade.
    val src = File(args.getOrElse(0) { "src/main/kotlin" }, "si/safeer/tv/os")
    fun koda(ime: String) = File(src, ime).readText()
    val stremio = koda("Stremio.kt"); val dom = koda("DomPreverjanje.kt"); val glasba = koda("GlasbaActivity.kt")
    println("== mesta uporabe")
    preveri("Stremio: poRokuNima je odpravljen (rok = ne vemo)", "poRokuNima" !in stremio && "poRokuNima" !in dom && "poRokuPreklici" !in stremio && "poRokuPreklici" !in dom)
    preveri("Stremio.razpolozljivo uporablja izidOdgovorov", "RazpolozljivostPravila.izidOdgovorov(" in stremio)
    preveri("Stremio.potreba izkljuci 3D", Regex("private fun potreba\\(t: Tok\\)[^\\n]*\\n?[^\\n]*je3d\\(t\\)").containsMatchIn(stremio))
    preveri("DomPreverjanje: Usenet zadetek mora biti predvajljiv (brez 3D)", "tokovi.any { Stremio.jePredvajljiv(it) }" in dom && "tokovi.isNotEmpty()" !in dom)
    preveri("DomPreverjanje: pri »samo Stremio« se Usenet ne preverja", "MrezaPravila.samoStremio(" in dom)
    preveri("GlasbaActivity: mreza je stroga po pravilu", "MrezaPravila.stroga(" in glasba && "private fun strogaMreza(o: OdprtKatalog): Boolean = false" !in glasba)
    preveri("GlasbaActivity: filter TorBox je priklopljen v mrezo", "FilterTorBoxPravila.vMrezi(" in glasba || "TorBoxFilter.pokazi(" in glasba)
    // TV 2.1.242, pregled 12. 12. 2026: filter TorBox ima ponoven poskus po »ne vemo«, napis »Iscem« in samodejna izbira ne zacne priprave.
    val torbox = glasba.substringAfter("private fun preveriTorBox(").substringBefore("private fun poTorBoxu(")
    preveri("GlasbaActivity: preveriTorBox ponovi poskus cez 30 s (kot Usenet)", "torboxNarocen" in torbox && "30_000L" in torbox)
    preveri("GlasbaActivity: prazna mreza TorBox pove »iscem« / »ne odgovarja«", "praznoTorBox(" in glasba && "praznoTorBox(o)" in glasba.substringAfter("private fun praznaMreza("))
    preveri("GlasbaActivity: samodejna izbira ne zacne priprave brez potrditve", "FilterTorBoxPravila.smemSamodejnoPripravo(" in glasba)
    preveri("TorBoxFilter: torrent brez hasha ni »nic pripravljenih«", "FilterTorBoxPravila.pripravljenih(" in koda("TorBoxFilter.kt"))
    preveri("GlasbaActivity: izbira toka loci dodatke (4+ mesta)", Regex("dodatek = \\{ it\\.dodatek \\}").findAll(glasba).count() >= 4)
    // Komentarji z 28. 10. 2026 ne smejo zavajati: odlocitev »pokazi vse takoj« je razveljavljena z 10. 11. 2026.
    preveri("komentarji: nobenega »mreza ni vec stroga« ne »steje kot nima«",
        "mreza ni vec stroga" !in glasba && "steje kot »nima«" !in dom && "steje kot »nima«" !in stremio)

    if (napak > 0) { println("NAPAK: $napak"); kotlin.system.exitProcess(1) }
    println("Vse v redu.")
}
