package si.safeer.tv.os

/** Cakanje na prost vhodni medpomnilnik dekoderja; brez Androida, da se da preizkusiti na JVM. */
object ZaslonVhod {
    /**
     * Indeks prostega medpomnilnika ali -1, ko seja ne tece vec. Kadar izhod prazni svoja nit ([izhodVodiNit]), ga
     * bralna nit NE prazni: izhodna nit kljucavnico drzi med cakanjem na sliko in jo takoj vzame nazaj, zato bralna
     * nanjo caka vec sekund (21. 12. 2026: 1,7 MB neprebranih slik na TV, 0,3-7 slik/s do prekinitve povezave).
     */
    fun cakaj(tece: () -> Boolean, vzemi: () -> Int, izhodVodiNit: () -> Boolean, izprazni: () -> Unit): Int {
        while (tece()) {
            val i = vzemi()
            if (i >= 0) return i
            if (!izhodVodiNit()) izprazni()
        }
        return -1
    }
}
