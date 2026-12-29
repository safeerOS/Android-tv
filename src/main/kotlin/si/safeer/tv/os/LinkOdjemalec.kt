package si.safeer.tv.os

import si.safeer.tv.R

import android.content.Context
import si.safeer.tv.cast.HubKrmilnik
import si.safeer.tv.cast.HubTls
import si.safeer.tv.cast.KrogNaprave
import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Odjemalec Safeer Linka za Safeer OS: povezava s srediscem (TLS s pripetim odtisom, enkratna
 * vstopnica, WebSocket), prijava naprave in seznam naprav. Isti protokol kot telefon in racunalnik.
 */
class LinkOdjemalec(private val context: Context) {

    data class Naprava(val id: String, val ime: String, val vloga: String, val zmoznosti: List<String>, val naslov: String,
                       /** "tv", "tablet", "phone", "linux" ... - kot se naprava predstavi hubu; prazno pri starih. */
                       val platforma: String = "",
                       /** Fizicna naprava (id iz kljuca, polje `device`): sorodniki z istim kljucem imajo isto; prazno brez kljuca. */
                       val naprava: String = "",
                       /** Naprava je na napravi sredisca (polje `here`; starejsa sredisca ga ne posljejo). */
                       val tukaj: Boolean = false)

    companion object {
        private const val TAG = "SafeerOsLink"

        /**
         * Druge naprave za prikaz uporabniku. Sorodniki z istim kljucem (brskalnik in Safeer Control na istem
         * racunalniku, Safeer OS in zaslon iste tablice) so ena naprava: ostane tisti z vec zmoznostmi, da dejanja
         * (datoteke, zaslon) gredo pravemu. Lastna naprava izpade v celoti, tudi njeni sorodniki.
         */
        fun drugeZaPrikaz(naprave: List<Naprava>, jaz: String): List<Naprava> {
            val moja = naprave.firstOrNull { it.id == jaz }?.naprava.orEmpty()
            val izhod = LinkedHashMap<String, Naprava>()
            for (n in naprave) {
                if (n.id == jaz || (moja.isNotBlank() && n.naprava == moja)) continue
                // Brskalnik in Safeer OS na istem telefonu imata vsak svoj kljuc: isti model, vrsta IN naslov je ena naprava.
                // Brez naslova ne zdruzujemo - dva enaka telefona morata ostati dosegljiva vsak zase.
                val kljuc = if (n.naslov.isNotBlank()) n.naslov + "|" + NapraveKrogaPravila.kljucNaprave(n.ime, n.platforma)
                    else n.naprava.ifBlank { "id:" + n.id }
                val prej = izhod[kljuc]
                if (prej == null || n.zmoznosti.size > prej.zmoznosti.size) izhod[kljuc] = n
            }
            return izhod.values.toList()
        }
    }

    interface Poslusalec {
        fun naStanje(povezan: Boolean, sporocilo: String)
        fun naNaprave(naprave: List<Naprava>)
        fun naNaslov(url: String, naslov: String, od: String)
        fun naBesedilo(besedilo: String, od: String)
        /** Sredisce te naprave ne pozna vec: zeton je treba dobiti znova. */
        fun naZavrnitev()
        /** Sredisca ni vec (vec zaporednih neuspehov): morda se je lastni hub umaknil izvoljenemu - poverilnice znova. */
        fun naIzgubo() {}
    }

    var poslusalec: Poslusalec? = null
    @Volatile var povezan = false
        private set
    var imeSredisca: String = ""
        private set
    /** Zadnji seznam naprav s sredisca (za zaslone, ki se odprejo, ko je povezava ze vzpostavljena). */
    @Volatile var naprave: List<Naprava> = emptyList()
    /** Sredisce tece na tej napravi (loopback ali nas naslov): njegov brskalnik se hubu javi s 127.0.0.1. */
    @Volatile var srediceJeTu: Boolean = false
        private set

    /**
     * Naslov naprave za NEPOSREDNO povezavo (slika zaslona racunalnika); prazno, ce neposredne poti ni.
     * Surovi [Naprava.naslov] je lahko 127.0.0.1 - naslov naprave pri NJENEM srediscu, ne pri nas
     * (gl. [si.safeer.tv.cast.HubNaslovi.zaOdjemalca]).
     */
    fun naslovZaPovezavo(n: Naprava): String =
        si.safeer.tv.cast.HubNaslovi.zaOdjemalca(n.naslov, poverilnice?.hubUrl.orEmpty(), srediceJeTu, prekReleja)

    /** Povabilo sredisca za QR kodo in 6-mestno kodo (pair.invite.ok): kar naprava potrebuje za prikaz. */
    data class Povabilo(val qrId: String, val skrivnost: String, val odtis: String, val naslov: String, val veljaMs: Long, val pin: String = "")

    @Volatile private var naPovabilo: ((Povabilo?) -> Unit)? = null

    /**
     * Prosi sredisce za QR kodo, s katero se nova naprava pridruzi Linku. Tako lahko kodo pokaze
     * KATERAKOLI naprava v Linku, ne samo tista, na kateri tece sredisce. [naprej] dobi null, ce ne gre.
     */
    fun zahtevajPovabilo(preklici: String, naprej: (Povabilo?) -> Unit) {
        val w = ws
        if (!povezan || w == null) { glavna.post { naprej(null) }; return }
        glavna.removeCallbacks(potekPovabila)   // casovnik prejsnjega klica ne sme odgovoriti na ta klic (pregled D1, najdba 7)
        naPovabilo = naprej
        val poslano = try {
            w.send(JSONObject().put("id", UUID.randomUUID().toString()).put("type", "pair.invite")
                .put("payload", JSONObject().put("preklici", preklici)).toString())
        } catch (_: Throwable) { false }
        if (!poslano) { naPovabilo = null; glavna.post { naprej(null) }; return }
        glavna.postDelayed(potekPovabila, 8_000)
    }

