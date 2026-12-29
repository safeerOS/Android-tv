package si.safeer.tv.cast

import java.security.SecureRandom
import java.util.UUID
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.IDENTITETA_HUBA
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.IZZIV_VELJA_MS
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.NACIN_SPAKE2
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.NAJVEC_BESEDILA
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.NAJVEC_IMENA
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.NAJVEC_IZZIVOV
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.PIN_VELJA_MS
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.RAZLICICA_PROTOKOLA
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.VSTOPNICA_VELJA_MS
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.ZMOZNOST_SYNC
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.bajteVHex
import si.safeer.tv.cast.HubUsmerjevalnik.Companion.hexVBajte
import si.safeer.tv.cast.HubUsmerjevalnik.Pridruzitev
import si.safeer.tv.cast.HubUsmerjevalnik.Prijava
import si.safeer.tv.cast.HubUsmerjevalnik.QrPodatki
import si.safeer.tv.cast.HubUsmerjevalnik.SeznanjenaNaprava

/*
 * HTTP koncne tocke Safeer Huba po skupinah (seznanitev, deljenje, naprave, zaupanje, prijava, stanje, QR).
 *
 * Izloceno iz HubUsmerjevalnik.kt (v8), ki je imel cez 2000 vrstic. Logika je enaka; to so razsiritve
 * usmerjevalnika, ki delijo njegovo stanje in kljucavnico. Vstopna tocka ostane HubUsmerjevalnik.odgovori().
 * Del Link Core: kopijo na telefonu naredi tools/link-core-sync.sh.
 */

