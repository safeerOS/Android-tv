package si.safeer.tv.os

import java.io.InputStream

/**
 * Cista pravila spletnega vira (SpletniVir), ki jih je mogoce preizkusiti v navadnem JVM (pregled TV 242, D3).
 */
object SpletniVirPravila {
    private val RX_2160 = Regex("(?:2160p?|4k|uhd)")
    private val RX_1440 = Regex("(?:1440p?|2k)")
    private val RX_1080 = Regex("1080p?|full[- ]?hd|fhd")
    private val RX_720 = Regex("720p?|\\bhd\\b")
    private val RX_480 = Regex("480p?|\\bsd\\b")

    /** Navidezna visina (2160, 1440, 1080, 720, 480 ali 0) iz malih crk besedila kandidata. */
    fun kakovost(vse: String): Int = when {
        RX_2160.containsMatchIn(vse) -> 2160
        RX_1440.containsMatchIn(vse) -> 1440
        RX_1080.containsMatchIn(vse) -> 1080
        RX_720.containsMatchIn(vse) -> 720
        RX_480.containsMatchIn(vse) -> 480
        else -> 0
    }

    // shortcut: kratek seznam dvodelnih pripon namesto celotnega seznama javnih pripon (PSL); dopolni, ko se pojavi nova.
    private val DVODELNE = setOf("co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "com.au", "net.au", "org.au", "co.nz", "co.jp",
        "com.br", "co.za", "com.tr", "co.in", "com.mx", "com.cn", "com.ar", "co.kr", "com.sg", "com.hk")
    private val RX_IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** Kljuc domene za glave toka: zadnji dve labeli, za dvodelne pripone (co.uk) tri; naslov IP in kratko ime cela. */
    fun domena(gostitelj: String): String {
        val g = gostitelj.lowercase()
        val l = g.split('.')
        if (l.size <= 2 || RX_IPV4.matches(g)) return g
        return l.takeLast(if (l.takeLast(2).joinToString(".") in DVODELNE) 3 else 2).joinToString(".")
    }

    /** Prebere najvec [najvec] bajtov; ostalo opusti (odgovor brez meje bi napolnil pomnilnik televizorja). */
    fun beriDo(vhod: InputStream, najvec: Int): ByteArray {
        val izhod = java.io.ByteArrayOutputStream()
        val medp = ByteArray(8 * 1024)
        while (izhod.size() < najvec) {
            val n = vhod.read(medp, 0, minOf(medp.size, najvec - izhod.size()))
            if (n < 0) break
            izhod.write(medp, 0, n)
        }
        return izhod.toByteArray()
    }

    /** Stran kanala YouTuba: ime, /channel/, /c/ ali /user/ z zavihkom ali brez. Naslov /live (prenos v zivo) in YouTube Music nista tu. */
    private val RX_KANAL = Regex("(?i)^https?://(?:(?:www|m)\\.)?youtube\\.com/(?:@|channel/|c/|user/)[^/?#]+(?!/live(?:[/?#]|$))(?:[/?#].*)?$")

    /** Zadetek, ki ga lahko odpremo kot posnetek: stran kanala nima cesa predvajati in se je odprla s crno sliko. */
    fun predvajljivZadetek(povezava: String): Boolean = !RX_KANAL.matches(povezava.trim())

    /** Visina pomanjsane ikone pri sirini [cilj]; nikoli manj kot 1 (createScaledBitmap z 0 vrze izjemo). */
    fun visinaIkone(cilj: Int, sirina: Int, visina: Int): Int = (cilj * visina / sirina).coerceAtLeast(1)
}
