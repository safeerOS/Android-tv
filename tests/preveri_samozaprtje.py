#!/usr/bin/env python3
"""Samozaprtje nasih aplikacij (21. 12. 2026): TV aplikaciji dovoli zapreti samo sebe, zato Safeer OS brskalnik in
Predvajalnik prosi, da se zapreta. Pravila dokaze AdbLokalnoPravilaTest; tu, da jih razredi za Android res klicejo."""
import pathlib
import re

KOREN = pathlib.Path(__file__).resolve().parent.parent / "src/main/kotlin/si/safeer/tv"
napak = 0


def preveri(opis, pogoj):
    global napak
    print(("  OK   " if pogoj else "  NAPAKA ") + opis)
    napak += 0 if pogoj else 1


def koda(ime):
    pot = KOREN / ime
    t = pot.read_text(encoding="utf-8") if pot.exists() else ""
    t = re.sub(r"/\*.*?\*/", "", t, flags=re.S)
    return re.sub(r"(?m)//.*$", "", t)


s, p, a = koda("os/Samozaprtje.kt"), koda("os/Pomnilnik.kt"), koda("SafeerAplikacija.kt")
preveri("aplikacija ob zagonu procesa prijavi sprejemnik", "Samozaprtje.prijavi(this)" in a)
preveri("prosnja ne zazene ugasnjene aplikacije", "FLAG_RECEIVER_REGISTERED_ONLY" in s)
preveri("prosnjo sprejmemo samo od istega podpisa", re.search(r"registerReceiver\([^)]*DOVOLJENJE", s) is not None)
preveri("prosnjo poslemo samo istemu podpisu", re.search(r"sendBroadcast\([^)]*DOVOLJENJE", s, re.S) is not None)
preveri("pred koncem procesa odloci pravilo", re.search(r"smemSeZapreti\(", s) is not None and re.search(r"if \(smem\)[^\n]*killProcess\(", s) is not None and s.count("killProcess(") == 1)
m = p[p.find("fun zapriObMenjavi"):p.find("fun pocistiOzadje")]
preveri("menjava v izbirnik datotek ali okno dovoljenj nase aplikacije ne zapre (samo vrnitev domov)",
        0 <= m.find("zapreSeSama(prejsnja") < m.find("zapriPakete("))
preveri("med predvajanjem zvoka se aplikacija ne zapre", "!igraZvok &&" in s and "Pomnilnik.zvokAktiven(" in s)
z = p[p.find("private fun zapriPakete"):p.find("private fun vpnPaketi")]
preveri("prosnja gre pred izlocitvijo aplikacij VPN (brskalnik ima Scit)",
        0 <= z.find("Samozaprtje.prosi(") < z.find("vpnPaketi(c)"))
preveri("samozaprtje samo na televizorju (na telefonu in tablici velja prejsnja pot)", "tv && AdbLokalnoPravila.zapreSeSama(it, lastnikLinka)" in z and "val tv = Naprava.jeTelevizor(c)" in z)
preveri("dnevnik uporabi preverjen zapis", p.count("zapisZapiranja(") >= 3 and "zaprto v ozadju:" not in p)
raise SystemExit(1 if napak else 0)
