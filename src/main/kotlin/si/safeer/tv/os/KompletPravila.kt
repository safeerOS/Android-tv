package si.safeer.tv.os

import org.json.JSONObject

object KompletPravila {
    data class Vnos(val url: String, val sha256: String)

    /** Samo okus os na TV vrne manjkajoce iz [Sosed.BRSKALNIK, Sosed.TRGOVINA] v tem vrstnem redu; drugje prazno. */
    fun manjkajoci(jeTv: Boolean, smoOs: Boolean, namesceni: Set<String>): List<String> {
        if (!jeTv || !smoOs) return emptyList()
        // Uporabimo fiksne nize, da se izognemo odvisnosti od Androidovega Sosed.kt v JVM preizkusu
        val potrebni = listOf("si.safeer.tv", "si.safeer.trgovina")
        return potrebni.filter { it !in namesceni }
    }

    /**
     * Vnosi za pakete, ki jih razlicice.json ponuja. Oblika je gnezdena kot v Posodobitve.preveri:
     * {"android": {"si.safeer.tv": {url, sha256, ...}}}. Tedenski pregled 4. 11. 2026 (S2): prej je pravilo iskalo ploski
     * kljuc "android.si.safeer.tv", ki ga ni, in komplet se ni namestil nikoli; preizkus je tekel na izmisljeni obliki.
     * Paketa, ki ga v razlicice.json ni (si.safeer.trgovina 4. 11. 2026), ne ponudimo. null, ce je kateri ponujeni vnos
     * pokvarjen (ne https, sha256 ni 64 znakov) -> takrat NE namescamo nic.
     */
    fun vnosi(manifest: JSONObject, paketi: List<String>): Map<String, Vnos>? {
        val rezultat = mutableMapOf<String, Vnos>()
        val android = manifest.optJSONObject("android") ?: return emptyMap()
        for (paket in paketi) {
            val vnosJson = android.optJSONObject(paket) ?: continue
            val u = vnosJson.optString("url")
            val s = vnosJson.optString("sha256")
            if (!u.startsWith("https://") || s.length != 64) return null
            rezultat[paket] = Vnos(u, s.lowercase())
        }
        return rezultat
    }

    /**
     * Zaporedna namestitev (pregled D1, najdba 14, odlocitev lastnika): vrsta paketov se namesca po enega; naslednji je prvi,
     * ki se ni namescen. Brez tega so se seje vseh paketov sprozile naenkrat in dvojni klic je izbrisal datoteke prvega.
     */
    fun naslednjiZaNamestitev(vrsta: List<String>, namesceni: Set<String>): String? = vrsta.firstOrNull { it !in namesceni }

    /**
     * Neodvisni pregled 13. 12. 2026 (najdba 6): paket je namescen, ko je zaupanja vreden IN je njegova razlicica VISJA od tiste pred
     * namestitvijo ([prej] = -1, ce ga ni bilo). Pri POSODOBITVI je paket ze namescen, zato zgolj prisotnost ni dokaz; brez tega je
     * zanka izstopila takoj, zaklep se je sprostil, sistemski pogovor pa je se tekel.
     */
    fun jeNamescen(zaupan: Boolean, prej: Long, zdaj: Long): Boolean = zaupan && zdaj > prej

    /**
     * Neodvisni pregled 13. 12. 2026 (najdba 6): APK z isto (ali nizjo) kodo kot ze namescen paket se ne namesca; sistem ga zavrne in vrsta bi
     * zaman cakala cel rok. [prej] = -1: paketa ni; [apk] = null: kode ni bilo mogoce prebrati (namestimo kot doslej).
     */
    fun potrebnaNamestitev(prej: Long, apk: Long?): Boolean = prej < 0 || apk == null || apk > prej

    /** Besedilo polozaja v vrsti: »2/3«. Paketa, ki ga v vrsti ni, ne oznacimo. */
    fun polozaj(vrsta: List<String>, paket: String): String = vrsta.indexOf(paket).let { if (it < 0) "" else "${it + 1}/${vrsta.size}" }

    enum class Napaka { NI_NA_VOLJO, PAKET, SPLOSNA }

    /**
     * Sporocilo ob neuspehu (lastnik 20. 12. 2026, klik na Safeer Store na TV): paketa ni v razlicice.json -> »ni na voljo«
     * (ponovni poskus ne pomaga); padel prenos paketa -> ime paketa; sicer splosno »poskusi pozneje«.
     */
    fun napaka(niNaVoljo: Boolean, trenutenPaket: String): Napaka = when {
        niNaVoljo -> Napaka.NI_NA_VOLJO
        trenutenPaket.isNotEmpty() -> Napaka.PAKET
        else -> Napaka.SPLOSNA
    }

    /** Ena komplet-namestitev naenkrat: drugi klic med prvim se zavrne (ne brise datotek prvega). Vrne true, ce je klicatelj dobil vrsto. */
    class Vrata { private val v = java.util.concurrent.atomic.AtomicBoolean(false); fun vstopi() = v.compareAndSet(false, true); fun izstopi() = v.set(false) }
}
