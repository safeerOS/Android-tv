package si.safeer.tv.os

/** Pregled D1, najdba 17: v namero gre koda, ne vrednost; neznana koda ne odpre nicesar. */
fun main() {
    val s = KodaSeje<String>(najvec = 3)
    val k = s.shrani("zeton-123")
    check(!k.contains("zeton-123") && k.length == 32) { "koda ne sme vsebovati vrednosti" }
    check(s.poisci(k) == "zeton-123" && s.poisci(k) == "zeton-123") { "ni enkratna (zasuk zaslona)" }
    check(s.poisci("neznana") == null && s.poisci(null) == null)
    check(s.shrani("a") != s.shrani("a"), { "kode so razlicne" })
    s.shrani("b"); s.shrani("c")
    check(s.poisci(k) == null) { "najstarejsi vnos odpade pri meji" }
    println("KodaSejeTest: OK")
}
