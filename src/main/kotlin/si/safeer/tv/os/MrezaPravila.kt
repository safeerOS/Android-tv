package si.safeer.tv.os

/**
 * Pravila mreze Filmi/Serije v Medijskem centru - cista logika brez Androida (preizkus tests/MrezaPravilaTest.kt).
 *
 * Lastnik 12. 12. 2026 (TV 2.1.242): velja odlocitev 10. 11. 2026 iz AGENTS.md (naslov, ki ga uporabnik ne more predvajati,
 * se ne prikaze), ne odlocitev 28. 10. 2026 (»Pokazi vse takoj«, mreza ni stroga).
 */
object MrezaPravila {
    /**
     * Izbira vira je »samo dodatki Stremio« (ni Usenet, ni debrid): Usenet in TorBox se pri preverbi naslovov sploh ne
     * sprasujeta - uporabnik ju ni izbral, poizvedba bi samo porabila kvoto indeksatorja.
     */
    fun samoStremio(usenetIzbran: Boolean, debridAktiven: Boolean): Boolean = !usenetIzbran && !debridAktiven

    /**
     * Strogi nacin mreze: kartico iz dodatkov pokazemo sele, ko je preverjena; preverjeni naslovi pridejo prvi, ostali se
     * dodajajo sproti, ko preverbe prispejo (klik deluje vedno - preveri ga predvajanje). [naslovov]: stevilo dodatkov, ki
     * jih lahko vprasamo; [smemPreverjati]: neomejeno omrezje (na mobilnih podatkih pokazemo vse, cesar ne poznamo kot
     * nepredvajljivo); [filterVira]: aktiven je filter Usenet ali TorBox - ta preveri samo SVOJ vir (brez trojnega
     * preverjanja: dokaza dodatkov ne zahtevamo).
     */
    fun stroga(naslovov: Int, smemPreverjati: Boolean, filterVira: Boolean): Boolean = naslovov > 0 && smemPreverjati && !filterVira
}
