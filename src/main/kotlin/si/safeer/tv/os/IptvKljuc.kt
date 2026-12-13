package si.safeer.tv.os

import android.content.Context
import android.util.Base64
import java.security.SecureRandom

/** Podatkovni kljuc za [IptvSifrirano]: nakljucnih 32 bajtov, zavitih v Keystore ([ZetonKeystore], [ZetonPravila]). NEPREIZKUSENO NA NAPRAVI. */
object IptvKljuc {
    private const val PREFS = "safeer_os_iptv_kljuc"
    private const val KLJUC = "iptv_k"
    @Volatile private var predpomnjen: ByteArray? = null

    /** Kljuc ali null (Keystore ne dela: seznami ostanejo kot doslej, nic ne izgine). */
    @Synchronized fun kljuc(c: Context): ByteArray? {
        predpomnjen?.let { return it }
        val sh = ZetonKeystore.shramba(c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        val obstojec = ZetonPravila.preberi(sh, ZetonKeystore, "ni_starega", KLJUC)?.let { try { Base64.decode(it, Base64.NO_WRAP) } catch (_: Exception) { null } }
        if (obstojec != null && obstojec.size == 32) return obstojec.also { predpomnjen = it }
        // Pregled 13. 12. 2026: zapis obstaja, a ga ni mogoce dešifrirati - veljavnega kljuca ne prepisemo z novim (seznami ostanejo berljivi).
        if (sh.beri(KLJUC) != null && !ZetonPravila.smemObnoviti(sh, ZetonKeystore, KLJUC)) return null
        val nov = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return if (ZetonPravila.shrani(sh, ZetonKeystore, "ni_starega", KLJUC, Base64.encodeToString(nov, Base64.NO_WRAP))) nov.also { predpomnjen = it } else null
    }
}
