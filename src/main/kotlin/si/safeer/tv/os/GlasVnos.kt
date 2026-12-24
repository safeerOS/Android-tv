package si.safeer.tv.os

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import si.safeer.tv.R

/**
 * Glasovni vnos besedila iskanja prek sistemske prepoznave govora (lupa domaceg zaslona in naslovna vrstica brskalnika).
 * Pravila izida: [GlasPravila]; vsak izid razen preklica pokaze iskanje ali sporocilo (lastnik 17. 12. 2026).
 *
 * Pomocnik ne ve, kaj se z besedilom zgodi: to odloci klicatelj ([izid] dobi `naIsci`). Lupa ga izvede kot iskanje ali
 * ukaz (»… na TV«), naslovna vrstica brskalnika kot natipkano. Lastnik 17. 12. 2026: to je podlaga za naprej, ko bo Lina
 * z glasovnim vnosom upravljala tablico - njen vnos bo en klicatelj vec, ne nov nacin prepoznave.
 */
object GlasVnos {
    /** Odpre sistemsko prepoznavo; odgovor pride v onActivityResult z [zahteva] ([izid]). Vrne false, ce je naprava nima. */
    fun zacni(a: Activity, zahteva: Int, namig: String): Boolean {
        val namen = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, namig)
        try { @Suppress("DEPRECATION") a.startActivityForResult(namen, zahteva); return true }
        catch (_: ActivityNotFoundException) { Toast.makeText(a, R.string.os_mediji_ni_glasovnega, Toast.LENGTH_LONG).show() }
        return false
    }

    /** Izid prepoznave: [naIsci] dobi izgovorjeno besedilo; drugace vidno sporocilo (preklic je tih). */
    fun izid(a: Activity, izid: Int, podatki: Intent?, naIsci: (String) -> Unit) {
        val predlogi = podatki?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val rezultat = GlasPravila.izid(izid, predlogi)
        android.util.Log.i("SafeerLupa", "glas: koda=$izid predlogov=${predlogi?.size ?: 0} izid=${rezultat::class.java.simpleName}")
        val sporocilo = when (rezultat) {
            is GlasPravila.Izid.Isci -> { naIsci(GlasPravila.zaNavigacijo(rezultat.besedilo)); return }
            GlasPravila.Izid.Preklic -> return
            GlasPravila.Izid.NiRazumel -> R.string.os_lupa_glas_ni_razumel
            GlasPravila.Izid.Omrezje -> R.string.os_lupa_glas_omrezje
            GlasPravila.Izid.Mikrofon -> R.string.os_lupa_glas_mikrofon
            GlasPravila.Izid.Napaka -> R.string.os_lupa_glas_napaka
        }
        Toast.makeText(a, sporocilo, Toast.LENGTH_LONG).show()
    }
}
