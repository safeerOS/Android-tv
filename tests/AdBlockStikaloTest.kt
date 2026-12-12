package si.safeer.tv

import java.io.File

/** Stikalo blokatorja oglasov (pregled 2.1.241, B8): kozmetika samo ob vklopu, stikalo se ohrani po zagonu. */
fun main(args: Array<String>) {
    val bilo = AdBlockEngine.isEnabled
    try {
        AdBlockEngine.isEnabled = false
        check(CosmeticFilterEngine.buildCosmeticCss("https://www.example.com/") == "")
        check(CosmeticFilterEngine.buildCosmeticCss("https://www.24ur.com/") == "")
        AdBlockEngine.isEnabled = true
        check(CosmeticFilterEngine.buildCosmeticCss("https://www.example.com/").isNotEmpty())
    } finally { AdBlockEngine.isEnabled = bilo }
    // Staticno: shranjeno stikalo se ob zagonu prebere in ob preklopu zapiše.
    val src = File(args.getOrNull(0) ?: error("pot do src/main/kotlin"))
    val ma = File(src, "si/safeer/tv/MainActivity.kt").readText()
    check(ma.contains("AdBlockNastavitve.nalozi(this)"))
    check(ma.contains("AdBlockNastavitve.shrani(this, AdBlockEngine.isEnabled)"))
    println("AdBlockStikaloTest: OK")
}
