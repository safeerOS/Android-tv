package si.safeer.tv.link

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import si.safeer.tv.cast.HubKrmilnik
import si.safeer.tv.cast.HubPairing
import si.safeer.tv.cast.HubTls
import si.safeer.tv.cast.HubUsmerjevalnik
import si.safeer.tv.cast.KrogNaprave
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Prijava racunalnika s QR kodo: uporabnik s kamero poskenira kodo v prijavnem oknu Safeer OS /
 * Safeer Control. Koda odpre to dejavnost (safeer://link/qr?... ali https://safeer.si/p#...).
 *
 * Ta naprava je ze v Safeer Linku, zato sme dovoliti. Pred vprasanjem preverimo, da je koda za NAS
 * Safeer Link: odtis potrdila, ki ga je videl racunalnik (v kodi), se mora ujemati z odtisom huba,
 * ki mu ta naprava zaupa. Tako koda z drugega omrezja ali od vsiljivca v sredini ne gre skozi.
 * Nic se ne zgodi brez uporabnikovega »Dovoli«.
 */
class QrPrijavaActivity : Activity() {

    companion object {
        private const val TAG = "SafeerQrPrijava"

        /** Koda, ki jo pokaze sredisce (Safeer OS na televizorju): ta naprava se mu pridruzi. */
        data class Pridruzitev(val id: String, val skrivnost: String, val odtis: String, val naslov: String)

        /** Ali je povezava katera koli koda Safeer (prijava racunalnika ali pridruzitev srediscu). */
        fun jeSafeerKoda(uri: Uri?): Boolean = razcleni(uri) != null || razcleniPridruzitev(uri) != null

        private fun parametri(uri: Uri?): Map<String, String>? {
            if (uri == null) return null
            return when {
                uri.scheme == "safeer" && uri.host == "link" && uri.path == "/qr" ->
                    uri.queryParameterNames.associateWith { uri.getQueryParameter(it).orEmpty() }
                uri.scheme == "https" && uri.host == "safeer.si" && (uri.path == "/p" || uri.path == "/p/") ->
                    (uri.fragment ?: "").split("&").mapNotNull {
                        val k = it.substringBefore("=", ""); if (k.isEmpty()) null else k to Uri.decode(it.substringAfter("="))
                    }.toMap()
                // Koda sredisca s stranjo spletnega odjemalca: http://<zasebni naslov>:<vrata>/#j=...
                uri.scheme == "http" && jeZasebniNaslov(uri.host) && (uri.path.isNullOrEmpty() || uri.path == "/") && !uri.fragment.isNullOrEmpty() ->
                    (uri.fragment ?: "").split("&").mapNotNull {
                        val k = it.substringBefore("=", ""); if (k.isEmpty()) null else k to Uri.decode(it.substringAfter("="))
                    }.toMap()
                else -> null
            }
        }

        /** Okteti, ne predpona niza (»10.evil.com« se zacne z »10.«) - QrPravila.jeZasebniIpv4. */
        private fun jeZasebniNaslov(h: String?): Boolean = QrPravila.jeZasebniIpv4(h)

        fun razcleniPridruzitev(uri: Uri?): Pridruzitev? {
            val p = parametri(uri) ?: return null
            val id = p["j"].orEmpty()
            val skrivnost = p["s"].orEmpty()
            val odtis = p["f"].orEmpty().lowercase()
            val naslov = p["a"].orEmpty()
            if (!Regex("^[0-9a-f]{8,64}$").matches(id) || skrivnost.length !in 16..128 ||
                !QrPravila.veljavenOdtis(odtis) || !QrPravila.zasebniNaslovSredisca(naslov)) return null
            return Pridruzitev(id, skrivnost, odtis, naslov)
        }

        /** (qr_id, skrivnost, cel odtis potrdila) iz povezave ali null, ce povezava ni prijava s QR. */
        /** Prijava s QR kodo: qr_id, skrivnost, odtis16 in naslov Huba, ki je kodo izdal (peer-to-peer -
         * naprava se poveze nanj neposredno, ne na huba, ki mu je morda ze zaupala prej). */
        data class Prijava(val id: String, val skrivnost: String, val odtis: String, val naslov: String)

        fun razcleni(uri: Uri?): Prijava? {
            if (uri == null) return null
            val parametri: Map<String, String> = when {
                uri.scheme == "safeer" && uri.host == "link" && uri.path == "/qr" ->
                    uri.queryParameterNames.associateWith { uri.getQueryParameter(it).orEmpty() }
                uri.scheme == "https" && uri.host == "safeer.si" && (uri.path == "/p" || uri.path == "/p/") ->
                    (uri.fragment ?: "").split("&").mapNotNull {
                        val k = it.substringBefore("=", ""); if (k.isEmpty()) null else k to Uri.decode(it.substringAfter("="))
                    }.toMap()
                else -> return null
            }
            val id = parametri["i"].orEmpty()
            val skrivnost = parametri["s"].orEmpty()
            val odtis = parametri["f"].orEmpty().lowercase()
            val naslov = parametri["a"].orEmpty()
            if (!Regex("^[0-9a-f]{8,64}$").matches(id) || skrivnost.length !in 16..128 ||
                !QrPravila.veljavenOdtis(odtis) ||
                (naslov.isNotEmpty() && !QrPravila.zasebniNaslovSredisca(naslov))) return null
            return Prijava(id, skrivnost, odtis, naslov)
        }
    }

    private val glavna = Handler(Looper.getMainLooper())
    private var qr: Prijava? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        razcleniPridruzitev(intent?.data)?.let { pridruzi(it); return }
        qr = razcleni(intent?.data)
        val koda = qr
        if (koda == null) { sporocilo(b("neveljavna")); return }
        // Clan kroga lahko dovoli tudi brez zetona (s podpisom); sicer velja pravilo zetona.
        if (!smeClan(koda)) {
            if (HubPairing.token(this).isNullOrBlank()) { sporocilo(b("niPovezana")); return }
            // Koda tujega Huba (drug odtis, brez kljuca kroga): ne klicemo ga - zeton bi sel napadalcu (pregled 3. 11. 2026).
            if (!smeZeton(koda)) { sporocilo(b("drugLink")); return }
        }
        Thread {
            val (odgovor, videni) = klic("/cast/pair/qr/info", koda)
            glavna.post {
                if (isFinishing) return@post
                when {
                    odgovor == null -> sporocilo(b("niHuba"))
                    !QrPravila.odtisUstreza(videni, koda.odtis) -> sporocilo(b("drugLink"))
                    odgovor.optString("device_id").isBlank() -> sporocilo(napaka(odgovor))
                    else -> vprasaj(odgovor.optString("name").ifBlank { odgovor.optString("device_id") })
                }
            }
        }.start()
    }

    /**
     * Ta naprava se pridruzi srediscu, ki je pokazalo kodo (televizor). Povezavo safeer://link/qr lahko odpre tudi
     * spletna stran ali druga aplikacija, ne samo skeniranje (pregled 28. 10. 2026), zato vedno vprasamo - z naslovom
     * in odtisom sredisca - in posebej opozorimo, ce bi naprava zapustila Safeer Link, ki mu ze zaupa. Naslov je
     * samo zasebni (QrPravila.zasebniNaslovSredisca); odtis potrdila iz kode potrdi, da je to pravo sredisce.
     */
    private fun pridruzi(p: Pridruzitev) {
        val imaZeton = !HubPairing.token(this).isNullOrBlank()
        val pripeti = HubTls.pripetiOdtis(this)
        if (imaZeton && pripeti.equals(p.odtis, ignoreCase = true)) {
            sporocilo(b("zePovezana")); return
        }
        val besedilo = b("vprasajPridruzi").replace("{naslov}", p.naslov).replace("{odtis}", QrPravila.kratekOdtis(p.odtis)) +
            (if (QrPravila.preselitev(imaZeton, pripeti, p.odtis)) "\n\n" + b("preselitev") else "")
        varnoVprasanje(AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(b("naslovPridruzi"))
            .setMessage(besedilo)
            .setNegativeButton(b("ne")) { _, _ -> finish() }
            .setOnCancelListener { finish() }, b("pridruzi")) { povezi(p) }
    }

    private fun povezi(p: Pridruzitev) {
        val cakam = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(b("naslovPridruzi")).setMessage(b("povezujem")).setCancelable(false).show()
        HubPairing.pridruziSQr(this, p.naslov, p.odtis, p.id, p.skrivnost, si.safeer.tv.cast.HubKrmilnik.lastniId(),
            applicationInfo.loadLabel(packageManager).toString() + " (" + android.os.Build.MODEL + ")") { uspelo, razlog ->
            try { cakam.dismiss() } catch (_: Throwable) { }
            if (isFinishing) return@pridruziSQr
            if (uspelo) {
                if (si.safeer.tv.BuildConfig.FLAVOR != "brskalnik") si.safeer.tv.os.LinkUpravitelj.poSeznanitvi(this)
                try { si.safeer.tv.cast.CastReceiverService.start(this) } catch (_: Throwable) { }
                sporocilo(b("pridruzena"), b("naslovPridruzi"))
            } else sporocilo(when (razlog) {
                "qr_ne_obstaja", "prevec_poskusov" -> b("poteklaTv")
                "prevec_naprav" -> b("prevecNaprav")
                "id_zaseden" -> b("idZaseden")
                else -> b("niHuba")
            }, b("naslovPridruzi"))
        }
    }

    /** Dejavnost je v ospredju (med onResume in onPause). */
    private var spredaj = false

    override fun onResume() {
        super.onResume()
        spredaj = true
    }

    override fun onPause() {
        spredaj = false
        super.onPause()
    }

    /**
     * Vprasanje z gumbom za potrditev, ki velja samo, ko je Safeer spredaj in vprasanje vidno (QrPravila.potrditevVelja,
     * pregled 4. 11. 2026): povezavo lahko odpre katerakoli stran. Dotik skozi prekrivno okno (filterTouchesWhenObscured)
     * in dotik takoj po prikazu ne stejeta; vprasanje ostane odprto, dokler uporabnik ne potrdi ali zavrne.
     */
    private fun varnoVprasanje(gradnik: AlertDialog.Builder, potrdi: String, obPotrditvi: () -> Unit) {
        val okno = gradnik.setPositiveButton(potrdi, null).show()
        val prikazano = android.os.SystemClock.uptimeMillis()
        val gumb = okno.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        gumb.filterTouchesWhenObscured = true
        gumb.setOnClickListener {
            val fokus = okno.window?.decorView?.hasWindowFocus() == true
            if (QrPravila.potrditevVelja(spredaj, fokus, android.os.SystemClock.uptimeMillis() - prikazano)) {
                okno.dismiss()
                obPotrditvi()
            }
        }
    }

    private fun vprasaj(ime: String) {
        varnoVprasanje(AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(b("naslov"))
            // Tedenski pregled 4. 11. 2026 (S11): safeer://link/qr lahko odpre tudi spletna stran (BROWSABLE) - opozorilo.
            .setMessage(b("vprasanje").replace("{ime}", ime) + "\n\n" + opozoriloKoda() + "\n\n" +
                b("kodaOd").replace("{naslov}", qr?.naslov.orEmpty().ifEmpty { "-" }).replace("{odtis}", QrPravila.kratekOdtis(qr?.odtis.orEmpty())))
            .setNegativeButton(b("ne")) { _, _ -> finish() }
            .setOnCancelListener { finish() }, b("dovoli")) { dovoli(ime) }
    }

    private fun dovoli(ime: String) {
        val koda = qr ?: return finish()
        Thread {
            val (odgovor, videni) = klic("/cast/pair/qr/approve", koda)
            glavna.post {
                if (isFinishing) return@post
                when {
                    odgovor == null -> sporocilo(b("niHuba"))
                    !QrPravila.odtisUstreza(videni, koda.odtis) -> sporocilo(b("drugLink"))
                    odgovor.optBoolean("approved") -> sporocilo(b("uspeh").replace("{ime}", ime))
                    else -> sporocilo(napaka(odgovor))
                }
            }
        }.start()
    }

    private fun napaka(o: JSONObject): String = when (o.optString("code")) {
        "prevec_poskusov", "qr_ne_obstaja" -> b("potekla")
        "prevec_naprav" -> b("prevecNaprav")
        "id_zaseden" -> b("idZaseden")
        "naprava_ni_seznanjena" -> b("niPovezana")
        "hub_brez_podpisa" -> b("posodobiHub")
        "drugLink" -> b("drugLink")
        else -> o.optString("detail").ifBlank { b("niHuba") }
    }

    private fun sporocilo(besedilo: String, naslov: String = b("naslov")) {
        if (isFinishing) return
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(naslov)
            .setMessage(besedilo)
            .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun naslovHuba(): String =
        getSharedPreferences(HubPairing.PREFS_NAME, Context.MODE_PRIVATE).getString("hub_url", "") ?: ""

    /**
     * POST neposredno na Hub, ki je kodo izdal (naslov iz same kode), sicer na shranjeni hub_url - peer-to-peer. Odtis, ki mu
     * zaupamo za TO povezavo, je tisti iz kode (uporabnik jo je fizicno videl/skeniral); kljuc iz
     * kroga (ce gre za izvoljeni hub) dodamo se vedno, ce je na voljo.
     * Vrne (odgovor ali null ob napaki povezave, odtis potrdila, ki smo ga videli).
     */
    private fun kljucKroga(): String? = try {
        HubKrmilnik.kljucIzvoljenega(this)
    } catch (_: Throwable) { null }

    private fun smeZeton(koda: Prijava): Boolean =
        QrPravila.smePoslatiZeton(koda.odtis, HubTls.pripetiOdtis(this), !kljucKroga().isNullOrBlank())

    private fun krogKljuci(): Set<String> = try {
        KrogNaprave.krog(this).clani().mapNotNullTo(HashSet()) { it.kljuc.ifBlank { null } }
    } catch (_: Throwable) { emptySet() }

    private fun smeClan(koda: Prijava): Boolean = QrPravila.zasebniNaslovSredisca(koda.naslov) && krogKljuci().size > 1

    /** Najprej z zetonom (kadar ga sme dobiti ta Hub); ce tam ne gre, s podpisom clana kroga. */
    private fun klic(pot: String, koda: Prijava): Pair<JSONObject?, String?> {
        val zZetonom = klicZZetonom(pot, koda)
        val odgovor = zZetonom.first
        if (!smeClan(koda) || odgovor != null && odgovor.optString("code") != "naprava_ni_seznanjena") return zZetonom
        return klicSPodpisom(pot, koda)
    }

    /**
     * Clan kroga brez zetona tega Huba (Link Mesh): naslov SAMO iz kode, potrdilo = odtis iz kode IN kljuc clana kroga,
     * zeton se ne poslje; Hub dobi podpis svojega izziva, vezan na svoj odtis, pot in kodo.
     */
    private fun klicSPodpisom(pot: String, koda: Prijava): Pair<JSONObject?, String?> {
        val kljuci = krogKljuci()
        val (tovarna, zaupnik) = HubTls.odjemalec(koda.odtis, null, kljuci)
        return try {
        fun poslji(kam: String, telo: JSONObject): Pair<Int, JSONObject> {
            val p = URL("https://${koda.naslov}$kam").openConnection() as HttpsURLConnection
            try {
                p.instanceFollowRedirects = false
                p.sslSocketFactory = tovarna
                p.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
                p.requestMethod = "POST"
                p.connectTimeout = 3000
                p.readTimeout = 8000
                p.setRequestProperty("Content-Type", "application/json")
                p.doOutput = true
                p.outputStream.use { it.write(telo.toString().toByteArray(Charsets.UTF_8)) }
                val status = p.responseCode
                val vsebina = (if (status >= 400) p.errorStream else p.inputStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                return status to (try { JSONObject(vsebina) } catch (_: Exception) { JSONObject() })
            } finally {
                p.disconnect()
            }
        }
        val jaz = HubKrmilnik.lastniId()
        val (stanje, izziv) = poslji("/cast/auth/challenge", JSONObject().put("device_id", jaz))
        val nonce = izziv.optString("nonce")
        val videni = zaupnik.videni
        // Hub, ki nas nima v krogu, to pove; vse drugo pomeni, da podpisa (se) ne zna sprejeti.
        if (stanje != 200 || nonce.isBlank() || videni == null) JSONObject().put("code",
            when {
                izziv.optString("code") == "naprava_ni_v_krogu" -> "naprava_ni_seznanjena"
                stanje == 429 || stanje == 403 -> izziv.optString("code")   // pokaze besedilo Huba
                else -> "hub_brez_podpisa"
            }).put("detail", izziv.optString("detail")) to videni
        else {
            val podpis = HubTls.podpisi(HubUsmerjevalnik.podatkiQr(videni, nonce, jaz, pot.substringAfterLast('/'), koda.id))
            val (_, odgovor) = poslji(pot, JSONObject().put("qr_id", koda.id).put("secret", koda.skrivnost)
                .put("device_id", jaz).put("nonce", nonce).put("signature", podpis))
            // Starejsi Hub podpisa ne pozna in zahteva zeton.
            if (odgovor.optString("code") == "naprava_ni_seznanjena") odgovor.put("code", "hub_brez_podpisa")
            odgovor to videni
        }
    } catch (e: Exception) {
        Log.w(TAG, "Hub se ni odzval: ${e.message}")
        // Rokovanje je zavrnilo potrdilo, ki ni potrdilo clana: to ni »Hub se ne oglasi«, temvec tuj Link.
        val tuj = zaupnik.videniKljuc?.let { it !in kljuci } == true
        (if (tuj) JSONObject().put("code", "drugLink") else null) to zaupnik.videni
        }
    }

    private fun klicZZetonom(pot: String, koda: Prijava): Pair<JSONObject?, String?> {
        var videni: String? = null
        return try {
            // Kljuc preberemo enkrat: ista vrednost odloci, ali zeton sme ven, in pripne potrdilo (druga nit ga lahko pobrise).
            val kljuc = kljucKroga()
            // Druga ograja: brez zaupanja Hubu klic sploh ne gre ven (tudi ce bi ga kdo poklical mimo onCreate).
            if (!QrPravila.smePoslatiZeton(koda.odtis, HubTls.pripetiOdtis(this), !kljuc.isNullOrBlank())) return null to null
            val (tovarna, zaupnik) = HubTls.odjemalec(koda.odtis, kljuc)
            // Prvi naslov, s katerim uspe povezava IN rokovanje TLS; po oddani zahtevi ne poskusamo drugje.
            val povezava = QrPravila.osnovePrijave(koda.naslov, HubPairing.httpBase(naslovHuba())).firstNotNullOfOrNull { osnova ->
                try {
                    (URL(osnova + pot).openConnection() as HttpsURLConnection).apply {
                        // Preusmeritev bi zeton v glavi odnesla drugam (kot HubTls.zavaruj).
                        instanceFollowRedirects = false
                        sslSocketFactory = tovarna
                        hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
                        requestMethod = "POST"
                        connectTimeout = 3000
                        readTimeout = 8000
                        setRequestProperty("x-safeer-token", HubPairing.token(this@QrPrijavaActivity).orEmpty())
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                        connect()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Na tem naslovu ni Huba: ${e.message}")
                    null
                }
            } ?: return null to null
            try {
                val telo = JSONObject().put("qr_id", koda.id).put("secret", koda.skrivnost).toString()
                povezava.outputStream.use { it.write(telo.toByteArray(Charsets.UTF_8)) }
                val status = povezava.responseCode
                videni = zaupnik.videni
                val tok = if (status >= 400) povezava.errorStream else povezava.inputStream
                val vsebina = tok?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                (try { JSONObject(vsebina) } catch (_: Exception) { JSONObject() }) to videni
            } finally {
                povezava.disconnect()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Hub se ni odzval: ${e.message}")
            null to videni
        }
    }

    /**
     * Tedenski pregled 4. 11. 2026 (S11): povezavo safeer://link/qr lahko sprozi spletna stran ali druga aplikacija, ne samo
     * kamera. Opozorilo v vseh jezikih vmesnika (sl, en, de, es, fr, it). Lastnega skenerja kod ta aplikacija nima (koda se
     * skenira s kamero naprave), zato ga ne ponudimo.
     */
    private fun opozoriloKoda(): String = OPOZORILO_KODA[try { resources.configuration.locales[0].language } catch (_: Throwable) { "en" }]
        ?.replace("{ne}", b("ne")) ?: OPOZORILO_KODA.getValue("en").replace("{ne}", b("ne"))

    private val OPOZORILO_KODA = mapOf(
        "sl" to "⚠️ Nadaljuj samo, če si to kodo pravkar poskeniral s svojo kamero. Če se je to okno odprlo samo od sebe (na spletni strani ali v drugi aplikaciji), izberi »{ne}«.",
        "en" to "⚠️ Only continue if you just scanned this code with your own camera. If this window opened by itself (on a web page or in another app), choose “{ne}”.",
        "de" to "⚠️ Fahre nur fort, wenn du diesen Code gerade mit deiner eigenen Kamera gescannt hast. Wenn sich dieses Fenster von selbst geöffnet hat (auf einer Webseite oder in einer anderen App), wähle „{ne}“.",
        "es" to "⚠️ Continúa solo si acabas de escanear este código con tu propia cámara. Si esta ventana se abrió sola (en una página web o en otra aplicación), elige «{ne}».",
        "fr" to "⚠️ Continue uniquement si tu viens de scanner ce code avec ta propre caméra. Si cette fenêtre s’est ouverte toute seule (sur une page web ou dans une autre application), choisis « {ne} ».",
        "it" to "⚠️ Continua solo se hai appena scansionato questo codice con la tua fotocamera. Se questa finestra si è aperta da sola (su una pagina web o in un’altra app), scegli «{ne}».",
    )

    /** Besedila v jeziku naprave (slovenscina ali anglescina). */
    private fun b(kljuc: String): String {
        val sl = try { resources.configuration.locales[0].language == "sl" } catch (_: Throwable) { false }
        return when (kljuc) {
            "naslov" -> if (sl) "Prijava v Safeer OS" else "Sign in to Safeer OS"
            "vprasanje" -> if (sl) "Dovoliš računalniku »{ime}« dostop do tvojih naprav v Safeer Linku?"
                else "Allow the computer “{ime}” to access your devices in Safeer Link?"
            "dovoli" -> if (sl) "Dovoli" else "Allow"
            "ne" -> if (sl) "Ne" else "No"
            "uspeh" -> if (sl) "Računalnik »{ime}« je prijavljen." else "The computer “{ime}” is signed in."
            "posodobiHub" -> if (sl) "Naprava s kodo te ni sprejela. Na njej posodobi Safeer in poskeniraj kodo znova."
                else "The device showing the code did not accept you. Update Safeer on it and scan the code again."
            "kodaOd" -> if (sl) "Koda naprave: {naslov}\nOdtis: {odtis}" else "Code from: {naslov}\nFingerprint: {odtis}"
            "naslovPridruzi" -> if (sl) "Safeer Link" else "Safeer Link"
            "vprasajPridruzi" -> (if (sl) "Povežem to napravo s Safeer Linkom na {naslov}?\nOdtis: {odtis}"
                else "Connect this device to the Safeer Link at {naslov}?\nFingerprint: {odtis}") + "\n\n" + opozoriloKoda()
            "preselitev" -> if (sl) "Pozor: ta naprava je že v drugem Safeer Linku. Če nadaljuješ, ga zapusti."
                else "Warning: this device is already in another Safeer Link. Continuing will leave it."
            "pridruzi" -> if (sl) "Poveži" else "Connect"
            "povezujem" -> if (sl) "Povezujem …" else "Connecting …"
            "pridruzena" -> if (sl) "Povezano. Ta naprava je zdaj v tvojem Safeer Linku." else "Connected. This device is now in your Safeer Link."
            "idZaseden" -> if (sl) "S to kodo naprave ni mogoče povezati. Uporabi kodo z zaslona središča ali naprave s polnim dostopom."
                else "This code cannot connect the device. Use the code from the hub screen or from a device with full access."
            "zePovezana" -> if (sl) "Ta naprava je že povezana s tem Safeer Linkom." else "This device is already connected to this Safeer Link."
            "neveljavna" -> if (sl) "Ta koda ni koda za prijavo v Safeer." else "This is not a Safeer sign-in code."
            "niPovezana" -> if (sl) "Ta naprava še ni v Safeer Linku. Najprej jo poveži, nato poskeniraj kodo znova."
                else "This device is not in Safeer Link yet. Connect it first, then scan the code again."
            "niHuba" -> if (sl) "Safeer Link se ne oglasi. Preveri, da sta napravi v istem domačem omrežju."
                else "Safeer Link is not answering. Check that both devices are on the same home network."
            "drugLink" -> if (sl) "Ta koda ni za tvoj Safeer Link. Prijave nisem dovolil."
                else "This code is not for your Safeer Link. Sign-in was not allowed."
            "potekla" -> if (sl) "Koda je potekla. Na računalniku se je pokazala nova – poskeniraj jo."
                else "The code has expired. The computer is showing a new one – scan that."
            "poteklaTv" -> if (sl) "Koda je potekla. Naprava je že pokazala novo – poskeniraj jo."
                else "The code has expired. The device is already showing a new one – scan that."
            "prevecNaprav" -> if (sl) "V Safeer Linku je že preveč naprav. Odstrani katero, ki je ne uporabljaš."
                else "Safeer Link already has too many devices. Remove one you no longer use."
            else -> kljuc
        }
    }
}
