package si.safeer.tv.cast

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Pregled 10. 11. 2026, najdba A: krog s sredisca (KrogNaprave.sprejmi -> zdruzi, varujUmike) z nepodpisanim novejsim
 * vnosom ne sme izbrisati umika; naprava, ki se po umiku vrne, zacne s praznim zapisom dovoljenj.
 */
private var preverb = 0

private fun preveri(opis: String, pogoj: Boolean) {
    check(pogoj) { "NAPAKA: $opis" }
    preverb++
}

private fun par(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
private fun javni(p: KeyPair): String = Base64.getEncoder().encodeToString(p.public.encoded)

private fun podpis(p: KeyPair, podatki: ByteArray): String {
    val s = Signature.getInstance("SHA256withECDSA")
    s.initSign(p.private)
    s.update(podatki)
    return Base64.getEncoder().encodeToString(s.sign())
}

/** Krog z enim vnosom, kot ga poslje sredisce; [podpisnik] = kljuc, s katerim je vnos podpisan (null = brez podpisa). */
private fun vnos(id: String, kljuc: String, dodano: Double, dodal: String, podpisnik: KeyPair? = null, platforma: String = "linux"): String {
    val z = JsonLahki.Zapis().niz("kljuc", kljuc).niz("ime", "Naprava").niz("platforma", platforma)
        .stevilo("dodano", dodano).niz("dodal", dodal)
    if (podpisnik != null) z.niz("podpis", podpis(podpisnik, KrogZaupanja.podatkiClana(id, kljuc, platforma, dodano, dodal)))
    return JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis().surovo(id, z.toString()).toString())
        .surovo("umiki", "{}").toString()
}

/** Zmoznosti naprave, kot jih izracuna Dostop: zapis, ki ne velja za umaknjeno napravo. */
private fun zmoznosti(zapis: Map<String, Set<DostopPravila.Zmoznost>>, krog: KrogZaupanja, jedro: String): Set<DostopPravila.Zmoznost> =
    DostopPravila.veljavne(zapis[jedro] ?: emptySet(), krog.jeUmaknjen(jedro))

/** Linux 27. 12. 2026: star nezaokrozen vpis z uro, ki prehiteva - po umiku enega imena drugo ime iste naprave ne sme ostati clan. */
private fun drugoImeGreZUmikom() {
    val nakljucje = java.util.Random(7); var ostalo = 0
    repeat(300) {
        val n = par(); val k = javni(n); val jedro = KrogZaupanja.idIzKljuca(k)
        val t = KrogZaupanja.zdaj() + 100 + nakljucje.nextDouble()
        val krog = KrogZaupanja()
        krog.zdruzi(vnos("$jedro-control", k, t, "hub")); krog.zdruzi(vnos("$jedro-os", k, t, "hub"))
        krog.umakni("$jedro-control", "hub")
        if (krog.jeClan("$jedro-os")) ostalo++
    }
    preveri("po umiku enega imena drugo ime iste naprave ni clan (ostalo $ostalo od 300)", ostalo == 0)
}

/** Varnostni pregled 27. 12. 2026: po odstranitvi clan z vnosom istega kljuca ne sme prepisati imena, ki ga uporabnik vidi v vprasanju. */
private fun imeOdstranjeneOstane() {
    val s = par(); val n = par(); val k = javni(n); val idS = KrogZaupanja.idIzKljuca(javni(s)); val id = KrogZaupanja.idIzKljuca(k)
    val krog = KrogZaupanja()
    krog.zdruzi(vnos(idS, javni(s), 1.0, idS, s))
    krog.zdruzi(vnos(id, k, 100.0, idS, s))
    krog.lastniKljuc = javni(s); krog.podpisnik = { podpis(s, it) }
    check(krog.umakni(id, idS, 200.0))
    val tuje = vnos(id, k, 100.0, "hub").replace("\"Naprava\"", "\"Tuje\",\"imenovano\":${KrogZaupanja.zdaj()}")
    krog.zdruzi(tuje, varujUmike = true, porok = { it == idS })
    val p = KrogZaupanja.Clan(id, k, "x", "linux", KrogZaupanja.zdaj(), "hub")
    preveri("odstranjene naprave vnos clana ne preimenuje", krog.znanaNaprava(p)?.ime == "Naprava")
}

