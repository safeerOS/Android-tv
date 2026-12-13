package si.safeer.tv.os

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Branje javnih virov (Arhiv, JavnaLast, IzvirniJeziki; odlocitev lastnika, pregled D1, najdba 18): meja velikosti
 * odgovora, casovna meja, najvec [NAJVEC_SKOKOV] preusmeritev, ki jim sledimo sami; vsak skok https in nikoli na zaseben
 * naslov (https -> http ne). Meje so radodarne (iskanje archive.org ~ nekaj sto kB, metadata velikih zbirk nekaj MB).
 * Preizkus: tests/JavnoBranjeTest.kt (z lazno povezavo, brez omrezja).
 */
object JavnoBranje {
    const val NAJVEC_SKOKOV = 3
    const val NAJVEC_BAJTOV = 16L * 1024 * 1024

    /** Odgovor ene povezave: [koda], glave po imenu, telo (lahko null) in zapiranje. */
    class Odgovor(val koda: Int, private val glave: Map<String, String> = emptyMap(), val telo: InputStream? = null,
                  private val zapri: () -> Unit = {}) : java.io.Closeable {
        fun glava(ime: String): String? = glave.entries.firstOrNull { it.key.equals(ime, ignoreCase = true) }?.value
        /** Besedilo UTF-8 ali null, ce je telo daljse od [najvec] bajtov (steje sproti, ne zaupa Content-Length). */
        fun beri(najvec: Long = NAJVEC_BAJTOV): String? =
            telo?.let { t -> NastavitvePravila.beriZMejo(t, najvec)?.toString(Charsets.UTF_8) }
        override fun close() = zapri()
    }

    private fun razresiNaslove(gostitelj: String): List<ByteArray> = java.net.InetAddress.getAllByName(gostitelj).map { it.address }

    fun interface Odpri { fun odpri(naslov: String, rokMs: Int, glave: Map<String, String>): Odgovor }

    /** Navadna povezava brez samodejnih preusmeritev. */
    val NAVADNA = Odpri { naslov, rokMs, glave ->
        val c = URL(naslov).openConnection() as HttpURLConnection
        c.connectTimeout = rokMs; c.readTimeout = rokMs; c.instanceFollowRedirects = false
        glave.forEach { (k, v) -> c.setRequestProperty(k, v) }
        val koda = c.responseCode
        val g = HashMap<String, String>()
        c.getHeaderField("Location")?.let { g["Location"] = it }
        c.getHeaderField("Retry-After")?.let { g["Retry-After"] = it }
        val telo = if (koda in 200..299) c.inputStream else null
        Odgovor(koda, g, telo) { try { c.disconnect() } catch (_: Exception) {} }
    }

    /**
     * Odpre [naslov] (samo https, ne zaseben gostitelj; [dovoliZacetek] sprosti samo zacetni naslov) in sledi preusmeritvam po pravilih zgoraj. Vrne odgovor z
     * dokoncno kodo (klicatelj ga zapre); preusmeritev, ki jo pravila zavrnejo, je IOException.
     */
    fun odpri(naslov: String, rokMs: Int, glave: Map<String, String> = emptyMap(), povezava: Odpri = NAVADNA,
              dovoliZacetek: Boolean = false, razresi: (String) -> List<ByteArray> = ::razresiNaslove): Odgovor {
        var trenutni = naslov
        var skokov = 0
        while (true) {
            val u = try { URL(trenutni) } catch (_: Exception) { throw java.io.IOException("neveljaven naslov") }
            // [dovoliZacetek] (IPTV, odlocitev lastnika): zacetni naslov vira sme biti http ali v domacem omrezju, preusmeritve nikoli.
            val dovoljen = if (dovoliZacetek && skokov == 0) u.protocol.lowercase() in setOf("http", "https") && !u.host.isNullOrBlank()
                else u.protocol.equals("https", ignoreCase = true) && !ZasebniNaslovi.jeZasebenGostitelj(u.host)
            if (!dovoljen) throw java.io.IOException("naslov ni dovoljen")
            // Neodvisni pregled 13. 12. 2026 (najdba 4): javno ime, ki kaze na zasebni naslov (domace omrezje), ne sme skozi.
            // Preverjeno za vsak skok; dobesedni IP se ne razresuje. shortcut: razresitev in povezava sta loceni (DNS rebinding), preverba je mejna.
            if (!(dovoliZacetek && skokov == 0) && !OsPravila.vsiJavni(try { razresi(u.host) } catch (_: Exception) { throw java.io.IOException("gostitelj se ne razresi") }))
                throw java.io.IOException("naslov kaze v zasebno omrezje")
            val o = povezava.odpri(trenutni, rokMs, glave)
            if (o.koda !in 300..399) return o
            val lokacija = o.glava("Location"); o.close()
            if (++skokov > NAJVEC_SKOKOV) throw java.io.IOException("preveliko preusmeritev")
            trenutni = (Preusmeritve.naslednji(trenutni, lokacija) as? Preusmeritve.Skok.Naprej)?.url ?: throw java.io.IOException("preusmeritev zavrnjena")
        }
    }
}
