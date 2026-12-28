#!/usr/bin/env python3
"""CodeRabbit, izdaja 2.1.250 (28. 12. 2026): vezave v razredih, ki jih JVM brez Androida ne prevede."""
import pathlib, re, sys
K = pathlib.Path(__file__).resolve().parent.parent
def b(p): return (K / "src/main/kotlin/si/safeer/tv" / p).read_text(encoding="utf-8")
napake = []
def preveri(opis, pogoj):
    if not pogoj: napake.append(opis)

par, odkritje, krmilnik, naprave = b("cast/HubPairing.kt"), b("cast/HubDiscovery.kt"), b("cast/HubKrmilnik.kt"), b("cast/KrogNaprave.kt")
# tv1, tel2: poverilnice po omrezju pod kljucavnico odjave; neuspeh seznanitev javi kot napako
preveri("tv1: obe seznanitvi preverita izid shranjevanja", par.count("if (!shraniZeton(app,") == 2)
preveri("tel2: seznanitev pise pod kljucavnico odjave", "KrogNaprave.zapisiPovezavo(context, oznaka)" in par)
preveri("tel2: iskanje pise pod kljucavnico odjave", "KrogNaprave.zapisiPovezavo(app, oznaka)" in odkritje and "pocistiPovezavo" not in odkritje)
preveri("tel2: izvoljeni hub pise pod kljucavnico odjave", "KrogNaprave.zapisiPovezavo(app, oznaka)" in krmilnik)
preveri("tel2: ciscenje je del odjave", re.search(r"k\.pozabi \{\s+pocistiPovezavo\(app\)", naprave))
most = b("link/LinkMost.kt")
if "pocistiSe: () -> Unit" in naprave:
    preveri("Utv7: identiteta se brise znotraj odjave", "pocistiSe = {" in most and "Identiteta.pozabi" in most.split("pocistiSe = {", 1)[1][:300])
else:
    preveri("Utv7: identiteta se brise znotraj odjave", False)
up = b("os/LinkUpravitelj.kt")
preveri("Utv9: po zastarelem odgovoru nova prosnja", "if (tece) zahtevajPoverilnice(); return@zahtevaj" in up)
preveri("Utv9: identiteta pod kljucavnico odjave", "zaOznako(app, oznaka) { Identiteta.shrani(app, p) }" in up)
pasica = b("os/PredajaObvestilo.kt")
preveri("Utv11: zamenjana ponudba se ne pokaze", "velja = { Predaja.cakajoca === po && po.velja() }" in pasica and "if (!velja()) return true" in pasica)
preveri("Utv11: za zastarelo pride naslednja", "while (!vidna) odlozene.remove(" in pasica)
preveri("Utv13: preklic konca previjanje", re.search(r"fun preklici\(\) \{[^}]*tecePrevijanje = 0", b("os/SprotnaPomoc.kt")))
krog = b("os/KrogPasice.kt")
preveri("tv6: odhod z zaslona pozabi vidno vrnitev", "vrnitevVidna = false" in krog.split("fun odpni", 1)[1].split("private fun", 1)[0])
vr = b("os/KrogVrnitev.kt").split("fun zavrni", 1)[1]
preveri("Utv8: cas zavrnitve pred umikom iz vrste", vr.find("putLong") < vr.find("pravila.odlocen"))
for stran in ("assets/link/index.html",):
    html = (K / stran).read_text(encoding="utf-8")
    zasloni = re.findall(r'<section class="zaslon\b.*?</section>', html, re.S)
    preveri("Utv1: sporocilo po odjavi je zunaj zaslonov", 'id="opombaPozabi"' in html and not any('id="opombaPozabi"' in z for z in zasloni))