private class Oder {
    val sredisce = par()
    val naprava = par()
    val krog = KrogZaupanja()
    val jedro = KrogZaupanja.idIzKljuca(javni(naprava))
    val id = "$jedro-control"
    /** Zapis dovoljenj te naprave (Dostop): jedro -> zmoznosti. */
    val zapis = HashMap<String, Set<DostopPravila.Zmoznost>>()

    init {
        // Krog s sredisca, kot ob prvi prijavi: sprejet brez podpisov (naprava kljucev se ne pozna).
        preveri("prvi krog s sredisca sprejmemo brez podpisov", krog.zdruzi(vnos("hub", javni(sredisce), 100.0, "hub"), varujUmike = true))
        preveri("nova naprava brez podpisa pride v krog", krog.zdruzi(vnos(id, javni(naprava), 100.0, "hub"), varujUmike = true))
        zapis[jedro] = DostopPravila.VSE_ZMOZNOSTI
        // Kot KrogNaprave.krog + Dostop.pocistiUmaknjene: umik zbrise zapis dovoljenj.
        krog.obSpremembi = { for (j in DostopPravila.umaknjenaJedra(zapis.keys.toList()) { krog.jeUmaknjen(it) }) zapis.remove(j) }
    }

    fun umakni() {
        preveri("pred umikom ima naprava odprte zmoznosti", zmoznosti(zapis, krog, jedro) == DostopPravila.VSE_ZMOZNOSTI)
        preveri("umik spremeni krog", krog.umakni(id, "hub", 200.0))
        preveri("po umiku je naprava umaknjena", krog.jeUmaknjen(id) && krog.jeUmaknjen(jedro))
        preveri("po umiku zmoznosti ni", zmoznosti(zapis, krog, jedro).isEmpty())
    }

    fun ostaneUmaknjena(opis: String) {
        preveri("$opis: naprava ostane umaknjena", krog.jeUmaknjen(id) && krog.jeUmaknjen(jedro) && krog.clanZaId(id) == null && krog.clanZaId(jedro) == null)
        preveri("$opis: zmoznosti ostanejo prazne", zmoznosti(zapis, krog, jedro).isEmpty())
    }
}

private fun nepodpisanVnosNeIzbriseUmika() {
    val o = Oder()
    o.umakni()
    preveri("nepodpisan novejsi vnos z istim kljucem ne spremeni kroga", !o.krog.zdruzi(vnos(o.id, javni(o.naprava), 300.0, "hub"), varujUmike = true, porok = { it == "hub" }))
    o.ostaneUmaknjena("nepodpisan novejsi vnos")
    o.krog.zdruzi(vnos(o.id, javni(par()), 300.0, "hub"), varujUmike = true, porok = { it == "hub" })
    o.ostaneUmaknjena("nepodpisan novejsi vnos z drugim kljucem")
    o.krog.zdruzi(vnos("${o.jedro}-os", javni(o.naprava), 50.0, "hub"), varujUmike = true, porok = { it == "hub" })
    o.ostaneUmaknjena("nepodpisan sorodnik z istim kljucem (starejsi cas)")
    o.krog.zdruzi(vnos("${o.jedro}-os", javni(o.naprava), 300.0, "hub"), varujUmike = true, porok = { it == "hub" })
    o.ostaneUmaknjena("nepodpisan sorodnik z istim kljucem (novejsi cas)")
    o.krog.zdruzi(vnos(o.id, javni(o.naprava), 300.0, o.id, o.naprava), varujUmike = true, porok = { it == "hub" })
    o.ostaneUmaknjena("vnos, ki ga podpise umaknjena naprava sama")
    val tujec = par()
    o.krog.zdruzi(vnos(o.id, javni(o.naprava), 300.0, "tujec", tujec), varujUmike = true, porok = { it == "hub" })
    o.ostaneUmaknjena("vnos s podpisom naprave, ki ni v krogu")
    o.krog.zdruzi(vnos(o.id, javni(o.naprava), 300.0, "hub", tujec), varujUmike = true, porok = { it == "hub" })
    o.ostaneUmaknjena("vnos s podpisom napacnega kljuca v imenu sredisca")
    // Podpis sredisca za drug cas ne velja za ta vnos (podpis veze cas).
    val starPodpis = podpis(o.sredisce, KrogZaupanja.podatkiClana(o.id, javni(o.naprava), "linux", 100.0, "hub"))
    val ponovljen = JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis().surovo(o.id, JsonLahki.Zapis()
        .niz("kljuc", javni(o.naprava)).niz("ime", "Naprava").niz("platforma", "linux").stevilo("dodano", 300.0).niz("dodal", "hub")
        .niz("podpis", starPodpis).toString()).toString()).toString()
    o.krog.zdruzi(ponovljen, varujUmike = true, porok = { it == "hub" })
    o.ostaneUmaknjena("star podpis sredisca z novejsim casom")
}

