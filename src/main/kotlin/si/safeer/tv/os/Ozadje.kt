package si.safeer.tv.os

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import si.safeer.tv.R
import java.io.File
import java.io.FileOutputStream

/**
 * Ozadje Safeer OS. Ozadje je loceno od teme (barv): uporabnik izbere sliko posebej in barve
 * posebej, ker se okusa ne ujemata vedno.
 *
 * Pripravljene slike so nase lastne risbe (vektor, nekaj kilobajtov, ostre na vsakem zaslonu) -
 * nobene tuje fotografije, zato tudi nobenih tujih pravic. Poleg njih lahko uporabnik izbere
 * svojo fotografijo: kopijo shranimo v aplikacijo, obrezano na razmerje zaslona, da je ob vsakem
 * zagonu takoj pri roki in ne visi od tega, ali je racunalnik ali USB se prikljucen.
 *
 * Nad sliko sta dve plasti: zavesa (levo skoraj neprozorna, da so naslovi odsekov berljivi) in
 * zatemnitev, ki jo uporabnik nastavi sam z drsnikom. Svetla fotografija z vecjo zatemnitvijo
 * ostane berljiva; kdor hoce sliko videti v polni moci, zatemnitev spusti na nic.
 */
object Ozadje {
    private const val PREFS = "safeer_os"
    private const val KLJUC = "ozadje"
    private const val KLJUC_ZATEMNITEV = "ozadje_zatemnitev"
    private const val DATOTEKA = "ozadje-uporabnika.jpg"

    /** Oznaka izbire "lastna fotografija"; shranjena je v nastavitvah, zato se ne spreminja. */
    const val LASTNA = "lastna"
    const val BREZ = "brez"

    /** Zatemnitev v odstotkih: privzeto toliko, da je drobno besedilo berljivo z dveh metrov. */
    const val PRIVZETA_ZATEMNITEV = 35
    const val NAJVECJA_ZATEMNITEV = 85
    const val KORAK_ZATEMNITVE = 5

    /** Najvecja shranjena slika: ravno zaslon televizorja, da ne jemljemo pomnilnika po nepotrebnem. */
    private const val SIRINA = 1920
    private const val VISINA = 1080

    /** [oznaka] se shrani v nastavitve, zato se nikoli ne spremeni. */
    class Izbira(val oznaka: String, val imeRes: Int, val risba: Int)

    val VSE = listOf(
        // Nova fotografija ima svojo oznako: kdor je prej izbral risbo "gore", jo obdrzi.
        Izbira("gore_foto", R.string.os_ozadje_gore, R.drawable.os_slika_gore_foto),
        Izbira("valovi", R.string.os_ozadje_valovi, R.drawable.os_slika_valovi),
        Izbira("gore", R.string.os_ozadje_gore_risba, R.drawable.os_slika_gore),
        Izbira("gozd", R.string.os_ozadje_gozd, R.drawable.os_slika_gozd),
        Izbira("sij", R.string.os_ozadje_sij, R.drawable.os_slika_sij),
        Izbira("morje", R.string.os_ozadje_morje, R.drawable.os_slika_morje),
        Izbira(LASTNA, R.string.os_ozadje_lastna, 0),
        Izbira(BREZ, R.string.os_ozadje_brez, 0),
    )

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Privzeto so gore (gorsko jezero): mirno ozadje, barve narave in znamke. */
    fun izbrana(c: Context): Izbira {
        val oznaka = prefs(c).getString(KLJUC, null) ?: return VSE[0]
        val i = VSE.firstOrNull { it.oznaka == oznaka } ?: return VSE[0]
        // Uporabnik je izbral svojo fotografijo, datoteke pa ni vec (pocistil pomnilnik aplikacije):
        // takrat ne pustimo praznega zaslona, ampak se vrnemo na privzeto sliko.
        if (i.oznaka == LASTNA && !imaLastno(c)) return VSE[0]
        return i
    }

