package si.safeer.tv

/** Velikost besedila v brskalniku na TV (pregled 2.1.241, C2: širina 1280 pomanjša besedilo na ~75 %). */
fun main() {
    val p = BesediloVelikostPravila
    // Privzeto brez spremembe videza.
    check(p.PRIVZETA_STOPNJA == 0)
    check(p.textZoom(p.PRIVZETA_STOPNJA) == 100)
    // Tri stopnje 100 / 125 / 150, kroženje.
    check((0 until p.STOPENJ).map { p.textZoom(it) } == listOf(100, 125, 150))
    check(p.naslednjaStopnja(0) == 1 && p.naslednjaStopnja(1) == 2 && p.naslednjaStopnja(2) == 0)
    // Neveljavna shranjena vrednost = privzeto.
    check(p.veljavnaStopnja(-1) == 0 && p.veljavnaStopnja(3) == 0 && p.veljavnaStopnja(99) == 0)
    check(p.naslednjaStopnja(77) == 1)
    // Strani v svoji postavitvi (Google prijava, YouTube za TV, PDF, dotik) ostanejo pri 100.
    check(p.zaStran(2, brezSirine = true) == 100)
    check(p.zaStran(2, brezSirine = false) == 150)
    check(p.zaStran(0, brezSirine = false) == 100)
    println("BesediloVelikostPravilaTest: OK")
}
