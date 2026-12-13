package si.safeer.tv.os

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore za zetone huba (pravila in migracija: [ZetonPravila]; pregled D1, najdba 16). AES-256-GCM, ime vrednosti
 * je pridruzeni podatek. NEPREIZKUSENO NA NAPRAVI (Keystore je samo na Androidu): preizkus samo pravil.
 */
object ZetonKeystore : ZetonPravila.Sifra {
    private const val ALIAS = "safeer-os-zetoni"
    private const val SIFRA = "AES/GCM/NoPadding"

    private fun kljuc(): SecretKey? = try {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        LinaVmesnikPravila.kljucAliObnovi({ ks.getKey(ALIAS, null) as? SecretKey }, { ks.deleteEntry(ALIAS) }) {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true).setKeySize(256).build())
                generateKey()
            }
        }
    } catch (_: Exception) { null }

    override fun sifriraj(ime: String, besedilo: String): String? = try {
        val c = Cipher.getInstance(SIFRA)
        c.init(Cipher.ENCRYPT_MODE, kljuc() ?: return null)
        c.updateAAD(ime.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(besedilo.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    } catch (_: Exception) { null }

    override fun desifriraj(ime: String, sifrat: String): String? = try {
        val d = sifrat.split(":")
        if (d.size != 2) null else {
            val c = Cipher.getInstance(SIFRA)
            c.init(Cipher.DECRYPT_MODE, kljuc() ?: return null, GCMParameterSpec(128, Base64.decode(d[0], Base64.NO_WRAP)))
            c.updateAAD(ime.toByteArray(Charsets.UTF_8))
            String(c.doFinal(Base64.decode(d[1], Base64.NO_WRAP)), Charsets.UTF_8)
        }
    } catch (_: Exception) { null }

    fun shramba(p: SharedPreferences): ZetonPravila.Shramba = object : ZetonPravila.Shramba {
        override fun beri(kljuc: String) = p.getString(kljuc, null)
        override fun pisi(kljuc: String, vrednost: String) = p.edit().putString(kljuc, vrednost).commit()
        override fun odstrani(kljuc: String) { p.edit().remove(kljuc).commit() }
    }
}