    fun nastavi(c: Context, izbira: Izbira) {
        prefs(c).edit().putString(KLJUC, izbira.oznaka).apply()
    }

    fun ime(c: Context): String = c.getString(izbrana(c).imeRes)

    fun zatemnitev(c: Context): Int =
        prefs(c).getInt(KLJUC_ZATEMNITEV, PRIVZETA_ZATEMNITEV).coerceIn(0, NAJVECJA_ZATEMNITEV)

    fun nastaviZatemnitev(c: Context, odstotek: Int) {
        prefs(c).edit().putInt(KLJUC_ZATEMNITEV, odstotek.coerceIn(0, NAJVECJA_ZATEMNITEV)).apply()
    }

    // ------------------------------------------------------------------ lastna fotografija

    fun datoteka(c: Context): File = File(c.applicationContext.filesDir, DATOTEKA)

    fun imaLastno(c: Context): Boolean = datoteka(c).let { it.isFile && it.length() > 0 }

    /**
     * Shrani uporabnikovo fotografijo: pomanjsano in obrezano na razmerje zaslona, da je ozadje
     * ostro in nic raztegnjeno. Vrne true, kadar je slika pristala na disku.
     */
    fun shraniLastno(c: Context, bajti: ByteArray): Boolean {
        val slika = odkodiraj(bajti) ?: return false
        val obrezana = obrezi(slika)
        return try {
            // Najprej zacasna datoteka, nato zamenjava: neuspel zapis ne pusti praznega ozadja (prej je bila datoteka skrajsana vnaprej).
            val cilj = datoteka(c)
            val zacasna = File(cilj.parentFile, cilj.name + ".tmp")
            val uspelo = FileOutputStream(zacasna).use { obrezana.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (!uspelo || !zacasna.renameTo(cilj)) { zacasna.delete(); return false }
            if (obrezana !== slika) slika.recycle()
            lastnaSlika = null      // nova fotografija: stara predpomnjena ne velja vec
            true
        } catch (_: Throwable) {
            File(datoteka(c).parentFile, datoteka(c).name + ".tmp").delete()
            false
        }
    }

    fun pozabiLastno(c: Context) {
        try { datoteka(c).delete() } catch (_: Throwable) { }
        lastnaSlika = null
    }

    private fun odkodiraj(bajti: ByteArray): Bitmap? = try {
        val mere = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bajti, 0, bajti.size, mere)
        var vzorec = 1
        while (mere.outWidth / (vzorec * 2) >= SIRINA && mere.outHeight / (vzorec * 2) >= VISINA) vzorec *= 2
        BitmapFactory.decodeByteArray(bajti, 0, bajti.size, BitmapFactory.Options().apply { inSampleSize = vzorec })
    } catch (_: Throwable) { null }

    /** Obrez na sredini na razmerje 16:9 in pomanjsanje na velikost zaslona. */
    private fun obrezi(slika: Bitmap): Bitmap {
        val zelenoRazmerje = SIRINA.toFloat() / VISINA
        val razmerje = slika.width.toFloat() / slika.height
        val sirina: Int
        val visina: Int
        if (razmerje > zelenoRazmerje) { visina = slika.height; sirina = (visina * zelenoRazmerje).toInt() }
        else { sirina = slika.width; visina = (sirina / zelenoRazmerje).toInt() }
        val x = (slika.width - sirina) / 2
        val y = (slika.height - visina) / 2
        return try {
            val izrez = Bitmap.createBitmap(slika, x, y, sirina.coerceAtLeast(1), visina.coerceAtLeast(1))
            if (izrez.width <= SIRINA) izrez
            else Bitmap.createScaledBitmap(izrez, SIRINA, VISINA, true).also { if (it !== izrez) izrez.recycle() }
        } catch (_: Throwable) { slika }
    }

    // ------------------------------------------------------------------ risanje