private fun podpisanVnosVrneNapravoBrezDovoljenj() {
    val o = Oder()
    o.umakni()
    preveri("veljaven podpisan vnos sredisca se sprejme", o.krog.zdruzi(vnos(o.id, javni(o.naprava), 300.0, "hub", o.sredisce), varujUmike = true, porok = { it == "hub" }))
    preveri("naprava je spet clan kroga", !o.krog.jeUmaknjen(o.id) && o.krog.clanZaId(o.id) != null)
    preveri("po vrnitvi zacne s praznim zapisom dovoljenj", zmoznosti(o.zapis, o.krog, o.jedro).isEmpty() && o.jedro !in o.zapis)
}

private fun drugoOstaneKotPrej() {
    val o = Oder()
    // Naprava, ki ni umaknjena: nov nepodpisan vnos (starejsa sredisca ne podpisujejo) gre skozi kot prej.
    preveri("novejsi nepodpisan vnos neumaknjene naprave se sprejme", o.krog.zdruzi(vnos(o.id, javni(o.naprava), 150.0, "hub"), varujUmike = true))
    preveri("nepodpisana nova naprava se sprejme", o.krog.zdruzi(vnos("tablica", javni(par()), 120.0, "hub"), varujUmike = true))
    // Umik s sredisca brez podpisa ne velja vec (lastnik 27. 12. 2026: drugo napravo odstrani samo naprava s polnim dostopom).
    val umik = JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", "{}").surovo("umiki", JsonLahki.Zapis().surovo("tablica",
        JsonLahki.Zapis().stevilo("umaknjeno", 400.0).niz("umaknil", "hub").toString()).toString()).toString()
    preveri("nepodpisan umik s sredisca ne velja", !o.krog.zdruzi(umik, varujUmike = true, porok = { true }) && !o.krog.jeUmaknjen("tablica"))
    // Vnos, starejsi od umika, naprave ne vrne in podpisa ne potrebuje.
    o.umakni()
    o.krog.zdruzi(vnos(o.id, javni(o.naprava), 150.0, "hub"), varujUmike = true)
    o.ostaneUmaknjena("vnos, starejsi od umika")

    // Sosedje (preveriPodpise): vnos z istim kljucem prej ni potreboval podpisa - umaknjene naprave ne vrne vec.
    val s = Oder()
    s.umakni()
    s.krog.zdruzi(vnos(s.id, javni(s.naprava), 300.0, "hub"), obvesti = false, preveriPodpise = true)
    s.ostaneUmaknjena("sosed z nepodpisanim novejsim vnosom")
    preveri("sosed s podpisanim vnosom sredisca napravo vrne",
        s.krog.zdruzi(vnos(s.id, javni(s.naprava), 300.0, "hub", s.sredisce), obvesti = false, preveriPodpise = true, porok = { it == "hub" }) && !s.krog.jeUmaknjen(s.id))

    // Umaknjen je samo star id naprave, njen kljuc ima se veljaven vnos: nov sorodnik nicesar ne vrne in gre skozi.
    val d = Oder()
    d.krog.zdruzi(vnos("stari-id", javni(d.naprava), 90.0, "hub"), varujUmike = true)
    d.krog.umakni("stari-id", "hub", 200.0)
    preveri("sorodnik naprave z veljavnim vnosom se sprejme brez podpisa",
        d.krog.zdruzi(vnos("${d.jedro}-os", javni(d.naprava), 250.0, "hub"), varujUmike = true) && d.krog.clan("${d.jedro}-os") != null)
    preveri("umaknjeni stari id ostane umaknjen", d.krog.jeUmaknjen("stari-id"))
    // Naprava svojega umaknjenega id-ja ne vrne sama s podpisom svojega drugega (veljavnega) id-ja.
    d.krog.zdruzi(vnos("stari-id", javni(d.naprava), 300.0, "${d.jedro}-os", d.naprava), varujUmike = true)
    preveri("vnos s podpisom istega kljuca umaknjenega id-ja ne vrne", d.krog.jeUmaknjen("stari-id"))

    // Podpisnik (novo sredisce) in vrnjena naprava v ISTEM krogu: vrstni red vnosov ne odloca.
    val v = Oder()
    v.umakni()
    val novo = par()
    val idNovega = "zz-novo-sredisce"
    fun zapisVnosa(id: String, kljuc: String, dodano: Double, dodal: String, podpisnik: java.security.KeyPair?): String {
        val z = JsonLahki.Zapis().niz("kljuc", kljuc).niz("ime", "Naprava").niz("platforma", "linux").stevilo("dodano", dodano).niz("dodal", dodal)
        if (podpisnik != null) z.niz("podpis", podpis(podpisnik, KrogZaupanja.podatkiClana(id, kljuc, "linux", dodano, dodal)))
        return z.toString()
    }
    val skupaj = JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", JsonLahki.Zapis()
        .surovo(v.id, zapisVnosa(v.id, javni(v.naprava), 300.0, idNovega, novo))
        .surovo(idNovega, zapisVnosa(idNovega, javni(novo), 250.0, "hub", null)).toString()).toString()
    v.krog.zdruzi(skupaj, varujUmike = true, porok = { it == idNovega })
    preveri("sredisce iz istega kroga pravice se nima (velja stanje pred zdruzevanjem)", v.krog.jeClan(idNovega) && v.krog.jeUmaknjen(v.id))
    preveri("ko poln dostop ima, vrnitev velja", v.krog.zdruzi(skupaj, varujUmike = true, porok = { it == idNovega }) && !v.krog.jeUmaknjen(v.id))

    // Shranjen krog ob zagonu (brez varovala) se nalozi kot prej: vnos, novejsi od umika, je veljaven.
    val shranjen = KrogZaupanja()
    shranjen.zdruzi(vnos("a", javni(par()), 100.0, "hub"), obvesti = false)
    shranjen.umakni("a", "hub", 200.0)
    preveri("brez varovala (shramba) novejsi vnos napravo vrne", shranjen.zdruzi(vnos("a", javni(par()), 300.0, "hub"), obvesti = false) && !shranjen.jeUmaknjen("a"))
}

