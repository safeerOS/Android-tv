package si.safeer.tv.os

/**
 * Cista pravila: kdaj sme obstajati prosojno okno miskinega kazalca (ZaslonActivity.pokaziKazalecOkno).
 * Brez Androida, da se da preizkusiti na JVM.
 *
 * Okno je cez cel zaslon in lezi tudi nad sistemsko tipkovnico. Android 12+ dotike, ki gredo skozi tuje okno do
 * druge aplikacije (tipkovnica), zavrze (»Dropping untrusted touch event«, dokaz na napravi 7. 12. 2026): tipke
 * tipkovnice se vidijo, a ne delujejo. Zato okna ni, dokler je sistemska tipkovnica odprta.
 */
object ZaslonKazalecOkno {
    /** Prvi Android, ki zavraca dotike skozi tuje okno (Android 12). */
    const val PRVI_SDK_Z_ZAVRACANJEM = 31

    /** Kako dolgo po zahtevi cakamo, da sistem tipkovnico res pokaze; potem velja, kar sistem pove. */
    const val ROK_PRIKAZA_MS = 1500L

    /** [odprta]: tipkovnica je zahtevana ali vidna; [cakaPrikaz]: zahtevali smo jo, sistem je se ni potrdil. */
    data class Stanje(val odprta: Boolean = false, val cakaPrikaz: Boolean = false)

    fun smeBiti(stanje: Stanje, sdk: Int): Boolean = sdk < PRVI_SDK_Z_ZAVRACANJEM || !stanje.odprta

    /** Zahtevali smo tipkovnico: okno gre stran takoj, da ze prvi dotik na tipko ni zavrzen. */
    fun zahtevana(@Suppress("UNUSED_PARAMETER") stanje: Stanje): Stanje = Stanje(odprta = true, cakaPrikaz = true)

    /** Sistem poroca, ali je tipkovnica vidna. »Ni vidna« med odpiranjem ne steje (tipkovnica se sele prikazuje). */
    fun porocilo(stanje: Stanje, vidna: Boolean): Stanje = when {
        vidna -> Stanje(odprta = true, cakaPrikaz = false)
        stanje.cakaPrikaz -> stanje
        else -> Stanje()
    }

    /**
     * Odmik slike v koordinatah okna kazalca. Okno kazalca ne zacne nujno na robu zaslona (izrez zaslona na telefonu
     * lezece: okno se zacne za izrezom), zato od lege slike na zaslonu odstejemo lego okna na zaslonu. Dokaz na
     * testnem telefonu 17. 12. 2026: brez tega je bil kazalec za sirino izreza (42 tock) predalec desno.
     */
    fun odmikVOknu(slikaNaZaslonu: Int, oknoNaZaslonu: Int): Int = slikaNaZaslonu - oknoNaZaslonu

    /** Zmoznost racunalnika v seznamu naprav: kazalec kot podatek z varnim povratkom na kazalec v sliki. */
    const val ZMOZNOST_RACUNALNIKA = "screen.cursor"

    /**
     * Ali racunalniku oglasimo "kazalec" (kazalca ne narise v sliko, poslje ga kot podatek). Samo racunalniku, ki ob
     * odpovedi sam vrne kazalec v sliko ([ZMOZNOST_RACUNALNIKA]): izdani Linux do 1.0.144 tega ne zna in bi ob napaki
     * niti kazalca pustil zaslon brez kazalca (pregled 17. 12. 2026). [diagnostika] = preizkus prek adb.
     */
    fun oglasi(zmoznostiRacunalnika: Collection<String>, diagnostika: Boolean): Boolean =
        diagnostika || ZMOZNOST_RACUNALNIKA in zmoznostiRacunalnika

    /** Svoj kazalec risemo samo, ko je viden in ga racunalnik ni vrnil v sliko (okvir 3 "kazalec_v_sliki"). */
    fun risi(viden: Boolean, vSliki: Boolean): Boolean = viden && !vSliki

    /** Visina puscice na racunalniku v tockah njegove slike (obicajen kazalec 24 x 24, puscica ~20). */
    const val KAZALEC_NA_RACUNALNIKU = 20f
    /** Najmanjsa visina kazalca na napravi v dp, da ostane viden na majhnem zaslonu. */
    const val NAJMANJ_DP = 12f

    /**
     * Merilo risbe kazalca (lastnik 17. 12. 2026: »kazalec je malo prevelik za normalno delo«): kazalec naj bo tako velik,
     * kot bi bil narisan v sliki racunalnika ([meriloSlike] = tocke zaslona na tocko slike, s povecavo), a ne manjsi od
     * [NAJMANJ_DP] in ne vecji od risbe ([risbaPx]).
     */
    fun meriloKazalca(risbaPx: Float, meriloSlike: Float, gostota: Float): Float {
        if (risbaPx <= 0f) return 1f
        return (maxOf(KAZALEC_NA_RACUNALNIKU * meriloSlike, NAJMANJ_DP * gostota) / risbaPx).coerceIn(0.1f, 1f)
    }

    /** Rok po zahtevi je potekel: velja trenutno stanje sistema (zavrnjena zahteva ne sme skriti kazalca za vedno). */
    fun rokPotekel(@Suppress("UNUSED_PARAMETER") stanje: Stanje, vidna: Boolean): Stanje = Stanje(odprta = vidna)
}
