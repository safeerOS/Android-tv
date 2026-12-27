package si.safeer.tv.cast

import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Lastnik 26. 12. 2026: naprava, ki je v krogu prenosnika, mora biti vidna tudi na televizorju. Televizor z novo identiteto je od
 * sosedov sprejel samo vnose s preverljivim podpisom; veriga (racunalnik <- telefon <- star vnos brez podpisa) se je pretrgala.
 */
private var preverb = 0
private fun preveri(opis: String, pogoj: Boolean) { check(pogoj) { "NAPAKA: $opis" }; preverb++ }

private class N(pripona: String = "") {
    val par: KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val kljuc: String = Base64.getEncoder().encodeToString(par.public.encoded)
    val jedro = KrogZaupanja.idIzKljuca(kljuc)
    val id = jedro + pripona
}

private class V(val id: String, val kljuc: String, val dodano: Double, val dodal: String, val podpisnik: N? = null)

private fun krog(vararg vnosi: V, umiki: Map<String, Double> = emptyMap()): String {
    val c = JsonLahki.Zapis()
    for (v in vnosi) {
        val z = JsonLahki.Zapis().niz("kljuc", v.kljuc).niz("ime", "Naprava").niz("platforma", "linux").stevilo("dodano", v.dodano).niz("dodal", v.dodal)
        v.podpisnik?.let { p ->
            val s = Signature.getInstance("SHA256withECDSA")
            s.initSign(p.par.private)
            s.update(KrogZaupanja.podatkiClana(v.id, v.kljuc, "linux", v.dodano, v.dodal))
            z.niz("podpis", Base64.getEncoder().encodeToString(s.sign()))
        }
        c.surovo(v.id, z.toString())
    }
    val u = JsonLahki.Zapis()
    for ((id, ob) in umiki) u.surovo(id, JsonLahki.Zapis().stevilo("umaknjeno", ob).niz("umaknil", "neznan").toString())
    return JsonLahki.Zapis().stevilo("v", 1.0).surovo("clani", c.toString()).surovo("umiki", u.toString()).toString()
}

private val tv = N()
private val sosed = N()
private fun televizor() = KrogZaupanja().also { it.zdruzi(krog(V(tv.id, tv.kljuc, 100.0, tv.id), V(sosed.id, sosed.kljuc, 100.0, tv.id))) }
private fun KrogZaupanja.odSoseda(json: String, jamci: Boolean = true) = zdruzi(json, obvesti = false, preveriPodpise = true, sosedJamci = jamci)

/** Lastnik 27. 12. 2026: vrnitev, ki jo podpise clan brez polnega dostopa, je predlog; velja, ko jo potrdi naprava s polnim dostopom. */
private fun potrditevVrnitve() {
    val poln = N(); val h = N(); val x = N(); val jaz = N()
    fun osnova(n: N) = KrogZaupanja().also { k -> k.zdruzi(krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(h.id, h.kljuc, 1.0, poln.id), V(jaz.id, jaz.kljuc, 1.0, poln.id)))
        k.lastniKljuc = n.kljuc; k.podpisnik = { b -> podpisi(n, b) } }
    val vnos = krog(V("tv-x", x.kljuc, 5.0, poln.id, poln)); val ime = samoUmik("umiki", "tv-x", "100", poln)
    val oba = krog(V(x.id, x.kljuc, 5.0, poln.id, poln)); val kljuc = samoUmik("umiki", x.id, "100", poln)
    for (sredisce in listOf(false, true)) for ((clanica, umik) in listOf(vnos to ime, oba to kljuc)) for (id in listOf(x.id, "tv-x")) {
        val nazaj = krog(V(id, x.kljuc, 200.0, h.id, h)); val kje = "sredisce $sredisce, ${if (umik == ime) "ime" else "kljuc"}, ${if (id == x.id) "id" else "staro ime"}"
        val predlogi = ArrayList<KrogZaupanja.Clan>()
        fun KrogZaupanja.od(j: String) = apply { zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == poln.id }) }
        fun KrogZaupanja.ima() = jeClan(x.id) || jeClan("tv-x")
        val pri = osnova(poln).also { it.obPredlogu = { p -> predlogi += p } }.od(clanica).od(umik).od(nazaj)
        val tretji = osnova(jaz).od(clanica).od(umik).od(nazaj)
        preveri("predlog pride enkrat in o clanstvu ne odloca ($kje)", predlogi.map { it.kljuc } == listOf(x.kljuc) && !pri.ima() && !tretji.ima())
        preveri("predlog ne gre v zapis kroga ($kje)", pri.json() == osnova(poln).od(clanica).od(umik).od(nazaj).json())
        val navaden = osnova(h).od(clanica).od(umik).also { check(it.potrdiVrnitev(predlogi[0]) && it.ima()) }
        preveri("potrditev naprave brez polnega dostopa drugje ne velja ($kje)", !tretji.od(navaden.json()).ima())
        preveri("potrditev s polnim dostopom velja povsod ($kje)", pri.potrdiVrnitev(predlogi[0]) && pri.ima() && tretji.od(pri.json()).ima())
        predlogi.clear(); pri.od(nazaj); preveri("vrnjena naprava ni vec predlog ($kje)", predlogi.isEmpty() && pri.ima())
        val pozneje = osnova(poln).od(clanica).od(umik).od(nazaj).od(samoUmik("umiki", if (umik == ime) "tv-x" else x.id, "250", poln))
        preveri("novejsa odstranitev predlog razveljavi ($kje)", !pozneje.potrdiVrnitev(KrogZaupanja.Clan(id, x.kljuc, "x", "linux", 200.0, h.id)) && !pozneje.ima())
    }
    // Podpisan cas je na celo ms: podpis in zapis bi polovico zaokrozila razlicno (tudi odstranitev in odhod).
    for (i in 0 until 40) {
        val ob = 1.79e9 + i * 1.0137 + 0.0005; val p = osnova(poln).also { it.zdruzi(oba); it.umakni(x.id, poln.id, ob) }
        check(p.jeOdstranjena(x.id) || p.jeUmaknjen(x.id)); val drugi = osnova(jaz).also { it.zdruzi(oba); it.zdruzi(p.json(), preveriPodpise = true, porok = { it == poln.id }) }
        preveri("podpis odstranitve velja po zapisu ($i)", !drugi.jeClan(x.id))
        val y = N(); val q = osnova(poln).also { it.dodaj(KrogZaupanja.Clan(y.id, y.kljuc, "y", "linux", ob, poln.id)) }
        preveri("podpis vnosa velja po zapisu ($i)", osnova(jaz).also { it.zdruzi(q.json(), preveriPodpise = true) }.jeClan(y.id))
    }
    // trust.proposal: umiki se prezrejo, drugi vnosi ne pridejo zraven, prevelik se zavrze (pogoji seje za Linux 27. 12. 2026).
    fun odstranjen() = osnova(jaz).also { for (j in listOf(oba, kljuc)) it.zdruzi(j, preveriPodpise = true, porok = { i -> i == poln.id }); check(it.jeOdstranjena(x.id)) }
    val nova = N(); val potrjena = krog(V(x.id, x.kljuc, 300.0, poln.id, poln), V(nova.id, nova.kljuc, 300.0, poln.id, poln))
    val zUmiki = potrjena.dropLast(1).replace(Regex(",?\"umiki\":\\{\\}"), "") + ""","umiki":{"${h.id}":${JsonLahki.objekt(samoUmik("umiki", h.id, "400", poln))!!.objekt("umiki")!!.surovo(h.id)}}}"""
    check(JsonLahki.objekt(zUmiki)?.objekt("umiki")?.ima(h.id) == true && osnova(jaz).also { it.zdruzi(zUmiki, preveriPodpise = true, porok = { i -> i == poln.id }) }.let { !it.jeClan(h.id) && it.jeClan(nova.id) })
    val pr = odstranjen().also { it.sprejmiPredlog(zUmiki) { i -> i == poln.id } }
    preveri("iz predloga pride samo potrjena vrnitev", pr.jeClan(x.id) && pr.jeClan(h.id) && !pr.jeClan(nova.id))
    preveri("prevelik predlog se zavrze", !odstranjen().also { it.sprejmiPredlog(potrjena + " ".repeat(200_000)) { i -> i == poln.id } }.jeClan(x.id))
    val pripone = krog(*Array(300) { V("${x.id}-$it", x.kljuc, 300.0, poln.id, poln) })
    preveri("pripone id-ja ne prinesejo neomejeno vnosov", odstranjen().also { it.zdruziVrnitve(pripone) { i -> i == poln.id } }.clani().count { it.kljuc == x.kljuc } in 1..64)
    preveri("krog in predlog s posiljateljem nista od sredisca", !KrogZaupanja.krogOdSredisca(h.id) && KrogZaupanja.krogOdSredisca(null))
    // Predlog pod starim imenom druge naprave: potrditev je ne izrine (pregled 27. 12. 2026).
    val a = N(); val clanA = krog(V("tv-a", a.kljuc, 5.0, poln.id, poln)); val tuje = ArrayList<KrogZaupanja.Clan>()
    val kraja = osnova(poln).also { it.obPredlogu = { p -> tuje += p } }
    for (j in listOf(clanA, oba, kljuc, krog(V("tv-a", x.kljuc, 200.0, h.id, h)))) kraja.zdruzi(j, preveriPodpise = true, porok = { it == poln.id })
    for (p in tuje.toList()) kraja.potrdiVrnitev(p)
    preveri("potrditev ne izrine naprave s tem imenom", tuje.size == 1 && kraja.clan("tv-a")?.kljuc == a.kljuc && kraja.jeClan(x.id))
    // Predlagatelj, ki medtem ni vec clan, nima vec predloga.
    val brezH = osnova(poln); for (j in listOf(oba, kljuc)) brezH.zdruzi(j, preveriPodpise = true, porok = { it == poln.id })
    val predlogH = KrogZaupanja.Clan(x.id, x.kljuc, "Lazno ime", "linux", 200.0, h.id); val prej = brezH.cakaPotrditev(predlogH); brezH.umakni(h.id, poln.id)
    preveri("predlog odstranjenega predlagatelja ne velja", prej && !brezH.cakaPotrditev(predlogH) && !brezH.potrdiVrnitev(predlogH))
    // Ura potrjevalca zaostaja: odstranitev je v njegovi prihodnosti, potrditev mora vseeno priti za njo (Linux seja 27. 12. 2026).
    for (naprej in List(12) { 200.0 + it * 0.013 } + 1100.0) {
        val ob = KrogZaupanja.zdaj() + naprej
        val umik = samoUmik("umiki", x.id, String.format(java.util.Locale.ROOT, "%.3f", ob), poln)
        val (p, drugi) = listOf(poln, jaz).map { n ->
            val k = osnova(n)
            for (j in listOf(oba, umik)) k.zdruzi(j, preveriPodpise = true, porok = { it == poln.id })
            check(k.jeOdstranjena(x.id)); k
        }
        val izid = p.potrdiVrnitev(KrogZaupanja.Clan(x.id, x.kljuc, "x", "linux", ob + 1, h.id))
        drugi.zdruzi(p.json(), preveriPodpise = true, porok = { it == poln.id })
        preveri("potrditev z uro, ki zaostaja $naprej s, pove resnico", izid == p.jeClan(x.id) && izid == drugi.jeClan(x.id) && (izid || naprej > 300))
    }
    // Odjava ni odstranitev: naprava, ki je odsla sama, se vrne brez vprasanja.
    var vprasano = 0
    val k = osnova(poln).also { it.obPredlogu = { vprasano++ } }
    for (j in listOf(oba, samoUmik("umiki", x.id, "100", x), krog(V(x.id, x.kljuc, 200.0, h.id, h)))) k.zdruzi(j, preveriPodpise = true, porok = { it == poln.id })
    preveri("po lastni odjavi ni vprasanja", vprasano == 0 && k.jeClan(x.id))
}

