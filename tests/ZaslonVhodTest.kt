package si.safeer.tv.os

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Lazni dekoder: [MEST] vhodnih medpomnilnikov, 2 ms na sliko; prazni() ima isto zaklepanje kot ZaslonOdjemalec.izprazni. */
private class LazniDekoder {
    val prosta = Semaphore(MEST)
    val noter = ArrayBlockingQueue<Int>(MEST)
    val ven = ArrayBlockingQueue<Int>(1000)
    @Volatile var tece = true
    @Volatile var prikazanih = 0

    val dekoder = Thread {
        while (tece) {
            val s = noter.poll(20, TimeUnit.MILLISECONDS) ?: continue
            Thread.sleep(2); prosta.release(); ven.put(s)
        }
    }.also { it.isDaemon = true }

    @Synchronized
    fun prazni(prvicMs: Long) {
        var cakaj = prvicMs
        while (true) {
            ven.poll(cakaj, TimeUnit.MILLISECONDS) ?: break
            cakaj = 0L
            prikazanih++
        }
    }

    companion object { const val MEST = 8 }
}

/** Cas (ms), v katerem gre sunek slik skozi dekoder; ce traja vec kot [rokMs], vrne rok. */
private fun sunek(slik: Int, zNitjo: Boolean, rokMs: Long): Long {
    val d = LazniDekoder()
    d.dekoder.start()
    val izris = Thread { while (d.tece) d.prazni(50) }.also { it.isDaemon = true }
    if (zNitjo) izris.start()
    val zacetek = System.nanoTime()
    fun ms() = (System.nanoTime() - zacetek) / 1_000_000
    for (n in 0 until slik) {
        val i = ZaslonVhod.cakaj({ ms() < rokMs }, { if (d.prosta.tryAcquire(10, TimeUnit.MILLISECONDS)) 0 else -1 },
            { izris.isAlive }, { d.prazni(0) })
        if (i < 0) break
        d.noter.put(n)
    }
    while (d.prikazanih < slik && ms() < rokMs) { if (zNitjo) Thread.sleep(1) else d.prazni(5) }
    val trajalo = ms()
    d.tece = false
    return minOf(trajalo, rokMs)
}

private fun slika(n: Int, kljucna: Boolean = false, bajtov: Int = 1) = VrstaSlik.Slika(ByteArray(bajtov), n.toLong(), kljucna)

private fun izprazni(v: VrstaSlik): List<Int> = generateSequence { if (v.stevilo > 0) v.vzemi()!!.zig!!.toInt() else null }.toList()

/** Vrsta med branjem omrezja in dekoderjem: branje nikoli ne caka, izpust nikoli ne pusti slik brez kljucne. */
private fun vrsta() {
    // Sunek 15 slik (ponovni zagon zajema na racunalniku) gre skozi brez izgube.
    var v = VrstaSlik()
    check((1..15).all { v.dodaj(slika(it), 0L) } && izprazni(v) == (1..15).toList()) { "sunek 15 slik" }
    // Poln dekoder: branje ne obstane, vrsta ostane omejena, izguba se javi in do kljucne ne gre nic naprej.
    v = VrstaSlik(meja = 4)
    check((1..4).all { v.dodaj(slika(it), 0L) })
    check(!v.dodaj(slika(5), 0L) && v.stevilo == 0) { "polna vrsta: izguba" }
    check(!v.dodaj(slika(6), 10L) && v.stevilo == 0) { "vmesna slika brez kljucne ne gre v dekoder" }
    check(v.dodaj(slika(7, kljucna = true), 20L) && v.dodaj(slika(8), 30L) && izprazni(v) == listOf(7, 8)) { "od kljucne naprej" }
    // Poln, nova je kljucna: starejse odpadejo brez izgube.
    v = VrstaSlik(meja = 4)
    (1..4).forEach { v.dodaj(slika(it), 0L) }
    check(v.dodaj(slika(5, kljucna = true), 0L) && izprazni(v) == listOf(5)) { "kljucna nadomesti zaostanek" }
    // Kratka vrsta pred kljucno se ne zavrze (brez vidnega preskoka).
    v = VrstaSlik()
    v.dodaj(slika(1), 0L); v.dodaj(slika(2, kljucna = true), 0L)
    check(izprazni(v) == listOf(1, 2)) { "kratka vrsta ostane" }
    // Tudi velike slike ne napolnijo pomnilnika.
    v = VrstaSlik(mejaBajtov = 100)
    check(v.dodaj(slika(1, bajtov = 60), 0L) && !v.dodaj(slika(2, bajtov = 60), 0L) && v.stevilo == 0) { "meja bajtov" }
    check(v.dodaj(slika(3, kljucna = true, bajtov = 500), 0L)) { "ena velika kljucna gre skozi" }
    // Kljucne ni (star racunalnik zahteve ne pozna): po roku slike spet tecejo, slika ne zamrzne.
    v = VrstaSlik(meja = 1)
    v.dodaj(slika(1), 0L); v.dodaj(slika(2), 0L)
    check(!v.dodaj(slika(3), VrstaSlik.CAKAJ_KLJUCNO_MS - 1) && v.dodaj(slika(4), VrstaSlik.CAKAJ_KLJUCNO_MS)) { "rok cakanja na kljucno" }
    // Konec seje zbudi nit, ki caka.
    v = VrstaSlik()
    var konec = false
    val nit = Thread { konec = v.vzemi() == null }.also { it.start() }
    Thread.sleep(30); v.zapri(); nit.join(2000)
    check(konec && !v.dodaj(slika(1), 0L)) { "zapri" }
}

fun main() {
    // Ob praznem vhodu izhod, ki ga vodi svoja nit, ostane tej niti; brez nje ga prazni bralna nit.
    for (vodi in listOf(true, false)) {
        var praznjenj = 0
        var poskusov = 0
        val i = ZaslonVhod.cakaj({ true }, { if (++poskusov > 3) 7 else -1 }, { vodi }, { praznjenj++ })
        check(i == 7 && praznjenj == (if (vodi) 0 else 3)) { "vodi=$vodi: indeks $i, praznjenj $praznjenj" }
    }
    check(ZaslonVhod.cakaj({ false }, { 1 }, { true }, { }) == -1) { "ustavljena seja vrne -1" }
    for (zNitjo in listOf(true, false)) {
        val t = sunek(400, zNitjo, 15_000)
        println("sunek 400 slik, izhodna nit=$zNitjo: $t ms")
        check(t < 5_000) { "sunek je obstal (izhodna nit=$zNitjo): $t ms" }
    }
    vrsta()
    // Sunek dekodiranih slik: na zaslon gresta zadnji dve, starejse se izpustijo; brez sunka se ne izpusti nic.
    check(listOf(0, 1, 2, 3, 9).map { ZaslonVhod.izpusti(it) } == listOf(0, 0, 0, 1, 7)) { "izpust ob sunku" }
    println("ZaslonVhodTest: OK")
}
