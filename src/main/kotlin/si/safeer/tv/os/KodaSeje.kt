package si.safeer.tv.os

import java.security.SecureRandom

/**
 * Vrednost, ki ne sme v dodatke namere (zeton streznika, pregled D1, najdba 17, odlocitev lastnika): v namero gre samo
 * nakljucna koda, vrednost ostane v pomnilniku procesa. Koda ni enkratna (dejavnost jo prebere ob vsakem ponovnem
 * ustvarjanju, npr. zasuk zaslona); najvec [najvec] vnosov, najstarejsi odpade. Po smrti procesa koda ne odpre nicesar.
 * Preizkus: tests/KodaSejeTest.kt.
 */
class KodaSeje<T : Any>(private val najvec: Int = 64) {
    private val nakljucje = SecureRandom()
    private val vnosi = object : LinkedHashMap<String, T>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, T>?) = size > najvec
    }

    @Synchronized fun shrani(v: T): String {
        val b = ByteArray(16).also { nakljucje.nextBytes(it) }
        val koda = b.joinToString("") { "%02x".format(it) }
        vnosi[koda] = v
        return koda
    }

    @Synchronized fun poisci(koda: String?): T? = if (koda == null) null else vnosi[koda]
}
