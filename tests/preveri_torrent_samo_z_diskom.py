#!/usr/bin/env python3
"""Lastnik 16. 12. 2026: torrenti na TV samo z odstranljivim diskom. Besedilni pogoji po vsem poteku napake ni_diska."""
import re
import sys
from pathlib import Path

R = Path(__file__).resolve().parent.parent
OS = R / "src/main/kotlin/si/safeer/tv/os"
napak = []


def beri(p):
    return (R / p).read_text(encoding="utf-8")


def zahtevaj(ime, ok):
    if not ok:
        napak.append(ime)


zahtevaj("DiskPravila.torrentSmemNaTej", "fun torrentSmemNaTej(naTv: Boolean, imaOdstranljivDisk: Boolean): Boolean = !naTv || imaOdstranljivDisk" in beri("src/main/kotlin/si/safeer/tv/os/DiskPravila.kt"))
zahtevaj("DiskPravilaTest primeri", beri("tests/DiskPravilaTest.kt").count("torrentSmemNaTej(") >= 4)
m = beri("src/main/kotlin/si/safeer/tv/os/MagnetMotor.kt")
zahtevaj("MagnetMotor.imaDisk uporablja pravilo", re.search(r"fun imaDisk\(c: Context\): Boolean = DiskPravila\.torrentSmemNaTej\(", m) is not None)
zahtevaj("MagnetMotor.naTv", 'FLAVOR == "os"' in m)
zahtevaj("MagnetMotor.odstranljivaMapa", "isExternalStorageRemovable" in m and "MEDIA_MOUNTED" in m and "getExternalFilesDirs" in m)
for f in ("fun dodaj(", "fun pripraviTok("):
    i = m.index(f)
    zahtevaj(f"ni_diska v {f}", 'throw IllegalStateException("ni_diska")' in m[i:i + 2500] and "!imaDisk(c)" in m[i:i + 2500])
i = m.index("fun prostorZaTok(")
zahtevaj("prostorZaTok vrne 0 brez diska", "!imaDisk(c)) return 0L" in m[i:i + 300])
zahtevaj("MagnetPomoc ni_diska", '"ni_diska"' in beri("src/main/kotlin/si/safeer/tv/link/MagnetPomoc.kt"))
zahtevaj("HostPodatki ni_diska", '"ni_diska" -> context.getString(R.string.os_moc_r_ni_diska)' in beri("src/main/kotlin/si/safeer/tv/os/HostPodatki.kt"))
g = beri("src/main/kotlin/si/safeer/tv/os/GlasbaActivity.kt")
zahtevaj("GlasbaActivity konec ne poskusa naslednjega", 'koda != "ni_diska"' in g)
zahtevaj("GlasbaActivity toast", '"ni_diska" -> getString(R.string.os_stremio_ni_diska)' in g)
zahtevaj("GlasbaActivity privzeta koda", '"ni_diska"' in g and "MagnetMotor.imaDisk(this)" in g)
zahtevaj("GlasbaActivity sam", "MagnetMotor.naVoljo && MagnetMotor.imaDisk(this)" in g)
zahtevaj("MagnetActivity napaka", '"ni_diska" -> R.string.os_stremio_ni_diska' in beri("src/main/kotlin/si/safeer/tv/os/MagnetActivity.kt"))
jeziki = sorted(p.parent.name for p in (R / "res").glob("values*/zavihki_strings.xml"))
zahtevaj("jeziki", len(jeziki) >= 7)
for j in jeziki:
    s = beri(f"res/{j}/zavihki_strings.xml")
    for k in ("os_stremio_ni_diska", "os_moc_r_ni_diska"):
        zahtevaj(f"{j}: {k}", re.search(rf'<string name="{k}">[^<]+</string>', s) is not None)
if napak:
    print("NAPAKA: " + "; ".join(napak))
    sys.exit(1)
print(f"preveri_torrent_samo_z_diskom: OK ({len(jeziki)} jezikov)")
