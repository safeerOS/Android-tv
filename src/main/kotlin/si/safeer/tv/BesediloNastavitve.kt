package si.safeer.tv

import android.content.Context

/** Uporabnikova izbira velikosti besedila (SharedPreferences, samo ta naprava); stopnje: [BesediloVelikostPravila]. */
object BesediloNastavitve {
    private const val PREFS = "safeer_besedilo_velikost"

    fun stopnja(context: Context): Int = BesediloVelikostPravila.veljavnaStopnja(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("stopnja", BesediloVelikostPravila.PRIVZETA_STOPNJA))

    fun nastavi(context: Context, stopnja: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("stopnja", BesediloVelikostPravila.veljavnaStopnja(stopnja)).apply()
    }
}