/** Seznanitev naprave: koda (SPAKE2), preklic, sorodna naprava, QR. */
internal fun HubUsmerjevalnik.odgovoriSeznanitev(zahteva: HubStreznik.Zahteva, pot: String, krajevni: Boolean): HubStreznik.Odgovor? {
    // Seznanitev je dejanje ob napravi (koda, QR): prek releja je ne sprejmemo (pregled TV 242, najdba 1).
    if (HubUsmerjevalnik.jeRele(zahteva.odjemalec) && pot in HubUsmerjevalnik.POTI_SEZNANITVE_BREZ_RELEJA) {
        return HubStreznik.Odgovor(403, napakaJson("Seznanjanje je mogoče samo ob napravi.", "samo_ob_napravi"))
    }
    if (pot == "/cast/pair/start" && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Seznanjanje je mogoče samo v krajevnem omrežju.", "samo_krajevno"))
        val telo = JsonLahki.objekt(zahteva.telo)
        val deviceId = (telo?.niz("device_id") ?: "").trim().take(NAJVEC_IMENA)
        val ime = (telo?.niz("name") ?: "").trim().take(NAJVEC_IMENA)
        if (deviceId.isEmpty()) return HubStreznik.Odgovor(400, napakaJson("Manjka device_id.", "manjka_device_id"))
        val prijava = zacniSeznanitev(deviceId, ime, zahteva.odjemalec)
            ?: return if (kodaZaprta()) HubStreznik.Odgovor(429, napakaJson(HubUsmerjevalnik.BESEDILO_KODA_ZAPRTA, "seznanitev_zaprta"))
            else HubStreznik.Odgovor(429, napakaJson("Preveč čakajočih prijav; poskusite čez nekaj minut.", "prevec_prijav"))
        // Kode NE vrnemo napravi, ki se prikljucuje. Pokaze jo gostitelj na svojem
        // zaslonu, uporabnik pa jo tam prebere in vtipka. Nacin povemo izrecno, da
        // odjemalec ve, kaj naj pokaze; starejsi Hub tega polja nima in takrat velja
        // stari postopek (koda na napravi, potrditev na gostitelju).
        return HubStreznik.Odgovor(
            200,
            JsonLahki.Zapis()
                .niz("pair_id", prijava.first)
                .niz("nacin", NACIN_SPAKE2)
                .niz("hub_id", IDENTITETA_HUBA)
                .niz("fp", lastniOdtis)
                .stevilo("expires_in_seconds", (PIN_VELJA_MS / 1000).toDouble())
                .toString()
        )
    }

    if (pot == "/cast/pair/cancel" && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Seznanjanje je mogoče samo v krajevnem omrežju.", "samo_krajevno"))
        val telo = JsonLahki.objekt(zahteva.telo)
        val pairId = (telo?.niz("pair_id") ?: "").trim()
        val deviceId = (telo?.niz("device_id") ?: "").trim().take(NAJVEC_IMENA)
        if (pairId.isEmpty() || deviceId.isEmpty()) {
            return HubStreznik.Odgovor(400, napakaJson("Manjka pair_id ali device_id.", "manjka_pair_id"))
        }
        // Preklice lahko samo naprava, ki je prijavo zacela: pozna njen pair_id in svoj device_id.
        // Preklic nicesar ne odpre in ne izda - le skrije kodo, ki je nihce vec ne potrebuje.
        val preklicana = prekliciPrijavo(pairId, deviceId)
        return HubStreznik.Odgovor(200, JsonLahki.Zapis().logicno("cancelled", preklicana).toString())
    }

    if (pot == "/cast/pair/sibling" && zahteva.metoda == "POST") {
        // Sorodna naprava na istem racunalniku (Safeer Control ob ze seznanjenem Safeer Browserju):
        // zeton seznanjene naprave (isti uporabnik, ista datoteka) da zeton se njenemu sorodniku,
        // brez nove kode. Sorodnik je le id z isto osnovo (npr. pc-mojpc -> pc-mojpc-control).
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Seznanjanje je mogoče samo v krajevnem omrežju.", "samo_krajevno"))
        val lastnik = napravaZeZetona(zahteva.glave["x-safeer-token"])
            ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        val telo = JsonLahki.objekt(zahteva.telo)
        val deviceId = (telo?.niz("device_id") ?: "").trim().take(NAJVEC_IMENA)
        val ime = (telo?.niz("name") ?: "").trim().take(NAJVEC_IMENA).ifEmpty { deviceId }
        if (deviceId.isEmpty()) return HubStreznik.Odgovor(400, napakaJson("Manjka device_id.", "manjka_device_id"))
        if (deviceId == lastnik || !deviceId.startsWith("$lastnik-")) {
            return HubStreznik.Odgovor(403, napakaJson("Ni sorodna naprava.", "ni_sorodnik"))
        }
        // Zunanji pregled 3. 11. 2026: naprava, seznanjena kot »n«, je zahtevala sorodnika »n-<id zrtve>« in prevzela
        // zeton tuje naprave. Pripona je samo kratka oznaka programa (os, control, tv ...), nikoli id iz kljuca,
        // in id, ki ze pripada clanu kroga z drugim kljucem, ni sorodnik.
        if (!HubUsmerjevalnik.jePriponaSorodnika(deviceId.removePrefix("$lastnik-"))) {
            return HubStreznik.Odgovor(403, napakaJson("Ni sorodna naprava.", "ni_sorodnik"))
        }
        val clanOni = krog.clanZaId(deviceId)
        if (clanOni != null && clanOni.kljuc != krog.clanZaId(lastnik)?.kljuc) {
            return HubStreznik.Odgovor(409, napakaJson("Ta id ze pripada drugi napravi.", "id_zaseden"))
        }
        val zeton = synchronized(kljucnica) {
            // Star id, ki je ze seznanjen, a ni v krogu: sorodnika znova vpise samo naprava, seznanjena tu, ne clan s samo sejo. Id-ja, ki mu
            // je uporabnik tu kaj odprl, brez kode ne dobi nihce: »tv« in »tv-dnevna« sta lahko dve napravi.
            if (clanOni == null && !imaDostop(deviceId) && !sosedJamci(deviceId) && jeZaseden(deviceId) && jePorok(lastnik) &&
                    samoSorodnik(deviceId)) izdajZeton(null, deviceId, ime, sorodnikOd = lastnik)
            else izdajZeton(lastnik, deviceId, ime, sorodnikOd = lastnik)
        } ?: return HubStreznik.Odgovor(409, napakaJson("Ta id ze pripada drugi napravi.", "id_zaseden"))
        naSpremembeNaprav?.invoke()
        return HubStreznik.Odgovor(200, JsonLahki.Zapis().niz("token", zeton).niz("hub_id", IDENTITETA_HUBA).niz("fp", lastniOdtis).toString())
    }

    if (pot == "/cast/pair/spake" && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Seznanjanje je mogoče samo v krajevnem omrežju.", "samo_krajevno"))
        val telo = JsonLahki.objekt(zahteva.telo)
        val pairId = (telo?.niz("pair_id") ?: "").trim()
        val deviceId = (telo?.niz("device_id") ?: "").trim().take(NAJVEC_IMENA)
        val pb = hexVBajte((telo?.niz("pb") ?: "").trim())
        if (pairId.isEmpty() || deviceId.isEmpty() || pb == null) {
            return HubStreznik.Odgovor(400, napakaJson("Manjka pair_id, device_id ali pb.", "manjka_pb"))
        }
        val izid = spakeKorak1(pairId, deviceId, pb)
        if (izid.pa == null || izid.ca == null) {
            val (kodaHttp, sporocilo) = when (izid.napaka) {
                "prevec_poskusov" -> 429 to "Preveč poskusov. Začnite znova."
                "seznanitev_zaprta" -> 429 to HubUsmerjevalnik.BESEDILO_KODA_ZAPRTA
                "prijava_ne_obstaja" -> 404 to "Prijava je potekla. Začnite znova."
                "neveljavna_tocka" -> 400 to "Neveljavno sporočilo."
                else -> 409 to "Seznanitev ni mogoča."
            }
            return HubStreznik.Odgovor(kodaHttp, napakaJson(sporocilo, izid.napaka ?: "seznanitev_ni_mogoca"))
        }
        return HubStreznik.Odgovor(
            200,
            JsonLahki.Zapis().niz("pa", bajteVHex(izid.pa)).niz("ca", bajteVHex(izid.ca))
                .stevilo("se_kod", izid.seKod.toDouble()).toString()
        )
    }

    if (pot == "/cast/pair/finish" && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Seznanjanje je mogoče samo v krajevnem omrežju.", "samo_krajevno"))
        val telo = JsonLahki.objekt(zahteva.telo)
        val pairId = (telo?.niz("pair_id") ?: "").trim()
        val deviceId = (telo?.niz("device_id") ?: "").trim().take(NAJVEC_IMENA)
        val cb = hexVBajte((telo?.niz("cb") ?: "").trim())
        if (pairId.isEmpty() || deviceId.isEmpty() || cb == null) {
            return HubStreznik.Odgovor(400, napakaJson("Manjka pair_id, device_id ali cb.", "manjka_cb"))
        }
        val pubkey = (telo?.niz("pubkey") ?: "").trim()
        val platform = (telo?.nizAli("platform") ?: "").trim()
        val izid = spakeKorak2(pairId, deviceId, cb, pubkey, platform, (telo?.niz("proof") ?: "").trim())
        val zeton = izid.zeton
        if (zeton == null) {
            val (kodaHttp, sporocilo) = when (izid.napaka) {
                "napacna_koda" -> 401 to "Koda ni pravilna."
                "prevec_poskusov" -> 429 to "Preveč poskusov. Začnite znova."
                "prijava_ne_obstaja" -> 404 to "Prijava je potekla. Začnite znova."
                "manjka_korak" -> 409 to "Najprej pošljite pb."
                else -> 409 to "Seznanitev ni mogoča."
            }
            return HubStreznik.Odgovor(kodaHttp, napakaJson(sporocilo, izid.napaka ?: "seznanitev_ni_mogoca"))
        }
        val odziv = JsonLahki.Zapis()
            .logicno("approved", true)
            .niz("token", zeton)
            .niz("hub_id", lastniId)
            .niz("fp", lastniOdtis)
            .surovo("ring", krog.json())
        krog.lastniKljuc?.let { odziv.niz("hub_pubkey", it) }
        return HubStreznik.Odgovor(200, odziv.toString())
    }

    if ((pot == "/cast/pair/verify" || pot == "/cast/pair/claim") && zahteva.metoda == "POST") {
        // Stari postopek je kodo posiljal po omrezju oziroma potrditev ni bila vezana na
        // potrdilo TLS. Napravo z novo razlicico Safeerja to ne prizadene; stara naj se posodobi.
        return HubStreznik.Odgovor(410, napakaJson("Posodobi Safeer: seznanjanje zdaj poteka po varnejšem postopku.", "posodobi_aplikacijo"))
    }

    // Zunanji pregled 3. 11. 2026: poti »verify-staro-onemogoceno« in »claim-staro-onemogoceno« sta bili le preimenovani in
    // sta se vedno izdali zeton (claim brez kode, po pritisku Potrdi na gostitelju). Izbrisani; zeton daje samo SPAKE2
    // (/cast/pair/finish) ali QR. Preizkus: UsmerjevalnikTest »stare poti ne dajo zetona«.

    if (pot.startsWith("/cast/pair/qr/") && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Seznanjanje je mogoče samo v krajevnem omrežju.", "samo_krajevno"))
        return odgovorQr(pot, zahteva)
    }
    return null
}

