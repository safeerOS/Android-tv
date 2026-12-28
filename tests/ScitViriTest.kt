// Proces :scit gradi samo nabor Scita (4. 11. 2026): kateri seznami gredo v nabor, svoja datoteka stanja agenta in
// staticna preverba, da ScitStoritev ne zazene celotnega agenta brskalnika (EasyList, drevo grozenj, kazalo).
//   tests/run_scit_tests.sh (argument: pot do src/main/kotlin)
package si.safeer.tv.scit

import com.safeer.threatfeed.PlainListSource
import com.safeer.threatfeed.ThreatListAgent
import com.safeer.threatfeed.PlainListParser
import com.safeer.threatfeed.ConditionalResponse
import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

private var padloVir = 0

private fun preveriVir(pogoj: Boolean, opis: String) {
    if (pogoj) println("OK   $opis") else { padloVir++; println("PADE $opis") }
}

fun main(args: Array<String>) {
    val src = File(args.getOrNull(0) ?: error("pot do src/main/kotlin"))

    // Lastnosti kot v ThreatFeedsUpdater.SOURCES.
    val feodo = PlainListSource("feodo", "Feodo", "", "", "feodo", minEntries = 0, ipv4 = true)
    val urlhaus = PlainListSource("urlhaus", "URLhaus", "", "", "urlhaus")
    val pro = PlainListSource("hagezi-pro", "PRO", "", "", "hagezi", minEntries = 10000, dnsOnly = true)
    val easylist = PlainListSource("easylist", "EasyList", "", "", "easylist", minEntries = 1000, raw = true)
    val sicert = PlainListSource("si-cert", "SI-CERT", "", "", "", headerless = true)
    val vsi = listOf(feodo, urlhaus, pro, easylist, sicert)

    preveriVir(ScitViri.viri(vsi).map { it.id } == listOf("urlhaus", "hagezi-pro", "si-cert"), "viri Scita: brez EasyList in IPv4, vrstni red ostane")
    // Lastnik 9. 11. 2026: te oglasne domene (in poddomene) mora Scit ustaviti, ceprav jih HaGeZi PRO nima.
    for (d in listOf("doubleclick.net", "googleadservices.com", "amazon-adsystem.com"))
        preveriVir(d in ScitViri.VGRAJENE, "vgrajeno: $d")
    // En Scit za vse OS: seznam je enak »oglasni_strezniki« v Safeer-linux core/scit_pravila.py (38 vnosov, 5. 11. 2026).
    preveriVir(ScitViri.VGRAJENE.size == 38 && ScitViri.VGRAJENE.toSet().size == 38, "vgrajeni seznam: 38 razlicnih vnosov kot na Linuxu")
    preveriVir("connect.facebook.net" !in ScitViri.VGRAJENE && "graph.facebook.com" !in ScitViri.VGRAJENE, "prijava Facebook ostane")
    // StevenBlack (privzeti seznam Pi-hole): glava hosts ne sme dati lokalnih imen ali naslovov v nabor.
    val sb = PlainListSource("stevenblack", "StevenBlack", "", "", "stevenblack", minEntries = 2, dnsOnly = true)
    val sbVnosi = PlainListParser.parse(("# Title: StevenBlack/hosts\n127.0.0.1 localhost\n127.0.0.1 localhost.localdomain\n" +
        "127.0.0.1 local\n255.255.255.255 broadcasthost\n::1 localhost\n::1 ip6-localhost\nfe80::1%lo0 localhost\n" +
        "0.0.0.0 0.0.0.0\n0.0.0.0 ads.example-oglas.com\n0.0.0.0 track.example-sled.net # komentar\n").toByteArray(), sb)
    preveriVir(sbVnosi.toSet() == setOf("ads.example-oglas.com", "track.example-sled.net"), "StevenBlack: samo prave domene ($sbVnosi)")
    preveriVir(ScitViri.zaNabor(sb) && !ScitViri.zaGrozne(sb) && !ScitViri.zaBrskalnik(sb), "StevenBlack v domene.bin, ne grozne in ne brskalnik")
    // AdGuard DNS filter (lastnik 9. 11. 2026): ||ime^ je vnos, @@||ime^ izjema - izpusti ime in nadrejene iz ISTEGA seznama.
    val ag = PlainListSource("adguard-dns", "AdGuard DNS filter", "", "", "adguard dns filter", minEntries = 1, dnsOnly = true)
    val agVnosi = PlainListParser.parse(("! Title: AdGuard DNS filter\n||ads.example-oglas.com^\n||sled.net^\n||cdn.sled.net^\n" +
        "||ad-host-*.example.com^\n/^139\\.45/\n@@||ok.cdn.sled.net^\n||drugi.example^\$important\n").toByteArray(), ag)
    preveriVir(agVnosi.toSet() == setOf("ads.example-oglas.com"), "AdGuard: izjema izpusti nadrejene, vzorci in regex ne ($agVnosi)")
    preveriVir(ScitViri.zaNabor(ag) && !ScitViri.zaGrozne(ag) && !ScitViri.zaBrskalnik(ag), "AdGuard v domene.bin, ne grozne in ne brskalnik")
    // Kljuc abuse.ch (lastnik 9. 11. 2026): samo crke in stevke (gre v pot naslova), vnos ociscen presledkov in narekovajev.
    preveriVir(AbuseChPravila.veljavnaOblika("a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1d2e3f4"), "kljuc abuse.ch: oblika")
    preveriVir(!AbuseChPravila.veljavnaOblika("abc/../x?y=1&z") && !AbuseChPravila.veljavnaOblika("kratek"), "kljuc: brez poti in poizvedbe")
    preveriVir(AbuseChPravila.ocisti(" \"a1b2 c3d4\u200B\n\" ") == "a1b2c3d4", "kljuc: ciscenje vnosa")
    preveriVir(AbuseChPravila.izKode(200) == AbuseChPravila.Preverba.VELJA && AbuseChPravila.izKode(401) == AbuseChPravila.Preverba.NI_VELJAVEN &&
        AbuseChPravila.izKode(503) == AbuseChPravila.Preverba.NI_ODGOVORA, "kljuc: izid po kodi")
    // 28. 12. 2026: abuse.ch na veljaven kljuc z nepotrjenim e-naslovom odgovori 403.
    preveriVir(AbuseChPravila.izKode(403) == AbuseChPravila.Preverba.NI_DOVOLJEN, "kljuc: 403 ni napacen kljuc")
    // Agent: seznam s kljucem brez kljuca ne prenasa (ni napaka), s kljucem prenese z naslovom, v katerem je kljuc.
    run {
        val mapaK = Files.createTempDirectory("scit-kljuc").toFile()
        try {
            var kljucZdaj: String? = null
            val naslovi = ArrayList<String>()
            val vir = PlainListSource("urlhaus", "URLhaus", "https://urlhaus-api.abuse.ch/v2/files/exports/{KLJUC}/hostfile.txt", "",
                "", minEntries = 1, headerless = true, kljuc = { kljucZdaj })
            val ag = ThreatListAgent(mapaK, listOf(vir), fetcher = { url, _, _, _ ->
                naslovi += url
                ConditionalResponse(false, "127.0.0.1 zlo.example\n".toByteArray(), null, null)
            }) { }
            preveriVir(ag.refresh(force = true) == 0 && naslovi.isEmpty() && ag.lastError.isEmpty(), "brez kljuca: ni prenosa, ni napake")
            kljucZdaj = "abc/../evil"
            preveriVir(ag.refresh(force = true) == 0 && naslovi.isEmpty(), "kljuc z drugimi znaki ne gre v naslov")
            kljucZdaj = "a1b2c3d4e5f6a7b8c9d0"
            preveriVir(ag.refresh(force = true) == 1 && naslovi == listOf("https://urlhaus-api.abuse.ch/v2/files/exports/a1b2c3d4e5f6a7b8c9d0/hostfile.txt"),
                "s kljucem: prenos z naslovom s kljucem ($naslovi)")
        } finally { mapaK.deleteRecursively() }
    }
    // Filtri po meri (lastnik 9. 11. 2026): samo HTTPS z imenom streznika, brez uporabnika v naslovu; stalna oznaka.
    preveriVir(ScitPoMeriPravila.napaka("https://raw.githubusercontent.com/x/y/hosts") == null, "po meri: veljaven naslov")
    preveriVir(ScitPoMeriPravila.napaka("http://primer.si/hosts") == "https", "po meri: samo https")
    preveriVir(ScitPoMeriPravila.napaka("https://uporabnik:geslo@primer.si/h") == "gostitelj", "po meri: brez uporabnika v naslovu")
    preveriVir(ScitPoMeriPravila.napaka("https://primer.si/a b") == "znaki" && ScitPoMeriPravila.napaka("https://lokalno/x") == "gostitelj", "po meri: znaki, gostitelj")
    val idPm = ScitPoMeriPravila.id("https://primer.si/hosts")
    preveriVir(idPm.length == 15 && idPm.startsWith("pm-") && idPm == ScitPoMeriPravila.id(" https://primer.si/hosts "), "po meri: oznaka ($idPm)")
    preveriVir(PlainListSource(idPm, "x", "https://primer.si/hosts", "", "").id == idPm, "po meri: oznaka je veljaven id vira")
    preveriVir(ScitPoMeriPravila.ime("https://raw.githubusercontent.com/x/y/hosts?a=1") == "raw.githubusercontent.com … hosts", "po meri: ime")
    preveriVir(ScitViri.vgrajeniKljuc().second.isNotEmpty(), "vgrajeni seznam ima kljuc (nabor se zgradi znova ob spremembi)")
    val vgr = Files.createTempFile("scit-vgr", ".bin").toFile()
    try {
        DomenskiNabor.zapisi(vgr, sequenceOf(sequenceOf("example-oglas.test"), ScitViri.VGRAJENE.asSequence()), 8)
        val nabor = DomenskiNabor.Poizvedba.odpri(vgr)
        for (d in listOf("doubleclick.net", "ad.doubleclick.net", "www.googleadservices.com", "c.amazon-adsystem.com", "stats.g.doubleclick.net"))
            preveriVir(nabor?.jeBlokirana(d) == true, "nabor ustavi $d")
        preveriVir(nabor?.jeBlokirana("google.com") == false, "nabor ne ustavi google.com")
    } finally { vgr.delete() }
    preveriVir(!ScitViri.zaNabor(easylist) && !ScitViri.zaNabor(feodo), "EasyList in Feodo nista v naboru")
    preveriVir(ScitViri.zaNabor(pro) && !ScitViri.zaGrozne(pro), "HaGeZi PRO v domene.bin, ne v grozne.bin")
    preveriVir(ScitViri.zaGrozne(urlhaus) && ScitViri.zaGrozne(sicert), "seznami grozenj v grozne.bin")
    // TV 4. 11. 2026: glavni proces brskalnika je ob osvezitvi bral HaGeZi PRO (247 757 domen, GC 98/122 MB), ki ga ne rabi.
    preveriVir(vsi.filter(ScitViri::zaBrskalnik).map { it.id } == listOf("feodo", "urlhaus", "easylist", "si-cert"),
        "brskalnik ne bere seznamov samo za DNS (HaGeZi PRO)")

    // Svoja datoteka stanja: preverba Scita ne zadrzi preverbe brskalnika (omejitev 15 min v refresh()).
    val mapa = Files.createTempDirectory("scit-viri").toFile()
    try {
        File(mapa, "agent.state").writeText("lastCheck=123\n")
        val brskalnik = ThreatListAgent(mapa, vsi) { }
        val scit = ThreatListAgent(mapa, ScitViri.viri(vsi), stateName = "agent-scit.state") { }
        preveriVir(brskalnik.lastCheck() == 123L && scit.lastCheck() == 0L, "agent Scita bere svojo datoteko stanja")
    } finally { mapa.deleteRecursively() }

    // Staticno: ScitStoritev zazene samo agenta nabora, ta pa ne odpre nicesar iz brskalnika.
    val storitev = File(src, "si/safeer/tv/scit/ScitStoritev.kt").readText()
    preveriVir(!storitev.contains("ThreatFeedsUpdater.start(") && storitev.contains("ThreatFeedsUpdater.startSamoScit("),
        "ScitStoritev zazene startSamoScit, ne celotnega agenta")
    for (ime in listOf("ThreatBlockEngine", "AdBlockEngine", "ZascitaZagona", "SignedThreatIntel")) {
        preveriVir(!Regex("\\b$ime\\b").containsMatchIn(storitev), "ScitStoritev ne uporablja $ime")
    }
    val updater = File(src, "si/safeer/tv/ThreatFeedsUpdater.kt").readText()
    val zac = updater.indexOf("fun startSamoScit(")
    val telo = if (zac < 0) "" else updater.substring(zac).let { t -> t.substring(0, Regex("\n    (/\\*\\*|fun |@)").find(t, 1)?.range?.first ?: t.length) }
    preveriVir(telo.contains("ScitViri.viri(SOURCES)") && telo.contains("stateName = \"agent-scit.state\"") && telo.contains("Scit.osveziNabor("),
        "startSamoScit: viri Scita, svoja datoteka stanja, gradi nabor")
    for (ime in listOf("ThreatBlockEngine", "AdBlockEngine", "ZascitaZagona", "SignedThreatIntel", "kazalo", "installFilterLists", "start(context")) {
        preveriVir(telo.isNotEmpty() && !telo.contains(ime), "startSamoScit ne uporablja $ime")
    }

    // Agent brskalnika (start) ne bere PRO in ne gradi nabora Scita; nabor gradi samo :scit, ob vsakem zagonu Scita.
    val zs = updater.indexOf("fun start(")
    val start = if (zs < 0) "" else updater.substring(zs, updater.indexOf("fun startSamoScit(").takeIf { it > zs } ?: updater.length)
    preveriVir(start.contains("ThreatListAgent(File(app.filesDir, \"threat-lists\"), BRSKALNIK_VIRI") &&
        Regex("BRSKALNIK_VIRI\\s*=\\s*SOURCES\\.filter\\(si\\.safeer\\.tv\\.scit\\.ScitViri::zaBrskalnik\\)").containsMatchIn(updater),
        "agent brskalnika ima vire brez seznamov samo za DNS")
    preveriVir(start.isNotEmpty() && !start.contains("Scit.osveziNabor(") && !start.contains("naborVeljaven"),
        "brskalnik ne gradi nabora Scita")
    val klic = storitev.indexOf("ThreatFeedsUpdater.startSamoScit(")
    val pred = if (klic < 0) "" else storitev.substring(storitev.lastIndexOf("if (", klic), klic)
    preveriVir(pred.startsWith("if (!zahtevaniSeznami)"), "ScitStoritev zazene agenta nabora ob vsakem zagonu (ne samo brez grozne.bin)")

    if (padloVir > 0) { println("PADLO: $padloVir"); exitProcess(1) }
    println("ScitViriTest: vse OK")
}
