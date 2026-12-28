package si.safeer.tv.cast

import javax.net.ssl.SSLSocketFactory

/** Tovarna TLS samo z 1.2 in 1.3 za HttpsURLConnection (Pin, HubTls); privzete nastavitve Androida 9 dovolijo tudi 1.0. */
class SamoTls(private val d: SSLSocketFactory) : SSLSocketFactory() {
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
