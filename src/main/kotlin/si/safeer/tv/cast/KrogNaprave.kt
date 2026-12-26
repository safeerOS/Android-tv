package si.safeer.tv.cast

import android.content.Context

/**
 * Krog zaupanja, kot ga hrani TA naprava (odjemalec). Isti zapis kot pri hubu, v zasebnih
 * nastavitvah aplikacije; ko hub ugasne in ga zamenja drug clan kroga, ima naprava vse, kar
 * potrebuje, da ga prepozna in se mu prijavi s podpisom.
 *
 * Kljuc naprave je kljuc iz AndroidKeyStore (HubTls): isti, s katerim bi ta naprava, ce bi bila
 * hub, podpisala svoje potrdilo TLS.
 */
object KrogNaprave {
    private const val PREFS = "safeer_cast_prefs"

    private class Shramba(private val context: Context) : HubUsmerjevalnik.Shramba {
        override fun beri(kljuc: String): String? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(kljuc, null)
        override fun pisi(kljuc: String, vrednost: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(kljuc, vrednost).apply()
        }
    }

    @Volatile private var krog: KrogZaupanja? = null

    /**
     * Odzivi na spremembo kroga po imenu dela aplikacije (pregled 10. 11. 2026). Prijavijo se sami: ta datoteka je
     * Link Core (kopija na telefonu, tools/link-core-sync.sh) in razredov posamezne aplikacije ne sme poznati po imenu.
     */
    private val poslusalci = java.util.concurrent.ConcurrentHashMap<String, (Context) -> Unit>()

    /** [odziv] se poklice ob vsaki spremembi kroga (umik, nova naprava); isto [ime] zamenja prejsnji odziv. */
    fun obSpremembiKroga(ime: String, odziv: (Context) -> Unit) { poslusalci[ime] = odziv }

    /** Kot [obSpremembiKroga], a za naprave (id-ji in jedra), ki jim je umik odvzel pravice - tudi ce so ze vrnjene v krog. */
    fun obUmikuNaprav(ime: String, odziv: (Context, Set<String>) -> Unit) { umikPoslusalci[ime] = odziv }
    private val umikPoslusalci = java.util.concurrent.ConcurrentHashMap<String, (Context, Set<String>) -> Unit>()

    @Synchronized
    fun krog(context: Context): KrogZaupanja =
        krog ?: KrogZaupanja(Shramba(context.applicationContext)).also { k ->
            // Vnose, ki jih v krog dodamo mi, podpisemo s kljucem te naprave: tako jih druge naprave
            // preverijo tudi, kadar krog ne pride od huba (naprava, rele, internet).
            k.lastniKljuc = try { HubTls.javniKljucB64() } catch (_: Throwable) { null }
            k.podpisnik = { podatki -> try { HubTls.podpisi(podatki) } catch (_: Throwable) { null } }
            // Umik naprave iz kroga ali nova naprava: Safeer Vnos sledi ozjemu krogu (link/VnosVklop).
            val app = context.applicationContext
            k.obSpremembi = {
                // Grok 15, N17: najprej varnost (konec deljenja, zaupanje), nato Safeer Vnos - vsak korak posebej, napaka enega
                // ne ustavi drugih.
                // Umik iz kroga takoj konca deljenje zaslona umaknjeni napravi (kot na racunalniku).
                for (korak in LinkVticniki.obUmikuPred) try { korak(app) } catch (_: Throwable) { }
                // Pregled dex-a U7: umik iz kroga izbrise »Vedno dovoli« za deljenje zaslona.
                // Pregled 10. 11. 2026 (2.5, A): deli aplikacije, ki hranijo seje ali dovoljenja naprav (prehod interneta,
                // Dostop), umaknjeni napravi takoj zaprejo tokove in zbrisejo zapis - vsak zase, napaka enega ne ustavi drugih.
                for (odziv in poslusalci.values) try { odziv(app) } catch (_: Throwable) { }
                for (korak in LinkVticniki.obUmikuPo) try { korak(app) } catch (_: Throwable) { }
            }
            k.obUmiku = { idji ->
                // Neposredno: zapis dovoljenj mora biti pobrisan, tudi ce Dostop se ni bil nalozen.
                try { DostopShramba.pozabi(app, idji) } catch (_: Throwable) { }
                for (odziv in umikPoslusalci.values) try { odziv(app, idji) } catch (_: Throwable) { }
            }
            krog = k
        }

    /** Ali je ta naprava (s tem id) v krogu s SVOJIM trenutnim kljucem. */
    fun jeVpisana(context: Context, id: String): Boolean {
        val clan = krog(context).clan(id) ?: return false
        return try { clan.kljuc == HubTls.javniKljucB64() } catch (_: Throwable) { false }
    }

