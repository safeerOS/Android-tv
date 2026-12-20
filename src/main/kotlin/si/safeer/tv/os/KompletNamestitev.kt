package si.safeer.tv.os

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import si.safeer.tv.R
import java.io.File

object KompletNamestitev {
    private const val PREFS = "safeer_komplet"
    private const val OPOMNIK_MS = 24 * 3600_000L
    /** Koliko cakamo, da uporabnik potrdi namestitev enega paketa, preden vrste ne nadaljujemo. */
    private const val NAMESTITEV_ROK_MS = 10 * 60_000L

    fun ponudiPrvic(a: Activity) {
        val p = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (System.currentTimeMillis() - p.getLong("ponujeno", 0L) < OPOMNIK_MS) return
        val manjkajo = KompletPravila.manjkajoci(Sosed.jeTelevizor(a), Sosed.smoOs(a), 
            setOf(Sosed.BRSKALNIK, Sosed.TRGOVINA).filter { Sosed.namescen(a, it) }.toSet())
        if (manjkajo.isEmpty()) return
        val glavna = Handler(Looper.getMainLooper())
        // S2 (4. 11. 2026): ponudimo samo, kar razlicice.json res ima - sicer bi okno obljubilo paket, ki ga ni.
        Thread({
            val ponudba = try { KompletPravila.vnosi(JSONObject(preberiManifest(a)), manjkajo)?.keys?.toList() } catch (t: Throwable) {
                Posodobitve.log("komplet: razlicice.json ni dosegljiv: $t"); null
            }.orEmpty().let { k -> manjkajo.filter { it in k } }
            if (ponudba.isEmpty()) return@Thread
            glavna.post {
                if (a.isFinishing || a.isDestroyed) return@post
                p.edit().putLong("ponujeno", System.currentTimeMillis()).apply()
                val dialog = AlertDialog.Builder(a)
                    .setTitle(R.string.os_komplet_naslov)
                    .setMessage(R.string.os_komplet_opis)
                    .setPositiveButton(R.string.os_komplet_namesti) { _, _ -> namesti(a, ponudba) }
                    .setNegativeButton(R.string.os_komplet_pozneje, null)
                    .show()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.requestFocus()
            }
        }, "safeer-komplet-ponudba").start()
    }

    /** Ista pot kot Posodobitve (samo 200, brez preusmeritve, meja 256 kB - pregled 5. 11. 2026). */
    private fun preberiManifest(a: Activity): String = Posodobitve.preberiManifest(a)

    private val vrata = KompletPravila.Vrata()

    /** Koda razlicice namescenega paketa (-1 = ni namescen ali ni mogoce prebrati). */
    @Suppress("DEPRECATION")
    private fun verzijaPaketa(a: Activity, paket: String): Long = try { a.packageManager.getPackageInfo(paket, 0).longVersionCode } catch (_: Throwable) { -1L }

