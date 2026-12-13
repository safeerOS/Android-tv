package si.safeer.tv

/**
 * Obnova zavihka po smrti izrisovalnika (pregled 2.1.241, A6; na 2 GB TV je smrt izrisovalnika običajna). Cista odločitev za
 * [TabManager.obnoviPoSmrti], preizkus tests/ObnovaPoSmrtiPravilaTest.kt.
 */
object ObnovaPoSmrtiPravila {
    /**
     * [fokus]: novi pogled zahteva fokus (daljinec ne sme na orodno vrstico). [zgodovinaIzStarega]: zgodovina se prenese iz starega
     * pogleda (saveState/restoreState) namesto golega loadUrl. [pocistiShranjeno]: shranjeno stanje zavihka se zavrže, sicer ga
     * zbudi() obnovi z restoreState in znova naloži stran, ki je podrla izrisovalnik (zaobide zaščito pred zanko sesutij).
     */
    class Odlocitev(val fokus: Boolean, val zgodovinaIzStarega: Boolean, val pocistiShranjeno: Boolean)

    /** restoreState je vrnil seznam brez vnosov ali null: stran se ni obnovila, treba je loadUrl. [velikost]: WebBackForwardList.size ali null. */
    fun trebaNaloziti(velikost: Int?): Boolean = (velikost ?: 0) <= 0

    /**
     * Kaj nalozimo po smrti: zadnji naslov; prazen/about:blank ali ponovitev -> domaca stran; ce se je ze domaca (ali prazna) stran
     * sesula ponovno, [prazna] (brez zanke sesutij domace strani).
     */
    fun cilj(naslov: String, ponovitev: Boolean, domaca: String, prazna: String): String = when {
        ponovitev && (naslov == domaca || naslov == prazna) -> prazna
        ponovitev || naslov.isBlank() || naslov == prazna -> domaca
        else -> naslov
    }

    /** [ponovitev]: ista stran je izrisovalnik podrla ze v [TabManager] nastavljenem casu; nalozi se domaca stran. */
    fun odlocitev(bilAktiven: Boolean, ponovitev: Boolean): Odlocitev =
        if (bilAktiven) Odlocitev(fokus = true, zgodovinaIzStarega = !ponovitev, pocistiShranjeno = false)
        else Odlocitev(fokus = false, zgodovinaIzStarega = false, pocistiShranjeno = true)
}
