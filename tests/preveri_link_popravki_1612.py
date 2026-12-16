#!/usr/bin/env python3
"""Varovalo: prenos varnostnih popravkov Linka 16. 12. 2026 (krog zaupanja, mesh.route) v Kotlin Link Core.
Besedilni preizkus, da kljucne zascite obstajajo; pravi preizkusi so KrogUmikTest.kt in MeshTest.kt."""
import pathlib, sys
k = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv/cast"
krog = (k / "KrogZaupanja.kt").read_text()
hub = (k / "HubUsmerjevalnik.kt").read_text()
json_ = (k / "JsonLahki.kt").read_text()
pogoji = [
    ("krog: NAJVEC_CAS", "const val NAJVEC_CAS = 1e12" in krog),
    ("krog: cas() z mejo", "it.isFinite() && it >= 0.0 && it <= NAJVEC_CAS" in krog),
    ("krog: potrjen vpis", "private fun potrjen(c: Clan)" in krog),
    ("krog: umik znizuje nepotrjen dodano", "nizje(" in krog and "zdajClan.dodano >= ob" in krog),
    ("krog: znizani dodano preziv zapis na 3 decimalke", "minOf(Math.nextDown(x), x - 0.001)" in krog and "Math.nextDown(ob" not in krog),
    ("krog: nepotrjen ne zamenja potrjenega", "potrjen(obstojeci) && !potrjen(nov)" in krog),
    ("krog: umakni vrne true samo ce clana ni", "!jeVeljaven(clani.getValue(id))" in krog),
    ("krog: umik z ob <= 0 prezri", "ob <= 0.0" in krog),
    ("json: objektBrezPodvojenih", "fun objektBrezPodvojenih" in json_ and "zavrniPodvojene" in json_),
    ("hub: SISTEMSKI_TIPI", 'internal val SISTEMSKI_TIPI = setOf("cast.devices"' in hub and "in SISTEMSKI_TIPI) return null" in hub),
    ("hub: mesh.route brez podvojenih kljucev", "JsonLahki.objektBrezPodvojenih(msg)" in hub),
    ("hub: sender_device iz kroga", "private fun senderDeviceNaNovo" in hub and hub.count("senderDeviceNaNovo(vsebina, msg)") >= 1),
    ("hub: izvor podpisan (safeer-mesh-izvor-v1), relay brez izvora zavrnjen", "safeer-mesh-izvor-v1" in hub and "if (izvor == null || izvor.nizAli(\"hub\") != sosedId) return null" in hub and hub.count("nonceNov(izvor)") == 1 and "izvorCasVredu" in hub),
    ("hub: izvor preverjen proti sredisceu iz relay vnosa, nepodpisano samo za lokalno napravo", "!sosedovaLokalna) return null" in hub and "zadnjiRelay[sosedId]?.get(posiljatelj)?.nizAli(\"hub\")" in hub),
    ("hub: kvota nonce na izvor.hub, \\n v poljih neveljaven", 'startsWith("$hub:")' in hub and "'\\n' in hub" in hub and "'\\n' in lastniId" in hub),
    ("hub: izvor z nasim id zavrnjen", "if (hub == lastniId) return false" in hub),
    ("hub: zascita pred ponovitvijo (ts, nonce)", "NAJVEC_RAZLIKA_S" in hub and "videniNonce" in hub),
    ("hub: brez posiljatelja samo pair.code/pair.done", 'setOf("pair.code", "pair.done")' in hub),
    ("hub: sosed ne govori v imenu lokalne naprave", "register.povezavaOd(it).let { p -> p == null || p is Namestnik }" in hub),
    ("hub: relay ob uporabi samo clani", "it != lastniId && jeClan(it) && register.povezavaOd(it)" in hub),
    ("krog: ime nepotrjenega vnosa ne zaklene (imenovano <= zdaj + 1 dan)", "nov.imenovano <= zdaj() + 86400.0" in krog),
    ("hub: odidi javi samo res odsle", "zaostali.add(id)" in hub and "it !in zaostali" in hub),
    ("krog: imenovano v daljni prihodnosti = 0", "takeIf { it <= zdaj() + 86400.0 } ?: 0.0" in krog),
    ("krog: nepotrjen vnos tik pod umikom prezivi zaokrozitev", "nov0.copy(dodano = nizje(u.umaknjeno), podpis = \"\")" in krog and "if (ob < 0.001) continue" in krog),
    ("hub: posredna pot samo clani", "|| !jeClan(did)) continue" in hub),
    ("hub: id drugega soseda ni naprava", "it == sosedId || it !in drugiSosedje" in hub),
]
napake = [i for i, ok in pogoji if not ok]
print("\n".join("MANJKA: " + n for n in napake) or "popravki 16. 12. 2026 (krog, mesh.route): zascite so na mestu")
sys.exit(1 if napake else 0)
