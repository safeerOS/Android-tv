package si.safeer.tv.os

/** Pravila podnapisov v predvajalnikih brez Androida (izklop, slikovne sledi, cakajoci samodejni podnapis). */
object PodnapisiPravila {
    // Delci mime/codecs, ki pomenijo slikovno sled (PGS, VobSub, DVB); primerjava brez razlike velikosti crk in z "vsebuje",
    // ker Format.codecs na napravah ni zagotovljen v obliki »application/pgs« (lastnik pregled 12. 12. 2026).
    private val SLIKOVNI = listOf("pgs", "vobsub", "dvb")

    /**
     * Slikovne sledi (PGS, DVB, VobSub) prikaz podnapisov izpusti (Podnapisi.Prikaz.onCues, TextView), zato niso besedilne in jih
     * meni podnapisov NE ponuja (postena omejitev: bitmap prikaza ni); neznan mime ostane.
     * Pri razclenjevanju med branjem (setSubtitleParserFactory) Media3 vgrajeno sled pokaze kot application/x-media3-cues, izvirni mime pa
     * ostane v [kodeki] (Format.codecs, lahko tudi vec, loceno z vejico), zato gledamo oboje.
     */
    fun besedilnaSled(mime: String?, kodeki: String? = null): Boolean =
        listOfNotNull(mime, kodeki).none { n -> val m = n.lowercase(); SLIKOVNI.any { it in m } }

    /** Datoteka ima podnapisne sledi, vendar samo slikovne (uporabniku povemo, da niso podprte). Brez sledi: false. */
    fun samoSlikovne(sledi: List<Pair<String?, String?>>): Boolean =
        sledi.isNotEmpty() && sledi.none { (m, k) -> besedilnaSled(m, k) }

    /** Gumb za podnapise je pri videu vedno viden: izklop mora biti dosegljiv tudi, ko sledi se ni (ali je samo slikovna). */
    @Suppress("UNUSED_PARAMETER")
    fun gumbViden(jeVideo: Boolean, imaSledi: Boolean, imaDodatek: Boolean): Boolean = jeVideo

    // Bajti Windows-1250, ki jih imajo slovenscina in hrvascina (Š Ž š ž Č č Ć ć Đ đ): v cirilici (1251) so to le redke crke.
    private val SL_HR = setOf(0x8A, 0x8E, 0x9A, 0x9E, 0xC8, 0xE8, 0xC6, 0xE6, 0xD0, 0xF0)

    /**
     * Kodiranje podnapisa, ki ni UTF-8/UTF-16: stari slovenski podnapisi so Windows-1250, cirilica (ru, sr, mk ...) pa
     * Windows-1251. Cirilica ima vsako crko med bajti >= 0x80, ki niso c, s, z ..., slovenscina in druge srednjeevropske
     * pisave pa taksnih bajtov malo; zato odloca njihov delez (>= 20 % datoteke).
     */
    fun rezervnoKodiranje(podatki: ByteArray): String {
        if (podatki.isEmpty()) return "windows-1250"
        val tuji = podatki.count { it < 0 && (it.toInt() and 0xFF) !in SL_HR }
        return if (tuji * 100 >= podatki.size * 20) "windows-1251" else "windows-1250"
    }

    enum class ObPremoru { POCISTI, CAKAJ, DODAJ }

    /** Najden podnapis caka na premor: drug posnetek ali uporabnikov izklop ga pocistita, sicer ga dodamo ob premoru. */
    fun cakajoci(kljucCakajocega: String, kljucZdaj: String, premor: Boolean, izklopljeno: Boolean): ObPremoru = when {
        kljucCakajocega != kljucZdaj || izklopljeno -> ObPremoru.POCISTI
        premor -> ObPremoru.DODAJ
        else -> ObPremoru.CAKAJ
    }

    /** Samodejni podnapis (dodajSamodejno vklopi jezik in s tem razveljavi izklop) le, ce ga uporabnik ni izklopil. */
    fun samodejniDovoljen(izklopljeno: Boolean): Boolean = !izklopljeno
}
