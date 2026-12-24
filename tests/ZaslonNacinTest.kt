package si.safeer.tv.os

import si.safeer.tv.os.ZaslonNacin.Nacin
import si.safeer.tv.os.ZaslonNacin.Napaka

/**
 * Preizkus [ZaslonNacin] (lastnik 17. 12. 2026): uporabnik izbere, ali je zaslon naprave isto kot monitor, dodatni
 * zaslon racunalnika ali Linin zaslon. Izbire, ki je racunalnik ne oglasi, ne ponudimo; nikoli tihega preklopa.
 */
fun main() {
    // Ponudba: stari racunalnik samo monitor; novi po zmoznostih; Linin zaslon samo napravi iz ozjega kroga.
    check(ZaslonNacin.naVoljo(listOf("desktop"), true) == listOf(Nacin.MONITOR)) { "stari racunalnik: samo monitor" }
    check(ZaslonNacin.naVoljo(listOf("desktop", "screen.extend"), false) == listOf(Nacin.MONITOR, Nacin.DODATNI)) { "extend" }
    check(ZaslonNacin.naVoljo(listOf("desktop", "screen.extend", "screen.lina"), true) ==
        listOf(Nacin.MONITOR, Nacin.DODATNI, Nacin.LINA)) { "vsi trije" }
    check(Nacin.LINA !in ZaslonNacin.naVoljo(listOf("desktop", "screen.lina"), false)) { "Linin zaslon ne zunaj kroga" }

    // Izbira, ki je racunalnik (vec) ne ponuja, pade na monitor ze pred zahtevo.
    check(ZaslonNacin.veljaven(Nacin.LINA, listOf("desktop"), true) == Nacin.MONITOR) { "lina brez zmoznosti -> monitor" }
    check(ZaslonNacin.veljaven(Nacin.DODATNI, listOf("screen.extend"), false) == Nacin.DODATNI) { "extend ostane" }
    check(ZaslonNacin.izImena("lina") == Nacin.LINA && ZaslonNacin.izImena(null) == Nacin.MONITOR &&
        ZaslonNacin.izImena("neznano") == Nacin.MONITOR) { "ime iz namere" }

    // Zahteva: dodatni zaslon ostane "desktop" + extend (starejsi Control neznano vrednost screen vzame za locen zaslon).
    check(ZaslonNacin.zahteva(Nacin.MONITOR, "desktop") == ZaslonNacin.Zahteva("desktop", false)) { "monitor" }
    check(ZaslonNacin.zahteva(Nacin.DODATNI, "desktop") == ZaslonNacin.Zahteva("desktop", true)) { "dodatni" }
    check(ZaslonNacin.zahteva(Nacin.LINA, "desktop") == ZaslonNacin.Zahteva("lina", false)) { "lina" }
    // Locen zaslon programov ("apps") nacina ne pozna.
    check(ZaslonNacin.zahteva(Nacin.LINA, "apps") == ZaslonNacin.Zahteva("apps", false)) { "apps ostane apps" }

    // Napake racunalnika: samo za zahtevani nacin; neznana koda ni napaka nacina (gre po obicajni poti).
    check(ZaslonNacin.napaka(Nacin.DODATNI, "ni_modula") == Napaka.DODATNI_NI_NAMESCEN) { "ni_modula" }
    check(ZaslonNacin.napaka(Nacin.DODATNI, "ni_knjiznice") == Napaka.DODATNI_NI_NAMESCEN) { "ni_knjiznice" }
    check(ZaslonNacin.napaka(Nacin.DODATNI, "ni_monitorja") == Napaka.DODATNI_NI_USPEL) { "ni_monitorja" }
    check(ZaslonNacin.napaka(Nacin.DODATNI, "ni_podaljsanja") == Napaka.DODATNI_NI_USPEL) { "ni_podaljsanja" }
    check(ZaslonNacin.napaka(Nacin.LINA, "ni_lininega_zaslona") == Napaka.LINA_NI_VKLOPLJENA) { "ni_lininega_zaslona" }
    check(ZaslonNacin.napaka(Nacin.LINA, "ni_ozji_krog") == Napaka.LINA_NI_KROG) { "ni_ozji_krog" }
    check(ZaslonNacin.napaka(Nacin.MONITOR, "ni_modula") == null) { "monitor nima napak nacina" }
    check(ZaslonNacin.napaka(Nacin.DODATNI, "ni_dovoljeno") == null) { "ni_dovoljeno gre po obicajni poti" }

    // Odgovor: zaupamo odgovoru, ne zahtevi. Racunalnik, ki nacina ni potrdil, ne sme tiho pokazati monitorja.
    check(ZaslonNacin.preveri(Nacin.MONITOR, "desktop", false) == null) { "monitor potrjen" }
    check(ZaslonNacin.preveri(Nacin.MONITOR, "", false) == null) { "starejsi racunalnik brez polja screen" }
    check(ZaslonNacin.preveri(Nacin.DODATNI, "desktop", true) == null) { "dodatni potrjen" }
    check(ZaslonNacin.preveri(Nacin.DODATNI, "desktop", false) == Napaka.DODATNI_NI_USPEL) { "dodatni nepotrjen" }
    check(ZaslonNacin.preveri(Nacin.LINA, "lina", false) == null) { "lina potrjena" }
    check(ZaslonNacin.preveri(Nacin.LINA, "desktop", false) == Napaka.LINA_NI_VKLOPLJENA) { "lina nepotrjena" }

    // Linin zaslon je samo za gledanje: brez vnosa in brez kazalca kot podatka (tudi z diagnostiko).
    check(!ZaslonNacin.vnos("lina")) { "na Linin zaslon ne posiljamo vnosa" }
    check(ZaslonNacin.vnos("desktop") && ZaslonNacin.vnos("apps") && ZaslonNacin.vnos("")) { "drugje vnos ostane" }
    check(!ZaslonNacin.kazalecKotPodatek(Nacin.LINA)) { "lina: kazalec je v sliki" }
    check(ZaslonNacin.kazalecKotPodatek(Nacin.MONITOR) && ZaslonNacin.kazalecKotPodatek(Nacin.DODATNI)) { "drugje dovoljen" }

    // Robovi (neodvisni pregled 17. 12. 2026).
    check(ZaslonNacin.veljaven(Nacin.LINA, listOf("screen.lina"), false) == Nacin.MONITOR) { "lina zunaj kroga ni veljavna" }
    check(ZaslonNacin.naVoljo(emptyList(), true) == listOf(Nacin.MONITOR)) { "brez zmoznosti: monitor" }
    check(ZaslonNacin.izImena("extend") == Nacin.DODATNI) { "ime extend" }
    check(ZaslonNacin.napaka(Nacin.LINA, "ni_modula") == null) { "koda drugega nacina ni napaka tega" }
    check(ZaslonNacin.preveri(Nacin.DODATNI, "lina", true) == null) { "extended potrjuje dodatni zaslon" }

    // Polni barvni razpon (24. 12. 2026): stara grafika (i965) ga da sama, TV oznako v toku prezre - razpon pove glava.
    check(ZaslonNacin.barve(false, 34).isEmpty()) { "brez glave dekoder ostane kot doslej" }
    check(ZaslonNacin.barve(true, 23).isEmpty()) { "pred Androidom 7 kljucev ni" }
    check(ZaslonNacin.barve(true, 24) == mapOf("color-range" to 1, "color-standard" to 4, "color-transfer" to 3)) { "polni BT.601" }
    check(ZaslonNacin.oglasiPolniRazpon(true, 24)) { "TV oglasi" }
    check(!ZaslonNacin.oglasiPolniRazpon(false, 34)) { "telefon in tablica nista izmerjena" }
    check(!ZaslonNacin.oglasiPolniRazpon(true, 23)) { "brez kljucev ne oglasimo" }

    println("ZaslonNacinTest: OK")
}