/** Izziv velja enkrat in samo za napravo, ki ga je dobila; porabi se ob vsakem poskusu. */
private fun HubUsmerjevalnik.porabiIzziv(nonce: String, deviceId: String): Boolean =
    synchronized(kljucnica) { pocistiIzzive(); if (nonce.isEmpty()) null else izzivi.remove(nonce) }?.first == deviceId

/** Veljaven (neumaknjen) clan kroga, ki je [podatke] podpisal s svojim kljucem, ali null. */
private fun HubUsmerjevalnik.clanSPodpisom(deviceId: String, podatki: ByteArray, podpis: String): KrogZaupanja.Clan? =
    krog.clanZaId(deviceId)?.takeIf { KrogZaupanja.preveriPodpisSKljucem(it.kljuc, podatki, podpis) }

/** Kdo dovoli prijavo s QR brez zetona: id clana, ce je podpisal ta nas izziv za to pot in kodo; 6-mestna koda (brez [qrId]) ne. */
private fun HubUsmerjevalnik.clanZaQr(telo: JsonLahki.Pogled?, korak: String, qrId: String): String? {
    if (qrId.isEmpty() || qrId.any { it.isISOControl() || it.category == CharCategory.FORMAT }) return null
    val deviceId = (telo?.niz("device_id") ?: "").trim()
    val nonce = (telo?.niz("nonce") ?: "").trim()
    if (deviceId.isEmpty() || deviceId.any { it < ' ' } || !porabiIzziv(nonce, deviceId)) return null
    return clanSPodpisom(deviceId, HubUsmerjevalnik.podatkiQr(lastniOdtis, nonce, deviceId, korak, qrId),
        (telo?.niz("signature") ?: "").trim())?.id
}

