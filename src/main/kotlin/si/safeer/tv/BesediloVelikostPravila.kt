package si.safeer.tv

/**
 * Velikost besedila v brskalniku na TV (pregled 2.1.241, C2). Stran je v širini 1280 ([KazalecPravila.PRIVZETA_SIRINA], odločitev
 * lastnika 9. 11. 2026), na zaslonu 960 dp se pomanjša na ~75 %, 16 px besedilo je 12 px. Širina ostane; uporabnik izbere
 * povečavo besedila (textZoom) 100 / 125 / 150 %. Privzeto 100 = videz kot doslej. Cista logika, preizkus tests/BesediloVelikostPravilaTest.kt.
 */
object BesediloVelikostPravila {
    const val STOPENJ = 3
    const val PRIVZETA_STOPNJA = 0

    fun veljavnaStopnja(stopnja: Int): Int = if (stopnja in 0 until STOPENJ) stopnja else PRIVZETA_STOPNJA

    /** Naslednja stopnja ob izbiri v meniju: 100 -> 125 -> 150 -> 100. */
    fun naslednjaStopnja(stopnja: Int): Int = (veljavnaStopnja(stopnja) + 1) % STOPENJ

    /** Vrednost za WebSettings.textZoom (v odstotkih). */
    fun textZoom(stopnja: Int): Int = when (veljavnaStopnja(stopnja)) {
        1 -> 125
        2 -> 150
        else -> 100
    }

    /** Strani v svoji postavitvi (Google prijava, YouTube za TV, PDF, dotik: [KazalecPravila.brezSirine]) ostanejo pri 100. */
    fun zaStran(stopnja: Int, brezSirine: Boolean): Int = if (brezSirine) 100 else textZoom(stopnja)
}
