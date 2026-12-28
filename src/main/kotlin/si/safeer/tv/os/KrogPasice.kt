package si.safeer.tv.os

import android.app.Activity
import si.safeer.tv.R

/**
 * Vprasanji Dovoli / Zavrni (prosnja za ozji krog, vrnitev odstranjene naprave) kot tiha pasica na zaslonu v ospredju.
 * Zaslon klice [pripni] v onResume in [odpni] v onPause. Vse na glavni niti.
 */
object KrogPasice {
    private var zaslon: Activity? = null
    private var vrnitevVidna = false
    private var vrnitevPotekla = false

    fun pripni(a: Activity) {
        zaslon = a
        vrnitevPotekla = false
        KrogProsnja.prikaz = { c -> a.runOnUiThread { if (zaslon === a && !a.isFinishing) prosnja(a, c) } }
        KrogProsnja.cakajoca()?.let { prosnja(a, it) }
        KrogVrnitev.prikaz = { a.runOnUiThread { if (zaslon === a && !a.isFinishing) { vrnitevPotekla = false; vrnitev(a) } } }
        // Druge pasice ne prekrije (OK, namenjen njej, bi odprl dostop); na vrsto pride, ko se zapre. Neodgovorjena caka na naslednji prihod.
        PredajaObvestilo.obZaprtju = { potekla ->
            if (potekla && vrnitevVidna) vrnitevPotekla = true
            vrnitevVidna = false
            a.window?.decorView?.post { if (zaslon === a && !a.isFinishing) vrnitev(a) }
        }
        vrnitev(a)
    }

    fun odpni(a: Activity) {
        if (zaslon !== a) return
        zaslon = null
        PredajaObvestilo.obZaprtju = null
        PredajaObvestilo.pozabiOdlozene()
        vrnitevVidna = false          // zaprtje ob odhodu z zaslona obZaprtju ne javi
        KrogProsnja.prikaz = null
        KrogVrnitev.prikaz = null
        PredajaObvestilo.umakniPasico()      // vprasanje caka pri sebi in se pokaze na naslednjem zaslonu
    }

    private fun prosnja(a: Activity, c: KrogProsnja.Cakajoca) {
        PredajaObvestilo.pasicaSplosna(a, a.getString(R.string.os_krog_prosnja, si.safeer.tv.link.KrogVrnitevPravila.cistoIme(c.ime)), a.getString(R.string.os_krog_dovoli),
            a.getString(R.string.os_krog_zavrni), { KrogProsnja.dovoli(a, c) }, { KrogProsnja.zavrni(c) }, previdno = true)
    }

    /** Odstranjeno napravo je vrnila naprava brez polnega dostopa: velja sele, ko to potrdi uporabnik tukaj. */
    private fun vrnitev(a: Activity) {
        if (vrnitevPotekla || PredajaObvestilo.vidna) return
        val p = KrogVrnitev.cakajoca(a) ?: return
        vrnitevVidna = PredajaObvestilo.pasicaSplosna(a, a.getString(R.string.os_krog_vrnitev, KrogVrnitev.imePredlagatelja(a, p), KrogVrnitev.opisNaprave(a, p)),
            a.getString(R.string.os_krog_dovoli), a.getString(R.string.os_krog_zavrni), { KrogVrnitev.dovoli(a, p) }, { KrogVrnitev.zavrni(a, p) }, previdno = true)
    }
}
