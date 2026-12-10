"""Preklop huba v HubDiscovery (Android, brez JVM preizkusa): vezava preverjena v izvorni kodi."""
import pathlib
import re
import sys

k = (pathlib.Path(__file__).parent.parent / "src/main/kotlin/si/safeer/tv/cast/HubDiscovery.kt").read_text()
preverbe = {
    "odlocitev IzvolitevHuba.obPreklopu": "IzvolitevHuba.obPreklopu(" in k,
    "kljuc huba iz kroga po id iz oglasa": re.search(r"KrogNaprave\.kljucHuba\(app, \w*[Ii]d\w*\)", k),
    "preverba huba pripne kljuc iz kroga": "HubTls.okhttp(g, pripeti, kljuc)" in k,
    "po zaupanju prek kroga steje tudi pripet odtis": re.search(r"fun jeSeznanjena[\s\S]{0,300}HubTls\.pripetiOdtis", k),
    "sejni zeton ne steje za seznanitev": "IzvolitevHuba.jeZetonSeznanitve(" in k,
    "po krogu se posodobi tudi izvoljeni hub": "HubKrmilnik.KLJUC_IZVOLJENI_ID, idHuba" in k,
    "odjemalec s kljucem iz kroga se ne kopici v predpomnilniku": "if (kljuc != null) novPreverjalnik" in k,
    "shranjen zeton se preveri s pripetim odtisom": "if (poKrogu || znanZeton != null) odtisOglasa" in k,
}
for opis, ok in preverbe.items():
    print("  OK  " if ok else "  NAPAKA", opis)
sys.exit(0 if all(preverbe.values()) else 1)
