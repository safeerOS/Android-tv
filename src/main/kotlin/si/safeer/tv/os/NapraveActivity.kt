package si.safeer.tv.os

import si.safeer.tv.R

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import si.safeer.tv.link.DatotekeStreznik

/**
 * Naprave v Safeer Linku na svojem zaslonu. Na domacem zaslonu je bila to se ena vrsta kartic in
 * je jemala prostor spletnim aplikacijam, ki jih uporabnik odpira vsak dan; naprave pa pogleda
 * takrat, ko hoce kaj poslati ali odpreti datoteke z racunalnika.
 *
 * Racunalnik, ki deli mape, pelje naravnost v svoje datoteke; vse drugo na stran Safeer Link v
 * brskalniku (seznanitev, daljinec, posiljanje). Dolg pritisk na napravo (ali OK na vrstici »Ta
 * naprava«) jo preimenuje: ime hrani sredisce in ga vidijo vse naprave.
 */
class NapraveActivity : OsActivity(), LinkOdjemalec.Poslusalec {

    private class Vrstica(val ikona: Int, val ime: String, val opis: String, val stanje: String, val id: String = "", val ob: () -> Unit)

    private lateinit var koren: View
    private lateinit var seznam: ListView
    private lateinit var naslov: TextView
    private lateinit var nadnaslov: TextView
    private lateinit var sporocilo: TextView