fun main(args: Array<String>) {
    potrditevVrnitve()
    val telefon = N(); val racunalnik = N("-control"); val stariTv = N(); val n = N()
    // Vrstni red namenoma obrnjen: podpisnik pride za vnosom, ki ga je podpisal.
    val veriga = krog(V(racunalnik.id, racunalnik.kljuc, 60.0, telefon.id, telefon),
        V(telefon.id, telefon.kljuc, 50.0, "${telefon.id}-os", telefon), V("${telefon.id}-os", telefon.kljuc, 40.0, stariTv.id))
    val k = televizor()
    preveri("krog soseda s polnim dostopom prinese telefon in racunalnik", k.odSoseda(veriga) && k.jeClan(telefon.id) && k.jeClan(racunalnik.id))
    preveri("ponovljeno sporocilo ne spremeni nicesar", !k.odSoseda(veriga))
    preveri("podpisan vnos ohrani poroka", k.vnosZPodpisom(racunalnik.id) == telefon.id to true)
    val brez = televizor()
    preveri("sosed brez polnega dostopa ne jamci", !brez.odSoseda(veriga, jamci = false) && !brez.jeClan(telefon.id) && !brez.jeClan(racunalnik.id))

    // Nepodpisan vnos: clan brez poroka in brez dodajalca (dodajalec s starejso razlicico bi ga pri sebi podpisal).
    val p = televizor().also { x ->
        x.lastniKljuc = tv.kljuc
        x.podpisnik = { b -> Signature.getInstance("SHA256withECDSA").run { initSign(tv.par.private); update(b); Base64.getEncoder().encodeToString(sign()) } }
    }
    preveri("vnos, pripisan nam, je clan", p.odSoseda(krog(V(n.id, n.kljuc, 50.0, tv.id))) && p.jeClan(n.id))
    p.podpisiLastne()
    preveri("vnosa, pripisanega nam, ne podpisemo", p.clan(n.id)!!.podpis.isEmpty() && p.clan(n.id)!!.dodal.isEmpty() && !p.vnosZPodpisom(n.id)!!.second)
    preveri("nepodpisan clan ne podeduje dostopa", !DostopPravila.poroceno(n.id, p.vnosZPodpisom(n.id)!!.first, false, false, setOf(sosed.id, tv.id)))

    // Podtikanje.
    val t = televizor()
    preveri("id drugega kljuca zavrnjen", !t.odSoseda(krog(V(N().id, n.kljuc, 50.0, stariTv.id))))
    preveri("id, ki ni iz kljuca, zavrnjen", !t.odSoseda(krog(V("tablica", n.kljuc, 50.0, stariTv.id))))
    preveri("napacen podpis v imenu znanega clana zavrnjen", !t.odSoseda(krog(V(n.id, n.kljuc, 50.0, sosed.id, n))) && !t.jeClan(n.id))
    preveri("napacen podpis zavrnjen tudi, ce podpisnik pride za njim", televizor().let {
        it.odSoseda(krog(V(n.id, n.kljuc, 50.0, telefon.id, n), V(telefon.id, telefon.kljuc, 40.0, stariTv.id)))
        !it.jeClan(n.id) && it.jeClan(telefon.id) })
    preveri("drug kljuc znanega clana zavrnjen", !t.odSoseda(krog(V(sosed.id, n.kljuc, 900.0, stariTv.id))) && t.clan(sosed.id)!!.kljuc == sosed.kljuc)

    // Umik: jamstvo ne vrne umaknjene naprave pod nobenim id-jem in z nobenim casom.
    for (cas in listOf(50.0, 900.0)) for (id in listOf(n.id, "${n.id}-os")) {
        val u = televizor()
        u.odSoseda(krog(V(id, n.kljuc, cas, stariTv.id), umiki = mapOf(n.id to 70.0)))
        preveri("umaknjena pri sosedu ($id, $cas)", u.clanZaId(n.id) == null && !u.jeClan(id))
        val nas = televizor()
        nas.zdruzi(krog(umiki = mapOf(n.id to 70.0)))
        nas.odSoseda(krog(V(id, n.kljuc, cas, stariTv.id)))
        preveri("umaknjena pri nas, vnosa clana nimamo ($id, $cas)", nas.clanZaId(n.id) == null && !nas.jeClan(id))
        val znana = televizor().also { it.odSoseda(krog(V(n.id, n.kljuc, 40.0, stariTv.id))); it.umakni(n.id, tv.id, 70.0) }
        znana.odSoseda(krog(V(id, n.kljuc, cas, stariTv.id)))
        preveri("umaknjena pri nas po clanstvu ($id, $cas)", znana.clanZaId(n.id) == null && !znana.jeClan(id))
    }
    val stariId = televizor().also { it.odSoseda(krog(V("stari-id", n.kljuc, 50.0, stariTv.id), V(n.id, n.kljuc, 90.0, stariTv.id), umiki = mapOf("stari-id" to 70.0))) }
    preveri("kljuc, umaknjen pri sosedu pod starim id-jem, zavrnjen", stariId.clanZaId(n.id) == null)

    // Star id: clan mu s svojim podpisom ne zamenja kljuca; sme samo naprava s polnim dostopom. Dosedanji kljuc ga ne sme (pregled
    // Linuxa 26. 12. 2026): clan bi pod svojim starim id-jem vpisal tuj javni kljuc in s svojo sejo dobil pravice njegovega lastnika.
    val prej = N(); val potem = N()
    fun zamenjava(dodal: String, podpisnik: N, porok: String = "", jamci: Boolean = false) = televizor().let {
        it.dodaj(KrogZaupanja.Clan("tablica", prej.kljuc, "T", "tablet", 60.0, tv.id))
        it.zdruzi(krog(V("tablica", potem.kljuc, 90.0, dodal, podpisnik)), preveriPodpise = true, sosedJamci = jamci, porok = { d -> d == porok })
        it.clan("tablica")!!.kljuc == potem.kljuc }
    preveri("clan ne zamenja kljuca starega id-ja", !zamenjava(sosed.id, sosed))
    preveri("tudi prek soseda s polnim dostopom ne", !zamenjava(sosed.id, sosed, jamci = true))
    preveri("naprava s polnim dostopom ga zamenja", zamenjava(sosed.id, sosed, porok = sosed.id))
    preveri("lastnik starega kljuca ga ne zamenja s tujim", !zamenjava("tablica", prej))
    // Sredisce, na katero smo povezani kot odjemalec (tudi izvoljen clan): enako pravilo, z ali brez podpisa.
    fun odSredisca(dodal: String, podpisnik: N?, porok: String = "") = televizor().let {
        it.dodaj(KrogZaupanja.Clan("tablica", prej.kljuc, "T", "tablet", 60.0, tv.id))
        it.zdruzi(krog(V("tablica", potem.kljuc, 90.0, dodal, podpisnik)), varujUmike = true, porok = { d -> d == porok })
        it.clan("tablica")!!.kljuc == potem.kljuc }
    preveri("sredisce brez polnega dostopa ne zamenja kljuca", !odSredisca(sosed.id, null) && !odSredisca(sosed.id, sosed))
    preveri("ime poroka brez podpisa ni dovolj", !odSredisca(sosed.id, null, porok = sosed.id))
    preveri("podpis poroka je", odSredisca(sosed.id, sosed, porok = sosed.id))
    preveri("podpis dosedanjega kljuca ni, tudi prek sredisca", !odSredisca("tablica", prej))
    // Vprasanji o zasedenosti in poroku ne smeta teci pod zaklepom kroga (mrtva zanka z usmerjevalnikom).
    televizor().let { k ->
        var prosto = 0; var vprasanj = 0
        fun krogOdgovori(): Boolean { val t = Thread { k.clani() }; t.isDaemon = true; t.start(); t.join(3000); return !t.isAlive }
        k.zdruzi(krog(V("tablica", n.kljuc, 90.0, sosed.id, sosed)), preveriPodpise = true,
            zaseden = { vprasanj++; if (krogOdgovori()) prosto++; false }, porok = { vprasanj++; if (krogOdgovori()) prosto++; false })
        preveri("krog med vprasanjem odgovarja drugim nitim ($prosto od $vprasanj)", vprasanj >= 2 && prosto == vprasanj)
    }
    fun vpis(porok: String) = televizor().let { it.zdruzi(krog(V("tablica", n.kljuc, 90.0, sosed.id, sosed)), preveriPodpise = true,
        zaseden = { i -> i == "tablica" }, porok = { d -> d == porok }); it.jeClan("tablica") }
    preveri("seznanjen id brez kljuca dobi kljuc samo od poroka", !vpis("") && vpis(sosed.id))

    // Vez: jamstvo ima samo dostop, ki ga je dal uporabnik sam.
    val mapa = File(args[0], "si/safeer/tv/cast")
    preveri("mesh.trust vprasa za prijavljenega soseda", "preveriPodpise = true, sosedJamci = sosedJamci(sosedId),\n                        zaseden = ::jeZaseden, porok = { it == lastniId || sosedJamci(it) }, oznaka = oznakaOdjaveOb)" in File(mapa, "HubUsmerjevalnik.kt").readText())
    preveri("porocen dostop ne jamci", "u.sosedJamci = { id -> KrogNaprave.imaPolnDostop(app, id) }" in File(mapa, "HubKrmilnik.kt").readText() &&
        "try { DostopShramba.zmoznosti(context, id, porocitev = false).containsAll(DostopPravila.VSE_ZMOZNOSTI)" in File(mapa, "KrogNaprave.kt").readText())
    // Pravice veljajo po stanju pred zdruzevanjem: isti krog si poroka ne naredi sam (star id brez kljuca, ki ima tu poln dostop).
    for (sredisce in listOf(false, true)) {
        val napadalec = N(); val tarca = N(); val zamenjava = N()
        val d = KrogZaupanja().also { it.zdruzi(krog(V(napadalec.id, napadalec.kljuc, 1.0, napadalec.id), V("zz-tarca", tarca.kljuc, 1.0, "x"))) }
        val sam = krog(V("aa-porok", napadalec.kljuc, 50.0, napadalec.id, napadalec), V("zz-tarca", zamenjava.kljuc, 60.0, "aa-porok", napadalec))
        d.zdruzi(sam, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == "aa-porok" })
        preveri("isti krog si poroka ne naredi (sredisce $sredisce)", d.clan("zz-tarca")?.kljuc == tarca.kljuc)
        // Star id, ki ima tu pravice brez kljuca: niti sredisce mu ne pripise kljuca.
        val e = KrogZaupanja().also { it.zdruzi(krog(V(napadalec.id, napadalec.kljuc, 1.0, napadalec.id))) }
        e.zdruzi(krog(V("bb-star", napadalec.kljuc, 50.0, napadalec.id, napadalec)), preveriPodpise = !sredisce, varujUmike = sredisce, zaseden = { it == "bb-star" })
        preveri("zaseden star id ne dobi kljuca (sredisce $sredisce)", !e.jeClan("bb-star"))
    }
    // Umaknjena naprava, znova seznanjena s srediscem, je na drugih napravah spet clan (lastnik 21. 11. 2026: dodam jo na eni napravi).
    for (sredisce in listOf(false, true)) {
        val h = N(); val w = N()
        val o = KrogZaupanja().also { it.zdruzi(krog(V(h.id, h.kljuc, 1.0, h.id), V(w.id, w.kljuc, 1.0, h.id))) }
        o.umakni(w.id, h.id, 100.0)
        val stevec = o.stUmikov(w.id)
        o.zdruzi(krog(V(w.id, w.kljuc, 200.0, h.id, h)), preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == h.id })
        preveri("znova seznanjena naprava je spet clan, umik ostane zapisan (sredisce $sredisce)", o.jeClan(w.id) && stevec > 0 && o.stUmikov(w.id) == stevec && o.stUmikov(w.id + "-os") > 0)
    }
    // Star id (ni izpeljan iz kljuca) ima svoj stevec umikov, ki prezivi vrnitev.
    N().let { n -> KrogZaupanja().also { it.zdruzi(krog(V("zz-star", n.kljuc, 1.0, "x"))) }.let { k ->
        k.umakni("zz-star", "x", 100.0); k.zdruzi(krog(V("zz-star", n.kljuc, 200.0, "x")))
        preveri("stevec umikov starega id-ja", k.jeClan("zz-star") && k.stUmikov("zz-star") == 1)
    } }
    // Pretekli umik zakonito vrnjene naprave ostane zapisan, a o clanstvu ne odloca: televizor brez preverljivega podpisa jo se vedno vidi.
    N("-control").let { n -> N().let { tuj ->
        val a = KrogZaupanja().kot(tuj); var odvzeti = emptySet<String>()
        a.zdruzi(krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 1.0, tuj.id)))
        a.obUmiku = { odvzeti = it }
        a.umakni(n.id, tuj.id, 100.0)
        preveri("umik javi id in jedro naprave", odvzeti == setOf(n.id, n.jedro))
        a.zdruzi(krog(V(n.id, n.kljuc, 200.0, tuj.id, tuj)))
        val koncni = a.json()
        preveri("krog hrani pretekli umik locen od veljavnih", a.jeClan(n.id) && "\"umikiPrej\":{\"${n.id}\"" in koncni && "\"umiki\":{}" in koncni)
        val t = televizor(); t.odSoseda(koncni)
        preveri("vrnjena naprava je na televizorju vidna", t.jeClan(n.id))
        val s = KrogZaupanja().also { it.zdruzi(krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 1.0, tuj.id))) }
        var pri = emptySet<String>(); s.obUmiku = { pri = it }
        s.zdruzi(koncni, varujUmike = true, porok = { it == tuj.id })
        preveri("naprava, ki je bila ob umiku ugasnjena, odvzame dovoljenja", s.jeClan(n.id) && pri == setOf(n.id, n.jedro) && s.stUmikov(n.jedro) == 1)
        pri = emptySet(); s.zdruzi(koncni, varujUmike = true, porok = { it == tuj.id })
        preveri("ponovljen krog ne odvzame znova", pri.isEmpty() && s.stUmikov(n.jedro) == 1)
        val st = KrogZaupanja().also { it.zdruzi(krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 1.0, tuj.id))) }
        st.zdruzi(koncni.replace("\"${n.id}\":{\"kljuc\"", "\"x\":{\"kljuc\""), varujUmike = true, porok = { it == tuj.id })
        preveri("pretekli umik brez vnosa o vrnitvi napravo umakne", st.jeUmaknjen(n.id))
        val np = KrogZaupanja().also { it.zdruzi(krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 1.0, tuj.id))) }
        np.zdruzi(koncni.substringBefore("\"umikiPrej\"") + koncni.substringAfter("\"umikiPrej\"").replace(Regex(""","podpis":"[^"]*""""), "").let { "\"umikiPrej\"$it" }, preveriPodpise = true, porok = { it == tuj.id })
        preveri("nepodpisanega preteklega umika sosed ne sprejme", np.stUmikov(n.jedro) == 0)
        // Umaknjeno drugje, znova seznanjeno pri nas; umik pride sele potem in nove seznanitve ne razveljavi.
        val h = KrogZaupanja().also { x ->
            x.zdruzi(krog(V(tv.id, tv.kljuc, 1.0, tv.id), V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 1.0, tuj.id)))
            x.lastniKljuc = tv.kljuc
            x.podpisnik = { b -> Signature.getInstance("SHA256withECDSA").run { initSign(tv.par.private); update(b); Base64.getEncoder().encodeToString(sign()) } }
            x.dodaj(KrogZaupanja.Clan(n.id, n.kljuc, "N", "linux", 300.0, tv.id))
        }
        h.zdruzi(koncni, varujUmike = true, porok = { it == tuj.id })
        preveri("nase poznejse seznanitve stari umik ne razveljavi", h.jeClan(n.id) && h.stUmikov(n.id) == 0)
        // Nadgradnja: naprava je bila vrnjena ze pred to razlicico, sosed pa se vedno poslje stari umik - pravice ostanejo.
        class Pomnilnik : HubUsmerjevalnik.Shramba {
            val m = HashMap<String, String>()
            override fun beri(kljuc: String) = m[kljuc]
            override fun pisi(kljuc: String, vrednost: String) { m[kljuc] = vrednost }
        }
        val vrnjena = krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 200.0, tuj.id, tuj))
        val nad = Pomnilnik().also { it.m[KrogZaupanja.KLJUC_SHRAMBE] = vrnjena }
        for (zagon in 1..2) KrogZaupanja(nad).let { x ->
            var odvzeto = emptySet<String>(); x.obUmiku = { odvzeto = it }
            x.zdruzi(koncni, varujUmike = true, porok = { it == tuj.id })
            preveri("umik izpred nadgradnje pravic ne vzame (zagon $zagon)", x.jeClan(n.id) && odvzeto.isEmpty() && x.stUmikov(n.id) == 0)
        }
        KrogZaupanja(nad).let { x ->
            x.umakni(n.id, tuj.id, 400.0)
            preveri("nov umik po nadgradnji pravice vzame", x.stUmikov(n.id) == 2 && x.jeUmaknjen(n.id))
        }
        // Zapis ob nadgradnji prezivi zagon pred prvim starim umikom.
        val nad3 = Pomnilnik().also { it.m[KrogZaupanja.KLJUC_SHRAMBE] = vrnjena }
        KrogZaupanja(nad3); KrogZaupanja(nad3).let { x ->
            x.zdruzi(koncni, varujUmike = true, porok = { it == tuj.id })
            preveri("umik po ponovnem zagonu nadgrajene naprave pravic ne vzame", x.stUmikov(n.id) == 0)
            // Umaknjena in vrnjena PO nadgradnji, oboje izvemo hkrati: pravice izpred umika padejo.
            val vir = KrogZaupanja().kot(tuj).also { it.zdruzi(vrnjena); it.umakni(n.id, tuj.id, 400.0); it.zdruzi(krog(V(n.id, n.kljuc, 500.0, tuj.id, tuj))) }
            var odvzeto = emptySet<String>(); x.obUmiku = { odvzeto = it }
            x.zdruzi(vir.json(), varujUmike = true, porok = { it == tuj.id })
            preveri("umik in vrnitev po nadgradnji pravice vzameta", x.jeClan(n.id) && n.jedro in odvzeto && x.stUmikov(n.id) == 2)
        }
        // Uporabnik je vrnjeni napravi tu sam odprl dostop; stari umik, ki pride za tem, ga ne zapre, zetoni pa padejo.
        val u = KrogZaupanja(Pomnilnik()); u.zdruzi(vrnjena, varujUmike = true, porok = { it == tuj.id })
        var zaprto = emptySet<String>(); u.obUmiku = { zaprto = it }
        u.uporabnikDolocil(n.jedro)
        u.zdruzi(koncni, varujUmike = true, porok = { it == tuj.id })
        preveri("dostop, ki ga je uporabnik odprl po vrnitvi, ostane", zaprto.isEmpty() && u.stUmikov(n.id) == 2)
        // Zapis o tem umiku prezivi ponovni zagon, sicer bi stari zetoni oziveli.
        val pom = Pomnilnik(); KrogZaupanja(pom).let { x -> x.zdruzi(vrnjena, varujUmike = true, porok = { it == tuj.id }); x.uporabnikDolocil(n.jedro); x.zdruzi(koncni, varujUmike = true, porok = { it == tuj.id }) }
        preveri("stevec umika se shrani tudi, ko dostop ostane", KrogZaupanja(pom).stUmikov(n.id) == 2)
        // Sosed poslje star umik drugega id-ja iste naprave, ki ga tu nismo nikoli videli: dovoljenja izpred nadgradnje ostanejo.
        val drugId = n.id.take(KrogZaupanja.DOLZINA_ID_IZ_KLJUCA) + "-star"
        val nad2 = Pomnilnik().also { it.m[KrogZaupanja.KLJUC_SHRAMBE] = vrnjena }
        KrogZaupanja(nad2).let { x ->
            var odvzeto = emptySet<String>(); x.obUmiku = { odvzeto = it }
            val vir = KrogZaupanja().kot(tuj).also { it.zdruzi(krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 200.0, tuj.id, tuj), V(drugId, n.kljuc, 1.0, tuj.id))); it.umakni(drugId, tuj.id, 100.0) }
            x.zdruzi(vir.json(), varujUmike = true, porok = { it == tuj.id })
            preveri("star umik drugega id-ja dovoljenj naprave ne vzame ($odvzeto)", n.jedro !in odvzeto && x.stUmikov(n.jedro) == 0)
        }
    } }
    pozniVnosPoUmiku()
    sorodnikNeVarujePravic()
    uraZaostaja()
    odmevUmika()
    odstraniSamoPolnDostop()
    lastniUmikIzPrihodnosti()
    dvaOdstranita()
    vrneSamoPolnDostop()
    starVnosNeVrne()
    poLastniOdjavi()
    starIdOdstranjen()
    nakljucnaPrimerjava()
    println("KrogSosedTest: $preverb preverb v redu.")
}

