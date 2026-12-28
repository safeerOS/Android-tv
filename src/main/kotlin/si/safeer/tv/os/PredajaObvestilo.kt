package si.safeer.tv.os

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import si.safeer.tv.R
import java.util.Locale

/**
 * Tiho obvestilo »X ti posilja: Film (pri 12:34) – Sprejmi / Zavrni« na cilju (pravila 28. 9. 2026): brez zvoka, brez
 * celozaslonskega okna; dokler uporabnik ne sprejme, se tu nic ne ustavi in nic ne spremeni.
 *
 * Aplikacija v ospredju: majhna pasica na dnu zaslona (televizor nima vrstice z obvestili), ki se sama umakne po minuti.
 * Aplikacija v ozadju (telefon, tablica): obvestilo v vrstici z gumboma. Sprejmi odpre Medijski center, ki ponudbo
 * prevzame kot pri »Nadaljuj z druge naprave«.
 */
object PredajaObvestilo {
    private const val KANAL = "safeer_predaja"
    private const val ID = 7421
    const val DEJANJE_ZAVRNI = "si.safeer.tv.PREDAJA_ZAVRNI"
    /** Pritisk v prvih 700 ms po prikazu ne steje (odboj tipke, OK, ki je bil namenjen prejsnjemu elementu). */
    private const val ZASCITA_MS = 700L
    private const val PASICA_MS = 60_000L

    private var pasica: View? = null
    val vidna: Boolean get() = pasica != null
    /** Vidna pasica odpira dostop: druga je ne sme zamenjati, ker bi OK, namenjen prvi, potrdil drugo. */
    private var vidnaPrevidna = false
    /** Pasice, ki so prisle medtem (besedilo -> prikaz); pridejo na vrsto, ko se previdna zapre. */
    private val odlozene = LinkedHashMap<String, () -> Unit>()
    private const val NAJVEC_ODLOZENIH = 4

    /** Pasica se je zaprla ([potekla] = po minuti brez odgovora); zaslon lahko pokaze naslednje vprasanje. */
    var obZaprtju: ((potekla: Boolean) -> Unit)? = null

    fun besedilo(ctx: Context, po: Predaja.Ponujeno): String =
        ctx.getString(R.string.os_predaja_ponudba, po.odIme, po.skladba.naslov, cas(po.polozajMs))

    /** Pasica v zaslonu [a]; Sprejmi preda ponudbo Medijskemu centru. */
    fun pasica(a: Activity, po: Predaja.Ponujeno) {
        // Odlozena pasica pride na vrsto kasneje: zamenjane ali potekle ponudbe ne pokazemo (gumba delata s trenutno).
        if (!pasicaSplosna(a, besedilo(a, po), a.getString(R.string.os_predaja_sprejmi), a.getString(R.string.os_predaja_zavrni),
                { sprejmi(a) }, { Predaja.zavrni(a) }, velja = { Predaja.cakajoca === po && po.velja() })) obvesti(a, po)
    }

