package si.safeer.tv.os

import si.safeer.tv.R

import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Pripeto potrdilo sredisca Safeer Linka.
 *
 * Sredisce (Safeer Browser na tem televizorju) ima samopodpisano potrdilo; njegov odtis SHA-256
 * dobimo skupaj z zetonom. Zaupamo samo potrdilu s tem odtisom - nobeni izdajateljski verigi,
 * nobenemu imenu gostitelja (naslov je 127.0.0.1 ali naslov v domacem omrezju).
 */
object Pin {
    // Lastni zaupnik je namen: zaupamo samo pripetemu odtisu sredisca, nobeni verigi izdajateljev.
    @Suppress("CustomX509TrustManager")
    class Zaupnik(odtis: String) : X509TrustManager {
        // Zunanji pregled 2. 11. 2026: odtis normaliziramo tudi tu (kot HubTls) in primerjamo v stalnem casu.
        private val odtis = normaliziraj(odtis)

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            throw java.security.cert.CertificateException("Odjemalska potrdila niso v rabi.")

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val list = chain.firstOrNull() ?: throw java.security.cert.CertificateException("Ni potrdila.")
            val dobljeni = sha256Hex(list.encoded)
            if (!odtisaEnaka(dobljeni, odtis)) {
                throw java.security.cert.CertificateException("Potrdilo sredisca se ne ujema s pripetim odtisom.")
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    fun tovarna(odtis: String): Pair<SSLSocketFactory, Zaupnik> {
        val zaupnik = Zaupnik(normaliziraj(odtis))
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(zaupnik), java.security.SecureRandom())
        return SamoTls12(ctx.socketFactory) to zaupnik
    }

    /** Suricode 16. 12. 2026: tovarna za HttpsURLConnection prej ni omejila protokolov; zdaj samo TLS 1.2 in 1.3 (kot HubTls, CastSeja). */
    private class SamoTls12(private val d: SSLSocketFactory) : SSLSocketFactory() {
        private fun p(s: java.net.Socket): java.net.Socket {
            (s as? javax.net.ssl.SSLSocket)?.let { t ->
                val v = t.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }
                if (v.isNotEmpty()) t.enabledProtocols = v.toTypedArray()
            }
            return s
        }
        override fun getDefaultCipherSuites(): Array<String> = d.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = d.supportedCipherSuites
        override fun createSocket(s: java.net.Socket, h: String, port: Int, a: Boolean): java.net.Socket = p(d.createSocket(s, h, port, a))
        override fun createSocket(h: String, port: Int): java.net.Socket = p(d.createSocket(h, port))
        override fun createSocket(h: String, port: Int, la: java.net.InetAddress, lp: Int): java.net.Socket = p(d.createSocket(h, port, la, lp))
        override fun createSocket(a: java.net.InetAddress, port: Int): java.net.Socket = p(d.createSocket(a, port))
        override fun createSocket(a: java.net.InetAddress, port: Int, la: java.net.InetAddress, lp: Int): java.net.Socket = p(d.createSocket(a, port, la, lp))
        override fun createSocket(): java.net.Socket = p(d.createSocket())
    }

    /** Ime gostitelja ne pove nicesar (IP v domacem omrezju); odtis je edina resnica. */
    val brezImena: HostnameVerifier = HostnameVerifier { _, _ -> true }

    fun normaliziraj(odtis: String): String = odtis.trim().lowercase().replace(":", "")

    /** Odtisa po normalizaciji, primerjana v stalnem casu (MessageDigest.isEqual); prazen odtis ni nikoli enak. */
    fun odtisaEnaka(a: String, b: String): Boolean {
        val x = normaliziraj(a)
        val y = normaliziraj(b)
        return x.isNotEmpty() && y.isNotEmpty() && MessageDigest.isEqual(x.toByteArray(), y.toByteArray())
    }

    fun sha256Hex(b: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