private fun KrogZaupanja.kot(n: N) = also { it.lastniKljuc = n.kljuc; it.podpisnik = { b -> podpisi(n, b) } }

private fun podpisi(n: N, b: ByteArray): String =
    Signature.getInstance("SHA256withECDSA").run { initSign(n.par.private); update(b); Base64.getEncoder().encodeToString(sign()) }

/** Krog, v katerem je samo umik (polje [polje]); podpise ga [kdo]. [cas] je zapis casa, kot pride po omrezju. */
private fun samoUmik(polje: String, id: String, cas: String, kdo: N): String {
    val u = JsonLahki.Zapis().surovo("umaknjeno", cas).niz("umaknil", kdo.id).niz("podpis", podpisi(kdo, KrogZaupanja.podatkiUmika(id, cas.toDouble(), kdo.id)))
    return """{"v":1,"clani":{},"$polje":{"$id":$u}}"""
}

/** Pregled 27. 12. 2026 (1): umik pride pred napravo, ki je se ne poznamo; njen vnos izpred umika je ne sme narediti za clanico. */
private fun pozniVnosPoUmiku() {
    for (sredisce in listOf(false, true)) for (id in listOf("", "-control")) {
        val h = N(); val n = N(id); val y = N()
        fun KrogZaupanja.prejmi(j: String) = zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == h.id })
        val x = KrogZaupanja().also { it.zdruzi(krog(V(h.id, h.kljuc, 1.0, h.id))) }
        x.prejmi(samoUmik("umikiPrej", n.id, "100", h))
        x.prejmi(krog(V(n.id, n.kljuc, 50.0, h.id, h), V(y.id, y.kljuc, 60.0, n.id, n)))
        preveri("vnos izpred znanega umika naprave ne vpise (sredisce $sredisce)", !x.jeClan(n.id) && x.jeUmaknjen(n.id))
        if (!sredisce) preveri("umaknjena naprava v istem krogu ne prinese druge", !x.jeClan(y.id))
        x.prejmi(krog(V(n.id, n.kljuc, 200.0, h.id, h)))
        preveri("znova seznanjena naprava je clanica (sredisce $sredisce)", x.jeClan(n.id) && !x.jeUmaknjen(n.id))
    }
    // Isto po jamstvu soseda s polnim dostopom.
    val n = N(); val t = televizor()
    t.zdruzi(samoUmik("umikiPrej", n.id, "100", sosed), preveriPodpise = true, porok = { it == sosed.id })
    t.odSoseda(krog(V(n.id, n.kljuc, 50.0, N().id)))
    preveri("jamstvo soseda ne obide znanega umika", !t.jeClan(n.id))
}

/** Pregled 27. 12. 2026 (2): sorodni id iste naprave z zgodnjim casom ne ohrani zetonov in dovoljenj izpred umika. */
private fun sorodnikNeVarujePravic() {
    val h = N(); val clan = N(); val n = N("-control")
    val zacetek = krog(V(h.id, h.kljuc, 1.0, h.id), V(clan.id, clan.kljuc, 1.0, h.id), V(n.id, n.kljuc, 2.0, h.id))
    val s = KrogZaupanja().also { it.zdruzi(zacetek) }
    s.zdruzi(krog(V(n.jedro + "-zz", n.kljuc, 1.0, clan.id, clan)), preveriPodpise = true, porok = { it == h.id })
    preveri("sorodni id je vpisan", s.jeClan(n.jedro + "-zz"))
    var odvzeti = emptySet<String>(); s.obUmiku = { odvzeti = it }
    s.zdruzi(samoUmik("umikiPrej", n.id, "100", h).replace("\"clani\":{}", krog(V(n.id, n.kljuc, 200.0, h.id, h)).substringAfter("\"v\":1,").substringBefore(",\"umiki\"")), preveriPodpise = true, porok = { it == h.id })
    preveri("naprava je po vrnitvi clanica", s.jeClan(n.id))
    preveri("umik in vrnitev vzameta pravice kljub sorodnemu id-ju ($odvzeti)", n.jedro in odvzeti && s.stUmikov(n.jedro) == 1)
}

