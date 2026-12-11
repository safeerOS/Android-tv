package si.safeer.tv.os

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Pravila namestitve APK prek seje PackageInstaller (os/NamestitevSeja) - brez Androida, preizkus
 * tests/NamestitevPravilaTest.kt.
 *
 * Zakaj seja (lastnik 25. 10. 2026: »enkrat uporabnik da vsa dovoljenja aplikaciji, ob posodobitvi ni potrebno
 * znova«): prej smo APK predali sistemskemu namestitelju z ACTION_VIEW; ta zapise vir LOCAL_FILE (izmerjeno na OnePlus 9,
 * Android 14: packageSource=3). AOSP 13 in 14 (InstallPackageHelper.updateSettingsInternalLI) ob VSAKI namestitvi z
 * virom LOCAL_FILE ali DOWNLOADED_FILE nastavi ACCESS_RESTRICTED_SETTINGS na MODE_ERRORED - tudi ob posodobitvi, zato
 * je vsaka posodobitev znova zaklenila »omejene nastavitve« (dostopnost, dostop do obvestil). Seja z virom
 * PACKAGE_SOURCE_OTHER stanja ne spremeni: kar je uporabnik enkrat dovolil, ostane.
 *
 * Vir povemo posteno (lastnik: varnost uporabnika pred udobjem): samo Safeerjeve aplikacije (isti podpisni kljuc kot
 * Safeer, ki namesca) in posodobitev iz safeer.si (SHA-256 iz os/razlicice.json) dobijo OTHER. Tuj APK iz Datotek ostane
 * LOCAL_FILE, iz spleta DOWNLOADED_FILE - zascita Androida pred zlonamernimi aplikacijami zanj velja naprej. STORE ne
 * uporabimo: Safeer ni trgovina (posodablja samo sebe in svoje aplikacije), za omejitve pa je v AOSP 13-16 OTHER enak
 * STORE (odloca samo LOCAL_FILE/DOWNLOADED_FILE oziroma zaupanje v namestitelja).
 */
object NamestitevPravila {

    // Vrednosti iz android.content.pm.PackageInstaller (AOSP android14-release, preverjeno 25. 10. 2026).
    const val VIR_NEDOLOCEN = 0      // PACKAGE_SOURCE_UNSPECIFIED
    const val VIR_DRUGO = 1          // PACKAGE_SOURCE_OTHER
    const val VIR_TRGOVINA = 2       // PACKAGE_SOURCE_STORE
    const val VIR_DATOTEKA = 3       // PACKAGE_SOURCE_LOCAL_FILE
    const val VIR_PRENOS = 4         // PACKAGE_SOURCE_DOWNLOADED_FILE

    const val UPORABNIK_NEDOLOCENO = 0   // SessionParams.USER_ACTION_UNSPECIFIED
    const val UPORABNIK_NI_POTREBEN = 2  // SessionParams.USER_ACTION_NOT_REQUIRED

    const val STATUS_POTRDITEV = -1      // STATUS_PENDING_USER_ACTION
    const val STATUS_USPEH = 0
    const val STATUS_NAPAKA = 1          // STATUS_FAILURE (notranja napaka, neznan vzrok)
    const val STATUS_BLOKIRANO = 2       // STATUS_FAILURE_BLOCKED (pravilnik naprave)
    const val STATUS_PREKINJENO = 3      // STATUS_FAILURE_ABORTED (zavrnil je uporabnik ali preverjevalnik, npr. Play Protect)

    /** Od kod je APK. */
    enum class Izvor {
        /** Posodobitev Safeerja iz safeer.si (os/Posodobitve): vsota SHA-256 iz os/razlicice.json. */
        POSODOBITEV,
        /** Datoteka na napravi (Datoteke, content://). */
        DATOTEKA,
        /** Prenos iz brskalnika ali od ponudnika aplikacij (TrgovineAplikacij). */
        SPLET
    }

    /** Podpis APK v primerjavi s podpisom Safeerja, ki namesca. */
    enum class Podpis { NAS, TUJ, NEZNAN }

    /**
     * NAS: APK ima natanko iste podpisnike kot Safeer (odtisi SHA-256 potrdil). Prazen seznam (Android podpisa ni dal)
     * je NEZNAN - nikoli NAS.
     */
    fun podpis(nasi: Collection<String>, apk: Collection<String>): Podpis {
        val n = nasi.map { it.lowercase() }.toSet()
        val a = apk.map { it.lowercase() }.toSet()
        return when {
            n.isEmpty() || a.isEmpty() -> Podpis.NEZNAN
            n == a -> Podpis.NAS
            else -> Podpis.TUJ
        }
    }

