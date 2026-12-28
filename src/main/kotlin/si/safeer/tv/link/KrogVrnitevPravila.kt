package si.safeer.tv.link

/**
 * Vrnitev odstranjene naprave potrdi naprava s polnim dostopom (lastnik 27. 12. 2026). Isti predlog pride z vsakim sporocilom kroga:
 * uporabnika vprasamo enkrat, po Zavrni (tudi tipka Nazaj) pa za isto napravo dan ne vprasa nihce vec. Brez Androida.
 */
class KrogVrnitevPravila<P> {
    private class Vnos<P>(val predlog: P, val nastal: Long)
    private val cakajoci = LinkedHashMap<String, Vnos<P>>()

    /** Vrne true, ce je treba uporabnika vprasati na novo. [zavrnjenoOb]: kdaj je ta [kljuc] nazadnje zavrnil (0 = nikoli). */
    @Synchronized fun prejmi(kljuc: String, predlog: P, zavrnjenoObZdaj: () -> Long, zdaj: Long, odstranjenoOb: Long = 0L): Boolean {
        // Cas zavrnitve se prebere pod kljucavnico: hkraten [odlocen] po Zavrni istega predloga ne pusti nazaj.
        val zavrnjenoOb = zavrnjenoObZdaj()
        // Odstranitev po zavrnitvi je nova odlocitev; lastna odjava odstranjene naprave ni.
        if (zavrnjenoOb > 0 && odstranjenoOb <= zavrnjenoOb && zdaj - zavrnjenoOb in 0 until MIR_PO_ZAVRNITVI_MS) return false
        val nov = kljuc !in cakajoci
        if (nov && cakajoci.size >= KrogProsnjaPravila.NAJVEC_CAKAJOCIH) return false
        cakajoci[kljuc] = Vnos(predlog, cakajoci[kljuc]?.nastal ?: zdaj)
        return nov
    }

    /** Najstarejsi predlog, ki je se [veljaven]; druge pozabi. */
    @Synchronized fun naslednji(veljaven: (P) -> Boolean): P? {
        cakajoci.values.removeAll { !veljaven(it.predlog) }
        return cakajoci.values.minByOrNull { it.nastal }?.predlog
    }

    @Synchronized fun odlocen(kljuc: String) { cakajoci.remove(kljuc) }

    companion object {
        const val MIR_PO_ZAVRNITVI_MS = 24 * 3_600_000L

        /** Ime druge naprave za vprasanje: brez novih vrstic in nevidnih znakov (tudi smeri pisave), najvec [najvec] znakov. */
        fun cistoIme(ime: String, najvec: Int = 40): String =
            ime.replace(Regex("[\\p{C}\\p{Z}]+"), " ").trim().take(najvec).dropLastWhile { it.isHighSurrogate() }.trim()
    }
}