/** Ura naprave, ki je umaknila, prehiteva: nasa poznejsa seznanitev je kljub temu novejsa od umika. */
private fun uraZaostaja() {
    for (polje in listOf("umiki", "umikiPrej")) {
        val h = N(); val n = N()
        val x = KrogZaupanja().also { k ->
            k.zdruzi(krog(V(tv.id, tv.kljuc, 1.0, tv.id), V(h.id, h.kljuc, 1.0, tv.id)))
            k.lastniKljuc = tv.kljuc; k.podpisnik = { b -> podpisi(tv, b) }
        }
        val zdaj = KrogZaupanja.zdaj()
        x.zdruzi(samoUmik(polje, n.id, JsonLahki.stevilo(zdaj + 60.0), h), preveriPodpise = true, porok = { it == h.id })
        x.dodaj(KrogZaupanja.Clan(n.id, n.kljuc, "N", "linux", zdaj, tv.id))
        x.zdruzi(krog(V(h.id, h.kljuc, 1.0, tv.id)), preveriPodpise = true, porok = { it == h.id })
        preveri("seznanitev pri nas velja kljub umiku z ure, ki prehiteva ($polje)", x.jeClan(n.id) && x.vnosZPodpisom(n.id) == tv.id to true)
        // Umik iz daljne prihodnosti nasega casa ne potegne za seboj: sosedje bi tak vnos zavrnili.
        val m = N()
        x.zdruzi(samoUmik(polje, m.id, JsonLahki.stevilo(zdaj + 1.0e6), h), preveriPodpise = true, porok = { it == h.id })
        x.dodaj(KrogZaupanja.Clan(m.id, m.kljuc, "M", "linux", zdaj, tv.id))
        preveri("seznanitev, ki je umik iz daljne prihodnosti ne prizna, ne uspe navidez ($polje)", !x.jeClan(m.id))
        preveri("cas vpisa ne sledi umiku iz daljne prihodnosti ($polje)", "\"dodano\":" + JsonLahki.stevilo(zdaj + 1.0e6).substringBefore('.') !in x.json())
    }
}

/** Isti umik, enkrat s polnim casom in enkrat zaokrozen na 3 decimalke, je en umik (v obeh vrstnih redih). */
private fun odmevUmika() {
    var t = 1.79e9
    while (Math.round(t * 1000) == Math.round(JsonLahki.stevilo(t).toDouble() * 1000)) t = Math.nextUp(t)
    val casi = listOf(t, 1.79e9 + 0.0006, 1.79e9 + 0.0004).map { java.math.BigDecimal(it).toPlainString() to JsonLahki.stevilo(it) }
    for ((poln, krajsi) in casi) for ((prvi, drugi) in listOf(poln to krajsi, krajsi to poln)) for (polje in listOf("umiki", "umikiPrej")) {
        val h = N(); val n = N()
        val x = KrogZaupanja().also { it.zdruzi(krog(V(h.id, h.kljuc, 1.0, h.id), V(n.id, n.kljuc, 1.0, h.id))) }
        x.zdruzi(samoUmik(polje, n.id, prvi, h), varujUmike = true, porok = { it == h.id })
        val prej = x.stUmikov(n.id)
        x.zdruzi(samoUmik(polje, n.id, drugi, h), varujUmike = true, porok = { it == h.id })
        preveri("odmev umika ne steje znova ($polje, $prvi, $drugi: $prej -> ${x.stUmikov(n.id)})", prej > 0 && x.stUmikov(n.id) == prej)
    }
}

/** Lastnik 27. 12. 2026: »drugo napravo lahko odstrani samo naprava s polnim dostopom«; naprava sama sme oditi. */
private fun odstraniSamoPolnDostop() {
    val poln = N(); val clan = N("-os"); val n = N("-control"); val star = N()
    fun nov() = KrogZaupanja().also { it.zdruzi(krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(clan.id, clan.kljuc, 1.0, poln.id),
        V(n.id, n.kljuc, 1.0, poln.id), V("star-id", star.kljuc, 1.0, poln.id), V(star.id, star.kljuc, 1.0, poln.id))) }
    for (sredisce in listOf(false, true)) for (polje in listOf("umiki", "umikiPrej")) {
        val kje = "sredisce $sredisce, $polje"
        fun KrogZaupanja.prejmi(j: String) = zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == poln.id })
        val x = nov(); var odvzeti = emptySet<String>(); x.obUmiku = { odvzeti = it }
        for (cas in listOf("100", "101", "102")) x.prejmi(samoUmik(polje, n.id, cas, clan))
        preveri("clan brez polnega dostopa druge naprave ne odstrani in ne odjavi ($kje)", x.jeClan(n.id) && x.stUmikov(n.id) == 0 && odvzeti.isEmpty())
        x.prejmi(samoUmik(polje, n.id, "100", poln).replace(Regex(""","podpis":"[^"]*""""), ""))
        preveri("umik brez podpisa ne velja ($kje)", x.jeClan(n.id) && x.stUmikov(n.id) == 0)
        x.prejmi(samoUmik(polje, n.id, "100", poln))
        preveri("naprava s polnim dostopom jo odstrani ($kje)", !x.jeClan(n.id) && x.stUmikov(n.id) > 0)
        val y = nov(); y.prejmi(samoUmik(polje, n.id, "100", n))
        preveri("naprava sama odide ($kje)", !y.jeClan(n.id))
        val z = nov(); z.prejmi(samoUmik(polje, "star-id", "100", clan))
        preveri("starega id-ja clan ne odstrani ($kje)", z.jeClan("star-id"))
        z.prejmi(samoUmik(polje, "star-id", "100", star))
        preveri("stari id odide s podpisom svojega kljuca ($kje)", !z.jeClan("star-id"))
    }
    // Nova naprava umikov ne more preveriti: naprave, ki jo sredisce steje za odstranjeno, zato ne vpise.
    val prvi = KrogZaupanja(); val vir = nov().also { it.umakni(n.id, poln.id, 100.0) }
    prvi.zdruzi(vir.json(), varujUmike = true)
    preveri("prva prijava ne vpise odstranjene naprave", prvi.jeClan(clan.id) && !prvi.jeClan(n.id))
    // Odhod: vsi id-ji te naprave, podpisani, veljajo tudi tam, kjer nima nihce polnega dostopa.
    val jaz = nov().also { it.zdruzi(krog(V(n.jedro + "-os", n.kljuc, 1.0, poln.id))); it.lastniKljuc = n.kljuc; it.podpisnik = { b -> podpisi(n, b) } }
    val drugje = nov().also { it.zdruzi(krog(V(n.jedro + "-os", n.kljuc, 1.0, poln.id))) }
    drugje.zdruzi("""{"v":1,"clani":{},"umiki":${jaz.umikiOdhoda()}}""", preveriPodpise = true)
    preveri("odhod velja za vse id-je naprave in samo zanjo", !drugje.jeClan(n.id) && !drugje.jeClan(n.jedro + "-os") && drugje.jeClan(clan.id) && drugje.jeClan("star-id") && jaz.jeClan(n.id))
}

/** Linux seja 27. 12. 2026: lastni umik z uro dalec naprej (mesh.trust, ne le odhod) naprave ne sme za vedno zakleniti iz Linka. */
private fun lastniUmikIzPrihodnosti() {
    val jaz = N(); val poln = N(); val n = N("-control")
    for (sredisce in listOf(false, true)) for (polje in listOf("umiki", "umikiPrej")) for (zamik in listOf(3600.0, 864000.0)) {
        val kje = "sredisce $sredisce, $polje, $zamik s"
        fun nov() = KrogZaupanja().also { it.zdruzi(krog(V(jaz.id, jaz.kljuc, 1.0, jaz.id), V(poln.id, poln.kljuc, 1.0, jaz.id), V(n.id, n.kljuc, 1.0, jaz.id))) }.kot(jaz)
        var porokN = ""        // tudi naprava s polnim dostopom se z napacno uro ne sme zakleniti
        fun KrogZaupanja.prejmi(kdo: N) = zdruzi(samoUmik(polje, n.id, "%.3f".format(java.util.Locale.ROOT, KrogZaupanja.zdaj() + zamik), kdo), preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == poln.id || it == porokN })
        for (dostop in listOf("", n.id)) {
        porokN = dostop
        val x = nov(); x.prejmi(n)
        x.dodaj(KrogZaupanja.Clan(n.id, n.kljuc, "Naprava", "linux", KrogZaupanja.zdaj(), jaz.id))
        preveri("po lastnem umiku iz prihodnosti jo lahko znova seznanimo ($kje)", x.jeClan(n.id))
        preveri("in jo lahko odstranimo ($kje)", x.umakni(n.id, jaz.id) && !x.jeClan(n.id))
        }
        val y = nov(); y.prejmi(poln)
        preveri("odstranitev naprave s polnim dostopom velja tudi z napacno uro ($kje)", !y.jeClan(n.id))
    }
}

private class PomniKrog : HubUsmerjevalnik.Shramba {
    val m = HashMap<String, String>()
    override fun beri(kljuc: String) = m[kljuc]
    override fun pisi(kljuc: String, vrednost: String) { m[kljuc] = vrednost }
}

/** Linux seja 27. 12. 2026: napravo odstranita P1 in P2, B priznava samo P1 in krog dobi prek A; prej je na B ostala clanica. */
private fun dvaOdstranita() {
    val a = N(); val b = N(); val p1 = N(); val p2 = N(); val n = N("-control")
    val osnova = krog(*listOf(a, b, p1, p2, n).map { V(it.id, it.kljuc, 1.0, p1.id, p1) }.toTypedArray())
    for (sredisce in listOf(false, true)) for (polje in listOf("umiki", "umikiPrej")) for (obratno in listOf(false, true)) for (zagon in listOf(false, true)) for (tretji in listOf(p2, n)) {
        val kje = "sredisce $sredisce, $polje, obratno $obratno, zagon $zagon, odjava ${tretji === n}"
        fun KrogZaupanja.prejmi(j: String, vararg polni: N) = zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { id -> polni.any { it.id == id } })
        val shramba = PomniKrog()
        var ka = KrogZaupanja(shramba).also { it.zdruzi(osnova) }.kot(a)
        val u = listOf(samoUmik(polje, n.id, "100", p1), samoUmik(polje, n.id, "200", tretji)).let { if (obratno) it.reversed() else it }
        for (j in u) ka.prejmi(j, p1, p2)
        if (zagon) ka = KrogZaupanja(shramba).kot(a)
        val kb = KrogZaupanja().also { it.zdruzi(osnova) }.kot(b)
        kb.prejmi(ka.json(), p1)
        preveri("odstranitev naprave s polnim dostopom pride tudi prek tretje ($kje)", !kb.jeClan(n.id))
        preveri("krog se umiri ($kje)", !kb.prejmi(ka.json(), p1) && !ka.prejmi(kb.json(), p1, p2) && !kb.prejmi(ka.json(), p1))
        if (tretji === p2) {
            val kc = KrogZaupanja().also { it.zdruzi(osnova) }
            kc.prejmi(ka.json())
            preveri("brez polnega dostopa ne velja nobena ($kje)", kc.jeClan(n.id) && "odstranitve" !in kc.json())
        }
        // Vrnjena naprava je clanica, dovoljenja izpred odstranitve pa ji na B vzame tudi prejsnja odstranitev.
        ka.prejmi(krog(V(n.id, n.kljuc, 300.0, p1.id, p1)), p1, p2)
        val kd = KrogZaupanja().also { it.zdruzi(osnova) }.kot(b)
        val odvzeti = HashSet<String>(); kd.obUmiku = { odvzeti += it }
        kd.prejmi(ka.json(), p1)
        preveri("vrnjena je clanica, stara dovoljenja pa gredo ($kje)", ka.jeClan(n.id) && kd.jeClan(n.id) && n.id in odvzeti)
    }
    val ena = KrogZaupanja().also { it.zdruzi(osnova) }
    ena.zdruzi(samoUmik("umiki", n.id, "100", p1), preveriPodpise = true, porok = { it == p1.id })
    preveri("ena odstranitev: zapis kroga je kot doslej", "odstranitve" !in ena.json())
}