/** Deljenje zaslona in besedila. */
internal fun HubUsmerjevalnik.odgovoriDeljenje(zahteva: HubStreznik.Zahteva, pot: String, krajevni: Boolean): HubStreznik.Odgovor? {
    if (pot == "/cast/share/screen/start" && zahteva.metoda == "POST") {
        if (!krajevni || !jeVeljavenZeton(zahteva.glave["x-safeer-token"])) {
            return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        }
        val t = tokovi ?: return HubStreznik.Odgovor(503, napakaJson("Deljenje zaslona tu ni na voljo.", "ni_tokov"))
        val telo = JsonLahki.objekt(zahteva.telo)
        // Posiljatelj je naprava, ki ji pripada zeton - ne tisto, kar pise v telesu.
        val posiljatelj = napravaZeZetona(zahteva.glave["x-safeer-token"]) ?: ""
        val cilj = (telo?.niz("target") ?: "").trim().take(NAJVEC_IMENA)
        if (posiljatelj.isEmpty()) return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        if (cilj.isEmpty()) return HubStreznik.Odgovor(400, napakaJson("Manjka target.", "manjka_target"))
        if (cilj == posiljatelj) return HubStreznik.Odgovor(400, napakaJson("Naprava ne more deliti sama s sabo.", "isti_naprava"))
        if (register.povezavaOd(cilj) == null) {
            return HubStreznik.Odgovor(404, napakaJson("Ciljna naprava '$cilj' ni povezana.", "naprava_ni_povezana"))
        }
        zasedi(cilj, posiljatelj, "screen")?.let { kdo -> return odgovorZasedeno(cilj, kdo) }
        val (id, kljuc) = t.zacniZaslon(posiljatelj)
            ?: run { sprosti(cilj, posiljatelj); return HubStreznik.Odgovor(503, odgovorBrezVirov()) }
        val potGledanja = "/cast/screen/$id/view?k=$kljuc"
        synchronized(kljucnica) {
            deljeniZasloni[id] = cilj
            deljeniZasloniPosiljatelji[id] = posiljatelj
        }
        // Cilj izve za deljenje od Huba: odpre stran gledalca. Ce mu tega ni mogoce povedati,
        // deljenja ne zacnemo - posiljatelj bi sicer delil v prazno.
        val obvescen = posredujDeljenje("share.screen", posiljatelj, cilj,
            JsonLahki.Zapis().niz("action", "start").niz("id", id).niz("path", potGledanja).toString())
        if (!obvescen) {
            synchronized(kljucnica) { deljeniZasloni.remove(id); deljeniZasloniPosiljatelji.remove(id) }
            t.koncajZaslon(id)
            sprosti(cilj, posiljatelj)
            return HubStreznik.Odgovor(502, napakaJson("Ciljne naprave ni bilo mogoče obvestiti.", "posredovanje_ni_uspelo"))
        }
        return HubStreznik.Odgovor(
            200,
            JsonLahki.Zapis()
                .niz("id", id)
                .niz("push_path", "/cast/screen/$id?k=$kljuc")
                .niz("view_path", potGledanja)
                .toString()
        )
    }

    if (pot == "/cast/share/text" && zahteva.metoda == "POST") {
        // Besedilo po HTTP: isti ucinek kot share.text po WebSocketu, a brez povezave.
        if (!krajevni || !jeVeljavenZeton(zahteva.glave["x-safeer-token"])) {
            return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        }
        val telo = JsonLahki.objekt(zahteva.telo)
        val posiljatelj = napravaZeZetona(zahteva.glave["x-safeer-token"]) ?: ""
        val cilj = (telo?.niz("target") ?: "").trim().take(NAJVEC_IMENA)
        val besedilo = (telo?.niz("text") ?: "").take(NAJVEC_BESEDILA)
        if (posiljatelj.isEmpty()) return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        if (cilj.isEmpty()) return HubStreznik.Odgovor(400, napakaJson("Manjka target.", "manjka_target"))
        if (besedilo.isBlank()) return HubStreznik.Odgovor(400, napakaJson("Besedilo je prazno.", "prazno_besedilo"))
        if (cilj == posiljatelj) return HubStreznik.Odgovor(400, napakaJson("Naprava ne more deliti sama s sabo.", "isti_naprava"))
        zasedenOd(cilj)?.let { kdo -> if (kdo != posiljatelj) return odgovorZasedeno(cilj, kdo) }
        val poslano = posredujDeljenje("share.text", posiljatelj, cilj, JsonLahki.Zapis().niz("text", besedilo).toString())
        return if (poslano) HubStreznik.Odgovor(200, JsonLahki.Zapis().logicno("sent", true).toString())
        else HubStreznik.Odgovor(404, napakaJson("Ciljna naprava '$cilj' ni povezana.", "naprava_ni_povezana"))
    }

    if (pot == "/cast/share/screen/stop" && zahteva.metoda == "POST") {
        if (!krajevni || !jeVeljavenZeton(zahteva.glave["x-safeer-token"])) {
            return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        }
        val id = (JsonLahki.objekt(zahteva.telo)?.niz("id") ?: "").trim()
        // Zunanji pregled 3. 11. 2026: ustavi samo posiljatelj ali cilj tega deljenja, ne katerakoli seznanjena naprava.
        val kdo = napravaZeZetona(zahteva.glave["x-safeer-token"]) ?: ""
        val (posiljateljZ, ciljZ) = synchronized(kljucnica) { deljeniZasloniPosiljatelji[id] to deljeniZasloni[id] }
        if (posiljateljZ != null && kdo != posiljateljZ && kdo != ciljZ) {
            return HubStreznik.Odgovor(403, napakaJson("Tega deljenja ne moreš ustaviti.", "ni_tvoje_deljenje"))
        }
        // koncajZaslon poklice nazaj zaslonKoncan, ki obvesti cilj.
        tokovi?.koncajZaslon(id)
        return HubStreznik.Odgovor(200, JsonLahki.Zapis().logicno("stopped", true).toString())
    }
    return null
}

/** Seznam naprav, preimenovanje in odhod z Huba. */
internal fun HubUsmerjevalnik.odgovoriNaprave(zahteva: HubStreznik.Zahteva, pot: String, krajevni: Boolean): HubStreznik.Odgovor? {
    if (pot == "/cast/devices/leave" && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Samo v krajevnem omrežju.", "samo_krajevno"))
        // Odide lahko samo naprava sama: kdo je, pove njen zeton, ne telo zahteve.
        val deviceId = napravaZeZetona(zahteva.glave["x-safeer-token"])
            ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        val odsli = odidi(deviceId, JsonLahki.objekt(zahteva.telo)?.objekt("umiki"))
        if (deviceId !in odsli) return HubStreznik.Odgovor(409, napakaJson("Naprava je ostala v krogu.", "umik_zavrnjen"))   // odjemalec gleda kodo 200
        val z = JsonLahki.Zapis().logicno("left", true)
        return HubStreznik.Odgovor(200, z.stevilo("count", odsli.size.toDouble()).toString())
    }

    if (pot == "/cast/devices/rename" && zahteva.metoda == "POST") {
        if (!krajevni || !jeVeljavenZeton(zahteva.glave["x-safeer-token"])) {
            return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        }
        val telo = JsonLahki.objekt(zahteva.telo)
        val id = (telo?.niz("device_id") ?: "").trim().take(NAJVEC_IMENA)
        val ime = telo?.niz("name") ?: ""
        if (id.isEmpty()) return HubStreznik.Odgovor(400, napakaJson("Manjka device_id.", "manjka_device_id"))
        when (val napaka = preimenuj(id, ime)) {
            null -> {}
            "naprava_ni_v_krogu" -> return HubStreznik.Odgovor(404, napakaJson("Naprava ni v krogu zaupanja.", napaka))
            "naprava_ni_povezana" -> return HubStreznik.Odgovor(409, napakaJson("Naprava ni povezana, njeno ime ni znano.", napaka))
            else -> return HubStreznik.Odgovor(409, napakaJson("Imena ni bilo mogoče shraniti.", napaka))
        }
        return HubStreznik.Odgovor(200, JsonLahki.Zapis().niz("id", id).niz("name", imeNaprave(id)).toString())
    }

    if (pot == "/cast/devices" && zahteva.metoda == "GET") {
        if (!krajevni || !jeVeljavenZeton(zahteva.glave["x-safeer-token"])) {
            return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        }
        return HubStreznik.Odgovor(200, povezaniPrejemniki())
    }
    return null
}

