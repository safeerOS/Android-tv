package si.safeer.tv

import android.content.Context

/** Stikalo blokatorja oglasov v meniju (pregled 2.1.241, B8): doslej samo v pomnilniku, po zagonu je bilo spet vklopljeno. */
object AdBlockNastavitve {
    private const val PREFS = "safeer_adblock"

    /** Ob zagonu: shranjeno stikalo (privzeto vklopljeno) se prenese v [AdBlockEngine.isEnabled]. */
    fun nalozi(context: Context) {
        AdBlockEngine.isEnabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("vklopljen", true)
    }

    fun shrani(context: Context, vklopljen: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("vklopljen", vklopljen).apply()
    }
}