/** Lastnik 27. 12. 2026: tudi odstranjeno napravo vrne samo naprava s polnim dostopom; vrstni red sporocil ne odloca. */
private fun vrneSamoPolnDostop() {
    val poln = N(); val clan = N("-os"); val n = N("-control"); val zz = n.jedro + "-zz"
    val osnova = arrayOf(V(poln.id, poln.kljuc, 1.0, poln.id), V(clan.id, clan.kljuc, 1.0, poln.id))
    val znana = krog(*osnova, V(n.id, n.kljuc, 1.0, poln.id))
    fun vrne(kdo: N, cas: Double, id: String = n.id) = krog(V(id, n.kljuc, cas, kdo.id, kdo))
    for (sredisce in listOf(false, true)) for (polje in listOf("umiki", "umikiPrej")) {
        val kje = "sredisce $sredisce, $polje"
        fun KrogZaupanja.prejmi(j: String) = zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == poln.id })
        for (znan in listOf(true, false)) {
            val x = KrogZaupanja().also { it.zdruzi(if (znan) znana else krog(*osnova)) }
            x.prejmi(samoUmik(polje, n.id, "100", poln))
            x.prejmi(vrne(clan, 200.0)); x.prejmi(vrne(clan, 200.0, zz))
            preveri("clan brez polnega dostopa naprave ne vrne, tudi pod sorodnim id-jem ($kje, znan $znan)", !x.jeClan(n.id) && x.clanZaId(n.jedro) == null)
            preveri("povabilo brez poroka je ne vrne ($kje, znan $znan)", !x.smeVpisati(n.id, n.kljuc, vrne = false) && x.jeUmaknjen(n.id) && x.jeUmaknjen(zz))
            x.prejmi(vrne(poln, 300.0))
            preveri("naprava s polnim dostopom jo vrne ($kje, znan $znan)", x.jeClan(n.id))
        }
        val y = KrogZaupanja().also { it.zdruzi(znana) }
        y.prejmi(vrne(clan, 200.0)); y.prejmi(samoUmik(polje, n.id, "100", poln))
        preveri("umik velja, tudi ce pride za vrnitvijo brez pravice ($kje)", !y.jeClan(n.id))
        y.prejmi(vrne(clan, 200.0))
        preveri("ponovljena vrnitev brez pravice je ne vrne ($kje)", !y.jeClan(n.id))
        val skupaj = KrogZaupanja().also { it.zdruzi(znana) }
        skupaj.prejmi(samoUmik(polje, n.id, "100", poln).replace("\"clani\":{}", vrne(clan, 200.0).substringAfter("\"v\":1,").substringBefore(",\"umiki\"")))
        preveri("umik in vrnitev brez pravice v istem krogu ($kje)", !skupaj.jeClan(n.id))
        val w = KrogZaupanja().also { it.zdruzi(znana) }
        w.prejmi(vrne(poln, 200.0)); w.prejmi(samoUmik(polje, n.id, "100", poln)); w.prejmi(samoUmik(polje, n.id, "100", poln))
        preveri("umik izpred vrnitve s pravico naprave ne odstrani ($kje)", w.jeClan(n.id))
        // Vrnitev, sprejeta pred nadgradnjo, ostane; nov umik velja.
        val pomnilnik = object : HubUsmerjevalnik.Shramba {
            val m = hashMapOf(KrogZaupanja.KLJUC_SHRAMBE to krog(*osnova, V(n.id, n.kljuc, 200.0, clan.id, clan)))
            override fun beri(kljuc: String) = m[kljuc]
            override fun pisi(kljuc: String, vrednost: String) { m[kljuc] = vrednost }
        }
        val nad = KrogZaupanja(pomnilnik)
        nad.prejmi(samoUmik(polje, n.id, "100", poln))
        preveri("vrnitev izpred nadgradnje ostane ($kje)", nad.jeClan(n.id))
        nad.prejmi(samoUmik(polje, n.id, "250", poln))
        preveri("nov umik po nadgradnji velja ($kje)", !nad.jeClan(n.id))
    }
}

private class Pomni(krog: String? = null) : HubUsmerjevalnik.Shramba {
    val m = HashMap<String, String>().also { if (krog != null) it[KrogZaupanja.KLJUC_SHRAMBE] = krog }
    override fun beri(kljuc: String) = m[kljuc]
    override fun pisi(kljuc: String, vrednost: String) { m[kljuc] = vrednost }
}

/** Pregled 27. 12. 2026 (3), H2 in M2: star vnos naprave s polnim dostopom in nepodpisan novejsi vnos naprave ne vrneta. */
private fun starVnosNeVrne() {
    val poln = N(); val n = N("-control"); val os = n.jedro + "-os"
    for (sredisce in listOf(false, true)) for (polje in listOf("umiki", "umikiPrej")) {
        val kje = "sredisce $sredisce, $polje"
        fun KrogZaupanja.prejmi(j: String) = zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == poln.id })
        val x = KrogZaupanja().also { it.zdruzi(krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(n.id, n.kljuc, 1.0, poln.id))) }
        x.prejmi(samoUmik(polje, n.id, "100", poln))
        x.prejmi(krog(V(os, n.kljuc, 50.0, poln.id, poln)))
        preveri("star vnos sorodnega id-ja naprave ne vrne ($kje)", x.clanZaId(n.jedro) == null)
        x.prejmi(krog(V(os, n.kljuc, 150.0, poln.id, poln)))
        preveri("nov vnos s pravico jo vrne ($kje)", x.jeClan(os))
        val y = KrogZaupanja().also { it.zdruzi(krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(n.id, n.kljuc, 1.0, "neznan"))) }
        y.prejmi(krog(V(n.id, n.kljuc, 200.0, "neznan"))); y.prejmi(samoUmik(polje, n.id, "100", poln))
        preveri("nepodpisan novejsi vnos umika ne prezivi ($kje)", !y.jeClan(n.id))
    }
}