    private val potekPovabila = Runnable { naPovabilo?.let { naPovabilo = null; it(null) } }

    /** Koda, ki jo je pokazala ta naprava, ni vec potrebna. */
    fun prekliciPovabilo(qrId: String) {
        if (qrId.isBlank()) return
        try {
            ws?.send(JSONObject().put("id", UUID.randomUUID().toString()).put("type", "pair.invite.cancel")
                .put("payload", JSONObject().put("qr_id", qrId)).toString())
        } catch (_: Throwable) { }
    }

    /** Odgovor na ukaz daljinca: `izid` je payload sporocila control.result (ok, message, data) ali null ob napaki/poteku. */
    fun interface Odgovor { fun na(izid: JSONObject?, napaka: String) }

    private class CakajociUkaz(val odgovor: Odgovor, val potek: Runnable)
    private val cakajoci = ConcurrentHashMap<String, CakajociUkaz>()
    /** Safeer Chat: potrditve sredisca (chat.ack) po id-ju poslanega sporocila. */
    private val klepetOdgovori = ConcurrentHashMap<String, java.util.concurrent.ArrayBlockingQueue<String>>()

    private val glavna = Handler(Looper.getMainLooper())
    private var poverilnice: Sorodnik.Poverilnice? = null
    private var odjemalec: OkHttpClient? = null
    @Volatile private var ws: WebSocket? = null
    // Pisejo jih glavna nit in niti OkHttp (pregled D1, najdba 6).
    @Volatile private var tece = false
    private val poskusov = java.util.concurrent.atomic.AtomicInteger(0)
    /** Global Link: domaci hub ni v tem omrezju, povezava gre prek link.safeer.si (LAN ostane prvi). */
    @Volatile private var prekReleja = false
    private fun naslovHuba(p: Sorodnik.Poverilnice): String =
        si.safeer.tv.link.GlobalLink.naslov(context, p.hubUrl, p.hubId, prekReleja)
    private val idNaprave: String by lazy { Identiteta.id(context) }
    /** Zascita ukazov od naprave do naprave za povezavo Safeer OS (svoja oznaka v Linku, isti kljuc kot sprejemnik). */
    private val zascita: si.safeer.tv.cast.ZascitaLinka by lazy {
        si.safeer.tv.cast.ZascitaLinka(context, { idNaprave }, { besedilo ->
            val w = ws
            w != null && povezan && try { w.send(besedilo) } catch (_: Throwable) { false }
        }) { notranje -> obdelajSporocilo(notranje) }
    }
    /** Sejni zeton s prijave s podpisom: z njim gredo zahteve HTTP (preimenovanje), ko zetona seznanitve ni. */
    @Volatile private var sejniZeton = ""

    fun zazeni(p: Sorodnik.Poverilnice) {
        poverilnice = p
        tece = true
        poskusov.set(0)
        // Nova generacija: ponovni poskusi prejsnje povezave (ze nacrtovani na glavni niti) ne veljajo vec,
        // sicer bi ob vsakem novem zagonu tekla se ena zanka poskusov vzporedno s staro.
        generacija++
        izgubaJavljena = false
        // Stara povezava mora pasti: dve hkratni povezavi iste naprave si pri srediscu izmenjujeta mesto
        // (vsaka nova zamenja prejsnjo), zato je povezava padala na ~20 s.
        ws?.let { stara -> ws = null; try { stara.cancel() } catch (_: Throwable) { } }
        odjemalec = zgradi(p)
        povezi()
    }

    fun ustavi() {
        tece = false
        try { ws?.close(1000, "konec") } catch (_: Throwable) { }
        ws = null
        povezan = false
    }

    private fun zgradi(p: Sorodnik.Poverilnice): OkHttpClient {
        // Izvoljeni hub (drug clan kroga, brez zetona): potrdilo mora poleg odtisa iz oglasa nositi
        // njegov kljuc iz kroga zaupanja - oglas mDNS sam po sebi ne dobi nobenega zaupanja.
        val kljucKroga = if (p.zeton.isBlank() && p.hubId.isNotBlank()) KrogNaprave.kljucHuba(context, p.hubId) else null
        val (tovarna, zaupnik) = if (kljucKroga != null) HubTls.odjemalec(p.odtis, kljucKroga) else Pin.tovarna(p.odtis)
        return OkHttpClient.Builder()
            .sslSocketFactory(tovarna, zaupnik)
            .hostnameVerifier(Pin.brezImena)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }

    private fun osnovaHttp(wsUrl: String): String =
        wsUrl.replace(Regex("^wss"), "https").substringBefore("/cast/ws").trimEnd('/')

