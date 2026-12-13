package si.safeer.tv.os

import si.safeer.tv.os.LinaVmesnikPravila as P

/** Pregled D1, najdba 4: razveljavljen kljuc Keystore se obnovi, ne ostane null za vedno. */
fun main() {
    var izbrisan = 0
    var ustvarjen = 0
    // Kljuc je veljaven: ne brisemo, ne ustvarjamo.
    check(P.kljucAliObnovi({ "stari" }, { izbrisan++ }, { ustvarjen++; "nov" }) == "stari" && izbrisan == 0 && ustvarjen == 0)
    // Ni kljuca: ustvarimo, brez brisanja.
    check(P.kljucAliObnovi<String>({ null }, { izbrisan++ }, { ustvarjen++; "nov" }) == "nov" && izbrisan == 0 && ustvarjen == 1)
    // Razveljavljen kljuc (getKey vrze): alias se izbrise in ustvari nov.
    ustvarjen = 0
    val k = P.kljucAliObnovi<String>({ throw java.security.UnrecoverableKeyException("razveljavljen") }, { izbrisan++ }, { ustvarjen++; "nov" })
    check(k == "nov") { "razveljavljen kljuc: dobljeno $k" }
    check(izbrisan == 1 && ustvarjen == 1) { "izbrisan=$izbrisan ustvarjen=$ustvarjen" }
    // Pregled 13. 12. 2026 (najdba 1): ZETONSKI kljuc se izbrise samo ob ZNANO trajni napaki; zacasna napaka kljuca ne unici.
    izbrisan = 0; ustvarjen = 0
    val trajna = { e: Throwable -> e is java.security.UnrecoverableKeyException }
    val z = try { P.kljucObnoviSamoTrajno<String>({ throw IllegalStateException("zacasno") }, { izbrisan++ }, { ustvarjen++; "nov" }, trajna); "vrnjen" } catch (_: IllegalStateException) { "vrzen" }
    check(z == "vrzen" && izbrisan == 0 && ustvarjen == 0) { "zacasna napaka: kljuc ostane: $z izbrisan=$izbrisan ustvarjen=$ustvarjen" }
    val t = P.kljucObnoviSamoTrajno<String>({ throw java.security.UnrecoverableKeyException("x") }, { izbrisan++ }, { ustvarjen++; "nov" }, trajna)
    check(t == "nov" && izbrisan == 1 && ustvarjen == 1) { "trajna napaka: obnova" }
    check(P.kljucObnoviSamoTrajno({ "stari" }, { izbrisan++ }, { ustvarjen++; "nov" }, trajna) == "stari")
    println("LinaKljucObnovaTest: OK")
}
