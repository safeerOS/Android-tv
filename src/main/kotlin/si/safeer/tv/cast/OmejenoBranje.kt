package si.safeer.tv.cast

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Odgovor, ki ga posilja strezniku, ki mu se ne zaupamo (TOFU pred seznanitvijo), se bere z mejo:
 * zlonamerno sredisce sicer vrne gigabajte in na televizorju z malo pomnilnika sprozi OOM (pregled TV 242, najdba 3).
 */
object OmejenoBranje {
    /** Odgovor /cast/pair/finish nosi ves krog zaupanja (vsak clan nekaj sto bajtov); 1 MiB je obilna meja, a se vedno varna za pomnilnik TV. */
    const val NAJVEC_ODGOVOR = 1024 * 1024

    /** Besedilo (UTF-8) ali null, ce je vhod daljsi od [najvec] bajtov; bere se najvec [najvec] + 1 bajt. */
    fun beri(vhod: InputStream, najvec: Int = NAJVEC_ODGOVOR): String? {
        val izhod = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = vhod.read(buf, 0, minOf(buf.size, najvec + 1 - izhod.size()))
            if (n < 0) break
            izhod.write(buf, 0, n)
            if (izhod.size() > najvec) return null
        }
        return izhod.toString(Charsets.UTF_8.name())
    }
}