    /**
     * Vir paketa za SessionParams.setPackageSource; null = ne namestimo. Posodobitev s tujim podpisom zavrnemo (Android
     * bi jo prav tako, a uporabnik naj izve zakaj); neznan podpis pri posodobitvi se tudi zavrne (P-M1, pregled 9. 12. 2026): vsota SHA-256 pride z istega
     * strezniku kot APK, zato sama pristnosti ne dokazuje.
     */
    fun virPaketa(izvor: Izvor, podpis: Podpis, paket: String): Int? = when {
        izvor == Izvor.POSODOBITEV -> if (podpis != Podpis.NAS) null else VIR_DRUGO // P-M1: tudi NEZNAN se zavrne
        // Grok 8, S8: nas podpis velja samo za Safeerjeve pakete - stara ali tuja gradnja z nasim kljucem pod drugim
        // imenom paketa ostane pod zascito Androida (omejene nastavitve).
        podpis == Podpis.NAS && paket in SAFEER_PAKETI -> VIR_DRUGO
        izvor == Izvor.DATOTEKA -> VIR_DATOTEKA
        else -> VIR_PRENOS
    }

    /** Safeerjeve aplikacije (applicationId okusov v build.gradle in Safeer Browser za telefon) - Grok 8, S8. */
    val SAFEER_PAKETI = setOf("si.safeer.tv", "si.safeer.os", "si.safeer.tablet", "si.safeer.phone", "si.safeer.player", "com.safeer.mobile.browser")

    /** Odtis kljuca izdaje Safeer Browser za telefon (drug kljuc kot Safeer OS). */
    const val PODPIS_MOBILNEGA = "442b4a455551887ddb7bb2f2f62cc1574ee3ef0eebb56246a2e425c9e9d9cc55"

    enum class Zavrnitev { DRUG_PODPISNIK, NI_SAFEER }

    /**
     * P-H1 (pregled 9. 12. 2026): APK, ki ga ne ponudimo v namestitev. [apk]: podpisniki APK z zgodovino zamenjave
     * kljuca; [namescena]: podpisniki namescene aplikacije istega paketa (null = ni namescena); [nasi]: podpisniki tega
     * Safeerja. Kadar Android podpisa APK ne da, odloci sistem.
     */
    fun zavrnitev(paket: String, apk: Collection<String>, namescena: Collection<String>?, nasi: Collection<String>): Zavrnitev? {
        val a = apk.map { it.lowercase() }.toSet()
        // Najprej ponarejen Safeer (tudi brez podpisa): ob njem ne svetujemo, naj se pravi odstrani.
        if (paket in SAFEER_PAKETI && nasi.isNotEmpty()) {
            val dovoljeni = nasi.map { it.lowercase() } +
                if (paket == "com.safeer.mobile.browser") listOf(PODPIS_MOBILNEGA) else emptyList()
            if (dovoljeni.none { it in a }) return Zavrnitev.NI_SAFEER
        }
        // Tuja aplikacija, ki ji Android podpisa ne da: odloci sistem.
        val stari = namescena.orEmpty().map { it.lowercase() }
        return if (a.isNotEmpty() && stari.isNotEmpty() && stari.none { it in a }) Zavrnitev.DRUG_PODPISNIK else null
    }

    /**
     * SessionParams.setRequireUserAction: Safeerjeve aplikacije (posodobitev iz safeer.si ali nas podpis) brez
     * dodatnega okna Androida - uporabnik je »Namesti« ze potrdil v Safeerju. Android okno vseeno pokaze, ce pogoji niso
     * izpolnjeni (prva namestitev, Safeer ni namestitelj te aplikacije, targetSdk) - takrat pride STATUS_PENDING_USER_ACTION.
     * Tuj APK: vedno potrditev Androida (okno sistema, zasciteno pred prekrivanjem).
     */
    fun zahtevaUporabnika(izvor: Izvor, podpis: Podpis, paket: String): Int =
        if (izvor == Izvor.POSODOBITEV || (podpis == Podpis.NAS && paket in SAFEER_PAKETI)) UPORABNIK_NI_POTREBEN else UPORABNIK_NEDOLOCENO

    /** Kaj storiti ob stanju seje (PackageInstaller.EXTRA_STATUS). */
    enum class Odziv {
        /** Pokazi okno Androida (EXTRA_INTENT). */
        POTRDITEV,
        USPEH,
        /** Uporabnik je zavrnil: nic vec. */
        PREKLIC,
        /** Seja na tej napravi ne dela (notranja napaka): rezerva - sistemski namestitelj (ACTION_VIEW). */
        STARA_POT,
        /**
         * APK ne gre na to napravo (neveljaven, spor podpisa, prostor, nezdruzljiv) ali ga je zavrnil pravilnik naprave
         * (BLOCKED): sporocilo uporabniku, brez stare poti.
         */
        NAPAKA
    }