private fun krogSamoOdSredisca(izvorna: String) {
    preveri("trust.update brez posiljatelja je od sredisca", KrogZaupanja.krogOdSredisca(null) && KrogZaupanja.krogOdSredisca(""))
    preveri("trust.update s posiljateljem (mesh.route) ni od sredisca", !KrogZaupanja.krogOdSredisca("n-0123456789abcdef-control"))
    preveri("umaknjena jedra: samo umaknjena", DostopPravila.umaknjenaJedra(listOf("a", "b", "c")) { it == "b" } == setOf("b"))
    if (izvorna.isEmpty()) return
    fun vir(pot: String) = java.io.File(izvorna, pot).readText()
    preveri("KrogNaprave.sprejmi varuje umike", vir("si/safeer/tv/cast/KrogNaprave.kt").contains("zdruzi(json, varujUmike = true, oznaka = oznaka, zaseden = { imaPravice(context, it) }, porok = { imaPolnDostop(context, it) })"))
    preveri("Dostop ob spremembi kroga zbrise zapis umaknjenih",
        vir("si/safeer/tv/cast/DostopShramba.kt").contains("KrogNaprave.obSpremembiKroga(\"dostop\") { c -> pocistiUmaknjene(c) }"))
    for (pot in listOf("si/safeer/tv/cast/CastReceiverService.kt", "si/safeer/tv/os/LinkOdjemalec.kt"))
        preveri("$pot: trust.update samo od sredisca", vir(pot).substringAfter("\"trust.update\"").substringBefore("KrogNaprave.sprejmi").contains("krogOdSredisca("))
}

