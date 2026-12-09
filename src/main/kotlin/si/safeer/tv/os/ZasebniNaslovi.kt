package si.safeer.tv.os

import java.util.Locale

/**
 * Ali je gostitelj zaseben (zanka, domace omrezje, lokalno ime). Samo po zapisu naslova, brez razresevanja DNS
 * (pregled 9. 12. 2026, V-M1 in V-M2: SSRF v domace omrezje). Ime, ki ga DNS razresi na zasebni naslov, tu ne
 * velja za zasebno; to ostane mejna omejitev (shortcut: samo zapis, ne razresitev - dodati PreverjenDns, ce se pokaze potreba).
 */
object ZasebniNaslovi {
    fun jeZasebenGostitelj(gostitelj: String?): Boolean {
        var g = (gostitelj ?: "").trim().lowercase(Locale.ROOT).trimEnd('.')
        if (g.startsWith("[") && g.endsWith("]")) g = g.substring(1, g.length - 1)
        if (g.isEmpty()) return false
        if (g.contains(':')) return jeZasebenIpv6(g)
        val deli = g.split('.')
        if (deli.size == 4 && deli.all { it.isNotEmpty() && it.all(Char::isDigit) && it.length <= 3 }) {
            val s = deli.map { it.toInt() }
            if (s.any { it > 255 }) return false
            return s[0] == 0 || s[0] == 10 || s[0] == 127 ||
                (s[0] == 169 && s[1] == 254) || (s[0] == 172 && s[1] in 16..31) || (s[0] == 192 && s[1] == 168) ||
                (s[0] == 100 && s[1] in 64..127)
        }
        if (!g.contains('.')) return true // enojno ime (npr. »nas«): samo v domacem omrezju
        return g == "localhost" || LOKALNE_PRIPONE.any { g.endsWith(it) }
    }

    private val LOKALNE_PRIPONE = listOf(".localhost", ".local", ".lan", ".internal", ".home.arpa", ".localdomain", ".intranet")

    private fun jeZasebenIpv6(g: String): Boolean {
        if (g == "::" || g == "::1") return true
        if (g.startsWith("::ffff:")) return jeZasebenGostitelj(g.removePrefix("::ffff:"))
        return g.startsWith("fc") || g.startsWith("fd") || g.startsWith("fe8") || g.startsWith("fe9") || g.startsWith("fea") || g.startsWith("feb")
    }
}
