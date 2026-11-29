package si.safeer.tv.os

import android.app.Activity
import android.app.AlertDialog
import android.widget.Toast
import org.json.JSONObject
import si.safeer.tv.R

/**
 * »Predvajaj na TV« s telefona ali tablice (lastnik 29. 11. 2026: izberem film ali serijo, »Predvajaj na« TV, in se mora
 * tam zaceti predvajati). Posljemo samo identiteto (IMDb, sezona, epizoda); TV predvaja z lastnimi viri (media.play).
 * Naprava brez media.play (starejsa razlicica) dobi media.open: naslov odpre v svojem Medijskem centru.
 */
object PredvajajNaTv {
    private val IMDB = Regex("tt\\d{7,10}")

    /** Polja sporocila za [PredvajajNaTvPravila] ali null, ce IMDb ni znan (serija brez epizode: ostane odpiranje naslova). */
    fun polja(sk: si.safeer.tv.os.Jamendo.Skladba): Map<String, String>? {
        if (!sk.video || !IMDB.matches(sk.imdbId)) return null
        val serija = sk.mediaType == "tvseries"
        if (serija && (sk.season <= 0 || sk.episode <= 0)) return null
        val naslov = sk.naslov.filter { it.code >= 32 && it.code != 127 }.take(200)
        return if (serija) mapOf("vrsta" to "epizoda", "id" to sk.imdbId, "sezona" to sk.season.toString(),
            "epizoda" to sk.episode.toString(), "naslov" to naslov)
        else mapOf("vrsta" to "film", "id" to sk.imdbId, "naslov" to naslov)
    }

    /** Ali ima smisel ponuditi »Predvajaj na TV« za to kartico (video z znanim IMDb ali naslovom). */
    fun ponudi(sk: si.safeer.tv.os.Jamendo.Skladba): Boolean = sk.video && (IMDB.matches(sk.imdbId) || sk.naslov.isNotBlank())

    fun naprave(a: Activity): List<LinkOdjemalec.Naprava> {
        val link = LinkUpravitelj.pridobi(a.applicationContext)
        return link.naprave.filter { !link.jeTaNaprava(it) && it.platforma == "tv" && "remote" in it.zmoznosti && OzjiKrog.vKrogu(a, it.id) }
    }

    fun izberiInPoslji(a: Activity, sk: si.safeer.tv.os.Jamendo.Skladba) {
        val seznam = naprave(a)
        when {
            seznam.isEmpty() -> Toast.makeText(a, R.string.os_prikazi_na_ni_naprave, Toast.LENGTH_LONG).show()
            seznam.size == 1 -> poslji(a, seznam[0], sk)
            else -> AlertDialog.Builder(a).setTitle(R.string.os_prikazi_na_izberi)
                .setItems(seznam.map { DatotekeActivity.lepoIme(it.ime) }.toTypedArray()) { _, i -> poslji(a, seznam[i], sk) }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    fun poslji(a: Activity, n: LinkOdjemalec.Naprava, sk: si.safeer.tv.os.Jamendo.Skladba) {
        val ime = DatotekeActivity.lepoIme(n.ime)
        val polja = polja(sk)
        if (polja == null || "media.play" !in n.zmoznosti) { PrikaziNa.poslji(a, n, sk.naslov); return }
        val json = JSONObject().also { j -> polja.forEach { (k, v) -> j.put(k, v) } }
        LinkUpravitelj.pridobi(a.applicationContext).ukaz(n.id, "media.play", json, 15_000,
            LinkOdjemalec.Odgovor { izid, napaka ->
                a.runOnUiThread {
                    if (a.isFinishing) return@runOnUiThread
                    val koda = izid?.optString("code").orEmpty()
                    val sporocilo = when {
                        izid?.optBoolean("ok") == true -> a.getString(R.string.os_predvajaj_na_tv_zacelo, ime, sk.naslov)
                        koda == "neznano_dejanje" || koda == "ni_podprto" -> a.getString(R.string.os_prikazi_na_ne_zna, ime)
                        else -> a.getString(R.string.os_prikazi_na_napaka, ime) + if (napaka.isNotBlank()) " ($napaka)" else ""
                    }
                    Toast.makeText(a, sporocilo, Toast.LENGTH_LONG).show()
                }
            })
    }
}