/** Pregled 27. 12. 2026 (3), H3: kdor se odjavi sam, ni odstranjen - po novi seznanitvi je spet povsod (lastnik 21. 11. 2026: dodam jo na eni napravi). */
private fun poLastniOdjavi() {
    val poln = N(); val h = N(); val n = N("-control")
    val osnova = krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(h.id, h.kljuc, 1.0, poln.id), V(n.id, n.kljuc, 1.0, poln.id))
    fun vrne(kdo: N, cas: Double) = krog(V(n.id, n.kljuc, cas, kdo.id, kdo))
    for (sredisce in listOf(false, true)) for (polje in listOf("umiki", "umikiPrej")) {
        val kje = "sredisce $sredisce, $polje"
        fun KrogZaupanja.prejmi(j: String) = zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == poln.id })
        val x = KrogZaupanja().also { it.zdruzi(osnova) }
        x.prejmi(samoUmik(polje, n.id, "100", n))
        preveri("odjava velja ($kje)", !x.jeClan(n.id) && !x.jeOdstranjena(n.id))
        x.prejmi(krog(V(n.id, n.kljuc, 200.0, n.id, n)))
        preveri("sama se ne vrne ($kje)", !x.jeClan(n.id))
        x.prejmi(vrne(h, 200.0))
        preveri("po odjavi jo vrne vsaka naprava, ki jo znova seznani ($kje)", x.jeClan(n.id))
        val y = KrogZaupanja().also { it.zdruzi(osnova) }
        y.prejmi(vrne(h, 200.0)); y.prejmi(samoUmik(polje, n.id, "100", n))
        preveri("tudi v obratnem vrstnem redu ($kje)", y.jeClan(n.id))
        // Odjava odstranitve ne prekrije, ne glede na to, kaj pride prej; tudi po ponovnem zagonu.
        for (prej in listOf(true, false)) for (vmes in listOf(true, false)) {
            val shramba = Pomni(); val z = KrogZaupanja(shramba).also { it.zdruzi(osnova) }
            if (prej) z.prejmi(samoUmik(polje, n.id, "100", poln))
            z.prejmi(samoUmik(polje, n.id, "150", n))
            if (vmes) z.prejmi(vrne(h, 200.0))
            if (!prej) z.prejmi(samoUmik(polje, n.id, "100", poln))
            z.prejmi(vrne(h, 200.0))
            preveri("odstranitev velja kljub lastni odjavi ($kje, prej $prej, vmes $vmes)", !z.jeClan(n.id) && z.jeOdstranjena(n.id))
            val po = KrogZaupanja(shramba); po.prejmi(vrne(h, 210.0))
            preveri("tudi po ponovnem zagonu ($kje, prej $prej, vmes $vmes)", !po.jeClan(n.id))
            po.prejmi(vrne(poln, 300.0)); po.prejmi(samoUmik(polje, n.id, "400", n)); po.prejmi(vrne(h, 500.0))
            preveri("po vrnitvi s pravico je odstranitev koncana ($kje, prej $prej, vmes $vmes)", po.jeClan(n.id))
        }
        // Naprava svojo novo seznanitev vedno prizna, tudi ce srediscu sama ni dala polnega dostopa.
        for (kdo in listOf(n, poln)) {
            val jaz = KrogZaupanja().also { it.zdruzi(osnova) }.kot(n)
            jaz.prejmi(samoUmik(polje, n.id, "100", kdo)); jaz.prejmi(vrne(h, 200.0))
            preveri("naprava svojo novo seznanitev prizna ($kje)", jaz.jeClan(n.id))
        }
    }
    // Odjava starega id-ja ostane odjava tudi po ponovnem zagonu sosedov (id sam ne pove, cigav je).
    val s = Pomni(); val stari = V("tv", n.kljuc, 1.0, poln.id)
    KrogZaupanja(s).also { it.zdruzi(krog(V(poln.id, poln.kljuc, 1.0, poln.id), stari)) }.zdruzi(samoUmik("umiki", "tv", "100", n), preveriPodpise = true, porok = { it == poln.id })
    repeat(2) { preveri("odjava starega id-ja po zagonu $it ni odstranitev", KrogZaupanja(s).let { k -> !k.jeClan("tv") && !k.jeOdstranjena("tv") }) }
    // Pospravljanje po 90 dneh ni odstranitev: naprava, ki se spet oglasi, pride nazaj kot doslej. Prava odstranitev, ki jo izvemo pozneje, ostane.
    val p = Pomni(); val sr = KrogZaupanja(p).also { it.zdruzi(osnova) }.kot(poln)
    val cez = KrogZaupanja.zdaj()
    sr.zabeleziStik(listOf(h.id), cez)
    preveri("stik med pospravljanjem napravo obdrzi", !sr.umakni(n.id, poln.id, cez, odjava = true) { false } && sr.jeClan(n.id))
    preveri("nedejavna naprava je pospravljena", n.id in sr.pospravi(poln.id, cez) && !sr.jeClan(n.id))
    repeat(2) { preveri("pospravljena ni odstranjena ($it)", !KrogZaupanja(p).kot(poln).jeOdstranjena(n.id)) }
    // Drugo pospravljanje prvega ne spremeni v odstranitev, ko se prvi umik vrne od soseda.
    val prvi = KrogZaupanja(p).json()
    val r = KrogZaupanja(Pomni().also { it.m.putAll(p.m) }).kot(poln); val vr = N()
    r.zdruzi(krog(V(vr.id, vr.kljuc, 2.0, poln.id, poln)), preveriPodpise = true); r.zdruzi(krog(V(n.id, n.kljuc, cez + 1.0, vr.id, vr)), preveriPodpise = true)
    preveri("pospravljeno vrne tudi navaden clan", r.jeClan(n.id)); r.zabeleziStik(listOf(h.id), cez + 200 * 86400.0)
    preveri("drugic pospravljena", n.id in r.pospravi(poln.id, cez + 200 * 86400.0)); r.zdruzi(prvi, preveriPodpise = true)
    preveri("star umik od soseda ni odstranitev", !r.jeOdstranjena(n.id))
    // Vnos navadnega clana casa vrnitve s pravico ne premakne, naprava pa steje za dejavno.
    val dej = KrogZaupanja().also { it.zdruzi(krog(V(poln.id, poln.kljuc, 1.0, poln.id, poln), V(n.id, n.kljuc, 1.0, poln.id, poln))) }.kot(poln); val nk = N()
    dej.zdruzi(krog(V(nk.id, nk.kljuc, 2.0, poln.id, poln)), preveriPodpise = true); dej.zdruzi(krog(V(n.id, n.kljuc, cez - 5.0, nk.id, nk)), preveriPodpise = true)
    preveri("znova dodana naprava je dejavna", dej.clan(n.id)!!.dodano == 1.0 && dej.zadnjiStik(n.id) > cez - 6.0)
    val druga = N(); val q = KrogZaupanja(p).kot(poln)
    q.zdruzi(krog(V(druga.id, druga.kljuc, 2.0, poln.id, poln)), preveriPodpise = true)
    q.zdruzi(samoUmik("umikiPrej", n.id, "100", druga), preveriPodpise = true, porok = { it == druga.id })
    preveri("odstranitev izpred pospravljanja velja", q.jeOdstranjena(n.id))
    // Naprava, ki odstranitve ne pozna, vrnitve s pravico ne izgubi, ce jo za njo podpise navaden clan.
    val d = KrogZaupanja().also { it.zdruzi(osnova) }.kot(h); val e = KrogZaupanja().also { it.zdruzi(osnova) }.kot(h); val nav = N()
    for (k in listOf(d, e)) k.zdruzi(krog(V(nav.id, nav.kljuc, 2.0, poln.id, poln)), preveriPodpise = true)
    e.zdruzi(samoUmik("umiki", n.id, "100", poln), preveriPodpise = true, porok = { it == poln.id })
    for (j in listOf(vrne(poln, 200.0), vrne(nav, 300.0))) d.zdruzi(j, preveriPodpise = true, porok = { it == poln.id })
    e.zdruzi(d.json(), preveriPodpise = true, porok = { it == poln.id })
    preveri("dokaz o vrnitvi pride tudi prek naprave, ki odstranitve ne pozna", d.jeClan(n.id) && e.jeClan(n.id))
    // Dolocena zaporedja, ki jih je nakljucni model nasel ali jih ne ujame: vsako dejstvo pride samo enkrat.
    fun KrogZaupanja.eno(vararg j: String) = also { k -> for (x in j) k.zdruzi(x, preveriPodpise = true, porok = { it == poln.id }) }
    val znani = krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(h.id, h.kljuc, 1.0, poln.id), V(n.id, n.kljuc, 1.0, poln.id))
    fun nov() = KrogZaupanja().also { it.zdruzi(znani) }
    preveri("vrnitev s pravico velja, tudi ce jo je ze prekrila odjava",
        nov().eno(samoUmik("umiki", n.id, "150", n), vrne(poln, 120.0), samoUmik("umikiPrej", n.id, "100", poln), vrne(h, 200.0)).jeClan(n.id))
    preveri("tudi ce je bila odstranitev ze znana",
        nov().eno(samoUmik("umiki", n.id, "100", poln), samoUmik("umiki", n.id, "150", n), vrne(poln, 120.0), vrne(h, 200.0)).jeClan(n.id))
    val jedro = KrogZaupanja.idIzKljuca(n.kljuc)
    preveri("vrnitev s pravico pod enim id-jem velja za vse id-je naprave",
        nov().eno(krog(V(jedro, n.kljuc, 200.0, h.id, h)), vrne(h, 200.0), krog(V("$jedro-tv", n.kljuc, 150.0, poln.id, poln)), samoUmik("umikiPrej", jedro, "100", poln))
            .let { k -> listOf(jedro, n.id, "$jedro-tv").all { k.jeClan(it) } })
    // Star id, odstranjen, preden je bil njegov kljuc znan.
    val prazen = KrogZaupanja().also { it.zdruzi(krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(h.id, h.kljuc, 1.0, poln.id))) }
    prazen.eno(samoUmik("umiki", "tv", "100", poln), krog(V("tv", n.kljuc, 200.0, h.id, h)))
    preveri("odstranjenega starega id-ja navaden clan ne vrne", !prazen.jeClan("tv"))
    preveri("s pravico ga vrne", prazen.eno(krog(V("tv", n.kljuc, 300.0, poln.id, poln))).jeClan("tv"))
    // Upravicena vrnitev, ki jo je prekrila odjava, gre s krogom naprej: naprava, ki krog dobi samo prek druge, bi sicer odstranitev stela za odprto.
    for (obrnjeno in listOf(false, true)) {
        val vir = nov(); val koraki = listOf(samoUmik("umiki", n.id, "100", poln), vrne(poln, 120.0), samoUmik("umiki", n.id, "150", n), vrne(h, 200.0))
        for (j in if (obrnjeno) koraki.reversed() + koraki else koraki) vir.eno(j)
        val sosed = nov().eno(vir.json()); val brezZaupanja = nov().also { it.zdruzi(vir.json(), preveriPodpise = true, porok = { false }) }
        preveri("dokaz o vrnitvi pride tudi prek druge naprave (obrnjeno $obrnjeno)", vir.jeClan(n.id) && sosed.jeClan(n.id) && "vrnitve" in sosed.json())
        preveri("dokaz gre tudi prek dveh naprav", nov().eno(sosed.json()).jeClan(n.id))
        preveri("krog z dokazom se umiri", !vir.also { it.eno(sosed.json()) }.zdruzi(sosed.json(), preveriPodpise = true, porok = { it == poln.id }))
        // Odstranitev pride za vrnitvijo in odjavo; vmes sosed dobi delno stanje (nakljucno zaporedje, seme 8).
        val a1 = nov(); val b1 = nov()
        for (j in listOf(vrne(poln, 120.0), samoUmik("umiki", n.id, "150", n), vrne(h, 200.0))) { a1.eno(j); b1.eno(a1.json()) }
        a1.eno(samoUmik("umiki", n.id, "100", poln)); b1.eno(a1.json(), a1.json())
        preveri("poznejsa vest o starejsi odstranitvi vrnjene ne odstrani", a1.jeClan(n.id) && b1.jeClan(n.id))
        val shr = Pomni(vir.json()); preveri("dokaz prezivi zagon", nov().eno(KrogZaupanja(shr).json()).jeClan(n.id))
        // Krajeven vpis (tudi po zagonu) dokaza ne izgubi; umik, ki pride za vrnitvijo, ga zajame.
        for (red in listOf(listOf(0, 1, 2), listOf(1, 0, 2), listOf(1, 2, 0))) {
            val sh = PomniKrog(); KrogZaupanja(sh).also { it.zdruzi(znani) }.kot(h).eno(*red.map { koraki[it] }.toTypedArray())
            val hub = KrogZaupanja(sh).kot(h); hub.dodaj(KrogZaupanja.Clan(n.id, n.kljuc, "N", "linux", 200.0, h.id))
            preveri("krajeven vpis dokaza ne izgubi ($red)", hub.jeClan(n.id) && nov().eno(hub.json()).jeClan(n.id))
        }
        // Odstranitev izvemo sele po zagonu: dokaz je bil shranjen, naprej pa brez odstranitve ne gre.
        val sh2 = PomniKrog(); KrogZaupanja(sh2).also { it.zdruzi(znani) }.eno(koraki[1], koraki[2], koraki[3]).also { preveri("brez odstranitve je zapis kroga kot doslej", "vrnitve" !in it.json()) }
        val poZagonu = KrogZaupanja(sh2).eno(koraki[0])
        val sh3 = PomniKrog(); KrogZaupanja(sh3).also { it.zdruzi(znani) }.eno(koraki[2], koraki[3], koraki[1])      // dokaz pride zadnji in v krogu nicesar ne spremeni
        preveri("dokaz brez druge spremembe je shranjen", KrogZaupanja(sh3).eno(koraki[0]).let { it.jeClan(n.id) && nov().eno(it.json()).jeClan(n.id) })
        preveri("dokaz prezivi zagon tudi pred odstranitvijo", poZagonu.jeClan(n.id) && nov().eno(poZagonu.json()).jeClan(n.id))
        // Pristen dokaz ne konca novejse odstranitve; dokaz medtem odstranjenega podpisnika ne velja.
        val novejsa = nov().eno(samoUmik("umiki", n.id, "180", poln), vir.json(), vrne(h, 200.0))
        preveri("star dokaz novejse odstranitve ne konca", !novejsa.jeClan(n.id))
        val bivsi = N(); val brezNjega = nov().also { it.zdruzi(krog(V(bivsi.id, bivsi.kljuc, 1.0, poln.id, poln)), preveriPodpise = true) }
        fun KrogZaupanja.oba(j: String) = zdruzi(j, preveriPodpise = true, porok = { it == poln.id || it == bivsi.id })
        brezNjega.oba(samoUmik("umiki", bivsi.id, "50", poln)); brezNjega.oba(samoUmik("umiki", n.id, "100", poln))
        brezNjega.oba("""{"v":1,"clani":{},"vrnitve":{"${n.id}":{"${bivsi.id}":{"kljuc":"${n.kljuc}","platforma":"linux","dodano":130,"podpis":"${podpisi(bivsi, KrogZaupanja.podatkiClana(n.id, n.kljuc, "linux", 130.0, bivsi.id))}"}}}}""")
        brezNjega.oba(vrne(h, 200.0))
        preveri("dokaz odstranjenega podpisnika ne velja", !brezNjega.jeClan(n.id))
        // Ponarejen dokaz: podpis navadnega clana ali spremenjen cas ne konca odstranitve.
        val pon = nov().eno(samoUmik("umiki", n.id, "100", poln), vrne(h, 200.0))
        for (kdo in listOf(h, poln)) {
            val lazen = """{"v":1,"clani":{},"vrnitve":{"${n.id}":{"${kdo.id}":{"kljuc":"${n.kljuc}","platforma":"linux","dodano":130,"podpis":"${podpisi(h, KrogZaupanja.podatkiClana(n.id, n.kljuc, "linux", 130.0, kdo.id))}"}}}}"""
            pon.eno(lazen, vrne(h, 200.0))
            preveri("ponarejen dokaz naprave ne vrne", !pon.jeClan(n.id))
        }
        preveri("naprava, ki podpisnika ne priznava, dokaza ne sprejme", "vrnitve" !in brezZaupanja.json())
    }
    // Odjavljeno vrne navaden clan; kar vrnjena podpise v ISTEM krogu, velja najpozneje ob naslednji izmenjavi.
    val tretja = N(); val zTretjo = nov().eno(samoUmik("umikiPrej", n.id, "100", n))
    val skupaj = krog(V(n.id, n.kljuc, 200.0, h.id, h), V(tretja.id, tretja.kljuc, 210.0, n.id, n))
    zTretjo.eno(skupaj, skupaj)
    preveri("vnos vrnjene naprave velja ob naslednji izmenjavi", zTretjo.jeClan(n.id) && zTretjo.jeClan(tretja.id))
    // Naprava, vrnjena pred to razlicico, ostane, tudi ce umik izvemo sele zdaj (stanje 39f2e8de: stevci ze obstajajo, oznake vrnitve ne).
    val clan = N(); val stara = Pomni(krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(clan.id, clan.kljuc, 1.0, poln.id), V(n.id, n.kljuc, 200.0, clan.id, clan)))
    stara.m[KrogZaupanja.KLJUC_UMIKOV] = "{}"
    KrogZaupanja(stara)
    val nad = KrogZaupanja(stara); nad.zdruzi(samoUmik("umiki", n.id, "100", poln), preveriPodpise = true, porok = { it == poln.id })
    preveri("vrnitev izpred te razlicice ostane", nad.jeClan(n.id))
}

