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

fun main(args: Array<String>) {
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
        var prosto = 0
        fun krogOdgovori(): Boolean { val t = Thread { k.clani() }; t.isDaemon = true; t.start(); t.join(3000); return !t.isAlive }
        k.zdruzi(krog(V("tablica", n.kljuc, 90.0, sosed.id, sosed)), preveriPodpise = true,
            zaseden = { if (krogOdgovori()) prosto++; false }, porok = { if (krogOdgovori()) prosto++; false })
        preveri("krog med vprasanjem odgovarja drugim nitim ($prosto)", prosto == 2)
    }
    fun vpis(porok: String) = televizor().let { it.zdruzi(krog(V("tablica", n.kljuc, 90.0, sosed.id, sosed)), preveriPodpise = true,
        zaseden = { i -> i == "tablica" }, porok = { d -> d == porok }); it.jeClan("tablica") }
    preveri("seznanjen id brez kljuca dobi kljuc samo od poroka", !vpis("") && vpis(sosed.id))

    // Vez: jamstvo ima samo dostop, ki ga je dal uporabnik sam.
    val mapa = File(args[0], "si/safeer/tv/cast")
    preveri("mesh.trust vprasa za prijavljenega soseda", "preveriPodpise = true, sosedJamci = sosedJamci(sosedId),\n                        zaseden = ::jeZaseden, porok = { it == lastniId || sosedJamci(it) })" in File(mapa, "HubUsmerjevalnik.kt").readText())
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
        o.zdruzi(krog(V(w.id, w.kljuc, 200.0, h.id, h)), preveriPodpise = !sredisce, varujUmike = sredisce)
        preveri("znova seznanjena naprava je spet clan, umik ostane zapisan (sredisce $sredisce)", o.jeClan(w.id) && stevec > 0 && o.stUmikov(w.id) == stevec && o.stUmikov(w.id + "-os") > 0)
    }
    // Star id (ni izpeljan iz kljuca) ima svoj stevec umikov, ki prezivi vrnitev.
    N().let { n -> KrogZaupanja().also { it.zdruzi(krog(V("zz-star", n.kljuc, 1.0, "x"))) }.let { k ->
        k.umakni("zz-star", "x", 100.0); k.zdruzi(krog(V("zz-star", n.kljuc, 200.0, "x")))
        preveri("stevec umikov starega id-ja", k.jeClan("zz-star") && k.stUmikov("zz-star") == 1)
    } }
    // Pretekli umik zakonito vrnjene naprave ostane zapisan, a o clanstvu ne odloca: televizor brez preverljivega podpisa jo se vedno vidi.
    N("-control").let { n -> N().let { tuj ->
        val a = KrogZaupanja(); var odvzeti = emptySet<String>()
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
        s.zdruzi(koncni, varujUmike = true)
        preveri("naprava, ki je bila ob umiku ugasnjena, odvzame dovoljenja", s.jeClan(n.id) && pri == setOf(n.id, n.jedro) && s.stUmikov(n.jedro) == 1)
        pri = emptySet(); s.zdruzi(koncni, varujUmike = true)
        preveri("ponovljen krog ne odvzame znova", pri.isEmpty() && s.stUmikov(n.jedro) == 1)
        val st = KrogZaupanja().also { it.zdruzi(krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 1.0, tuj.id))) }
        st.zdruzi(koncni.replace("\"${n.id}\":{\"kljuc\"", "\"x\":{\"kljuc\""), varujUmike = true)
        preveri("pretekli umik brez vnosa o vrnitvi napravo umakne", st.jeUmaknjen(n.id))
        val np = KrogZaupanja().also { it.zdruzi(krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 1.0, tuj.id))) }
        np.zdruzi(koncni, preveriPodpise = true)
        preveri("nepodpisanega preteklega umika sosed ne sprejme", np.stUmikov(n.jedro) == 0)
        // Umaknjeno drugje, znova seznanjeno pri nas; umik pride sele potem in nove seznanitve ne razveljavi.
        val h = KrogZaupanja().also { x ->
            x.zdruzi(krog(V(tv.id, tv.kljuc, 1.0, tv.id), V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 1.0, tuj.id)))
            x.lastniKljuc = tv.kljuc
            x.podpisnik = { b -> Signature.getInstance("SHA256withECDSA").run { initSign(tv.par.private); update(b); Base64.getEncoder().encodeToString(sign()) } }
            x.dodaj(KrogZaupanja.Clan(n.id, n.kljuc, "N", "linux", 300.0, tv.id))
        }
        h.zdruzi(koncni, varujUmike = true)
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
            x.zdruzi(koncni, varujUmike = true)
            preveri("umik izpred nadgradnje pravic ne vzame (zagon $zagon)", x.jeClan(n.id) && odvzeto.isEmpty() && x.stUmikov(n.id) == 0)
        }
        KrogZaupanja(nad).let { x ->
            x.umakni(n.id, tuj.id, 400.0)
            preveri("nov umik po nadgradnji pravice vzame", x.stUmikov(n.id) == 2 && x.jeUmaknjen(n.id))
        }
        // Zapis ob nadgradnji prezivi zagon pred prvim starim umikom.
        val nad3 = Pomnilnik().also { it.m[KrogZaupanja.KLJUC_SHRAMBE] = vrnjena }
        KrogZaupanja(nad3); KrogZaupanja(nad3).let { x ->
            x.zdruzi(koncni, varujUmike = true)
            preveri("umik po ponovnem zagonu nadgrajene naprave pravic ne vzame", x.stUmikov(n.id) == 0)
            // Umaknjena in vrnjena PO nadgradnji, oboje izvemo hkrati: pravice izpred umika padejo.
            val vir = KrogZaupanja().also { it.zdruzi(vrnjena); it.umakni(n.id, tuj.id, 400.0); it.zdruzi(krog(V(n.id, n.kljuc, 500.0, tuj.id, tuj))) }
            var odvzeto = emptySet<String>(); x.obUmiku = { odvzeto = it }
            x.zdruzi(vir.json(), varujUmike = true)
            preveri("umik in vrnitev po nadgradnji pravice vzameta", x.jeClan(n.id) && n.jedro in odvzeto && x.stUmikov(n.id) == 2)
        }
        // Uporabnik je vrnjeni napravi tu sam odprl dostop; stari umik, ki pride za tem, ga ne zapre, zetoni pa padejo.
        val u = KrogZaupanja(Pomnilnik()); u.zdruzi(vrnjena, varujUmike = true)
        var zaprto = emptySet<String>(); u.obUmiku = { zaprto = it }
        u.uporabnikDolocil(n.jedro)
        u.zdruzi(koncni, varujUmike = true)
        preveri("dostop, ki ga je uporabnik odprl po vrnitvi, ostane", zaprto.isEmpty() && u.stUmikov(n.id) == 2)
        // Zapis o tem umiku prezivi ponovni zagon, sicer bi stari zetoni oziveli.
        val pom = Pomnilnik(); KrogZaupanja(pom).let { x -> x.zdruzi(vrnjena, varujUmike = true); x.uporabnikDolocil(n.jedro); x.zdruzi(koncni, varujUmike = true) }
        preveri("stevec umika se shrani tudi, ko dostop ostane", KrogZaupanja(pom).stUmikov(n.id) == 2)
        // Sosed poslje star umik drugega id-ja iste naprave, ki ga tu nismo nikoli videli: dovoljenja izpred nadgradnje ostanejo.
        val drugId = n.id.take(KrogZaupanja.DOLZINA_ID_IZ_KLJUCA) + "-star"
        val nad2 = Pomnilnik().also { it.m[KrogZaupanja.KLJUC_SHRAMBE] = vrnjena }
        KrogZaupanja(nad2).let { x ->
            var odvzeto = emptySet<String>(); x.obUmiku = { odvzeto = it }
            val vir = KrogZaupanja().also { it.zdruzi(krog(V(tuj.id, tuj.kljuc, 1.0, tuj.id), V(n.id, n.kljuc, 200.0, tuj.id, tuj), V(drugId, n.kljuc, 1.0, tuj.id))); it.umakni(drugId, tuj.id, 100.0) }
            x.zdruzi(vir.json(), varujUmike = true)
            preveri("star umik drugega id-ja dovoljenj naprave ne vzame ($odvzeto)", n.jedro !in odvzeto && x.stUmikov(n.jedro) == 0)
        }
    } }
    println("KrogSosedTest: $preverb preverb v redu.")
}
