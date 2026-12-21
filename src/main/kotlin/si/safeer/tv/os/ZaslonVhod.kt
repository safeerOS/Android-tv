package si.safeer.tv.os

import kotlin.concurrent.withLock

/** Cakanje na prost vhodni medpomnilnik dekoderja; brez Androida, da se da preizkusiti na JVM. */
object ZaslonVhod {
    /**
     * Indeks prostega medpomnilnika ali -1, ko seja ne tece vec. Kadar izhod prazni svoja nit ([izhodVodiNit]), ga
     * bralna nit NE prazni: izhodna nit kljucavnico drzi med cakanjem na sliko in jo takoj vzame nazaj, zato bralna
     * nanjo caka vec sekund (21. 12. 2026: 1,7 MB neprebranih slik na TV, 0,3-7 slik/s do prekinitve povezave).
     */
    fun cakaj(tece: () -> Boolean, vzemi: () -> Int, izhodVodiNit: () -> Boolean, izprazni: () -> Unit): Int {
        while (tece()) {
            val i = vzemi()
            if (i >= 0) return i
            if (!izhodVodiNit()) izprazni()
        }
        return -1
    }

    /** Najvec slik enega sunka, ki gredo na zaslon: ena za ta osvezek, ena za naslednjega. */
    private const val PRIKAZI_OB_SUNKU = 2

    /** Koliko najstarejsih od [pripravljenih] dekodiranih slik se ne izrise; dekodirane so, zato slika ostane cela. */
    fun izpusti(pripravljenih: Int): Int = maxOf(0, pripravljenih - PRIKAZI_OB_SUNKU)
}

/**
 * Omejena vrsta celih slik H.264 med nitjo, ki bere omrezje, in nitjo dekoderja (lastnik 21. 12. 2026). Branje nikoli ne
 * caka: dnevnik racunalnika tega dne kaze tri seje, ki so se koncale, ker TV 5 s ni bral.
 *
 * Posamezne vmesne slike ni mogoce izpustiti (naslednje se sklicujejo nanjo), zato polna vrsta odpade cela in do kljucne
 * slike ne gre nic v dekoder. Meja je vecja od sunka 10-15 slik, ki ga racunalnik poslje ob ponovnem zagonu zajema:
 * vrsta 2-4 slik bi ob njem zahtevala kljucno sliko, ta pa pomeni nov ponovni zagon.
 */
class VrstaSlik(private val meja: Int = 30, private val mejaBajtov: Int = 4 * 1024 * 1024) {
    class Slika(val podatki: ByteArray, val zig: Long?, val kljucna: Boolean)

    private val slike = ArrayDeque<Slika>()
    private val zaklep = java.util.concurrent.locks.ReentrantLock()
    private val nova = zaklep.newCondition()
    private var bajtov = 0
    private var izgubaOdMs: Long? = null
    private var konec = false

    val stevilo: Int get() = zaklep.withLock { slike.size }

    /** Nikoli ne caka. False = slika je izgubljena in tok potrebuje kljucno sliko. */
    fun dodaj(s: Slika, zdajMs: Long): Boolean = zaklep.withLock {
        if (konec) return false
        val polna = slike.size >= meja || (slike.isNotEmpty() && bajtov + s.podatki.size > mejaBajtov)
        if (s.kljucna) {
            if (polna || slike.size >= ZAOSTANEK) pocisti()       // od kljucne naprej starejse niso vec potrebne
            izgubaOdMs = null
        } else {
            val od = izgubaOdMs
            if (od != null && zdajMs - od < CAKAJ_KLJUCNO_MS) return false
            izgubaOdMs = null
            if (polna) { pocisti(); izgubaOdMs = zdajMs; return false }
        }
        slike.addLast(s); bajtov += s.podatki.size
        nova.signal()
        true
    }

    /** Naslednja slika; caka nanjo. Null = seja se je koncala. */
    fun vzemi(): Slika? = zaklep.withLock {
        while (slike.isEmpty() && !konec) nova.await()
        if (konec) null else slike.removeFirst().also { bajtov -= it.podatki.size }
    }

    fun zapri() = zaklep.withLock { konec = true; pocisti(); nova.signalAll() }

    private fun pocisti() { slike.clear(); bajtov = 0 }

    companion object {
        /** Kljucna slika sme prehiteti zaostanek teh slik; krajsi zaostanek dekoder obdela brez preskoka. */
        private const val ZAOSTANEK = 4
        /** Brez kljucne slike toliko casa (star racunalnik zahteve ne pozna): slike spet tecejo, da zaslon ne zamrzne. */
        const val CAKAJ_KLJUCNO_MS = 3_000L
    }
}
