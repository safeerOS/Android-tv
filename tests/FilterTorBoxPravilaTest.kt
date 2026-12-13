package si.safeer.tv.os

import si.safeer.tv.os.FilterTorBoxPravila.Gumb
import si.safeer.tv.os.FilterTorBoxPravila.Stanje

private var napak = 0

private fun preveriEnako(opis: String, pricakovano: Any?, dobljeno: Any?) =
    if (pricakovano == dobljeno) println("  ok  $opis") else { napak++; println("  NAPAKA  $opis: pricakovano $pricakovano, dobljeno $dobljeno") }

/** Filter vira TorBox (lastnik 10. 11. 2026: svoj filter kot Usenet; priprava z opozorilom; hitrejsi vir najprej). */
fun main() {
    println("Preizkus filtra vira (TorBox)")
    val s = FilterTorBoxPravila::stanje
    preveriEnako("TorBox ima pripravljen torrent -> takoj", Stanje.TAKOJ, s(5, 2, false))
    preveriEnako("pripravljen pri TorBoxu ima prednost pred neposredno povezavo", Stanje.TAKOJ, s(5, 1, true))
    preveriEnako("TorBox nima, drug vir ima takoj -> ponudimo drug vir", Stanje.TAKOJ_DRUGJE, s(5, 0, true))
    preveriEnako("ni torrentov, drug vir ima takoj -> ponudimo drug vir", Stanje.TAKOJ_DRUGJE, s(0, 0, true))
    preveriEnako("TorBox ni odgovoril, drug vir ima takoj -> uporabnik lahko gleda", Stanje.TAKOJ_DRUGJE, s(3, null, true))
    preveriEnako("torrenti so, nobeden pripravljen, drugje nic -> priprava", Stanje.PRIPRAVA, s(4, 0, false))
    preveriEnako("dodatki odgovorili brez tokov -> ni", Stanje.NI, s(0, 0, false))
    preveriEnako("dodatki niso odgovorili -> ne vemo", Stanje.NE_VEMO, s(null, null, false))
    preveriEnako("TorBox ni odgovoril in drugje nic -> ne vemo (ne »priprava«)", Stanje.NE_VEMO, s(4, null, false))

    preveriEnako("oznaka Priprava samo, kjer je priprava edina pot", listOf(false, false, true, false, false),
        Stanje.values().map { FilterTorBoxPravila.oznakaPriprave(it) })
    preveriEnako("v mrezi: takoj, takoj drugje, priprava", listOf(true, true, true, false, false),
        Stanje.values().map { FilterTorBoxPravila.pokazi(it) })
    preveriEnako("negativno se zapise samo potrjen »ni«", listOf(false, false, false, true, false),
        Stanje.values().map { FilterTorBoxPravila.zapisiNegativno(it) })

    val stanja = mapOf("a" to Stanje.PRIPRAVA, "b" to Stanje.TAKOJ, "c" to Stanje.NI, "d" to Stanje.TAKOJ_DRUGJE, "e" to Stanje.PRIPRAVA, "f" to Stanje.NE_VEMO)
    preveriEnako("pripravljeni prvi, priprava za njimi, vrstni red kataloga ostane; ni in ne vemo izpadeta",
        listOf("b", "d", "a", "e"), FilterTorBoxPravila.uredi(stanja.keys.toList()) { stanja.getValue(it) })

    preveriEnako("okno pri drugem viru: najprej predvajaj drugje, nato priprava", listOf(Gumb.PREDVAJAJ_DRUGJE, Gumb.PRIPRAVI_IN_OBVESTI, Gumb.PREKLICI),
        FilterTorBoxPravila.gumbi(Stanje.TAKOJ_DRUGJE))
    preveriEnako("okno pri pripravi: priprava in preklic", listOf(Gumb.PRIPRAVI_IN_OBVESTI, Gumb.PREKLICI), FilterTorBoxPravila.gumbi(Stanje.PRIPRAVA))
    preveriEnako("pripravljen: brez okna, samo predvajaj", listOf(Gumb.PREDVAJAJ), FilterTorBoxPravila.gumbi(Stanje.TAKOJ))
    preveriEnako("priprava se nikoli ne ponudi kot prvi gumb, ce je hitrejsa pot", false,
        FilterTorBoxPravila.gumbi(Stanje.TAKOJ_DRUGJE).first() == Gumb.PRIPRAVI_IN_OBVESTI)

    // Odgovor dodatkov (lastnik 10. 11. 2026): molceci dodatek ni »nima« - negativen izid le, ce so odgovorili vsi.
    val so = FilterTorBoxPravila::stanjeOdgovora
    preveriEnako("nihce ni odgovoril: ne vemo", Stanje.NE_VEMO, so(false, false, 0, false, 0))
    preveriEnako("vsi odgovorili, nic torrentov: ni", Stanje.NI, so(true, true, 0, false, 0))
    preveriEnako("en dodatek brez torrentov, drugi molci: ne vemo (ne ni)", Stanje.NE_VEMO, so(true, false, 0, false, 0))
    preveriEnako("en dodatek dal torrente, TorBox jih nima, drugi molci: ne vemo (ne priprava)", Stanje.NE_VEMO, so(true, false, 3, false, 0))
    preveriEnako("vsi odgovorili, torrenti, TorBox jih nima: priprava", Stanje.PRIPRAVA, so(true, true, 3, false, 0))
    preveriEnako("del odgovorov, a TorBox ima pripravljeno: takoj", Stanje.TAKOJ, so(true, false, 3, false, 2))
    preveriEnako("del odgovorov, a drug vir ima neposreden tok: takoj drugje", Stanje.TAKOJ_DRUGJE, so(true, false, 0, true, 0))
    preveriEnako("TorBox ni odgovoril, vsi dodatki odgovorili: ne vemo", Stanje.NE_VEMO, so(true, true, 3, false, null))

    // Neodvisni pregled 12. 12. 2026: »priprava« in torrent brez hasha nista potrjen »ni« (TorBox naslov medtem lahko pripravi).
    val izidi = Stanje.values().associateWith { FilterTorBoxPravila.izid(it) }
    preveriEnako("izid PRIPRAVA je ne vemo (ne 6 ur »ni«)", FilterViraPravila.Izid.NE_VEMO, izidi[Stanje.PRIPRAVA])
    preveriEnako("izid NI je ni", FilterViraPravila.Izid.NI, izidi[Stanje.NI])
    preveriEnako("izid NE_VEMO je ne vemo", FilterViraPravila.Izid.NE_VEMO, izidi[Stanje.NE_VEMO])
    preveriEnako("izid TAKOJ in TAKOJ_DRUGJE sta na voljo", listOf(FilterViraPravila.Izid.NA_VOLJO, FilterViraPravila.Izid.NA_VOLJO), listOf(izidi[Stanje.TAKOJ], izidi[Stanje.TAKOJ_DRUGJE]))
    val pr = FilterTorBoxPravila::pripravljenih
    preveriEnako("torrenti brez hashev: TorBoxa ni mogoce vprasati -> null", null, pr(3, 0, null))
    preveriEnako("torrenti brez hashev, TorBox ne odgovori: stanje ne vemo", Stanje.NE_VEMO, so(true, true, 3, false, pr(3, 0, null)))
    preveriEnako("brez torrentov: nic pripravljenih", 0, pr(0, 0, null))
    preveriEnako("hashi, TorBox odgovori 0: 0", 0, pr(3, 3, 0))
    preveriEnako("hashi, TorBox ne odgovori: null", null, pr(3, 3, null))
    preveriEnako("hashi, TorBox odgovori 2: 2", 2, pr(3, 3, 2))
    preveriEnako("filter TorBox: samodejna izbira ne zacne priprave", false, FilterTorBoxPravila.smemSamodejnoPripravo(true))
    preveriEnako("brez filtra TorBox: samodejna izbira kot doslej", true, FilterTorBoxPravila.smemSamodejnoPripravo(false))

    if (napak > 0) { println("NAPAK: $napak"); kotlin.system.exitProcess(1) }
    println("FilterTorBoxPravilaTest OK")
}
