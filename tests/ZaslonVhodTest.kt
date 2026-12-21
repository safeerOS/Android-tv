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
    println("ZaslonVhodTest: OK")
}