js = (K / "assets/link/link.js").read_text(encoding="utf-8")
preveri("Utv3: napaka preimenovanja je vidna v plosci", 'preimenovanje_ni_uspelo") besedilo("opombaDeljenje", sporocilo)' in js)
# pregled 28. 12.: zapis seznanitve tudi ob umiku hubu pod kljucavnico; sporocilo po odjavi ne ostane po novi seznanitvi
preveri("umik hubu: seznanitev znotraj zapisa", "zapisiPovezavo(app, oznaka) {\n            Seznanitve.zapomniTrenutno(app)" in krmilnik)
js = (K / "assets/link/link.js").read_text(encoding="utf-8")
preveri("po novi seznanitvi sporocilo o odjavi izgine", 'if (stanje.seznanjen && !pozabiPotrjujem) besedilo("opombaPozabi", "");' in js)
# Suricode 28. 12.: rezerva za slike je sla mimo pravila o naslovih
jam = b("os/Jamendo.kt").split("fun bajti(", 1)[1].split("private fun", 1)[0]
preveri("slika: rezerva uporablja pravilo o preusmeritvah in gostitelju", "PreusmeritevPravila.sledi(" in jam and "preveriGostiteljaSlike(" in jam)
preveri("slika: piskotek po pravilu", "PreusmeritevPravila.smePiskotek(" in b("os/SpletniVir.kt"))
# koda zaslona lahko pade, ko se uporabnik medtem odstrani napravo: ob vrnitvi na zaslon nova koda
z = b("os/PrijavaActivity.kt")
preveri("zaslon s kodo preveri preklicano kodo brez preklica", 'krajevnaKoda && qrId.isNotBlank()) novaKoda("")' in z
        and 'b.getString("qr_id") == qrId || b.getString("povezava").isNullOrBlank())) return@nova' in z)
preveri("krajevna koda je oznacena", 'putBoolean("krajevna", true)' in b("cast/PridruzitevSredisca.kt")
        and 'putBoolean("krajevna", true)' in b("os/PridruzitevKoda.kt"))
# Scit na telefonu (posnetek lastnika 28. 12. 2026)
_jeziki = sorted((pathlib.Path(__file__).resolve().parent.parent / "res").glob("values*/scit_zaslon_strings.xml"))
_nizi = [f.read_text(encoding="utf-8") for f in _jeziki]
preveri("napacna oblika kljuca ima svoje sporocilo v vseh jezikih", len(_nizi) == 7 and all('name="scit_z_kljuc_oblika"' in s for s in _nizi)
        and "AbuseChPravila.Preverba.OBLIKA -> R.string.scit_z_kljuc_oblika" in b("scit/ScitActivity.kt"))
_tv = re.compile(r'name="scit_z_(stanje_tece|zasebnost|ponudba)">[^<]*(televiz|this TV|Fernseher|televisor|téléviseur|televisore)', re.I)
preveri("besedila Scita ne omenjajo televizorja (isti zaslon je na telefonu)", not any(_tv.search(s) for s in _nizi))
preveri("vrstica Scita: opis ne stisne imena", "maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END" in b("scit/ScitActivity.kt"))

# Starejse sredisce lahko na trust.remove odgovori s cast.ack ali error: to je »ukaza ne pozna«, ne potek casa.
preveri("odstranitev: tuj odgovor srediscu pomeni staro sredisce", '"cast.ack", "error" ->' in b("os/LinkOdjemalec.kt") and 'odstranitve.remove(ref)' in b("os/LinkOdjemalec.kt"))
preveri("odstranitev: uspeh samo z removed == id", 'json.optString("removed") == ' in b("os/LinkOdjemalec.kt"))
preveri("nedosegljiva naprava ima ikono svoje vrste", 'ikonaNaprave(krog.clan(id)?.platforma.orEmpty())' in b("os/NapraveActivity.kt"))
_pozabi = [v for v in (K / "assets/link/link.js").read_text(encoding="utf-8").splitlines() if v.strip().startswith("pozabiPotrdi:")]
preveri("vprasanje pred »Pozabi to napravo« pove, da gredo tudi dovoljenja (vsi jeziki)", len(_pozabi) == 6 and all(any(b_ in v for b_ in ("dovoljenja", "permissions", "Berechtigungen", "permisos", "autorisations", "autorizzazioni")) for v in _pozabi))
preveri("prijava s QR poskusi naslov iz kode in shranjeni Hub", "QrPravila.osnovePrijave(koda.naslov, HubPairing.httpBase(naslovHuba()))" in b("link/QrPrijavaActivity.kt"))
preveri("prijava s QR prebere kljuc kroga enkrat", b("link/QrPrijavaActivity.kt").split("fun klic(")[1].split("fun b(")[0].count("kljucKroga()") == 1 and "smeZeton(koda)) return null" not in b("link/QrPrijavaActivity.kt"))
preveri("403 pove, naj se potrdi e-naslov, v vseh jezikih", len(_nizi) == 7 and all('name="scit_z_kljuc_403"' in s for s in _nizi)
        and "AbuseChPravila.Preverba.NI_DOVOLJEN -> R.string.scit_z_kljuc_403" in b("scit/ScitActivity.kt"))

print("\n".join("NAPAKA " + n for n in napake) or "preveri_coderabbit_250: OK")
sys.exit(1 if napake else 0)
