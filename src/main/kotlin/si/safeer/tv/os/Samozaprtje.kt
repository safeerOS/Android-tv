package si.safeer.tv.os

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Safeer OS ob vrnitvi domov prosi nase aplikacije v ozadju, da se zaprejo same; brez ADB in brez nastavitve uporabnika.
 * Prosnjo poslje in sprejme samo aplikacija z istim podpisom. Pravila: [AdbLokalnoPravila.smemSeZapreti].
 */
object Samozaprtje {
    private const val TAG = "SafeerPomnilnik"
    private const val DEJANJE = "si.safeer.tv.ZAPRI_SE"
    private const val DOVOLJENJE = "si.safeer.tv.permission.LINK"
    private const val POSLANO = "poslano"
    /** Med sprejemom prosnje Android proces steje za dejaven; pravo stanje izmerimo po tem zamiku. */
    private const val ZAMIK_MS = 1_500L

    private var vidnih = 0   // samo glavna nit

    /** Samo dinamicen sprejemnik: prosnja ugasnjene aplikacije ne zazene. */
    fun prosi(c: Context, paket: String) {
        val prosnja = Intent(DEJANJE).setPackage(paket).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
            .putExtra(POSLANO, SystemClock.elapsedRealtime())
        Log.i(TAG, "prosnja za samozaprtje: $paket")
        try { c.sendBroadcast(prosnja, DOVOLJENJE) } catch (e: Exception) { Log.w(TAG, "prosnja za samozaprtje: ${e.javaClass.simpleName}") }
    }

    fun prijavi(app: Application) {
        if (!AdbLokalnoPravila.zapreSeSama(app.packageName, null) || Application.getProcessName() != app.packageName) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { vidnih++ }
            override fun onActivityStopped(a: Activity) { vidnih-- }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        val sprejemnik = object : BroadcastReceiver() {
            override fun onReceive(c: Context, namera: Intent) {
                val poslano = namera.getLongExtra(POSLANO, 0L)
                Handler(Looper.getMainLooper()).postDelayed({ zapriCeSmem(app, poslano) }, ZAMIK_MS)
            }
        }
        val filter = IntentFilter(DEJANJE)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(sprejemnik, filter, DOVOLJENJE, null, Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") app.registerReceiver(sprejemnik, filter, DOVOLJENJE, null)
    }

    private fun zapriCeSmem(app: Application, poslano: Long) {
        val stanje = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(stanje)
        // Zvok strani v ozadju nima storitve v ospredju, zato ga pomembnost procesa ne pokaze.
        val igraZvok = Pomnilnik.zvokAktiven(app)   // AudioManager.isMusicActive
        val smem = !igraZvok && AdbLokalnoPravila.smemSeZapreti(vidnih, stanje.importance, SystemClock.elapsedRealtime() - poslano)
        Log.i(TAG, "samozaprtje: ${if (smem) "zapiram se" else "ostanem"} (vidnih=$vidnih, pomembnost=${stanje.importance}, zvok=$igraZvok)")
        if (smem) android.os.Process.killProcess(android.os.Process.myPid())
    }
}
