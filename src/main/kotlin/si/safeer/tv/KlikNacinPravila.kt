package si.safeer.tv

/**
 * POSKUS Pointer Events (2.1.242, sklop 5): `VirtualPointerView.performClickOnWebView` je klik poslal kot dotik (touch DOWN/UP),
 * premik pa je miska. Hipoteza: stran na nekaterih straneh (flix2nite.org, flixgo7.org) ob pointerType "touch" ne reagira ali
 * pokaze crn zaslon. Klik kot miska (HOVER_MOVE tik pred pritiskom, TOOL_TYPE_MOUSE) je privzeto IZKLOPLJEN; vklop samo z
 * `adb shell setprop debug.safeer.ab klik=miska` ([AbStikala]). Preizkus tests/KlikNacinPravilaTest.kt.
 */
object KlikNacinPravila {
    enum class Nacin { DOTIK, MISKA }
    enum class Korak { HOVER_MOVE, DOWN, BUTTON_PRESS, BUTTON_RELEASE, UP }
    class Dogodek(val korak: Korak, val zamikMs: Long)

    /** Miska samo ob stikalu in samo za spletne strani; lokalne strani (domov, nastavitve, napake) ostanejo pri dotiku. */
    fun nacin(stikaloMiska: Boolean, url: String?): Nacin =
        if (stikaloMiska && url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))) Nacin.MISKA else Nacin.DOTIK

    /** Zaporedje dogodkov klika; zamik je od zacetka klika (spust 100 ms po pritisku, kot pri dotiku). */
    fun zaporedje(nacin: Nacin): List<Dogodek> = when (nacin) {
        Nacin.DOTIK -> listOf(Dogodek(Korak.DOWN, 0), Dogodek(Korak.UP, 100))
        Nacin.MISKA -> listOf(Dogodek(Korak.HOVER_MOVE, 0), Dogodek(Korak.DOWN, 0), Dogodek(Korak.BUTTON_PRESS, 0),
            Dogodek(Korak.BUTTON_RELEASE, 100), Dogodek(Korak.UP, 100))
    }

    private val VRSTICA = Regex("^SAFEER_PE pointerType=(mouse|touch|pen) isTrusted=(true|false)$")

    /** Vrstica za dnevnik iz konzole strani: samo natancna oblika, drugo besedilo strani ne pride v dnevnik. */
    fun diagnostika(sporocilo: String?): String? = sporocilo?.let { VRSTICA.matchEntire(it)?.let { m -> "pointerType=${m.groupValues[1]} isTrusted=${m.groupValues[2]}" } }

    /** Samo diagnostika (ob stikalu): vsak pointerdown izpise pointerType in isTrusted. Ni del videza ali izdaje. */
    const val DIAGNOSTIKA_JS = "(function(){if(window.__safeerPe)return;window.__safeerPe=1;" +
        "addEventListener('pointerdown',function(e){console.log('SAFEER_PE pointerType='+e.pointerType+' isTrusted='+e.isTrusted)},true)})()"
}
