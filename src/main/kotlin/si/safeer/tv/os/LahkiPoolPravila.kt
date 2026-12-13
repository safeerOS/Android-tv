package si.safeer.tv.os

/**
 * Ciste odlocitve poola WebView ([LahkiWebViewPool]) brez Androida - preizkus tests/LahkiPoolPravilaTest.kt.
 * Zunanji pregled 3. 11. 2026 (Philips, Android 11, 2 GB): v procesu najvec en zivi WebView; ko igra Media3, nobenega.
 */
object LahkiPoolPravila {
    /**
     * Media3 je zacel igrati: pogled poola obdrzimo samo, ce v njem igra stran ([LahkaStran], stopnja 2). Polni pogon
     * (SpletniIgralec, stopnja 3) ima svoj WebView, najet pogled za iskanje toka pa ni vec potreben (prej je cakal na
     * vrnitev - izmerjeno ~90 MB izrisovalnika cez cel film).
     */
    fun obdrziObNativnem(lahkaStranIgra: Boolean): Boolean = lahkaStranIgra

    /** Nevidno branje sme najeti pogled samo, ce ga nima ze drug lastnik in ne igra stran v polnem pogonu. */
    fun smeNajeti(zasedenPriDrugem: Boolean, polniPogonIgra: Boolean): Boolean = !zasedenPriDrugem && !polniPogonIgra

    /** Izrisovalnik (skupen vsem WebView-jem procesa) koncamo samo brez zivih WebView-jev in od Androida 10 (API 29). */
    fun koncajIzrisovalnik(zivih: Int, api: Int): Boolean = api >= 29 && zivih == 0

    /**
     * Izvor (shema://gostitelj[:vrata]) naslova http(s) ali null. Pregled D1, najdba 5 (odlocitev lastnika): CookieManager in
     * WebStorage sta skupna vsem WebView-jem procesa, zato pool ne sme brisati podatkov, ki jih ni naredil sam.
     */
    fun izvor(naslov: String?): String? {
        val u = try { java.net.URI(naslov ?: return null) } catch (_: Exception) { return null }
        val shema = u.scheme?.lowercase() ?: return null
        val gostitelj = u.host ?: return null
        if (shema != "http" && shema != "https") return null
        val v = u.port
        val nestandardna = v >= 0 && !((shema == "http" && v == 80) || (shema == "https" && v == 443))
        return "$shema://$gostitelj" + if (nestandardna) ":$v" else ""
    }

    /** Imena piskotkov iz glave `Cookie` (CookieManager.getCookie). */
    fun imenaPiskotkov(glava: String?): Set<String> =
        glava.orEmpty().split(';').mapNotNull { it.substringBefore('=').trim().takeIf { i -> i.isNotEmpty() } }.toSet()

    /**
     * Kateri piskotki gredo ob vrnitvi pogleda v pool: samo tisti, ki jih prej (ob zacetku nalaganja izvora) ni bilo.
     * [pred] = null: izvora ob zacetku nismo videli, ne brisemo nicesar.
     */
    fun piskotkiZaBrisanje(pred: Set<String>?, zdaj: Set<String>): Set<String> = if (pred == null) emptySet() else zdaj - pred

    /** WebStorage izvora pocistimo samo, ce je bil izvor ob zacetku brez piskotkov (ni prijave, ki bi jo odjavili). */
    fun smeBrisatiShrambo(pred: Set<String>?): Boolean = pred != null && pred.isEmpty()
}