/** Krog zaupanja: vpis kljuca, vzdevek, branje kroga. */
internal fun HubUsmerjevalnik.odgovoriZaupanje(zahteva: HubStreznik.Zahteva, pot: String, krajevni: Boolean): HubStreznik.Odgovor? {
    if (pot == "/cast/trust/enroll" && zahteva.metoda == "POST") {
        // Prehod z zetona na kljuc: naprava z veljavnim zetonom vpise svoj kljuc v krog.
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Samo v krajevnem omrežju.", "samo_krajevno"))
        val deviceId = napravaZeZetona(zahteva.glave["x-safeer-token"])
            ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        val umikov = krog.stUmikov(deviceId)
        val telo = JsonLahki.objekt(zahteva.telo)
        val kljuc = telo?.niz("pubkey")?.trim().orEmpty()
        if (kljuc.isEmpty() || KrogZaupanja.dekodirajKljuc(kljuc) == null) {
            return HubStreznik.Odgovor(400, napakaJson("Manjka ali neveljaven javni ključ.", "neveljaven_kljuc"))
        }
        // Seja je dokaz clanstva, ne seznanitve: vpis z njo bi clanu dal vnos s podpisom tega huba in s tem poln dostop na
        // napravah, ki hubu zaupajo (pregled 26. 12. 2026). Clan z istim kljucem dobi krog, nov kljuc terja seznanitev.
        val seznanjena = zetonSeznanitve(zahteva.glave["x-safeer-token"])
        if (seznanjena == null) {
            if (krog.clanZaId(deviceId)?.kljuc != kljuc) return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
            return HubStreznik.Odgovor(200, JsonLahki.Zapis().niz("device_id", deviceId).surovo("ring", krog.json()).toString())
        }
        val ime = (telo?.niz("name")?.takeIf { it.isNotBlank() } ?: imeNaprave(deviceId)).take(NAJVEC_IMENA)
        // Naprava na povabilo brez poroka vpise samo kljuc, ki ga je dokazala (ob seznanitvi ali zdaj) ali ga krog pod tem id-jem ze ima.
        if (seznanjena.brezPoroka && seznanjena.jedro != KrogZaupanja.idIzKljuca(kljuc) && krog.clanZaId(deviceId)?.kljuc != kljuc &&
            !dokazanKljuc(zahteva.glave["x-safeer-token"].orEmpty(), deviceId, kljuc, telo?.niz("proof")?.trim().orEmpty())) {
            return HubStreznik.Odgovor(409, napakaJson("Naprava ključa ni dokazala.", "id_zaseden"))
        }
        // Zeton, vezan na kljuc (sorodnik na kljuc svoje naprave, povabljena na dokazanega), prvic vpise samo ta kljuc.
        if (seznanjena.jedro.isNotEmpty() && krog.clanZaId(deviceId) == null && seznanjena.jedro != KrogZaupanja.idIzKljuca(kljuc)) {
            return HubStreznik.Odgovor(409, napakaJson("Ključ ne ustreza napravi.", "id_zaseden"))
        }
        // Program iste naprave s svojim (starim) id-jem: kljuc je v krogu ze pod id-jem naprave, vpise se le se eno ime zanj (kot alias).
        val lastnik = krog.clani().firstOrNull { it.kljuc == kljuc }
        if (seznanjena.jedro == KrogZaupanja.idIzKljuca(kljuc) && lastnik != null && krog.clanZaId(deviceId) == null && !KrogZaupanja.jeIdIzKljuca(deviceId)) {
            if (!vpisiVzdevek(deviceId, ime, telo?.nizAli("platform").orEmpty().take(16), lastnik, umikov)) return HubStreznik.Odgovor(401, napakaJson("Naprava ni v krogu zaupanja.", "naprava_ni_v_krogu"))
            veziZeton(deviceId, kljuc)
            return HubStreznik.Odgovor(200, JsonLahki.Zapis().niz("device_id", deviceId).surovo("ring", krog.json()).toString())
        }
        // Vpis brez nove seznanitve ne pomladi vnosa in ga ne podpise: umik, ki ga to sredisce ne pozna, bi drugje veljal za
        // razveljavljenega (pregled 27. 12. 2026, enako na Linuxu).
        val ze = zeClan(seznanjena, deviceId, kljuc)
        if (seznanjena.lastna && ze == null || !vpisiVKrog(deviceId, kljuc, ime, telo?.nizAli("platform").orEmpty().take(16), seznanjena.brezPoroka, ze, seznanjena)) {
            return HubStreznik.Odgovor(409, napakaJson("Naprave ni mogoče vpisati: ključ ne ustreza ali pa ima njena odstranitev poznejši čas (preveri uro).", "id_zaseden"))
        }
        return HubStreznik.Odgovor(200, JsonLahki.Zapis().niz("device_id", deviceId).surovo("ring", krog.json()).toString())
    }

    if (pot == "/cast/trust/alias" && zahteva.metoda == "POST") {
        // Ista naprava, drug id (TV brskalnik + Safeer OS, tablica + njen zaslon, Control + brskalnik):
        // clan kroga s podpisom svojega kljuca (izziv za znani id) vpise se svoj drugi id z istim kljucem.
        // Nic novega ne vstopi v krog - le se eno ime za kljuc, ki mu ze zaupamo.
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Samo v krajevnem omrežju.", "samo_krajevno"))
        val telo = JsonLahki.objekt(zahteva.telo)
        val deviceId = (telo?.niz("device_id") ?: "").trim()
        val nonce = (telo?.niz("nonce") ?: "").trim()
        val podpis = (telo?.niz("signature") ?: "").trim()
        val alias = (telo?.niz("alias") ?: "").trim().take(NAJVEC_IMENA)
        if (alias.isEmpty() || alias == deviceId) return HubStreznik.Odgovor(400, napakaJson("Manjka alias.", "manjka_alias"))
        val umikov = krog.stUmikov(alias)
        if (!porabiIzziv(nonce, deviceId)) {
            return HubStreznik.Odgovor(401, napakaJson("Izziv ni veljaven ali je potekel.", "neveljaven_izziv"))
        }
        if (!krog.preveriPodpis(deviceId, podatkiZaPodpis(deviceId, nonce), podpis)) {
            return HubStreznik.Odgovor(401, napakaJson("Podpis se ne ujema s ključem naprave.", "napacen_podpis"))
        }
        val clan = krog.clan(deviceId) ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni v krogu zaupanja.", "naprava_ni_v_krogu"))
        val obstojeci = krog.clan(alias)
        if (obstojeci != null && obstojeci.kljuc != clan.kljuc || !KrogZaupanja.ustreza(alias, clan.kljuc) ||
            // Star id ni vezan na kljuc: umaknjen je zaprt, seznanjenega vpise samo naprava z njegovim zetonom.
            obstojeci == null && !KrogZaupanja.jeIdIzKljuca(alias) &&
            (krog.jeUmaknjen(alias) || jeZaseden(alias) && napravaZeZetona(zahteva.glave["x-safeer-token"]) != alias)) {
            return HubStreznik.Odgovor(409, napakaJson("Ta id ima v krogu drug ključ.", "alias_zaseden"))
        }
        val ime = clan.ime.ifBlank { telo?.niz("name")?.takeIf { it.isNotBlank() } ?: alias }.take(NAJVEC_IMENA)
        if (!vpisiVzdevek(alias, ime, telo?.nizAli("platform")?.ifBlank { clan.platforma } ?: clan.platforma, clan, umikov)) return HubStreznik.Odgovor(401, napakaJson("Naprava ni v krogu zaupanja.", "naprava_ni_v_krogu"))
        if (napravaZeZetona(zahteva.glave["x-safeer-token"]) == alias) veziZeton(alias, clan.kljuc)
        return HubStreznik.Odgovor(200, JsonLahki.Zapis().niz("device_id", alias).surovo("ring", krog.json()).toString())
    }

    if (pot == "/cast/trust/ring" && zahteva.metoda == "GET") {
        if (!krajevni || !jeVeljavenZeton(zahteva.glave["x-safeer-token"])) {
            return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        }
        return HubStreznik.Odgovor(200, krog.json())
    }
    return null
}

