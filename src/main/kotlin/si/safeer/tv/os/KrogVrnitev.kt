package si.safeer.tv.os

import android.content.Context
import android.widget.Toast
import si.safeer.tv.R
import si.safeer.tv.cast.KrogNaprave
import si.safeer.tv.cast.KrogZaupanja
import si.safeer.tv.link.KrogVrnitevPravila

/** Vprasanje Dovoli / Zavrni, ko naprava brez polnega dostopa v Link vrne odstranjeno napravo. Pravila: link/KrogVrnitevPravila. */
object KrogVrnitev {
    private const val PREFS = "safeer_krog_vrnitve"
    private val pravila = KrogVrnitevPravila<KrogZaupanja.Clan>()

    /** Zaslon v ospredju ([OsActivity]); brez njega vprasanje pocaka na naslednje odprtje. */
    @Volatile var prikaz: (() -> Unit)? = null

    fun zacni() {
        KrogNaprave.obPredloguVrnitve = { c, predlogi -> prejmi(c, predlogi) }
    }

    /** Samo naprava, ne predlagatelj: s pripono svojega id-ja bi po Zavrni takoj vprasal znova. */
    private fun kljuc(p: KrogZaupanja.Clan) = KrogZaupanja.idIzKljuca(p.kljuc)
    private fun shramba(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun prejmi(c: Context, predlogi: List<KrogZaupanja.Clan>) {
        val zdaj = System.currentTimeMillis()
        if (predlogi.count { pravila.prejmi(kljuc(it), it, { shramba(c).getLong(kljuc(it), 0L) }, zdaj, KrogNaprave.krog(c).casOdstranitve(it)) } > 0) prikaz?.invoke()
    }

    fun cakajoca(c: Context): KrogZaupanja.Clan? = pravila.naslednji { KrogNaprave.krog(c).cakaPotrditev(it) }

    /** Ime si clan lahko da sam ali ga da drug clan: zraven je zacetek id-ja iz njegovega kljuca. */
    fun imePredlagatelja(c: Context, p: KrogZaupanja.Clan): String {
        val k = KrogNaprave.krog(c).clanZaId(p.dodal) ?: return p.dodal.take(12)
        return "${KrogVrnitevPravila.cistoIme(k.ime)} (${KrogZaupanja.idIzKljuca(k.kljuc).take(8)})".trim()
    }

    /** Ime in platforma iz nasega kroga z zacetkom id-ja: tista v predlogu izbere predlagatelj. */
    fun opisNaprave(c: Context, p: KrogZaupanja.Clan): String {
        val z = KrogNaprave.krog(c).znanaNaprava(p) ?: return kljuc(p).take(8)
        return "${KrogVrnitevPravila.cistoIme(z.ime)} (${KrogVrnitevPravila.cistoIme(z.platforma, 12)}, ${kljuc(p).take(8)})"
    }

    fun dovoli(c: Context, p: KrogZaupanja.Clan) {
        pravila.odlocen(kljuc(p))
        val glavna = android.os.Handler(android.os.Looper.getMainLooper())
        val odjemalec = LinkUpravitelj.pridobi(c).odjemalec
        Thread {                                  // podpis in zapis ne smeta ustaviti zaslona
            val uspelo = KrogNaprave.krog(c).potrdiVrnitev(p)
            // Sredisce je lahko druga naprava: brez tega bi potrditev ostala samo tu. Brez povezave gre ob naslednji.
            if (uspelo) {
                odjemalec.ponudiKrog()
                // Brskalnik in sprejemnik imata svojo povezavo s srediscem.
                si.safeer.tv.cast.CastReceiverService.instance?.posljiSporocilo(org.json.JSONObject().put("id", java.util.UUID.randomUUID().toString())
                    .put("type", "trust.names").put("payload", org.json.JSONObject(KrogNaprave.krog(c).json())))
            }
            glavna.post { Toast.makeText(c, if (uspelo) c.getString(R.string.os_krog_vrnjena, opisNaprave(c, p)) else c.getString(R.string.os_krog_stara), Toast.LENGTH_LONG).show() }
        }.start()
    }

    fun zavrni(c: Context, p: KrogZaupanja.Clan) {
        shramba(c).edit().putLong(kljuc(p), System.currentTimeMillis()).apply()      // najprej cas, nato iz vrste
        pravila.odlocen(kljuc(p))
    }
}