/** Porocitev polnega dostopa (21. 11. 2026): vnosZPodpisom pove, ali je vnos res podpisal clan, ki ga navaja kot »dodal«. */
private fun porostvoPoPodpisu() {
    val a = par(); val lina = par(); val tujec = par()
    val idA = "${KrogZaupanja.idIzKljuca(javni(a))}-control"
    val idLina = "${KrogZaupanja.idIzKljuca(javni(lina))}-control"
    val krog = KrogZaupanja()
    krog.zdruzi(vnos(idA, javni(a), 100.0, "hub"), varujUmike = true)
    // Lino vpise naprava A in vnos podpise s svojim kljucem.
    krog.zdruzi(vnos(idLina, javni(lina), 200.0, idA, a), varujUmike = true)
    val v = krog.vnosZPodpisom(idLina)
    preveri("vnos Line: porok je naprava A in podpis velja", v != null && v.first == idA && v.second)
    // Tuj podpis v imenu A ne velja (krog vnosa z neveljavnim podpisom ne sprejme ali ga oznaci kot nepodpisanega).
    val krog2 = KrogZaupanja()
    krog2.zdruzi(vnos(idA, javni(a), 100.0, "hub"), varujUmike = true)
    krog2.zdruzi(vnos(idLina, javni(lina), 200.0, idA, tujec), varujUmike = true)
    val v2 = krog2.vnosZPodpisom(idLina)
    preveri("tuj podpis v imenu naprave A ni dokaz porostva", v2 == null || !v2.second)
    // Brez podpisa ni porostva.
    val krog3 = KrogZaupanja()
    krog3.zdruzi(vnos(idA, javni(a), 100.0, "hub"), varujUmike = true)
    krog3.zdruzi(vnos(idLina, javni(lina), 200.0, idA), varujUmike = true)
    val v3 = krog3.vnosZPodpisom(idLina)
    preveri("vnos brez podpisa ni dokaz porostva", v3 == null || !v3.second)
    // Umik Line prekine porostvo.
    krog.umakni(idLina, idA, 300.0)
    preveri("umaknjena Lina nima vnosa", krog.vnosZPodpisom(idLina) == null)
    // Neznan clan.
    preveri("neznana naprava nima vnosa", krog.vnosZPodpisom("n-0000000000000000") == null)
}

