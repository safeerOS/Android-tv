package si.safeer.tv.cast

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Seznanitev naprave s Safeer Hubom - s kodo, ki je nikoli ne posljemo po omrezju.
 *
 * Kodo pokaze gostitelj (naprava, na kateri Safeer Link tece). Uporabnik jo prebere z
 * njegovega zaslona in vtipka tukaj. Iz kode obe strani s SPAKE2 (RFC 9382) izpeljeta
 * skupni kljuc; po omrezju gredo samo tocke krivulje in potrditvi, iz katerih se brez kode
 * ne da nicesar. Kdor gostiteljevega zaslona ne vidi, se ne more prikljuciti, tudi ce je v
 * istem omrezju - in tudi ce prestreza promet.
 *
 * Povezava je TLS. Pred seznanitvijo Hubovega potrdila se ne poznamo: sprejmemo tisto, ki
 * ga vidimo, njegov prstni odtis pa vpletemo v seznanitev. Ce je vmes napadalec s svojim
 * potrdilom, vidita strani razlicna odtisa, potrditvi se ne ujemata in seznanitev pade.
 * Po uspehu si odtis zapomnimo in od takrat naprej sprejmemo samo se tega.
 *
 * Zeton naprave odpira samo Cast in Sync, ne celotnega Controla.
 */
object HubPairing {

    private const val TAG = "SafeerHubPairing"
    const val PREFS_NAME = "safeer_cast_prefs"
    const val KEY_CONTROL_TOKEN = "control_token"

    /** Kodo pokaze gostitelj; naprava jo vtipka (in jo s SPAKE2 dokaze, ne poslje). */
    const val NACIN_KODA_NA_GOSTITELJU = "koda_na_gostitelju"

    private val glavna = Handler(Looper.getMainLooper())

    @Volatile
    private var tece = false

    /** Odprta prijava: caka na vnos kode. */
    private class Prijava(val osnova: String, val pairId: String, val hubId: String, val odtis: String,
                          val deviceId: String = "", val oznaka: Long = 0L)

    /** Kaj je prinesla zadnja uspesna seznanitev (za klicatelja, ki si mora poverilnice shraniti sam). */
    class Izid(val hubId: String, val odtis: String, val zeton: String)

    @Volatile
    var zadnjaSeznanitev: Izid? = null
        private set

    /** Stabilna koda napake, s katero je sredisce zavrnilo zadnji zacetek seznanitve (null = ni je ali ni odgovora). */
    @Volatile
    var zadnjaNapaka: String? = null
        private set

    /** Sredisce je povezovanje s kodo zaprlo (nekdo je ugibal kodo): uporabniku povemo, kaj naj naredi. */
    fun kodaZaprtaPriSrediscu(): Boolean = zadnjaNapaka == "seznanitev_zaprta"

    @Volatile
    private var odprta: Prijava? = null

    /** Osnovni naslov Huba (https://...) iz naslova WebSocketa. */
    fun httpBase(wsUrl: String): String =
        wsUrl.replace(Regex("^wss"), "https").replace(Regex("^ws"), "http")
            .substringBefore("/cast/ws").substringBefore("/link/ws").substringBefore("/safeer/ws")
            .trimEnd('/')

    fun token(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CONTROL_TOKEN, null)

