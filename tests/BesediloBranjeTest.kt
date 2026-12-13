package si.safeer.tv.os

import java.io.InputStream

/** Vir, ki steje prebrane bajte (preizkus meje branja). */
private class StetiVir(private val skupaj: Int) : InputStream() {
    var prebrano = 0
    override fun read(): Int = if (prebrano >= skupaj) -1 else { prebrano++; 'a'.code }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (prebrano >= skupaj) return -1
        val n = minOf(len, skupaj - prebrano)
        java.util.Arrays.fill(b, off, off + n, 'a'.code.toByte())
        prebrano += n
        return n
    }
}

/** Pregled D1, najdba 2: velika datoteka se ne bere cela v pomnilnik. */
fun main() {
    val velik = StetiVir(50_000_000)
    val i = BesediloBranje.preberi(velik, 1000)
    check(i.bajti.size == 1000 && i.prevelika) { "velika: ${i.bajti.size} ${i.prevelika}" }
    check(velik.prebrano <= 1000 + 65_536) { "prebrano ${velik.prebrano} bajtov (meja 1000 + en blok)" }
    val tocno = BesediloBranje.preberi(StetiVir(1000), 1000)
    check(tocno.bajti.size == 1000 && !tocno.prevelika) { "tocno na meji ni prevelika" }
    val krajsa = BesediloBranje.preberi(StetiVir(10), 1000)
    check(krajsa.bajti.size == 10 && !krajsa.prevelika)
    val prazna = BesediloBranje.preberi(StetiVir(0), 1000)
    check(prazna.bajti.isEmpty() && !prazna.prevelika)
    println("BesediloBranjeTest: OK")
}
