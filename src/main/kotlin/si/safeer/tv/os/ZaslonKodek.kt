package si.safeer.tv.os

/**
 * Enote NAL v toku zaslona racunalnika (Annex-B) za H.264 in HEVC: vrsta enote in kaj z njo naredi gledalec.
 * Brez Androida, da se da preizkusiti na JVM.
 */
object ZaslonKodek {
    /** Kodeki slike, ki jih gledalec zna, po prednosti; HEVC samo, ce ga naprava strojno dekodira. */
    fun seznam(hevcStrojno: Boolean): List<String> = if (hevcStrojno) listOf("hevc", "h264") else listOf("h264")

    /** Vrsta enote iz prvega bajta za zacetno kodo: H.264 spodnjih 5 bitov, HEVC biti 1-6. */
    fun vrstaEnote(hevc: Boolean, prviBajt: Int): Int =
        if (hevc) (prviBajt shr 1) and 0x3f else prviBajt and 0x1f

    /**
     * HEVC: enote, ki niso slika (VPS 32, SPS 33, PPS 34, AUD 35, SEI 39/40 ...), pocakajo na naslednjo sliko in gredo
     * z njo v dekoder v enem medpomnilniku. H.264 ostane, kot je bil (vsaka enota posebej).
     */
    fun cakaNaSliko(hevc: Boolean, vrsta: Int): Boolean = hevc && vrsta >= 32

    /** H.264: SPS (7) in PPS (8) gresta v dekoder oznacena kot nastavitev. Pri HEVC gredo nastavitve s sliko. */
    fun jeNastavitev(hevc: Boolean, vrsta: Int): Boolean = !hevc && (vrsta == 7 || vrsta == 8)

    /**
     * Rezina: enota, iz katere dekoder naredi sliko. H.264 samo 1 in 5 (enako kot ZigiSlike v link_zaslon.py),
     * HEVC VCL 0-31. Zig slike brez "au" gre na prvo rezino, ker SPS/PPS/SEI/AUD pred njo slike nimajo.
     */
    fun jeRezina(hevc: Boolean, vrsta: Int): Boolean = if (hevc) vrsta in 0..31 else vrsta == 1 || vrsta == 5

    /**
     * Prva rezina slike: rezina, katere glava se zacne z bitom 1 (H.264 first_mb_in_slice = 0 kot ue(v), HEVC
     * first_slice_segment_in_pic_flag). [prviBajtGlave] je prvi bajt za glavo enote NAL. Slika z vec rezinami se steje enkrat.
     */
    fun jePrvaRezina(hevc: Boolean, vrsta: Int, prviBajtGlave: Int): Boolean =
        jeRezina(hevc, vrsta) && (prviBajtGlave and 0x80) != 0

    /** Toliko slik HEVC sme dekoder dobiti, ne da bi vrnil eno samo, preden recemo, da tega toka ne zna. */
    const val SLIK_BREZ_IZHODA = 60

    /**
     * Dekoder HEVC, ki po [SLIK_BREZ_IZHODA] poslanih slikah ni vrnil nobene, toka ne zna: gledalec sejo zahteva znova
     * s H.264. Stejemo slike in ne casa - na pocasni povezavi prva (kljucna) slika lahko prihaja vec sekund.
     */
    fun hevcBrezSlike(hevc: Boolean, poslanihSlik: Int, imaSliko: Boolean): Boolean =
        hevc && !imaSliko && poslanihSlik >= SLIK_BREZ_IZHODA

    /**
     * Ali HEVC na tej napravi se ponudimo: ne, ce je dekoder v tej razlicici aplikacije ze odpovedal. Po posodobitvi
     * aplikacije poskusimo znova.
     */
    fun hevcDovoljen(odpovedalVRazlicici: Long, razlicica: Long): Boolean =
        odpovedalVRazlicici == 0L || odpovedalVRazlicici != razlicica
}
