"""Preklop huba v HubDiscovery (Android, brez JVM preizkusa): vezava preverjena v izvorni kodi."""
import pathlib
import re
import sys

mapa = pathlib.Path(__file__).parent.parent / "src/main/kotlin/si/safeer/tv/cast"
k, krmilnik, sprejemnik, seznanitve = ((mapa / f"{ime}.kt").read_text() for ime in ("HubDiscovery", "HubKrmilnik", "CastReceiverService", "Seznanitve"))
preverbe = {
    "odlocitev IzvolitevHuba.obPreklopu": "IzvolitevHuba.obPreklopu(" in k,
    "kljuc huba iz kroga po id iz oglasa": re.search(r"KrogNaprave\.kljucHuba\(app, \w*[Ii]d\w*\)", k),
    "preverba huba pripne kljuc iz kroga": "HubTls.okhttp(g, pripeti, kljuc)" in k,
    "po zaupanju prek kroga steje tudi pripet odtis": re.search(r"fun jeSeznanjena[\s\S]{0,300}HubTls\.pripetiOdtis", k),
    "sejni zeton ne steje za seznanitev": "IzvolitevHuba.jeZetonSeznanitve(" in k,
    "deljena HubDiscovery ni odvisna od HubKrmilnik (ga ni v Link Core)": "HubKrmilnik." not in k,
    "kljuc izvoljenega huba velja le ob njegovem pripetem odtisu": re.search(r"fun kljucIzvoljenega\([\s\S]{0,600}HubTls\.pripetiOdtis", krmilnik),
    "vlogo odjemalca izvoljenega huba preklop ne izbrise": not re.search(r"fun izvoljeniHub\([^\n]*\{(?:(?!\n    \})[\s\S])*pripetiOdtis", krmilnik),
    "pripenjanje kljuca gre prek kljucIzvoljenega": all("HubKrmilnik.kljucIzvoljenega(" in (mapa.parent / pot).read_text()
        for pot in ("cast/CastReceiverService.kt", "link/QrPrijavaActivity.kt", "link/DeljenjeZaslonaStoritev.kt")),
    "sejni zeton se shrani tudi po preklopu po krogu": re.search(r"fun shraniSejo[\s\S]{0,400}HubTls\.pripetiOdtis", sprejemnik),
    "sejni zeton se ne shrani med seznanitve": "IzvolitevHuba.jeZetonSeznanitve(zeton)" in seznanitve,
    "odjemalec s kljucem iz kroga se ne kopici v predpomnilniku": "if (kljuc != null) novPreverjalnik" in k,
    "shranjen zeton se preveri s pripetim odtisom": "if (poKrogu || znanZeton != null) odtisOglasa" in k,
    "tuj oglas ne odstrani pripetja": "remove(HubTls.KEY_HUB_FP)" not in k,
    "po vrnitvi pripetega huba se zeton povrne": "Seznanitve.zeton(app, pripetiZdaj.orEmpty())" in k,
    "sprejemnik se brez pripetja ne poveze": re.search(r"fun connectToHub[\s\S]{0,1600}if \(HubTls\.pripetiOdtis\(this\) == null && HubKrmilnik\.kljucIzvoljenega\(this\) == null\)", sprejemnik),
    "izvolitev: clan kroga mora pokazati svoj kljuc in oglaseni odtis": "preveriHub(\"https://$gostitelj:${info.port}\", hub.odtis.takeIf" in k
        and "preveriHub(\"https://$gostitelj:${info.port}\", null)" not in k,
    "prezrt hub na shranjenem naslovu se se vrne iskalcu": re.search(r"izid == IzvolitevHuba\.Preklop\.PREZRI\) \{\s*(//[^\n]*\s*)?if \(istiHub\(znani, naslov\)\) zakljuci\(naslov\)", k),
    "privzeta pot za vstopnico je /cast/ticket": '?: "/cast/ticket"' in k and "/api/auth/ws-ticket\"" not in k,
    "sprejemnik brez pripetja ga obnovi samo clanu kroga (odtis in kljuc)": "obnoviPripetje()" in sprejemnik
        and "HubTls.okhttp(okhttp3.OkHttpClient.Builder(), h.odtis, kljuc)" in sprejemnik and "HubTls.shraniOdtis(this" in sprejemnik,
    "po Pozabi napravo (brez hub_url) pripetja ne obnavlja; eno iskanje naenkrat": "if (obnavljam || shranjenNaslov.isBlank()) return" in sprejemnik,
    "obnova pripetja: pozen odgovor ne prepise novejsega naslova": "!= shranjenNaslov) return@post" in sprejemnik,
    "obnova pripetja: po neuspehu poskusi naslednjega clana kroga": "poskusi(i + 1)" in sprejemnik,
    "ze shranjena stara pot se bere kot /cast/ticket": "/api/auth/ws-ticket" in sprejemnik,
}
for opis, ok in preverbe.items():
    print("  OK  " if ok else "  NAPAKA", opis)
sys.exit(0 if all(preverbe.values()) else 1)
