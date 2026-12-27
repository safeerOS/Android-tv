package si.safeer.tv

import android.app.Application
import si.safeer.tv.cast.LinkVticniki

/** Zagon procesa: izpolni vticnike skupne kode Link Core z izvedbami, ki obstajajo samo na televizorju. */
class SafeerAplikacija : Application() {
    override fun onCreate() {
        // Pred vsem drugim: kljuce kroga, ki jih ta naprava ze pozna, zapisemo, preden Link sprejme karkoli (A-H1).
        si.safeer.tv.cast.Dostop.zapomniZnane(this)
        super.onCreate()
        si.safeer.tv.os.Samozaprtje.prijavi(this)
        // Predvajalnik nima zaslona za vprasanje (KrogPasice).
        if (BuildConfig.FLAVOR in setOf("os", "tablica", "telefon", "brskalnik")) si.safeer.tv.os.KrogVrnitev.zacni()
        LinkVticniki.jeRele = { gostitelj, vrata -> si.safeer.tv.link.GlobalLink.jeRele(gostitelj, vrata) }
        LinkVticniki.prekHuba = { metoda, pot, glave, vhod, izhod, poizvedba ->
            si.safeer.tv.link.DatotekeStreznik.prekHuba(metoda, pot, glave, vhod, izhod, poizvedba)
        }
        LinkVticniki.obUmikuPred = listOf(
            { app -> si.safeer.tv.link.DeljenjeZaslonaStoritev.ustaviBrezDostopa(app as android.content.Context) },
            { app -> si.safeer.tv.link.ZaupanjeZaslona.pocisti(app as android.content.Context) },
        )
        LinkVticniki.obUmikuPo = listOf({ app -> si.safeer.tv.link.VnosVklop.uskladi(app as android.content.Context, "krog") })
    }
}
