package si.safeer.tv.os

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey

private var napak = 0
private fun preveri(opis: String, pogoj: Boolean) { if (pogoj) println("  OK   $opis") else { napak++; println("  NAPAKA  $opis") } }

/** Lastnik 1. 11. 2026: zapiranje aplikacij prek lastnega adb - kaj sme ven in ali adbd razume nas kljuc. */
fun main() {
    val P = AdbLokalnoPravila
    println("== kaj smemo zapreti")
    preveri("tuja aplikacija", P.smemoZapreti("org.smarttube.stable", "si.safeer.os", emptySet(), null))
    preveri("nas TV Browser (lastnik: tudi lastne)", P.smemoZapreti("si.safeer.tv", "si.safeer.os", emptySet(), null))
    preveri("zaganjalnik nikoli", !P.smemoZapreti("si.safeer.os", "si.safeer.os", emptySet(), null))
    preveri("aplikacija v ospredju nikoli", !P.smemoZapreti("com.anthropic.claude", "si.safeer.os", setOf("com.anthropic.claude"), null))
    preveri("tipkovnica nikoli", !P.smemoZapreti("com.google.android.inputmethod.latin", "si.safeer.os", emptySet(), "com.google.android.inputmethod.latin"))
    preveri("sistem nikoli", !P.smemoZapreti("com.android.systemui", "si.safeer.os", emptySet(), null))
    // Tablica 13. 11. 2026: ciscenje ozadja je zapiralo aplikacije VPN (NordVPN, AdGuard) - zasciteni paketi nikoli.
    preveri("VPN aplikacija nikoli", !P.smemoZapreti("com.nordvpn.android", "si.safeer.os", emptySet(), null, setOf("com.nordvpn.android")))
    preveri("zasciteni seznam ne vpliva na druge", P.smemoZapreti("org.smarttube.stable", "si.safeer.os", emptySet(), null, setOf("com.nordvpn.android")))
    preveri("android nikoli", !P.smemoZapreti("android", "si.safeer.os", emptySet(), null))
    preveri("Philips sistem nikoli", !P.smemoZapreti("org.droidtv.playtv", "si.safeer.os", emptySet(), null))
    preveri("Philips viri nikoli", !P.smemoZapreti("com.philips.sourceenabler", "si.safeer.os", emptySet(), null))
    preveri("Vewd (HbbTV) nikoli", !P.smemoZapreti("com.vewd.core.browserui", "si.safeer.os", emptySet(), null))
    preveri("com.android.* nikoli", !P.smemoZapreti("com.android.vending", "si.safeer.os", emptySet(), null))
    preveri("Play Store Safeer sme", P.smemoZapreti("si.safeer.trgovina", "si.safeer.os", emptySet(), null))

    println("== storitve (dostopnost, obvestila): teh paketov ne zapiramo")
    preveri("dva paketa iz niza", P.paketiStoritev("com.philips.sourceenabler/com.philips.sourceenabler.SourceService:si.safeer.os/si.safeer.tv.link.VnosStoritev") == setOf("com.philips.sourceenabler", "si.safeer.os"))
    preveri("kratek zapis razreda", P.paketiStoritev("a.b/.C") == setOf("a.b"))
    preveri("prazno in null", P.paketiStoritev(null).isEmpty() && P.paketiStoritev("").isEmpty())
    preveri("brez posevnice ni paket", P.paketiStoritev("nekaj").isEmpty())

    println("== lazen streznik: CNXN brez prijave ne velja")
    preveri("CNXN brez prijave zavrnjen", !P.cnxnVelja(false))
    preveri("CNXN po prijavi velja", P.cnxnVelja(true))

    println("== ukaz: samo am force-stop z veljavnim imenom")
    preveri("veljaven ukaz", P.ukazZapri("org.smarttube.stable") == "shell:am force-stop org.smarttube.stable")
    preveri("vrivanje ukaza zavrnjeno", P.ukazZapri("a.b; reboot") == null)
    preveri("presledek zavrnjen", P.ukazZapri("a.b c") == null)
    preveri("&& zavrnjen", P.ukazZapri("a.b&&rm") == null)
    preveri("brez pike zavrnjen", P.ukazZapri("reboot") == null)
    preveri("nova vrstica zavrnjena", P.ukazZapri("a.b\nreboot") == null)
    preveri("vrivanje ni dovoljeno zapreti", !P.smemoZapreti("a.b;reboot", "si.safeer.os", emptySet(), null))

    println("== sporocilo ADB")
    val m = P.sporocilo(P.A_OPEN, 1, 0, "shell:x\u0000".toByteArray())
    val g = P.preberiGlavo(m.copyOfRange(0, 24))
    preveri("glava: ukaz, magija, dolzina", g.ukaz == P.A_OPEN && g.veljavna && g.dolzina == 8 && g.arg0 == 1)
    preveri("pokvarjena magija ni veljavna", !AdbLokalnoPravila.Glava(P.A_OKAY, 0, 0, 0, 0, 0).veljavna)
    preveri("prevelika dolzina ni veljavna", !AdbLokalnoPravila.Glava(P.A_WRTE, 1, 1, P.NAJVEC_SPREJETIH + 1, 0, P.A_WRTE xor -1).veljavna)
    preveri("podpis samo za 20-bajtni zeton", P.zaPodpis(ByteArray(19)) == null && P.zaPodpis(ByteArray(20))!!.size == 35)

    println("== javni kljuc v obliki adbd")
    val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    val pub = kp.public as RSAPublicKey
    val zapis = P.javniKljucAdb(pub.modulus, pub.publicExponent.toInt(), "safeer@tv") { java.util.Base64.getEncoder().encodeToString(it) }
    val besedilo = String(zapis, Charsets.US_ASCII)
    preveri("konca z imenom in nicelnim bajtom", besedilo.endsWith(" safeer@tv\u0000"))
    val surovo = java.util.Base64.getDecoder().decode(besedilo.substringBefore(' '))
    preveri("dolzina 524 bajtov", surovo.size == 524)
    val b = ByteBuffer.wrap(surovo).order(ByteOrder.LITTLE_ENDIAN)
    val besed = b.int; val n0inv = b.int
    val modulLe = ByteArray(256).also { b.get(it) }; val rrLe = ByteArray(256).also { b.get(it) }; val eksp = b.int
    fun izLe(x: ByteArray) = BigInteger(1, x.reversedArray())
    preveri("64 besed", besed == 64)
    preveri("modul se ujema", izLe(modulLe) == pub.modulus)
    preveri("eksponent", eksp == pub.publicExponent.toInt())
    val r32 = BigInteger.ONE.shiftLeft(32)
    preveri("n0inv * n0 = -1 mod 2^32", BigInteger.valueOf(n0inv.toLong() and 0xffffffffL).multiply(pub.modulus.mod(r32)).mod(r32) == r32.subtract(BigInteger.ONE))
    preveri("rr = 2^4096 mod n", izLe(rrLe) == BigInteger.ONE.shiftLeft(4096).mod(pub.modulus))
    preveri("kljuc ni 2048 bitov -> napaka", try { P.javniKljucAdb(BigInteger.valueOf(65537), 3, "x") { "" }; false } catch (_: IllegalArgumentException) { true })

    println("== podpis zetona (kot ga preveri adbd: RSA_verify SHA-1)")
    val zeton = ByteArray(20) { it.toByte() }
    val sig = java.security.Signature.getInstance("NONEwithRSA").apply { initSign(kp.private); update(P.zaPodpis(zeton)!!) }.sign()
    val v = java.security.Signature.getInstance("SHA1withRSA")
    // adbd preveri, da je zeton »povzetek SHA-1«: dekodiran podpis mora biti DigestInfo(SHA-1) + zeton.
    val dek = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(javax.crypto.Cipher.DECRYPT_MODE, kp.public) }.doFinal(sig)
    preveri("podpis = DigestInfo SHA-1 + zeton", dek.contentEquals(P.SHA1_DIGEST_INFO + zeton))
    if (v.algorithm.isEmpty()) napak++

    // 2. 11. 2026: zapiranje se ustavi, ko uporabnik odpre aplikacijo (TV Browser zaprt 1,2 s po zagonu)
    preveri("brez odhoda zapiranje nadaljuje", P.smemoNadaljevati(4L, 4L))
    preveri("po odhodu iz nase dejavnosti se zapiranje ustavi", !P.smemoNadaljevati(4L, 5L))
    // Lastnik 8. 11. 2026: SmartTube zaprt na silo ob zagonu - tipka ali zagon iz zaganjalnika ustavi zapiranje takoj.
    preveri("tipka ali zagon med zapiranjem ga ustavi", !P.smemoNadaljevati(4L, 4L, 10L, 11L))
    preveri("brez tipke in odhoda zapiranje nadaljuje", P.smemoNadaljevati(4L, 4L, 10L, 10L))
    // Lastnik 9. 11. 2026: TV je preklical kljuc - vrstica ne sme kazati »Vklopljeno«.
    preveri("brez soglasja izklopljeno", P.stanjeVrstice(false, true) == P.VRSTICA_IZKLOP)
    preveri("soglasje in potrjen kljuc: vklopljeno", P.stanjeVrstice(true, false) == P.VRSTICA_VKLOP)
    preveri("soglasje, kljuc preklican: potrebna potrditev", P.stanjeVrstice(true, true) == P.VRSTICA_POTRDI)
    // 21. 12. 2026: TV aplikaciji dovoli zapreti samo sebe (killBackgroundProcesses tujih zavrne) - nase se zaprejo same.
    preveri("brskalnik se zapre sam, ko Link vodi Safeer OS", P.zapreSeSama("si.safeer.tv", "si.safeer.os"))
    preveri("brskalnik, ki vodi Link in Scit, ostane", !P.zapreSeSama("si.safeer.tv", "si.safeer.tv"))
    preveri("tuja aplikacija in zaganjalnik nista samozaprtje", !P.zapreSeSama("com.streamnexus.tv", null) && !P.zapreSeSama("si.safeer.os", "si.safeer.tv"))
    preveri("skrita aplikacija brez dela se zapre", P.smemSeZapreti(0, 400, 1_500L))
    preveri("vidna aplikacija ostane", !P.smemSeZapreti(1, 400, 1_500L))
    preveri("storitev (predvajanje, prenos, Link) ostane", !P.smemSeZapreti(0, 125, 1_500L) && !P.smemSeZapreti(0, 399, 1_500L))
    preveri("zastarela prosnja ne zapre pravkar odprte aplikacije", !P.smemSeZapreti(0, 400, P.PROSNJA_VELJA_MS + 1) && !P.smemSeZapreti(0, 400, -1L))
    // 21. 12. 2026: dnevnik je pisal »zaprto«, TV pa je zapiranje zavrnil (StreamNexus je tekel naprej).
    preveri("brez potrditve sistema dnevnik ne trdi »zaprto«", "zaprto" !in P.zapisZapiranja(false) && P.zapisZapiranja(true) == "zaprto")
    if (napak == 0) println("AdbLokalnoPravilaTest: OK") else { println("Napak: $napak"); kotlin.system.exitProcess(1) }
}