    /**
     * Sredisce je odgovorilo ni_virov (cast.ack ali HTTP 503): obvestilo z imenom naprave, ki nima virov - najvec enkrat na
     * 10 min za isto napravo (HubStoritev.preveriZavrnitevVirov). Ponovna povezava ostane samodejna (ponovno()).
     */
    private fun javiBrezVirov(odgovor: String?) {
        si.safeer.tv.cast.ViriNaprave.zavrnitevIzOdgovora(odgovor) ?: return
        val p = poverilnice
        val gostitelj = try { java.net.URI(p?.hubUrl.orEmpty()).host.orEmpty().trim('[', ']') } catch (_: Throwable) { "" }
        val lastna = try {
            val n = java.net.InetAddress.getByName(gostitelj)
            gostitelj.isNotEmpty() && (n.isLoopbackAddress || java.net.NetworkInterface.getByInetAddress(n) != null)
        } catch (_: Throwable) { false }
        val ime = p?.let { try { KrogNaprave.krog(context).clanZaId(it.hubId)?.ime } catch (_: Throwable) { null } }
            ?.takeIf { it.isNotBlank() } ?: gostitelj
        si.safeer.tv.cast.HubStoritev.preveriZavrnitevVirov(context, odgovor, ime, lastna)
    }

    /** En klic HTTP na sredisce; [naprej] dobi kodo in telo (ali -1 in razlog ob napaki omrezja). */
    private fun klic(pot: String, telo: JSONObject?, zeton: String?, naprej: (Int, String) -> Unit) {
        val p = poverilnice ?: return
        val k = odjemalec ?: return
        val oznaka = KrogNaprave.oznakaOdjave(context)
        val z = Request.Builder().url(osnovaHttp(naslovHuba(p)) + pot)
        if (zeton != null) z.addHeader("X-Safeer-Token", zeton)
        z.post((telo?.toString() ?: "").toRequestBody("application/json".toMediaTypeOrNull()))
        k.newCall(z.build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: java.io.IOException) { naprej(-1, e.message.orEmpty()) }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val odgovor = it.body?.string().orEmpty()
                    // Sredisce nima virov za to napravo (ni_virov): uporabnik izve, katera naprava; poskus se ponovi sam.
                    if (it.code == 503) javiBrezVirov(odgovor)
                    if (KrogNaprave.oznakaOdjave(context) == oznaka) naprej(it.code, odgovor)      // pozen odgovor po odjavi ne velja
                }
            }
        })
    }

    /**
     * Prijava na sredisce. Naprava, ki je ze v krogu zaupanja, se prijavi s podpisom (izziv ->
     * podpis -> vstopnica); ce sredisce tega ne zna ali naprave ne pozna, gre po starem z zetonom.
     * Naprava, ki pride z zetonom in se ni v krogu, v isti seji vpise svoj kljuc (prehod brez kode).
     */
    private fun povezi() {
        val p = poverilnice ?: return
        if (!tece) return
        oznakaOdjave = KrogNaprave.oznakaOdjave(context)       // pred podpisom: po poznejsi odjavi krog s te povezave ne velja
        // S podpisom tudi, ce je nas kljuc v krogu pod starim id-jem: hub nov id sam vpise kot alias.
        if (KrogNaprave.lahkoSPodpisom(context, idNaprave)) poveziSPodpisom(p) else poveziZZetonom(p)
    }

    private fun poveziSPodpisom(p: Sorodnik.Poverilnice) {
        klic("/cast/auth/challenge", JSONObject().put("device_id", idNaprave), null) { koda, telo ->
            val nonce = try { JSONObject(telo).optString("nonce") } catch (_: Throwable) { "" }
            if (koda != 200 || nonce.isBlank()) {
                // Staro sredisce (404/405) ali sredisce, ki nas nima v krogu (401): zeton se vedno velja.
                Log.i(TAG, "Prijava s podpisom ni mogoca ($koda); z zetonom.")
                poveziZZetonom(p); return@klic
            }
            val podpis = try { KrogNaprave.podpisPrijave(idNaprave, p.odtis, nonce) } catch (e: Throwable) {
                Log.w(TAG, "Podpisa ni bilo mogoce narediti: ${e.message}"); poveziZZetonom(p); return@klic
            }
            val zahteva = JSONObject().put("device_id", idNaprave).put("nonce", nonce).put("signature", podpis)
                .put("name", imeVKrogu()).put("platform", HubKrmilnik.platforma(context))
            klic("/cast/auth/ticket", zahteva, null) { koda2, telo2 ->
                val j = try { JSONObject(telo2) } catch (_: Throwable) { JSONObject() }
                val vstopnica = j.optString("ticket")
                if (koda2 != 200 || vstopnica.isBlank()) { poveziZZetonom(p); return@klic }
                j.optJSONObject("ring")?.let { KrogNaprave.sprejmi(context, it.toString(), oznakaOdjave) }
                sejniZeton = j.optString("session_token", "")
                Log.i(TAG, "Prijava s podpisom kljuca naprave.")
                odpriZVstopnico(p, vstopnica)
            }
        }
    }

    private fun poveziZZetonom(p: Sorodnik.Poverilnice) {
        klic("/cast/ticket", null, p.zeton) { koda, telo ->
            if (koda == 401 || koda == 403) {
                Log.w(TAG, "Sredisce zetona ne sprejme ($koda).")
                tece = false
                glavna.post { poslusalec?.naZavrnitev() }
                return@klic
            }
            val vstopnica = try { JSONObject(telo).optString("ticket") } catch (_: Throwable) { "" }
            if (koda != 200 || vstopnica.isBlank()) {
                if (koda < 0) Log.w(TAG, "Vstopnice ni: $telo")
                javiStanje(false, "")
                ponovno()
                return@klic
            }
            // Prehod: zeton velja, kljuca pa v krogu se ni - vpisemo ga, da naslednjic pridemo s podpisom.
            if (!KrogNaprave.jeVpisana(context, idNaprave) && p.zeton != vpisZavrnjen) vpisiVKrog(p)
            odpriZVstopnico(p, vstopnica)
        }
    }

    /** Zeton, s katerim je sredisce vpis dokoncno zavrnilo (409): z istim ga ob vsaki povezavi ne ponavljamo. */
    @Volatile
    private var vpisZavrnjen: String? = null

    private fun vpisiVKrog(p: Sorodnik.Poverilnice) {
        val kljuc = try { HubTls.javniKljucB64() } catch (e: Throwable) {
            Log.w(TAG, "Kljuca naprave ni: ${e.message}"); return
        }
        val telo = JSONObject().put("pubkey", kljuc).put("proof", si.safeer.tv.cast.HubPairing.dokazKljuca(p.odtis, p.zeton, idNaprave)).put("name", imeVKrogu()).put("platform", HubKrmilnik.platforma(context))
        klic("/cast/trust/enroll", telo, p.zeton) { koda, odgovor ->
            if (koda == 409) vpisZavrnjen = p.zeton
            if (koda != 200) { Log.i(TAG, "Sredisce kroga zaupanja ne pozna ($koda)."); return@klic }
            val ring = try { JSONObject(odgovor).optJSONObject("ring") } catch (_: Throwable) { null }
            if (KrogNaprave.sprejmi(context, ring?.toString(), oznakaOdjave)) Log.i(TAG, "Kljuc naprave vpisan v krog zaupanja.")
        }
    }

    /** Ime, kot ga vidijo druge naprave v krogu: tablica je tablica, ne TV. */
    private fun imeVKrogu(): String =
        (try { context.getString(si.safeer.tv.R.string.os_ime_vrste) } catch (_: Throwable) { "Safeer OS" }) +
            " (" + android.os.Build.MODEL + ")"

    private fun odpriZVstopnico(p: Sorodnik.Poverilnice, vstopnica: String) {
        val locilo = if (p.hubUrl.contains("?")) "&" else "?"
        srediceJeTu = try {
            val gostitelj = java.net.URI(p.hubUrl).host.orEmpty().trim('[', ']')
            val naslov = java.net.InetAddress.getByName(gostitelj)
            naslov.isLoopbackAddress || java.net.NetworkInterface.getByInetAddress(naslov) != null
        } catch (_: Throwable) { false }
        odpri("${naslovHuba(p)}${locilo}ticket=$vstopnica")
    }

    /** Seznam naprav iz posnetka in sprememb (cast/SeznamSprememb); nov ob vsaki povezavi - prvo je vedno posnetek. */
    @Volatile private var seznamNaprav = si.safeer.tv.cast.SeznamSprememb.Prejemnik()

    private fun odpri(naslov: String) {
        val k = odjemalec ?: return
        // Ena povezava hkrati: prejsnja (npr. iz vzporednega poskusa) se zapre, preden odpremo novo.
        ws?.let { stara -> ws = null; try { stara.cancel() } catch (_: Throwable) { } }
        ws = k.newWebSocket(Request.Builder().url(naslov).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (webSocket !== ws) { webSocket.cancel(); return }
                poskusov.set(0)
                povezan = true
                seznamNaprav = si.safeer.tv.cast.SeznamSprememb.Prejemnik()
                val u = webSocket.request().url
                if (prekReleja && !si.safeer.tv.link.GlobalLink.jeRele(u.host, u.port)) prekReleja = false
                // Tudi branje datotek z drugih naprav gre odslej po poti, po kateri tece ta povezava.
                si.safeer.tv.link.GlobalLink.zdoma = si.safeer.tv.link.GlobalLink.jeRele(u.host, u.port)
                glavna.removeCallbacks(nazajVLan)   // brez kopicenja casovnikov ob vsaki ponovni povezavi (D1, najdba 10)
                if (prekReleja) glavna.postDelayed(nazajVLan, 300_000L)
                val prijava = JSONObject()
                    .put("id", UUID.randomUUID().toString())
                    .put("type", "cast.register")
                    .put("payload", si.safeer.tv.cast.HubKrmilnik.poljaV1(context, "os", JSONObject()
                        .put("device_id", idNaprave)
                        .put("name", "Safeer OS")
                        .put("role", "sender")
                        .put("capabilities", JSONArray(listOf("url", "text", KlepetLinka.ZMOZNOST, KlepetLinka.ZMOZNOST_IZBRIS, si.safeer.tv.cast.E2e.ZMOZNOST,
                            si.safeer.tv.cast.SeznamSprememb.ZMOZNOST)))))
                webSocket.send(prijava.toString())
                ponudiKrog()             // potrditev vrnitve, narejena brez povezave
                javiStanje(true, "")
            }

            override fun onMessage(webSocket: WebSocket, text: String) { if (webSocket === ws) obdelaj(text) }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                // Zamenjana ali ustavljena povezava: njen konec ne sme sprozit novega poskusa (sicer tecejo dve).
                if (webSocket !== ws) return
                if (response?.code == 503) javiBrezVirov(try { response.body?.string() } catch (_: Throwable) { null })
                Log.w(TAG, "Povezava padla: ${t.message}")
                povezan = false
                // Ob dejanski izgubi povezave takoj izpraznimo seznam naprav: brez tega zasloni (Safeer Link,
                // Aplikacije, Datoteke) kazejo zadnji znani (zdaj zastareli) seznam, kot da je naprava se
                // vedno povezana - dokler uporabnik ne poskusi dejanja in dobi "ni_povezave".
                naprave = emptyList()
                glavna.post { poslusalec?.naNaprave(emptyList()) }
                javiStanje(false, "")
                ponovno()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket !== ws) return
                povezan = false
                naprave = emptyList()
                glavna.post { poslusalec?.naNaprave(emptyList()) }
                javiStanje(false, "")
                ponovno()
            }
        })
    }

    /**
     * Ukaz drugi napravi po Linku (control.command): sredisce ga posreduje, naprava odgovori s
     * control.result (ref_id = id ukaza). Odgovor pride na glavni niti; brez njega v `potekMs` javimo potek.
     */
    fun ukaz(cilj: String, dejanje: String, parametri: JSONObject, potekMs: Long = 10_000, odgovor: Odgovor) {
        val w = ws
        if (!povezan || w == null) { glavna.post { odgovor.na(null, "ni_povezave") }; return }
        val id = UUID.randomUUID().toString()
        val potek = Runnable { cakajoci.remove(id)?.let { it.odgovor.na(null, "potek") } }
        cakajoci[id] = CakajociUkaz(odgovor, potek)
        val sporocilo = JSONObject()
            .put("id", id)
            .put("type", "control.command")
            .put("target", cilj)
            .put("payload", JSONObject().put("action", dejanje).put("params", parametri))
        // Napravi, ki zascito zna, gre ukaz samo po preverjeni seji; odgovor velja samo iz iste seje (ZascitaLinka).
        val poslano = try { zascita.poslji(sporocilo) } catch (_: Throwable) { false }
        if (!poslano) { cakajoci.remove(id); glavna.post { odgovor.na(null, "ni_povezave") }; return }
        glavna.postDelayed(potek, potekMs)
    }

    /**
     * Safeer Chat: poslje sporocilo napravi v Linku in pocaka na potrditev sredisca. Vrne "accepted"
     * (dostavljeno), "queued" (naprava ni povezana, dobi ga ob povezavi) ali kodo napake. Ne klici na glavni niti.
     * [id] je id sporocila, pod katerim ga hrani tudi prejemnik (naloga 116: skupni id za izbris na vseh napravah).
     * [izbrisi] (naloga 116): zahteva, naj prejemnik izbrise nase sporocilo s tem skupnim id-jem (polje payload.delete).
     */
    /** Naloga 129: ali do naprave [cilj] obstaja sifrirana pot od naprave do naprave (E2e) - za skrivnosti. */
    fun znaZascito(cilj: String): Boolean = try { zascita.znaZascito(cilj) } catch (_: Throwable) { false }

    fun posljiKlepet(cilj: String, besedilo: String, cas: String, potekMs: Long = 10_000,
                     id: String = UUID.randomUUID().toString(), izbrisi: String = ""): String {
        val w = ws
        if (!povezan || w == null) return "ni_povezave"
        val vrsta = java.util.concurrent.ArrayBlockingQueue<String>(1)
        klepetOdgovori[id] = vrsta
        val tovor = JSONObject().put("text", besedilo).put("created_at", cas)
        if (izbrisi.isNotBlank()) tovor.put("delete", izbrisi)
        val sporocilo = JSONObject().put("id", id).put("type", "chat.send").put("target", cilj).put("payload", tovor)
        return try {
            if (!w.send(sporocilo.toString())) "ni_povezave"
            else vrsta.poll(potekMs, java.util.concurrent.TimeUnit.MILLISECONDS) ?: "potek"
        } finally { klepetOdgovori.remove(id) }
    }

    /**
     * Poimenuje napravo (tudi to) za vse naprave v Linku; ime hrani sredisce, prazno ime vrne prvotnega.
     * Sredisce na tej napravi preimenuje brez omrezja. [naprej] (uspeh, novo ime) pride na glavni niti.
     */
    fun preimenuj(id: String, ime: String, naprej: (Boolean, String) -> Unit) {
        val u = HubKrmilnik.usmerjevalnik
        if (u != null && srediceJeTu) {
            val uspelo = u.preimenuj(id, ime) == null
            val novo = u.imeNaprave(id)
            glavna.post { naprej(uspelo, novo) }
            return
        }
        val p = poverilnice
        val zeton = sejniZeton.ifBlank { p?.zeton.orEmpty() }
        if (p == null || zeton.isBlank()) {
            val ok = preimenujPrekoKroga(id, ime)
            glavna.post { naprej(ok, if (ok) ime.trim() else "") }
            return
        }
        klic("/cast/devices/rename", JSONObject().put("device_id", id).put("name", ime.trim()), zeton) { koda, telo ->
            Log.i(TAG, "Preimenovanje na srediscu: HTTP $koda")
            if (koda == 200) {
                val novo = try { JSONObject(telo).optString("name", "") } catch (_: Throwable) { "" }
                glavna.post { naprej(true, novo) }
            } else if (try { JSONObject(telo).optString("code") } catch (_: Throwable) { "" } in
                setOf("naprava_ni_v_krogu", "naprava_ni_povezana", "ime_ni_shranjeno")) {
                glavna.post { naprej(false, "") }      // sredisce preimenovanje zna in ga je zavrnilo: pot prek kroga bi javila lazen uspeh
            } else {
                // Hub brez HTTP preimenovanja (racunalnik): ime gre prek kroga zaupanja.
                val ok = preimenujPrekoKroga(id, ime)
                glavna.post { naprej(ok, if (ok) ime.trim() else "") }
            }
        }
    }

    /**
     * Ime zapisemo v svoj krog (vsem id-jem istega kljuca) in ga ponudimo hubu kot trust.names; hub vzame
     * samo imena clanov, ki jih ze pozna z istim kljucem, in jih razposlje vsem. Prazno ime po tej poti ne gre.
     */
    private fun preimenujPrekoKroga(id: String, ime: String): Boolean {
        if (ws == null) { Log.w(TAG, "Preimenovanje prek kroga: ni povezave s srediscem."); return false }
        val cisto = ime.trim()
        if (cisto.isEmpty()) return false
        val krog = KrogNaprave.krog(context)
        val clan = krog.clanZaId(id) ?: run { Log.w(TAG, "Preimenovanje prek kroga: $id ni v krogu (${krog.stevilo()} clanov)."); return false }
        Log.i(TAG, "Preimenovanje prek kroga: ${clan.id} in sorodniki.")
        val zdaj = si.safeer.tv.cast.KrogZaupanja.zdaj()
        krog.clani().filter { it.kljuc == clan.kljuc }.forEach { krog.preimenuj(it.id, cisto, maxOf(zdaj, it.imenovano + 0.001)) }
        return ponudiKrog()
    }

    /** Srediscu ponudi imena in potrjene vrnitve iz nasega kroga (trust.names); brez povezave jih dobi ob naslednji prijavi. */
    fun ponudiKrog(): Boolean = try {
        ws?.send(JSONObject().put("id", UUID.randomUUID().toString()).put("type", "trust.names")
            .put("payload", JSONObject(KrogNaprave.krog(context).json())).toString()) == true
    } catch (_: Throwable) { false }

    /**
     * Odstrani napravo [id] iz Safeer Linka za vse naprave (nagrobnik). Sredisce na tej napravi to stori samo, sicer
     * ga prosimo (trust.remove). [naprej] dobi "" ob uspehu, drugace oznako razloga; na glavni niti.
     */
    fun odstraniNapravo(id: String, naprej: (String) -> Unit) {
        val u = HubKrmilnik.usmerjevalnik
        if (u != null && srediceJeTu) {
            Thread {                                  // podpis in zapis ne smeta ustaviti zaslona
                val napaka = u.odstraniNaZahtevo(null, id).orEmpty()
                glavna.post { naprej(napaka) }
            }.start()
            return
        }
        val w = ws
        if (!povezan || w == null) { glavna.post { naprej("ni_povezave") }; return }
        val ref = UUID.randomUUID().toString()
        val potek = Runnable { odstranitve.remove(ref); cakajoci.remove(ref)?.let { it.odgovor.na(null, "potek") } }
        // Umik zapisemo se v krog te naprave (podpisan z njenim kljucem): sredisce, ki tu nima polnega dostopa, ga sem ne more prinesti.
        cakajoci[ref] = CakajociUkaz(Odgovor { _, napaka ->
            if (napaka.isNotEmpty()) naprej(napaka) else Thread {
                KrogNaprave.krog(context).umakniNapravo(id, Identiteta.id(context))
                glavna.post { naprej("") }
            }.start()
        }, potek)
        odstranitve[ref] = id
        val poslano = w.send(JSONObject().put("id", ref).put("type", "trust.remove").put("payload", JSONObject().put("device_id", id)).toString())
        if (!poslano) { cakajoci.remove(ref); glavna.post { naprej("ni_povezave") }; return }
        glavna.postDelayed(potek, 10_000)
    }

    /** Odprte zahteve trust.remove (za odgovor, ki ni trust.ack). */
    private val odstranitve = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun koncajUkaz(refId: String, izid: JSONObject?, napaka: String) {
        val c = cakajoci.remove(refId) ?: return
        glavna.removeCallbacks(c.potek)
        glavna.post { c.odgovor.na(izid, napaka) }
    }

    private fun ponovno() {
        if (!tece) return
        val prejsnjih = poskusov.getAndIncrement()
        val zamik = si.safeer.tv.link.GlobalLinkPravila.razprsen(minOf(30_000L, 2_000L * (1 shl minOf(prejsnjih, 4))))
        val poskusovZdaj = prejsnjih + 1
        // Izgubo sredisca javimo enkrat na povezavo (po treh neuspehih); upravitelj takrat vzame
        // poverilnice znova - ce vodijo k istemu srediscu, tu mirno poskusamo naprej.
        // Global Link: po dveh neuspehih v LAN poskusimo domaci hub prek link.safeer.si, preden javimo izgubo.
        val p = poverilnice
        if (poskusovZdaj == 2 && !prekReleja && p != null && si.safeer.tv.link.GlobalLink.vklopljen(context) &&
            si.safeer.tv.link.GlobalLink.osnovniId(p.hubId) != null) {
            // Samo ce v tem omrezju ni nobenega huba; sicer ostanemo v LAN (naIzgubo prinese novega).
            try {
                si.safeer.tv.cast.HubDiscovery.discover(context, 4000L) { naslov ->
                    if (tece && !prekReleja && naslov.isNullOrBlank()) {
                        Log.i(TAG, "Domaci hub ni v tem omrezju; poskusim prek Global Linka.")
                        prekReleja = true
                    }
                }
            } catch (e: Throwable) { Log.w(TAG, "Iskanje huba v LAN: ${e.message}") }
        }
        if (poskusovZdaj == 3 && !izgubaJavljena) { izgubaJavljena = true; glavna.post { poslusalec?.naIzgubo() } }
        val gen = generacija
        glavna.postDelayed({ if (tece && !povezan && gen == generacija) povezi() }, zamik)
    }

    @Volatile private var generacija = 0
    @Volatile private var oznakaOdjave = 0L

    /** Na releju: vsakih 5 min preverimo, ali je domaci hub spet v LAN; ce je, gremo domov. */
    private val nazajVLan: Runnable = Runnable {
        val p = poverilnice
        if (!tece || !prekReleja || p == null) return@Runnable
        Thread({
            val doma = si.safeer.tv.link.GlobalLink.lanDosegljiv(p.hubUrl)
            glavna.post {
                if (!prekReleja) return@post
                if (doma) {
                    Log.i(TAG, "Domaci hub je spet v omrezju; zapuscam Global Link.")
                    prekReleja = false
                    si.safeer.tv.link.GlobalLink.izklopi()
                    try { ws?.cancel() } catch (_: Throwable) { }
                } else glavna.postDelayed(nazajVLan, 300_000L)
            }
        }, "safeer-global-link-lan").apply { isDaemon = true }.start()
    }
    @Volatile private var izgubaJavljena = false

    private fun javiStanje(povezan: Boolean, sporocilo: String) {
        glavna.post { poslusalec?.naStanje(povezan, sporocilo) }
    }

    private fun obdelaj(surovo: String) {
        // Seznam naprav: posnetek ali spremembe (cast/SeznamSprememb). Naprej gre vedno cel cast.devices; ob vrzeli ali
        // dvomu zahtevamo posnetek, do takrat ostane zadnji pravi seznam.
        val (besedilo, zahtevaj) = seznamNaprav.sprejmi(surovo)
        if (zahtevaj) try { ws?.send(si.safeer.tv.cast.SeznamSprememb.zahteva(UUID.randomUUID().toString())) } catch (_: Throwable) { }
        if (besedilo == null) return
        if (si.safeer.tv.cast.JsonLahki.pregloboko(besedilo)) return     // org.json gnezdenja ne omejuje (poraba sklada)
        val json = try { JSONObject(besedilo) } catch (_: Throwable) { return }
        if (si.safeer.tv.cast.ZascitaLinka.neveljavnaOznaka(json)) return      // oznaka sporocila: kratek niz, stevilo ali nic
        zascita.pospravi()      // kar predolgo caka na dogovor, klicatelj izve ob vsakem prejetem sporocilu
        // Jedro iz preverjenega kljuca vpise samo ZascitaLinka: kar pride po omrezju s tem poljem, ga izgubi.
        json.remove(si.safeer.tv.cast.ZascitaLinka.POLJE)
        val tip = json.optString("type")
        // Prijava ni sprejeta, ker sredisce nima virov: sredisce povezavo zapre (1013), ponovni poskus je samodejen.
        if (tip == "cast.ack" && json.optString("error_code") == si.safeer.tv.cast.ViriNaprave.KODA) javiBrezVirov(besedilo)
        if (tip == "cast.devices") zascita.zapomniNaprave(json.optJSONArray("devices"))
        else if (tip.startsWith("data.") && zascita.prejmi(json)) return
        obdelajSporocilo(json)
    }

    /** Sporocilo sredisca ali notranje sporocilo iz preverjene seje (ZascitaLinka ga poda z `sender` in jedrom iz kljuca). */
    private fun obdelajSporocilo(json: JSONObject) {
        val tip = json.optString("type")
        val zascitaJedro = json.optString(si.safeer.tv.cast.ZascitaLinka.POLJE, "")
        if (tip in si.safeer.tv.cast.E2e.ZASCITENI_TIPI && zascitaJedro.isEmpty()) {
            // Naprava, ki zascito zna, odgovorov in strani ne posilja nezascitenih: kar pride tako v njenem imenu, ni od nje.
            val odKoga = json.optString("sender")
            if (odKoga.isNotBlank() && si.safeer.tv.cast.Dostop.zahtevaZascito(context, odKoga)) {
                Log.i(TAG, "Zavrnjeno: $tip brez zascite v imenu naprave, ki zascito zna.")
                return
            }
        }
        // Na ukaz, ki je sel zasciten, velja samo odgovor iz preverjene seje iste naprave.
        if (tip == "control.result" && !zascita.veljaOdgovor(json)) {
            Log.i(TAG, "Zavrnjeno: odgovor na zasciten ukaz ni prisel iz seje naprave, ki smo jo vprasali.")
            return
        }
        when (tip) {
            "cast.devices" -> {
                val seznam = ArrayList<Naprava>()
                val polje = json.optJSONArray("devices") ?: JSONArray()
                for (i in 0 until polje.length()) {
                    val d = polje.optJSONObject(i) ?: continue
                    val z = d.optJSONArray("capabilities") ?: JSONArray()
                    val zmoznosti = (0 until z.length()).map { z.optString(it) }
                    seznam.add(Naprava(d.optString("id"), d.optString("name"), d.optString("role", "receiver"), zmoznosti, d.optString("ip"),
                        d.optString("platform"), d.optString("device"), d.optBoolean("here", false)))
                }
                // Sredisce je naprava, ki jo sredisce samo oznaci kot svojo (`here`). Starejsa sredisca oznake nimajo:
                // tam velja naprava z loopback naslovom (tako ga prepozna tudi stran Linka).
                imeSredisca = seznam.firstOrNull { it.tukaj }?.ime
                    ?: seznam.firstOrNull { it.naslov == "127.0.0.1" || it.naslov == "::1" }?.ime
                    ?: seznam.firstOrNull { it.id.startsWith("tv-") }?.ime ?: imeSredisca
                naprave = seznam
                glavna.post { poslusalec?.naNaprave(seznam) }
            }
            "control.result" -> {
                val ref = json.optString("ref_id"); if (ref.isBlank()) return
                koncajUkaz(ref, json.optJSONObject("payload") ?: JSONObject(), "")
            }
            "trust.ack" -> {
                val ref = json.optString("ref_id"); if (ref.isBlank()) return
                val cilj = odstranitve.remove(ref) ?: return
                koncajUkaz(ref, null, when {
                    json.optString("status") != "accepted" -> json.optString("error_code").ifBlank { "zavrnjeno" }
                    json.optString("removed") == cilj -> ""
                    else -> "neznan_tip"      // staro sredisce potrdi, a nicesar ne odstrani
                })
            }
            "cast.ack", "error" -> {
                // Starejse sredisce trust.remove ne pozna in lahko odgovori z drugim tipom.
                val ref = json.optString("ref_id"); if (odstranitve.remove(ref) != null) koncajUkaz(ref, null, "neznan_tip")
            }
            "control.ack" -> {
                // Sredisce potrdi ali zavrne posredovanje; zavrnitev (naprava ni na zvezi) je konec ukaza.
                val ref = json.optString("ref_id"); if (ref.isBlank()) return
                if (json.optString("status") != "accepted") {
                    koncajUkaz(ref, null, json.optString("error_code").ifBlank { json.optString("error").ifBlank { "zavrnjeno" } })
                }
            }
            "cast.url" -> {
                val telo = json.optJSONObject("payload") ?: return
                // Stran se tu odpre sama: samo od naprave, ki ji je na tej napravi odprt predvajalnik (cast/Dostop).
                if (!si.safeer.tv.cast.Dostop.smeSporocilo(context, json.optString("sender"), "cast.url", zascita = zascitaJedro)) return
                val url = telo.optString("url"); val naslov = telo.optString("title")
                val od = json.optString("sender_name").ifBlank { json.optString("sender") }
                potrdi(json)
                // Tedenski pregled 4. 11. 2026: shema od druge naprave - samo http(s) ali nasa domaca stran.
                if (si.safeer.tv.SpletVarnostPravila.vhodniNaslov(url, si.safeer.tv.SpletVarnostPravila.Vhod.LINK))
                    glavna.post { poslusalec?.naNaslov(url, naslov, od) }
            }
            "chat.send" -> {
                potrdi(json)
                try { KlepetLinka.prejmi(context, json) } catch (e: Throwable) { Log.w(TAG, "Klepet: ${e.message}") }
            }
            "chat.ack" -> {
                val ref = json.optString("ref_id"); if (ref.isBlank()) return
                val stanje = json.optString("status")
                klepetOdgovori[ref]?.offer(if (stanje == "accepted" || stanje == "queued") stanje
                    else json.optString("error_code").ifBlank { stanje.ifBlank { "zavrnjeno" } })
            }
            "share.text" -> {
                val telo = json.optJSONObject("payload") ?: return
                val od = json.optString("sender_name").ifBlank { json.optString("sender") }
                potrdi(json)
                glavna.post { poslusalec?.naBesedilo(telo.optString("text"), od) }
            }
            "pair.invite.ok" -> {
                val t = json.optJSONObject("payload") ?: JSONObject()
                val pin = t.optString("pin").ifBlank { t.optString("code") }
                val p = Povabilo(t.optString("qr_id"), t.optString("secret"), t.optString("fp"), t.optString("address"),
                    (t.optDouble("expires_in_seconds", 300.0) * 1000).toLong(), pin)
                val naprej = naPovabilo
                naPovabilo = null
                glavna.removeCallbacks(potekPovabila)
                if (naprej != null) glavna.post { naprej(if (p.qrId.isBlank() || p.skrivnost.isBlank()) null else p) }
            }
            "pair.code", "pair.done" -> si.safeer.tv.cast.HubKrmilnik.sporociloPrijave(json.optString("type"), json.optJSONObject("payload")) { id ->
                try { ws?.send(JSONObject().put("id", UUID.randomUUID().toString()).put("type", "pair.reject")
                    .put("payload", JSONObject().put("pair_id", id)).toString()) } catch (_: Throwable) { }
            }
            "trust.update", "trust.proposal" -> {
                // Krog zaupanja s sredisca: hranimo ga sami, da prezivimo menjavo sredisca.
                // Pregled 10. 11. 2026 (A): samo od sredisca (brez posiljatelja), ne po mesh.route od sosednjega.
                if (!si.safeer.tv.cast.KrogZaupanja.krogOdSredisca(if (json.isNull("sender")) null else json.optString("sender"))) {
                    Log.i(TAG, "Zavrnjeno: trust.update s posiljateljem ni od sredisca.")
                    return
                }
                json.optJSONObject("payload")?.toString()?.let { if (json.optString("type") == "trust.proposal") KrogNaprave.sprejmiPredlog(context, it, oznakaOdjave) else KrogNaprave.sprejmi(context, it, oznakaOdjave) }
            }
        }
    }

    private fun potrdi(json: JSONObject) {
        val id = json.optString("id"); if (id.isBlank()) return
        try {
            ws?.send(JSONObject().put("id", UUID.randomUUID().toString()).put("type", "cast.ack")
                .put("ref_id", id).put("status", "accepted").toString())
        } catch (_: Throwable) { }
    }


}
