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
    println("LinaKljucObnovaTest: OK")
}
