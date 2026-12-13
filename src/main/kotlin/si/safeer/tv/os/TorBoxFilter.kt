package si.safeer.tv.os

import android.content.Context
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import si.safeer.tv.os.FilterViraPravila as F

/**
 * Preverbe filtra vira TorBox v ozadju (lastnik 10. 11. 2026, 12. 12. 2026): pri izbiri »⚡ TorBox« so v mrezi samo naslovi,
 * ki jih je mogoce predvajati - TorBox ima torrent pripravljen ali ga ima takoj predvajljiv tok drug vir
 * ([FilterTorBoxPravila.vMrezi]). Isti zapisi ([F.Zapis]) in ista pravila ponovitve kot pri filtru Usenet ([UsenetFilter]);
 * podatek o torrentih pride iz odgovora dodatkov (en klic [Stremio.razpolozljivo], z zetonom in vljudnostjo do dodatkov),
 * pripravljenost iz enega klica checkcached ([TorBox.predpomnjeniAliNull]). Vir, ki ni odgovoril, ni »nima« (NE_VEMO).
 *
 * Zapisi so samo v pomnilniku procesa (po zagonu se naslovi preverijo znova); najvec [F.HKRATI] preverb hkrati.
 * Odlocitev iz odgovorov je v cistem [FilterTorBoxPravila.stanjeOdgovora] (tests/FilterTorBoxPravilaTest.kt).
 */
object TorBoxFilter {
    private const val TAG = "SafeerTorBoxFilter"
    /** Odtis racuna v kljucu zapisa: kljuc TorBox ne sme v kljuc, zato je en sam vir »torbox« (en kljuc na napravo). */
    private const val ODTIS = ""
    private const val ROK_DODATKOV_MS = 8_000L

    private val zapisi = ConcurrentHashMap<String, F.Zapis>()
    private val vTeku = ConcurrentHashMap.newKeySet<String>()
    private val stevec = AtomicInteger()
    private val delavec = ThreadPoolExecutor(F.HKRATI, F.HKRATI, 30, TimeUnit.SECONDS, LinkedBlockingQueue(F.PRORACUN_MREZE)) { r ->
        Thread(r, "torbox-filter-" + stevec.incrementAndGet()).apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    private fun zdaj() = System.currentTimeMillis()

    /** Kljuc zapisa: vir + naslov (tip|id iz [Razpolozljivost.kljuc]). */
    fun kljuc(kljucNaslova: String): String = F.kljuc(FilterTorBoxPravila.VIR_TORBOX, ODTIS, kljucNaslova)

    fun pokazi(k: String): Boolean = F.pokazi(zapisi[k], zdaj())
    fun vprasati(k: String): Boolean = k !in vTeku && F.vprasati(zapisi[k], zdaj())
    fun seIscemo(k: String): Boolean = k in vTeku || F.seIscemo(zapisi[k], zdaj())
    fun vTeku(): Int = vTeku.size
    fun zapis(k: String): F.Zapis? = zapisi[k]

    /** Klik: predvajanje ni nasel toka (oznaciNiNaVoljo) - zapis pozabimo, naslov izgine in se preveri znova. */
    fun pozabi(k: String) { zapisi.remove(k) }

    /** Neodvisni pregled 13. 12. 2026 (3b): zamenjava ali pozaba kljuca TorBox - zapisi, preverjeni s starim kljucem, ne veljajo vec. */
    fun pozabiVse() { zapisi.clear() }

    /**
     * Preveri naslov [k] v ozadju. [id] (na delovni niti): film `tt…` ali id prve epizode. Vrne false, ce zdaj ne smemo (ze v
     * teku, vrsta polna) - takrat ni zapisa in ni klica [obKoncu]. [obKoncu] tece na delovni niti.
     */
    fun preveri(c: Context, k: String, naslovi: List<String>, tip: String, id: () -> String?, seVelja: () -> Boolean, obKoncu: () -> Unit): Boolean {
        if (!vprasati(k) || vTeku.size >= F.HKRATI) return false
        if (!vTeku.add(k)) return false
        val app = c.applicationContext
        try {
            delavec.execute {
                try {
                    if (!seVelja()) return@execute
                    val iden = try { id() } catch (_: Exception) { null }
                    var vsi: List<Stremio.Tok>? = null
                    var odgovorili = false
                    if (iden != null) try {
                        Stremio.razpolozljivo(naslovi, tip, iden, RazpolozljivostPravila.VSE, seVelja, rokMs = ROK_DODATKOV_MS) { t, v -> vsi = t; odgovorili = v }
                    } catch (_: Exception) { }
                    // Uporabnik je odsel: nobenega zapisa (tudi »ne vemo« ne steje poskusa).
                    if (!seVelja()) return@execute
                    // Brez id-ja ali brez odgovora dodatkov: ne vemo (zapis »ne vemo« z zamikom ponovitve, nikoli negativen).
                    val tokovi = vsi?.filter { !Stremio.je3d(it) }
                    val torrenti = tokovi?.filter { it.vrsta == "torrent" }.orEmpty()
                    val hashi = torrenti.mapNotNull { TorBoxPravila.hashIzMagneta(it.url) }.distinct()
                    val takojDrugje = tokovi?.any { it.vrsta == "url" && Stremio.jePredvajljiv(it) } == true
                    // TorBoxa vprasamo samo, ce so torrenti; ne odgovori = null (ne »nic ni pripravljeno«).
                    // Torrent brez hasha ni »nic pripravljenih« (pripravljenih() = null -> ne vemo, nikoli negativen zapis).
                    val pripravljenih = FilterTorBoxPravila.pripravljenih(torrenti.size, hashi.size,
                        if (hashi.isEmpty()) null else TorBox.predpomnjeniAliNull(app, hashi)?.size)
                    val stanje = FilterTorBoxPravila.stanjeOdgovora(tokovi != null && (odgovorili || tokovi.isNotEmpty()), odgovorili, torrenti.size, takojDrugje, pripravljenih)
                    zapisi[k] = F.zapisi(zapisi[k], FilterTorBoxPravila.izid(stanje), null, zdaj())
                    Log.i(TAG, "preverba: torrentov=${torrenti.size}, vsi=$odgovorili, hashev=${hashi.size}, pripravljenih=${pripravljenih ?: -1}, drugje=$takojDrugje, stanje=$stanje")
                } finally {
                    vTeku.remove(k)
                    obKoncu()
                }
            }
        } catch (_: RejectedExecutionException) { vTeku.remove(k); return false }
        return true
    }
}
