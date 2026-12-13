package si.safeer.tv

/**
 * Stran napake omrezja v zavihku (pregled 2.1.241, C6): brez interneta ali ob napaki DNS je uporabnik videl Androidovo stran
 * brez slovenscine in ponovnega poskusa, stran napake pa je sla se v zgodovino. Cista logika brez Androida, preizkus
 * tests/StranNapakeOmrezjaTest.kt. Stran in barve: [SslNapaka.html] (isti videz), gumb vodi na [PONOVI_URL].
 */
object StranNapakeOmrezja {
    /** Nevtralen izvor strani napake; ?u= je naslov, ki se ni nalozil. */
    const val STRAN_URL = "safeer://napaka-omrezja"
    /** Gumb »Poskusi znova«; ?u= je naslov za ponovni poskus. */
    const val PONOVI_URL = "safeer://napaka-omrezja-ponovi"

    enum class Razlog { DNS, POVEZAVA, CAS }

    /** Koda WebViewClient.ERROR_*: HOST_LOOKUP -2, CONNECT -6, IO -7, TIMEOUT -8. Druge kode (prekinitev, shema, TLS, datoteka) so drugje. */
    fun razlog(koda: Int): Razlog? = when (koda) {
        -2 -> Razlog.DNS
        -6, -7 -> Razlog.POVEZAVA
        -8 -> Razlog.CAS
        else -> null
    }

    private fun jeHttp(url: String?): Boolean = try {
        val u = java.net.URI(url?.trim().orEmpty())
        (u.scheme?.lowercase() == "http" || u.scheme?.lowercase() == "https") && !u.host.isNullOrEmpty()
    } catch (_: Exception) { false }

    /** Ali za to napako pokazemo stran: samo glavni okvir http(s) in znana koda. */
    fun pokazi(koda: Int, glavniOkvir: Boolean, url: String?): Boolean = glavniOkvir && razlog(koda) != null && jeHttp(url)

    private fun zKljucem(osnova: String, url: String): String? =
        if (jeHttp(url)) osnova + "?u=" + java.net.URLEncoder.encode(url, "UTF-8") else null

    private fun jeNaslov(url: String?, osnova: String): Boolean =
        url != null && (url.equals(osnova, ignoreCase = true) || url.startsWith("$osnova?", ignoreCase = true))

    private fun iz(url: String?, osnova: String): String? {
        if (url == null || !jeNaslov(url, osnova)) return null
        val u = url.substringAfter('?', "").split('&').firstOrNull { it.startsWith("u=") }?.substring(2) ?: return null
        val d = try { java.net.URLDecoder.decode(u, "UTF-8") } catch (_: Exception) { return null }
        return d.takeIf { jeHttp(it) }
    }

    fun naslovStrani(neodprt: String): String? = zKljucem(STRAN_URL, neodprt)
    fun ponoviNaslov(neodprt: String): String? = zKljucem(PONOVI_URL, neodprt)
    fun jeStran(url: String?): Boolean = jeNaslov(url, STRAN_URL)
    fun jePonovi(url: String?): Boolean = jeNaslov(url, PONOVI_URL)
    fun blokiraniNaslov(url: String?): String? = iz(url, STRAN_URL)
    fun ponovniNaslov(url: String?): String? = iz(url, PONOVI_URL)

    /** Naslov za naslovno vrstico in zavihek: namesto strani napake naslov, ki se ni nalozil. */
    fun javniNaslov(url: String): String = blokiraniNaslov(url) ?: url

    /** Ali se naslov vpise v zgodovino: ne stran napake in ne naslov, ki je napako povzrocil ([zadnjaNapaka]). */
    fun vZgodovino(url: String, zadnjaNapaka: String?): Boolean = !jeStran(url) && url != zadnjaNapaka

    /** Generacijski zeton navigacije (C6): stran napake, ki bi se nalozila po novi navigaciji, ne sme povoziti nove strani. */
    class Zeton {
        private val g = java.util.concurrent.atomic.AtomicInteger()
        fun nova(): Int = g.incrementAndGet()
        fun veljaven(z: Int): Boolean = g.get() == z
    }

    fun html(naslov: String, sporocilo: String, razlog: String, gumb: String, gostitelj: String, url: String,
             jezik: String, b: SslNapaka.Barve): String =
        SslNapaka.html(naslov, sporocilo, razlog, gumb, gostitelj, url, jezik, b, ponoviNaslov(url) ?: PONOVI_URL)
}
