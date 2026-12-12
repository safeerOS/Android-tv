package si.safeer.tv.os

/** Pravila podnapisov v predvajalnikih brez Androida (izklop, slikovne sledi, cakajoci samodejni podnapis). */
object PodnapisiPravila {
    private val SLIKOVNI = setOf("application/pgs", "application/dvbsubs", "application/vobsub")

    /**
     * Slikovne sledi (PGS, DVB, VobSub) prikaz podnapisov izpusti (Podnapisi.Prikaz.onCues), zato niso besedilne; neznan mime ostane.
     * Pri razclenjevanju med branjem (setSubtitleParserFactory) Media3 vgrajeno sled pokaze kot application/x-media3-cues, izvirni mime pa
     * ostane v [kodeki] (Format.codecs), zato gledamo oboje.
     */
    fun besedilnaSled(mime: String?, kodeki: String? = null): Boolean =
        mime?.lowercase() !in SLIKOVNI && kodeki?.split(',')?.none { it.trim().lowercase() in SLIKOVNI } != false

    /** Gumb za podnapise je pri videu vedno viden: izklop mora biti dosegljiv tudi, ko sledi se ni (ali je samo slikovna). */
    @Suppress("UNUSED_PARAMETER")
    fun gumbViden(jeVideo: Boolean, imaSledi: Boolean, imaDodatek: Boolean): Boolean = jeVideo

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