    /**
     * Tiha pasica na dnu zaslona [a] z dvema gumboma (isti videz za ponudbo predaje in za novo razlicico):
     * [naDa] ob prvem gumbu, [naNe] ob drugem ali tipki Nazaj; sama se umakne po minuti. Vrne false, ce zaslon nima okna.
     * [previdno]: odlocitev odpre dostop, zato je besedilo celo in izbran gumb na televizorju drugi (Zavrni).
     */
    fun pasicaSplosna(a: Activity, besedilo: String, daNapis: String, neNapis: String, naDa: () -> Unit, naNe: () -> Unit, previdno: Boolean = false,
                      velja: () -> Boolean = { true }): Boolean {
        if (!velja()) return true          // ni kaj pokazati; tudi obvestila v vrstici ne
        if (vidna && vidnaPrevidna) {
            if (besedilo !in odlozene && odlozene.size >= NAJVEC_ODLOZENIH) return false
            odlozene[besedilo] = { if (!a.isFinishing) pasicaSplosna(a, besedilo, daNapis, neNapis, naDa, naNe, previdno, velja) }
            return true
        }
        zapriPasico(false)
        val koren = a.window?.decorView as? FrameLayout ?: return false
        val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt() }
        val prikazano = SystemClock.uptimeMillis()
        fun gumb(napis: String, klik: () -> Unit) = Button(a).apply {
            text = napis; isAllCaps = false; textSize = 15f
            setTextColor(a.osBarva(R.color.os_besedilo))
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(a.osBarva(R.color.os_kartica_dvignjena)); setStroke(dp(1), a.osBarva(R.color.os_kartica_obroba)) }
            setPadding(dp(16), dp(8), dp(16), dp(8))
            isFocusable = true
            setOnFocusChangeListener { v, f -> (v.background as GradientDrawable).setStroke(dp(if (f) 2 else 1), a.osBarva(if (f) R.color.os_mint else R.color.os_kartica_obroba)) }
            setOnClickListener { if (SystemClock.uptimeMillis() - prikazano > ZASCITA_MS) klik() }
            // Nazaj na pasici = Zavrni (gledalec filma se ne sme znajti zunaj predvajalnika); posiljatelj lahko poslje znova.
            setOnKeyListener { _, k, e ->
                if (k != android.view.KeyEvent.KEYCODE_BACK) false
                else { if (e.action == android.view.KeyEvent.ACTION_UP) { umakniPasico(); naNe() }; true }
            }
        }
        // Telefon (ozek zaslon): besedilo zgoraj, gumba v svoji vrsti; tablica in televizor: vse v eni vrsti.
        val sirok = a.resources.configuration.smallestScreenWidthDp >= 600
        val sprejmi = gumb(daNapis) { umakniPasico(); naDa() }
        val zavrni = gumb(neNapis) { umakniPasico(); naNe() }
        val napis = TextView(a).apply { text = besedilo; textSize = 15f; setTextColor(a.osBarva(R.color.os_besedilo)); if (!previdno) maxLines = 3 }
        val vsebina = LinearLayout(a).apply {
            orientation = if (sirok) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(a.osBarva(R.color.os_meni_ozadje)); setStroke(dp(1), a.osBarva(R.color.os_kartica_obroba)) }
            setPadding(dp(16), dp(10), dp(10), dp(10))
            elevation = dp(8).toFloat()
            if (sirok) {
                addView(napis, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
                addView(sprejmi, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
                addView(zavrni)
            } else {
                addView(napis, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
                addView(LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END
                    addView(sprejmi, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
                    addView(zavrni)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            tag = if (previdno) zavrni else sprejmi
        }
        val p = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        val rob = dp(if (sirok) 48 else 12)
        p.setMargins(rob, 0, rob, dp(if (sirok) 32 else 72))
        koren.addView(vsebina, p)
        pasica = vsebina
        vidnaPrevidna = previdno
        // Brez dotika (televizor) OK sprejme, Nazaj ali Zavrni umakne; na telefonu se gumba tapneta.
        if (!a.packageManager.hasSystemFeature("android.hardware.touchscreen")) vsebina.post { (vsebina.tag as? View)?.requestFocus() }
        vsebina.postDelayed({ if (pasica === vsebina) umakniPasico(potekla = true) }, PASICA_MS)
        return true
    }

    fun imaFokus(): Boolean = pasica?.hasFocus() == true

    /** Vprasanju, ki odpira dostop, vrne fokus; true = tipka je porabljena za to. */
    fun fokusiraj(): Boolean {
        if (!vidnaPrevidna) return false
        val v = pasica ?: return false
        return !v.hasFocus() && (v.tag as? View)?.requestFocus() == true
    }

    fun umakniPasico(potekla: Boolean = false) {
        val okno = pasica?.parent as? View
        // Odlozena pride na vrsto pred tistim, kar ob zaprtju objavi zaslon; iz vrste gre sele ob prikazu.
        okno?.post {
            // Zastarela se ne pokaze: takrat pride na vrsto naslednja.
            while (!vidna) odlozene.remove(odlozene.keys.firstOrNull() ?: break)?.invoke()
        }
        zapriPasico(potekla)
    }

    /** Zaslon gre v ozadje: odlozene pasice so vezane nanj, ponudbe in prosnje pa cakajo pri sebi. */
    fun pozabiOdlozene() = odlozene.clear()

    private fun zapriPasico(potekla: Boolean) {
        val v = pasica ?: return
        pasica = null
        vidnaPrevidna = false
        (v.parent as? FrameLayout)?.removeView(v)
        obZaprtju?.invoke(potekla)
    }

    /** Sprejmi: Medijski center ponudbo prevzame (nadaljuje pri isti sekundi, video odpre predvajalnik). */
    fun sprejmi(a: Activity) {
        if (a is GlasbaActivity) { a.sprejmiPonudbo(); return }
        a.startActivity(Intent(a, GlasbaActivity::class.java).putExtra(GlasbaActivity.EXTRA_PREDAJA_SPREJMI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    /**
     * Obvestilo v vrstici (aplikacija v ozadju): tiho (brez zvoka), z gumboma Sprejmi in Zavrni.
     * Vrne false, kadar ga uporabnik ne bi videl (obvestila so za Safeer izklopljena ali dovoljenje od Androida 13 ni dano,
     * kanal utisan; televizor tihih obvestil aplikacij sploh ne kaze): ponudba potem caka na naslednje odprtje Safeer OS
     * (pasica), posiljatelju pa to povemo.
     */
    fun obvesti(ctx: Context, po: Predaja.Ponujeno): Boolean {
        try {
            val c = ctx.applicationContext
            val nm = c.getSystemService(NotificationManager::class.java) ?: return false
            if (!si.safeer.tv.link.Obvestila.dovoljena(c)) return false
            // Android TV nima vrstice z obvestili: ko je Safeer OS v ozadju (druga aplikacija, televizor spi), ponudba pocaka.
            if (c.packageManager.hasSystemFeature("android.software.leanback")) return false
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(KANAL) == null) {
                nm.createNotificationChannel(NotificationChannel(KANAL, c.getString(R.string.os_predaja_poslji), NotificationManager.IMPORTANCE_LOW))
            }
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(KANAL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
            val odpri = Intent(c, GlasbaActivity::class.java).putExtra(GlasbaActivity.EXTRA_PREDAJA_SPREJMI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val piSprejmi = PendingIntent.getActivity(c, ID, odpri, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val piZavrni = PendingIntent.getBroadcast(c, ID + 1, Intent(c, Prejemnik::class.java).setAction(DEJANJE_ZAVRNI),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            @Suppress("DEPRECATION")
            val g = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, KANAL) else android.app.Notification.Builder(c)
            val obvestilo = g.setSmallIcon(R.drawable.os_znak)
                .setContentTitle(c.getString(R.string.os_predaja_poslji))
                .setContentText(besedilo(c, po))
                .setStyle(android.app.Notification.BigTextStyle().bigText(besedilo(c, po)))
                .setContentIntent(piSprejmi).setAutoCancel(true)
                .setTimeoutAfter(Predaja.VELJA_MS)
                .addAction(android.app.Notification.Action.Builder(null, c.getString(R.string.os_predaja_sprejmi), piSprejmi).build())
                .addAction(android.app.Notification.Action.Builder(null, c.getString(R.string.os_predaja_zavrni), piZavrni).build())
                .build()
            nm.notify(ID, obvestilo)
            return true
        } catch (t: Throwable) {
            Predaja.log("obvestilo: $t")
            return false
        }
    }

    fun umakni(ctx: Context) {
        umakniPasico()
        try { ctx.applicationContext.getSystemService(NotificationManager::class.java)?.cancel(ID) } catch (_: Throwable) { }
    }

    private fun cas(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
        else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    /** Zavrni iz obvestila: ponudba odpade, obvestilo se umakne; izvoru nicesar ne sporocimo (igra naprej). */
    class Prejemnik : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == DEJANJE_ZAVRNI) Predaja.zavrni(context)
        }
    }
}