    private val link by lazy { LinkUpravitelj.pridobi(this) }
    private val prilagojevalnik = Prilagojevalnik()
    private var vrstice: List<Vrstica> = emptyList()
    /** Moc vsake naprave (host.info), da je vidno, kdo lahko pomaga (zakon solidarnosti). */
    private val moc = HashMap<String, String>()
    private val vprasano = HashMap<String, Long>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(StranskaVrstica.ovij(this, R.layout.os_activity_naprave,
            StranskaVrstica.Razdelek.NAPRAVE))
        koren = findViewById(R.id.koren)
        seznam = findViewById(R.id.seznam)
        naslov = findViewById(R.id.naslov)
        nadnaslov = findViewById(R.id.nadnaslov)
        sporocilo = findViewById(R.id.sporocilo)
        nadnaslov.text = getString(R.string.os_link)
        naslov.text = getString(R.string.os_naprave_naslov)
        dodajGumbeGlave()
        seznam.adapter = prilagojevalnik
        seznam.setOnItemClickListener { _, _, i, _ -> vrstice.getOrNull(i)?.ob?.invoke() }
        // Dolg pritisk (OK na daljincu, prst na tablici): preimenuj napravo v vrstici.
        seznam.setOnItemLongClickListener { _, _, i, _ ->
            val v = vrstice.getOrNull(i)
            // Pregled zaslonov 5. 11. 2026: vrstica »<id>#zaslon« je zaslon naprave - preimenuje se naprava (z njenim
            // imenom), ne neobstojeca naprava »<id>#zaslon« z imenom »Zaslon«.
            val naprava = v?.id?.let { ZasloniOsPravila.napravaVrstice(it) }.orEmpty()
            if (v != null && naprava.isNotBlank()) {
                preimenuj(naprava, vrstice.firstOrNull { it.id == naprava }?.ime ?: v.opis); true
            } else false
        }
    }

    override fun onStart() {
        super.onStart()
        Ozadje.uporabi(this, koren)
        link.dodaj(this)
        narisi(link.naprave)
        vprasajZaPomoc(link.naprave)
    }

    override fun onStop() {
        link.odstrani(this)
        super.onStop()
    }

    /**
     * Lastnik 27. 10. 2026 (zgled Safeer Control na Linuxu): z novim zaganjalnikom (beta) je to zaslon »Povezane naprave«
     * z gumboma »+ Poveži novo napravo« in »Osveži« v glavi; ozadje ostane kot pri aplikacijah (Ozadje), brez stranske vrstice.
     */
    private fun dodajGumbeGlave() {
        if (!ZaganjalnikBeta.vklopljen(this)) return
        naslov.text = getString(R.string.pk_link_povezane)
        val glava = naslov.parent?.parent as? android.widget.LinearLayout ?: return
        fun gumb(napis: String, klik: () -> Unit) = TextView(this).apply {
            text = napis; textSize = 15f; isFocusable = true; isClickable = true
            setTextColor(osBarva(R.color.os_besedilo))
            val polmer = resources.displayMetrics.density * 18
            background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = polmer; setColor(osBarva(R.color.os_kartica_steklo_fokus))
                    setStroke((resources.displayMetrics.density * 3).toInt(), osBarva(R.color.os_mint)) })
                addState(intArrayOf(), android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = polmer; setColor(osBarva(R.color.os_kartica_steklo)) })
            }
            val p = (resources.displayMetrics.density * 14).toInt()
            setPadding(p, p / 2, p, p / 2)
            setOnClickListener { klik() }
        }
        val rob = (resources.displayMetrics.density * 10).toInt()
        glava.addView(gumb("+ " + getString(R.string.os_naprave_povezi)) { startActivity(Intent(this, PrijavaActivity::class.java)) },
            android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = rob })
        glava.addView(gumb(getString(R.string.pk_link_osvezi)) {
            vprasano.clear(); moc.clear()
            narisi(link.naprave); vprasajZaPomoc(link.naprave)
        }, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = rob })
    }

    /** Vprasanje pred izklopom Safeer Linka; fokus je na »Preklici«, da nehoten OK nicesar ne izklopi. */
    private fun potrdiIzklopLinka() {
        val okno = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(getString(R.string.os_naprave_link_izklop_naslov))
            .setMessage(getString(R.string.os_naprave_link_izklop_opis))
            .setNegativeButton(getString(R.string.os_preklici), null)
            .setPositiveButton(getString(R.string.os_naprave_link_izklopi)) { _, _ ->
                link.krajevniNacin()
                Toast.makeText(this, getString(R.string.os_naprave_link_izklopljen), Toast.LENGTH_SHORT).show()
                narisi(link.naprave)
            }
            .let { Kontroler.pokazi(it.show()) }
        try { okno.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus() } catch (_: Exception) { }
    }

    private fun nastaviDeljenje(novoStanje: Boolean) {
        DatotekeStreznik.nastavi(this, novoStanje)
        if (novoStanje && !DatotekeStreznik.imamoDovoljenje(this) && android.os.Build.VERSION.SDK_INT >= 23) {
            requestPermissions(DatotekeStreznik.dovoljenja(), 101)
        }
        Toast.makeText(this, getString(if (novoStanje) R.string.os_naprave_deljenje_vklopljeno else R.string.os_naprave_deljenje_izklopljeno), Toast.LENGTH_SHORT).show()
        narisi(link.naprave)
    }

    /** Potrditev pred vklopom deljenja datotek; fokus na »Preklici«, da nehoten OK nicesar ne vklopi. */
    private fun potrdiDeljenje() {
        val okno = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(getString(R.string.os_naprave_deljenje_potrdi_naslov))
            .setMessage(getString(R.string.os_naprave_deljenje_potrdi_opis))
            .setNegativeButton(getString(R.string.os_preklici), null)
            .setPositiveButton(getString(R.string.os_naprave_deljenje_potrdi_vklopi)) { _, _ -> nastaviDeljenje(true) }
            .let { Kontroler.pokazi(it.show()) }
        try { okno.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus() } catch (_: Exception) { }
    }

    private fun narisi(naprave: List<LinkOdjemalec.Naprava>) {
        val jaz = naprave.firstOrNull { it.id == Identiteta.id(this) }
        val tuje = LinkOdjemalec.drugeZaPrikaz(naprave, Identiteta.id(this))
        val nove = ArrayList<Vrstica>()
        // Safeer Link: glavno stikalo za to napravo (vklopljen/izklopljen). Prej ni bilo nobenega
        // stalnega mesta v tem zaslonu, kjer bi ga uporabnik lahko izklopil ali znova vklopil -
        // samo enkratno vprasanje ob prvem zagonu. Vzorec je enak spodnjemu stikalu za deljenje
        // datotek, da je meni dosleden.
        val linkVklopljen = !link.jeKrajevni()
        nove.add(Vrstica(
            R.drawable.os_ikona_naprava,
            getString(R.string.os_link),
            getString(R.string.os_naprave_link_opis),
            getString(if (linkVklopljen) R.string.os_vklopljeno else R.string.os_izklopljeno),
            ""
        ) {
            if (linkVklopljen) {
                // Izklop loci to napravo od vseh drugih. En nehoten dotik - ali OK na televizorju, kjer je ta
                // vrstica prva v fokusu - tega ne sme narediti, zato vprasamo.
                potrdiIzklopLinka()
            } else {
                link.vklopiLink()
                Toast.makeText(this, getString(R.string.os_naprave_link_vklopljen), Toast.LENGTH_SHORT).show()
                narisi(link.naprave)
            }
        })
        // Ta naprava: ime, kot ga vidijo druge naprave; OK jo preimenuje.
        if (jaz != null) nove.add(Vrstica(ikonaNaprave(jaz.platforma), jaz.ime.ifBlank { jaz.id },
            getString(R.string.os_naprave_ta) + "\n" + HostPodatki.kratko(this, si.safeer.tv.link.Zmogljivost.porocilo(this)),
            getString(R.string.os_naprave_preimenuj_kratko), jaz.id) { preimenuj(jaz.id, jaz.ime) })
        for (n in tuje) {
            val datoteke = n.zmoznosti.contains("files")
            val lepo = DatotekeActivity.lepoIme(n.ime).ifBlank { n.id }
            // Kaj sme ta naprava na TEJ napravi (cast/Dostop): seznanitev sama ne odpre nicesar.
            val dano = si.safeer.tv.cast.Dostop.zmoznosti(this, n.id)
            nove.add(Vrstica(
                ikonaNaprave(n.platforma, datoteke),
                lepo,
                listOf(opisNaprave(n, lepo), moc[n.id] ?: getString(R.string.os_moc_nalagam).takeIf { link.povezan }.orEmpty(), opisDostopa(dano))
                    .filter { it.isNotBlank() }.joinToString("\n"),
                getString(when {
                    dano.containsAll(si.safeer.tv.cast.DostopPravila.VSE_ZMOZNOSTI) -> R.string.os_dostop_poln
                    dano.isEmpty() -> R.string.os_dostop_brez
                    else -> R.string.os_dostop_delni
                }),
                n.id,
            ) {
                izbiraNaprave(n)
            })
        }
        // Naprave iz kroga, ki zdaj niso na zvezi: brez te vrstice jih ni mogoce odstraniti (lastnik 28. 12. 2026).
        val krog = si.safeer.tv.cast.KrogNaprave.krog(this)
        val mojeJedro = si.safeer.tv.cast.KrogZaupanja.idIzKljuca(krog.clanZaId(Identiteta.id(this))?.kljuc.orEmpty())
        val nedosegljive = NapraveKrogaPravila.nedosegljive(
            krog.clani().map { Triple(it.id, si.safeer.tv.cast.KrogZaupanja.idIzKljuca(it.kljuc), it.ime) },
            naprave.flatMap { listOf(it.id, it.naprava) }.toSet() + Identiteta.id(this), mojeJedro,
        )
        val povezaneNaprave = naprave.map { NapraveKrogaPravila.kljucNaprave(it.ime, it.platforma) }.toSet()
        for ((idji, celoIme) in NapraveKrogaPravila.poNapravah(nedosegljive, povezaneNaprave) { krog.clan(it)?.platforma.orEmpty() }) {
            val id = idji.first()
            val ime = DatotekeActivity.lepoIme(celoIme).ifBlank { id }
            val lepo = if (idji.size > 1) "$ime (${idji.size}×)" else ime
            nove.add(Vrstica(ikonaNaprave(krog.clan(id)?.platforma.orEmpty()), lepo, getString(R.string.os_naprave_nedosegljiva), "", id) {
                android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
                    .setTitle(lepo)
                    .setItems(arrayOf(getString(R.string.os_naprave_odstrani))) { _, _ -> potrdiOdstranitev(idji, lepo) }
                    .setNegativeButton(getString(R.string.os_preklici), null)
                    .let { Kontroler.pokazi(it.show()) }
            })
        }
        // Nova naprava: prijavno okno (prikaže QR kodo IN gumb za vpis 6-mestne kode z druge naprave -
        // en sam vstop v seznanitev, ne dva). Prej je bila tu se locena vrstica »Vpiši 6-mestno kodo«,
        // ki je podvajala isto moznost, ki jo PrijavaActivity ze ponuja na svojem zaslonu.
        nove.add(Vrstica(
            R.drawable.os_ikona_naprava,
            getString(R.string.os_naprave_povezi),
            getString(R.string.os_naprave_povezi_opis),
            "",
            ""
        ) { startActivity(Intent(this, PrijavaActivity::class.java)) })

        // Deljenje datotek s te naprave v Safeer Linku (vklopljeno / izklopljeno)
        val vklopljeno = DatotekeStreznik.vklopljeno(this)
        nove.add(Vrstica(
            R.drawable.os_ikona_racunalnik,
            getString(R.string.os_naprave_deljenje_datotek),
            getString(R.string.os_naprave_deljenje_opis),
            getString(if (vklopljeno) R.string.os_vklopljeno else R.string.os_izklopljeno),
            ""
        ) {
            // Lastnik 13. 12. 2026: vklop ne z enim OK - potrditveni zaslon pove, kaj se deli in komu; izklop je takojsen.
            if (vklopljeno) nastaviDeljenje(false) else potrdiDeljenje()
        })
        // "Nadaljuj na drugi napravi": ali ta naprava drugim (na njihovo zahtevo) pove, kaj predvaja in kje.
        val deliPredvajanje = Predaja.deli(this)
        nove.add(Vrstica(
            R.drawable.os_ikona_link,
            getString(R.string.os_predaja_nast),
            getString(R.string.os_predaja_nast_opis),
            getString(if (deliPredvajanje) R.string.os_vklopljeno else R.string.os_izklopljeno),
            ""
        ) {
            Predaja.nastaviDeli(this, !deliPredvajanje)
            narisi(link.naprave)
        })
        vrstice = nove
        prilagojevalnik.notifyDataSetChanged()
        vprasajZaMoc(tuje)
        // Safeer Link je lahko vklopljen (nacin ni krajevni), a se ni (se) povezan - prej je spodnje
        // sporocilo vseeno trdilo »ni vklopljen«, kar je bilo v nasprotju s stikalom zgoraj. Locimo
        // resnicno izklopljen link (stanje "ni_linka") od vklopljenega, ki se se povezuje ali ga je
        // sredisce (za zdaj) zavrnilo (stanje "povezujem"/"ni") - takrat stikalo in sporocilo soglasata.
        sporocilo.text = when {
            tuje.isNotEmpty() -> ""
            link.jeKrajevni() -> getString(R.string.os_naprave_krajevni)
            link.povezan -> getString(R.string.os_ni_naprav)
            link.stanje == "povezujem" || link.stanje == "ni" -> getString(R.string.os_stanje_povezujem)
            else -> getString(R.string.os_naprave_ni_linka)
        }
        sporocilo.visibility = if (sporocilo.text.isNullOrBlank()) View.GONE else View.VISIBLE
        if (currentFocus == null) seznam.requestFocus()
    }

    /** Vsako napravo vprasa za moc (najvec na 20 s); odgovor osvezi njeno vrstico. */
    private fun vprasajZaMoc(naprave: List<LinkOdjemalec.Naprava>) {
        if (!link.povezan) return
        val zdaj = android.os.SystemClock.elapsedRealtime()
        for (n in naprave) {
            if (zdaj - (vprasano[n.id] ?: 0L) < 20_000) continue
            vprasano[n.id] = zdaj
            link.ukaz(n.id, "host.info", org.json.JSONObject(), 6_000, LinkOdjemalec.Odgovor { izid, _ ->
                if (isFinishing) return@Odgovor
                val p = izid?.takeIf { it.optBoolean("ok") }?.optJSONObject("data")
                moc[n.id] = if (p != null) HostPodatki.kratko(this, p) else ""
                narisi(link.naprave)
            })
        }
    }

    /** Ikona po vrsti naprave, kot jo naprava pove sama: telefon, tablica, racunalnik; drugo je zaslon (televizor). */
    private fun ikonaNaprave(platforma: String, deliDatoteke: Boolean = false): Int =
        when (OsPravila.ikonaNaprave(platforma, deliDatoteke)) {
            "telefon" -> R.drawable.os_ikona_telefon
            "tablica" -> R.drawable.os_ikona_tablica
            "racunalnik" -> R.drawable.os_ikona_racunalnik
            else -> R.drawable.os_ikona_naprava
        }

    /** Podnapis vrstice: vrsta naprave v jeziku uporabnika in program, kadar ga ime naprave se ne pove. */
    private fun opisNaprave(n: LinkOdjemalec.Naprava, prikazanoIme: String): String {
        val (vrsta, program) = OsPravila.opisNaprave(n.platforma, n.id, n.ime, prikazanoIme, n.naslov)
        val napis = getString(when (vrsta) {
            "racunalnik" -> R.string.os_naprave_vrsta_racunalnik
            "tv" -> R.string.os_naprave_vrsta_tv
            "tablica" -> R.string.os_naprave_vrsta_tablica
            "telefon" -> R.string.os_naprave_vrsta_telefon
            else -> return ""
        })
        return if (program.isEmpty()) napis else "$napis · $program"
    }

    /**
     * Novo ime naprave: shrani ga sredisce in ga vidijo vse naprave (telefon, racunalnik, televizor).
     * Prazno ime vrne prvotnega. Ime racunalnika pokazemo brez imena programa, shranimo pa celo.
     */
    private fun preimenuj(id: String, trenutno: String) {
        val vnos = android.widget.EditText(this).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            hint = getString(R.string.os_naprave_preimenuj_namig)
            setText(trenutno)
            setSelection(text?.length ?: 0)
            setPadding(40, 30, 40, 30)
        }
        android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(getString(R.string.os_naprave_preimenuj))
            .setMessage(getString(R.string.os_naprave_preimenuj_opis))
            .setView(vnos)
            .setPositiveButton(getString(R.string.os_naprave_shrani)) { _, _ ->
                link.preimenuj(id, vnos.text?.toString().orEmpty()) { ok, _ ->
                    if (isFinishing) return@preimenuj
                    Toast.makeText(this, getString(if (ok) R.string.os_naprave_preimenovano else R.string.os_naprave_preimenovanje_napaka),
                        Toast.LENGTH_SHORT).show()
                    if (ok) narisi(link.naprave)
                }
            }
            .setNegativeButton(getString(R.string.os_preklici), null)
            .let { Kontroler.pokazi(it.show()) }
    }

    /** Potrditev pred odstranitvijo; fokus na »Preklici«, da nehoten OK nicesar ne odstrani. */
    private fun potrdiOdstranitev(idji: List<String>, ime: String) {
        val okno = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(getString(R.string.os_naprave_odstrani_naslov, ime))
            .setMessage(getString(R.string.os_naprave_odstrani_opis))
            .setNegativeButton(getString(R.string.os_preklici), null)
            .setPositiveButton(getString(R.string.os_naprave_odstrani_potrdi)) { _, _ ->
                odstraniPoVrsti(idji) { napaka ->
                    val sporocilo = when (napaka) {
                        "" -> getString(R.string.os_naprave_odstranjena, ime)
                        "ni_dostopa" -> getString(R.string.os_naprave_odstrani_ni_dostopa)
                        "sredisce" -> getString(R.string.os_naprave_odstrani_sredisce, ime)
                        "neznan_tip" -> getString(R.string.os_naprave_odstrani_staro)
                        else -> getString(R.string.os_naprave_odstrani_napaka, ime)
                    }
                    Toast.makeText(this, sporocilo, Toast.LENGTH_LONG).show()
                    if (napaka.isEmpty()) narisi(link.naprave)
                }
            }
            .let { Kontroler.pokazi(it.show()) }
        try { okno.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus() } catch (_: Exception) { }
    }

    /** Vse vnose ene vrstice enega za drugim; ob prvi napaki se ustavi in jo pove. */
    private fun odstraniPoVrsti(idji: List<String>, naprej: (String) -> Unit) {
        link.odstraniNapravo(idji.first()) { napaka ->
            if (isFinishing || isDestroyed) return@odstraniNapravo
            if (napaka.isEmpty() && idji.size > 1) odstraniPoVrsti(idji.drop(1), naprej) else naprej(napaka)
        }
    }

    /** Vrstica o dostopu naprave: »Sme vse ...«, »Sme: datoteke, programi« ali »Brez dostopa - samo pomaga pri povezavi«. */
    private fun opisDostopa(dano: Set<si.safeer.tv.cast.DostopPravila.Zmoznost>): String = when {
        dano.containsAll(si.safeer.tv.cast.DostopPravila.VSE_ZMOZNOSTI) -> getString(R.string.os_dostop_vrstica_poln)
        dano.isEmpty() -> getString(R.string.os_dostop_vrstica_brez)
        else -> getString(R.string.os_dostop_vrstica_delno, si.safeer.tv.cast.DostopPravila.povzetek(dano).joinToString(", ") {
            getString(when (it) {
                si.safeer.tv.cast.DostopPravila.Zmoznost.DATOTEKE -> R.string.os_dostop_kratko_datoteke
                si.safeer.tv.cast.DostopPravila.Zmoznost.PROGRAMI -> R.string.os_dostop_kratko_programi
                si.safeer.tv.cast.DostopPravila.Zmoznost.PREDVAJALNIK -> R.string.os_dostop_kratko_predvajalnik
                si.safeer.tv.cast.DostopPravila.Zmoznost.ZASLON -> R.string.os_dostop_kratko_zaslon
            })
        })
    }

    /** Prosnja za poln dostop do naprave [n]; odgovor kot sporocilo. */
    private fun zahtevajKrog(n: LinkOdjemalec.Naprava) {
        val ime = DatotekeActivity.lepoIme(n.ime).ifBlank { n.id }
        KrogProsnja.poslji(this, n) { izid ->
            if (isFinishing || isDestroyed) return@poslji
            val s = when (izid) {
                "ok" -> getString(R.string.os_krog_poslano, ime)
                "ze" -> getString(R.string.os_krog_ze, ime)
                "ni_krog" -> getString(R.string.os_krog_ni_krog, ime)
                "prehitro", "prevec" -> getString(R.string.os_krog_prehitro, ime)
                "stara" -> getString(R.string.os_krog_stara_naprava, ime)
                "ni_povezave" -> getString(R.string.os_krog_ni_povezave, ime)
                else -> getString(R.string.os_krog_napaka, ime)
            }
            Toast.makeText(this, s, Toast.LENGTH_LONG).show()
        }
    }

    /** Izbira za drugo napravo: njene datoteke (ce jih deli), kaj sme ona na tej napravi, novo ime. */
    private fun izbiraNaprave(n: LinkOdjemalec.Naprava) {
        val moznosti = ArrayList<Pair<String, () -> Unit>>()
        // Lastnik 27. 10. 2026 (kot Linux »Klikni za deljenje in daljinec«): zaslon in upravljanje naprave iz ozjega kroga -
        // ista pot kot kartica Zaslon (naloga 42 D); naprava zunaj kroga te moznosti nima.
        if (OzjiKrog.vKrogu(this, n.id)) {
            val zaslon = getString(R.string.pk_link_zaslon).replaceFirstChar { it.titlecase() }
            when (NapraveKrogaPravila.pot(n.zmoznosti.toSet(), si.safeer.tv.link.Daljinec.ZMOZNOST_DELI_ZASLON)) {
                NapraveKrogaPravila.POT_RACUNALNIK -> moznosti.add(zaslon to {
                    startActivity(Intent(this, ZaslonActivity::class.java).putExtra(DatotekeActivity.EXTRA_RACUNALNIK, n.id)) })
                NapraveKrogaPravila.POT_DELI_ZASLON -> moznosti.add(zaslon to { PovezaniZasloni.zaprosi(this, link, n) })
            }
        }
        if (n.zmoznosti.contains("files")) moznosti.add(getString(R.string.os_naprave_odpri_datoteke) to {
            startActivity(Intent(this, DatotekeActivity::class.java).putExtra(DatotekeActivity.EXTRA_RACUNALNIK, n.id)) })
        // »Zahtevaj poln dostop«: en klik, potrditev na drugi napravi (os/KrogProsnja); samo za napravo, ki to zna.
        if (si.safeer.tv.link.KrogProsnjaPravila.ponudi(n.zmoznosti.contains(si.safeer.tv.link.KrogProsnjaPravila.ZMOZNOST), link.jeTaNaprava(n)))
            moznosti.add(getString(R.string.os_krog_zahtevaj) to { zahtevajKrog(n) })
        moznosti.add(getString(R.string.os_dostop_moznost) to { dostopNaprave(n) })
        // »Vedno dovoli« za deljenje zaslona (link/ZaupanjeZaslona, nacrt »dex-upravljanje« A3): preklic tudi brez deljenja.
        if (si.safeer.tv.link.ZaupanjeZaslona.vedno(this, n.id)) moznosti.add(getString(R.string.deljenje_preklici_zaupanje) to {
            si.safeer.tv.link.ZaupanjeZaslona.nastavi(this, n.id, false)
            Toast.makeText(this, getString(R.string.deljenje_zaupanje_preklicano, DatotekeActivity.lepoIme(n.ime).ifBlank { n.id }),
                Toast.LENGTH_LONG).show()
        })
        moznosti.add(getString(R.string.os_naprave_preimenuj) to { preimenuj(n.id, n.ime) })
        moznosti.add(getString(R.string.os_naprave_odstrani) to {
            potrdiOdstranitev(listOf(n.id), DatotekeActivity.lepoIme(n.ime).ifBlank { n.id }) })
        android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
            .setTitle(DatotekeActivity.lepoIme(n.ime).ifBlank { n.id })
            .setItems(moznosti.map { it.first }.toTypedArray()) { _, i -> moznosti.getOrNull(i)?.second?.invoke() }
            .setNegativeButton(getString(R.string.os_preklici), null)
            .let { Kontroler.pokazi(it.show()) }
    }

    /**
     * Kaj sme druga naprava na TEJ napravi: datoteke, programi, predvajalnik, zaslon in upravljanje. Velja takoj in samo
     * tukaj - o svojih vsebinah odloca vsaka naprava sama (cast/Dostop). Naprava brez dostopa ostane v Safeer Linku in
     * pomaga pri povezavi.
     */
    private fun dostopNaprave(n: LinkOdjemalec.Naprava) {
        val vse = si.safeer.tv.cast.DostopPravila.Zmoznost.values()
        val imena = arrayOf(getString(R.string.os_dostop_datoteke), getString(R.string.os_dostop_programi),
            getString(R.string.os_dostop_predvajalnik), getString(R.string.os_dostop_zaslon))
        val dano = si.safeer.tv.cast.Dostop.zmoznosti(this, n.id)
        val izbrano = BooleanArray(vse.size) { vse[it] in dano }
        val ime = DatotekeActivity.lepoIme(n.ime).ifBlank { n.id }
        val graditelj = android.app.AlertDialog.Builder(this, si.safeer.tv.R.style.Os_Okno)
        graditelj
            // »Zaslon in upravljanje« vkljuci Safeer Vnos (misko in tipkovnico) - privolitev to pove (link/VnosVklop).
            .setCustomTitle(si.safeer.tv.link.VnosVklop.naslovPrivolitve(graditelj.context, getString(R.string.os_dostop_naslov, ime)))
            // Lastnik 16. 12. 2026: vsako od stirih stikal deluje samostojno (prej je katerakoli zmoznost silila datoteke in zaslon -
            // teh dveh ni bilo mogoce izklopiti). Odkljukane vse = naprava ni vec v ozjem krogu.
            .setMultiChoiceItems(imena, izbrano) { _, i, da -> izbrano[i] = da }
            .setPositiveButton(getString(R.string.os_naprave_shrani)) { _, _ ->
                val novo = vse.filterIndexed { i, _ -> izbrano[i] }.toSet()
                si.safeer.tv.cast.Dostop.nastavi(this, n.id, novo)
                Toast.makeText(this, getString(if (izbrano.any { it }) R.string.os_dostop_shranjeno else R.string.os_dostop_brez_shranjeno, ime),
                    Toast.LENGTH_LONG).show()
                // Ena privolitev (lastnik 25. 10. 2026 10:49): na novo odprte datoteke takoj vprasajo za dovoljenje Androida.
                if (si.safeer.tv.link.OzjiKrogPravila.novaZmoznost(mapOf(n.id to dano), mapOf(n.id to novo),
                        si.safeer.tv.cast.DostopPravila.Zmoznost.DATOTEKE)) DatotekeStreznik.poPrivolitvi(this)
                narisi(link.naprave)
                si.safeer.tv.link.VnosVklop.poPrivolitvi(this)
            }
            .setNegativeButton(getString(R.string.os_preklici), null)
            .let { Kontroler.pokazi(it.show()) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        narisi(link.naprave)
    }

    /** Stran Safeer Link v brskalniku (seznanitev, naprave, daljinec). */
    private fun odpriLinkVBrskalniku() {
        val paket = Sosed.linkBrskalnik(this)
        val namera = if (paket != null)
            Intent().setComponent(ComponentName(paket, "si.safeer.tv.MainActivity"))
                .putExtra("iz_safeer_os", packageName)
        else Brskalnik.namera(this)   // Safeer OS na TV: TV Browser; drugje brskalnik te aplikacije
        namera.putExtra("odpri_link", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Link je del Safeer OS: stran naj ima ozadje sistema in se ob zaprtju vrne sem.
        namera.putExtra("iz_safeer_os", packageName)
            .putExtra("os_ozadje", Ozadje.izbrana(this).oznaka)
            .putExtra("os_zatemnitev", Ozadje.zatemnitev(this))
            .putExtra("os_vrni", "naprave")
        try { startActivity(namera) } catch (_: Throwable) { }
    }

    // ------------------------------------------------------------------ Link

    override fun naNaprave(naprave: List<LinkOdjemalec.Naprava>) { narisi(naprave); vprasajZaPomoc(naprave) }

    private var pomocOkno: android.app.AlertDialog? = null

    /** Ce ta naprava ze ima druge naprave v Linku, uporabnik pa se ni povedal, ali naj jim pomaga pri povezavi. */
    private fun vprasajZaPomoc(naprave: List<LinkOdjemalec.Naprava>) {
        if (isFinishing || pomocOkno?.isShowing == true || naprave.none { !link.jeTaNaprava(it) }) return
        pomocOkno = si.safeer.tv.link.PomocLinka.vprasajEnkrat(this) { pomocOkno = null }
    }
    override fun naStanje(povezan: Boolean, sporocilo: String) { narisi(link.naprave) }
    override fun naNaslov(url: String, naslov: String, od: String) { }
    override fun naBesedilo(besedilo: String, od: String) { }
    override fun naZavrnitev() { }

    private inner class Prilagojevalnik : BaseAdapter() {
        override fun getCount(): Int = vrstice.size
        override fun getItem(i: Int): Any = vrstice[i]
        override fun getItemId(i: Int): Long = i.toLong()
        override fun getView(i: Int, star: View?, roditelj: ViewGroup): View {
            // Po zasuku (configChanges) ne uporabimo vrstice iz druge postavitve (layout-w600dp).
            val siroka = resources.configuration.screenWidthDp >= 600
            val v = star?.takeIf { it.getTag(R.id.stanje) == siroka } ?: LayoutInflater.from(this@NapraveActivity)
                .inflate(R.layout.os_vrstica_nastavitev, roditelj, false).also { it.setTag(R.id.stanje, siroka) }
            val vr = vrstice[i]
            v.findViewById<ImageView>(R.id.ikona).setImageResource(vr.ikona)
            v.findViewById<TextView>(R.id.ime).text = vr.ime
            v.findViewById<TextView>(R.id.opis).apply { text = vr.opis; maxLines = 4 }
            v.findViewById<TextView>(R.id.stanje).text = vr.stanje
            v.setBackgroundResource(R.drawable.os_izbor_vrstice)
            return v
        }
    }
}
