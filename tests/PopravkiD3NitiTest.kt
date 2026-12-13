package si.safeer.tv.os

import java.io.File

private var stevilo = 0
private fun preveri(pogoj: Boolean, sporocilo: String) { check(pogoj) { sporocilo }; stevilo++ }

/** Pregled TV 242 (D3), najdbe 18, 19, 22: nitna varnost. Android razredov ni mogoce zagnati v JVM, zato preverba po izvorni kodi. */
fun main(args: Array<String>) {
    val os = File(args.firstOrNull() ?: ".", "si/safeer/tv/os")
    val kljuci = File(os, "UskladitevKljucev.kt").readText()
    val i = kljuci.indexOf("safeer-kljuci-sorodnik")
    val blok = kljuci.substring(i, kljuci.indexOf("nit.quitSafely()", i) + 20)
    preveri(Regex("""try\s*\{[\s\S]*zapah\.await[\s\S]*\}\s*finally\s*\{\s*nit\.quitSafely\(\)""").containsMatchIn(blok), "18: HandlerThread se vedno ustavi (finally)")
    preveri(Regex("""@Synchronized\s+private fun kljuc\(\)""").containsMatchIn(File(os, "SporocilaSkrivnosti.kt").readText()), "19: kljuc() je sinhroniziran")
    preveri("val poslusalci = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()" in File(os, "ZnackeObvestil.kt").readText(), "22: poslusalci varni za niti")
    println("PopravkiD3NitiTest: OK ($stevilo preverb)")
}
