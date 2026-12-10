package si.safeer.tv.os

import java.net.IDN
import java.net.Inet4Address
import java.net.InetAddress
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
        if (jeNenavadenZapis(g)) return true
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

    /** 127.1, 0x7f.0.0.1, 012.0.0.1: sistem jih lahko razresi drugam, kot kaze zapis. Kot cilj in kot izvor brez zaupanja. */
    fun jeNenavadenZapis(gostitelj: String): Boolean {
        // %31%32%37.0.0.1 in polsiroke stevke: Android jih pred povezavo dekodira.
        if ('%' in gostitelj && ':' !in gostitelj) return true
        val ascii = try { IDN.toASCII(gostitelj, IDN.ALLOW_UNASSIGNED) } catch (_: Exception) { return true }
        val deli = ascii.lowercase(Locale.ROOT).trimEnd('.').split('.')
        if (ascii != gostitelj && deli.all { STEVILKA.matches(it) }) return true
        return deli.size > 1 && deli.all { STEVILKA.matches(it) } &&
            (deli.size != 4 || deli.any { it.startsWith("0x") || (it.length > 1 && it.startsWith("0")) })
    }

    private val LOKALNE_PRIPONE = listOf(".localhost", ".local", ".lan", ".internal", ".home.arpa", ".localdomain", ".intranet")

    private val STEVILKA = Regex("0x[0-9a-f]+|[0-9]+")

    /** Po bajtih, ne po zapisu: ::0001 in ::ffff:c0a8:101 sta isti naslov. Dobesedni IPv6 ne sprozi poizvedbe DNS. */
    private fun jeZasebenIpv6(g: String): Boolean {
        val zapis = g.substringBefore('%')
        if (!zapis.all { it in "0123456789abcdef:." }) return true
        val a = try { InetAddress.getByName(zapis) } catch (_: Exception) { return true }
        if (a is Inet4Address) return jeZasebenGostitelj(a.hostAddress)
        return a.isLoopbackAddress || a.isAnyLocalAddress || a.isLinkLocalAddress || a.isSiteLocalAddress ||
            (a.address[0].toInt() and 0xFE) == 0xFC
    }
}