    /** Risba izbire brez zavese: za predogled v seznamu ozadij. */
    fun predogled(c: Context, izbira: Izbira): Drawable? = when {
        izbira.oznaka == BREZ -> ColorDrawable(c.osBarva(R.color.os_ozadje))
        izbira.oznaka == LASTNA -> lastnaRisba(c)
        else -> try { c.getDrawable(izbira.risba) } catch (_: Throwable) { null }
    }

    /** Uporabnikova fotografija, pomanjsana in shranjena v pomnilniku: seznam jo risje pogosto. */
    private var lastnaSlika: Bitmap? = null
    private var lastnaSlikaCas = 0L

    private fun lastnaRisba(c: Context): Drawable? {
        val d = datoteka(c)
        if (!d.isFile) { lastnaSlika = null; return null }
        val cas = d.lastModified()
        lastnaSlika?.let { if (cas == lastnaSlikaCas) return BitmapDrawable(c.resources, it) }
        return try {
            // Fotografija je velika kot zaslon; za predogled in ozadje je dovolj polovica, in
            // televizor je ne odkodira znova ob vsakem izrisu vrstice.
            val slika = BitmapFactory.decodeFile(d.absolutePath, BitmapFactory.Options().apply { inSampleSize = 2 })
                ?: return null
            lastnaSlika = slika
            lastnaSlikaCas = cas
            BitmapDrawable(c.resources, slika)
        } catch (_: Throwable) { null }
    }

    /** Cela podlaga zaslona: barva, slika, zavesa in uporabnikova zatemnitev (stiri plasti, za predogled). */
    fun sestaviPlasti(c: Context, izbira: Izbira, zatemnitev: Int): Drawable {
        val osnova = ColorDrawable(c.osBarva(R.color.os_ozadje))
        val slika = if (izbira.oznaka == BREZ) null else predogled(c, izbira)
        if (slika == null) return osnova
        val plasti = ArrayList<Drawable>(4)
        plasti.add(osnova)
        plasti.add(slika)
        c.getDrawable(R.drawable.os_zavesa)?.let { plasti.add(it) }
        val a = (zatemnitev.coerceIn(0, NAJVECJA_ZATEMNITEV) * 255) / 100
        if (a > 0) plasti.add(ColorDrawable(Color.argb(a, 0, 0, 0)))
        return LayerDrawable(plasti.toTypedArray())
    }

    private var sestavljena: Bitmap? = null
    private var sestavljenaKljuc = ""

