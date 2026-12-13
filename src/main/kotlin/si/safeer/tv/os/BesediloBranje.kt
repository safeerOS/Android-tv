package si.safeer.tv.os

import java.io.InputStream

/** Branje besedilne datoteke z mejo (pregled D1, najdba 2): iz vira nikoli vec kot [najvec] + 1 bajtov. Preizkus: tests/BesediloBranjeTest.kt. */
object BesediloBranje {
    /** Prebrani bajti (najvec [najvec]) in ali je vir vseboval se vec. */
    class Izid(val bajti: ByteArray, val prevelika: Boolean)

    /** Prebere do [n] bajtov (krajse le ob koncu vira); nadomestek za InputStream.readNBytes, ki zahteva API 33 (min je 28). */
    fun beriDo(vir: InputStream, n: Int): ByteArray {
        val b = ByteArray(n); var d = 0
        while (d < n) { val k = vir.read(b, d, n - d); if (k < 0) break; d += k }
        return if (d == n) b else b.copyOf(d)
    }

    fun preberi(vir: InputStream, najvec: Int): Izid {
        val vse = beriDo(vir, najvec + 1)
        return Izid(vse.copyOf(minOf(vse.size, najvec)), vse.size > najvec)
    }
}
