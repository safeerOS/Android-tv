package si.safeer.tv.os

import java.util.concurrent.atomic.AtomicInteger

/** Pregled TV 242 (A2): vzporedno spraševanje dodatkov - stabilen vrstni red, meja na dodatek, najvec 4 hkrati. */
fun main() {
    // 1. Vrstni red = vrstni red vhodov, tudi ce zadnji koncajo prej.
    val trajanja = listOf(300L, 200L, 100L, 10L, 250L, 5L)
    val izid = VzporednoPravila.zberi(trajanja.indices.toList(), 4, 5_000, { -1 }) { i -> Thread.sleep(trajanja[i]); i }
    check(izid == listOf(0, 1, 2, 3, 4, 5)) { "vrstni red: $izid" }
    // 2. Pocasen dodatek ne drzi vseh: doseze rok, ostali so v celoti tam, celota ne caka 5 s.
    val t0 = System.currentTimeMillis()
    val mesan = VzporednoPravila.zberi(listOf(0, 1, 2, 3), 4, 400, { "zamuda$it" }) { i -> if (i == 1) { Thread.sleep(5_000); "pocasen" } else "ok$i" }
    val trajalo = System.currentTimeMillis() - t0
    check(mesan == listOf("ok0", "zamuda1", "ok2", "ok3")) { "zamuda: $mesan" }
    check(trajalo < 2_500) { "pocasen je zadrzal vse: $trajalo ms" }
    // 3. Najvec toliko hkrati, kolikor je niti (4), in vse se opravi.
    val zdaj = AtomicInteger(); val vrh = AtomicInteger()
    val deset = VzporednoPravila.zberi((0 until 10).toList(), VzporednoPravila.NITI, 5_000, { -1 }) { i ->
        val n = zdaj.incrementAndGet(); vrh.accumulateAndGet(n) { a, b -> maxOf(a, b) }; Thread.sleep(60); zdaj.decrementAndGet(); i }
    check(deset == (0 until 10).toList()) { "deset: $deset" }
    check(vrh.get() in 2..VzporednoPravila.NITI) { "hkrati najvec ${vrh.get()}" }
    // 4. Izjema enega dodatka ne podre drugih; prazen vhod.
    val napaka = VzporednoPravila.zberi(listOf(0, 1, 2), 4, 5_000, { -1 }) { i -> if (i == 1) throw IllegalStateException("x") else i }
    check(napaka == listOf(0, -1, 2)) { "izjema: $napaka" }
    check(VzporednoPravila.zberi(emptyList<Int>(), 4, 100, { -1 }) { it }.isEmpty())
    // 5. Neodvisni pregled 13. 12. 2026 (najdba 2): vec dodatkov, kot je niti, prvi se obesijo v branju, ki ga prekinitev ne ustavi:
    //    peti se nikoli ne zacne - zberi() mora vseeno koncati z nadomestki (rok tudi od oddaje).
    run {
        val konec = java.util.concurrent.atomic.AtomicBoolean(false)
        var izid: List<String>? = null
        val nit = Thread { izid = VzporednoPravila.zberi((0 until 6).toList(), 4, 300, { "n$it" }) { i ->
            if (i < 4) { while (!konec.get()) { try { Thread.sleep(50) } catch (_: InterruptedException) { } }; "obvisel$i" } else "ok$i" } }
        nit.isDaemon = true; nit.start(); nit.join(8_000)
        val obvisel = nit.isAlive
        konec.set(true)
        check(!obvisel) { "zberi() obvisi, ko se prve niti ne vrnejo (vrsta brez zacetka)" }
        check(izid == listOf("n0", "n1", "n2", "n3", "n4", "n5")) { "obviseli: $izid" }
    }
    println("VzporednoPravilaTest: OK")
}