    /**
     * Ali se naprava s tem [id] lahko prijavi s podpisom: id je v krogu z nasim kljucem, ali pa je nas kljuc
     * v krogu pod drugim id-jem (stari id pred prehodom na id iz kljuca, sorodnik) - hub tak podpis sprejme
     * in nov id vpise kot alias.
     */
    fun lahkoSPodpisom(context: Context, id: String): Boolean =
        jeVpisana(context, id) || znaniIdZaNasKljuc(context, razen = id) != null

    /**
     * Id te naprave iz njenega kljuca (`n-<16 hex>`, KrogZaupanja.idIzKljuca) s pripono sorodnika
     * ("" za zaslon/hub, "-os" za Safeer OS ...). Isti kljuc -> isti id na vseh hubih; ce kljuca ni mogoce
     * dobiti, [nadomestni] (stari id po modelu naprave), da naprava ne ostane brez imena.
     */
    fun lastniId(pripona: String = "", nadomestni: () -> String): String =
        try { KrogZaupanja.idIzKljuca(HubTls.javniKljucB64()) + pripona } catch (_: Throwable) { nadomestni() + pripona }

    /** Kljuc huba [hub] iz kroga za pripenjanje potrdila (po id-ju ali, pri id-ju iz kljuca, po kljucu), ali null. */
    fun kljucHuba(context: Context, hubId: String): String? =
        if (hubId.isBlank()) null else krog(context).clanZaId(hubId)?.kljuc

    /**
     * Safeer OS je na televizorju prevzel Safeer Link od Safeer Browser TV (predhodnika): prevzame tudi ime,
     * ki ga je uporabnik dal televizorju (npr. "Dnevna soba"). Brskalnik je Safeer OS dodal v krog kot
     * sorodnika, zato ga najdemo po polju `dodal`. Ime, ki ga je uporabnik dal Safeer OS, ima prednost.
     */
    fun prevzemiImeTelevizorja(context: Context) {
        val k = krog(context)
        val nas = try { HubTls.javniKljucB64() } catch (_: Throwable) { return }
        val clani = k.clani()
        val nasi = clani.filter { it.kljuc == nas }
        if (nasi.isEmpty() || nasi.any { it.imenovano > 0 }) return
        val brskalnik = nasi.firstNotNullOfOrNull { n -> clani.firstOrNull { it.id == n.dodal && it.kljuc != nas && it.platforma == "tv" } } ?: return
        val ime = clani.filter { it.kljuc == brskalnik.kljuc && (it.imenovano > 0 || !it.ime.startsWith("Safeer")) }
            .maxByOrNull { it.imenovano }?.ime ?: return
        for (n in nasi) k.preimenuj(n.id, ime)
    }

    /** Kateri koli id (razen [razen]), pod katerim je nas kljuc ze v krogu (ista naprava, drug id), ali null. */
    fun znaniIdZaNasKljuc(context: Context, razen: String = ""): String? {
        val kljuc = try { HubTls.javniKljucB64() } catch (_: Throwable) { return null }
        return krog(context).clani().firstOrNull { it.kljuc == kljuc && it.id != razen }?.id
    }

    /**
     * Zdruzi krog, ki ga je poslal hub (trust.update ali odgovor na prijavo). Pregled 10. 11. 2026 (A): umaknjene
     * naprave ne vrne vnos brez podpisa veljavnega clana (KrogZaupanja.zdruzi, varujUmike).
     */
    fun sprejmi(context: Context, json: String?): Boolean {
        if (json.isNullOrBlank()) return false
        return krog(context).zdruzi(json, varujUmike = true, zaseden = { imaPravice(context, it) }, porok = { imaPolnDostop(context, it) })
    }

    /** Ali je [id] seznanjen s srediscem te naprave ali mu je uporabnik tu kaj odprl. */
    private fun imaPravice(context: Context, id: String): Boolean = HubKrmilnik.usmerjevalnik?.jeZaseden(id) == true || imaDostop(context, id)

    /** Ali je uporabnik napravi [id] tu odprl karkoli (ne poroceno). */
    fun imaDostop(context: Context, id: String): Boolean =
        try { DostopShramba.zmoznosti(context, id, porocitev = false).isNotEmpty() } catch (_: Throwable) { false }

    /** Poln dostop, ki ga je napravi [id] tu odprl uporabnik sam (ne porocen). */
    fun imaPolnDostop(context: Context, id: String): Boolean =
        try { DostopShramba.zmoznosti(context, id, porocitev = false).containsAll(DostopPravila.VSE_ZMOZNOSTI) } catch (_: Throwable) { false }

    /** Kaj naprava podpise ob prijavi na hub z odtisom [odtisHuba] - isto kot HubUsmerjevalnik.podatkiZaPodpis. */
    fun podpisPrijave(id: String, odtisHuba: String, nonce: String): String =
        HubTls.podpisi("safeer-link-auth\n${odtisHuba.lowercase()}\n$nonce\n$id".toByteArray(Charsets.UTF_8))
}