    fun odziv(status: Int, potrditevPrikazana: Boolean): Odziv = when (status) {
        STATUS_POTRDITEV -> Odziv.POTRDITEV
        STATUS_USPEH -> Odziv.USPEH
        // Grok 8, S1: ABORTED brez okna Androida (posodobitev brez potrditve, zavrnitev preverjevalnika ali pravilnika,
        // proces medtem koncan) ni uporabnikov »Preklici« - uporabnik mora izvedeti, da namestitve ni bilo.
        STATUS_PREKINJENO -> if (potrditevPrikazana) Odziv.PREKLIC else Odziv.NAPAKA
        STATUS_NAPAKA -> Odziv.STARA_POT
        // BLOCKED: namestitev je zavrnil pravilnik naprave - druga pot bi ga obsla, zato samo sporocilo. Zavrnitev
        // preverjevalnika (Google Play Protect, okno se ob seji pokaze - OnePlus 9, 25. 10. 2026) pride kot ABORTED
        // (AOSP 14 installStatusToPublicStatus: VERIFICATION_FAILURE -> STATUS_FAILURE_ABORTED) in je PREKLIC.
        STATUS_BLOKIRANO -> Odziv.NAPAKA
        else -> Odziv.NAPAKA
    }

    /**
     * Prepise [vhod] v [izhod] in vrne SHA-256 PREPISANIH bajtov - vsoto preverimo na istih bajtih, ki gredo v sejo,
     * ne na datoteki, prebrani prej (TOCTOU). [prekinjeno] ustavi prepis (InterruptedException).
     */
    fun prepisi(vhod: InputStream, izhod: OutputStream, prekinjeno: () -> Boolean = { false },
                /** Grok 8, S3: najvec toliko bajtov (neskoncen tok ne napolni pomnilnika naprave); vec = IOException. */
                najvec: Long = Long.MAX_VALUE, napredek: (Long) -> Unit = {}): String {
        val h = MessageDigest.getInstance("SHA-256")
        val b = ByteArray(1 shl 16)
        var skupaj = 0L
        while (true) {
            val n = vhod.read(b)
            if (n < 0) break
            if (prekinjeno()) throw InterruptedException("prekinjeno")
            if (n == 0) continue
            if (skupaj + n > najvec) throw java.io.IOException("prevelik: vec kot $najvec bajtov")
            izhod.write(b, 0, n); h.update(b, 0, n); skupaj += n
            napredek(skupaj)
        }
        return hex(h.digest())
    }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    /** Najvecji APK, ki ga prenesemo ali kopiramo (Grok 8, S3): Safeerjevi so pod 150 MB, vec kot 1 GiB ni obicajen APK. */
    const val NAJVEC_APK = 1L shl 30
    /** Prostor, ki mora ostati na disku poleg APK. */
    const val REZERVA_PROSTORA = 64L shl 20

    /** Prenos je celoten: napovedana dolzina (Content-Length), ce je znana, se ujema s prebranim (Grok 8, S4). */
    fun popolnPrenos(prebrano: Long, napovedano: Long): Boolean = napovedano <= 0 || prebrano == napovedano

    /**
     * Naslov za prenos APK (Grok 8, S4): https ostane, http poskusimo kot https (APK prek http bi lahko kdo med potjo
     * zamenjal - kot Safeer brskalnik, ki gre na https, ce ga stran ponuja), vse drugo null.
     */
    fun httpsNaslov(url: String): String? {
        val u = url.trim()
        return when {
            u.startsWith("https://", ignoreCase = true) -> u
            u.startsWith("http://", ignoreCase = true) -> "https://" + u.substring(7)
            else -> null
        }
    }

    /**
     * Grok 8, S6: posodobitev iz os/razlicice.json je res ta paket, novejsa od namescene in (ce jo seznam pove) natanko
     * napovedana razlicica - ne starejsa gradnja pod novo oznako.
     */
    fun pravaPosodobitev(paketApk: String?, kodaApk: Long, nasPaket: String, namescena: Long, napovedana: Long): Boolean =
        paketApk == nasPaket && kodaApk > namescena && (napovedana <= 0 || kodaApk == napovedana)

    /** Primerjava vsot v stalnem casu (64 znakov hex, velike/male crke enako). Prazna ali napacne dolzine ni enaka. */
    fun enakaVsota(a: String?, b: String?): Boolean {
        val x = (a ?: "").trim().lowercase(); val y = (b ?: "").trim().lowercase()
        if (x.length != 64 || y.length != 64) return false
        return MessageDigest.isEqual(x.toByteArray(Charsets.US_ASCII), y.toByteArray(Charsets.US_ASCII))
    }
}