/** Prenos iz link_krog.py (pregled 16. 12. 2026): cas iz kroga je koncno nenegativno stevilo; umik uide samo potrjenemu `dodano`. */
private fun casInUmikPopravki() {
    val k = par()
    val kljucK = javni(k)
    val u = par()
    val idU = KrogZaupanja.idIzKljuca(javni(u))
    fun surovVnos(id: String, dodano: String): String =
        """{"v":1,"clani":{"$id":{"kljuc":"$kljucK","ime":"N","platforma":"linux","dodano":$dodano,"dodal":"hub"}},"umiki":{}}"""
    fun surovUmik(id: String, ob: String): String =
        """{"v":1,"clani":{},"umiki":{"$id":{"umaknjeno":$ob,"umaknil":"$idU","podpis":"${podpis(u, KrogZaupanja.podatkiUmika(id, ob.toDouble(), idU))}"}}}"""
    // Umik podpise naprava s polnim dostopom (lastnik 27. 12. 2026).
    fun KrogZaupanja.umik(id: String, ob: String, poln: String = "") { zdruzi(vnos(idU, javni(u), 1.0, "hub"), varujUmike = true); zdruzi(surovUmik(id, ob), varujUmike = true, porok = { it == idU || it == poln }) }
    // Neskoncen ali negativen cas: vnos se preskoci.
    val c1 = KrogZaupanja()
    preveri("dodano = neskoncno preskoceno", !c1.zdruzi(surovVnos("x", "1e999"), varujUmike = true) && c1.clan("x") == null)
    preveri("dodano nad mejo (2e12) preskoceno", !c1.zdruzi(surovVnos("x", "2e12"), varujUmike = true) && c1.clan("x") == null)
    preveri("dodano < 0 preskoceno", !c1.zdruzi(surovVnos("x", "-5"), varujUmike = true) && c1.clan("x") == null)
    // Umik z neskoncnim ali negativnim casom ne zaklene naprave.
    c1.zdruzi(surovVnos("x", "100"), varujUmike = true)
    c1.umik("x", "1e999")
    c1.umik("x", "-1")
    preveri("umik z neskoncnim/negativnim casom ne velja", !c1.jeUmaknjen("x") && c1.clan("x") != null)
    preveri("umakni z NaN ne velja", !c1.umakni("x", "hub", Double.NaN) && c1.clan("x") != null)
    preveri("preimenuj z NaN ne velja", !c1.preimenuj("x", "Novo", Double.NaN))

    // Potrjen vpis (podpisal drug clan): umik ob >= dodano + eps tudi pri velikem `dodano` (pod mejo 1e12).
    val a = par(); val lina = par()
    val idA = "${KrogZaupanja.idIzKljuca(javni(a))}-control"
    val idLina = "${KrogZaupanja.idIzKljuca(javni(lina))}-control"
    val c2 = KrogZaupanja()
    c2.zdruzi(vnos(idA, javni(a), 100.0, "hub"), varujUmike = true)
    c2.zdruzi(vnos(idLina, javni(lina), KrogZaupanja.zdaj() + 100.0, idA, a), varujUmike = true)
    preveri("potrjen vnos z velikim dodano je clan", c2.clan(idLina) != null)
    preveri("umakni vrne true in naprave ni vec", c2.umakni(idLina, idA, 300.0) && c2.clan(idLina) == null && c2.jeUmaknjen(idLina))

    // Cikel dodaj - umakni - znova dvakrat: nepotrjen cas (nad polovico meje) ne pripelje do meje, potrjen vpis se vrne.
    val c6 = KrogZaupanja()
    c6.zdruzi(vnos(idA, javni(a), 100.0, "hub"), varujUmike = true)
    var cikel = 1000.0
    for (krog in 1..2) {
        c6.zdruzi(vnos(idLina, javni(lina), cikel, idA, a), varujUmike = true, porok = { it == idA })
        preveri("cikel $krog: clan po vnosu", c6.clan(idLina) != null)
        preveri("cikel $krog: umik uspe", c6.umakni(idLina, idA, cikel + 1.0) && c6.clan(idLina) == null)
        cikel += 10.0
    }
    val c7 = KrogZaupanja()
    c7.zdruzi(vnos("d", javni(par()), KrogZaupanja.zdaj() + 100.0, "hub"), varujUmike = true)
    preveri("nepotrjen cas v prihodnosti: umik uspe", c7.umakni("d", "hub", 300.0) && c7.clan("d") == null)

    // Nepotrjen `dodano` umiku ne uide: umakni ga zniza pod umik.
    val c3 = KrogZaupanja()
    c3.zdruzi(vnos("b", javni(par()), 1.0e9, "hub"), varujUmike = true)
    preveri("nepotrjen vnos: umakni z manjsim casom vrne true in naprave ni vec", c3.umakni("b", "hub", 200.0) && c3.clan("b") == null)

    // Zdruzitev: umik, starejsi od nepotrjenega `dodano`, velja; od potrjenega ne.
    val c4 = KrogZaupanja()
    c4.zdruzi(vnos("c", javni(par()), 1000.0, "hub"), varujUmike = true)
    c4.umik("c", "500")
    preveri("zdruzitev: umik pred nepotrjenim dodano velja", c4.jeUmaknjen("c") && c4.clan("c") == null)
    for (poln in listOf(idA, "")) {
    val c5 = KrogZaupanja()
    c5.zdruzi(vnos(idA, javni(a), 100.0, "hub"), varujUmike = true)
    c5.zdruzi(vnos(idLina, javni(lina), 200.0, idA, a), varujUmike = true)
    c5.umik(idLina, "150", poln)
    preveri("zdruzitev: umik pred potrjenim dodano velja samo, ce podpisnik vnosa nima polnega dostopa", c5.jeUmaknjen(idLina) == poln.isEmpty())
    }
}

fun main(args: Array<String>) {
    nepodpisanVnosNeIzbriseUmika()
    podpisanVnosVrneNapravoBrezDovoljenj()
    drugoOstaneKotPrej()
    porostvoPoPodpisu()
    casInUmikPopravki()
    krogSamoOdSredisca(args.firstOrNull().orEmpty())
    drugoImeGreZUmikom()
    imeOdstranjeneOstane()
    println("KrogUmikTest: OK ($preverb preverb)")
}
