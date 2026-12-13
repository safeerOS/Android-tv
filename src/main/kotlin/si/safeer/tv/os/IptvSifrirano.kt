package si.safeer.tv.os

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Sifrirane datoteke kanalov seznamov z racunom (pregled D1, najdba 9, odlocitev lastnika): tokovi nosijo uporabnika in geslo,
 * zato .tsv ni v navadnem besedilu. Datoteka je zaporedje kosov AES-256-GCM (64 KB navadnega besedila, nakljucen IV, indeks kosa
 * kot pridruzeni podatek), zato se bere vrstico za vrstico brez branja cele datoteke v pomnilnik. Stara navadna datoteka se bere
 * naprej in se enkrat prepise ([migriraj]); seznami ne smejo izginiti. Preizkus: tests/IptvSifriranoTest.kt (JVM, brez Keystore:
 * 32-bajtni kljuc dobi klicatelj, na TV ga varuje Keystore - [IptvKljuc]).
 */
object IptvSifrirano {
    private val GLAVA = "SAFEIPT1".toByteArray(Charsets.US_ASCII)
    private const val KOS = 64 * 1024
    private val nakljucje = SecureRandom()

    private fun sifra(nacin: Int, kljuc: ByteArray, iv: ByteArray, indeks: Long): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(nacin, SecretKeySpec(kljuc, "AES"), GCMParameterSpec(128, iv))
            updateAAD(ByteBuffer.allocate(8).putLong(indeks).array())
        }

    /**
     * Neodvisni pregled 13. 12. 2026 (srednja najdba): DOKAZANO neveljavna sifrirana datoteka (napacna glava, okrnjen ali spremenjen kos,
     * napacen kljuc). Samo ob njej se seznam zavrze; navaden vhodno-izhodni izpad (USB, disk) ni dokaz in datoteke ne unici.
     */
    class NeveljavnaDatoteka(sporocilo: String, vzrok: Throwable? = null) : IOException(sporocilo, vzrok)

    fun jeSifrirana(f: File): Boolean = try {
        FileInputStream(f).use { v -> BesediloBranje.beriDo(v, GLAVA.size).contentEquals(GLAVA) }
    } catch (_: IOException) { false }

    private class Izhod(private val ven: OutputStream, private val kljuc: ByteArray) : OutputStream() {
        private val medp = ByteArray(KOS)
        private var n = 0
        private var indeks = 0L
        init { ven.write(GLAVA) }
        override fun write(b: Int) { if (n == KOS) kos(); medp[n++] = b.toByte() }
        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off; var ostane = len
            while (ostane > 0) { if (n == KOS) kos(); val k = minOf(ostane, KOS - n); System.arraycopy(b, o, medp, n, k); n += k; o += k; ostane -= k }
        }
        private fun kos() {
            val iv = ByteArray(12).also { nakljucje.nextBytes(it) }
            val ct = sifra(Cipher.ENCRYPT_MODE, kljuc, iv, indeks++).doFinal(medp, 0, n)
            ven.write(ByteBuffer.allocate(4).putInt(ct.size).array()); ven.write(iv); ven.write(ct)
            n = 0
        }
        override fun flush() { ven.flush() }
        override fun close() { try { if (n > 0) kos() } finally { ven.close() } }
    }

    private class Vhod(private val v: InputStream, private val kljuc: ByteArray) : InputStream() {
        private var kos = ByteArray(0)
        private var poz = 0
        private var indeks = 0L
        private var konec = false
        init {
            val g = BesediloBranje.beriDo(v, GLAVA.size)
            if (!g.contentEquals(GLAVA)) throw NeveljavnaDatoteka("ni sifrirana datoteka")
        }
        private fun naslednji(): Boolean {
            val dolzina = BesediloBranje.beriDo(v, 4)
            if (dolzina.isEmpty()) { konec = true; return false }
            if (dolzina.size < 4) throw NeveljavnaDatoteka("okrnjena datoteka")
            val d = ByteBuffer.wrap(dolzina).int
            if (d < 16 || d > KOS + 16) throw NeveljavnaDatoteka("neveljaven kos")
            val iv = BesediloBranje.beriDo(v, 12); val ct = BesediloBranje.beriDo(v, d)
            if (iv.size < 12 || ct.size < d) throw NeveljavnaDatoteka("okrnjena datoteka")
            kos = try { sifra(Cipher.DECRYPT_MODE, kljuc, iv, indeks++).doFinal(ct) } catch (e: java.security.GeneralSecurityException) { throw NeveljavnaDatoteka("kos ni pristen", e) }
            poz = 0
            return true
        }
        override fun read(): Int {
            while (poz >= kos.size) if (konec || !naslednji()) return -1
            return kos[poz++].toInt() and 0xFF
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (poz >= kos.size) if (konec || !naslednji()) return -1
            val k = minOf(len, kos.size - poz); System.arraycopy(kos, poz, b, off, k); poz += k; return k
        }
        override fun close() { v.close() }
    }

    /** Pisalec UTF-8; [kljuc] null = navadno besedilo (Keystore ni na voljo, kot doslej). */
    fun pisalec(f: File, kljuc: ByteArray?): Writer {
        val ven = FileOutputStream(f)
        return OutputStreamWriter(if (kljuc != null) Izhod(ven, kljuc) else ven, Charsets.UTF_8).buffered(32 * 1024)
    }

    /** Bralnik UTF-8: sifrirano datoteko prebere s [kljuc] (null pri sifrirani = IOException), staro navadno kar naravnost. */
    fun bralnik(f: File, kljuc: ByteArray?): BufferedReader {
        val v = FileInputStream(f)
        return try {
            if (jeSifrirana(f)) BufferedReader(InputStreamReader(Vhod(v, kljuc ?: throw IOException("ni kljuca")), Charsets.UTF_8))
            else BufferedReader(InputStreamReader(v, Charsets.UTF_8))
        } catch (e: Exception) { v.close(); throw e }
    }

    private fun odtis(f: File, kljuc: ByteArray?): ByteArray {
        val h = MessageDigest.getInstance("SHA-256")
        bralnik(f, kljuc).use { r -> val b = CharArray(8192); while (true) { val n = r.read(b); if (n < 0) break; h.update(String(b, 0, n).toByteArray(Charsets.UTF_8)) } }
        return h.digest()
    }

    /**
     * Enkratna migracija navadne datoteke v sifrirano: zapis v zacasno, preverba z branjem nazaj (isti odtis vsebine) in sele
     * nato zamenjava. Ob kakrsnikoli tezavi (brez kljuca, napaka pisanja) ostane STARA datoteka nedotaknjena - seznam ne izgine.
     * Vrne true, ce je datoteka po klicu sifrirana.
     */
    /**
     * Neodvisni pregled 13. 12. 2026 (najdba 4): zamenjava [cilj] z [tmp] brez vmesnega brisanja cilja (ob odpovedi ostane stara datoteka).
     * Atomarno, kjer datotecni sistem to zna (notranji pomnilnik); USB (FAT) ne zna, tam REPLACE_EXISTING. Klici ob zamenjavi
     * morajo biti pod skupnim zaklepom (`synchronized(IptvSifrirano)`), da migracija ne prepise svezega prenosa s staro vsebino.
     */
    fun zamenjaj(tmp: File, cilj: File): Boolean = try {
        try { java.nio.file.Files.move(tmp.toPath(), cilj.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
        catch (_: java.nio.file.AtomicMoveNotSupportedException) { java.nio.file.Files.move(tmp.toPath(), cilj.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
        true
    } catch (_: Exception) { false }

    fun migriraj(f: File, kljuc: ByteArray?): Boolean {
        if (!f.exists()) return false
        if (jeSifrirana(f)) return true
        if (kljuc == null) return false
        val tmp = File(f.parentFile, f.name + ".sifr")
        return try {
            val prej = odtis(f, null)
            bralnik(f, null).use { r -> pisalec(tmp, kljuc).use { w -> r.copyTo(w) } }
            if (!MessageDigest.isEqual(prej, odtis(tmp, kljuc))) { tmp.delete(); return false }
            if (!zamenjaj(tmp, f)) { tmp.delete(); return false }
            true
        } catch (_: Exception) { tmp.delete(); false }
    }
}