/** Prijava s podpisom in vstopnice. */
internal fun HubUsmerjevalnik.odgovoriPrijava(zahteva: HubStreznik.Zahteva, pot: String, krajevni: Boolean): HubStreznik.Odgovor? {
    if (pot == "/cast/auth/challenge" && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Samo v krajevnem omrežju.", "samo_krajevno"))
        val deviceId = (JsonLahki.objekt(zahteva.telo)?.niz("device_id") ?: "").trim()
        // Id iz kljuca (n-...) velja tudi, ce je ta kljuc v krogu pod starim id-jem: naprava je ista.
        if (deviceId.isEmpty() || krog.clanZaId(deviceId) == null) {
            return HubStreznik.Odgovor(401, napakaJson("Naprava ni v krogu zaupanja.", "naprava_ni_v_krogu"))
        }
        val nonce = nakljucni(24)
        synchronized(kljucnica) {
            pocistiIzzive()
            // Izziv dobi kdorkoli (se nepreverjen): fiksna meja, a poln seznam ne zavrne novega - izpade najstarejsi. Clan
            // svojega porabi v milisekundah; prej (meja 8) je val prijav clanom izrinjal izzive pred podpisom (401).
            while (izzivi.size >= NAJVEC_IZZIVOV) izzivi.remove(izzivi.keys.first())
            izzivi[nonce] = Pair(deviceId, ura())
        }
        return HubStreznik.Odgovor(200, JsonLahki.Zapis().niz("nonce", nonce).niz("hub_id", lastniId).niz("fp", lastniOdtis)
            .stevilo("expires_in_seconds", (IZZIV_VELJA_MS / 1000).toDouble()).toString())
    }

    if (pot == "/cast/auth/ticket" && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Samo v krajevnem omrežju.", "samo_krajevno"))
        val telo = JsonLahki.objekt(zahteva.telo)
        val deviceId = (telo?.niz("device_id") ?: "").trim()
        val nonce = (telo?.niz("nonce") ?: "").trim()
        val podpis = (telo?.niz("signature") ?: "").trim()
        if (!porabiIzziv(nonce, deviceId)) {
            return HubStreznik.Odgovor(401, napakaJson("Izziv ni veljaven ali je potekel.", "neveljaven_izziv"))
        }
        val umikov = krog.stUmikov(deviceId)
        val clan = clanSPodpisom(deviceId, podatkiZaPodpis(deviceId, nonce), podpis)
        if (clan == null) {
            return HubStreznik.Odgovor(401, napakaJson("Podpis se ne ujema s ključem naprave.", "napacen_podpis"))
        }
        if (clan.id != deviceId) {
            // Prehod na id iz kljuca: podpis dokazuje isti kljuc, zato nov id vpisemo kot alias starega.
            // Seznanitev prezivi - nic novega ne vstopi v krog.
            val ime = clan.ime.ifBlank { telo?.niz("name").orEmpty() }.take(NAJVEC_IMENA)
            val platforma = telo?.nizAli("platform")?.take(16)?.ifBlank { clan.platforma } ?: clan.platforma
            if (!vpisiVzdevek(deviceId, ime, platforma, clan, umikov)) return HubStreznik.Odgovor(401, napakaJson("Naprava ni v krogu zaupanja.", "naprava_ni_v_krogu"))
        }
        return HubStreznik.Odgovor(200, JsonLahki.Zapis()
            .niz("ticket", izdajVstopnico(deviceId, podpis = true))
            .niz("session_token", izdajSejo(deviceId))
            .stevilo("expires_in_seconds", (VSTOPNICA_VELJA_MS / 1000).toDouble())
            .surovo("ring", krog.json())
            .toString())
    }

    if (pot == "/cast/ticket" && zahteva.metoda == "POST") {
        if (!krajevni) return HubStreznik.Odgovor(403, napakaJson("Samo v krajevnem omrežju.", "samo_krajevno"))
        val lastnikZetona = napravaZeZetona(zahteva.glave["x-safeer-token"])
            ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        return HubStreznik.Odgovor(
            200,
            JsonLahki.Zapis()
                .niz("ticket", izdajVstopnico(lastnikZetona))
                .stevilo("expires_in_seconds", (VSTOPNICA_VELJA_MS / 1000).toDouble())
                .toString()
        )
    }
    return null
}