/** Star id ne pove, cigav je: odstranitev podpise tudi umik id-ja iz kljuca (varnostni pregled Linuxa, 27. 12. 2026). */
private fun starIdOdstranjen() {
    val poln = N(); val h = N(); val x = N(); val jaz = N()
    fun osnova() = krog(V(poln.id, poln.kljuc, 1.0, poln.id), V(h.id, h.kljuc, 1.0, poln.id), V(jaz.id, jaz.kljuc, 1.0, poln.id))
    fun nov(sh: PomniKrog = PomniKrog(), kdo: N = jaz) = KrogZaupanja(sh).also { it.zdruzi(osnova()) }.kot(kdo)
    val vnos = krog(V("tv-x", x.kljuc, 70.0, h.id, h))
    val porok = nov(kdo = poln).also { it.zdruzi(vnos); check(it.umakni("tv-x", poln.id, 100.0)) }
    val umik = """{"v":1,"clani":{},"umiki":${JsonLahki.objekt(porok.json())!!.surovo("umiki")}}"""
    val navaden = krog(V(x.id, x.kljuc, 200.0, h.id, h))
    val zmota = listOf(poln, h, jaz).map { krog(V("tv-x", it.kljuc, 80.0, h.id, h)) }
    val poti = listOf(listOf(umik, vnos, navaden), listOf(vnos, umik, navaden), listOf(umik, navaden, vnos), listOf(navaden, vnos, umik), listOf(navaden, umik, vnos), listOf(vnos, navaden, umik),
        listOf(porok.json(), navaden)) + zmota.flatMap { z -> listOf(listOf(z, umik, vnos, navaden), listOf(umik, z, navaden, vnos), listOf(navaden, z, umik)) }
    for (sredisce in listOf(false, true)) for ((i, pot) in poti.withIndex()) for (zagon in listOf(false, true)) {
        val sh = PomniKrog(); var k = nov(sh)
        fun prejmi(j: String, zaseden: Boolean = false) = k.zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, zaseden = { zaseden }, porok = { it == poln.id })
        for (j in pot) { prejmi(j); if (zagon) k = KrogZaupanja(sh).kot(jaz) }
        val kje = "sredisce $sredisce, pot $i, zagon $zagon"
        preveri("naprave, odstranjene pod starim id-jem, navaden clan pod novim ne vrne ($kje)", !k.jeClan(x.id))
        // Vnos starega id-ja z nasim kljucem ne konca tuje odstranitve.
        prejmi(krog(V("tv-x", jaz.kljuc, 210.0, h.id, h)), true); prejmi(krog(V(x.id, x.kljuc, 220.0, h.id, h))); prejmi(krog(V("tv-x", x.kljuc, 230.0, h.id, h)))
        preveri("vnos s kljucem prejemnika tuje odstranitve ne konca ($kje)", !k.jeClan(x.id) && k.clan("tv-x")?.kljuc != x.kljuc)
        preveri("napacen kljuc starega id-ja zakonitih naprav ne odstrani ($kje)", k.jeClan(poln.id) && k.jeClan(h.id) && k.jeClan(jaz.id))
        prejmi(krog(V(x.id, x.kljuc, 300.0, poln.id, poln)))
        preveri("poln dostop jo vrne ($kje)", k.jeClan(x.id))
    }
    // Vrnjena pod starim id-jem naprava ni vec umaknjena niti pod id-jem iz kljuca (dovoljenja se vodijo po njem).
    for (krajevno in listOf(false, true)) {
        val sh = PomniKrog(); val k = nov(sh).also { it.zdruzi(vnos) }
        fun od(j: String) = k.zdruzi(j, preveriPodpise = true, porok = { it == poln.id })
        od(umik); preveri("odstranjena je umaknjena pod obema id-jema", k.jeUmaknjen("tv-x") && k.jeUmaknjen(x.id))
        if (krajevno) k.dodaj(KrogZaupanja.Clan("tv-x", x.kljuc, "X", "linux", 300.0, jaz.id)) else od(krog(V("tv-x", x.kljuc, 300.0, poln.id, poln)))
        for (kr in listOf(k, KrogZaupanja(sh).kot(jaz))) preveri("vrnjena pod starim id-jem ni vec umaknjena (krajevno $krajevno)", kr.jeClan("tv-x") && !kr.jeUmaknjen("tv-x") && !kr.jeUmaknjen(x.id))
    }
    // Odstranitev starejse razlicice pozna samo ime: zavrnjen vnos z nasim kljucem je ne konca.
    val samoIme = nov().also { it.zdruzi(samoUmik("umiki", "tv-x", "100", poln), preveriPodpise = true, porok = { i -> i == poln.id }) }
    for ((j, zaseden) in listOf(krog(V("tv-x", jaz.kljuc, 210.0, h.id, h)) to true, krog(V("tv-x", x.kljuc, 230.0, h.id, h)) to false)) samoIme.zdruzi(j, preveriPodpise = true, zaseden = { zaseden }, porok = { it == poln.id })
    preveri("zavrnjen vnos ne odpre imena", !samoIme.jeClan("tv-x"))
    // Odstranitev starejse razlicice (samo ime), kljuc pride z njo ali za njo: izid ni odvisen od zagona.
    for (sredisce in listOf(false, true)) for (zagon in listOf(false, true)) {
        val sh = PomniKrog(); var k = nov(sh)
        fun od(j: String) = k.zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == poln.id })
        od(samoUmik("umiki", "tv-x", "100", poln)); od(vnos); if (zagon) k = KrogZaupanja(sh).kot(jaz)
        preveri("samo ime: odstranjena tudi pod id-jem iz kljuca (sredisce $sredisce, zagon $zagon)", k.jeOdstranjena(x.id) && k.jeOdstranjena("tv-x"))
        od(navaden); preveri("samo ime: navaden clan je ne vrne (sredisce $sredisce, zagon $zagon)", !k.jeClan(x.id))
        od(krog(V(x.id, x.kljuc, 300.0, poln.id, poln))); preveri("samo ime: poln dostop jo vrne (sredisce $sredisce, zagon $zagon)", k.jeClan(x.id))
        od(samoUmik("umiki", x.id, "400", x)); check(!k.jeClan(x.id))
        od(krog(V(x.id, x.kljuc, 500.0, h.id, h))); preveri("samo ime: po vrnitvi in lastni odjavi jo vrne vsak clan (sredisce $sredisce, zagon $zagon)", k.jeClan(x.id))
    }
    // Staro ime vrnjene naprave vrne samo poln dostop, ne glede na to, ali je bil kljuc znan pred umikom.
    for (u in listOf(umik, samoUmik("umiki", "tv-x", "100", poln))) for (pot in listOf(listOf(u, vnos), listOf(vnos, u))) for (zagon in listOf(false, true)) {
        val sh = PomniKrog(); var k = nov(sh)
        fun od(j: String) { k.zdruzi(j, preveriPodpise = true, porok = { it == poln.id }); if (zagon) k = KrogZaupanja(sh).kot(jaz) }
        for (j in pot + krog(V(x.id, x.kljuc, 150.0, poln.id, poln)) + krog(V("tv-x", x.kljuc, 230.0, h.id, h))) od(j)
        preveri("staro ime vrnjene naprave navaden clan ne vrne (kljuc prej ${pot[0] == vnos}, zagon $zagon)", k.jeClan(x.id) && !k.jeClan("tv-x"))
        od(krog(V("tv-x", x.kljuc, 300.0, poln.id, poln))); preveri("poln dostop vrne tudi staro ime", k.jeClan("tv-x") && k.jeClan(x.id))
    }
    // Vrnitev s pravico konca tudi odstranitev samo po imenu: po njej in lastni odjavi napravo vrne vsak clan, tudi na napravi, ki krog dobi za nami.
    fun KrogZaupanja.od(j: String) = apply { zdruzi(j, preveriPodpise = true, porok = { it == poln.id }) }
    val ime = samoUmik("umiki", "tv-x", "100", poln); val sorodni = krog(V(x.id + "-os", x.kljuc, 60.0, h.id, h))
    val vrnitev = krog(V(x.id, x.kljuc, 150.0, poln.id, poln)); val odjava = samoUmik("umiki", x.id, "400", x); val spet = krog(V(x.id, x.kljuc, 500.0, h.id, h))
    for ((i, pot) in listOf(listOf(vnos, sorodni, ime, vrnitev), listOf(ime, vrnitev, vnos), listOf(ime, vnos, vrnitev)).withIndex()) {
        val sh = PomniKrog(); val k = nov(sh); for (j in pot + odjava) k.od(j)
        check(!k.jeClan(x.id)); k.od(spet)
        preveri("po vrnitvi in odjavi jo vrne vsak clan (pot $i)", k.jeClan(x.id) && KrogZaupanja(sh).kot(jaz).jeClan(x.id))
        preveri("dokaz o vrnitvi gre naprej tudi za odstranitev samo po imenu (pot $i)", nov().od(ime).od(vnos).od(k.json()).jeClan(x.id))
    }
    // Vrnitev, prejeta pred kljucem starega imena, velja tudi, ce napravo potem odjavi to sredisce samo.
    val tu = nov().od(ime).od(vrnitev).od(vnos)
    for (id in listOf("tv-x", x.id)) tu.umakni(id, jaz.id, 400.0, odjava = true)
    check(!tu.jeClan(x.id)); preveri("po krajevni odjavi jo vrne vsak clan", tu.od(spet).jeClan(x.id))
    // Dokaz prezivi zagon, tudi ko je vnos se v krogu: podpisnik lahko odide in vnos prekrije navaden clan (primerjava z Linuxom, 27. 12. 2026).
    val odhod = samoUmik("umiki", poln.id, "200", poln)
    val krogi = listOf(false, true).map { zagon ->
        val sh = PomniKrog(); var k = nov(sh).od(vnos).od(umik).od(vrnitev); if (zagon) k = KrogZaupanja(sh).kot(jaz)
        k.od(odhod).od(spet); check(k.clan(x.id)?.dodal == h.id); k.json()
    }
    preveri("dokaz o vrnitvi prezivi zagon in odhod podpisnika", krogi[0] == krogi[1] && JsonLahki.objekt(krogi[0])?.objekt("vrnitve")?.ima(x.id) == true)
    // Vrnitev naprave ne vrne njenega odstranjenega starega imena, tudi ce vnos pride pred umikom (primerjava z Linuxom, seme 72).
    val poznoIme = krog(V("tv-x", x.kljuc, 145.0, h.id, h))
    for ((i, pot) in listOf(listOf(vrnitev, poznoIme, ime), listOf(vrnitev, ime, poznoIme), listOf(ime, poznoIme, vrnitev), listOf(poznoIme, vrnitev, ime), listOf(vrnitev, poznoIme, samoUmik("umikiPrej", "tv-x", "100", poln))).withIndex())
        preveri("staro ime po vrnitvi naprave ostane odstranjeno (pot $i)", nov().also { k -> pot.forEach { j -> k.od(j) } }.let { it.jeClan(x.id) && !it.jeClan("tv-x") })
    // Dokaz si zapomnimo tudi pred umikom: podpisnik odide, vnos prekrije navaden clan, sele nato pride odstranitev drugega.
    val drugi = N(); val zgodnji = nov().od(krog(V(drugi.id, drugi.kljuc, 1.0, poln.id, poln))).od(vrnitev).od(odhod).od(spet)
    zgodnji.zdruzi(samoUmik("umiki", x.id, "100", drugi), preveriPodpise = true, porok = { it == drugi.id })
    preveri("dokaz, prejet pred umikom, gre naprej", JsonLahki.objekt(zgodnji.json())?.objekt("vrnitve")?.ima(x.id) == true)
    // Odjavljena naprava, ki ji je poln dostop odstranil staro ime: vnos imena in umik prideta v istem krogu ali loceno (primerjava z Linuxom, seme 83).
    // Vnos pred umikom v locenem krogu se zavrze; naprave posiljajo cel krog, zato pride znova.
    val clanica = krog(V(x.id, x.kljuc, 5.0, poln.id, poln)); val odsla = samoUmik("umiki", x.id, "80", x); val nazaj = krog(V(x.id, x.kljuc, 200.0, h.id, h))
    val obojeU = vnos.replace("\"umiki\":{}", ime.substring(ime.indexOf("\"umiki\"")).dropLast(1)); check(JsonLahki.objekt(obojeU)?.objekt("umiki")?.ima("tv-x") == true)
    val imePrej = samoUmik("umikiPrej", "tv-x", "100", poln); val obojeP = vnos.dropLast(1) + "," + imePrej.substring(imePrej.indexOf("\"umikiPrej\""))
    for (vnosPrej in listOf(50.0, 70.0)) for (sredisce in listOf(false, true)) for (jamci in listOf(false, true)) for ((i, pot) in listOf(listOf(obojeU), listOf(obojeP), listOf(vnos, ime, vnos), listOf(ime, vnos)).withIndex()) {
        val k = nov(); fun od(j: String) = k.zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, sosedJamci = jamci, porok = { it == poln.id })
        od(if (vnosPrej == 50.0) clanica else krog(V(x.id, x.kljuc, 55.0, h.id, h))); od(odsla); check(!k.jeClan(x.id))
        for (j in pot) od(j)
        val se = nov().od(k.json())
        od(nazaj); preveri("odjavljeno in pod starim imenom odstranjeno napravo vrne samo poln dostop (vnos $vnosPrej, sredisce $sredisce, jamci $jamci, pot $i)", !k.jeClan(x.id) && !k.jeClan("tv-x") && !se.od(nazaj).jeClan(x.id))
        od(krog(V(x.id, x.kljuc, 300.0, poln.id, poln))); preveri("odjavljeno in odstranjeno vrne poln dostop (pot $i)", k.jeClan(x.id) && !k.jeClan("tv-x"))
    }
    // Naprava, ki ima dve stari imeni in se odjavi, se s kodo spet vpise pod svojim (pregled 12m, 27. 12. 2026).
    val svoje = nov().od(krog(V("tv-a", x.kljuc, 5.0, poln.id, poln))).od(krog(V("tv-b", x.kljuc, 50.0, h.id, h))); check(svoje.jeClan("tv-a") && svoje.jeClan("tv-b"))
    for (i in listOf("tv-b", "tv-a")) check(svoje.umakni(i, jaz.id, 80.0, odjava = true)); check(!svoje.jeClan("tv-a") && !svoje.jeClan("tv-b"))
    preveri("drugo ime ne zapre vpisa pod svojim imenom", svoje.smeVpisati("tv-a", x.kljuc, vrne = true) && !svoje.smeVpisati("tv-a", x.kljuc, vrne = false))
    preveri("pod neznanim imenom vpisa ni", !svoje.smeVpisati("tv-c", x.kljuc, vrne = true))
    // Neveljaven vnos imena ne drzi in ga ne prevzame (zaporedja 54, 61, 101 iz primerjave z Linuxom).
    val prosto = krog(V("tv-x", x.kljuc, 40.0, h.id, h)); val drug = N(); val clanDrug = krog(V(drug.id, drug.kljuc, 1.0, poln.id, poln)); val vzame = krog(V("tv-x", drug.kljuc, 250.0, h.id, h))
    val odstranjen = samoUmik("umiki", x.id, "100", poln); val pozno = samoUmik("umikiPrej", x.id, "100", poln)
    for ((i, pot) in listOf(listOf(odstranjen, prosto), listOf(prosto.dropLast(1) + "," + pozno.substring(pozno.indexOf("\"umikiPrej\"")))).withIndex()) {
        val k = nov().od(clanDrug); if (i == 0) k.od(clanica); for (j in pot) k.od(j)
        check(!k.jeClan(x.id) && !k.jeClan("tv-x")); k.od(vzame)
        preveri("ime odstranjene naprave, ki ga ni imela, je prosto (pot $i)", k.clan("tv-x")?.kljuc == drug.kljuc && !k.jeClan(x.id))
    }
    // Navaden clan s pripisanim odstranjenim imenom prej neznani napravi ne podtakne odstranitve po odstranitvi imena (pregled 12p, najdba 1).
    val prosta = nov().od(ime).od(krog(V("tv-x", x.kljuc, 150.0, h.id, h))); check(!prosta.jeClan("tv-x"))
    preveri("vpis odstranjenega imena ne zapre vstopa napravi", prosta.od(krog(V(x.id, x.kljuc, 200.0, h.id, h))).jeClan(x.id))
    // Odjava x, odstranitev neznane d in vnos d pod starim imenom v istem krogu: odstranjena d vrnitve x ne potrdi vec (Linux, seme 401).
    val d = N()
    fun podpisan(id: String, cas: String, kdo: N) = JsonLahki.objekt(samoUmik("umiki", id, cas, kdo))!!.objekt("umiki")!!.objekt(id)!!.let {
        """"$id":{"${kdo.id}":{"umaknjeno":${it.stevilo("umaknjeno")},"podpis":"${it.nizAli("podpis")}"}}""" }
    val skupaj = krog(V("pc-star", d.kljuc, 33.0, x.id, x)).dropLast(1) + ""","odstranitve":{${podpisan(x.id, "12", x)},${podpisan(d.id, "13", poln)}}}"""
    for (sredisce in listOf(false, true)) {
        val k = nov().also { it.zdruzi(krog(V(x.id, x.kljuc, 6.0, poln.id))) }
        fun od(j: String) = k.zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it == poln.id })
        od(krog(V(x.id, x.kljuc, 23.0, d.id, d))); check(k.jeClan(x.id)); od(skupaj)
        preveri("odstranjena naprava v istem krogu ne potrdi vrnitve odjavljene (sredisce $sredisce)", !k.jeClan(x.id) && !k.jeClan("pc-star"))
        preveri("polni in navadni clani ostanejo (sredisce $sredisce)", k.jeClan(poln.id) && k.jeClan(h.id))
    }
    val drzi = nov().od(clanDrug).od(krog(V("tv-x", drug.kljuc, 2.0, poln.id, poln)))
    val prevzem = krog(V("tv-x", x.kljuc, 40.0, poln.id, poln)); drzi.od(prevzem.dropLast(1) + "," + pozno.substring(pozno.indexOf("\"umikiPrej\"")))
    preveri("odstranjena naprava ne vzame imena veljavni", drzi.clan("tv-x")?.kljuc == drug.kljuc)
    // Isti podpisnik je isto ime potrdil dvema napravama: vrnitev prve ostane (zaporedje 81-297).
    val dvoje = nov().od(clanDrug).od(clanica).od(krog(V("tv-x", drug.kljuc, 150.0, poln.id, poln))).od(krog(V("tv-x", x.kljuc, 120.0, poln.id, poln)))
    dvoje.od(odstranjen).od(samoUmik("umiki", x.id, "160", x)).od(krog(V(x.id, x.kljuc, 200.0, h.id, h)))
    preveri("vrnitev velja, ceprav ima ime zdaj druga naprava", dvoje.jeClan(x.id))
    // Ponovljen krog stanja ne zapisuje znova (nas stari id, ki ga je podpisal navaden clan).
    var zapisov = 0
    val stevec = object : HubUsmerjevalnik.Shramba by PomniKrog() { override fun pisi(kljuc: String, vrednost: String) { zapisov++ } }
    val nas = krog(V("tv-jaz", jaz.kljuc, 80.0, h.id, h)); val pisec = KrogZaupanja(stevec).also { it.zdruzi(osnova()) }.kot(jaz).od(nas).od(nas)
    zapisov = 0; pisec.od(nas); preveri("ponovljen krog ne pise v shrambo ($zapisov)", zapisov == 0)
    // Nadgradnja: odstranitev starega imena, ki je bila ze pred njo koncana, ostane koncana.
    val stara = PomniKrog(); nov(stara).od(krog(V("tv-x", x.kljuc, 150.0, h.id, h)))
    val stariUmik = samoUmik("umikiPrej", "tv-x", "100", poln).let { it.substring(it.indexOf("\"umikiPrej\"")) }
    val prej = PomniKrog().also { it.pisi(KrogZaupanja.KLJUC_SHRAMBE, stara.beri(KrogZaupanja.KLJUC_SHRAMBE)!!.dropLast(1) + "," + stariUmik) }
    check(JsonLahki.objekt(prej.beri(KrogZaupanja.KLJUC_SHRAMBE)!!)?.objekt("umikiPrej")?.ima("tv-x") == true)
    val nadgrajena = KrogZaupanja(prej).kot(jaz); check(nadgrajena.jeClan("tv-x"))
    preveri("nadgradnja ne odpre ze koncane odstranitve", nadgrajena.od(samoUmik("umiki", "tv-x", "400", x)).od(krog(V("tv-x", x.kljuc, 500.0, h.id, h))).jeClan("tv-x"))
    // Umik samo enega od id-jev naprave, ki je v krogu se pod drugim, je ne odstrani.
    val z = nov(kdo = poln).also { it.zdruzi(vnos); it.zdruzi(krog(V(x.id, x.kljuc, 60.0, h.id, h))) }
    preveri("umik starega id-ja ohrani napravo pod drugim", z.umakni("tv-x", poln.id, 100.0) && z.jeClan(x.id))
}

