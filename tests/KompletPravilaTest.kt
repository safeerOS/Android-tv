import org.json.JSONObject
import si.safeer.tv.os.KompletPravila
import kotlin.system.exitProcess

var napak = 0

fun preveri(opis: String, uspeh: Boolean) {
    if (uspeh) {
        println("  OK   $opis")
    } else {
        println("  NAPAKA $opis")
        napak++
    }
}

fun <T> preveriEnako(opis: String, pricakovano: T, dobljeno: T) {
    if (pricakovano == dobljeno) {
        println("  OK   $opis (pricakovano=$pricakovano, dobljeno=$dobljeno)")
    } else {
        println("  NAPAKA $opis (pricakovano=$pricakovano, dobljeno=$dobljeno)")
        napak++
    }
}

fun main() {
    println("Preizkus pravil kompleta")
    
    // manjkajoci
    val vsa = setOf("si.safeer.tv", "si.safeer.trgovina")
    preveriEnako("TV os brez obeh", listOf("si.safeer.tv", "si.safeer.trgovina"), KompletPravila.manjkajoci(true, true, emptySet()))
    preveriEnako("TV os z enim (brskalnik)", listOf("si.safeer.trgovina"), KompletPravila.manjkajoci(true, true, setOf("si.safeer.tv")))
    preveriEnako("TV os z enim (trgovina)", listOf("si.safeer.tv"), KompletPravila.manjkajoci(true, true, setOf("si.safeer.trgovina")))
    preveriEnako("TV os z obema", emptyList<String>(), KompletPravila.manjkajoci(true, true, vsa))
    preveriEnako("telefon brez obeh", emptyList<String>(), KompletPravila.manjkajoci(false, true, emptySet()))
    preveriEnako("brskalnik na TV", emptyList<String>(), KompletPravila.manjkajoci(true, false, emptySet()))
    
    // vnosi - tedenski pregled 4. 11. 2026 (S2): prava oblika razlicice.json (gnezdena, kot Posodobitve.preveri).
    // Vzorec: https://safeer.si/os/razlicice.json 4. 11. 2026 (polje "novo" izpusceno), si.safeer.trgovina ga ni.
    // tests/stubs/JSONObject.kt ne razclenjuje besedila: vzorec je zgrajen s put() v isti gnezdeni obliki.
    val pravi = JSONObject().put("generirano", "2026-11-04").put("linux", JSONObject()).put("android", JSONObject()
        .put("si.safeer.os", JSONObject().put("razlicica", "0.5.110").put("koda", 135)
            .put("url", "https://safeer.si/os/safeer-os-tv-0.5.110.apk")
            .put("sha256", "47b8be13cff001ed86e0fee85966ab9b47704b654d13e0ac1f4dc5193997eb73").put("velikost", 23113242))
        .put("si.safeer.tv", JSONObject().put("razlicica", "2.1.232").put("koda", 341)
            .put("url", "https://safeer.si/browser/assets/tv/safeer-browser-tv-2.1.232.apk")
            .put("sha256", "de1916b07b3da0300c52620cfb2581887c83854fa29320c24444e59cc54dd587").put("velikost", 11476298)))
    val paketi = listOf("si.safeer.tv", "si.safeer.trgovina")
    val vrnjeno = KompletPravila.vnosi(pravi, paketi)
    preveri("pravi razlicice.json: ni null", vrnjeno != null)
    preveriEnako("TV Browser najden v gnezdeni obliki", "https://safeer.si/browser/assets/tv/safeer-browser-tv-2.1.232.apk", vrnjeno?.get("si.safeer.tv")?.url)
    preveriEnako("sha256 TV Browserja", "de1916b07b3da0300c52620cfb2581887c83854fa29320c24444e59cc54dd587", vrnjeno?.get("si.safeer.tv")?.sha256)
    preveriEnako("trgovine v razlicice.json ni - ne ponudimo", setOf("si.safeer.tv"), vrnjeno?.keys)

    val shaDober = "a".repeat(64)
    fun manifest(vararg vnosi: Pair<String, JSONObject>) = JSONObject().put("android", JSONObject().apply { vnosi.forEach { put(it.first, it.second) } })
    val vnosDober = JSONObject().put("url", "https://test.si/app.apk").put("sha256", shaDober)
    val oba = KompletPravila.vnosi(manifest("si.safeer.tv" to vnosDober,
        "si.safeer.trgovina" to JSONObject().put("url", "https://test.si/app2.apk").put("sha256", shaDober)), paketi)
    preveriEnako("oba vnosa prisotna", 2, oba?.size)
    preveriEnako("url drugi", "https://test.si/app2.apk", oba?.get("si.safeer.trgovina")?.url)
    preveriEnako("ploski kljuc (stara napacna oblika) ni vnos", emptyMap<String, KompletPravila.Vnos>(),
        KompletPravila.vnosi(JSONObject().put("android.si.safeer.tv", vnosDober), paketi))
    preveriEnako("url http:// -> null", null, KompletPravila.vnosi(manifest("si.safeer.tv" to vnosDober,
        "si.safeer.trgovina" to JSONObject().put("url", "http://test.si/app.apk").put("sha256", shaDober)), paketi))
    preveriEnako("sha256 prekratek -> null", null, KompletPravila.vnosi(manifest("si.safeer.tv" to
        JSONObject().put("url", "https://test.si/app.apk").put("sha256", "prekratek")), paketi))

    // Pregled D1, najdba 14: zaporedna namestitev, polozaj v vrsti, ena namestitev naenkrat.
    val vrsta = listOf("a.paket", "b.paket", "c.paket")
    preveri("posodobitev: ista razlicica ni namescena", !KompletPravila.jeNamescen(true, 5L, 5L))
    preveri("posodobitev: visja razlicica je namescena", KompletPravila.jeNamescen(true, 5L, 6L))
    preveri("nov paket (prej -1): namescen", KompletPravila.jeNamescen(true, -1L, 1L))
    preveri("nezaupan paket ni namescen", !KompletPravila.jeNamescen(false, -1L, 9L))
    preveri("komplet: ista razlicica se ne namesca znova", !KompletPravila.potrebnaNamestitev(5L, 5L))
    preveri("komplet: nizja razlicica APK se ne namesca", !KompletPravila.potrebnaNamestitev(5L, 4L))
    preveri("komplet: visja razlicica APK se namesca", KompletPravila.potrebnaNamestitev(5L, 6L))
    preveri("komplet: paketa ni, namesti", KompletPravila.potrebnaNamestitev(-1L, 3L))
    preveri("komplet: kode APK ni mogoce prebrati, namesti kot doslej", KompletPravila.potrebnaNamestitev(5L, null))
    preveri("prvi nenamesceni", KompletPravila.naslednjiZaNamestitev(vrsta, emptySet()) == "a.paket")
    preveri("preskoci namescene", KompletPravila.naslednjiZaNamestitev(vrsta, setOf("a.paket")) == "b.paket")
    preveri("vsi namesceni = konec", KompletPravila.naslednjiZaNamestitev(vrsta, vrsta.toSet()) == null)
    preveri("polozaj", KompletPravila.polozaj(vrsta, "b.paket") == "2/3" && KompletPravila.polozaj(vrsta, "x") == "")
    val vrata = KompletPravila.Vrata()
    preveri("prvi vstopi", vrata.vstopi())
    preveri("drugi klic med prvim ne vstopi", !vrata.vstopi())
    vrata.izstopi()
    preveri("po izstopu spet prosto", vrata.vstopi())

    // Lastnik 20. 12. 2026 (klik na Safeer Store na TV): paketa ni v razlicice.json -> jasno »ni na voljo«, ne »poskusi pozneje«.
    preveriEnako("ni v razlicice.json", KompletPravila.Napaka.NI_NA_VOLJO, KompletPravila.napaka(niNaVoljo = true, trenutenPaket = ""))
    preveriEnako("prenos paketa padel", KompletPravila.Napaka.PAKET, KompletPravila.napaka(niNaVoljo = false, trenutenPaket = "si.safeer.tv"))
    preveriEnako("razlicice.json nedosegljiv", KompletPravila.Napaka.SPLOSNA, KompletPravila.napaka(niNaVoljo = false, trenutenPaket = ""))

    if (napak == 0) {
        println("KompletPravilaTest: OK")
    } else {
        println("KompletPravilaTest: NAPAK = $napak")
        exitProcess(1)
    }
}