/** Stanje Huba za diagnostiko. */
internal fun HubUsmerjevalnik.odgovoriStanje(zahteva: HubStreznik.Zahteva, pot: String, krajevni: Boolean): HubStreznik.Odgovor? {
    if (pot == "/cast/health" && zahteva.metoda == "GET") {
        if (!krajevni || !jeVeljavenZeton(zahteva.glave["x-safeer-token"])) {
            return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
        }
        val stanje = synchronized(kljucnica) {
            JsonLahki.Zapis()
                .niz("status", "ok")
                .niz("protocol", RAZLICICA_PROTOKOLA)
                .stevilo("receivers", register.stevilo { it.vloga == "receiver" && it.povezava != null }.toDouble())
                .stevilo("senders", register.steviloPosiljateljev().toDouble())
                .stevilo("sync_peers", register.stevilo {
                    it.povezava != null && (it.zmoznosti.contains(ZMOZNOST_SYNC) || it.vloga == "sync-client")
                }.toDouble())
                // Samo imena kategorij, nikoli vsebina.
                .seznamNizov("sync_categories", sinhronizacija.keys.sorted())
                .toString()
        }
        return HubStreznik.Odgovor(200, stanje)
    }
    return null
}


/** Prijava s QR kodo po HTTP (glej [zacniQr]); klicatelj je ze preveril, da je zahteva krajevna. */
internal fun HubUsmerjevalnik.odgovorQr(pot: String, zahteva: HubStreznik.Zahteva): HubStreznik.Odgovor {
    val telo = JsonLahki.objekt(zahteva.telo)
    val qrId = (telo?.niz("qr_id") ?: "").trim().take(64)
    val deviceId = (telo?.niz("device_id") ?: "").trim().take(NAJVEC_IMENA)
    val skrivnost = (telo?.niz("secret") ?: "").trim().take(128)
    val prevzem = (telo?.niz("poll_secret") ?: "").trim().take(128)
    fun napaka(koda: String?): HubStreznik.Odgovor = when (koda) {
        "prevec_prijav" -> HubStreznik.Odgovor(429, napakaJson("Preveč čakajočih prijav; poskusite čez nekaj minut.", koda))
        "prevec_poskusov" -> HubStreznik.Odgovor(429, napakaJson("Preveč poskusov. Na računalniku se je pokazala nova koda.", koda))
        "prevec_naprav" -> HubStreznik.Odgovor(409, napakaJson("Preveč seznanjenih naprav.", koda))
        "id_zaseden" -> HubStreznik.Odgovor(409, napakaJson("S to kodo naprave ni mogoče povezati. Uporabi kodo z zaslona središča ali naprave s polnim dostopom.", koda))
        "ista_naprava" -> HubStreznik.Odgovor(409, napakaJson("Naprava ne more dovoliti sama sebi.", koda))
        "neveljavno" -> HubStreznik.Odgovor(400, napakaJson("Neveljavna zahteva.", koda))
        else -> HubStreznik.Odgovor(404, napakaJson("Koda je potekla. Na računalniku se je pokazala nova.", "qr_ne_obstaja"))
    }
    fun podatki(p: QrPodatki) = JsonLahki.Zapis().niz("device_id", p.deviceId).niz("name", p.ime).niz("platform", p.platforma)
    when (pot) {
        "/cast/pair/qr/start" -> {
            if (deviceId.isEmpty()) return HubStreznik.Odgovor(400, napakaJson("Manjka device_id.", "manjka_device_id"))
            val ime = (telo?.niz("name") ?: "").trim().take(NAJVEC_IMENA)
            val platforma = (telo?.niz("platform") ?: "").trim()
            val (id, n) = zacniQr(deviceId, ime, platforma, (telo?.niz("secret_sha256") ?: "").trim().lowercase(), prevzem,
                (telo?.niz("pake_pb") ?: "").trim().take(200), (telo?.niz("pubkey") ?: "").trim(), (telo?.niz("proof") ?: "").trim())
            if (id == null) return napaka(n)
            return HubStreznik.Odgovor(200, JsonLahki.Zapis()
                .niz("qr_id", id)
                .niz("hub_id", IDENTITETA_HUBA)
                .niz("fp", lastniOdtis)
                .stevilo("expires_in_seconds", (PIN_VELJA_MS / 1000).toDouble())
                .toString())
        }
        "/cast/pair/qr/info", "/cast/pair/qr/approve" -> {
            // Samo naprava, ki je ze v Safeer Linku (telefon, tablica), vidi in dovoli prijavo.
            // Lastnik 28. 12. 2026: tudi clan kroga brez zetona tega sredisca (Link Mesh), a samo s podpisom za to kodo.
            val odobril = napravaZeZetona(zahteva.glave["x-safeer-token"])
                ?: clanZaQr(telo, pot.substringAfterLast('/'), qrId)
                ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
            // Brez qr_id: clan je vpisal 6-mestno kodo naprave, ki se prijavlja (HubUsmerjevalnik.qrPoKodi).
            val koda = skrivnost.length == 6 && skrivnost.all { it in '0'..'9' }
            if (skrivnost.isEmpty() || qrId.isEmpty() && !koda) return napaka("qr_ne_obstaja")
            val (p, n) = if (pot.endsWith("/info")) qrPodatki(qrId, skrivnost) else odobriQr(qrId, skrivnost, odobril)
            if (p == null) return napaka(n)
            val z = podatki(p)
            if (pot.endsWith("/approve")) z.logicno("approved", true)
            return HubStreznik.Odgovor(200, z.toString())
        }
        "/cast/pair/qr/status" -> {
            val dokazQr = qrDokazZa(qrId, deviceId, prevzem)
            val (stanje, zeton) = prevzemiQr(qrId, deviceId, prevzem)
            if (stanje == "qr_ne_obstaja") return napaka(stanje)
            val z = JsonLahki.Zapis().logicno("approved", zeton != null)
            if (stanje == "caka") qrIzziv(qrId, deviceId, prevzem, (telo?.niz("pake_cb") ?: "").trim().take(128))?.let { (pa, ca) ->
                z.niz("pake_pa", HubUsmerjevalnik.bajteVHex(pa)).niz("pake_ca", HubUsmerjevalnik.bajteVHex(ca))
            }
            if (zeton != null) z.niz("token", zeton).niz("hub_id", IDENTITETA_HUBA).niz("fp", lastniOdtis)
            if (zeton != null && dokazQr.isNotEmpty()) z.niz("qr_dokaz", dokazQr)
            return HubStreznik.Odgovor(200, z.toString())
        }
        "/cast/pair/qr/join" -> {
            // Pridruzitev s QR kodo sredisca: skrivnost iz kode je dovolj (kot koda z zaslona).
            if (deviceId.isEmpty()) return HubStreznik.Odgovor(400, napakaJson("Manjka device_id.", "manjka_device_id"))
            if (qrId.isEmpty() || skrivnost.isEmpty()) return napaka("qr_ne_obstaja")
            val ime = (telo?.niz("name") ?: "").trim().take(NAJVEC_IMENA)
            val pubkey = (telo?.niz("pubkey") ?: "").trim()
            val platform = (telo?.nizAli("platform") ?: "").trim()
            val splet = izSpleta.get()
            val (zeton, n) = pridruzi(qrId, skrivnost, deviceId, ime, pubkey, platform, splet, (telo?.niz("proof") ?: "").trim())
            if (zeton == null) return napaka(n)
            val odziv = JsonLahki.Zapis().logicno("approved", true).niz("token", zeton)
                .niz("hub_id", lastniId).niz("fp", lastniOdtis)
            // Po golem HTTP kroga zaupanja ne vracamo (N-H1): spletni odjemalec ga ne rabi, ponarejen bi ga lahko podtaknil.
            if (!splet) {
                odziv.surovo("ring", krog.json())
                krog.lastniKljuc?.let { odziv.niz("hub_pubkey", it) }
            }
            return HubStreznik.Odgovor(200, odziv.toString())
        }
        "/cast/pair/qr/cancel" -> {
            return HubStreznik.Odgovor(200, JsonLahki.Zapis().logicno("cancelled", prekliciQr(qrId, deviceId, prevzem)).toString())
        }
        "/cast/pair/qr/odprto" -> {
            // Ali ta naprava ravno kaze 6-mestno kodo (»Poveži naprave«)? Naprava, kamor uporabnik kodo
            // vtipka, po tem izbere pravo sredisce - z Link Mesh ima Hub vsaka naprava. Koda sama ne gre ven.
            return HubStreznik.Odgovor(200, JsonLahki.Zapis().logicno("open", imaPovabilo()).toString())
        }
        "/cast/pair/qr/invite" -> {
            // »Poveži novo napravo« na napravi, ki je ze v Safeer Linku (npr. racunalnik): sredisce ustvari
            // enkratno kodo za pridruzitev, kot jo sicer pokaze na svojem zaslonu. Samo za napravo
            // Linka v krajevnem omrezju; povabilo clana, ki tu ni seznanjen, je brez podpisa sredisca (jePorok).
            val vabi = napravaZeZetona(zahteva.glave["x-safeer-token"])
                ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
            if (qrId.isNotEmpty()) prekliciPridruzitev(qrId)
            val (id, s, pin) = ustvariPridruzitev(vabi)
            return HubStreznik.Odgovor(200, JsonLahki.Zapis().niz("qr_id", id).niz("secret", s).niz("fp", lastniOdtis)
                .niz("pin", pin).niz("code", pin)
                .stevilo("expires_in_seconds", (PIN_VELJA_MS / 1000).toDouble())
                // Spletni odjemalec: naprava, ki pokaze kodo, jo zgradi kot http://<sredisce>:<web_port>/#...
                .stevilo("web_port", spletnaVrata.toDouble()).toString())
        }
        "/cast/pair/qr/invite/status" -> {
            napravaZeZetona(zahteva.glave["x-safeer-token"])
                ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
            val (caka, ime) = synchronized(kljucnica) {
                pocistiPridruzitve()
                (pridruzitve.containsKey(qrId)) to pridruzeni[qrId]
            }
            val z = JsonLahki.Zapis().logicno("pending", caka).logicno("joined", ime != null)
            if (ime != null) z.niz("name", ime)
            return HubStreznik.Odgovor(200, z.toString())
        }
        "/cast/pair/qr/invite/cancel" -> {
            napravaZeZetona(zahteva.glave["x-safeer-token"])
                ?: return HubStreznik.Odgovor(401, napakaJson("Naprava ni seznanjena.", "naprava_ni_seznanjena"))
            prekliciPridruzitev(qrId)
            return HubStreznik.Odgovor(200, JsonLahki.Zapis().logicno("cancelled", true).toString())
        }
    }
    return HubStreznik.Odgovor(404, napakaJson("Ni te poti.", "ni_poti"))
}