/**
 * Neodvisen model skupne tabele (Android in Linux, 27. 12. 2026) proti KrogZaupanja, nakljucna zaporedja. Vsa dejstva pridejo trikrat,
 * kot v resnicnem omrezju; izid ne sme biti odvisen od vrstnega reda. Tretji krog dobi vse samo prek drugega.
 */
private fun nakljucnaPrimerjava() {
    val nak = java.util.Random((System.getProperty("seme") ?: "27122026").toLong())
    val p1 = N(); val p2 = N(); val c = N(); val a = N(); val b = N(); val n = N()
    val idji = listOf(n.id, n.id + "-os")
    class D(val vrsta: Char, val id: String, val cas: Int, val kdo: N)
    val osnova = krog(*(listOf(p1, p2, c, a, b).map { V(it.id, it.kljuc, 1.0, p1.id, p1) } + V(n.id, n.kljuc, 1.0, p1.id, p1)).toTypedArray())
    fun clanica(d: List<D>, polni: Set<String>, id: String): Boolean {
        val od = d.filter { it.vrsta == 'O' && it.kdo.id in polni }.maxOfOrNull { it.cas } ?: 0
        val zadnji = maxOf(od, d.filter { it.vrsta == 'L' }.maxOfOrNull { it.cas } ?: 0)
        val vnosi = d.filter { it.vrsta == 'V' } + D('V', n.id, 1, p1)
        val vrnitev = vnosi.filter { it.kdo.id in polni }.maxOfOrNull { it.cas } ?: 0
        return vnosi.any { it.id == id && it.cas >= zadnji && (od == 0 || vrnitev > od || it.kdo.id in polni) }
    }
    var primerov = 0; val razlike = ArrayList<String>()
    fun oceni(opis: String, prav: Boolean) { preverb++; if (!prav) razlike.add(opis) }
    repeat((System.getProperty("krogov") ?: "400").toInt()) { st ->
        val casi = (10..99).shuffled(nak).iterator()
        val d = List(2 + nak.nextInt(5)) {
            when (nak.nextInt(5)) {
                0, 1 -> D('O', idji[nak.nextInt(2)], casi.next(), if (nak.nextBoolean()) p1 else p2)
                2 -> D('L', idji[nak.nextInt(2)], casi.next(), n)
                else -> D('V', idji[nak.nextInt(2)], casi.next(), listOf(p1, p2, c)[nak.nextInt(3)])
            }
        }
        val sredisce = nak.nextBoolean()
        fun KrogZaupanja.prejmi(j: String, polni: Set<String>) = zdruzi(j, preveriPodpise = !sredisce, varujUmike = sredisce, porok = { it in polni })
        fun json(f: D) = if (f.vrsta == 'V') krog(V(f.id, n.kljuc, f.cas.toDouble(), f.kdo.id, f.kdo)) else samoUmik(if (nak.nextBoolean()) "umiki" else "umikiPrej", f.id, "${f.cas}", f.kdo)
        val vsi = setOf(p1.id, p2.id); val polni = listOf(vsi, setOf(p1.id), setOf(p2.id), emptySet())[nak.nextInt(4)]
        val opis = { d.joinToString { "${it.vrsta}${if (it.id == n.id) "" else "os"}@${it.cas}/${when (it.kdo) { p1 -> "p1"; p2 -> "p2"; c -> "c"; else -> "n" }}" } + " polni ${polni.map { if (it == p1.id) "p1" else "p2" }} sredisce $sredisce" }
        val shramba = PomniKrog(); var k = KrogZaupanja(shramba).also { it.zdruzi(osnova) }.kot(a)
        val zadnji = d.shuffled(nak)
        repeat(3) { for (f in if (it == 0) zadnji else d.shuffled(nak)) { k.prejmi(json(f), polni); if (nak.nextInt(6) == 0) k = KrogZaupanja(shramba).kot(a) } }
        for (id in idji) oceni("model: ${id == n.id} pricakovano ${clanica(d, polni, id)} #$st [${opis()}] vrstni red ${zadnji.map { it.cas }}", k.jeClan(id) == clanica(d, polni, id))
        // Prek tretje naprave: A prizna oba, B samo svoje.
        val ka = KrogZaupanja().also { it.zdruzi(osnova) }.kot(a); val kb = KrogZaupanja().also { it.zdruzi(osnova) }.kot(b)
        repeat(3) { for (f in d.shuffled(nak)) { ka.prejmi(json(f), vsi); if (nak.nextInt(3) == 0) kb.prejmi(ka.json(), polni) } }
        repeat(3) { kb.prejmi(ka.json(), polni) }
        for (id in idji) {
            if (polni == vsi) oceni("prek tretje enako #$st [${opis()}]", kb.jeClan(id) == ka.jeClan(id))
            else oceni("prek tretje odstranjena ne ostane #$st ${id == n.id} [${opis()}]", !kb.jeClan(id) || clanica(d, polni, id))
        }
        oceni("krog se umiri #$st [${opis()}]", !kb.prejmi(ka.json(), polni) && ka.json().let { ka.prejmi(kb.json(), vsi); ka.prejmi(kb.json(), vsi); !ka.prejmi(kb.json(), vsi) })
        primerov++
    }
    check(razlike.isEmpty()) { "NAPAKA: ${razlike.size} razlik v $primerov zaporedjih\n" + razlike.sortedBy { it.length }.take(8).joinToString("\n") }
    println("KrogSosedTest: $primerov nakljucnih zaporedij")
}