    /** False = medtem odjava: nic ni zapisano in [zadnjaSeznanitev] ostane prazna. [hubUrl] = nov naslov (QR). */
    private fun shraniZeton(context: Context, hubId: String, zeton: String, odtis: String, oznaka: Long, hubUrl: String? = null): Boolean =
        KrogNaprave.zapisiPovezavo(context, oznaka) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (hubUrl != null) putString("hub_url", hubUrl).putString("hub_ticket_path", "/cast/ticket")
            putString(KEY_CONTROL_TOKEN, zeton).putString(HubTls.KEY_HUB_FP, odtis)
            // Tudi v seznam seznanitev: ko ta Hub ugasne in se vrne drug znani, ni nove kode.
            Seznanitve.zapomni(context, odtis, zeton, hubUrl ?: prefs.getString("hub_url", "") ?: "")
            zadnjaSeznanitev = Izid(hubId, odtis, zeton)
        }

    internal fun pozabiZadnjo() { zadnjaSeznanitev = null }

    /** Odjemalec, ki pred seznanitvijo sprejme katerokoli potrdilo in si zapomni njegov odtis. */
    private fun odjemalecTofu(): Pair<OkHttpClient, HubTls.Zaupnik> {
        val (g, z) = HubTls.okhttp(
            OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS), null
        )
        return g.build() to z
    }

    /** Odjemalec, ki zaupa samo Hubu z danim odtisom. */
    private fun odjemalecPripet(odtis: String): OkHttpClient =
        HubTls.okhttp(OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS), odtis)
            .first.build()

    private fun post(odjemalec: OkHttpClient, url: String, telo: JSONObject): Pair<Int, JSONObject?> {
        val zahteva = Request.Builder().url(url)
            .post(telo.toString().toRequestBody("application/json".toMediaTypeOrNull())).build()
        odjemalec.newCall(zahteva).execute().use { odgovor ->
            // Meja (1 MiB: odgovor finish nosi krog): zlonameren (se nepripet) hub ne sme napolniti pomnilnika televizorja; prevelik odgovor je neveljaven.
            val besedilo = odgovor.body?.byteStream()?.let { OmejenoBranje.beri(it) }.orEmpty()
            val json = try { JSONObject(besedilo) } catch (e: Exception) { null }
            return odgovor.code to json
        }
    }

    /**
     * Ali sredisce ravno kaze 6-mestno kodo (odprto »Poveži naprave«). true/false, null = staro sredisce
     * brez te poti ali ni odgovora. Blokira (najvec ~5 s) - klicati v ozadju.
     */
    fun imaOdprtoKodo(wsUrl: String): Boolean? {
        val osnova = httpBase(wsUrl)
        if (!osnova.startsWith("https://")) return null
        return try {
            val (koda, json) = post(odjemalecTofu().first, "$osnova/cast/pair/qr/odprto", JSONObject())
            if (koda == 200 && json != null && json.has("open")) json.optBoolean("open") else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Zacne seznanitev. `nacinZnan` dobi nacin in prazno kodo (kodo pokaze gostitelj);
     * vmesnik nato ponudi vnos in ga poslje s [potrdiKodo]. `koncano(false)`, ce ne gre.
     */
    fun pair(
        context: Context, wsUrl: String, deviceId: String, deviceName: String,
        nacinZnan: (String, String) -> Unit,
        koncano: (Boolean) -> Unit
    ) {
        if (tece) {
            Log.i(TAG, "Seznanitev ze tece.")
            return
        }
        val osnova = httpBase(wsUrl)
        if (!osnova.startsWith("https://")) {
            // Hub brez TLS: zeton bi potoval v cistem besedilu. Tak Hub naj se posodobi.
            Log.w(TAG, "Hub brez TLS ($osnova); seznanitev zavrnjena.")
            glavna.post { koncano(false) }
            return
        }
        tece = true
        odprta = null
        zadnjaNapaka = null
        val oznaka = KrogNaprave.oznakaOdjave(context)
        Thread {
            try {
                val (odjemalec, zaupnik) = odjemalecTofu()
                val (koda, json) = post(odjemalec, "$osnova/cast/pair/start", JSONObject().apply {
                    put("device_id", deviceId)
                    put("name", deviceName)
                })
                val pairId = json?.optString("pair_id").orEmpty()
                val nacin = json?.optString("nacin").orEmpty()
                val hubId = json?.optString("hub_id").orEmpty().ifBlank { HubUsmerjevalnik.IDENTITETA_HUBA }
                val odtis = zaupnik.videni.orEmpty()
                if (koda != 200 || pairId.isBlank() || odtis.isBlank()) {
                    zadnjaNapaka = json?.optString("code").orEmpty().ifBlank { null }
                    Log.w(TAG, "Prijave ni bilo mogoce zaceti (koda $koda${zadnjaNapaka?.let { ", $it" } ?: ""}).")
                    tece = false
                    glavna.post { koncano(false) }
                    return@Thread
                }
                if (nacin != HubUsmerjevalnik.NACIN_SPAKE2) {
                    // Starejsi Hub, ki bi kodo prejel po omrezju. Ne sodelujemo; Hub naj se posodobi.
                    Log.w(TAG, "Hub ne zna varnega seznanjanja (nacin '$nacin'); posodobi Safeer na njem.")
                    tece = false
                    glavna.post { koncano(false) }
                    return@Thread
                }
                odprta = Prijava(osnova, pairId, hubId, odtis, deviceId, oznaka)
                Log.i(TAG, "Cakam, da uporabnik vtipka kodo z gostitelja (odtis ${odtis.take(12)}…).")
                glavna.post { nacinZnan(NACIN_KODA_NA_GOSTITELJU, "") }
            } catch (e: Exception) {
                Log.w(TAG, "Prijave ni bilo mogoce zaceti: ${e.message}")
                tece = false
                glavna.post { koncano(false) }
            }
        }.start()
    }

    /**
     * Uporabnik je vtipkal kodo z gostiteljevega zaslona. `izid` dobi true ob uspehu, sicer
     * false in stabilno kodo napake ("napacna_koda", "prevec_poskusov", ...).
     */
    fun potrdiKodo(context: Context, koda: String, deviceId: String, izid: (Boolean, String?) -> Unit) {
        val p = odprta
        if (p == null) {
            glavna.post { izid(false, "seznanitev_ne_tece") }
            return
        }
        val app = context.applicationContext
        val vnos = koda.trim()
        if (vnos.length < 4) {
            glavna.post { izid(false, "napacna_koda") }
            return
        }
        Thread {
            try {
                // Ves cas seznanitve govorimo z natanko tistim potrdilom, ki smo ga videli na zacetku.
                val odjemalec = odjemalecPripet(p.odtis)
                // Sredisce ima lahko odprtih vec kod (svoj zaslon in povabilo druge naprave), krog preveri eno: isti vnos
                // preizkusimo na vseh. Trdna meja, da lazno sredisce z enim vnosom ne dobi neomejeno poskusov.
                lateinit var cb: ByteArray
                for (krog in 1..HubUsmerjevalnik.NAJVEC_KOD) {
                    val spake = Spake2.odjemalec(vnos, deviceId, p.hubId, p.odtis.toByteArray(Charsets.UTF_8), p.pairId.toByteArray(Charsets.UTF_8))
                    val (k1, j1) = post(odjemalec, "${p.osnova}/cast/pair/spake", JSONObject().apply {
                        put("pair_id", p.pairId)
                        put("device_id", deviceId)
                        put("pb", HubUsmerjevalnik.bajteVHex(spake.sporocilo()))
                    })
                    if (k1 != 200) {
                        val razlog = j1?.optString("code").orEmpty().ifBlank { "povezava_ni_uspela" }
                        if (razlog == "prevec_poskusov" || razlog == "prijava_ne_obstaja") { tece = false; odprta = null }
                        glavna.post { izid(false, razlog) }
                        return@Thread
                    }
                    val pa = HubUsmerjevalnik.hexVBajte(j1?.optString("pa").orEmpty())
                    val ca = HubUsmerjevalnik.hexVBajte(j1?.optString("ca").orEmpty())
                    if (pa == null || ca == null) {
                        glavna.post { izid(false, "povezava_ni_uspela") }
                        return@Thread
                    }
                    cb = try { spake.zakljuci(pa) } catch (e: IllegalArgumentException) {
                        glavna.post { izid(false, "povezava_ni_uspela") }
                        return@Thread
                    }
                    if (spake.preveri(ca)) break
                    if (krog == HubUsmerjevalnik.NAJVEC_KOD || (j1?.optInt("se_kod") ?: 0) <= 0) {
                        // Hub ne pozna iste kode ali pa je vmes kdo z drugim potrdilom. Hubu tega ne
                        // posljemo (ne dajemo mu materiala), poskus pa pri njem vseeno steje.
                        Log.w(TAG, "Hubova potrditev se ne ujema: napacna koda ali napadalec v sredini.")
                        glavna.post { izid(false, "napacna_koda") }
                        return@Thread
                    }
                }
                val (k2, j2) = post(odjemalec, "${p.osnova}/cast/pair/finish", JSONObject().apply {
                    put("pair_id", p.pairId)
                    put("device_id", deviceId)
                    put("cb", HubUsmerjevalnik.bajteVHex(cb))
                    val pubkey = try { HubTls.javniKljucB64() } catch (_: Throwable) { "" }
                    if (pubkey.isNotBlank()) put("pubkey", pubkey).put("proof", dokazKljuca(p.odtis, p.pairId, deviceId))
                    put("platform", HubKrmilnik.platforma(app))
                })
                val zeton = j2?.optString("token").orEmpty()
                if (k2 != 200 || zeton.isBlank()) {
                    val razlog = j2?.optString("code").orEmpty().ifBlank { "napacna_koda" }
                    if (razlog == "id_zaseden" || razlog == "prevec_poskusov" || razlog == "prijava_ne_obstaja") { tece = false; odprta = null }
                    glavna.post { izid(false, razlog) }
                    return@Thread
                }
                if (KrogNaprave.oznakaOdjave(app) != p.oznaka) {
                    zavrziPoOdjavi(p.osnova, zeton, p.odtis, j2?.optJSONObject("ring")?.toString())
                    tece = false; odprta = null
                    glavna.post { izid(false, "povezava_ni_uspela") }
                    return@Thread
                }
                if (!shraniZeton(app, p.hubId, zeton, p.odtis, p.oznaka)) {
                    zavrziPoOdjavi(p.osnova, zeton, p.odtis, j2?.optJSONObject("ring")?.toString())
                    tece = false; odprta = null
                    glavna.post { izid(false, "povezava_ni_uspela") }
                    return@Thread
                }
                j2?.optJSONObject("ring")?.let { KrogNaprave.sprejmi(app, it.toString(), p.oznaka) }
                tece = false
                odprta = null
                Log.i(TAG, "Naprava je seznanjena s Safeer Hubom; odtis potrdila pripet in krog shranjen.")
                glavna.post { izid(true, null) }
            } catch (e: Exception) {
                Log.w(TAG, "Kode ni bilo mogoce potrditi: ${e.message}")
                glavna.post { izid(false, "povezava_ni_uspela") }
            }
        }.start()
    }

    /** Podpis, da ima naprava zasebni kljuc (HubUsmerjevalnik.dokazanKljuc); "" ob napaki - sredisce s porokom ga ne terja. */
    fun dokazKljuca(odtis: String, vezava: String, deviceId: String): String =
        try { HubTls.podpisi(HubUsmerjevalnik.podatkiDokaza(odtis, vezava, deviceId)) } catch (_: Throwable) { "" }

    /** Seznanitev tece in caka na kodo z gostitelja (uporabnik je sel po kodo in se vrnil). */
    fun cakaNaKodo(): Boolean = tece && odprta != null

    /**
     * Pridruzitev s QR kodo, ki jo pokaze sredisce (prijavno okno Safeer OS na televizorju). V kodi je
     * celoten odtis potrdila sredisca, zato ze prva zahteva govori samo s tem potrdilom - vsiljivec v
     * sredini pade kot pri 6-mestni kodi. [naslov] = "ip:vrata" iz kode. `izid(true, null)` ali
     * (false, koda napake: qr_ne_obstaja, prevec_poskusov, prevec_naprav, povezava_ni_uspela).
     */
    fun pridruziSQr(
        context: Context, naslov: String, odtis: String, qrId: String, skrivnost: String,
        deviceId: String, ime: String, izid: (Boolean, String?) -> Unit
    ) {
        val app = context.applicationContext
        val oznaka = KrogNaprave.oznakaOdjave(app)
        Thread {
            try {
                val osnova = "https://$naslov"
                val (koda, json) = post(odjemalecPripet(odtis.lowercase()), "$osnova/cast/pair/qr/join", JSONObject().apply {
                    put("qr_id", qrId)
                    put("secret", skrivnost)
                    put("device_id", deviceId)
                    put("name", ime)
                    val pubkey = try { HubTls.javniKljucB64() } catch (_: Throwable) { "" }
                    if (pubkey.isNotBlank()) put("pubkey", pubkey).put("proof", dokazKljuca(odtis, qrId, deviceId))
                    put("platform", HubKrmilnik.platforma(app))
                })
                val zeton = json?.optString("token").orEmpty()
                if (koda != 200 || zeton.isBlank()) {
                    val razlog = json?.optString("code").orEmpty().ifBlank { "povezava_ni_uspela" }
                    glavna.post { izid(false, razlog) }
                    return@Thread
                }
                if (KrogNaprave.oznakaOdjave(app) != oznaka) {
                    zavrziPoOdjavi(osnova, zeton, odtis.lowercase(), json?.optJSONObject("ring")?.toString())
                    glavna.post { izid(false, "povezava_ni_uspela") }
                    return@Thread
                }
                if (!shraniZeton(app, HubUsmerjevalnik.IDENTITETA_HUBA, zeton, odtis.lowercase(), oznaka, "wss://$naslov/cast/ws")) {
                    zavrziPoOdjavi(osnova, zeton, odtis.lowercase(), json?.optJSONObject("ring")?.toString())
                    glavna.post { izid(false, "povezava_ni_uspela") }
                    return@Thread
                }
                json?.optJSONObject("ring")?.let { KrogNaprave.sprejmi(app, it.toString(), oznaka) }
                Log.i(TAG, "Naprava se je pridruzila srediscu s QR kodo; odtis potrdila pripet in krog shranjen.")
                glavna.post { izid(true, null) }
            } catch (e: Exception) {
                Log.w(TAG, "Pridruzitev s QR kodo ni uspela: ${e.message}")
                glavna.post { izid(false, "povezava_ni_uspela") }
            }
        }.start()
    }

    /** Sredisce izve, da ta naprava odhaja ([umiki] = KrogZaupanja.umikiOdhoda). [gotovo] na glavni niti: ali je odhod sprejelo. */
    fun odidi(hubUrl: String, zeton: String, odtis: String, umiki: String, gotovo: (Boolean) -> Unit) {
        val osnova = httpBase(hubUrl)
        if (!osnova.startsWith("https://") || zeton.isBlank() || odtis.isBlank()) { glavna.post { gotovo(hubUrl.isBlank()) }; return }
        Thread {
            val uspelo = try {
                val zahteva = Request.Builder().url("$osnova/cast/devices/leave").header("X-Safeer-Token", zeton)
                    .post("{\"umiki\":$umiki}".toRequestBody("application/json".toMediaTypeOrNull())).build()
                odjemalecPripet(odtis).newCall(zahteva).execute().use { it.code == 200 }
            } catch (e: Exception) {
                Log.i(TAG, "Odhoda ni bilo mogoce sporociti: ${e.javaClass.simpleName}")
                false
            }
            glavna.post { gotovo(uspelo) }
        }.start()
    }

    /** Prijava, zaceta pred odjavo, je uspela po njej: naprave ne poveze nazaj, sredisce pa jo spet pozabi. */
    private fun zavrziPoOdjavi(osnova: String, zeton: String, odtis: String, ring: String?) {
        val umiki = try {
            KrogZaupanja().run {
                lastniKljuc = HubTls.javniKljucB64(); podpisnik = { HubTls.podpisi(it) }
                ring?.let { zdruzi(it) }
                umikiOdhoda()
            }
        } catch (_: Throwable) { "{}" }
        odidi(osnova, zeton, odtis, umiki) { }
    }

    /**
     * Uporabnik je vnos kode opustil. Sredisce to izve, da koda na njegovem zaslonu ne visi do
     * poteka (starejse sredisce te poti ne pozna - takrat koda potece sama kot doslej).
     */
    fun prekini() {
        val p = odprta
        zadnjaSeznanitev = null
        tece = false
        odprta = null
        if (p == null || p.deviceId.isBlank()) return
        Thread {
            try {
                post(odjemalecPripet(p.odtis), "${p.osnova}/cast/pair/cancel", JSONObject().apply {
                    put("pair_id", p.pairId)
                    put("device_id", p.deviceId)
                })
            } catch (e: Exception) {
                Log.i(TAG, "Preklica prijave ni bilo mogoce sporociti: ${e.message}")
            }
        }.start()
    }

    /**
     * »Vpiši kodo z druge naprave« na napravi, ki je ze v Safeer Linku: dovoli napravo, ki kaze svojo 6-mestno
     * kodo (prijava s QR, npr. Safeer Control na racunalniku). Najprej sredisce v tem procesu, nato sredisce, s
     * katerim smo seznanjeni. [gotovo] dobi (uspelo, ime ali razlog) na glavni niti; razlog »qr_ne_obstaja«
     * pomeni, da koda ni koda naprave - klicatelj potem poskusi pridruzitev s kodo sredisca.
     */
    fun odobriKodo(context: Context, koda: String, gotovo: (Boolean, String) -> Unit) {
        val app = context.applicationContext
        val glavna = Handler(Looper.getMainLooper())
        Thread {
            var izid: Pair<Boolean, String> = false to "qr_ne_obstaja"
            try {
                HubKrmilnik.usmerjevalnik?.let { u ->
                    val (p, n) = u.odobriQr("", koda, HubKrmilnik.lastniId())
                    izid = if (p != null) true to p.ime else false to (n ?: "qr_ne_obstaja")
                }
                if (!izid.first && izid.second == "qr_ne_obstaja") {
                    val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val naslov = prefs.getString("hub_url", "") ?: ""
                    val zeton = token(app)
                    val odtis = prefs.getString(HubTls.KEY_HUB_FP, null)
                    val osnova = httpBase(naslov)
                    if (osnova.startsWith("https://") && !zeton.isNullOrBlank() && !odtis.isNullOrBlank()) {
                        val (g, _) = HubTls.okhttp(OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS)
                            .readTimeout(8, TimeUnit.SECONDS), odtis)
                        val telo = JSONObject().put("qr_id", "").put("secret", koda).toString()
                            .toRequestBody("application/json".toMediaTypeOrNull())
                        g.build().newCall(Request.Builder().url("$osnova/cast/pair/qr/approve")
                            .addHeader("X-Safeer-Token", zeton).post(telo).build()).execute().use { r ->
                            val o = try { JSONObject(r.body?.string().orEmpty()) } catch (_: Exception) { JSONObject() }
                            izid = when {
                                r.code == 200 && o.optBoolean("approved") -> true to o.optString("name")
                                r.code == 429 -> false to "prevec_poskusov"
                                r.code == 409 -> false to (o.optString("code").ifBlank { "ista_naprava" })
                                r.code == 401 || r.code == 403 -> false to "ni_seznanjena"
                                else -> false to "qr_ne_obstaja"
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Kode naprave ni bilo mogoce potrditi: ${e.message}")
                if (!izid.first) izid = false to "ni_huba"
            }
            glavna.post { gotovo(izid.first, izid.second) }
        }.start()
    }
}
