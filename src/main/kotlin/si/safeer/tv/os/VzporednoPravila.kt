package si.safeer.tv.os

import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Pregled TV 242 (A2): dodatki Stremio se sprasujejo vzporedno (najvec [NITI] hkrati), ne zaporedoma. Rezultati so VEDNO v
 * vrstnem redu vhodov (mreza ne sme plesati), pocasen dodatek zadrzi samo sebe: po [rokMs] od zacetka SVOJEGA dela dobi
 * nadomestni izid. Cista pravila brez Androida (tests/VzporednoPravilaTest.kt).
 */
object VzporednoPravila {
    const val NITI = 4

    /** [naloga] za vsak vhod na lastni niti; zamuda, izjema ali prekinitev dasta [nadomestek] za ta vhod. */
    fun <T, R> zberi(vhodi: List<T>, niti: Int, rokMs: Long, nadomestek: (T) -> R, naloga: (T) -> R): List<R> {
        if (vhodi.isEmpty()) return emptyList()
        val zacetki = AtomicLongArray(vhodi.size)
        val oddaja = System.nanoTime()
        val bazen = Executors.newFixedThreadPool(minOf(niti.coerceAtLeast(1), vhodi.size)) { r -> Thread(r, "safeer-vzporedno").apply { isDaemon = true } }
        try {
            val f: List<Future<R>> = vhodi.mapIndexed { i, v -> bazen.submit<R> { zacetki.set(i, System.nanoTime()); naloga(v) } }
            return vhodi.mapIndexed { i, v ->
                try {
                    var izid: R? = null
                    var dobljen = false
                    while (!dobljen) {
                        try { izid = f[i].get(25, TimeUnit.MILLISECONDS); dobljen = true }
                        catch (_: TimeoutException) {
                            val z = zacetki.get(i)
                            if (z != 0L && (System.nanoTime() - z) / 1_000_000 > rokMs) { f[i].cancel(true); return@mapIndexed nadomestek(v) }
                            // Neodvisni pregled 13. 12. 2026 (najdba 2): vrsta, ki se zaradi obvisenih niti nikoli ne zacne, ima rok tudi od ODDAJE
                            // (vsak krog niti dobi svoj rok), sicer zberi() ne konca nikoli.
                            if (z == 0L && (System.nanoTime() - oddaja) / 1_000_000 > rokMs * (i / minOf(niti.coerceAtLeast(1), vhodi.size) + 2)) { f[i].cancel(true); return@mapIndexed nadomestek(v) }
                        }
                    }
                    @Suppress("UNCHECKED_CAST") (izid as R)
                } catch (_: ExecutionException) { nadomestek(v) }
                catch (_: java.util.concurrent.CancellationException) { nadomestek(v) }
                catch (_: InterruptedException) { Thread.currentThread().interrupt(); nadomestek(v) }
            }
        } finally { bazen.shutdownNow() }
    }
}
