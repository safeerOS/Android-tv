package si.safeer.tv

import si.safeer.tv.ZrtevZavihkaPravila.Kandidat

/** Kateri zavihek se zapre, ko jih je preveč (pregled 2.1.241, A4: zapiral je tudi predvajajoče in neoddane obrazce, brez obvestila). */
fun main() {
    val p = ZrtevZavihkaPravila
    fun k(id: String, nedavnost: Int, predvaja: Boolean = false, umazan: Boolean = false, spi: Boolean = false) = Kandidat(id, nedavnost, predvaja, umazan, spi)
    // Najdlje neuporabljen (največja nedavnost) med nezaščitenimi.
    check(p.izberi(listOf(k("a", 1), k("b", 3), k("c", 2)))?.id == "b")
    // Zavihek, ki predvaja, in zavihek z neoddanim obrazcem sta zaščitena, dokler obstaja drug.
    check(p.izberi(listOf(k("a", 1), k("b", 3, predvaja = true), k("c", 2)))?.id == "c")
    check(p.izberi(listOf(k("a", 1), k("b", 3, umazan = true), k("c", 2, predvaja = true)))?.id == "a")
    // Vsi zaščiteni: nič se ne zapre tiho, odprtje novega zavihka se zavrne (A4, pregled neodvisnega pregledovalca).
    val vsiZasciteni = listOf(k("a", 1, predvaja = true), k("b", 3, umazan = true))
    check(p.izberi(vsiZasciteni) == null && p.zavrni(vsiZasciteni))
    check(!p.zavrni(listOf(k("a", 1), k("b", 3, predvaja = true))))
    check(!p.zavrni(emptyList()))   // samo aktivni zavihek: stara pot (brez kandidatov ni zavrnitve)
    // Speči zavihek gre najprej, tudi če je novejši od budnega.
    check(p.izberi(listOf(k("a", 5), k("b", 1, spi = true), k("c", 3)))?.id == "b")
    check(p.izberi(listOf(k("a", 5, spi = true), k("b", 1, spi = true)))?.id == "a")
    // Speči, ki predvaja ali ima obrazec, ostane zaščiten.
    check(p.izberi(listOf(k("a", 5), k("b", 1, spi = true, umazan = true)))?.id == "a")
    // Neznana nedavnost (Int.MAX_VALUE) je najstarejša kot doslej.
    check(p.izberi(listOf(k("a", 5), k("b", Int.MAX_VALUE)))?.id == "b")
    check(p.izberi(emptyList()) == null)
    println("ZrtevZavihkaPravilaTest: OK")
}