    /**
     * Podlaga kot ENA neprosojna slika v velikosti zaslona: barva, fotografija, zavesa in zatemnitev se
     * zlijejo enkrat (Canvas), ne ob vsaki slicici. Prej je televizor ob vsakem izrisu (drsenje, fokus,
     * animacija) risal stiri celozaslonske plasti - na Philipsu (Mali, 1080p) je bil GPU del slicice tudi
     * nad 200 ms. Ista slika se hrani za vse zaslone, dokler se izbira ali zatemnitev ne spremeni.
     */
    fun sestavi(c: Context, izbira: Izbira, zatemnitev: Int): Drawable {
        val plasti = sestaviPlasti(c, izbira, zatemnitev)
        if (plasti !is LayerDrawable) return plasti
        val m = c.resources.displayMetrics
        val w = m.widthPixels.coerceAtLeast(1); val h = m.heightPixels.coerceAtLeast(1)
        val kljuc = "${izbira.oznaka}|$zatemnitev|${w}x$h|${c.osBarva(R.color.os_ozadje)}|${if (izbira.oznaka == LASTNA) datoteka(c).lastModified() else 0L}"
        synchronized(this) {
            sestavljena?.let { if (kljuc == sestavljenaKljuc && !it.isRecycled) return BitmapDrawable(c.resources, it) }
            return try {
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.setHasAlpha(false) }   // neprosojno (brez pasov v temnih prelivih)
                // Fotografija (privzete gore, lastna) z obrezom na sredini, ne raztegnjena (pokoncna tablica, telefon); na
                // televizorju 16:9 je obrez cel zaslon kot prej. Risbe (vektor) in zavesa gredo cez cel zaslon: vektor bi pri
                // obrezu narisal predpomnilnik do 2048x2048 (16 MiB) namesto 1080x2048.
                val platno = android.graphics.Canvas(b)
                for (i in 0 until plasti.numberOfLayers) {
                    val d = plasti.getDrawable(i)
                    val r = if (d is BitmapDrawable) OsPravila.pokrij(d.intrinsicWidth, d.intrinsicHeight, w, h) else intArrayOf(0, 0, w, h)
                    d.setBounds(r[0], r[1], r[2], r[3]); d.draw(platno)
                }
                sestavljena = b; sestavljenaKljuc = kljuc
                BitmapDrawable(c.resources, b)
            } catch (_: Throwable) { plasti }   // brez pomnilnika: stare plasti
        }
    }

    /** Ozadje zaslona po izbiri uporabnika; "Enobarvno" pusti mirno temno ploskev. */
    fun uporabi(a: Activity, koren: View) {
        koren.background = sestavi(a, izbrana(a), zatemnitev(a))
        zapomni(a, koren)
    }

    // ------------------------------------------------------------------ pomnilnik

    /** Koreni zaslonov s podlago (samo glavna nit). Sibko: zaprt zaslon ne ostane v pomnilniku (tudi dejavnost sibko). */
    private val koreni = java.util.WeakHashMap<View, java.lang.ref.WeakReference<Activity>>()
    private var poslusa = false

    private fun zapomni(a: Activity, koren: View) {
        koreni[koren] = java.lang.ref.WeakReference(a)
        if (poslusa) return
        poslusa = true
        try {
            a.applicationContext.registerComponentCallbacks(object : android.content.ComponentCallbacks2 {
                override fun onTrimMemory(raven: Int) { if (OsPravila.sprostiPodlago(raven)) sprosti() }
                override fun onConfigurationChanged(nova: android.content.res.Configuration) {}
                @Deprecated("Deprecated in Java") override fun onLowMemory() {}
            })
        } catch (_: Throwable) { poslusa = false }
    }

    /**
     * Pregled 4. 11. 2026: sestavljena podlaga (7,9 MiB pri 1920x1080, z lastno fotografijo se 2 MiB predogleda) je ostala
     * do konca procesa, tudi ko je televizor ze dolgo predvajal drugo aplikacijo. Drzijo jo singleton IN ozadja vseh zivih
     * zaslonov, zato jim ozadje zamenjamo z barvo. Zaslon podlago sestavi znova tik pred prvim naslednjim izrisom
     * (onPreDraw), zato uporabnik ob vrnitvi ne vidi prazne ploskve. Pomnilnik se dejansko vrne, ko sistem zavrze se
     * izrisne sezname okna (COMPLETE; na sibki grafiki ze MODERATE) - meritev: am send-trim-memory in dumpsys meminfo.
     */
    private fun sprosti() {
        val zivi = koreni.entries.mapNotNull { (k, ref) -> ref.get()?.let { k to it } }
        synchronized(this) { sestavljena = null; sestavljenaKljuc = "" }
        lastnaSlika = null
        for ((koren, a) in zivi) {
            if (a.isFinishing || a.isDestroyed) continue
            try {
                koren.background = ColorDrawable(a.osBarva(R.color.os_ozadje))
                val opazovalec = koren.viewTreeObserver
                opazovalec.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (opazovalec.isAlive) opazovalec.removeOnPreDrawListener(this)
                        koren.viewTreeObserver.let { if (it !== opazovalec && it.isAlive) it.removeOnPreDrawListener(this) }
                        if (!a.isDestroyed) try { uporabi(a, koren) } catch (_: Throwable) { }
                        return true
                    }
                })
            } catch (_: Throwable) { }
        }
        android.util.Log.i("SafeerOsPomnilnik", "Ozadje: podlaga sproscena (zaslonov: ${zivi.size}).")
    }
}
