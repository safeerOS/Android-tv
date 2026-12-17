package si.safeer.tv.os

/**
 * Preizkus [ZaslonKazalecOkno]: prosojno okno miskinega kazalca ne sme lezati nad sistemsko tipkovnico.
 * Dokaz na napravi (7. 12. 2026, Android 14): »Dropping untrusted touch event due to si.safeer.phone« - dotiki na
 * tipke tipkovnice (druga aplikacija) so bili zavrzeni, ker je bilo nase okno nad njo.
 */
fun main() {
    val zacetno = ZaslonKazalecOkno.Stanje()
    check(ZaslonKazalecOkno.smeBiti(zacetno, 34)) { "brez tipkovnice je okno kazalca dovoljeno" }

    // Zahteva za tipkovnico okno umakne takoj, se preden sistem porocilo poslje (prvi dotik ne sme biti zavrzen).
    val zahtevana = ZaslonKazalecOkno.zahtevana(zacetno)
    check(!ZaslonKazalecOkno.smeBiti(zahtevana, 31)) { "po zahtevi za tipkovnico okna ne sme biti (Android 12)" }
    check(!ZaslonKazalecOkno.smeBiti(zahtevana, 36)) { "po zahtevi za tipkovnico okna ne sme biti (Android 16)" }

    // Sistem najprej poroca »ni vidna« (tipkovnica se sele odpira): okno se NE sme vrniti.
    val prezgodaj = ZaslonKazalecOkno.porocilo(zahtevana, vidna = false)
    check(!ZaslonKazalecOkno.smeBiti(prezgodaj, 34)) { "porocilo »ni vidna« pred prikazom ne sme vrniti okna" }

    // Tipkovnica je vidna: okna ni; ko jo uporabnik zapre, se okno vrne (kazalec kot podatek).
    val vidna = ZaslonKazalecOkno.porocilo(prezgodaj, vidna = true)
    check(!ZaslonKazalecOkno.smeBiti(vidna, 34)) { "ob vidni tipkovnici okna ne sme biti" }
    val zaprta = ZaslonKazalecOkno.porocilo(vidna, vidna = false)
    check(ZaslonKazalecOkno.smeBiti(zaprta, 34)) { "po zaprtju tipkovnice se okno vrne" }

    // Tipkovnica, ki jo odpre kdo drug (brez nase zahteve), okno prav tako umakne.
    check(!ZaslonKazalecOkno.smeBiti(ZaslonKazalecOkno.porocilo(zacetno, vidna = true), 34)) { "tuja zahteva: okna ni" }

    // Sistem tipkovnice ni pokazal (zahteva zavrnjena): po roku se okno vrne, sicer bi kazalec izginil za vedno.
    check(ZaslonKazalecOkno.smeBiti(ZaslonKazalecOkno.rokPotekel(zahtevana, vidna = false), 34)) { "po roku brez tipkovnice se okno vrne" }
    check(!ZaslonKazalecOkno.smeBiti(ZaslonKazalecOkno.rokPotekel(zahtevana, vidna = true), 34)) { "po roku z vidno tipkovnico okna ni" }

    // Pred Androidom 12 sistem dotikov skozi okno ne zavraca: okno ostane (televizorji, 29. 11. 2026).
    check(ZaslonKazalecOkno.smeBiti(vidna, 30)) { "Android 11: okno ostane tudi ob tipkovnici" }
    check(ZaslonKazalecOkno.smeBiti(zahtevana, 28)) { "Android 9: okno ostane tudi ob tipkovnici" }

    println("ZaslonKazalecOknoTest: OK")
    // Okno kazalca za izrezom zaslona (telefon lezece): lega slike se racuna glede na okno, ne glede na zaslon.
    check(ZaslonKazalecOkno.odmikVOknu(42, 42) == 0) { "okno in slika za istim izrezom: brez odmika" }
    check(ZaslonKazalecOkno.odmikVOknu(42, 0) == 42) { "okno cez cel zaslon: odmik slike ostane" }
    check(ZaslonKazalecOkno.odmikVOknu(0, 0) == 0) { "TV brez izreza: brez odmika" }
}
