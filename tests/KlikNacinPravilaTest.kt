package si.safeer.tv

import si.safeer.tv.KlikNacinPravila.Korak
import si.safeer.tv.KlikNacinPravila.Nacin

/** POSKUS Pointer Events (sklop 5): klik kot miška samo pod stikalom (privzeto izklopljeno). */
fun main() {
    val p = KlikNacinPravila
    // Privzeto dotik kot doslej.
    check(!AbStikala.razclenji(null).klikMiska && !AbStikala.razclenji("").klikMiska)
    check(AbStikala.razclenji("klik=miska").klikMiska && AbStikala.razclenji("ua=tv,klik=miska").klikMiska)
    check(!AbStikala.razclenji("klik=dotik").klikMiska && !AbStikala.razclenji("klik=").klikMiska)
    check(p.nacin(stikaloMiska = false, url = "https://primer.si/") == Nacin.DOTIK)
    check(p.nacin(stikaloMiska = true, url = "https://primer.si/") == Nacin.MISKA)
    // Lokalne strani (domov, nastavitve, PDF iz naprave) ostanejo pri dotiku, tudi ob stikalu.
    check(p.nacin(stikaloMiska = true, url = "file:///android_asset/link/index.html") == Nacin.DOTIK)
    check(p.nacin(stikaloMiska = true, url = null) == Nacin.DOTIK)
    check(p.nacin(stikaloMiska = true, url = "safeer://ssl-napaka") == Nacin.DOTIK)
    // Zaporedje: dotik DOWN, UP; miška HOVER_MOVE tik pred pritiskom, nato DOWN, BUTTON_PRESS, BUTTON_RELEASE, UP.
    check(p.zaporedje(Nacin.DOTIK).map { it.korak } == listOf(Korak.DOWN, Korak.UP))
    check(p.zaporedje(Nacin.MISKA).map { it.korak } ==
        listOf(Korak.HOVER_MOVE, Korak.DOWN, Korak.BUTTON_PRESS, Korak.BUTTON_RELEASE, Korak.UP))
    // Premik miške in pritisk imata isti čas (hover tik pred pritiskom), spust 100 ms pozneje kot pri dotiku.
    val m = p.zaporedje(Nacin.MISKA)
    check(m[0].zamikMs == 0L && m[1].zamikMs == 0L && m[2].zamikMs == 0L && m[3].zamikMs == 100L && m[4].zamikMs == 100L)
    check(p.zaporedje(Nacin.DOTIK)[1].zamikMs == 100L)
    // Diagnostika: samo natančna vrstica pointerType/isTrusted gre v dnevnik, drugo besedilo strani ne.
    check(p.diagnostika("SAFEER_PE pointerType=mouse isTrusted=true") == "pointerType=mouse isTrusted=true")
    check(p.diagnostika("SAFEER_PE pointerType=touch isTrusted=false") == "pointerType=touch isTrusted=false")
    check(p.diagnostika("SAFEER_PE pointerType=mouse isTrusted=true geslo=1234") == null)
    check(p.diagnostika("SAFEER_PE pointerType=<x> isTrusted=true") == null)
    check(p.diagnostika("nekaj drugega") == null && p.diagnostika(null) == null)
    check(p.DIAGNOSTIKA_JS.contains("SAFEER_PE") && p.DIAGNOSTIKA_JS.contains("pointerType") && p.DIAGNOSTIKA_JS.contains("isTrusted"))
    println("KlikNacinPravilaTest: OK")
}
