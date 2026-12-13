package si.safeer.tv.os

import si.safeer.tv.R

import android.content.Context

/**
 * Identiteta in shramba Safeer OS v Linku.
 *
 * Id je "sorodnik" sredisca na tem televizorju (`<id sredisca>-os`), kot je Safeer Control sorodnik
 * brskalnika na racunalniku. Poverilnice (zeton, odtis) so v zasebnih nastavitvah aplikacije.
 */
object Identiteta {
    private const val PREFS = "safeer_os_link"

    /**
     * Id iz kljuca TE aplikacije (`n-…-os`): Safeer OS v svojem procesu ima svoj kljuc v KeyStore, zato svoj
     * id; na tablici (ista aplikacija kot brskalnik) je to id sredisca + "-os". Stari `tv-…-os` ostane v krogu
     * kot alias - hub ga ob prvi prijavi s podpisom poveze z novim.
     */
    fun id(context: Context): String = si.safeer.tv.cast.HubKrmilnik.lastniId() + "-os"

    fun beri(context: Context): Sorodnik.Poverilnice? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val hub = p.getString("hub_url", null) ?: return null
        // Zeton v Keystore; stari zapis v besedilu se ob prvem branju prepise ali izbrise (D1, najdba 16).
        val zeton = ZetonPravila.preberi(ZetonKeystore.shramba(p), ZetonKeystore, "token", "token_k") ?: return null
        val odtis = p.getString("fp", null) ?: return null
        return Sorodnik.Poverilnice(hub, zeton, odtis, p.getString("hub_id", "") ?: "")
    }

    fun shrani(context: Context, p: Sorodnik.Poverilnice) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString("hub_url", p.hubUrl).putString("fp", p.odtis).putString("hub_id", p.hubId).apply()
        // Brez Keystore zetona ni: ponovna seznanitev, nikoli zeton v besedilu.
        if (!ZetonPravila.shrani(ZetonKeystore.shramba(prefs), ZetonKeystore, "token", "token_k", p.zeton))
            android.util.Log.w("SafeerOsMedia", "Zetona naprave ni bilo mogoce shraniti (Keystore): potrebna je ponovna seznanitev")
    }

    fun pozabi(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
