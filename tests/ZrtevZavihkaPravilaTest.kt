package si.safeer.tv

import si.safeer.tv.ZrtevZavihkaPravila.Kandidat

/** Kateri zavihek se zapre, ko jih je preveč (pregled 2.1.241, A4: zapiral je tudi predvajajoče in neoddane obrazce, brez obvestila). */
fun main() {
    val p = ZrtevZavihkaPravila
    fun k(id: String, nedavnost: Int, predvaja: Boolean = false, umazan: Boolean = false) = Kandidat(id, nedavnost, predvaja, umazan)
    // Najdlje neuporabljen (največja nedavnost) med nezaščitenimi.
    check(p.izberi(listOf(k("a", 1), k("b", 3), k("c", 2)))?.id == "b")
    // Zavihek, ki predvaja, in zavihek z neoddanim obrazcem sta zaščitena, dokler obstaja drug.
    check(p.izberi(listOf(k("a", 1), k("b", 3, predvaja = true), k("c", 2)))?.id == "c")
    check(p.izberi(listOf(k("a", 1), k("b", 3, umazan = true), k("c", 2, predvaja = true)))?.id == "a")
    // Vsi zaščiteni: vendar se mora en zapreti (omejitev RAM); najdlje neuporabljen.
    check(p.izberi(listOf(k("a", 1, predvaja = true), k("b", 3, umazan = true)))?.id == "b")
    // Neznana nedavnost (Int.MAX_VALUE) je najstarejša kot doslej.
    check(p.izberi(listOf(k("a", 5), k("b", Int.MAX_VALUE)))?.id == "b")
    check(p.izberi(emptyList()) == null)
    println("ZrtevZavihkaPravilaTest: OK")
}
