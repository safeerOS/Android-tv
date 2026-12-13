package si.safeer.tv.os

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import si.safeer.tv.scit.ScitActivity
import si.safeer.tv.scit.ScitSorodnikStoritev

/**
 * Safeer Scit (filter DNS za ves televizor) za domaci zaslon Safeer OS.
 *
 * Filter je na napravi lahko samo eden - Android da tunel eni sami aplikaciji. Scit vodi tista
 * aplikacija, ki vodi Safeer Link (na televizorju Safeer OS; glej [Sosed.vodimLink]). Kadar ga vodi
 * soseda (starejsa postavitev, kjer je Safeer Browser TV se brez Safeer OS), ga Safeer OS samo kaze
 * in preklaplja prek storitve SCIT_SORODNIK. Ko Scit prevzamemo, sosedovega najprej ugasnemo: dva
 * tunela hkrati nista mogoca.
 */
object Scit {
    private const val TAG = "SafeerOsScit"

    class Stanje(val naVoljo: Boolean, val vklopljen: Boolean, val pripravljen: Boolean, val tece: Boolean,
                 val blokiranih: Long, val domen: Int, val potrebujeOkno: Boolean, val vodi: String? = null)

    /** Ime aplikacije, ki vodi Link in Scit te naprave, kadar to nismo mi in ni soseda; sicer null. */
    private fun tujiLastnik(context: Context): String? {
        if (Sosed.vodimLink(context) || sosed(context) != null) return null
        val paket = Sosed.lastnikLinka(context) ?: return null
        return try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(paket, 0)).toString() }
            catch (_: Throwable) { paket }
    }

    private fun stanjeTujega(ime: String) = Stanje(false, false, false, false, 0L, 0, false, ime)

    /** Brskalnik, ki vodi Scit - samo, kadar Safeer Linka (in s tem Scita) ne vodimo mi. */
    private fun sosed(context: Context): String? = if (Sosed.vodimLink(context)) null else Sosed.brskalnik(context)

    fun stanje(context: Context, naprej: (Stanje) -> Unit) {
        tujiLastnik(context)?.let { naprej(stanjeTujega(it)); return }
        val brskalnik = sosed(context)
        if (brskalnik != null) prekBrskalnika(context, brskalnik, ScitSorodnikStoritev.STANJE, naprej)
        else naprej(preberi(context, false))
    }

    fun vklopi(context: Context, naprej: (Stanje) -> Unit) {
        val brskalnik = sosed(context)
        if (brskalnik != null) { prekBrskalnika(context, brskalnik, ScitSorodnikStoritev.VKLOPI, naprej); return }
        // Link (in Scit) te naprave vodi druga Safeer aplikacija: njenega VPN ne prevzamemo, uporabnik izve, kdo ga vodi.
        tujiLastnik(context)?.let { naprej(stanjeTujega(it)); return }
        // Scit vodimo mi: ce tece v sosedi (stara postavitev), ga tam najprej ugasnemo - en tunel naenkrat.
        Sosed.brskalnik(context)?.let { paket ->
            Sosed.poslji(context, paket, ScitSorodnikStoritev.DEJANJE, ScitSorodnikStoritev.IZKLOPI,
                ScitSorodnikStoritev.ODGOVOR, potekMs = 4000) { }
        }
        val ok = si.safeer.tv.scit.Scit.vklopi(context)
        naprej(preberi(context, !ok))
    }

    fun izklopi(context: Context, naprej: (Stanje) -> Unit) {
        val brskalnik = sosed(context)
        if (brskalnik != null) { prekBrskalnika(context, brskalnik, ScitSorodnikStoritev.IZKLOPI, naprej); return }
        si.safeer.tv.scit.Scit.izklopi(context)
        naprej(preberi(context, false))
    }

    /** Sistemsko okno z dovoljenjem za VPN (prvic); po vrnitvi klicatelj znova prebere stanje. */
    fun odpriVklop(context: Context): Boolean {
        if (tujiLastnik(context) != null) return false
        val brskalnik = sosed(context)
        val namera = if (brskalnik != null)
            Intent().setComponent(ComponentName(brskalnik, "si.safeer.tv.scit.ScitActivity"))
        else Intent(context, ScitActivity::class.java)
        return try { context.startActivity(namera.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        catch (e: Throwable) { Log.w(TAG, "Okna za vklop ni mogoce odpreti: ${e.message}"); false }
    }

    /** Zaslon Scita (zadnja imena, izjeme) - samo, kadar Scit vodimo mi; sicer false (klicatelj pokaze kratko razlago). */
    fun odpriZaslon(context: Context): Boolean {
        if (sosed(context) != null || tujiLastnik(context) != null) return false
        return try {
            context.startActivity(Intent(context, ScitActivity::class.java).putExtra(ScitActivity.EXTRA_POKAZI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        } catch (e: Throwable) { Log.w(TAG, "Zaslona Scita ni mogoce odpreti: ${e.javaClass.simpleName}"); false }
    }

    /** Scit vodimo mi (ne soseda) - za ponudbo ob prvem zagonu. */
    fun vodimo(context: Context): Boolean =
        si.safeer.tv.scit.ScitPregled.smemoVklopitiSami(Sosed.vodimLink(context), sosed(context))

    /** Ali Scit tece v sosednji aplikaciji (takrat ga ne kaze vklapljati se pri nas). */
    fun jeVklopljen(context: Context): Boolean =
        if (sosed(context) != null) zadnjeVklopljeno
        else si.safeer.tv.scit.Scit.jeVklopljen(context)

    @Volatile private var zadnjeVklopljeno = false

    private fun prekBrskalnika(context: Context, paket: String, kaj: Int, naprej: (Stanje) -> Unit) {
        Sosed.poslji(context, paket, ScitSorodnikStoritev.DEJANJE, kaj, ScitSorodnikStoritev.ODGOVOR,
            potekMs = 6000) { b ->
            if (b == null) { naprej(Stanje(false, false, false, false, 0, 0, false)); return@poslji }
            zadnjeVklopljeno = b.getBoolean("vklopljen")
            naprej(Stanje(true, b.getBoolean("vklopljen"), b.getBoolean("pripravljen"), b.getString("stanje") == "tece",
                b.getLong("blokiranih"), b.getInt("domen"), b.getBoolean("potrebuje_okno")))
        }
    }

    private fun preberi(context: Context, potrebujeOkno: Boolean): Stanje {
        val s = si.safeer.tv.scit.Scit.statistika(context)
        zadnjeVklopljeno = si.safeer.tv.scit.Scit.jeVklopljen(context)
        return Stanje(true, zadnjeVklopljeno, si.safeer.tv.scit.Scit.jePripravljen(context),
            s.stanje == "tece", s.blokiranih, s.domen, potrebujeOkno)
    }
}