    /** Koda razlicice APK-ja (null, ce je ni mogoce prebrati). */
    @Suppress("DEPRECATION")
    private fun kodaApk(a: Activity, f: File): Long? = try {
        a.packageManager.getPackageArchiveInfo(f.absolutePath, 0)?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() }
    } catch (_: Throwable) { null }

    fun namesti(a: Activity, paketi: List<String>, obKoncu: () -> Unit = {}) {
        if (paketi.isEmpty()) { obKoncu(); return }
        // Ena namestitev naenkrat (D1, najdba 14): drugi klic bi izbrisal datoteke prvega.
        if (!vrata.vstopi()) { Toast.makeText(a, R.string.os_komplet_prenasam, Toast.LENGTH_SHORT).show(); obKoncu(); return }
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(a).setTitle(R.string.os_komplet_naslov).setMessage(Posodobitve.besedilo(a, R.string.os_posodobitev_dovoljenje))
                .setPositiveButton(R.string.os_posodobitev_dovoli) { _, _ ->
                    try { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + a.packageName))) }
                    catch (_: Throwable) { try { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)) } catch (_: Throwable) { } }
                }.setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener { obKoncu() }
                .show()
            vrata.izstopi()
            return
        }

        val dp = { v: Int -> (v * a.resources.displayMetrics.density).toInt() }
        val napredek = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; isIndeterminate = false }
        val opis = TextView(a).apply { text = a.getString(R.string.os_komplet_prenasam) }
        val vsebina = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(16), dp(24), dp(8))
            addView(opis); addView(napredek, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        }
        var prekinjeno = false
        val okno = AlertDialog.Builder(a).setTitle(R.string.os_komplet_naslov).setView(vsebina).setCancelable(true)
            .setNegativeButton(android.R.string.cancel) { _, _ -> prekinjeno = true }
            .setOnCancelListener { prekinjeno = true }
            .setOnDismissListener { obKoncu() }
            .show()
        val glavna = Handler(Looper.getMainLooper())
        
        Thread({
            val mapa = File(a.cacheDir, "namestitve").apply { mkdirs() }
            var trenutenPaket = ""
            var niNaVoljo = false
            try {
                mapa.listFiles()?.forEach { it.delete() }
                
                val vnosi = KompletPravila.vnosi(JSONObject(preberiManifest(a)), paketi)
                    ?: throw IllegalStateException("pokvarjen vnos v razlicice.json")
                // Paketa, ki ga razlicice.json nima, ne namescamo (S2); ce ni nobenega, je to napaka, ne tiha praznina.
                val naVoljo = paketi.filter { it in vnosi }
                if (naVoljo.isEmpty()) { niNaVoljo = true; throw IllegalStateException("razlicice.json nima nobenega od $paketi") }

                val prenesene = mutableListOf<Pair<String, File>>()
                for (paket in naVoljo) {
                    if (prekinjeno) break
                    trenutenPaket = paket
                    val vnos = vnosi[paket] ?: throw IllegalStateException("ni vnosa za $paket")
                    glavna.post { opis.text = KompletPravila.polozaj(naVoljo, paket) + " " + a.getString(R.string.os_komplet_prenasam_paket, paket); napredek.progress = 0; napredek.isIndeterminate = true }
                    val cilj = File(mapa, "$paket.apk")
                    Posodobitve.prenesiDatoteko(vnos.url, vnos.sha256, 0L, cilj, glavna, { prekinjeno }) { d -> 
                        if (napredek.isIndeterminate) napredek.isIndeterminate = false
                        napredek.progress = d 
                    }
                    
                    val podpis = NamestitevSeja.podpis(a, cilj)
                    if (podpis != NamestitevPravila.Podpis.NAS) {
                        throw IllegalStateException("napacen podpis ($podpis) za $paket")
                    }
                    // P-M2: komplet ne sme znizati ze namescene razlicice (manifest je z istega streznika kot APK).
                    if (NamestiApk.jeZnizanje(a, cilj, paket)) throw IllegalStateException("nizja razlicica za $paket")
                    prenesene.add(paket to cilj)
                }
                
                glavna.post {
                    // dismiss na unicenem oknu vrze IllegalArgumentException (okno ni vec pripeto)
                    if (!a.isFinishing && !a.isDestroyed && okno.isShowing) okno.dismiss()
                    if (prekinjeno || a.isFinishing || a.isDestroyed) {
                        mapa.listFiles()?.forEach { it.delete() }
                        vrata.izstopi()
                        return@post
                    }
                    
                    // Zaporedno: naslednji paket sele, ko je prejsnji namescen (vrsta in polozaj v oknu); neuspeh ustavi vrsto.
                    val vrsta = prenesene.map { it.first }
                    Thread({
                        try {
                            val namesceni = HashSet<String>()
                            while (true) {
                                val paket = KompletPravila.naslednjiZaNamestitev(vrsta, namesceni) ?: break
                                val cilj = prenesene.first { it.first == paket }.second
                                val ime = if (paket == Sosed.TRGOVINA) "Safeer Play Store" else "Safeer TV Browser"
                                val prej = verzijaPaketa(a, paket)
                                if (!KompletPravila.potrebnaNamestitev(prej, kodaApk(a, cilj))) { Posodobitve.log("komplet: $paket je ze na tej razlicici, preskocen"); namesceni += paket; continue }
                                glavna.post {
                                    Toast.makeText(a, KompletPravila.polozaj(vrsta, paket) + " " + ime, Toast.LENGTH_SHORT).show()
                                    NamestitevSeja.namesti(a, cilj, vnosi[paket]!!.sha256, paket, ime, NamestitevPravila.Izvor.POSODOBITEV) { d ->
                                        if (!NamestitevSeja.sistemskiNamestitelj(d, "namestitve", cilj))
                                            Toast.makeText(d, R.string.os_posodobitev_napaka, Toast.LENGTH_LONG).show()
                                    }
                                }
                                val rok = System.currentTimeMillis() + NAMESTITEV_ROK_MS
                                fun gotovo() = KompletPravila.jeNamescen(Sosed.namescen(a, paket), prej, verzijaPaketa(a, paket))
                                while (System.currentTimeMillis() < rok && !gotovo()) Thread.sleep(2_000)
                                if (!gotovo()) { Posodobitve.log("komplet: $paket ni namescen v roku, vrsta se ustavi"); break }   // zavrnjeno ali ni uspelo: naslednjega ne sprozimo
                                namesceni += paket
                            }
                        } finally { vrata.izstopi() }
                    }, "safeer-komplet-namestitev").apply { isDaemon = true }.start()
                }
            } catch (t: Throwable) {
                Posodobitve.log("komplet prenos napaka: $t")
                mapa.listFiles()?.forEach { it.delete() }
                vrata.izstopi()
                glavna.post {
                    if (a.isFinishing || a.isDestroyed) return@post
                    if (okno.isShowing) okno.dismiss()
                    if (!prekinjeno) when (KompletPravila.napaka(niNaVoljo, trenutenPaket)) {
                        // Okno, ne Toast: na TV se kratko sporocilo hitro spregleda, ponovni klik pa ne pomaga.
                        // obKoncu ob zaprtju okna lahko zakljuci dejavnost (BrskalnikManjkaActivity: finish) -> takrat Toast, ki to prezivi.
                        KompletPravila.Napaka.NI_NA_VOLJO -> if (a.isFinishing || a.isDestroyed) Toast.makeText(a, R.string.os_komplet_ni_na_voljo, Toast.LENGTH_LONG).show()
                            else AlertDialog.Builder(a).setTitle(R.string.os_komplet_naslov)
                                .setMessage(R.string.os_komplet_ni_na_voljo).setPositiveButton(android.R.string.ok, null).show()
                        KompletPravila.Napaka.PAKET -> Toast.makeText(a, a.getString(R.string.os_komplet_napaka_paket, trenutenPaket), Toast.LENGTH_LONG).show()
                        KompletPravila.Napaka.SPLOSNA -> Toast.makeText(a, R.string.os_posodobitev_napaka, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }, "safeer-komplet-prenos").start()
    }
}
