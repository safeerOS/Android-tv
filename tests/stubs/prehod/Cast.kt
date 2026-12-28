package si.safeer.tv.cast

/** Nadomestek: pravi KrogZaupanja (brez shrambe) namesto kroga iz nastavitev aplikacije. */
object KrogNaprave {
    @Volatile var krog = KrogZaupanja()
    fun krog(context: android.content.Context): KrogZaupanja = krog

    private val poslusalci = java.util.concurrent.ConcurrentHashMap<String, (android.content.Context) -> Unit>()
    private val umikPoslusalci = java.util.concurrent.ConcurrentHashMap<String, (android.content.Context, Set<String>) -> Unit>()
    fun obUmikuNaprav(ime: String, odziv: (android.content.Context, Set<String>) -> Unit) { umikPoslusalci[ime] = odziv }
    /** Kar v aplikaciji naredi KrogNaprave.krog v k.obUmiku. */
    fun javiUmik(context: android.content.Context, idji: Set<String>) { for (odziv in umikPoslusalci.values) odziv(context, idji) }
    fun obSpremembiKroga(ime: String, odziv: (android.content.Context) -> Unit) { poslusalci[ime] = odziv }
    /** Kar v aplikaciji naredi KrogNaprave.krog v k.obSpremembi. */
    fun javiSpremembo(context: android.content.Context) { for (odziv in poslusalci.values) odziv(context) }
}

class HubUsmerjevalnik {
    interface Shramba {
        fun beri(kljuc: String): String?
        fun pisi(kljuc: String, vrednost: String)
    }
}
